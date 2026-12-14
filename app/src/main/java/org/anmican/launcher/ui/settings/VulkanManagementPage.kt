/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.settings

import android.app.Application
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import org.anmican.launcher.R
import org.anmican.launcher.components.vulkan.VulkanComponentManager
import org.anmican.launcher.components.vulkan.vulkanCapabilities
import org.anmican.launcher.ui.LauncherViewModel

@Composable
internal fun rememberVulkanImporter(vm: LauncherViewModel): () -> Unit {
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) vm.importVulkan(uri)
    }
    return { picker.launch(arrayOf("*/*")) }
}

@Composable
internal fun VulkanManagementPage(vm: LauncherViewModel) {
    val context = LocalContext.current
    val manager = VulkanComponentManager.get(context.applicationContext as Application)
    val state by manager.state.collectAsState()
    ComponentManagementLayout(
        busy = state.busy && state.probeId == null,
        progress = state.progress,
        message = state.initializationProblem
            ?: state.operationMessage.takeIf { state.probeId == null },
    ) {
        items(state.records, key = { it.id }) { record ->
            val caps = remember(record.probe) { record.probe?.vulkanCapabilities }
            ComponentRecordItem(
                record = record,
                probing = state.operating && state.probeId == record.id,
                probeError = state.operationMessage.takeIf { state.probeId == record.id },
                environment = state.environment,
                passedLabel = stringResource(R.string.caps_collected),
                probeReport = caps?.let { { it.report(context) } },
                selected = state.selectedId == record.id,
                enabled = !state.busy,
                onSelect = { vm.selectVulkan(record.id) },
                onTest = { selectAfter -> vm.testVulkan(record.id, selectAfter) },
                onRename = { vm.renameVulkan(record.id, it) },
                onRemove = { vm.removeVulkan(record.id) },
            )
        }
    }
}
