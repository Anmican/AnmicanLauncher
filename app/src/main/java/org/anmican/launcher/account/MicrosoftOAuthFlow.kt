/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import androidx.core.net.toUri
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import kotlin.time.Duration.Companion.milliseconds
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.anmican.launcher.Messages

internal object MicrosoftOAuthFlow {
    private data class Pending(val redirect: Uri, val state: String, val reply: CompletableDeferred<Uri>)
    private var pending: Pending? = null
    private val random = SecureRandom()

    // Accessed on the main thread by the ViewModel and redirect Activity.
    suspend fun authorize(context: Context, auth: MicrosoftAuth, onAuthorized: () -> Unit): MicrosoftTokens {
        check(pending == null) { Messages.microsoftSignInAlreadyInProgress }
        val redirect = redirectUri(context)
        val state = randomToken()
        val verifier = randomToken()
        val challenge = urlEncode(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val attempt = Pending(redirect, state, CompletableDeferred())
        pending = attempt
        val response = try {
            val url = "$MICROSOFT_OAUTH/authorize".toUri().buildUpon()
                .appendQueryParameter("client_id", ANMICAN_CLIENT_ID)
                .appendQueryParameter("response_type", "code")
                .appendQueryParameter("redirect_uri", redirect.toString())
                .appendQueryParameter("scope", MICROSOFT_SCOPE)
                .appendQueryParameter("prompt", "select_account")
                .appendQueryParameter("state", state)
                .appendQueryParameter("code_challenge", challenge)
                .appendQueryParameter("code_challenge_method", "S256")
                .build()
            try {
                context.startActivity(Intent(Intent.ACTION_VIEW, url).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            } catch (_: ActivityNotFoundException) {
                error(Messages.browserUnavailable)
            }
            withTimeoutOrNull(300_000L.milliseconds) { attempt.reply.await() } ?: error(Messages.signInTimeout)
        } finally {
            pending = null
        }
        val code = response.getQueryParameters("code").singleOrNull()?.takeIf(String::isNotBlank)
            ?: error(Messages.authorizationIncomplete)
        onAuthorized()
        return auth.exchange(code, verifier, redirect.toString())
    }

    fun acceptRedirect(uri: Uri?): Boolean {
        val attempt = pending ?: return false
        return !(uri == null || !uri.isHierarchical || uri.scheme != attempt.redirect.scheme ||
                uri.encodedAuthority != attempt.redirect.encodedAuthority || uri.path != attempt.redirect.path ||
                uri.getQueryParameters("state").singleOrNull() != attempt.state) && attempt.reply.complete(uri)
    }

    private fun redirectUri(context: Context): Uri {
        val certificate = context.packageManager
            .getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
            .signingInfo?.apkContentsSigners?.singleOrNull()
            ?: error(Messages.signingCertificateMissing)
        val hash = MessageDigest.getInstance("SHA-1").digest(certificate.toByteArray())
        return Uri.Builder().scheme("msauth").authority(context.packageName)
            .appendPath(Base64.getEncoder().encodeToString(hash)).build()
    }

    private fun randomToken(): String = urlEncode(ByteArray(32).also(random::nextBytes))
    private fun urlEncode(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)
}
