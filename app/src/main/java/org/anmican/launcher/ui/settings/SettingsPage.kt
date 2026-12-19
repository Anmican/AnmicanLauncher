/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import android.app.Application
import android.app.LocaleManager
import android.os.Build
import android.os.LocaleList
import androidx.annotation.RequiresApi
import androidx.annotation.StringRes
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import org.anmican.launcher.R
import org.anmican.launcher.BuildConfig
import org.anmican.launcher.LauncherUpdates
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.platform.LocalUriHandler
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.components.jre.JreComponentManager
import org.anmican.launcher.components.natives.NativeComponentManager
import org.anmican.launcher.components.layout.ControlLayoutManager
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.download.DownloadSource
import org.anmican.launcher.settings.RuntimeGameSettings
import org.anmican.launcher.settings.Settings
import org.anmican.launcher.settings.SettingsData
import org.anmican.launcher.ui.LauncherViewModel
import org.anmican.launcher.ui.PageHeader
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.version.GameDirectory

internal enum class SettingsCategory(@StringRes val titleRes: Int) {
    Game(R.string.global_game_settings),
    Controls(R.string.control_layouts),
    Java(R.string.java_runtime),
    Vulkan(R.string.vulkan_drivers),
    Natives(R.string.native_libraries),
    Settings(R.string.launcher_settings),
    About(R.string.about),
}

@Composable
internal fun SettingsPage(
    initial: SettingsCategory,
    vm: LauncherViewModel,
    storageAccess: Boolean,
    onStoragePermission: () -> Unit,
    calibrate: () -> Unit,
) {
    var category by rememberSaveable(initial) { mutableStateOf(initial) }
    val state = rememberSaveableStateHolder()
    val colors = MaterialTheme.colorScheme
    val app = LocalContext.current.applicationContext as Application
    val jreState by remember(app) { JreComponentManager.get(app) }.state.collectAsState()
    val vulkanState by remember(app) { VulkanComponentManager.get(app) }.state.collectAsState()
    val layoutManager = remember(app) { ControlLayoutManager.get(app) }
    val layoutState by layoutManager.state.collectAsState()
    val nativeState by remember(app) { NativeComponentManager.get(app) }.state.collectAsState()
    val natives = remember { NativePageActions() }
    val importJre = rememberJreImporter(vm, jreState.busy)
    val importVulkan = rememberVulkanImporter(vm)
    val importControlLayout = rememberControlLayoutImporter(layoutManager)

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (category in listOf(SettingsCategory.Java, SettingsCategory.Vulkan, SettingsCategory.Controls, SettingsCategory.Natives)) {
            val busy = when (category) {
                SettingsCategory.Natives -> nativeState.busy
                SettingsCategory.Java -> jreState.busy
                SettingsCategory.Vulkan -> vulkanState.busy
                SettingsCategory.Controls -> layoutState.busy
                else -> false
            }
            val loaded = when (category) {
                SettingsCategory.Java -> jreState.loaded
                SettingsCategory.Vulkan -> vulkanState.loaded
                SettingsCategory.Controls -> layoutState.loaded
                else -> true
            }
            val onImport = when (category) {
                SettingsCategory.Natives -> natives::importZip
                SettingsCategory.Java -> importJre
                SettingsCategory.Vulkan -> importVulkan
                SettingsCategory.Controls -> importControlLayout
                else -> ({})
            }
            PageHeader(true, 104) { roomy ->
                if (roomy) {
                    FilledTonalButton(onClick = onImport, enabled = loaded && !busy) {
                        Icon(painterResource(R.drawable.ic_import), null)
                        Spacer(Modifier.width(6.dp))
                        Text(stringResource(R.string.import_label))
                    }
                } else {
                    FilledTonalIconButton(onClick = onImport, enabled = loaded && !busy) {
                        Icon(painterResource(R.drawable.ic_import), stringResource(R.string.import_label))
                    }
                }
                if (category == SettingsCategory.Natives) {
                    val label = stringResource(R.string.download_jna)
                    if (roomy) {
                        FilledTonalButton(onClick = natives::downloadJna, enabled = !busy) {
                            Icon(painterResource(R.drawable.ic_download_mod), null)
                            Spacer(Modifier.width(6.dp))
                            Text(label)
                        }
                    } else {
                        FilledTonalIconButton(onClick = natives::downloadJna, enabled = !busy) {
                            Icon(painterResource(R.drawable.ic_download_mod), label)
                        }
                    }
                }
                if (category == SettingsCategory.Controls) {
                    IconButton(onClick = layoutManager::refresh, enabled = !busy) {
                        Icon(painterResource(R.drawable.ic_refresh), stringResource(R.string.refresh_file_status))
                    }
                }
            }
        } else {
            Spacer(Modifier.height(48.dp))
        }

        BoxWithConstraints(
            Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val wide = maxWidth >= 570.dp * scale
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Column(
                        Modifier
                            .width(156.dp * scale)
                            .fillMaxHeight()
                            .verticalScroll(rememberScrollState()),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        SettingsCategory.entries.forEach { item ->
                            val selected = category == item
                            val container by animateColorAsState(
                                if (selected) colors.primaryContainer else colors.surfaceContainerLow,
                                tween(160),
                                label = "settingsTabContainer",
                            )
                            val content by animateColorAsState(
                                if (selected) colors.onPrimaryContainer else colors.onSurface,
                                tween(160),
                                label = "settingsTabContent",
                            )
                            Surface(
                                selected = selected,
                                onClick = { category = item },
                                shape = MaterialTheme.shapes.medium,
                                color = container,
                                contentColor = content,
                            ) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .heightIn(min = 48.dp)
                                        .padding(horizontal = 16.dp),
                                    contentAlignment = Alignment.CenterStart,
                                ) {
                                    Text(
                                        stringResource(item.titleRes),
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(4.dp))
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxHeight()
                    ) {
                        SettingsCategoryBody(
                            state,
                            category,
                            vm,
                            layoutManager,
                            natives,
                            storageAccess,
                            onStoragePermission,
                            calibrate
                        )
                    }
                }
            } else {
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        SettingsCategory.entries.forEach { item ->
                            FilterChip(
                                selected = category == item,
                                onClick = { category = item },
                                label = { Text(stringResource(item.titleRes)) },
                            )
                        }
                    }
                    Box(
                        Modifier
                            .weight(1f)
                            .fillMaxWidth()
                    ) {
                        SettingsCategoryBody(
                            state,
                            category,
                            vm,
                            layoutManager,
                            natives,
                            storageAccess,
                            onStoragePermission,
                            calibrate
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsCategoryBody(
    state: SaveableStateHolder,
    category: SettingsCategory,
    vm: LauncherViewModel,
    layoutManager: ControlLayoutManager,
    natives: NativePageActions,
    storageAccess: Boolean,
    onStoragePermission: () -> Unit,
    calibrate: () -> Unit,
) {
    state.SaveableStateProvider(category) {
        when (category) {
            SettingsCategory.Game -> DefaultGameSettingsPage(calibrate)
            SettingsCategory.Controls -> ControlLayoutManagementPage(layoutManager)
            SettingsCategory.Java -> JreManagementPage(vm)
            SettingsCategory.Vulkan -> VulkanManagementPage(vm)
            SettingsCategory.Natives -> NativePackagesPage(natives)
            SettingsCategory.Settings -> DownloadSourceSettings()
            SettingsCategory.About -> DirectorySettings(storageAccess, onStoragePermission)
        }
    }
}

@Composable
private fun DirectorySettings(storageAccess: Boolean, onStoragePermission: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        val saved = loadedSettings() ?: return@Column
        val scope = LocalLifecycleOwner.current.lifecycleScope
        val root = LocalContext.current.getExternalFilesDir(null)?.toPath()
        val current = saved.version.gameDirectory.orEmpty()
        var path by rememberSaveable(current) { mutableStateOf(current) }
        val error = if (root == null) stringResource(R.string.external_app_storage_unavailable) else runCatching {
            GameDirectory.layout(root, path.trim())
        }.exceptionOrNull()?.message

        Panel {
            Text(stringResource(R.string.instance_folder), style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(
                value = path,
                onValueChange = { path = it },
                singleLine = true,
                label = { Text(stringResource(R.string.instance_folder_hint)) },
                supportingText = { Text(error ?: stringResource(R.string.default_instance_path, root.toString())) },
                isError = error != null,
                modifier = Modifier.fillMaxWidth(),
                trailingIcon = {
                    if (path != current) TextButton(enabled = error == null, onClick = {
                        val directory = path.trim().ifEmpty { null }
                        scope.launch {
                            Settings.updateData {
                                it.copy(
                                    version = it.version.copy(
                                        gameDirectory = directory,
                                        selectedInstanceId = null
                                    )
                                )
                            }
                        }
                    }) { Text(stringResource(R.string.save)) }
                },
            )
            Text(
                stringResource(R.string.instance_folder_warning),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (!storageAccess) {
                Surface(
                    onClick = onStoragePermission,
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.custom_instance_folder),
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Text(
                            stringResource(R.string.allow_all_files_access),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                        )
                    }
                }
            }
        }
        Panel {
            val runtimeState by RuntimeGameSettings.data.collectAsState(initial = null)
            Text(stringResource(R.string.quick_start_and_troubleshooting), style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    appendLine(stringResource(R.string.quick_start_accounts))
                    appendLine(stringResource(R.string.quick_start_environment))
                    appendLine(stringResource(R.string.quick_start_touch))
                    append(stringResource(R.string.quick_start_logs))
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            val alreadyReset = runtimeState?.let {
                !it.menuOnboardingDone && !it.gameplayOnboardingDone && !it.inventoryExitHintShown
            } == true
            TextButton(
                enabled = runtimeState != null && !alreadyReset,
                onClick = {
                    scope.launch {
                        RuntimeGameSettings.updateData {
                            it.copy(
                                menuOnboardingDone = false,
                                gameplayOnboardingDone = false,
                                inventoryExitHintShown = false,
                            )
                        }
                    }
                },
            ) {
                Text(if (alreadyReset) stringResource(R.string.tutorial_reset) else stringResource(R.string.reset_touch_tutorial))
            }
        }
        Panel {
            Text(
                stringResource(R.string.about_launcher),
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                stringResource(R.string.minecraft_disclaimer),
                style = MaterialTheme.typography.bodyMedium
            )
            LauncherUpdateButton()
        }
        Spacer(Modifier.height(4.dp))
    }
}

@Composable
private fun LauncherUpdateButton() {
    val scope = rememberCoroutineScope()
    val handler = LocalUriHandler.current
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf<Int?>(null) }
    val displayVersion = when (BuildConfig.BUILD_TYPE) {
        "dev" -> "${BuildConfig.VERSION_NAME} (Dev)"
        "debug" -> "${BuildConfig.VERSION_NAME} (Debug)"
        else -> BuildConfig.VERSION_NAME
    }
    Text(stringResource(R.string.launcher_version, displayVersion))
    TextButton(enabled = !checking, onClick = {
        checking = true
        status = null
        scope.launch {
            try {
                val url = LauncherUpdates.check(BuildConfig.VERSION_NAME)
                if (url == null) {
                    status = R.string.launcher_up_to_date
                } else {
                    try {
                        handler.openUri(url)
                    } catch (_: IllegalArgumentException) {
                        status = R.string.release_open_failed
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                status = R.string.update_check_failed
            } finally {
                checking = false
            }
        }
    }) {
        Text(stringResource(if (checking) R.string.checking_updates else R.string.check_updates))
    }
    status?.let { Text(stringResource(it), style = MaterialTheme.typography.bodySmall) }
}

@Composable
@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private fun LauncherLanguageSettings() {
    val manager = LocalContext.current.getSystemService(LocaleManager::class.java) ?: return
    var selected by remember(manager) { mutableStateOf(manager.applicationLocales.get(0)?.language.orEmpty()) }
    Panel {
        Text(stringResource(R.string.launcher_language), style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("" to stringResource(R.string.follow_system), "en" to "English", "zh-CN" to "简体中文").forEach { (tag, label) ->
                FilterChip(
                    selected = selected == tag.substringBefore('-'),
                    onClick = {
                        manager.applicationLocales = LocaleList.forLanguageTags(tag)
                        selected = tag.substringBefore('-')
                    },
                    label = { Text(label) },
                )
            }
        }
    }
}

@Composable
private fun LanguageSettings() {
    Panel {
        val scope = LocalLifecycleOwner.current.lifecycleScope
        val saved = loadedSettings() ?: return@Panel
        var draft by rememberSaveable { mutableStateOf<String?>(null) }
        Text(stringResource(R.string.fill_in_game_options), style = MaterialTheme.typography.titleMedium)
        Text(
            stringResource(R.string.fill_game_options_hint),
            style = MaterialTheme.typography.bodySmall,
        )
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.game_language), Modifier.weight(1f))
            Switch(saved.version.autoFillLanguage, { enabled ->
                scope.launch {
                    Settings.updateData {
                        it.copy(
                            version = it.version.copy(
                                autoFillLanguage = enabled
                            )
                        )
                    }
                }
            })
        }
        if (saved.version.autoFillLanguage) {
            val valid = runCatching {
                org.anmican.launcher.version.GameOptions.language(
                    draft ?: saved.version.defaultGameLanguage
                )
            }.isSuccess
            OutlinedTextField(
                value = draft ?: saved.version.defaultGameLanguage,
                onValueChange = { draft = it },
                trailingIcon = {
                    draft?.let { language ->
                        TextButton(enabled = valid, onClick = {
                            scope.launch {
                                Settings.updateData {
                                    it.copy(
                                        version = it.version.copy(
                                            defaultGameLanguage = language
                                        )
                                    )
                                }
                            }
                            draft = null
                        }) { Text(stringResource(R.string.save)) }
                    }
                },
                label = { Text(stringResource(R.string.game_language_code)) },
                supportingText = { Text(if (valid) stringResource(R.string.language_code_hint) else stringResource(R.string.invalid_language_characters)) },
                singleLine = true,
                isError = !valid,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.enable_fullscreen), Modifier.weight(1f))
            Switch(saved.version.autoFillFullscreen, { enabled ->
                scope.launch {
                    Settings.updateData {
                        it.copy(
                            version = it.version.copy(
                                autoFillFullscreen = enabled
                            )
                        )
                    }
                }
            })
        }
    }
}

@Composable
private fun loadedSettings(): SettingsData? {
    val saved by Settings.data.collectAsStateWithLifecycle(initialValue = null)
    if (saved == null) Text(stringResource(R.string.loading_settings))
    return saved
}

@Composable
internal fun DownloadSourceSettings() {
    val scope = LocalLifecycleOwner.current.lifecycleScope
    val state = loadedSettings() ?: return
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            LauncherLanguageSettings()
        }
        Panel {
            Text(stringResource(R.string.download_sources), style = MaterialTheme.typography.titleMedium)
            Text(
                stringResource(R.string.download_source_hint),
                style = MaterialTheme.typography.bodySmall,
            )
            val entries: List<Triple<String, DownloadSource, (DownloadSource) -> Unit>> = listOf(
                Triple(
                    stringResource(R.string.base_game),
                    state.download.game
                ) { source ->
                    scope.launch {
                        Settings.updateData {
                            it.copy(
                                download = it.download.copy(
                                    game = source
                                )
                            )
                        }
                    }
                },
                Triple(
                    "Fabric",
                    state.download.fabric
                ) { source ->
                    scope.launch {
                        Settings.updateData {
                            it.copy(
                                download = it.download.copy(
                                    fabric = source
                                )
                            )
                        }
                    }
                },
                Triple(
                    "NeoForge",
                    state.download.neoForge
                ) { source ->
                    scope.launch {
                        Settings.updateData {
                            it.copy(
                                download = it.download.copy(
                                    neoForge = source
                                )
                            )
                        }
                    }
                },
            )
            entries.forEach { [title, selected, change] ->
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    itemVerticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title,
                        Modifier
                            .weight(1f)
                            .widthIn(min = 96.dp),
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DownloadSource.entries.forEach { source ->
                            FilterChip(
                                selected = selected == source,
                                onClick = { change(source) },
                                label = { Text(stringResource(source.labelRes)) },
                            )
                        }
                    }
                }
            }
            FlowRow(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                itemVerticalAlignment = Alignment.CenterVertically,
            ) {
                Text("Modrinth 模组", Modifier.weight(1f).widthIn(min = 96.dp), style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf(false, true).forEach { mirror ->
                        FilterChip(
                            selected = state.download.useMcim == mirror,
                            onClick = {
                                scope.launch {
                                    Settings.updateData { it.copy(download = it.download.copy(useMcim = mirror)) }
                                }
                            },
                            label = { Text(if (mirror) "MCIM 优先" else "官方") },
                        )
                    }
                }
            }
            Text("MCIM 是第三方文件镜像，下载或校验失败时回退到官方源。", style = MaterialTheme.typography.bodySmall)
        }
        Panel {
            Text(stringResource(R.string.download_network), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(stringResource(R.string.warn_on_metered_network), Modifier.weight(1f))
                Switch(
                    checked = state.download.warnOnMeteredNetwork,
                    onCheckedChange = { enabled ->
                        scope.launch {
                            Settings.updateData {
                                it.copy(
                                    download = it.download.copy(
                                        warnOnMeteredNetwork = enabled
                                    )
                                )
                            }
                        }
                    },
                )
            }
            Text(
                stringResource(R.string.warn_on_metered_network_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        LanguageSettings()
        Spacer(Modifier.height(4.dp))
    }
}
