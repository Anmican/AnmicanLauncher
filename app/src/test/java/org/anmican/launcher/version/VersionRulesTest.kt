package org.anmican.launcher.version

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.anmican.launcher.R
import org.anmican.launcher.StringResourceTest
import org.anmican.launcher.appString
import org.anmican.launcher.version.metadata.OsRule
import org.anmican.launcher.version.metadata.Rule
import org.anmican.launcher.version.metadata.VersionJson
import org.anmican.launcher.version.metadata.VersionRuleContext
import org.anmican.launcher.version.metadata.resolveLibraries

/**
 * Exercises version JSON rules through the resolved libraries.
 */
class VersionRulesTest : StringResourceTest() {

    private val linux = VersionRuleContext("linux", "arm64")
    private val windows = VersionRuleContext("windows", "x86_64")

    private fun isAllowed(
        rules: List<Rule>?,
        context: VersionRuleContext,
        notes: MutableList<String>? = null,
    ): Boolean {
        val library = VersionJson.Library(name = "test:library:1", rules = rules)
        val result = VersionJson(libraries = listOf(library)).resolveLibraries(context, notes)
        return result.classpath.isNotEmpty()
    }

    @Test
    fun `没有 rules 的库无条件适用`() {
        assertTrue(isAllowed(null, linux))
        assertFalse(isAllowed(emptyList(), windows))
    }

    @Test
    fun `只有 allow-linux 时 windows 不适用`() {
        val rules = listOf(Rule(action = "allow", os = OsRule(name = "linux")))
        assertTrue(isAllowed(rules, linux))
        assertFalse(isAllowed(rules, windows))
    }

    @Test
    fun `按最后命中的规则筛选库并保留声明顺序`() {
        val allow = Rule(action = "allow")
        val linuxArm64 = Rule(action = "allow", os = OsRule(name = "linux", arch = "arm64"))
        val denyLinux = linuxArm64.copy(action = "disallow")
        val windowsOnly = Rule(action = "allow", os = OsRule(name = "windows"))
        val version = VersionJson(libraries = listOf(
            VersionJson.Library(name = "test:common:1"),
            VersionJson.Library(name = "test:linux:1", rules = listOf(allow, linuxArm64)),
            VersionJson.Library(name = "test:excluded:1", rules = listOf(allow, denyLinux)),
            VersionJson.Library(name = "test:common-last:1", rules = listOf(linuxArm64, allow, windowsOnly)),
            VersionJson.Library(name = "test:windows:1", rules = listOf(windowsOnly)),
        ))
        val resolved = version.resolveLibraries(linux)
        assertEquals(
            listOf("test:common:1", "test:linux:1", "test:common-last:1"),
            resolved.classpath.map { it.name },
        )
    }

    @Test
    fun `只有 disallow-windows 时两个平台都不适用`() {
        val rules = listOf(Rule(action = "disallow", os = OsRule(name = "windows")))
        assertFalse(isAllowed(rules, windows))
        // 默认是「不适用」，但这里没有任何规则命中 linux，所以仍然是 false
        assertFalse(isAllowed(rules, linux))
    }

    @Test
    fun `顺序覆盖：后面的规则压前面的`() {
        val rules = listOf(
            Rule(action = "allow", os = OsRule(name = "linux")),
            Rule(action = "disallow", os = OsRule(name = "linux", arch = "arm64")),
        )
        assertTrue(isAllowed(rules, VersionRuleContext("linux", "x86_64")))
        assertFalse(isAllowed(rules, linux))
    }

    @Test
    fun `arch 不匹配就不命中`() {
        val rules = listOf(Rule(action = "allow", os = OsRule(name = "linux", arch = "x86_64")))
        assertFalse(isAllowed(rules, linux))
    }

    @Test
    fun `features 未声明视为 false`() {
        val demoOnly = listOf(Rule(action = "allow", features = mapOf("is_demo_user" to true)))
        assertFalse(isAllowed(demoOnly, linux))

        val notDemo = listOf(Rule(action = "allow", features = mapOf("is_demo_user" to false)))
        assertTrue(isAllowed(notDemo, linux))

        val withDemo = linux.copy(features = setOf("is_demo_user"))
        assertTrue(isAllowed(demoOnly, withDemo))
    }

    @Test
    fun `os_version 规则在画像无系统版本时不命中并留痕`() {
        val rules = listOf(
            Rule(action = "allow", os = OsRule(name = "windows", version = "^10\\.")),
        )
        val notes = mutableListOf<String>()
        // 名字对不上直接不命中
        assertFalse(isAllowed(rules, linux, notes))

        val winNoVersion = VersionRuleContext("windows", "x86_64")
        assertFalse(isAllowed(rules, winNoVersion, notes))
        assertEquals(listOf(appString(R.string.missing_os_version, rules.single().os?.version)), notes)

        val win11 = VersionRuleContext("windows", "x86_64", osVersion = "11")
        assertFalse(isAllowed(rules, win11, mutableListOf()))
    }
}
