package com.nexus.prm.data

data class DiagnosticsSnapshot(
  // Application
  val versionName: String,
  val versionCode: Long,
  val buildType: String,
  val androidVersion: String,
  val deviceModel: String,
  val schemaVersion: Int,
  // Directory (counts and sizes ONLY — never personal data)
  val totalContacts: Int,
  val totalPhotos: Int,
  val totalTags: Int,
  val totalCategories: Int,
  val totalGroups: Int,
  val missingPhotoReferences: Int,
  val directoryStorageBytes: Long,
  val photoStorageBytes: Long,
  // Backup
  val autoBackupEnabled: Boolean,
  val lastSuccessfulBackupLabel: String,
  val lastBackupFailureCategory: String,
  val backupDestinationAvailable: Boolean,
  val retainedBackupsCount: Int,
  val backupStorageBytes: Long,
  // Caller ID
  val callerIdEnabled: Boolean,
  val callScreeningRoleHeld: Boolean,
  val contactsPermissionGranted: Boolean,
  val overlayPermissionGranted: Boolean,
  val savedCardPositionSummary: String,
  val screenDimensions: String,
  val systemTheme: String,
  val lastPresentationResult: String,
  // Permissions
  val grantedPermissions: List<String>,
  val optionalPermissions: List<String>,
)

object DiagnosticsReportBuilder {
  fun formatBytes(bytes: Long): String {
    if (bytes < 1024L) return "$bytes B"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return String.format(java.util.Locale.US, "%.1f KB", kb)
    val mb = kb / 1024.0
    return String.format(java.util.Locale.US, "%.2f MB", mb)
  }

  /**
   * Produces a strictly sanitised plain-text diagnostic report containing zero
   * contact names, phone numbers, emails, notes, ranks, or raw account identifiers.
   */
  fun formatSanitisedReport(snapshot: DiagnosticsSnapshot): String = buildString {
    appendLine("NexusOS Sanitised Diagnostic Report")
    appendLine("====================================")
    appendLine()
    appendLine("[Application]")
    appendLine("Version: ${snapshot.versionName} (${snapshot.versionCode})")
    appendLine("Build type: ${snapshot.buildType}")
    appendLine("Android version: ${snapshot.androidVersion}")
    appendLine("Device: ${snapshot.deviceModel}")
    appendLine("Directory schema version: ${snapshot.schemaVersion}")
    appendLine()
    appendLine("[Directory]")
    appendLine("Total contacts: ${snapshot.totalContacts}")
    appendLine("Total photographs: ${snapshot.totalPhotos}")
    appendLine("Total tags: ${snapshot.totalTags}")
    appendLine("Total categories: ${snapshot.totalCategories}")
    appendLine("Total groups: ${snapshot.totalGroups}")
    appendLine("Missing photograph references: ${snapshot.missingPhotoReferences}")
    appendLine("Directory storage: ${formatBytes(snapshot.directoryStorageBytes)}")
    appendLine("Photograph storage: ${formatBytes(snapshot.photoStorageBytes)}")
    appendLine()
    appendLine("[Backup]")
    appendLine("Automatic backup enabled: ${snapshot.autoBackupEnabled}")
    appendLine("Last successful backup: ${snapshot.lastSuccessfulBackupLabel}")
    appendLine("Last backup failure category: ${snapshot.lastBackupFailureCategory}")
    appendLine("Backup destination available: ${snapshot.backupDestinationAvailable}")
    appendLine("Retained automatic backups: ${snapshot.retainedBackupsCount}")
    appendLine("Backup storage: ${formatBytes(snapshot.backupStorageBytes)}")
    appendLine()
    appendLine("[Caller ID]")
    appendLine("Caller ID enabled: ${snapshot.callerIdEnabled}")
    appendLine("Call screening role held: ${snapshot.callScreeningRoleHeld}")
    appendLine("Contacts permission: ${snapshot.contactsPermissionGranted}")
    appendLine("Overlay permission: ${snapshot.overlayPermissionGranted}")
    appendLine("Saved card position: ${snapshot.savedCardPositionSummary}")
    appendLine("Screen dimensions: ${snapshot.screenDimensions}")
    appendLine("System theme: ${snapshot.systemTheme}")
    appendLine("Last presentation result: ${snapshot.lastPresentationResult}")
    appendLine()
    appendLine("[Permissions]")
    appendLine("Granted: ${snapshot.grantedPermissions.joinToString(", ").ifEmpty { "None" }}")
    appendLine("Optional / not granted: ${snapshot.optionalPermissions.joinToString(", ").ifEmpty { "None" }}")
  }
}
