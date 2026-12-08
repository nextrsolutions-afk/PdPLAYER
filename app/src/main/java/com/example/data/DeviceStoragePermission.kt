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

enum class StoragePermissionStatus {
    GRANTED,
    DENIED,
    REVOKED
}

class DevicePermissionHelper(
    private val context: Context,
    private val overrideReadGranted: (() -> Boolean)? = null,
    private val overrideWriteGranted: (() -> Boolean)? = null
) {
    private val prefs by lazy {
        context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    }

    fun isStoragePermissionGranted(): Boolean {
        if (overrideReadGranted != null) return overrideReadGranted.invoke()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasStorageWriteAccess(): Boolean {
        if (overrideWriteGranted != null) return overrideWriteGranted.invoke()
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                Environment.isExternalStorageManager()
            } catch (_: Throwable) {
                false
            }
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.WRITE_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun currentStatus(): StoragePermissionStatus {
        val granted = isStoragePermissionGranted()
        val wasGranted = prefs.getBoolean(KEY_WAS_GRANTED, false)
        return when {
            granted -> {
                if (!wasGranted) {
                    prefs.edit()
                        .putBoolean(KEY_WAS_GRANTED, true)
                        .putBoolean(KEY_BANNER_DISMISSED, false)
                        .apply()
                }
                StoragePermissionStatus.GRANTED
            }
            wasGranted -> StoragePermissionStatus.REVOKED
            else -> StoragePermissionStatus.DENIED
        }
    }

    fun isPromptDismissed(): Boolean = prefs.getBoolean(KEY_BANNER_DISMISSED, false)

    fun dismissPromptForSessionOrUser() {
        prefs.edit().putBoolean(KEY_BANNER_DISMISSED, true).apply()
    }

    fun clearDismissedPrompt() {
        prefs.edit().putBoolean(KEY_BANNER_DISMISSED, false).apply()
    }

    fun markPermissionDeniedExplicitly() {
        prefs.edit().putBoolean(KEY_BANNER_DISMISSED, true).apply()
    }

    fun resetTrackingForTests() {
        prefs.edit().clear().apply()
    }

    fun requiresAllFilesSettingsScreen(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R

    fun legacyRuntimePermissions(): Array<String> = arrayOf(
        Manifest.permission.READ_EXTERNAL_STORAGE,
        Manifest.permission.WRITE_EXTERNAL_STORAGE
    )

    fun buildManageAllFilesIntent(): Intent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val appIntent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                Uri.parse("package:${context.packageName}")
            ).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (appIntent.resolveActivity(context.packageManager) != null) {
                return appIntent
            }
            val globalIntent = Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (globalIntent.resolveActivity(context.packageManager) != null) {
                return globalIntent
            }
        }
        return buildAppDetailsSettingsIntent()
    }

    fun buildAppDetailsSettingsIntent(): Intent {
        return Intent(
            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            Uri.parse("package:${context.packageName}")
        ).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
    }

    companion object {
        private const val PREFS_NAME = "pd_player_storage_permission"
        private const val KEY_WAS_GRANTED = "was_storage_granted"
        private const val KEY_BANNER_DISMISSED = "storage_banner_dismissed"
    }
}
