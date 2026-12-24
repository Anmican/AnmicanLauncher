/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.anmican.launcher.ui.LocalNavigator
import org.anmican.launcher.ui.PageHeader
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.RefreshIconButton
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.McimTranslate
import org.anmican.launcher.version.mods.Mcmod
import org.anmican.launcher.version.mods.ModQuery
import org.anmican.launcher.version.mods.ModTarget
import org.anmican.launcher.version.mods.Modrinth

@Composable
internal fun ModDownloadsPage(manager: InstanceMods, instanceId: String) {
    var target by remember(manager) { mutableStateOf(manager.searchTarget) }
    var error by remember(manager) { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) {
        try {
            target = manager.target()
            if (target == null) error = appString(R.string.mod_requires_loader_hint)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: appString(R.string.mod_instance_config_read_failed)
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        if (target == null) ModPageHeader("Modrinth")
        val compatible = target
        if (compatible == null) ModPageStatus(null, error)
        else ModSearchResults(compatible, instanceId)
    }
}

@Composable
private fun ModSearchResults(target: ModTarget, instanceId: String) {
    val navigator = LocalNavigator.current
    val focus = LocalFocusManager.current
    var query by rememberSaveable(target.minecraft, target.loader) { mutableStateOf("") }
    var submitted by rememberSaveable(target.minecraft, target.loader) { mutableStateOf("") }
    var offset by rememberSaveable(target.minecraft, target.loader) { mutableIntStateOf(0) }
    val key = ModQuery(target, submitted, offset)
    var revision by remember(key) { mutableIntStateOf(0) }
    var results by remember(key) { mutableStateOf(Modrinth.searches[key]) }
    var translations by remember(key) { mutableStateOf<Map<String, String>>(emptyMap()) }
    var loading by remember(key) { mutableStateOf(false) }
    var error by remember(key) { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(target, submitted, offset, revision) {
        if (revision == 0 && results != null) return@LaunchedEffect
        loading = true
        error = null
        try {
            results = Modrinth.searches.load(key, refresh = revision > 0)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: appString(R.string.mod_search_failed)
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

    var editing by rememberSaveable { mutableStateOf(false) }
    val requester = remember { FocusRequester() }
    fun search() {
        focus.clearFocus()
        editing = false
        submitted = query.trim()
        offset = 0
        listState.requestScrollToItem(0)
    }

    PageHeader(true, 160) {
        if (editing) {
            LaunchedEffect(Unit) { requester.requestFocus() }
            BasicTextField(
                value = query,
                onValueChange = { query = it },
                singleLine = true,
                modifier = Modifier.weight(1f).focusRequester(requester),
                textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { search() }),
                decorationBox = { field ->
                    Box {
                        if (query.isEmpty()) {
                            Text(
                                stringResource(R.string.mod_search_placeholder),
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        field()
                    }
                },
            )
        } else {
            Text(
                submitted.ifBlank { "Modrinth" },
                Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        if (!editing) {
            RefreshIconButton(
                refreshing = loading,
                onClick = { revision++ },
                contentDescription = stringResource(R.string.mod_refresh),
            )
        }
        if (editing || submitted.isNotEmpty()) {
            TextButton(onClick = {
                if (editing) {
                    query = submitted
                    editing = false
                } else {
                    query = ""
                    search()
                }
            }) { Text(stringResource(if (editing) R.string.cancel else R.string.mod_clear)) }
        }
        IconButton(onClick = { if (editing) search() else editing = true }) {
            Icon(painterResource(R.drawable.ic_search_mod), stringResource(R.string.mod_search_action))
        }
    }
    ModPageStatus(null, error)
    if (error != null) TextButton(onClick = { revision++ }) { Text(stringResource(R.string.mod_retry_search)) }
    val page = results
    if (page == null) {
        if (error == null) Text(stringResource(R.string.mod_searching), style = MaterialTheme.typography.bodySmall)
        return
    }
    if (page.hits.isEmpty()) Text(stringResource(R.string.mod_search_empty))
    val openLabel = stringResource(R.string.mod_open_details)
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        items(page.hits, key = { it.id }) { hit ->
            val entry = Mcmod.cached(hit.id)
            val description = translations[hit.id] ?: McimTranslate.cached(hit.id) ?: hit.description
            Panel(
                Modifier
                    .clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = openLabel) {
                        navigator.open(VersionRoute.ModDetail(instanceId, ModDetailSource.Online(hit.id)))
                    },
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    ModIcon(hit.title, hit.iconUrl)
                    Column(Modifier.weight(1f)) {
                        ModTitle(hit.title, entry?.title)
                        Text(
                            hit.author,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            description,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        if (offset > 0 || offset + page.hits.size < page.total) {
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    TextButton(
                        enabled = offset > 0,
                        onClick = {
                            offset = (offset - Modrinth.pageSize).coerceAtLeast(0)
                            listState.requestScrollToItem(0)
                        },
                    ) { Text(stringResource(R.string.mod_page_previous)) }
                    TextButton(
                        enabled = page.hits.isNotEmpty() && offset + page.hits.size < page.total,
                        onClick = {
                            offset += Modrinth.pageSize
                            listState.requestScrollToItem(0)
                        },
                    ) { Text(stringResource(R.string.mod_page_next)) }
                }
            }
        }
    }
}
