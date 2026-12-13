/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.anmican.launcher.ui.Panel
import org.anmican.launcher.ui.home.subtitle
import org.anmican.launcher.version.InstalledInstance
import org.anmican.launcher.version.mods.InstanceMods
import org.anmican.launcher.version.mods.Mcmod
import org.anmican.launcher.version.mods.ModSearchPage
import org.anmican.launcher.version.mods.ModTarget
import org.anmican.launcher.version.mods.Modrinth

@Composable
internal fun ModDownloadsPage(instance: InstalledInstance, manager: InstanceMods, onOpenMod: (String) -> Unit) {
    var target by remember(manager) { mutableStateOf<ModTarget?>(null) }
    var error by remember(manager) { mutableStateOf<String?>(null) }
    LaunchedEffect(manager) {
        try {
            target = manager.target()
            if (target == null) error = "该实例需要 Fabric 或 NeoForge 才能下载模组。"
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "无法读取实例配置"
        }
    }

    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        ModPageHeader("下载模组")
        Text("${instance.id} · ${instance.subtitle()}", style = MaterialTheme.typography.bodyMedium)
        val compatible = target
        if (compatible == null) ModPageStatus("正在读取实例配置…".takeIf { error == null }, error)
        else ModSearchResults(compatible, onOpenMod)
    }
}

@Composable
private fun ModSearchResults(target: ModTarget, onOpenMod: (String) -> Unit) {
    val focus = LocalFocusManager.current
    var query by rememberSaveable(target.minecraft, target.loader) { mutableStateOf("") }
    var submitted by rememberSaveable(target.minecraft, target.loader) { mutableStateOf("") }
    var offset by rememberSaveable(target.minecraft, target.loader) { mutableIntStateOf(0) }
    var revision by remember { mutableIntStateOf(0) }
    var results by remember { mutableStateOf<ModSearchPage?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    LaunchedEffect(target, submitted, offset, revision) {
        results = null
        error = null
        try {
            results = Modrinth.search(target, submitted, offset)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (failure: Exception) {
            error = failure.message ?: "无法搜索 Modrinth"
        }
    }

    fun search() {
        focus.clearFocus()
        submitted = query.trim()
        offset = 0
        listState.requestScrollToItem(0)
        revision++
    }

    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text("搜索 Modrinth") },
            singleLine = true,
            modifier = Modifier.weight(1f),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { search() }),
        )
        Button(onClick = { search() }) { Text("搜索") }
    }
    ModPageStatus("正在搜索 Modrinth…".takeIf { results == null && error == null }, error)
    if (error != null) TextButton(onClick = { revision++ }) { Text("重试搜索") }
    val page = results ?: return
    if (page.hits.isEmpty()) Text("没有找到匹配此 Minecraft 版本和加载器的模组。")
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        state = listState,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        contentPadding = PaddingValues(bottom = 12.dp),
    ) {
        items(page.hits, key = { it.id }) { hit ->
            val entry = Mcmod.cached(hit.id)
            Panel(
                Modifier.clip(MaterialTheme.shapes.medium)
                    .clickable(onClickLabel = "打开模组详情") { onOpenMod(hit.id) },
            ) {
                val title = entry?.title?.takeIf { it.isNotBlank() } ?: hit.title
                Text(title, style = MaterialTheme.typography.titleMedium)
                if (title != hit.title) Text(hit.title, style = MaterialTheme.typography.bodySmall)
                Text(hit.author, style = MaterialTheme.typography.labelMedium)
                Text(hit.description, maxLines = 3, overflow = TextOverflow.Ellipsis)
            }
        }
        if (offset > 0 || offset + page.hits.size < page.total) item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                TextButton(
                    enabled = offset > 0,
                    onClick = {
                        offset = (offset - Modrinth.pageSize).coerceAtLeast(0)
                        listState.requestScrollToItem(0)
                    },
                ) { Text("上一页") }
                TextButton(
                    enabled = page.hits.isNotEmpty() && offset + page.hits.size < page.total,
                    onClick = {
                        offset += Modrinth.pageSize
                        listState.requestScrollToItem(0)
                    },
                ) { Text("下一页") }
            }
        }
    }
}
