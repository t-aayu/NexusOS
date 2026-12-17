package com.nexus.prm.ui.settings

import android.Manifest
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexus.prm.callerid.CallerIdPlacementPreferences
import com.nexus.prm.callerid.CallerIdPreferences
import com.nexus.prm.data.AutoBackupManager
import com.nexus.prm.data.DiagnosticsReportBuilder
import com.nexus.prm.data.DiagnosticsSnapshot
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.DirectorySnapshot
import com.nexus.prm.data.OptionalFeatureStore
import java.io.File
import java.nio.charset.StandardCharsets
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun DeveloperDiagnosticsScreen(
  repository: DirectoryRepository,
  autoBackupManager: AutoBackupManager,
  optionalFeatureStore: OptionalFeatureStore,
  onBack: () -> Unit,
  onOpenOptionalFeatures: () -> Unit,
) {
  val context = LocalContext.current
  val systemDark = isSystemInDarkTheme()
  val clipboard = LocalClipboardManager.current
  val scope = rememberCoroutineScope()
  val optionalState by optionalFeatureStore.state.collectAsStateWithLifecycle()
  val profiles by repository.profiles.collectAsStateWithLifecycle()
  val groups by repository.groups.collectAsStateWithLifecycle()

  var refreshToken by remember { mutableIntStateOf(0) }
  var snapshot by remember { mutableStateOf<DiagnosticsSnapshot?>(null) }
  var statusMsg by remember { mutableStateOf<String?>(null) }
  var errorMsg by remember { mutableStateOf<String?>(null) }

  if (!optionalState.developerDiagnosticsEnabled) {
    DisabledOptionalFeaturePage(
      title = "Developer Diagnostics",
      message = "Developer Diagnostics is disabled. You can enable it in Settings \u2192 Optional Features.",
      onBack = onBack,
      onOpenOptionalFeatures = onOpenOptionalFeatures,
    )
    return
  }

  LaunchedEffect(profiles, groups, refreshToken) {
    snapshot = withContext(Dispatchers.IO) {
      val filesDir = context.filesDir
      val dirFile = File(filesDir, "nexus_directory.enc")
      val photosDir = File(filesDir, "photos")
      val photoFiles = photosDir.listFiles()?.filter { it.isFile }.orEmpty()
      val photoFileNames = photoFiles.map { it.name }.toSet()
      val missingPhotoRefs = profiles.count { !it.photoFileName.isNullOrBlank() && it.photoFileName !in photoFileNames }
      val photoBytes = photoFiles.sumOf { it.length() }

      val safetyDir = File(filesDir, "safety_backups")
      val backupFiles = safetyDir.listFiles()?.filter { it.isFile }.orEmpty()

      val backupState = autoBackupManager.getStatusSummary()
      val hasReadContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
      val hasWriteContacts = ContextCompat.checkSelfPermission(context, Manifest.permission.WRITE_CONTACTS) == PackageManager.PERMISSION_GRANTED
      val hasOverlay = AndroidSettings.canDrawOverlays(context)
      val roleHeld = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q || CallerIdPreferences.isRoleHeld(context)

      val granted = buildList {
        if (hasReadContacts) add("READ_CONTACTS")
        if (hasWriteContacts) add("WRITE_CONTACTS")
        if (hasOverlay) add("SYSTEM_ALERT_WINDOW")
        if (roleHeld) add("ROLE_CALL_SCREENING")
      }
      val optional = buildList {
        if (!hasReadContacts) add("READ_CONTACTS")
        if (!hasWriteContacts) add("WRITE_CONTACTS")
        if (!hasOverlay) add("SYSTEM_ALERT_WINDOW")
        if (!roleHeld) add("ROLE_CALL_SCREENING")
      }

      val dm = context.resources.displayMetrics
      val placementSummary = CallerIdPlacementPreferences.formatSummary(context)

      val pkgInfo = runCatching { context.packageManager.getPackageInfo(context.packageName, 0) }.getOrNull()
      val versionName = pkgInfo?.versionName ?: "unknown"
      val versionCode = if (pkgInfo != null) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) pkgInfo.longVersionCode
        else @Suppress("DEPRECATION") pkgInfo.versionCode.toLong()
      } else 0L
      val isDebuggable = (context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE) != 0

      DiagnosticsSnapshot(
        versionName = versionName,
        versionCode = versionCode,
        buildType = if (isDebuggable) "debug" else "release",
        androidVersion = "Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT})",
        deviceModel = "${Build.MANUFACTURER} ${Build.MODEL}",
        schemaVersion = DirectorySnapshot.CURRENT_SCHEMA_VERSION,
        totalContacts = profiles.size,
        totalPhotos = photoFiles.size,
        totalTags = profiles.flatMap { it.tags }.map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct().size,
        totalCategories = profiles.mapNotNull { it.categoryLabel()?.trim()?.lowercase()?.takeIf { c -> c.isNotEmpty() } }.distinct().size,
        totalGroups = groups.size,
        missingPhotoReferences = missingPhotoRefs,
        directoryStorageBytes = if (dirFile.exists()) dirFile.length() else 0L,
        photoStorageBytes = photoBytes,
        autoBackupEnabled = backupState.enabled,
        lastSuccessfulBackupLabel = backupState.lastSuccessEpochMs?.let {
          DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(it))
        } ?: "Never",
        lastBackupFailureCategory = backupState.lastFailureCategory ?: "None",
        backupDestinationAvailable = backupState.destinationConfigured,
        retainedBackupsCount = backupState.retainedCount,
        backupStorageBytes = backupFiles.sumOf { it.length() },
        callerIdEnabled = CallerIdPreferences.isEnabled(context),
        callScreeningRoleHeld = roleHeld,
        contactsPermissionGranted = hasReadContacts,
        overlayPermissionGranted = hasOverlay,
        savedCardPositionSummary = placementSummary,
        screenDimensions = "${dm.widthPixels}x${dm.heightPixels} (${dm.density}x)",
        systemTheme = if (systemDark) "Dark" else "Light",
        lastPresentationResult = CallerIdPlacementPreferences.getLastPresentationResult(context),
        grantedPermissions = granted,
        optionalPermissions = optional,
      )
    }
  }

  val exportTxtLauncher = rememberLauncherForActivityResult(
    ActivityResultContracts.CreateDocument("text/plain"),
  ) { uri ->
    val current = snapshot ?: return@rememberLauncherForActivityResult
    if (uri == null) return@rememberLauncherForActivityResult
    scope.launch {
      runCatching {
        withContext(Dispatchers.IO) {
          val report = DiagnosticsReportBuilder.formatSanitisedReport(current)
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(report.toByteArray(StandardCharsets.UTF_8))
          } ?: error("Could not open destination file.")
        }
      }.onSuccess {
        statusMsg = "Exported sanitised diagnostic report (no personal data included)."
        errorMsg = null
      }.onFailure {
        errorMsg = it.message ?: "Could not export diagnostic report."
      }
    }
  }

  SettingsPage(
    title = "Developer Diagnostics",
    onBack = onBack,
    statusMessage = statusMsg,
    errorMessage = errorMsg,
  ) {
    Text(
      text = "Read-only technical diagnostics. Exported and copied summaries never contain contact names, phone numbers, emails, notes, photographs, or UPSC ranks.",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    val s = snapshot
    if (s != null) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(onClick = { refreshToken++ }, modifier = Modifier.weight(1f)) {
          Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Refresh")
        }
        OutlinedButton(
          onClick = {
            clipboard.setText(AnnotatedString(DiagnosticsReportBuilder.formatSanitisedReport(s)))
            statusMsg = "Copied sanitised diagnostic summary."
          },
          modifier = Modifier.weight(1f),
        ) {
          Icon(Icons.Outlined.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
          Spacer(Modifier.width(4.dp))
          Text("Copy")
        }
      }
      Button(
        onClick = { exportTxtLauncher.launch("NexusOS_Diagnostics.txt") },
        modifier = Modifier.fillMaxWidth(),
      ) {
        Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text("Export sanitised TXT report")
      }

      DiagCard("Application") {
        DiagRow("Version", "${s.versionName} (${s.versionCode})")
        DiagRow("Build type", s.buildType)
        DiagRow("Android", s.androidVersion)
        DiagRow("Device", s.deviceModel)
        DiagRow("Schema version", "${s.schemaVersion}")
      }
      DiagCard("Directory") {
        DiagRow("Contacts", "${s.totalContacts}")
        DiagRow("Photographs", "${s.totalPhotos}")
        DiagRow("Tags", "${s.totalTags}")
        DiagRow("Categories", "${s.totalCategories}")
        DiagRow("Groups", "${s.totalGroups}")
        DiagRow("Missing photo refs", "${s.missingPhotoReferences}")
        DiagRow("Directory storage", DiagnosticsReportBuilder.formatBytes(s.directoryStorageBytes))
        DiagRow("Photo storage", DiagnosticsReportBuilder.formatBytes(s.photoStorageBytes))
      }
      DiagCard("Backup") {
        DiagRow("Auto backup", if (s.autoBackupEnabled) "Enabled" else "Disabled")
        DiagRow("Last success", s.lastSuccessfulBackupLabel)
        DiagRow("Last failure", s.lastBackupFailureCategory)
        DiagRow("Destination set", if (s.backupDestinationAvailable) "Yes" else "No")
        DiagRow("Retained backups", "${s.retainedBackupsCount}")
      }
      DiagCard("Caller ID") {
        DiagRow("Caller ID", if (s.callerIdEnabled) "Enabled" else "Off")
        DiagRow("Screening role", if (s.callScreeningRoleHeld) "Held" else "Not held")
        DiagRow("Contacts permission", if (s.contactsPermissionGranted) "Granted" else "Not granted")
        DiagRow("Overlay permission", if (s.overlayPermissionGranted) "Granted" else "Not granted")
        DiagRow("Saved position", s.savedCardPositionSummary)
        DiagRow("Screen", s.screenDimensions)
        DiagRow("System theme", s.systemTheme)
        DiagRow("Last presentation", s.lastPresentationResult)
      }
      DiagCard("Permissions") {
        DiagRow("Granted", s.grantedPermissions.joinToString(", ").ifEmpty { "None" })
        DiagRow("Optional / not granted", s.optionalPermissions.joinToString(", ").ifEmpty { "None" })
      }
    }
  }
}

@Composable
internal fun DisabledOptionalFeaturePage(
  title: String,
  message: String,
  onBack: () -> Unit,
  onOpenOptionalFeatures: () -> Unit,
) {
  SettingsPage(title = title, onBack = onBack) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(vertical = 24.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Icon(
        Icons.Outlined.Info,
        contentDescription = null,
        modifier = Modifier.size(48.dp),
        tint = MaterialTheme.colorScheme.primary,
      )
      Text(message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Button(onClick = onOpenOptionalFeatures, modifier = Modifier.fillMaxWidth()) {
        Text("Open Settings")
      }
      OutlinedButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
        Text("Back")
      }
    }
  }
}

@Composable
private fun DiagCard(title: String, content: @Composable () -> Unit) {
  Card(
    modifier = Modifier.fillMaxWidth(),
    shape = RoundedCornerShape(16.dp),
    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
  ) {
    Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
      Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.primary)
      content()
    }
  }
}

@Composable
private fun DiagRow(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(0.45f))
    Text(value, style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.Medium, modifier = Modifier.weight(0.55f))
  }
}
