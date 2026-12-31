/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.game.launch

import android.content.Context
import java.nio.file.Path
import org.anmican.launcher.InvalidInput
import org.anmican.launcher.R
import org.anmican.launcher.game.GameSettingsData
import org.anmican.launcher.game.GarbageCollector
import org.anmican.launcher.game.NativeBridge
import org.anmican.launcher.game.ScreenProbe
import org.anmican.launcher.game.utils.NativeLibraries
import org.anmican.launcher.version.metadata.LwjglLibraries
import org.anmican.launcher.version.metadata.WindowBackend

object JvmArguments {

    private const val PRE_TOUCH_ON = "-XX:+AlwaysPreTouch"
    private const val PRE_TOUCH_OFF = "-XX:-AlwaysPreTouch"
    private val GC_OPTION = Regex(
        """-XX:[+-]?(?:Use\w+GC|ZGenerational|G1\w+|Z[A-Z]\w*|(?:Max|Min)(?:GCPauseMillis|HeapFreeRatio)|SoftMaxHeapSize)(?:=.*)?""",
    )

    internal fun build(
        versionArgs: List<String>,
        androidArgs: List<String>,
        customArgs: List<String>,
        settings: GameSettingsData,
        heap: JvmMemory.Heap,
        nativesDir: String,
        classpath: String,
        modulePath: String?,
        addModules: String?,
        notes: MutableList<LaunchNote>,
    ): List<String> {
        val versionWithPaths = withLaunchPaths(versionArgs, nativesDir, classpath, modulePath, addModules, notes)
        val merged = merge(versionWithPaths, androidArgs, JvmMemory.withoutHeapOptions(customArgs))
        val withGc = withGarbageCollector(merged, settings.garbageCollector)
        val withPreTouch = withAlwaysPreTouch(withGc, settings.preTouch.enabled)
        return JvmMemory.withHeapSizes(withPreTouch, heap)
    }

    /** 同名系统属性保留最后一次声明的位置和取值。其他参数可重复，顺序保持不变。 */
    private fun merge(vararg sources: List<String>): List<String> {
        val seen = mutableSetOf<String>()
        return sources.flatMap { it }.asReversed().filter { argument ->
            !argument.startsWith("-D") || seen.add(argument.substringBefore('='))
        }.asReversed()
    }

    internal fun memoryOptionsSummary(args: List<String>): String {
        val collectors = linkedSetOf<String>()
        for (arg in args) {
            if (!arg.endsWith("GC") || !GC_OPTION.matches(arg)) continue
            when {
                arg.startsWith("-XX:+Use") -> collectors.add(arg)
                arg.startsWith("-XX:-Use") -> collectors.remove(arg.replaceFirst("-XX:-", "-XX:+"))
            }
        }
        val gc = collectors.joinToString().ifEmpty { "JVM default" }
        val preTouch = args.lastOrNull(::isAlwaysPreTouch) ?: "JVM default"
        return "GC=$gc, PreTouch=$preTouch"
    }

    private fun isAlwaysPreTouch(option: String): Boolean =
        option == PRE_TOUCH_ON || option == PRE_TOUCH_OFF

    private fun withGarbageCollector(args: List<String>, collector: GarbageCollector): List<String> {
        val option = when (collector) {
            GarbageCollector.VERSION -> return args
            GarbageCollector.G1GC -> "-XX:+UseG1GC"
            GarbageCollector.ZGC -> "-XX:+UseZGC"
        }
        return args.filterNot(GC_OPTION::matches) + option
    }

    private fun withAlwaysPreTouch(args: List<String>, enabled: Boolean?): List<String> {
        if (enabled == null) return args
        val option = if (enabled) PRE_TOUCH_ON else PRE_TOUCH_OFF
        return args.filterNot(::isAlwaysPreTouch) + option
    }

    private fun withLaunchPaths(
        arguments: List<String>,
        nativesDir: String,
        classpath: String,
        modulePath: String?,
        addModules: String?,
        notes: MutableList<LaunchNote>,
    ): List<String> = buildList {
        addAll(arguments)
        if (property(arguments, "java.library.path") == null) {
            add("-Djava.library.path=$nativesDir")
            notes += LaunchNote.LibraryPathFallback(nativesDir)
        }
        if (arguments.none { it == "-cp" || it.startsWith("-cp=") || it == "-classpath" }) {
            add("-cp")
            add(classpath)
            notes += LaunchNote.ClasspathFallback
        }
        if (modulePath != null) {
            add("--module-path")
            add(modulePath)
            addModules?.let {
                add("--add-modules")
                add(it)
            }
            notes += LaunchNote.ModulePath(modulePath, addModules)
        }
    }

    internal fun forAndroid(
        context: Context,
        modules: Map<String, String>,
        request: GameRequest,
        extractionDirectory: Path,
        jnaDirectory: Path?,
        agent: ScreenProbe.Agent?,
    ): List<String> = buildList {
        // ZGC enables NUMA ergonomically; Android blocks get_mempolicy with SIGSYS.
        add("-XX:-UseNUMA")
        add("-Dorg.lwjgl.system.SharedLibraryExtractPath=$extractionDirectory")
        addJnaArguments(jnaDirectory)
        addLwjglArguments(context, modules)
        when (request.backend) {
            WindowBackend.SDL -> addSdlArguments(context)
            WindowBackend.GLFW -> addGlfwArguments(context, checkNotNull(request.components.glRenderer))
        }
        if (agent != null) add("-javaagent:${agent.jar}=${agent.library}")
    }

    private fun MutableList<String>.addJnaArguments(jnaDirectory: Path?) {
        // HotSpot identifies as Linux; never extract the glibc JNI binary from the game JAR.
        add("-Djna.nosys=true")
        add("-Djna.noclasspath=true")
        if (jnaDirectory != null) add("-Djna.boot.library.path=$jnaDirectory")
    }

    private fun MutableList<String>.addLwjglArguments(context: Context, modules: Map<String, String>) {
        val directories = linkedSetOf<String>()
        for ((artifact, version) in modules) {
            val shared = LwjglLibraries.shared[artifact]
            if (shared != null) {
                val (key, file) = shared
                add("-Dorg.lwjgl.$key.libname=${NativeBridge.direct(context, file)}")
            } else {
                val name = "lib" + artifact.replace('-', '_') + ".so"
                val series = version.substringBeforeLast('.')
                directories += NativeBridge.marker(context, "lwjgl/$series/$name").parent.toString()
            }
        }
        val allocator = if ("lwjgl-jemalloc" in modules) "jemalloc" else "system"
        add("-Dorg.lwjgl.system.allocator=$allocator")
        if (directories.isNotEmpty()) add("-Dorg.lwjgl.librarypath=" + directories.joinToString(":"))
    }

    private fun MutableList<String>.addSdlArguments(context: Context) {
        val sdl = NativeLibraries.directPath(context, "libanmican_sdl.so")
        add("-Dorg.lwjgl.vulkan.libname=libvulkan.so")
        add("-Dorg.lwjgl.egl.libname=libEGL.so")
        add("-Dorg.lwjgl.sdl.libname=$sdl")
    }

    private fun MutableList<String>.addGlfwArguments(context: Context, renderer: GlRenderer) {
        val glfw = NativeLibraries.directPath(context, "libglfw.so")
        add("-Dorg.lwjgl.glfw.libname=$glfw")
        add("-Dorg.lwjgl.egl.libname=${renderer.egl}")
        add("-Dorg.lwjgl.opengl.libname=${renderer.gl}")
    }

    internal fun property(args: List<String>, name: String): String? {
        val key = "-D$name"
        return args.lastOrNull { it.substringBefore('=') == key }?.substringAfter('=', "")
    }

    /**
     * Parses a user-supplied JVM argument string into individual arguments.
     * Supports whitespace/newline separation, single/double quotes, and backslash escapes.
     */
    fun parseCustomArgs(raw: String?): List<String> {
        if (raw.isNullOrBlank()) return emptyList()
        if ('\u0000' in raw)
            throw InvalidInput(R.string.jvm_arguments_cannot_contain_null_characters)

        val result = mutableListOf<String>()
        val current = StringBuilder()
        var quote: Char? = null
        var hasToken = false
        var i = 0

        while (i < raw.length) {
            val ch = raw[i]
            when (quote) {
                '\'' -> {
                    if (ch == '\'') quote = null else current.append(ch)
                }
                '"' -> {
                    if (ch == '"') {
                        quote = null
                    } else if (ch == '\\' && i + 1 < raw.length && (raw[i + 1] == '"' || raw[i + 1] == '\\')) {
                        i++
                        current.append(raw[i])
                    } else {
                        current.append(ch)
                    }
                }
                null -> {
                    when {
                        ch.isWhitespace() -> {
                            if (hasToken) {
                                result += current.toString()
                                current.clear()
                                hasToken = false
                            }
                        }
                        ch == '\'' || ch == '"' -> {
                            quote = ch
                            hasToken = true
                        }
                        ch == '\\' && i + 1 < raw.length && (raw[i + 1].isWhitespace() || raw[i + 1] == '\'' || raw[i + 1] == '"' || raw[i + 1] == '\\') -> {
                            i++
                            current.append(raw[i])
                            hasToken = true
                        }
                        else -> {
                            current.append(ch)
                            hasToken = true
                        }
                    }
                }
            }
            i++
        }

        if (quote != null) throw InvalidInput(R.string.unclosed_quote_in_jvm_arguments)
        if (hasToken) {
            result += current.toString()
        }
        return result
    }
}
