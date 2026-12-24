package org.anmican.launcher.version.mods

import org.junit.Assert.assertEquals
import org.junit.Test

class McimTranslateTest {
    @Test fun encodesBatchRequestWithProjectIdsObject() {
        assertEquals(
            """{"project_ids":["1KVo5zza","AANobbMI"]}""",
            McimTranslate.encodeBatchRequest(listOf("1KVo5zza", "AANobbMI")),
        )
    }
}
