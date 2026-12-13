/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.anmican.launcher.Messages
import org.json.JSONArray
import org.json.JSONObject

internal const val ANMICAN_CLIENT_ID = "916a8b5e-a89b-43ab-acb8-cc6313286424"
internal const val MICROSOFT_OAUTH = "https://login.microsoftonline.com/consumers/oauth2/v2.0"
internal const val MICROSOFT_SCOPE = "XboxLive.SignIn offline_access"

internal class MicrosoftTokens(val accessToken: String, val refreshToken: String?)
internal class MinecraftSession(val account: LauncherAccount, val accessToken: String, val xuid: String)

internal class MicrosoftAuth {
    private val http = OkHttpClient.Builder()
        .followRedirects(false)
        .callTimeout(20, TimeUnit.SECONDS)
        .build()

    suspend fun exchange(code: String, verifier: String, redirect: String): MicrosoftTokens = microsoftToken(
        "grant_type" to "authorization_code", "code" to code,
        "code_verifier" to verifier, "redirect_uri" to redirect,
    )

    suspend fun refresh(token: String): MicrosoftTokens =
        microsoftToken("grant_type" to "refresh_token", "refresh_token" to token)

    private suspend fun microsoftToken(vararg fields: Pair<String, String>): MicrosoftTokens {
        val form = FormBody.Builder().add("client_id", ANMICAN_CLIENT_ID).add("scope", MICROSOFT_SCOPE)
        fields.forEach { (key, value) -> form.add(key, value) }
        val result = request(Messages.microsoftSignIn, Request.Builder().url("$MICROSOFT_OAUTH/token").post(form.build())) {
            _, body -> if (body?.optString("error") == "invalid_grant") Messages.authorizationExpired else null
        }
        return MicrosoftTokens(result.required("access_token", "Microsoft"), result.text("refresh_token"))
    }

    suspend fun minecraft(microsoftToken: String): MinecraftSession {
        val xbox = request(Messages.xboxSignIn, post(
            "https://user.auth.xboxlive.com/user/authenticate",
            JSONObject().put("Properties", JSONObject()
                .put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=$microsoftToken"))
                .put("RelyingParty", "http://auth.xboxlive.com").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1"))
        val xsts = request(Messages.xboxAuthorization, post(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            JSONObject().put("Properties", JSONObject().put("SandboxId", "RETAIL")
                .put("UserTokens", JSONArray().put(xbox.required("Token", "Xbox"))))
                .put("RelyingParty", "rp://api.minecraftservices.com/").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1")) { _, body ->
            when (body?.optLong("XErr")) {
                2148916233L -> Messages.xboxProfileRequired
                2148916235L -> Messages.xboxRegionUnavailable
                2148916238L -> Messages.xboxChildRestrictions
                else -> null
            }
        }
        val claims = xsts.xboxClaims() ?: error(Messages.xboxPlayerInfoMissing)
        val hash = claims.required("uhs", "Xbox")
        check(hash == xbox.xboxClaims()?.text("uhs")) { Messages.xboxIdentityMismatch }
        val xstsToken = xsts.required("Token", "Xbox")
        val login = request(Messages.minecraftSignIn, post(
            "$MINECRAFT/launcher/login",
            JSONObject().put("xtoken", "XBL3.0 x=$hash;$xstsToken").put("platform", "PC_LAUNCHER"),
        )) { status, _ -> if (status == 403) Messages.minecraftSignInForbidden else null }
        val token = login.required("access_token", "Minecraft")
        val requestId = UUID.randomUUID()
        val entitlements = request(Messages.minecraftEntitlementCheck, bearer(
            "$MINECRAFT/entitlements/license?requestId=$requestId", token,
        )).optJSONArray("items") ?: error(Messages.invalidMinecraftEntitlementResponse)
        check((0 until entitlements.length()).any { index ->
            entitlements.optJSONObject(index)?.optString("name") in playableEntitlements
        }) { Messages.minecraftAccessRequired }
        val profile = request(Messages.minecraftProfileLookup, bearer("$MINECRAFT/minecraft/profile", token)) { status, _ ->
            if (status == 404) Messages.minecraftProfileMissing else null
        }
        val uuid = profile.required("id", "Minecraft")
        check(profileId.matches(uuid)) { Messages.invalidMinecraftPlayerUuid }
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
        )
    }

    private fun post(url: String, body: JSONObject) =
        Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType()))

    private fun bearer(url: String, token: String) = Request.Builder().url(url).header("Authorization", "Bearer $token")

    private suspend fun request(
        label: String,
        request: Request.Builder,
        describeError: (Int, JSONObject?) -> String? = { _, _ -> null },
    ): JSONObject = withContext(Dispatchers.IO) {
        try {
            http.newCall(request.header("Accept", "application/json").build()).execute().use { response ->
                val status = response.code
                val body = response.body.string()
                val fields = runCatching { JSONObject(body) }.getOrNull()
                check(response.isSuccessful) { describeError(status, fields) ?: Messages.failedHttp(label, status) }
                fields ?: error(Messages.unreadableResponseFrom(label))
            }
        } catch (_: IOException) {
            error(Messages.networkError(label))
        }
    }

    private fun JSONObject.xboxClaims() = optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
    private fun JSONObject.text(key: String) = (opt(key) as? String)?.takeIf(String::isNotBlank)
    private fun JSONObject.required(key: String, service: String) = text(key) ?: error(Messages.missingInformationInTheResponse(service))

    private companion object {
        const val MINECRAFT = "https://api.minecraftservices.com"
        val profileId = Regex("[0-9a-fA-F]{32}")
        val playableEntitlements = setOf("game_minecraft", "product_minecraft")
    }
}
