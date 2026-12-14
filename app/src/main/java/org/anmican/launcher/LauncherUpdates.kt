/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

internal object LauncherUpdates {
    private const val REPOSITORY = "Anmican/AnmicanLauncher"
    private val client = OkHttpClient.Builder().callTimeout(15, TimeUnit.SECONDS).build()
    private val versionPattern = Regex("""[0-9]+\.[0-9]+(?:\.[0-9]+)?""")

    private fun parseVersion(version: String): List<Int> {
        require(versionPattern.matches(version))
        val parts = version.split('.').map(String::toInt)
        return if (parts.size == 2) parts + 0 else parts
    }

    suspend fun check(current: String): String? = withContext(Dispatchers.IO) {
        val request = Request.Builder()
            .url("https://api.github.com/repos/$REPOSITORY/releases/latest")
            .build()
        client.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "GitHub HTTP ${response.code}" }
            releaseUrl(current, response.body.string())
        }
    }

    fun releaseUrl(current: String, body: String): String? {
        val tag = Json.parseToJsonElement(body).jsonObject.getValue("tag_name").jsonPrimitive.content
        val installed = parseVersion(current)
        val available = parseVersion(tag.removePrefix("v"))
        val index = installed.indices.firstOrNull { installed[it] != available[it] } ?: return null
        return if (available[index] > installed[index]) {
            "https://github.com/$REPOSITORY/releases/tag/$tag"
        } else null
    }
}
