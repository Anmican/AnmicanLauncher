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
import java.nio.file.Files
import org.anmican.launcher.R
import org.anmican.launcher.version.GameDirectory

internal object VersionFolderOpener {
    fun open(context: Context, folder: java.nio.file.Path) {
        check(context.getExternalFilesDir(null)?.let { folder.startsWith(it.toPath()) } != true) {
            context.getString(R.string.app_storage_restricted, folder)
        }
        check(android.os.Environment.isExternalStorageManager()) { context.getString(R.string.allow_all_files_access_first) }
        check(Files.isDirectory(folder)) { context.getString(R.string.version_folder_missing) }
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
        throw IllegalStateException(context.getString(R.string.no_file_manager, folder), failure)
    }
}
