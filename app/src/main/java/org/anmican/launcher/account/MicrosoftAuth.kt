/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resumeWithException
import kotlin.coroutines.resume
import kotlin.time.Duration.Companion.seconds
import kotlin.time.TimeMark
import kotlin.time.TimeSource
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.RequestBody.Companion.toRequestBody
import org.anmican.launcher.InvalidState
import org.anmican.launcher.R
import org.anmican.launcher.appString
import org.json.JSONArray
import org.json.JSONObject

internal const val ANMICAN_CLIENT_ID = "916a8b5e-a89b-43ab-acb8-cc6313286424"
internal const val MICROSOFT_OAUTH = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
internal const val MICROSOFT_SCOPE = "XboxLive.SignIn offline_access"

internal class MicrosoftTokens(val accessToken: String, val refreshToken: String?)
internal class MinecraftSession(
    val account: LauncherAccount,
    val accessToken: String,
    val xuid: String,
    val refreshAfter: TimeMark?,
)

internal class MicrosoftAuth(
    private val http: Call.Factory = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .build(),
) {
    suspend fun exchange(code: String, verifier: String, redirect: String): MicrosoftTokens = microsoftToken(
        "grant_type" to "authorization_code", "code" to code,
        "code_verifier" to verifier, "redirect_uri" to redirect,
    )

    suspend fun refresh(token: String): MicrosoftTokens =
        microsoftToken("grant_type" to "refresh_token", "refresh_token" to token)

    private suspend fun microsoftToken(vararg fields: Pair<String, String>): MicrosoftTokens {
        val form = FormBody.Builder().add("client_id", ANMICAN_CLIENT_ID).add("scope", MICROSOFT_SCOPE)
        fields.forEach { (key, value) -> form.add(key, value) }
        val result = request(appString(R.string.microsoft_sign_in), Request.Builder().url("$MICROSOFT_OAUTH/token").post(form.build())) {
            _, body -> if (body?.optString("error") == "invalid_grant") appString(R.string.authorization_expired) else null
        }
        return MicrosoftTokens(result.required("access_token", "Microsoft"), result.text("refresh_token"))
    }

    suspend fun minecraft(microsoftToken: String): MinecraftSession {
        val xbox = request(appString(R.string.xbox_sign_in), post(
            "https://user.auth.xboxlive.com/user/authenticate",
            JSONObject().put("Properties", JSONObject()
                .put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=$microsoftToken"))
                .put("RelyingParty", "http://auth.xboxlive.com").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1"))
        val xsts = request(appString(R.string.xbox_authorization), post(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            JSONObject().put("Properties", JSONObject().put("SandboxId", "RETAIL")
                .put("UserTokens", JSONArray().put(xbox.required("Token", "Xbox"))))
                .put("RelyingParty", "rp://api.minecraftservices.com/").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1")) { _, body ->
            when (body?.optLong("XErr")) {
                2148916233L -> appString(R.string.xbox_profile_required)
                2148916235L -> appString(R.string.xbox_region_unavailable)
                2148916238L -> appString(R.string.xbox_child_restrictions)
                else -> null
            }
        }
        val claims = xsts.xboxClaims() ?: throw InvalidState(R.string.xbox_player_info_missing)
        val hash = claims.required("uhs", "Xbox")
        if (hash != xbox.xboxClaims()?.text("uhs")) throw InvalidState(R.string.xbox_identity_mismatch)
        val xstsToken = xsts.required("Token", "Xbox")
        val loginStarted = TimeSource.Monotonic.markNow()
        val login = request(appString(R.string.minecraft_sign_in), post(
            "$MINECRAFT/launcher/login",
            JSONObject().put("xtoken", "XBL3.0 x=$hash;$xstsToken").put("platform", "PC_LAUNCHER"),
        )) { status, _ -> if (status == 403) appString(R.string.minecraft_sign_in_forbidden) else null }
        val token = login.required("access_token", "Minecraft")
        val requestId = UUID.randomUUID()
        val entitlements = request(appString(R.string.minecraft_entitlement_check), bearer(
            "$MINECRAFT/entitlements/license?requestId=$requestId", token,
        )).optJSONArray("items") ?: throw InvalidState(R.string.invalid_minecraft_entitlement_response)
        check((0 until entitlements.length()).any { index ->
            entitlements.optJSONObject(index)?.optString("name") in playableEntitlements
        }) { appString(R.string.minecraft_access_required) }
        val profile = request(appString(R.string.minecraft_profile_lookup), bearer("$MINECRAFT/minecraft/profile", token)) { status, _ ->
            if (status == 404) appString(R.string.minecraft_profile_missing) else null
        }
        val uuid = profile.required("id", "Minecraft")
        if (!profileId.matches(uuid)) throw InvalidState(R.string.invalid_minecraft_player_uuid)
        return MinecraftSession(
            LauncherAccount(uuid.lowercase(), profile.required("name", "Minecraft"), AccountType.MICROSOFT,
                profile.optJSONArray("skins")?.let { skins ->
                    (0 until skins.length()).firstNotNullOfOrNull { index ->
                        val skin = skins.optJSONObject(index)
                        if (skin?.optString("state") == "ACTIVE") textureHash(skin.optString("url")) else null
                    }
                }),
            token,
            claims.text("xid") ?: xbox.xboxClaims()?.text("xid") ?: "0",
            login.optLong("expires_in").takeIf { it > 0 }?.let {
                loginStarted + (it - minOf(60, it / 10)).seconds
            },
        )
    }

    private fun post(url: String, body: JSONObject) =
        Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType()))

    private fun bearer(url: String, token: String) = Request.Builder().url(url).header("Authorization", "Bearer $token")

    private suspend fun request(
        label: String,
        request: Request.Builder,
        describeError: (Int, JSONObject?) -> String? = { _, _ -> null },
    ): JSONObject = suspendCancellableCoroutine { continuation ->
        val call = http.newCall(request.header("Accept", "application/json").build())
        continuation.invokeOnCancellation { call.cancel() }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                continuation.resumeWithException(InvalidState(R.string.network_error, label))
            }

            override fun onResponse(call: Call, response: Response) {
                val result = runCatching {
                    response.use {
                        val body = it.body.string()
                        val fields = runCatching { JSONObject(body) }.getOrNull()
                        check(it.isSuccessful) {
                            describeError(it.code, fields) ?: appString(R.string.failed_http, label, it.code)
                        }
                        fields ?: throw InvalidState(R.string.unreadable_response_from, label)
                    }
                }
                val error = result.exceptionOrNull()
                if (error == null) continuation.resume(result.getOrThrow())
                else continuation.resumeWithException(
                    if (error is IOException) InvalidState(R.string.network_error, label) else error
                )
            }
        })
    }

    private fun JSONObject.xboxClaims() = optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
    private fun JSONObject.text(key: String) = (opt(key) as? String)?.takeIf(String::isNotBlank)
    private fun JSONObject.required(key: String, service: String) = text(key) ?: throw InvalidState(R.string.missing_information_in_the_response, service)

    private companion object {
        const val MINECRAFT = "https://api.minecraftservices.com"
        val profileId = Regex("[0-9a-fA-F]{32}")
        val playableEntitlements = setOf("game_minecraft", "product_minecraft")
    }
}
