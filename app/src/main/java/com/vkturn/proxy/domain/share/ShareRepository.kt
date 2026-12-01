package com.vkturn.proxy.domain.share

import android.content.Context
import com.vkturn.proxy.data.config.SshConfig
import com.vkturn.proxy.data.control.ClientData
import com.vkturn.proxy.data.control.ClientListData
import com.vkturn.proxy.data.control.decodeBase64
import com.vkturn.proxy.data.server.ServerBackend
import com.vkturn.proxy.data.share.ShareInfo
import com.vkturn.proxy.data.share.SharedClient
import com.vkturn.proxy.domain.server.ServerCommand
import com.vkturn.proxy.domain.server.ServerControl
import com.vkturn.proxy.domain.server.asUnit
import com.vkturn.proxy.domain.server.requireData
import com.vkturn.proxy.domain.ssh.SSHManager

class ShareRepository(context: Context, ssh: SSHManager) {

    private val control = ServerControl(context, ssh)

    data class Snapshot(val info: ShareInfo, val clients: List<SharedClient>)

    /** [wgConf] null - у клиента нет пира (чужой VPN): в ссылку идёт только FreeTurn-часть. */
    data class Access(val client: SharedClient, val wgConf: String?)

    suspend fun list(cfg: SshConfig): Result<Snapshot> =
        control.run(cfg, ServerCommand.ClientList)
            .requireData<ClientListData>()
            .map { d ->
                val s = d.share
                Snapshot(
                    info = ShareInfo(
                        mode = s.mode,
                        obfProfile = s.obfProfile,
                        obfKey = s.obfKey,
                        wgBackend = s.backend == ServerBackend.NEW
                    ),
                    clients = SharedClient.list(d)
                )
            }

    suspend fun add(cfg: SshConfig, name: String): Result<Access> =
        control.run(cfg, ServerCommand.ClientAdd(name)).requireData<ClientData>().map(::access)

    suspend fun conf(cfg: SshConfig, name: String): Result<Access> =
        control.run(cfg, ServerCommand.ClientConf(name)).requireData<ClientData>().map(::access)

    suspend fun remove(cfg: SshConfig, name: String): Result<Unit> =
        control.run(cfg, ServerCommand.ClientRemove(name)).asUnit()

    private fun access(d: ClientData) = Access(SharedClient.from(d.client), decodeBase64(d.confB64))

    companion object {
        /** = valid_name в install.sh: имя - ключ на сервере и имя файлов клиента. */
        private val NAME = Regex("^[A-Za-z0-9][A-Za-z0-9._-]{0,31}$")

        fun isValidName(name: String): Boolean = NAME.matches(name)
    }
}
