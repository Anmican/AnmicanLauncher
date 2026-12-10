/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.ui.versions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.provider.DocumentsContract
import org.anmican.launcher.version.GameDirectory
import java.nio.file.Files

internal object VersionFolderOpener {
    fun open(context: Context, folder: java.nio.file.Path) {
        check(context.getExternalFilesDir(null)?.let { folder.startsWith(it.toPath()) } != true) {
            "系统文件管理器无法直接访问应用专属目录：$folder"
        }
        check(android.os.Environment.isExternalStorageManager()) { "请先授予所有文件访问权限" }
        check(Files.isDirectory(folder)) { "版本文件夹不存在" }
        val relative = GameDirectory.sharedRoot.relativize(folder)
            .joinToString("/") { it.toString() }
        val uri = DocumentsContract.buildDocumentUri(
            "com.android.externalstorage.documents", "primary:$relative",
        )
        // AOSP DocumentsUI's FilesActivity handles ACTION_VIEW + this directory MIME type.
        val intent = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, DocumentsContract.Document.MIME_TYPE_DIR)
            .putExtra(DocumentsContract.EXTRA_INITIAL_URI, uri)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        var failure: Exception? = null
        for (packageName in listOf(
            "com.google.android.documentsui",
            "com.android.documentsui",
            null
        )) {
            try {
                context.startActivity(Intent(intent).setPackage(packageName))
                return
            } catch (error: ActivityNotFoundException) {
                failure = error
            } catch (error: SecurityException) {
                failure = error
            }
        }
        throw IllegalStateException("未找到支持打开该文件夹的文件管理器：$folder", failure)
    }
}
