package com.nexus.prm

import android.app.Application
import com.nexus.prm.data.AutoBackupManager
import com.nexus.prm.data.AutoImportIgnoreStore
import com.nexus.prm.data.DirectoryRepository
import com.nexus.prm.data.KeystoreStorageCrypto
import com.nexus.prm.data.LocalDirectoryRepository
import com.nexus.prm.data.OptionalFeatureStore
import com.nexus.prm.data.SharedPreferencesAutoImportIgnoreStore
import com.nexus.prm.data.SharedPreferencesOptionalFeatureStore
import com.nexus.prm.data.export.AndroidContactsExporter
import com.nexus.prm.data.export.AndroidContactsGateway
import com.nexus.prm.data.export.AndroidContactsProviderGateway
import com.nexus.prm.data.export.AndroidExportHistoryStore
import com.nexus.prm.data.export.SharedPreferencesExportHistoryStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class NexusApp : Application() {
  val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

  private val storageCrypto by lazy { KeystoreStorageCrypto() }

  val directoryRepository: DirectoryRepository by lazy {
    LocalDirectoryRepository(
      filesDir = filesDir,
      crypto = storageCrypto,
    )
  }

  val autoBackupManager: AutoBackupManager by lazy {
    AutoBackupManager(
      context = applicationContext,
      filesDir = filesDir,
      crypto = storageCrypto,
      repository = directoryRepository,
    )
  }

  val autoImportIgnoreStore: AutoImportIgnoreStore by lazy {
    SharedPreferencesAutoImportIgnoreStore(applicationContext)
  }

  val optionalFeatureStore: OptionalFeatureStore by lazy {
    SharedPreferencesOptionalFeatureStore(applicationContext)
  }

  val androidExportHistoryStore: AndroidExportHistoryStore by lazy {
    SharedPreferencesExportHistoryStore(applicationContext)
  }

  val androidContactsGateway: AndroidContactsGateway by lazy {
    AndroidContactsProviderGateway(applicationContext)
  }

  val androidContactsExporter: AndroidContactsExporter by lazy {
    AndroidContactsExporter(
      repository = directoryRepository,
      gateway = androidContactsGateway,
      historyStore = androidExportHistoryStore,
    )
  }
}
