package com.vkturn.proxy.di

import com.vkturn.proxy.data.AppPreferences
import com.vkturn.proxy.domain.backup.BackupManager
import com.vkturn.proxy.domain.update.AppUpdater
import com.vkturn.proxy.domain.share.LinkImportBus
import com.vkturn.proxy.domain.proxy.PingMeter
import com.vkturn.proxy.domain.proxy.ProxyEngine
import com.vkturn.proxy.domain.proxy.ProxyLog
import com.vkturn.proxy.domain.proxy.ProxyOrchestrator
import com.vkturn.proxy.domain.proxy.ProxyServiceLauncher
import com.vkturn.proxy.domain.proxy.ProxyStore
import com.vkturn.proxy.domain.proxy.VkSessionVerifier
import com.vkturn.proxy.domain.proxy.VkVerifier
import com.vkturn.proxy.service.AndroidProxyServiceLauncher
import com.vkturn.proxy.domain.ssh.SSHManager
import com.vkturn.proxy.domain.server.ServerSetupRepository
import com.vkturn.proxy.domain.share.ShareRepository
import com.vkturn.proxy.domain.ssh.SshRepository
import com.vkturn.proxy.viewmodel.share.ImportViewModel
import com.vkturn.proxy.viewmodel.proxy.ProxyViewModel
import com.vkturn.proxy.viewmodel.proxy.VkAuthViewModel
import com.vkturn.proxy.viewmodel.server.ServerSetupViewModel
import com.vkturn.proxy.viewmodel.server.ServerViewModel
import com.vkturn.proxy.viewmodel.settings.SettingsViewModel
import com.vkturn.proxy.viewmodel.settings.BackupViewModel
import com.vkturn.proxy.viewmodel.server.ServerConfigViewModel
import com.vkturn.proxy.viewmodel.share.ShareViewModel
import com.vkturn.proxy.ui.util.AndroidHaptics
import com.vkturn.proxy.viewmodel.Haptics
import org.koin.android.ext.koin.androidContext
import org.koin.core.module.dsl.viewModel
import org.koin.core.module.dsl.viewModelOf
import org.koin.dsl.module
import java.io.File

val appModule = module {
    single { AppPreferences(androidContext()) }
    single { ProxyStore() }
    single { PingMeter(androidContext()) }
    single<VkVerifier> { VkSessionVerifier(androidContext()) }
    single { ProxyLog(File(androidContext().filesDir, "logs")) }
    single<ProxyServiceLauncher> { AndroidProxyServiceLauncher(androidContext(), get(), get()) }
    // Ядро одно на процесс: сессия переживает пересоздание сервиса.
    // noBackupFilesDir: состояние ядра приватное и не должно уезжать в облачный бэкап.
    single { ProxyEngine(androidContext().noBackupFilesDir.absolutePath, get(), get()) }
    // factory: каждому потребителю свой SSHManager - lastSeenFingerprint (TOFU) не должен
    // делиться между живой сессией и мастером/шарингом.
    factory { SSHManager() }
    single { SshRepository(androidContext(), get()) }
    single { AppUpdater(androidContext()) }
    single { BackupManager(get()) }
    single { ProxyOrchestrator(get(), get(), get()) }
    // factory: своя SSH-сессия на каждый прогон мастера, живой SshRepository не трогаем.
    factory { ServerSetupRepository(androidContext(), get()) }
    // factory по той же причине: SSH-операции шаринга не делят сессию с активным сервером.
    factory { ShareRepository(androidContext(), get()) }
    single { LinkImportBus() }
    single<Haptics> { AndroidHaptics(androidContext()) }

    viewModelOf(::ProxyViewModel)
    viewModel { VkAuthViewModel(get(), get(), get(), get(), get()) }
    viewModelOf(::ServerViewModel)
    viewModelOf(::SettingsViewModel)
    viewModelOf(::ServerConfigViewModel)
    viewModelOf(::BackupViewModel)
    viewModelOf(::ServerSetupViewModel)
    viewModelOf(::ShareViewModel)
    viewModelOf(::ImportViewModel)
}
