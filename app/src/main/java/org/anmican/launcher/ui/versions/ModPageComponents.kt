/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.unit.dp
import org.anmican.launcher.ui.PageHeader
import org.anmican.launcher.version.mods.Mcmod
import org.anmican.launcher.version.mods.McmodEntry
import org.anmican.launcher.version.mods.ModrinthProject

@Composable
internal fun rememberMcmodEntry(project: ModrinthProject): McmodEntry? {
    val entry by produceState<McmodEntry?>(null, project) {
        value = null
        value = Mcmod.find(project)
    }
    return entry
}

@Composable
internal fun ModWebsiteLinks(project: ModrinthProject, entry: McmodEntry?) {
    val uriHandler = LocalUriHandler.current
    val context = LocalContext.current

    fun open(url: String) {
        try {
            uriHandler.openUri(url)
        } catch (_: IllegalArgumentException) {
            Toast.makeText(context, "无法打开网页", Toast.LENGTH_SHORT).show()
        }
    }

    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        TextButton(onClick = { open(project.url) }) { Text("打开 Modrinth") }
        TextButton(onClick = { open(entry?.url ?: Mcmod.searchUrl(project.title)) }) {
            Text(if (entry == null) "在 MC 百科搜索" else "打开 MC 百科")
        }
    }
}

@Composable
internal fun ModPageHeader(title: String, actions: @Composable RowScope.() -> Unit = {}) {
    PageHeader(back = true, minWidth = 160) {
        Text(title, modifier = Modifier.weight(1f), style = MaterialTheme.typography.titleMedium, maxLines = 1)
        actions()
    }
}

@Composable
internal fun ModPageStatus(busy: String?, error: String?) {
    if (busy != null) {
        LinearProgressIndicator(Modifier.fillMaxWidth())
        Text(busy, style = MaterialTheme.typography.bodySmall)
    }
    if (error != null) Text(error, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
}
