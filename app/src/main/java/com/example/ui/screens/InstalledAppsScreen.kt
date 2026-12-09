package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.Drawable
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.InstalledAppsRepository
import com.example.model.InstalledAppInfo
import com.example.model.formatBytes
import com.example.ui.InstalledAppsUiState
import com.example.ui.theme.JetBrainsMonoFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun InstalledAppsScreen(
    state: InstalledAppsUiState,
    installedAppsRepo: InstalledAppsRepository,
    onRefresh: () -> Unit,
    onToast: (String) -> Unit,
    onBack: () -> Unit
) {
    BackHandler { onBack() }

    val context = LocalContext.current
    var searching by remember { mutableStateOf(false) }
    var query by remember { mutableStateOf("") }
    var includeSystemApps by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (state.apps.isEmpty()) onRefresh()
    }

    val visibleApps = remember(state.apps, query, includeSystemApps) {
        state.apps.filter { app ->
            if (!includeSystemApps && app.isSystemApp) return@filter false
            query.isBlank() ||
                app.appName.contains(query, ignoreCase = true) ||
                app.packageName.contains(query, ignoreCase = true)
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
            }
            if (searching) {
                BasicTextField(
                    value = query,
                    onValueChange = { query = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onBackground),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    decorationBox = { inner ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (query.isEmpty()) {
                                Text("Search apps or packages", color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            inner()
                        }
                    },
                    modifier = Modifier.weight(1f)
                )
                IconButton(onClick = { searching = false; query = "" }) {
                    Icon(Icons.Filled.Close, contentDescription = "Close search")
                }
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Installed apps",
                        style = MaterialTheme.typography.titleLarge,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Text(
                        text = "${visibleApps.size} visible launchable apps",
                        style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = { searching = true }) {
                    Icon(Icons.Filled.Search, contentDescription = "Search apps")
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Filled.Refresh, contentDescription = "Refresh apps")
                }
            }
        }

        HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.7f))

        if (state.isLoading) {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
            }
        } else {
            Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
                LazyColumn(
                    modifier = Modifier
                        .widthIn(max = 840.dp)
                        .fillMaxSize(),
                    contentPadding = PaddingValues(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(16.dp))
                                .background(MaterialTheme.colorScheme.surface)
                                .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Row(verticalAlignment = Alignment.Top) {
                                Icon(Icons.Filled.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(modifier = Modifier.width(10.dp))
                                Text(
                                    text = "Android package visibility: PD PLAYER lists launchable apps using targeted launcher intent queries without requesting QUERY_ALL_PACKAGES. Private app data cannot be inspected, and uninstalling is handled by Android System Settings. (Note: iOS does not permit third-party apps to inventory installed apps.)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            if (!state.hasUsageStatsAccess) {
                                OutlinedButton(
                                    onClick = {
                                        try {
                                            context.startActivity(installedAppsRepo.buildUsageAccessSettingsIntent())
                                        } catch (_: Exception) {
                                            onToast("Usage Access settings unavailable on this device.")
                                        }
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Grant Usage Access for detailed app data/cache sizes")
                                }
                            }
                        }
                    }

                    item {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            FilterChip(
                                selected = !includeSystemApps,
                                onClick = { includeSystemApps = false },
                                label = { Text("User apps") }
                            )
                            FilterChip(
                                selected = includeSystemApps,
                                onClick = { includeSystemApps = true },
                                label = { Text("Include system apps") }
                            )
                        }
                    }

                    items(visibleApps, key = { it.packageName }) { app ->
                        InstalledAppRow(
                            app = app,
                            installedAppsRepo = installedAppsRepo,
                            onLaunch = {
                                val intent = installedAppsRepo.buildLaunchIntent(app.packageName)
                                if (intent != null) {
                                    try {
                                        context.startActivity(intent)
                                    } catch (_: Exception) {
                                        onToast("Cannot launch ${app.appName}.")
                                    }
                                } else {
                                    onToast("${app.appName} has no launcher entry.")
                                }
                            },
                            onAppInfo = {
                                try {
                                    context.startActivity(installedAppsRepo.buildAppInfoIntent(app.packageName))
                                } catch (_: Exception) {
                                    onToast("Cannot open Android App Info.")
                                }
                            }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun InstalledAppRow(
    app: InstalledAppInfo,
    installedAppsRepo: InstalledAppsRepository,
    onLaunch: () -> Unit,
    onAppInfo: () -> Unit
) {
    val iconBitmap by produceState<Bitmap?>(initialValue = null, key1 = app.packageName) {
        value = withContext(Dispatchers.IO) {
            installedAppsRepo.loadAppIcon(app.packageName)?.toBitmapOrNull(96)
        }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outline, RoundedCornerShape(16.dp))
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(44.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center
        ) {
            val resolvedIcon = iconBitmap
            if (resolvedIcon != null) {
                Image(
                    bitmap = resolvedIcon.asImageBitmap(),
                    contentDescription = app.appName,
                    modifier = Modifier.size(38.dp)
                )
            } else {
                Icon(Icons.Filled.Apps, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            }
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = app.appName,
                style = MaterialTheme.typography.bodyLarge.copy(fontWeight = FontWeight.SemiBold),
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${app.packageName} · v${app.versionName}",
                style = MaterialTheme.typography.bodySmall.copy(fontFamily = JetBrainsMonoFamily),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            val sizeLabel = if (app.totalStorageBytes != null) {
                "Total ${formatBytes(app.totalStorageBytes)} (Cache ${formatBytes(app.cacheBytes ?: 0L)})"
            } else if (app.apkSizeBytes > 0L) {
                "APK ${formatBytes(app.apkSizeBytes)}"
            } else {
                "App storage restricted by OS"
            }
            Text(
                text = sizeLabel,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary
            )
        }
        IconButton(onClick = onLaunch) {
            Icon(Icons.Filled.OpenInNew, contentDescription = "Launch ${app.appName}", tint = MaterialTheme.colorScheme.primary)
        }
        IconButton(onClick = onAppInfo) {
            Icon(Icons.Filled.Settings, contentDescription = "App info for ${app.appName}", tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun Drawable.toBitmapOrNull(sizePx: Int): Bitmap? {
    return try {
        if (this is BitmapDrawable && bitmap != null) {
            bitmap
        } else {
            val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            setBounds(0, 0, canvas.width, canvas.height)
            draw(canvas)
            bmp
        }
    } catch (_: Exception) {
        null
    }
}
