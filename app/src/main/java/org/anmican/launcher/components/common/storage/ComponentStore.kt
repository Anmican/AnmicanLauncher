/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.components.common.storage

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.serialization.Serializable
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.components.common.ComponentDetails
import org.anmican.launcher.components.common.ComponentRecord

@Serializable
data class ComponentCatalog<D : ComponentDetails>(
    val records: List<ComponentRecord<D>> = emptyList(),
    val initialized: Boolean = false,
    val selectedId: String? = null,
) {
    val selected get() = records.firstOrNull { it.id == selectedId }

    internal fun initialize(found: List<ComponentRecord<D>>): ComponentCatalog<D> {
        if (initialized) return this
        val existing = records.map { it.id }.toSet()
        return copy(records = records + found.filterNot { it.id in existing }, initialized = true)
    }

    internal fun reconcile(found: List<ComponentRecord<D>>): ComponentCatalog<D> {
        val discovered = found.associateBy { it.id }
        require(discovered.size == found.size)
        val existing = records.map { it.id }.toSet()
        val updated = records.mapNotNull {
            if (it.operation != null) it else discovered[it.id]
        } + found.filterNot { it.id in existing }
        return copy(records = updated, initialized = true,
            selectedId = selectedId?.takeIf { id -> updated.any { it.id == id } })
    }

    internal fun remove(id: String) = copy(
        records = records.filterNot { it.id == id },
        selectedId = selectedId?.takeUnless { it == id },
    )

    internal fun select(id: String, environment: String): ComponentCatalog<D> {
        if (!records.first { it.id == id }.canUse(environment))
            throw InvalidState(R.string.check_this_component_first)
        return copy(selectedId = id)
    }
}

internal class ComponentStore<D : ComponentDetails>(
    catalogs: Flow<ComponentCatalog<D>>,
    private val update: suspend ((ComponentCatalog<D>) -> ComponentCatalog<D>) -> Unit,
) {
    val data = catalogs.distinctUntilChanged()
    suspend fun read() = data.first()
    suspend fun record(id: String) = read().records.first { it.id == id }

    suspend fun rename(id: String, name: String) = update { catalog ->
        if (name.isBlank() || name.length > 160)
            throw InvalidInput(R.string.invalid_component_name)
        check(catalog.records.first { it.id == id }.removable)
        catalog.copy(records = catalog.records.map { if (it.id == id) it.copy(name = name.trim()) else it })
    }

    suspend fun replace(record: ComponentRecord<D>) = update { catalog ->
        val records = catalog.records
        catalog.copy(records = if (records.any { it.id == record.id }) {
            records.map { if (it.id == record.id) record else it }
        } else records + record)
    }

    suspend fun initialize(records: List<ComponentRecord<D>>) = update { it.initialize(records) }
    suspend fun reconcile(records: List<ComponentRecord<D>>) = update { it.reconcile(records) }
    suspend fun remove(id: String) = update { it.remove(id) }
    suspend fun select(id: String, environment: String) = update { it.select(id, environment) }
}
