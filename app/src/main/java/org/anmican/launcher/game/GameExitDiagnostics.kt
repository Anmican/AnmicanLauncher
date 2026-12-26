/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, you can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game

import android.app.ActivityManager
import android.content.Context
import android.util.Log
import java.io.InputStream
import java.util.Collections
import java.util.IdentityHashMap

internal const val MAX_EXIT_DETAIL_CHARS = 16 * 1024
internal const val GAME_SESSION_MARKER = "anmican-game:"

internal fun publishGameSession(context: Context, sessionId: String) {
    if (sessionId.isEmpty()) return
    try {
        context.getSystemService(ActivityManager::class.java)
            ?.setProcessStateSummary((GAME_SESSION_MARKER + sessionId).encodeToByteArray())
    } catch (_: RuntimeException) {
        Log.w("AnmicanLauncher/Game", "[game] Could not attach the game session to Android exit info")
    }
}

private val credentialHeaders = Regex("""(?im)^(\s*(?:authorization|proxy-authorization|cookie|set-cookie)\s*:)\s*[^\r\n]+""")
private val authorizationValue = Regex("""(?i)\b(bearer|basic)\s+[a-z0-9._+/=-]+""")
private val credentialValue = Regex(
    """(?i)(\b(?:[a-z0-9_.-]*(?:access[_-]?token|refresh[_-]?token|id[_-]?token|client[_-]?secret)|token|password|authorization|cookie|session(?:id)?|code_verifier|api[_-]?key)\b["']?\s*(?:[=:]\s*|\s+))(?:"[^"\r\n]*"|\x27[^\x27\r\n]*\x27|[^\s&,;]+)""",
)
private val jwt = Regex("""\beyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\b""")
private val urlCredentials = Regex("""(https?://)[^\s/@]+@""", RegexOption.IGNORE_CASE)
private val urlSuffix = Regex("""(https?://[^\s?#]+)[?#][^\s]+""", RegexOption.IGNORE_CASE)

internal fun redactExitDetail(text: String, accessToken: String? = null): String {
    val withoutToken = if (accessToken.isNullOrBlank()) text else text.replace(accessToken, "[redacted]")
    val withoutHeaders = credentialHeaders.replace(withoutToken) { "${it.groupValues[1]} [redacted]" }
    val withoutAuthorization = authorizationValue.replace(withoutHeaders) { "${it.groupValues[1]} [redacted]" }
    val withoutCredentials = credentialValue.replace(withoutAuthorization) { "${it.groupValues[1]}[redacted]" }
    val withoutJwt = jwt.replace(withoutCredentials, "[redacted]")
    val withoutUrlCredentials = urlCredentials.replace(withoutJwt) { "${it.groupValues[1]}[redacted]@" }
    return urlSuffix.replace(withoutUrlCredentials) { "${it.groupValues[1]}?[redacted]" }
}

internal fun describeGameException(error: Throwable, accessToken: String?): String {
    val detail = StringBuilder()
    var current: Throwable? = error
    val seen = Collections.newSetFromMap(IdentityHashMap<Throwable, Boolean>())
    while (current != null && detail.length < MAX_EXIT_DETAIL_CHARS && seen.size < 12 && seen.add(current)) {
        if (seen.size > 1) detail.append("Caused by: ")
        detail.append(current.javaClass.name)
        current.message?.takeIf { it.isNotBlank() }?.let {
            detail.append(": ").append(redactExitDetail(it, accessToken).take(1024))
        }
        detail.append('\n')
        val frames = current.stackTrace
        for (frame in frames.take(64)) {
            if (detail.length >= MAX_EXIT_DETAIL_CHARS) break
            detail.append("    at ").append(redactExitDetail(frame.toString(), accessToken).take(384)).append('\n')
        }
        if (frames.size > 64) detail.append("    …\n")
        current = current.cause
    }
    return if (detail.length > MAX_EXIT_DETAIL_CHARS || current != null) {
        detail.take(MAX_EXIT_DETAIL_CHARS - 4).trimEnd().toString() + "\n…"
    } else detail.trimEnd().toString()
}

internal fun InputStream.readDiagnosticPrefix(limit: Int): ByteArray {
    val bytes = ByteArray(limit)
    var size = 0
    while (size < limit) {
        val count = read(bytes, size, limit - size)
        if (count <= 0) break
        size += count
    }
    return bytes.copyOf(size)
}
