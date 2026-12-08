package com.example.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.example.model.StoragePermissionStatus

object StoragePermissionHelper {

    /**
     * Test hook for deterministic unit/Robolectric tests covering Granted -> Denied -> Revoked states.
     * Always null in production builds.
     */
    internal var testPermissionOverride: Boolean? = null

    fun requiresAllFilesSettings(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun legacyPermissions(): Array<String> = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
    )

    fun hasFullStoragePermission(context: Context): Boolean {
        testPermissionOverride?.let { return it }
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            val readGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            val writeGranted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
            readGranted && writeGranted
        }
    }

    fun getPermissionStatus(
        context: Context,
        wasPreviouslyGranted: Boolean = false,
        wasPreviouslyRequested: Boolean = false
    ): StoragePermissionStatus {
        val granted = hasFullStoragePermission(context)
        val needsSettings = requiresAllFilesSettings()

        return when {
            granted -> StoragePermissionStatus(
                isGranted = true,
                requiresAllFilesSettings = needsSettings,
                shouldShowRationale = false,
                statusLabel = "All-files access granted",
                explanation = "PD PLAYER can automatically discover and manage user-accessible media, documents, downloads, archives, and folders across shared storage."
            )
            wasPreviouslyGranted -> StoragePermissionStatus(
                isGranted = false,
                requiresAllFilesSettings = needsSettings,
                shouldShowRationale = true,
                statusLabel = "Storage access revoked",
                explanation = "Device storage permission was turned off in Android settings. Your private in-app library is intact, and device storage browsing is paused until permission is granted again."
            )
            wasPreviouslyRequested -> StoragePermissionStatus(
                isGranted = false,
                requiresAllFilesSettings = needsSettings,
                shouldShowRationale = true,
                statusLabel = "Permission denied",
                explanation = "Without device storage permission, PD PLAYER cannot automatically scan shared folders. You can still import individual files via the system picker, or grant full access in Settings."
            )
            else -> StoragePermissionStatus(
                isGranted = false,
                requiresAllFilesSettings = needsSettings,
                shouldShowRationale = true,
                statusLabel = "Full storage permission needed",
                explanation = if (needsSettings) {
                    "Grant 'All files access' in Android Settings so PD PLAYER can automatically discover and organize videos, audio, photos, PDFs, Office documents, downloads, and folders on your device."
                } else {
                    "Allow device storage access so PD PLAYER can automatically discover and manage videos, music, documents, archives, and folders without manual importing."
                }
            )
        }
    }

    fun buildPermissionSettingsIntent(context: Context): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            )
            if (canResolveIntent(context, appIntent)) {
                return appIntent
            }
            val globalIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)
            if (canResolveIntent(context, globalIntent)) {
                return globalIntent
            }
        }
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        )
    }

    private fun canResolveIntent(context: Context, intent: Intent): Boolean {
        return try {
            intent.resolveActivity(context.packageManager) != null
        } catch (_: Exception) {
            false
        }
    }
}
