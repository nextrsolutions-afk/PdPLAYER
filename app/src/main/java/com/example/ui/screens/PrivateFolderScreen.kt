package com.example.ui.screens

import android.app.Activity
import android.app.KeyguardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.provider.OpenableColumns
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.hardware.biometrics.BiometricPrompt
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
import androidx.compose.material.icons.filled.FolderLock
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
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.crypto.Cipher
import javax.crypto.CipherInputStream
import javax.crypto.CipherOutputStream
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import java.security.KeyStore
import java.util.UUID

private data class PrivateVaultFile(
    val id: String,
    val name: String,
    val sizeBytes: Long
)

private class PrivateVaultRepository(context: Context) {
    private val appContext = context.applicationContext
    private val vaultDirectory = File(appContext.filesDir, "private-vault").apply { mkdirs() }

    fun listFiles(): List<PrivateVaultFile> = vaultDirectory.listFiles()
        .orEmpty()
        .filter { it.isFile && it.name.endsWith(".vault") && it.name.contains("--") }
        .map { file ->
            val id = file.name.substringBefore("--")
            val name = file.name.substringAfter("--").removeSuffix(".vault")
            PrivateVaultFile(id, name, file.length().coerceAtLeast(0L))
        }
        .sortedBy { it.name.lowercase() }

    fun importUri(uri: Uri): PrivateVaultFile {
        val resolver = appContext.contentResolver
        val displayName = resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            ?.use { cursor ->
                if (cursor.moveToFirst()) {
                    cursor.getString(cursor.getColumnIndexOrThrow(OpenableColumns.DISPLAY_NAME))
                } else null
            }?.takeIf { it.isNotBlank() } ?: "Private file"
        val safeName = displayName.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(120).ifBlank { "Private file" }
        val id = UUID.randomUUID().toString()
        val destination = File(vaultDirectory, "$id--$safeName.vault")
        val input = resolver.openInputStream(uri) ?: error("Unable to read selected file.")
        try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
            FileOutputStream(destination).use { rawOutput ->
                rawOutput.write(cipher.iv)
                CipherOutputStream(rawOutput, cipher).use { encryptedOutput ->
                    input.use { source -> source.copyTo(encryptedOutput) }
                }
            }
        } catch (error: Exception) {
            destination.delete()
            throw error
        }
        return PrivateVaultFile(id, safeName, destination.length().coerceAtLeast(0L))
    }

    fun exportToUri(id: String, destinationUri: Uri) {
        val source = findVaultFile(id) ?: error("Private file no longer exists.")
        val resolver = appContext.contentResolver
        val input = FileInputStream(source)
        val output = resolver.openOutputStream(destinationUri, "w") ?: error("Unable to create destination file.")
        try {
            val iv = ByteArray(12)
            var offset = 0
            while (offset < iv.size) {
                val read = input.read(iv, offset, iv.size - offset)
                if (read < 0) error("Private file is incomplete.")
                offset += read
            }
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
            CipherInputStream(input, cipher).use { decryptedInput ->
                output.use { destination -> decryptedInput.copyTo(destination) }
            }
        } catch (error: Exception) {
            input.close()
            output.close()
            throw error
        }
    }

    fun delete(id: String): Boolean = findVaultFile(id)?.delete() == true

    private fun findVaultFile(id: String): File? {
        if (!id.matches(Regex("[a-fA-F0-9-]{36}"))) return null
        return vaultDirectory.listFiles()
            ?.firstOrNull { it.isFile && it.name.startsWith("$id--") && it.name.endsWith(".vault") }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        val alias = "pdplayer_private_vault_aes"
        (keyStore.getKey(alias, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setRandomizedEncryptionRequired(true)
                .build()
        )
        return generator.generateKey()
    }
}

@Composable
fun PrivateFolderScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val activity = context as? Activity
    val repository = remember(context) { PrivateVaultRepository(context) }
    val scope = rememberCoroutineScope()
    var unlocked by remember { mutableStateOf(false) }
    var files by remember { mutableStateOf<List<PrivateVaultFile>>(emptyList()) }
    var status by remember { mutableStateOf("Files are encrypted in PD PLAYER's private app storage.") }
    var pendingExport by remember { mutableStateOf<PrivateVaultFile?>(null) }
    var pendingDelete by remember { mutableStateOf<PrivateVaultFile?>(null) }

    fun refreshFiles() {
        scope.launch {
            files = withContext(Dispatchers.IO) { repository.listFiles() }
        }
    }

    val credentialLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            unlocked = true
            status = "Private Folder unlocked."
            refreshFiles()
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenMultipleDocuments()
    ) { uris ->
        if (uris.isNotEmpty()) {
            scope.launch {
                val result = withContext(Dispatchers.IO) {
                    uris.mapNotNull { uri ->
                        runCatching { repository.importUri(uri) }.getOrNull()
                    }
                }
                refreshFiles()
                status = "Copied ${result.size} of ${uris.size} selected file(s). Original files were not deleted."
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
                val result = withContext(Dispatchers.IO) {
                    runCatching { repository.exportToUri(file.id, uri) }
                }
                status = if (result.isSuccess) "File exported successfully." else "Could not export this file: ${result.exceptionOrNull()?.message ?: "unknown error"}"
            }
        }
    }

    fun useDeviceCredential() {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
        @Suppress("DEPRECATION")
        val intent = keyguard.createConfirmDeviceCredentialIntent(
            "Unlock Private Folder",
            "Confirm your device PIN, pattern, or password."
        )
        if (intent == null) {
            status = "Set up a secure screen lock on this device before using Private Folder."
        } else {
            credentialLauncher.launch(intent)
        }
    }

    fun authenticate() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P && activity != null) {
            runCatching {
                val prompt = BiometricPrompt.Builder(activity)
                    .setTitle("Unlock Private Folder")
                    .setSubtitle("Authenticate to access your encrypted files.")
                    .setNegativeButton("Cancel", activity.mainExecutor) { _, _ -> }
                    .build()
                prompt.authenticate(
                    CancellationSignal(),
                    activity.mainExecutor,
                    object : BiometricPrompt.AuthenticationCallback() {
                        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult?) {
                            unlocked = true
                            status = "Private Folder unlocked."
                            refreshFiles()
                        }

                        override fun onAuthenticationError(errorCode: Int, errString: CharSequence?) {
                            status = errString?.toString() ?: "Biometric authentication was not completed. You can use your device PIN instead."
                        }
                    }
                )
            }.onFailure {
                status = "Biometric unlock is unavailable. Use your device PIN instead."
            }
        } else {
            useDeviceCredential()
        }
    }

    BackHandler(enabled = unlocked) {
        unlocked = false
        status = "Private Folder locked."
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
                imageVector = Icons.Filled.FolderLock,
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
                text = "Files are encrypted with a key stored by Android Keystore. Access requires device authentication.",
                style = MaterialTheme.typography.bodyMedium
            )
            Spacer(Modifier.height(20.dp))
            Button(onClick = { authenticate() }, modifier = Modifier.fillMaxWidth()) {
                Text("Unlock with biometrics")
            }
            OutlinedButton(onClick = { useDeviceCredential() }, modifier = Modifier.fillMaxWidth()) {
                Text("Use device PIN / password")
            }
            TextButton(onClick = onBack) { Text("Back to Files") }
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    } else {
        Column(modifier = Modifier.fillMaxSize().padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                IconButton(onClick = {
                    unlocked = false
                    status = "Private Folder locked."
                }) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Lock and go back")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text("Private Folder", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text("${files.size} encrypted file(s)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Button(onClick = { importLauncher.launch(arrayOf("*/*")) }) {
                    Text("Add files")
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                text = "Adding files copies them into encrypted app storage. Originals remain in their current locations.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(status, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Spacer(Modifier.height(12.dp))
            if (files.isEmpty()) {
                Text("No private files yet. Add files to store encrypted copies here.")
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
                                IconButton(onClick = {
                                    pendingExport = file
                                    exportLauncher.launch(file.name)
                                }) {
                                    Icon(Icons.Filled.FileDownload, contentDescription = "Export ${file.name}")
                                }
                                IconButton(onClick = { pendingDelete = file }) {
                                    Icon(Icons.Filled.Delete, contentDescription = "Delete ${file.name}")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    pendingDelete?.let { file ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Delete private file?") },
            text = { Text("Delete ${file.name} from Private Folder? This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    scope.launch {
                        val deleted = withContext(Dispatchers.IO) { repository.delete(file.id) }
                        refreshFiles()
                        status = if (deleted) "Private file deleted." else "Could not delete private file."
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
    bytes >= 1_073_741_824L -> String.format("%.1f GB", bytes / 1_073_741_824.0)
    bytes >= 1_048_576L -> String.format("%.1f MB", bytes / 1_048_576.0)
    bytes >= 1_024L -> String.format("%.1f KB", bytes / 1_024.0)
    else -> "$bytes B"
}
