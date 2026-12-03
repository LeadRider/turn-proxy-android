package com.vkturn.proxy.domain.server

import android.content.Context
import com.vkturn.proxy.data.config.SshConfig
import com.vkturn.proxy.data.control.HysteriaData
import com.vkturn.proxy.data.control.ProbeData
import com.vkturn.proxy.domain.ssh.SSHManager

class ServerSetupRepository(context: Context, private val ssh: SSHManager) {

    private val control = ServerControl(context, ssh)

    val lastSeenFingerprint: String? get() = ssh.lastSeenFingerprint

    suspend fun detectRootMode(cfg: SshConfig): String? = control.detectRootMode(cfg)

    suspend fun probe(cfg: SshConfig): Result<ProbeData> =
        control.run(cfg, ServerCommand.Probe).requireData<ProbeData>()

    suspend fun apply(cfg: SshConfig, opts: ApplyOptions): Result<ApplyResult> =
        control.run(cfg, ServerCommand.Apply(opts)).applyResult()

    suspend fun hysteriaShow(cfg: SshConfig): Result<HysteriaData> =
        control.run(cfg, ServerCommand.HysteriaShow).requireData<HysteriaData>()

    suspend fun hysteriaInstall(cfg: SshConfig, host: String): Result<HysteriaData> =
        control.run(cfg, ServerCommand.HysteriaInstall(host)).requireData<HysteriaData>()

    /** Снос FreeTurn, нашего ft-wg0 и каталога установки; чужой WG скрипт не трогает. */
    suspend fun uninstall(cfg: SshConfig): Result<Unit> =
        control.run(cfg, ServerCommand.Uninstall).asUnit()
}
