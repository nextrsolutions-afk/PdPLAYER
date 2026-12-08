package dev.pdplayer.pd_player

import android.app.Activity
import android.app.PictureInPictureParams
import android.content.Intent
import android.content.res.Configuration
import android.os.Build
import android.net.Uri
import android.provider.Settings
import android.provider.DocumentsContract
import android.util.Rational
import android.view.WindowManager
import io.flutter.embedding.engine.FlutterEngine
import io.flutter.plugin.common.MethodChannel
import com.ryanheise.audioservice.AudioServiceActivity
import java.io.File
import java.io.IOException
import java.util.Locale
import java.util.UUID
import kotlin.math.roundToInt

class MainActivity : AudioServiceActivity() {
    private val controlsChannelName = "pd_player/device_controls"
    private val externalMediaChannelName = "pd_player/external_media"
    private var pictureInPictureChannel: MethodChannel? = null
    private val folderImportRequestCode = 6204
    private var pendingFolderImport: MethodChannel.Result? = null

    override fun configureFlutterEngine(flutterEngine: FlutterEngine) {
        super.configureFlutterEngine(flutterEngine)
        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, controlsChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "getBrightness" -> result.success(readBrightness())
                    "setBrightness" -> {
                        val value = call.argument<Double>("value")
                        if (value == null) {
                            result.error("invalid_brightness", "Brightness is required.", null)
                        } else {
                            setBrightness(value)
                            result.success(null)
                        }
                    }
                    "resetBrightness" -> {
                        resetBrightness()
                        result.success(null)
                    }
                    else -> result.notImplemented()
                }
            }

        MethodChannel(flutterEngine.dartExecutor.binaryMessenger, externalMediaChannelName)
            .setMethodCallHandler { call, result ->
                when (call.method) {
                    "pickAndStageMedia" -> requestFolderImport(result)
                    else -> result.notImplemented()
                }
            }

        pictureInPictureChannel = MethodChannel(
            flutterEngine.dartExecutor.binaryMessenger,
            "pd_player/pip",
        ).also { channel ->
            channel.setMethodCallHandler { call, result ->
                when (call.method) {
                    "enterPictureInPicture" -> enterPictureInPicture(call, result)
                    else -> result.notImplemented()
                }
            }
        }
    }

    private fun enterPictureInPicture(
        call: io.flutter.plugin.common.MethodCall,
        result: MethodChannel.Result,
    ) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            result.success(false)
            return
        }
        val requestedRatio = call.argument<Double>("aspectRatio")
            ?.takeIf { it.isFinite() && it > 0.0 }
            ?: (16.0 / 9.0)
        val safeRatio = requestedRatio.coerceIn(1.0 / 2.39, 2.39)
        val params = PictureInPictureParams.Builder()
            .setAspectRatio(Rational((safeRatio * 1000).roundToInt(), 1000))
            .build()
        result.success(enterPictureInPictureMode(params))
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration,
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        pictureInPictureChannel?.invokeMethod(
            "pictureInPictureChanged",
            mapOf("isInPictureInPicture" to isInPictureInPictureMode),
        )
    }

    private fun requestFolderImport(result: MethodChannel.Result) {
        if (pendingFolderImport != null) {
            result.error("import_in_progress", "A folder import is already open.", null)
            return
        }
        pendingFolderImport = result
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).apply {
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        try {
            startActivityForResult(intent, folderImportRequestCode)
        } catch (error: Exception) {
            pendingFolderImport = null
            result.error("folder_picker_unavailable", error.message, null)
        }
    }

    @Deprecated("Deprecated by Android, retained for the document picker result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode != folderImportRequestCode) {
            super.onActivityResult(requestCode, resultCode, data)
            return
        }
        val result = pendingFolderImport.also { pendingFolderImport = null } ?: return
        val treeUri = data?.data
        if (resultCode != Activity.RESULT_OK || treeUri == null) {
            result.success(null)
            return
        }
        Thread {
            try {
                val staged = stageMediaFromTree(treeUri)
                runOnUiThread { result.success(staged) }
            } catch (error: Exception) {
                runOnUiThread {
                    result.error("folder_import_failed", error.message, null)
                }
            }
        }.start()
    }

    private fun stageMediaFromTree(treeUri: Uri): List<Map<String, String>> {
        val staging = File(cacheDir, "pd_player_folder_import_${UUID.randomUUID()}")
        if (!staging.mkdirs()) throw IOException("Could not prepare temporary storage.")
        val result = mutableListOf<Map<String, String>>()
        try {
            val rootId = DocumentsContract.getTreeDocumentId(treeUri)
            collectTreeMedia(treeUri, rootId, staging, mutableSetOf(), result, 0)
            if (result.isEmpty()) staging.deleteRecursively()
            return result
        } catch (error: Exception) {
            staging.deleteRecursively()
            throw error
        }
    }

    private fun collectTreeMedia(
        treeUri: Uri,
        parentDocumentId: String,
        staging: File,
        visited: MutableSet<String>,
        result: MutableList<Map<String, String>>,
        depth: Int,
    ) {
        if (depth > 64) throw IOException("The selected folder tree is too deep.")
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(
            treeUri,
            parentDocumentId,
        )
        val children = mutableListOf<DocumentChild>()
        val projection = arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
        )
        val cursor = contentResolver.query(childrenUri, projection, null, null, null)
            ?: throw IOException("The selected folder could not be read.")
        cursor.use {
            val idColumn = it.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            )
            val nameColumn = it.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            )
            val typeColumn = it.getColumnIndexOrThrow(
                DocumentsContract.Document.COLUMN_MIME_TYPE,
            )
            while (it.moveToNext()) {
                children.add(
                    DocumentChild(
                        id = it.getString(idColumn),
                        name = it.getString(nameColumn) ?: continue,
                        mimeType = it.getString(typeColumn),
                    ),
                )
                if (children.size + visited.size > 20_000) {
                    throw IOException("The selected folder contains too many entries.")
                }
            }
        }

        for (child in children) {
            if (!visited.add(child.id)) continue
            if (child.mimeType == DocumentsContract.Document.MIME_TYPE_DIR) {
                collectTreeMedia(treeUri, child.id, staging, visited, result, depth + 1)
                continue
            }
            if (!isSupportedMediaName(child.name)) continue
            val fileUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, child.id)
            val safeName = child.name.replace('/', '_').replace('\\', '_')
            val stagedFile = File(staging, "${UUID.randomUUID()}_$safeName")
            val input = contentResolver.openInputStream(fileUri)
                ?: throw IOException("Could not open ${child.name}.")
            input.use { source ->
                stagedFile.outputStream().use { output -> source.copyTo(output) }
            }
            result.add(mapOf("name" to child.name, "path" to stagedFile.absolutePath))
        }
    }

    private fun isSupportedMediaName(name: String): Boolean {
        val extension = name.substringAfterLast('.', "").lowercase(Locale.ROOT)
        return extension in supportedMediaExtensions
    }

    private fun readBrightness(): Double {
        val windowBrightness = window.attributes.screenBrightness
        if (windowBrightness >= 0f) return windowBrightness.toDouble()
        return try {
            Settings.System.getInt(contentResolver, Settings.System.SCREEN_BRIGHTNESS)
                .toDouble() / 255.0
        } catch (_: Settings.SettingNotFoundException) {
            0.5
        }
    }

    private fun setBrightness(value: Double) {
        val attributes = window.attributes
        attributes.screenBrightness = value.coerceIn(0.05, 1.0).toFloat()
        window.attributes = attributes
    }

    private fun resetBrightness() {
        val attributes = window.attributes
        attributes.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
        window.attributes = attributes
    }

    private data class DocumentChild(
        val id: String,
        val name: String,
        val mimeType: String,
    )

    private companion object {
        val supportedMediaExtensions = setOf(
            "avi", "m4v", "mkv", "mov", "mp4", "mpeg", "mpg", "ts", "webm", "3gp",
            "aac", "aiff", "flac", "m4a", "mp3", "oga", "ogg", "opus", "wav", "wma",
        )
    }
}
