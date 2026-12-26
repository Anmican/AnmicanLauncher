/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher

import org.junit.AfterClass
import org.junit.BeforeClass

/** JVM tests compare resource IDs and arguments without loading Android translations. */
abstract class StringResourceTest {
    companion object {
        @JvmStatic
        @BeforeClass
        fun installTestStrings() {
            resolveString = { id, args -> "string/$id${args.contentDeepToString()}" }
        }

        @JvmStatic
        @AfterClass
        fun clearTestStrings() {
            resolveString = { _, _ -> error("String resources not installed for this test") }
        }
    }
}
