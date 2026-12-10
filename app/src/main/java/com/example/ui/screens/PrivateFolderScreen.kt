package com.example.ui.screens

import android.annotation.SuppressLint
import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.view.WindowManager
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileDownload
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.data.AtomicFileOps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.util.Locale

@Serializable
private data class PrivateVaultRecord(
    val id: String,
    val name: String,
    val sizeBytes: Long
)

@Serializable
private data class PrivateVaultIndex(
    val files: List<PrivateVaultRecord> = emptyList()
)

private class PrivateVaultRepository(context: Context) {
    private val appContext = context.applicationContext
    private val vaultDirectory = File(appContext.noBackupFilesDir, "private-vault").apply {
        if (!exists() && !mkdirs()) error("Unable to create encrypted Private Folder storage.")
    }
    private val indexFile = File(vaultDirectory, "vault-index.bin")
    private val json = Json { ignoreUnknownKeys = true }

    @SuppressLint("NewApi")
    fun ensureKeyExists() {
        check(Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            "Protected Private Folder requires Android 11 or later."
        }
        val keyguard = appContext.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        check(keyguard.isDeviceSecure) {
            "Set a secure screen lock before creating a Private Folder."
        }
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            if (keyStore.getKey(KEY_ALIAS, null) is SecretKey) return
        } catch (error: Exception) {
            throw IllegalStateException(
                "The Private Folder encryption key is unavailable. Do not clear app data or reset the device lock.",
                error
            )
        }
        val hasVaultData = indexFile.exists() || vaultDirectory.listFiles().orEmpty().any {
            it.isFile && it.name.endsWith(".vault")
        }
        check(!hasVaultData) {
            "The encryption key is missing while encrypted files still exist. New keys were not generated to protect your data."
        }
        val keyAuthenticators = KeyProperties.AUTH_BIOMETRIC_STRONG or
            KeyProperties.AUTH_DEVICE_CREDENTIAL
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .setUserAuthenticationRequired(true)
                .setUserAuthenticationParameters(KEY_AUTH_VALIDITY_SECONDS, keyAuthenticators)
                .setInvalidatedByBiometricEnrollment(false)
                .build()
        )
        generator.generateKey()
    }

    fun listFiles(): List<PrivateVaultRecord> {
        if (!indexFile.exists()) {
            check(vaultDirectory.listFiles().orEmpty().none { it.isFile && it.name.endsWith(".vault") }) {
                "Private Folder index is missing. Encrypted files were preserved."
            }
            return emptyList()
        }
        return readIndex().files.sortedBy { it.name.lowercase() }
    }

    fun importAndMove(uri: Uri): PrivateVaultRecord {
        ensureKeyExists()
        val resolver = appContext.contentResolver
        val displayName = resolver.query(
            uri,
            arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
            null,
            null,
            null
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
                val name = if (nameIndex >= 0) cursor.getString(nameIndex) else null
                val size = if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) cursor.getLong(sizeIndex) else -1L
                name?.takeIf { it.isNotBlank() } to size
            } else null
        } ?: (uri.lastPathSegment?.substringAfterLast('/')?.takeIf { it.isNotBlank() } to -1L)

        val safeName = (displayName.first ?: "Private file")
            .replace(Regex("[\\\\/:*?\"<>|]"), "_")
            .take(120)
            .ifBlank { "Private file" }
        val expectedSize = displayName.second
        val id = UUID.randomUUID().toString()
        val encryptedFile = File(vaultDirectory, "$id.vault")
        val temporaryFile = File(vaultDirectory, "$id.tmp")
        val source = resolver.openInputStream(uri) ?: error("Unable to read the selected file.")
        var copiedBytes = 0L
        var manifestCommitted = false
        var safeToDeleteEncrypted = true
        try {
            val key = getKey()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            FileOutputStream(temporaryFile).use { output ->
                output.write(cipher.iv)
                source.use { input ->
                    copiedBytes = encryptStream(input, output, cipher)
                }
                output.fd.sync()
            }
            check(expectedSize < 0L || copiedBytes == expectedSize) {
                "The selected file changed or could not be read completely. The original was kept."
            }
            verifyEncryptedFile(temporaryFile, key)
            check(temporaryFile.renameTo(encryptedFile)) {
                "Unable to finalize the encrypted file."
            }

            val oldIndex = readIndex()
            val record = PrivateVaultRecord(id, safeName, copiedBytes)
            val newIndex = oldIndex.copy(files = oldIndex.files + record)
            writeIndex(newIndex)
            manifestCommitted = true

            val removed = deleteOriginal(uri) || !sourceStillExists(uri)
            if (!removed) {
                val rollbackSucceeded = runCatching { writeIndex(oldIndex) }.isSuccess
                if (rollbackSucceeded) {
                    manifestCommitted = false
                    safeToDeleteEncrypted = true
                } else {
                    safeToDeleteEncrypted = false
                }
                throw IllegalStateException(
                    if (rollbackSucceeded) {
                        "The source provider did not allow deletion. The original file was kept and no private copy was retained."
                    } else {
                        "The original could not be removed. The verified encrypted copy was kept in Private Folder to prevent data loss."
                    }
                )
            }
            return record
        } catch (error: Exception) {
            runCatching { source.close() }
            temporaryFile.delete()
            if (!manifestCommitted || safeToDeleteEncrypted) encryptedFile.delete()
            throw error
        }
    }

    fun exportToUri(id: String, destinationUri: Uri) {
        readIndex().files.firstOrNull { it.id == id }
            ?: error("Private file no longer exists.")
        val encryptedFile = encryptedFileFor(id)
        val key = getKey()

        // AES-GCM may emit plaintext before its authentication tag is checked.
        // Verify the complete encrypted file first, without writing plaintext anywhere.
        FileInputStream(encryptedFile).use { input ->
            decryptStream(input, object : OutputStream() {
                override fun write(value: Int) = Unit
                override fun write(buffer: ByteArray, offset: Int, length: Int) = Unit
            }, key)
        }

        val output = appContext.contentResolver.openOutputStream(destinationUri, "w")
            ?: error("Unable to create the export destination.")
        try {
            FileInputStream(encryptedFile).use { input ->
                output.use { destination -> decryptStream(input, destination, key) }
            }
        } catch (error: Exception) {
            runCatching {
                if (DocumentsContract.isDocumentUri(appContext, destinationUri)) {
                    DocumentsContract.deleteDocument(appContext.contentResolver, destinationUri)
                } else {
                    appContext.contentResolver.delete(destinationUri, null, null)
                }
            }
            throw error
        }
    }

    fun delete(id: String): Boolean {
        val oldIndex = readIndex()
        val target = oldIndex.files.firstOrNull { it.id == id } ?: return false
        val file = encryptedFileFor(target.id)
        val newIndex = oldIndex.copy(files = oldIndex.files.filterNot { it.id == id })
        writeIndex(newIndex)
        if (file.delete() || !file.exists()) return true
        runCatching { writeIndex(oldIndex) }
        return false
    }

    /**
     * Destructive recovery path for a forgotten Private Folder credential.
     * Removing the Android Keystore key first makes every existing vault ciphertext
     * permanently unreadable. File cleanup is best-effort and never runs unless
     * the key-removal step has completed successfully.
     */
    fun resetVault(): String {
        val children = vaultDirectory.listFiles()
            ?: error("Unable to inspect Private Folder storage. Nothing was reset.")
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
        check(!keyStore.containsAlias(KEY_ALIAS)) {
            "The Private Folder key could not be removed. Your data was not reset."
        }

        var cleanupComplete = true
        children.forEach { child ->
            if (child.exists() && !child.delete() && child.exists()) {
                cleanupComplete = false
            }
        }
        return if (cleanupComplete) {
            "Private Folder reset. Its previous encrypted data can no longer be recovered. You can set it up again."
        } else {
            "Private Folder reset and its encryption key was destroyed. Some encrypted storage files could not be cleaned up, but they can no longer be decrypted."
        }
    }

    private fun deleteOriginal(uri: Uri): Boolean {
        return try {
            when {
                uri.scheme == "file" -> {
                    val path = uri.path ?: return false
                    val file = File(path)
                    val canonical = file.canonicalPath
                    val appData = appContext.dataDir.canonicalPath
                    !canonical.startsWith("$appData/") && file.isFile && !file.isDirectory && file.delete()
                }
                DocumentsContract.isDocumentUri(appContext, uri) -> {
                    DocumentsContract.deleteDocument(appContext.contentResolver, uri)
                }
                else -> {
                    val deleted = runCatching { appContext.contentResolver.delete(uri, null, null) > 0 }.getOrDefault(false)
                    deleted || (DocumentFile.fromSingleUri(appContext, uri)?.delete() == true)
                }
            }
        } catch (_: Exception) {
            false
        }
    }

    private fun sourceStillExists(uri: Uri): Boolean {
        return try {
            when (uri.scheme) {
                "file" -> uri.path?.let { File(it).exists() } ?: true
                "content" -> appContext.contentResolver.query(
                    uri,
                    arrayOf(OpenableColumns.DISPLAY_NAME),
                    null,
                    null,
                    null
                )?.use { cursor -> cursor.moveToFirst() } ?: true
                else -> true
            }
        } catch (_: Exception) {
            true
        }
    }

    private fun readIndex(): PrivateVaultIndex {
        if (!indexFile.exists()) return PrivateVaultIndex()
        val plain = decryptBytes(indexFile, getKey())
        return json.decodeFromString(plain.toString(Charsets.UTF_8))
    }

    private fun writeIndex(index: PrivateVaultIndex) {
        val temporary = File(vaultDirectory, "vault-index.tmp")
        try {
            val bytes = json.encodeToString(index).toByteArray(Charsets.UTF_8)
            encryptBytes(bytes, temporary, getKey())
            AtomicFileOps.replaceTargetWithTemp(temporary, indexFile)
        } catch (error: Exception) {
            temporary.delete()
            throw error
        }
    }

    private fun encryptedFileFor(id: String): File {
        require(id.matches(Regex("[a-fA-F0-9-]{36}"))) { "Invalid private file identifier." }
        val file = File(vaultDirectory, "$id.vault")
        require(file.canonicalFile.parentFile == vaultDirectory.canonicalFile) {
            "Invalid private file path."
        }
        check(file.isFile) { "Private file no longer exists." }
        return file
    }

    private fun getKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        return keyStore.getKey(KEY_ALIAS, null) as? SecretKey
            ?: throw IllegalStateException("Private Folder encryption key is unavailable. Encrypted data was not changed.")
    }

    private fun encryptBytes(bytes: ByteArray, target: File, key: SecretKey) {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        FileOutputStream(target).use { output ->
            output.write(cipher.iv)
            output.write(cipher.doFinal(bytes))
            output.fd.sync()
        }
    }

    private fun decryptBytes(source: File, key: SecretKey): ByteArray {
        val result = ByteArrayOutputStream()
        FileInputStream(source).use { input ->
            decryptStream(input, result, key)
        }
        return result.toByteArray()
    }

    private fun verifyEncryptedFile(file: File, key: SecretKey) {
        FileInputStream(file).use { input ->
            decryptStream(input, object : OutputStream() {
                override fun write(value: Int) = Unit
                override fun write(buffer: ByteArray, offset: Int, length: Int) = Unit
            }, key)
        }
    }

    private fun encryptStream(input: InputStream, output: OutputStream, cipher: Cipher): Long {
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            total += read
            val encrypted = cipher.update(buffer, 0, read)
            if (encrypted != null) output.write(encrypted)
        }
        output.write(cipher.doFinal())
        return total
    }

    private fun decryptStream(input: InputStream, output: OutputStream, key: SecretKey) {
        val iv = ByteArray(GCM_IV_BYTES)
        var offset = 0
        while (offset < iv.size) {
            val read = input.read(iv, offset, iv.size - offset)
            if (read < 0) error("Encrypted file is incomplete.")
            offset += read
        }
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val buffer = ByteArray(DEFAULT_BUFFER_SIZE)
        while (true) {
            val read = input.read(buffer)
            if (read < 0) break
            if (read == 0) continue
            val plain = cipher.update(buffer, 0, read)
            if (plain != null) output.write(plain)
        }
        output.write(cipher.doFinal())
        output.flush()
    }

    private companion object {
        const val KEY_ALIAS = "pdplayer_private_vault_auth_aes"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val GCM_IV_BYTES = 12
        const val GCM_TAG_BITS = 128
        const val KEY_AUTH_VALIDITY_SECONDS = 300
    }
}

@Composable
fun PrivateFolderScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val lifecycleOwner = LocalLifecycleOwner.current
    val repository = remember(context) { PrivateVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var unlocked by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<PrivateVaultRecord>>(emptyList()) }
    var status by remember { mutableStateOf("Private files are encrypted. Moving a file removes its original only after encryption is verified.") }
    var pendingExport by remember { mutableStateOf<PrivateVaultRecord?>(null) }
    var pendingDelete by remember { mutableStateOf<PrivateVaultRecord?>(null) }
    var showResetConfirmation by remember { mutableStateOf(false) }
    var showFinalResetConfirmation by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }

    fun lockVault() {
        unlocked = false
        files = emptyList()
        status = "Private Folder locked."
    }

    fun refreshFiles() {
        scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { repository.listFiles() } }
            if (result.isSuccess) {
                files = result.getOrDefault(emptyList())
            } else {
                lockVault()
                status = result.exceptionOrNull()?.message ?: "Private Folder could not be opened."
            }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                busy = true
                var moved = 0
                val failures = mutableListOf<String>()
                withContext(Dispatchers.IO) {
                    uris.forEach { uri ->
                        try {
                            repository.importAndMove(uri)
                            moved++
                        } catch (error: Exception) {
                            failures += (error.message ?: "A selected file could not be moved.")
                        }
                    }
                }
                refreshFiles()
                busy = false
                status = buildString {
                    append("Moved $moved of ${uris.size} file(s) into encrypted Private Folder.")
                    if (failures.isNotEmpty()) append(" ${failures.size} file(s) were not moved: ${failures.take(2).joinToString("; ")}")
                }
            }
        }
    }

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val file = pendingExport
        pendingExport = null
        if (uri != null && file != null) {
            scope.launch {
                busy = true
                val result = withContext(Dispatchers.IO) {
                    runCatching { repository.exportToUri(file.id, uri) }
                }
                busy = false
                status = if (result.isSuccess) {
                    "File exported successfully. The encrypted private copy remains protected."
                } else {
                    result.exceptionOrNull()?.message ?: "Could not export the private file."
                }
            }
        }
    }

    @SuppressLint("NewApi")
    fun authenticate() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            status = "Protected Private Folder requires Android 11 or later."
            return
        }
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        if (!keyguard.isDeviceSecure) {
            status = "Set a secure device PIN, pattern, or password before using Private Folder."
            return
        }
        val host = activity
        if (host == null) {
            status = "Authentication is unavailable in this screen."
            return
        }
        scope.launch {
            val keyResult = withContext(Dispatchers.IO) { runCatching { repository.ensureKeyExists() } }
            if (keyResult.isFailure) {
                status = keyResult.exceptionOrNull()?.message ?: "Could not prepare Private Folder encryption."
                return@launch
            }
            runCatching {
                val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL
                val prompt = BiometricPrompt.Builder(host)
                    .setTitle("Unlock Private Folder")
                    .setSubtitle("Use your fingerprint or device PIN, pattern, or password.")
                    .setAllowedAuthenticators(authenticators)
                    .build()
                prompt.authenticate(
                    CancellationSignal(),
                    host.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            unlocked = true
                            status = "Private Folder unlocked."
                            refreshFiles()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            status = errString?.toString() ?: "Authentication was not completed."
                        }
                    }
                )
            }.onFailure {
                status = it.message ?: "Device authentication is unavailable."
            }
        }
    }

    BackHandler(enabled = unlocked) { lockVault() }

    DisposableEffect(lifecycleOwner, unlocked) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP && unlocked) lockVault()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    DisposableEffect(activity, unlocked) {
        val window = activity?.window
        val hadSecureFlag = window?.let {
            (it.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0
        } ?: false
        if (unlocked) window?.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        onDispose {
            if (unlocked && !hadSecureFlag) {
                window?.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
        }
    }

    LaunchedEffect(unlocked) {
        if (unlocked) refreshFiles()
    }

    if (!unlocked) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Folder,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(16.dp))
            Text(
                text = "Private Folder",
                style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.Bold)
            )
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Files and their names are encrypted in app-private storage. Access is protected by your device authentication. Private Folder is supported on Android 11 and later. Uninstalling PD PLAYER, clearing its app data, or resetting device security can make vault files unrecoverable; export important files before doing so.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { authenticate() }, modifier = Modifier.fillMaxWidth()) {
                Text("Unlock with fingerprint or device PIN")
            }
            TextButton(
                enabled = !busy,
                onClick = { showResetConfirmation = true },
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Forgot PIN? Reset Private Folder")
            }
            OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
                Text("Back to Files")
            }
            Text(
                status,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = { lockVault(); onBack() }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Lock and go back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Private Folder", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${files.size} encrypted file(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(
                    enabled = !busy,
                    onClick = { importLauncher.launch(arrayOf("*/*")) }
                ) {
                    Text("Move files")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Selected files are encrypted first, verified, and then removed from their original location. If the source cannot be deleted, the move is cancelled and the original is kept.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            if (files.isEmpty()) {
                Text("No private files yet. Choose Move files to add encrypted files.")
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(files, key = { it.id }) { file ->
                        Card(
                            modifier = Modifier.fillMaxWidth(),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(file.name, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        text = formatPrivateBytes(file.sizeBytes),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    enabled = !busy,
                                    onClick = {
                                        pendingExport = file
                                        exportLauncher.launch(file.name)
                                    }
                                ) {
                                    Icon(Icons.Filled.FileDownload, contentDescription = "Export ${file.name}")
                                }
                                IconButton(
                                    enabled = !busy,
                                    onClick = { pendingDelete = file }
                                ) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${file.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showResetConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!busy) showResetConfirmation = false },
            title = { Text("Reset Private Folder?") },
            text = {
                Text(
                    "This reset permanently destroys the encryption key and makes every file in Private Folder unrecoverable. " +
                        "Files outside Private Folder are not affected. You cannot restore the private files after this action."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        showResetConfirmation = false
                        showFinalResetConfirmation = true
                    }
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { showResetConfirmation = false }
                ) { Text("Cancel") }
            }
        )
    }

    if (showFinalResetConfirmation) {
        AlertDialog(
            onDismissRequest = { if (!busy) showFinalResetConfirmation = false },
            title = { Text("Confirm permanent data loss") },
            text = {
                Text(
                    "FINAL WARNING: all encrypted Private Folder files will become permanently inaccessible. " +
                        "Only continue if you understand that this cannot be undone."
                )
            },
            confirmButton = {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        showFinalResetConfirmation = false
                        scope.launch {
                            busy = true
                            val result = withContext(Dispatchers.IO) {
                                runCatching { repository.resetVault() }
                            }
                            busy = false
                            if (result.isSuccess) {
                                files = emptyList()
                                unlocked = false
                                status = "Private Folder reset. You can set it up again."
                            } else {
                                status = result.exceptionOrNull()?.message
                                    ?: "Private Folder could not be reset."
                            }
                        }
                    }
                ) { Text("Permanently reset") }
            },
            dismissButton = {
                TextButton(
                    enabled = !busy,
                    onClick = { showFinalResetConfirmation = false }
                ) { Text("Cancel") }
            }
        )
    }

    pendingDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete private file?") },
            text = { Text("Permanently delete ${file.name} from Private Folder? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        busy = true
                        val result = withContext(Dispatchers.IO) { runCatching { repository.delete(file.id) } }
                        refreshFiles()
                        busy = false
                        status = if (result.getOrDefault(false)) {
                            "Private file permanently deleted."
                        } else {
                            result.exceptionOrNull()?.message ?: "Could not delete private file."
                        }
                    }
                }) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            }
        )
    }
}

private fun formatPrivateBytes(bytes: Long): String = when {
    bytes >= 1_073_741_824L -> String.format(Locale.ROOT, "%.1f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format(Locale.ROOT, "%.1f MB", bytes / 1_048_576.0)
    bytes >= 1_024L -> String.format(Locale.ROOT, "%.1f KB", bytes / 1_024.0)
    else -> "$bytes B"
}
