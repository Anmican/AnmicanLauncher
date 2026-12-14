/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import java.io.File
import java.util.Locale
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.AfterClass
import org.junit.BeforeClass

/** Local JVM tests have generated resource IDs but no Android Resources instance. */
abstract class StringResourceTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun installTestStrings() {
            resolveString = { id, args ->
                val template = chinese.getValue(id)
                if (args.isEmpty()) template else String.format(Locale.CHINA, template, *args)
            }
        }

        @JvmStatic
        @AfterClass
        fun clearTestStrings() {
            resolveString = { _, _ -> error("String resources not installed for this test") }
        }

        private val chinese by lazy {
            readStrings("app", R.string::class.java) +
                readStrings("lib-jre", org.anmican.launcher.jre.R.string::class.java) +
                readStrings("lib-vulkan", org.anmican.vulkan.R.string::class.java)
        }

        private fun readStrings(module: String, ids: Class<*>): Map<Int, String> {
            val root = File("../$module/src/main/res")
            val entries = mutableMapOf<Int, String>()
            val builder = DocumentBuilderFactory.newInstance().newDocumentBuilder()
            for (dir in listOf("values", "values-zh")) {
                val strings = builder.parse(root.resolve("$dir/strings.xml")).getElementsByTagName("string")
                for (i in 0 until strings.length) {
                    val item = strings.item(i)
                    val name = item.attributes.getNamedItem("name").nodeValue
                    val id = ids.getField(name).getInt(null)
                    entries[id] = item.textContent.removeSurrounding("\"")
                        .replace("\\n", "\n").replace("\\'", "'").replace("\\\"", "\"")
                }
            }
            return entries
        }
    }
}
