/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.util.UUID
import java.util.concurrent.TimeUnit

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
        val result = request("Microsoft 登录", Request.Builder().url("$MICROSOFT_OAUTH/token").post(form.build())) {
            _, body -> if (body?.optString("error") == "invalid_grant") "Microsoft 授权已失效，请重新登录" else null
        }
        return MicrosoftTokens(result.required("access_token", "Microsoft"), result.text("refresh_token"))
    }

    suspend fun minecraft(microsoftToken: String): MinecraftSession {
        val xbox = request("Xbox 登录", post(
            "https://user.auth.xboxlive.com/user/authenticate",
            JSONObject().put("Properties", JSONObject()
                .put("AuthMethod", "RPS").put("SiteName", "user.auth.xboxlive.com")
                .put("RpsTicket", "d=$microsoftToken"))
                .put("RelyingParty", "http://auth.xboxlive.com").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1"))
        val xsts = request("Xbox 授权", post(
            "https://xsts.auth.xboxlive.com/xsts/authorize",
            JSONObject().put("Properties", JSONObject().put("SandboxId", "RETAIL")
                .put("UserTokens", JSONArray().put(xbox.required("Token", "Xbox"))))
                .put("RelyingParty", "rp://api.minecraftservices.com/").put("TokenType", "JWT"),
        ).header("x-xbl-contract-version", "1")) { _, body ->
            when (body?.optLong("XErr")) {
                2148916233L -> "此 Microsoft 账号还没有 Xbox 档案，请先到 Xbox 创建档案"
                2148916235L -> "当前账号所在地区无法使用 Xbox 服务"
                2148916238L -> "此 Xbox 儿童账号需要家庭组管理，或尚未获准访问"
                else -> null
            }
        }
        val claims = xsts.xboxClaims() ?: error("Xbox 授权缺少玩家信息")
        val hash = claims.required("uhs", "Xbox")
        check(hash == xbox.xboxClaims()?.text("uhs")) { "Xbox 登录返回了不同的玩家身份，请重试" }
        val xstsToken = xsts.required("Token", "Xbox")
        val login = request("Minecraft 登录", post(
            "$MINECRAFT/launcher/login",
            JSONObject().put("xtoken", "XBL3.0 x=$hash;$xstsToken").put("platform", "PC_LAUNCHER"),
        )) { status, _ -> if (status == 403) "Minecraft 服务拒绝了此应用的登录（HTTP 403）" else null }
        val token = login.required("access_token", "Minecraft")
        val requestId = UUID.randomUUID()
        val entitlements = request("检查 Minecraft 游玩权限", bearer(
            "$MINECRAFT/entitlements/license?requestId=$requestId", token,
        )).optJSONArray("items") ?: error("Minecraft 返回的游玩权限无效")
        check((0 until entitlements.length()).any { index ->
            entitlements.optJSONObject(index)?.optString("name") in playableEntitlements
        }) { "此账号没有 Minecraft Java 版游玩权限" }
        val profile = request("读取 Minecraft 玩家档案", bearer("$MINECRAFT/minecraft/profile", token)) { status, _ ->
            if (status == 404) "暂时找不到 Minecraft Java 版档案，请确认该账号已在 Minecraft 创建 Java 玩家档案" else null
        }
        val uuid = profile.required("id", "Minecraft")
        check(profileId.matches(uuid)) { "Minecraft 返回了无效的玩家 UUID" }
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
                check(response.isSuccessful) { describeError(status, fields) ?: "$label 失败（HTTP $status）" }
                fields ?: error("$label 返回了无法读取的响应")
            }
        } catch (_: IOException) {
            error("$label 时网络连接失败，请检查网络后重试")
        }
    }

    private fun JSONObject.xboxClaims() = optJSONObject("DisplayClaims")?.optJSONArray("xui")?.optJSONObject(0)
    private fun JSONObject.text(key: String) = (opt(key) as? String)?.takeIf(String::isNotBlank)
    private fun JSONObject.required(key: String, service: String) = text(key) ?: error("$service 响应缺少必要信息")

    private companion object {
        const val MINECRAFT = "https://api.minecraftservices.com"
        val profileId = Regex("[0-9a-fA-F]{32}")
        val playableEntitlements = setOf("game_minecraft", "product_minecraft")
    }
}
