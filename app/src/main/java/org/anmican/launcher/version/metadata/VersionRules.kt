/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.version.metadata

import kotlinx.serialization.Serializable
import org.anmican.launcher.R
import org.anmican.launcher.appString

@Serializable
data class Rule(
    val action: String? = null,
    val os: OsRule? = null,
    val features: Map<String, Boolean>? = null,
)

@Serializable
data class OsRule(
    val name: String? = null,
    val arch: String? = null,
    val version: String? = null,
    val versionRange: OsVersionRange? = null,
)

@Serializable
data class OsVersionRange(val min: String? = null, val max: String? = null)

/**
 * `rules` 的语义（按官方 launcher 的实际行为）：
 *
 * 1. 没有 `rules` → 无条件适用；显式空数组没有命中的 allow，故不适用；
 * 2. 有 `rules` 时**默认不适用**，按数组顺序逐条匹配，命中的规则用自己的 `action` 覆盖当前判定；
 * 3. 最后 `action == "allow"` 才算适用。
 *
 * `features` 的判定：规则里写的 feature，只有画像里**显式声明为 true** 才算命中，未声明视为 false。
 * 所以 `{"features": {"is_demo_user": false}}` 对普通启动命中，
 * `{"features": {"has_custom_resolution": true}}` 只有真带自定义分辨率参数时才命中。
 */
internal enum class RuleApplicability { EXCLUDED, COMMON, LINUX }

internal object RuleEngine {
    fun applicability(
        rules: List<Rule>?,
        profile: VersionRuleContext,
        notes: MutableList<String>? = null,
    ): RuleApplicability {
        if (rules == null) return RuleApplicability.COMMON
        var result = RuleApplicability.EXCLUDED
        for (rule in rules) {
            if (matches(rule, profile, notes)) {
                result = when {
                    rule.action != "allow" -> RuleApplicability.EXCLUDED
                    rule.os?.name.equals("linux", ignoreCase = true) -> RuleApplicability.LINUX
                    else -> RuleApplicability.COMMON
                }
            }
        }
        return result
    }

    private fun matches(
        rule: Rule,
        profile: VersionRuleContext,
        notes: MutableList<String>?
    ): Boolean {
        rule.os?.let { os ->
            if (os.name != null && !os.name.equals(profile.osName, ignoreCase = true)) return false
            if (os.arch != null && !os.arch.equals(profile.osArch, ignoreCase = true)) return false
            os.versionRange?.let { range ->
                val actual = profile.osVersion ?: return false
                fun compare(left: String, right: String): Int {
                    val a = left.split('.').map { it.toIntOrNull() ?: return 0 }
                    val b = right.split('.').map { it.toIntOrNull() ?: return 0 }
                    for (i in 0 until maxOf(a.size, b.size)) {
                        val c = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
                        if (c != 0) return c
                    }
                    return 0
                }
                if (range.min != null && compare(actual, range.min) < 0) return false
                if (range.max != null && compare(actual, range.max) >= 0) return false
            }
            if (os.version != null) {
                val actual = profile.osVersion
                if (actual == null) {
                    notes?.add(appString(R.string.missing_os_version, os.version))
                    return false
                } else if (!runCatching { Regex(os.version).containsMatchIn(actual) }.getOrDefault(
                        false
                    )
                ) {
                    return false
                }
            }
        }

        rule.features?.forEach { (key, wanted) ->
            val present = profile.features.contains(key)
            if (present != wanted) return false
        }

        // 既没有 os 也没有 features 的规则视为命中（例如纯 {"action":"allow"}）
        return true
    }
}

internal data class ResolvedLibraries(
    val common: List<ResolvedLibrary>,
    val linux: List<ResolvedLibrary>,
    val natives: NativeRequirements,
) {
    val classpath get() = (common + linux).sortedBy { it.index }.map { it.library }
}

internal data class NativeRequirements(
    val jna: MavenLibrary?,
    val lwjgl: List<MavenLibrary>,
) {
    val all = lwjgl + listOfNotNull(jna)

    companion object {
        const val JNA = "net.java.dev.jna:jna"
    }
}

internal data class ResolvedLibrary(val index: Int, val library: VersionJson.Library)

data class VersionRuleContext(
    val osName: String,
    val osArch: String,
    val osVersion: String? = null,
    val features: Set<String> = emptySet(),
    val label: String = "$osName-$osArch",
) {
    internal fun withFeatures(overrides: Map<String, Boolean>): VersionRuleContext =
        copy(features = (features - overrides.keys) + overrides.filterValues { it }.keys)

    companion object {
        val ANDROID_ARM64 = VersionRuleContext("linux", "arm64", label = "android-arm64")
        internal val ANDROID_ARM64_GAME = ANDROID_ARM64
            .withFeatures(mapOf("has_custom_resolution" to true))
    }
}
