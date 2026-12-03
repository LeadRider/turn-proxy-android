package com.vkturn.proxy.ui.screens.connectionmode

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.vkturn.proxy.R
import com.vkturn.proxy.ui.components.SectionLabel
import com.vkturn.proxy.ui.components.SettingsCard
import com.vkturn.proxy.ui.components.SettingsFieldSlot
import com.vkturn.proxy.ui.components.SettingsRowDivider
import com.vkturn.proxy.ui.components.SettingsSwitchRow
import com.vkturn.proxy.ui.util.redact

/** Параметры сервера Hysteria2: адрес, пароль, SNI и проверка сертификата. */
@Composable
internal fun HysteriaConfigCard(
    server: String,
    onServer: (String) -> Unit,
    password: String,
    onPassword: (String) -> Unit,
    serverName: String,
    onServerName: (String) -> Unit,
    pin: String,
    onPin: (String) -> Unit,
    insecure: Boolean,
    onInsecure: (Boolean) -> Unit,
    privacyMode: Boolean,
) {
    SectionLabel(stringResource(R.string.connection_config_section))
    SettingsCard {
        SettingsFieldSlot {
            OutlinedTextField(
                value = server.redact(privacyMode),
                onValueChange = { if (!privacyMode) onServer(it) },
                label = { Text(stringResource(R.string.hysteria_server_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                readOnly = privacyMode
            )
            OutlinedTextField(
                value = password,
                onValueChange = { if (!privacyMode) onPassword(it) },
                label = { Text(stringResource(R.string.hysteria_password_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                readOnly = privacyMode,
                visualTransformation = PasswordVisualTransformation()
            )
            OutlinedTextField(
                value = serverName.redact(privacyMode),
                onValueChange = { if (!privacyMode) onServerName(it) },
                label = { Text(stringResource(R.string.hysteria_server_name_label)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                readOnly = privacyMode
            )
            OutlinedTextField(
                value = pin.redact(privacyMode),
                onValueChange = { if (!privacyMode) onPin(it) },
                label = { Text(stringResource(R.string.hysteria_pin_label)) },
                supportingText = { Text(stringResource(R.string.hysteria_pin_desc)) },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                readOnly = privacyMode
            )
        }
        SettingsRowDivider()
        SettingsSwitchRow(
            title = stringResource(R.string.hysteria_insecure_title),
            subtitle = stringResource(R.string.hysteria_insecure_desc),
            checked = insecure,
            onCheckedChange = { if (!privacyMode) onInsecure(it) }
        )
    }
}
