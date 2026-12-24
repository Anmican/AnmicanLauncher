/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts.CreateDocument
import androidx.activity.result.contract.ActivityResultContracts.OpenDocument
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.TextFieldState
import androidx.compose.foundation.text.input.clearText
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import java.util.Locale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import org.anmican.launcher.AnmicanApplication
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.tasks.TaskIcon
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.RefreshIconButton
import org.anmican.launcher.ui.SceneAlertDialog
import org.anmican.launcher.ui.tasks.rememberTaskOrigin
import org.anmican.launcher.ui.tasks.taskOrigin
import org.anmican.launcher.version.GameInstance
import org.anmican.launcher.version.InstanceDirectorySnapshot
import org.anmican.launcher.version.PackSource
import org.anmican.launcher.version.exportMrpack
import org.anmican.launcher.version.messageRes
import org.anmican.launcher.version.mods.McimTranslate
import org.anmican.launcher.version.mods.Mcmod
import org.anmican.launcher.version.mods.ModDownload
import org.anmican.launcher.version.mods.ModProject
import org.anmican.launcher.version.mods.ModSearchPage
import org.anmican.launcher.version.mods.ModVersion
import org.anmican.launcher.version.mods.Modrinth
import org.anmican.launcher.version.mods.PackQuery

private val illegalNameChars = Regex("""[\\/:*?"<>|]""")

private fun suggestedPackName(raw: String): String =
    raw.replace(illegalNameChars, " ").replace(Regex("\\s+"), " ").trim().take(64).trimEnd('.')

@Composable
internal fun ImportPackButton(
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
    enabled: Boolean = true,
) {
    var uri by rememberSaveable { mutableStateOf<Uri?>(null) }
    val picker = rememberLauncherForActivityResult(OpenDocument()) { uri = it }
    TextButton(enabled = enabled, onClick = { picker.launch(arrayOf("*/*")) }) {
        Icon(
            painterResource(R.drawable.ic_import),
            contentDescription = null,
            modifier = Modifier.size(18.dp),
        )
        Text(
            stringResource(R.string.pack_import),
            modifier = Modifier.padding(start = 4.dp),
            maxLines = 1,
        )
    }
    uri?.let {
        PackConfirmDialog(
            source = PackSource.Local(it),
            initialName = "",
            directory = directory,
            snapshotReady = snapshotReady,
            icon = TaskIcon.Drawable(R.drawable.ic_layers),
            onDismiss = { uri = null },
        )
    }
}

@Composable
internal fun PackConfirmDialog(
    source: PackSource,
    initialName: String,
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
    icon: TaskIcon,
    onDismiss: () -> Unit,
) {
    val app = LocalContext.current.applicationContext as AnmicanApplication
    val navigator = LocalNavigator.current
    val origin = rememberTaskOrigin()
    var name by rememberSaveable(initialName) { mutableStateOf(initialName) }
    var includeOptional by rememberSaveable { mutableStateOf(true) }
    var busy by remember { mutableStateOf(false) }

    val nameError = when {
        !snapshotReady -> R.string.reading_existing_version_names
        else -> GameInstance.validateName(name)?.messageRes()
            ?: R.string.name_already_in_use.takeIf { directory.isNameOccupied(name) }
    }

    SceneAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(initialName.ifBlank { stringResource(R.string.pack_title) }) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = {
                        name = it
                        busy = false
                    },
                    singleLine = true,
                    label = { Text(stringResource(R.string.instance_name)) },
                    isError = snapshotReady && name.isNotEmpty() && nameError != null,
                    supportingText = if (nameError != null && (name.isNotEmpty() || !snapshotReady)) {
                        { Text(stringResource(nameError)) }
                    } else {
                        null
                    },
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { includeOptional = !includeOptional }
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Checkbox(
                        checked = includeOptional,
                        onCheckedChange = { includeOptional = it },
                    )
                    Text(
                        stringResource(R.string.pack_include_optional),
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                if (busy) {
                    Text(
                        stringResource(R.string.pack_busy),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = snapshotReady && nameError == null,
                modifier = Modifier.taskOrigin(origin),
                onClick = {
                    origin.capture()
                    if (!app.versionInstaller.installPack(name, source, includeOptional, icon)) {
                        busy = true
                    } else {
                        onDismiss()
                        navigator.dismissForTask()
                    }
                },
            ) { Text(stringResource(R.string.install)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
    )
}

@Composable
internal fun PackBrowser(
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
) {
    val focus = LocalFocusManager.current
    val queryState = rememberTextFieldState()
    var submitted by rememberSaveable { mutableStateOf("") }
    var offset by rememberSaveable { mutableIntStateOf(0) }
    val key = PackQuery(submitted, offset)
    var revision by remember(key) { mutableIntStateOf(0) }
    var results by remember(key) { mutableStateOf(Modrinth.packSearches[key]) }
    var translations by remember(key) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    var selected by remember { mutableStateOf<ModProject?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(submitted, offset, revision) {
        if (revision == 0 && results != null) return@LaunchedEffect
        loading = true
        error = null
        try {
            results = Modrinth.packSearches.load(key, refresh = revision > 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: appString(R.string.pack_search_failed)
        } finally {
            loading = false
        }
    }

    val hits = results?.hits
    LaunchedEffect(hits) {
        if (!hits.isNullOrEmpty() && McimTranslate.isChineseLocale()) {
            translations = McimTranslate.translateBatch(hits.map { it.id })
        }
    }

    fun submitSearch() {
        focus.clearFocus()
        submitted = queryState.text.toString().trim()
        offset = 0
        listState.requestScrollToItem(0)
    }

    fun clearSearch() {
        queryState.clearText()
        submitSearch()
    }

    Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        PackListPane(
            modifier = Modifier.weight(0.95f).fillMaxHeight(),
            queryState = queryState,
            onSearch = ::submitSearch,
            onClear = ::clearSearch,
            onRefresh = { revision++ },
            loading = loading,
            error = error,
            results = results,
            translations = translations,
            offset = offset,
            onOffsetChange = { next ->
                offset = next
                listState.requestScrollToItem(0)
            },
            listState = listState,
            selectedId = selected?.id,
            onSelect = { selected = it },
        )
        Surface(
            modifier = Modifier.weight(1.05f).fillMaxHeight(),
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
            val current = selected
            if (current == null) {
                Box(
                    Modifier.fillMaxSize().padding(16.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        stringResource(R.string.pack_select_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                PackDetailPane(
                    project = current,
                    initialTranslation = translations[current.id] ?: McimTranslate.cached(current.id),
                    directory = directory,
                    snapshotReady = snapshotReady,
                )
            }
        }
    }
}

@Composable
private fun PackListPane(
    modifier: Modifier,
    queryState: TextFieldState,
    onSearch: () -> Unit,
    onClear: () -> Unit,
    onRefresh: () -> Unit,
    loading: Boolean,
    error: String?,
    results: ModSearchPage?,
    translations: Map<String, String>,
    offset: Int,
    onOffsetChange: (Int) -> Unit,
    listState: LazyListState,
    selectedId: String?,
    onSelect: (ModProject) -> Unit,
) {
    LazyColumn(
        modifier = modifier,
        state = listState,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        item(key = "search") {
            Row(
                Modifier.fillMaxWidth().padding(bottom = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Surface(
                    modifier = Modifier.weight(1f).height(40.dp),
                    shape = RoundedCornerShape(12.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                    Row(
                        Modifier.fillMaxSize().padding(start = 10.dp, end = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_search_mod),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BasicTextField(
                            state = queryState,
                            modifier = Modifier.weight(1f),
                            lineLimits = TextFieldLineLimits.SingleLine,
                            textStyle = MaterialTheme.typography.bodyMedium.copy(
                                color = MaterialTheme.colorScheme.onSurface,
                            ),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                            onKeyboardAction = { onSearch() },
                            decorator = { innerTextField ->
                                Box(contentAlignment = Alignment.CenterStart) {
                                    if (queryState.text.isEmpty()) {
                                        Text(
                                            stringResource(R.string.pack_search),
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    innerTextField()
                                }
                            },
                        )
                        if (queryState.text.isNotEmpty()) {
                            IconButton(
                                onClick = onClear,
                                modifier = Modifier.size(28.dp),
                            ) {
                                Icon(
                                    painterResource(R.drawable.ic_close),
                                    contentDescription = stringResource(R.string.mod_clear),
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }
                RefreshIconButton(
                    refreshing = loading,
                    onClick = onRefresh,
                    contentDescription = stringResource(R.string.mod_refresh),
                    modifier = Modifier.size(38.dp),
                    iconSize = 20.dp,
                )
            }
        }
        if (error != null) {
            item(key = "error") {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        error,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(onClick = onRefresh) { Text(stringResource(R.string.pack_retry)) }
                }
            }
        }
        if (results == null) {
            if (error == null) {
                item(key = "searching") {
                    Text(
                        stringResource(R.string.pack_searching),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@LazyColumn
        }
        if (results.hits.isEmpty()) {
            item(key = "empty") {
                Text(
                    stringResource(R.string.pack_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(results.hits, key = { it.id }) { hit ->
            val isSelected = hit.id == selectedId
            val entry = Mcmod.cached(hit.id)
            val description = translations[hit.id] ?: McimTranslate.cached(hit.id) ?: hit.description
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(MaterialTheme.shapes.medium)
                    .clickable { onSelect(hit) },
            ) {
                Row(
                    Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModIcon(hit.title, hit.iconUrl, size = 38.dp)
                    Column(Modifier.weight(1f)) {
                        ModTitle(hit.title, entry?.title)
                        Text(
                            description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (offset > 0 || offset + results.hits.size < results.total) {
            item(key = "pagination") {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        enabled = offset > 0,
                        onClick = { onOffsetChange((offset - Modrinth.pageSize).coerceAtLeast(0)) },
                    ) { Text(stringResource(R.string.mod_page_previous)) }
                    TextButton(
                        enabled = results.hits.isNotEmpty() && offset + results.hits.size < results.total,
                        onClick = { onOffsetChange(offset + Modrinth.pageSize) },
                    ) { Text(stringResource(R.string.mod_page_next)) }
                }
            }
        }
    }
}

@Composable
private fun PackDetailPane(
    project: ModProject,
    initialTranslation: String?,
    directory: InstanceDirectorySnapshot,
    snapshotReady: Boolean,
) {
    key(project.id) {
        val uriHandler = LocalUriHandler.current
        val context = LocalContext.current
        val openFailed = stringResource(R.string.mod_cannot_open_webpage)
        var translated by remember { mutableStateOf(initialTranslation) }
        var versions by remember { mutableStateOf<List<ModVersion>?>(null) }
        var loading by remember { mutableStateOf(true) }
        var error by remember { mutableStateOf<String?>(null) }
        var retry by remember { mutableIntStateOf(0) }
        var pending by remember { mutableStateOf<ModDownload?>(null) }

        fun openModrinthPage() {
            try {
                uriHandler.openUri("https://modrinth.com/modpack/${project.id}")
            } catch (_: IllegalArgumentException) {
                Toast.makeText(context, openFailed, Toast.LENGTH_SHORT).show()
            }
        }

        LaunchedEffect(project.id) {
            if (translated == null && McimTranslate.isChineseLocale()) {
                translated = McimTranslate.translate(project.id)
            }
        }

        LaunchedEffect(project.id, retry) {
            loading = true
            error = null
            try {
                versions = Modrinth.packVersions(project.id, refresh = retry > 0)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                error = failure.message ?: appString(R.string.operation_failed)
            } finally {
                loading = false
            }
        }

        val description = translated ?: project.description
        LazyColumn(
            Modifier.fillMaxSize(),
            contentPadding = PaddingValues(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "header") {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        project.author,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    TextButton(
                        onClick = ::openModrinthPage,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
                    ) { Text(stringResource(R.string.mod_open_modrinth)) }
                    RefreshIconButton(
                        refreshing = loading,
                        onClick = { retry++ },
                        contentDescription = stringResource(R.string.pack_retry),
                        modifier = Modifier.size(36.dp),
                        iconSize = 20.dp,
                    )
                }
            }
            if (description.isNotBlank()) {
                item(key = "description") {
                    Text(
                        description,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            item(key = "versions_header") {
                Text(stringResource(R.string.pack_versions), style = MaterialTheme.typography.titleSmall)
            }
            if (error != null) {
                item(key = "error") {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { retry++ }) { Text(stringResource(R.string.pack_retry)) }
                    }
                }
            }
            val loadedVersions = versions
            when {
                loadedVersions == null -> {
                    if (loading && error == null) {
                        item(key = "loading") {
                            Text(
                                stringResource(R.string.pack_loading_versions),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                loadedVersions.isEmpty() -> {
                    item(key = "empty") {
                        Text(
                            stringResource(R.string.pack_no_versions),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
                else -> {
                    items(loadedVersions, key = { it.id }) { release ->
                        val mrpack = release.mrpack ?: return@items
                        Panel(
                            Modifier
                                .clip(MaterialTheme.shapes.medium)
                                .clickable { pending = mrpack },
                        ) {
                            Row(
                                Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        release.number,
                                        style = MaterialTheme.typography.titleSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    val loaders = release.loaders
                                        .filter { it in setOf("fabric", "neoforge", "minecraft") }
                                        .joinToString(" / ") {
                                            it.replaceFirstChar { c -> c.titlecase(Locale.ROOT) }
                                        }
                                    val date = release.published.take(10).takeIf { release.published.length >= 10 }
                                    val meta = listOfNotNull(
                                        release.games.take(3).joinToString(", ").takeIf { it.isNotEmpty() },
                                        loaders.takeIf { it.isNotEmpty() },
                                        date,
                                    ).joinToString(" · ")
                                    Text(
                                        meta,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                val channelRes = when (release.channel) {
                                    "beta" -> R.string.mod_channel_beta
                                    "alpha" -> R.string.mod_channel_alpha
                                    else -> null
                                }
                                if (channelRes != null) {
                                    Surface(
                                        shape = RoundedCornerShape(6.dp),
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                    ) {
                                        Text(
                                            stringResource(channelRes),
                                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        pending?.let { file ->
            PackConfirmDialog(
                source = PackSource.Online(file),
                initialName = suggestedPackName(project.title),
                directory = directory,
                snapshotReady = snapshotReady,
                icon = TaskIcon.Mod(project.title, project.iconUrl),
                onDismiss = { pending = null },
            )
        }
    }
}

@Composable
internal fun ExportPackDialog(instance: GameInstance, close: () -> Unit) {
    val app = LocalContext.current.applicationContext as AnmicanApplication
    val navigator = LocalNavigator.current
    val picker = rememberLauncherForActivityResult(CreateDocument("application/octet-stream")) { uri ->
        if (uri != null) {
            var exportJob: Job? = null
            val task = app.tasks.start(
                title = "${app.getString(R.string.pack_export)} · ${instance.id}",
                onCancel = { exportJob?.cancel() },
                icon = TaskIcon.Drawable(R.drawable.ic_layers),
            )
            val manager = app.instanceManager
            if (!manager.tryAcquire(instance.id, labelRes = R.string.pack_export, taskId = task.id)) {
                task.fail(app.getString(R.string.pack_busy))
            } else {
                exportJob = app.backgroundScope.launch(Dispatchers.IO) {
                    try {
                        manager.requireCurrent(instance)
                        val stream = requireNotNull(app.contentResolver.openOutputStream(uri, "wt")) {
                            app.getString(R.string.pack_export_failed)
                        }
                        stream.use { out ->
                            exportMrpack(instance, out, checkActive = { ensureActive() })
                        }
                        task.succeed(app.getString(R.string.pack_export_done))
                    } catch (cancelled: CancellationException) {
                        task.cancelled(app.getString(R.string.canceled))
                        throw cancelled
                    } catch (error: Exception) {
                        task.fail(error.message ?: app.getString(R.string.pack_export_failed))
                    } finally {
                        manager.release(instance.id)
                    }
                }
            }
            close()
            navigator.dismissForTask()
        }
    }
    SceneAlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.pack_export)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    stringResource(R.string.pack_export_hint),
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        },
        confirmButton = {
            TextButton(onClick = { picker.launch("${instance.id}.mrpack") }) {
                Text(stringResource(R.string.pack_export_mrpack))
            }
        },
        dismissButton = {
            TextButton(onClick = close) { Text(stringResource(R.string.cancel)) }
        },
    )
}
