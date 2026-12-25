package com.mcandroid.launcher.ui.home

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.mcandroid.launcher.R
import java.util.Locale
import kotlin.math.roundToInt

/**
 * Главный экран лаунчера: заголовок, версия нативного моста,
 * настройки профиля (никнейм) и выделения ОЗУ.
 */
@Composable
fun HomeScreen(
    modifier: Modifier = Modifier,
    onLaunchGame: (() -> Unit)? = null,
    viewModel: HomeViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsState()

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 24.dp, vertical = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = stringResource(R.string.app_name),
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = stringResource(R.string.home_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )

        Spacer(modifier = Modifier.height(20.dp))

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primaryContainer
        ) {
            Text(
                text = stringResource(R.string.home_native_bridge, state.bridgeVersion),
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onPrimaryContainer
            )
        }

        Spacer(modifier = Modifier.height(28.dp))

        SettingsCard(title = stringResource(R.string.settings_profile_title)) {
            OutlinedTextField(
                value = state.nickname,
                onValueChange = viewModel::onNicknameChange,
                modifier = Modifier.fillMaxWidth(),
                label = { Text(stringResource(R.string.settings_nickname_label)) },
                singleLine = true,
                supportingText = {
                    Text(
                        text = stringResource(
                            R.string.settings_nickname_counter,
                            state.nickname.length,
                            HomeViewModel.NICKNAME_MAX_LENGTH
                        )
                    )
                }
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        SettingsCard(title = stringResource(R.string.settings_ram_title)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = stringResource(
                        R.string.settings_ram_value,
                        state.ramMiB
                    ),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.SemiBold
                )
            }
            Spacer(modifier = Modifier.height(8.dp))
            Slider(
                value = state.ramMiB.toFloat(),
                onValueChange = { viewModel.onRamChange(it.roundToInt()) },
                modifier = Modifier.fillMaxWidth(),
                valueRange = HomeViewModel.RAM_MIN_MIB.toFloat()..HomeViewModel.RAM_MAX_MIB.toFloat(),
                steps = ((HomeViewModel.RAM_MAX_MIB - HomeViewModel.RAM_MIN_MIB) / HomeViewModel.RAM_STEP_MIB) - 1
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = stringResource(R.string.settings_ram_min),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Text(
                    text = stringResource(R.string.settings_ram_max),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        VersionSection(
            version = state.version,
            onOpenPicker = viewModel::onVersionPickerOpen,
            onSelect = viewModel::onSelectVersion,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        InstallSection(
            install = state.install,
            onInstall = viewModel::onInstallFiles,
            modifier = Modifier.fillMaxWidth()
        )

        Spacer(modifier = Modifier.height(16.dp))

        RuntimeSection(
            runtime = state.runtime,
            onInstall = viewModel::onInstallRuntime,
            modifier = Modifier.fillMaxWidth()
        )

        if (onLaunchGame != null && state.nickname.isNotBlank()) {
            Spacer(modifier = Modifier.height(28.dp))
            Button(
                onClick = onLaunchGame,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(stringResource(R.string.game_launch))
            }
            Spacer(modifier = Modifier.height(8.dp))
            Text(
                text = stringResource(R.string.game_launch_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/* ============================== секция выбора версии ============================== */

@Composable
private fun VersionSection(
    version: VersionUiState,
    onOpenPicker: () -> Unit,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    var pickerOpen by remember { mutableStateOf(false) }

    SettingsCard(title = stringResource(R.string.version_title), modifier = modifier) {
        Text(
            text = if (version.selected.isEmpty()) {
                stringResource(R.string.version_latest_row)
            } else {
                version.selected
            },
            style = MaterialTheme.typography.titleMedium
        )
        Spacer(modifier = Modifier.height(4.dp))
        Text(
            text = if (version.isSelectedInstalled()) {
                stringResource(R.string.version_installed_badge)
            } else {
                stringResource(R.string.version_not_installed)
            },
            style = MaterialTheme.typography.bodySmall,
            color = if (version.isSelectedInstalled()) {
                MaterialTheme.colorScheme.primary
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            }
        )
        Spacer(modifier = Modifier.height(12.dp))
        OutlinedButton(
            onClick = {
                pickerOpen = true
                onOpenPicker()
            },
            modifier = Modifier.fillMaxWidth()
        ) {
            Text(stringResource(R.string.version_pick))
        }
    }

    if (pickerOpen) {
        VersionPickerDialog(
            version = version,
            onSelect = { selectedId ->
                onSelect(selectedId)
                pickerOpen = false
            },
            onDismiss = { pickerOpen = false }
        )
    }
}

@Composable
private fun VersionPickerDialog(
    version: VersionUiState,
    onSelect: (String) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.version_picker_title)) },
        text = {
            when {
                version.pickerLoading && version.available.isEmpty() -> {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator()
                    }
                }

                version.pickerError != null && version.available.isEmpty() -> {
                    Text(
                        text = version.pickerError.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                else -> {
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 440.dp)
                    ) {
                        version.pickerError?.let { error ->
                            item(key = "error") {
                                Text(
                                    text = error,
                                    color = MaterialTheme.colorScheme.error,
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                            }
                        }
                        item(key = "latest") {
                            VersionRow(
                                title = stringResource(R.string.version_latest_row),
                                subtitle = stringResource(R.string.version_latest_hint),
                                isSelected = version.selected.isEmpty(),
                                onClick = { onSelect("") }
                            )
                        }
                        if (version.installed.isNotEmpty()) {
                            item(key = "header-installed") {
                                PickerHeader(stringResource(R.string.version_section_installed))
                            }
                            items(version.installed, key = { "installed:${it.id}" }) { item ->
                                val typeText = typeLabel(item.type)
                                val installedText =
                                    stringResource(R.string.version_installed_badge)
                                        .lowercase(Locale.getDefault())
                                val noJarText = stringResource(R.string.version_no_jar)
                                VersionRow(
                                    title = item.id,
                                    subtitle = if (item.hasJar) {
                                        "$typeText · $installedText"
                                    } else {
                                        "$typeText · $noJarText"
                                    },
                                    isSelected = version.selected == item.id,
                                    onClick = { onSelect(item.id) }
                                )
                            }
                        }
                        if (version.available.isNotEmpty()) {
                            item(key = "header-available") {
                                PickerHeader(stringResource(R.string.version_section_available))
                            }
                            items(version.available, key = { "available:${it.id}" }) { item ->
                                val installedNow = version.installed.any {
                                    it.id == item.id && it.hasJar
                                }
                                val typeText = typeLabel(item.type)
                                val subtitle = if (installedNow) {
                                    val installedText =
                                        stringResource(R.string.version_installed_badge)
                                            .lowercase(Locale.getDefault())
                                    "$typeText · $installedText"
                                } else {
                                    typeText
                                }
                                VersionRow(
                                    title = item.id,
                                    subtitle = subtitle,
                                    isSelected = version.selected == item.id,
                                    onClick = { onSelect(item.id) }
                                )
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.version_picker_close))
            }
        }
    )
}

@Composable
private fun PickerHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.primary,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun VersionRow(
    title: String,
    subtitle: String,
    isSelected: Boolean,
    onClick: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(vertical = 8.dp, horizontal = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (isSelected) {
            Spacer(modifier = Modifier.width(8.dp))
            Text(
                text = "✓",
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}

/** Человекочитаемый тип версии из JSON профиля. */
@Composable
private fun typeLabel(type: String?): String = when (type) {
    "release" -> stringResource(R.string.version_type_release)
    "snapshot" -> stringResource(R.string.version_type_snapshot)
    "old_alpha", "old_beta" -> stringResource(R.string.version_type_old)
    else -> type ?: ""
}

@Composable
private fun RuntimeSection(
    runtime: RuntimeUiState,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (runtime) {
        is RuntimeUiState.Idle -> {
            Button(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.runtime_button))
            }
        }

        is RuntimeUiState.Running -> {
            val fraction = runtime.fraction
            if (fraction == null) {
                LinearProgressIndicator(modifier = modifier)
            } else {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = modifier
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = when (runtime.stage) {
                    RuntimeUiState.Stage.MANIFEST ->
                        stringResource(R.string.runtime_stage_manifest)

                    RuntimeUiState.Stage.DOWNLOAD ->
                        if (runtime.bytesTotal > 0) {
                            stringResource(
                                R.string.runtime_stage_download,
                                runtime.componentId,
                                formatBytes(runtime.bytesDone),
                                formatBytes(runtime.bytesTotal)
                            )
                        } else {
                            stringResource(
                                R.string.runtime_stage_download_raw,
                                runtime.componentId
                            )
                        }

                    RuntimeUiState.Stage.EXTRACT ->
                        stringResource(
                            R.string.runtime_stage_extract,
                            runtime.componentId,
                            runtime.filesExtracted
                        )
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = {}, enabled = false, modifier = modifier) {
                Text(stringResource(R.string.runtime_running))
            }
        }

        is RuntimeUiState.Ready -> {
            Text(
                text = stringResource(R.string.runtime_ready, runtime.jreId),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.runtime_button_update))
            }
        }

        is RuntimeUiState.Failed -> {
            Text(
                text = stringResource(R.string.runtime_failed, runtime.message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.runtime_button_retry))
            }
        }
    }
}

@Composable
private fun InstallSection(
    install: InstallUiState,
    onInstall: () -> Unit,
    modifier: Modifier = Modifier
) {
    when (install) {
        is InstallUiState.Idle -> {
            Button(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.install_button))
            }
        }

        is InstallUiState.Running -> {
            val fraction = install.fraction
            if (fraction == null) {
                LinearProgressIndicator(modifier = modifier)
            } else {
                LinearProgressIndicator(
                    progress = { fraction },
                    modifier = modifier
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Text(
                text = when (install.stage) {
                    InstallUiState.Stage.MANIFEST -> stringResource(R.string.stage_manifest)
                    InstallUiState.Stage.PROFILE ->
                        stringResource(R.string.stage_profile, install.versionId)

                    InstallUiState.Stage.CLIENT -> stringResource(R.string.stage_client)
                    InstallUiState.Stage.LIBRARIES ->
                        stringResource(
                            R.string.stage_libraries,
                            install.itemIndex,
                            install.itemCount
                        )

                    InstallUiState.Stage.ASSET_INDEX ->
                        stringResource(R.string.stage_asset_index)

                    InstallUiState.Stage.ASSETS ->
                        stringResource(
                            R.string.stage_assets,
                            install.itemIndex,
                            install.itemCount
                        )

                    InstallUiState.Stage.LOGGING ->
                        stringResource(R.string.stage_logging)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            if (install.bytesTotal > 0 &&
                (install.stage == InstallUiState.Stage.CLIENT ||
                    install.stage == InstallUiState.Stage.ASSETS)
            ) {
                Spacer(modifier = Modifier.height(4.dp))
                Text(
                    text = stringResource(
                        R.string.install_detail_bytes,
                        formatBytes(install.bytesDone),
                        formatBytes(install.bytesTotal)
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = {}, enabled = false, modifier = modifier) {
                Text(stringResource(R.string.install_running))
            }
        }

        is InstallUiState.Ready -> {
            Text(
                text = stringResource(R.string.install_ready, install.versionId),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(12.dp))
            OutlinedButton(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.install_button_update))
            }
        }

        is InstallUiState.Failed -> {
            Text(
                text = stringResource(R.string.install_failed, install.message),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.error
            )
            Spacer(modifier = Modifier.height(12.dp))
            Button(onClick = onInstall, modifier = modifier) {
                Text(stringResource(R.string.install_button_retry))
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 Б"
    val units = arrayOf("Б", "КБ", "МБ", "ГБ")
    var value = bytes.toDouble()
    var unitIndex = 0
    while (value >= 1024.0 && unitIndex < units.size - 1) {
        value /= 1024.0
        unitIndex++
    }
    return if (unitIndex == 0) {
        "$bytes ${units[0]}"
    } else {
        String.format(Locale.US, "%.1f %s", value, units[unitIndex])
    }
}

@Composable
private fun SettingsCard(
    title: String,
    modifier: Modifier = Modifier,
    content: @Composable ColumnScope.() -> Unit
) {
    Card(
        modifier = modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
        ),
        shape = MaterialTheme.shapes.large
    ) {
        Column(modifier = Modifier.padding(20.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Medium
            )
            Spacer(modifier = Modifier.height(14.dp))
            content()
        }
    }
}
