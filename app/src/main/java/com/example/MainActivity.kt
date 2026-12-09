package com.example

import android.Manifest
import android.app.PictureInPictureParams
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.os.Bundle
import android.util.Rational
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.model.MediaKind
import com.example.model.ROOT_FOLDER_ID
import com.example.ui.LibraryShell
import com.example.ui.LibraryViewModel
import com.example.ui.theme.PdPlayerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: LibraryViewModel by viewModels()
    private var isInPipMode by mutableStateOf(false)
    private var pendingImportFolderId: String = ROOT_FOLDER_ID
    private var pendingFolderCopyMode: Boolean = true
    private var askedNotificationPermissionThisSession = false

    private val photoPickerLauncher = registerForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris, pendingImportFolderId)
        }
    }

    private val openFilesLauncher = registerForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            viewModel.importFiles(uris, pendingImportFolderId)
        }
    }

    private val openTreeLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            if (pendingFolderCopyMode) {
                viewModel.importFolderCopy(uri, pendingImportFolderId)
            } else {
                viewModel.linkExternalFolder(uri)
            }
        }
    }

    private val openSubtitleLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            viewModel.loadExternalSubtitleUri(uri)
        }
    }

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (!granted) {
            viewModel.showToast("Media notification controls are hidden until notifications are allowed.")
        }
    }

    private val legacyStoragePermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        viewModel.onAppResumed()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) {
            pendingImportFolderId = savedInstanceState.getString(KEY_PENDING_IMPORT_FOLDER_ID, ROOT_FOLDER_ID)
            pendingFolderCopyMode = savedInstanceState.getBoolean(KEY_PENDING_FOLDER_COPY_MODE, true)
        }
        enableEdgeToEdge()

        setContent {
            val libraryState by viewModel.libraryState.collectAsStateWithLifecycle()

            PdPlayerTheme(themeMode = libraryState.themeMode) {
                LibraryShell(
                    viewModel = viewModel,
                    isInPipMode = isInPipMode,
                    onLaunchPhotoPicker = { folderId ->
                        pendingImportFolderId = folderId
                        photoPickerLauncher.launch(
                            PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                        )
                    },
                    onLaunchFilePicker = { folderId ->
                        pendingImportFolderId = folderId
                        openFilesLauncher.launch(arrayOf("*/*"))
                    },
                    onLaunchFolderCopyPicker = { folderId ->
                        pendingImportFolderId = folderId
                        pendingFolderCopyMode = true
                        openTreeLauncher.launch(null)
                    },
                    onLaunchLinkExternalFolder = {
                        pendingFolderCopyMode = false
                        openTreeLauncher.launch(null)
                    },
                    onLaunchSubtitlePicker = {
                        openSubtitleLauncher.launch(arrayOf("text/*", "application/x-subrip", "*/*"))
                    },
                    onEnterPip = { enterVideoPictureInPicture() },
                    onEnsureNotificationPermissionIfNeeded = { kind ->
                        if (kind == MediaKind.AUDIO) {
                            requestNotificationPermissionIfNeeded()
                        }
                    },
                    onRequestStoragePermission = { openStoragePermissionFlow() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        viewModel.onAppResumed()
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val pState = viewModel.playerState.value
        if (pState.isOpen && pState.isPlaying && pState.currentItem?.kind == MediaKind.VIDEO) {
            enterVideoPictureInPicture()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(KEY_PENDING_IMPORT_FOLDER_ID, pendingImportFolderId)
        outState.putBoolean(KEY_PENDING_FOLDER_COPY_MODE, pendingFolderCopyMode)
    }

    override fun onStop() {
        super.onStop()
        viewModel.persistCurrentPosition(force = true)
        val currentlyInPip = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
            isInPictureInPictureMode || isInPipMode
        } else {
            isInPipMode
        }
        if (!currentlyInPip &&
            !viewModel.libraryState.value.preferences.backgroundAudioEnabled &&
            viewModel.playerState.value.isPlaying
        ) {
            viewModel.togglePlayPause()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        isInPipMode = isInPictureInPictureMode
    }

    private companion object {
        const val KEY_PENDING_IMPORT_FOLDER_ID = "pending_import_folder_id"
        const val KEY_PENDING_FOLDER_COPY_MODE = "pending_folder_copy_mode"
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        if (askedNotificationPermissionThisSession) return
        val granted = ContextCompat.checkSelfPermission(
            this,
            Manifest.permission.POST_NOTIFICATIONS
        ) == PackageManager.PERMISSION_GRANTED
        if (!granted) {
            askedNotificationPermissionThisSession = true
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    private fun openStoragePermissionFlow() {
        val helper = viewModel.permissionHelper
        if (helper.requiresAllFilesSettingsScreen()) {
            try {
                startActivity(helper.buildManageAllFilesIntent())
            } catch (_: Exception) {
                try {
                    startActivity(helper.buildAppDetailsSettingsIntent())
                } catch (_: Exception) {
                    viewModel.showToast("Open Android Settings to allow file access for PD PLAYER.")
                }
            }
        } else {
            val perms = helper.legacyRuntimePermissions()
            val allGranted = perms.all { perm ->
                ContextCompat.checkSelfPermission(this, perm) == PackageManager.PERMISSION_GRANTED
            }
            if (allGranted) {
                viewModel.onAppResumed()
            } else {
                try {
                    legacyStoragePermissionLauncher.launch(perms)
                } catch (_: Exception) {
                    try {
                        startActivity(helper.buildAppDetailsSettingsIntent())
                    } catch (_: Exception) {
                        viewModel.showToast("Open Android Settings to allow storage access.")
                    }
                }
            }
        }
    }

    private fun enterVideoPictureInPicture() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val ratio = viewModel.playerState.value.videoAspectRatio
        val numerator = (ratio * 100f).toInt().coerceIn(50, 239)
        val paramsBuilder = PictureInPictureParams.Builder()
            .setAspectRatio(Rational(numerator, 100))
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            paramsBuilder.setAutoEnterEnabled(true)
        }
        try {
            enterPictureInPictureMode(paramsBuilder.build())
        } catch (_: Exception) {
            viewModel.showToast("Picture-in-Picture unavailable on this device.")
        }
    }
}
