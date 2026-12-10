/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.download

import java.nio.file.Path

data class DownloadItem(
    val url: String,
    val destination: Path,
    val expectedHash: ExpectedHash? = null,
    val expectedSize: Long? = null,
)

data class DownloadTask(val items: List<DownloadItem>, val parallelism: Int = 8)

enum class DownloadMode { VerifyOnly, VerifyAndDownload }
