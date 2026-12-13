/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.account

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.AtomicFile
import java.io.FileNotFoundException
import java.security.GeneralSecurityException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.anmican.launcher.R

internal class MicrosoftCredentials(private val context: Context) {
    suspend fun read(id: String): String? = withContext(Dispatchers.IO) {
        val bytes = try {
            file(id).readFully()
        } catch (_: FileNotFoundException) {
            return@withContext null
        }
        if (bytes.size <= IV_SIZE) return@withContext null
        try {
            val key = keys().getKey(KEY, null) as? SecretKey ?: return@withContext null
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, bytes, 0, IV_SIZE))
            cipher.updateAAD(id.encodeToByteArray())
            cipher.doFinal(bytes, IV_SIZE, bytes.size - IV_SIZE).decodeToString()
        } catch (_: GeneralSecurityException) {
            null
        }
    }

    suspend fun write(id: String, token: String) = withContext(Dispatchers.IO) {
        val target = file(id)
        val key = keys().getKey(KEY, null) as? SecretKey ?: KeyGenerator
            .getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
            .apply {
                init(KeyGenParameterSpec.Builder(KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                    .setKeySize(256)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .build())
            }.generateKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        cipher.updateAAD(id.encodeToByteArray())
        check(cipher.iv.size == IV_SIZE) { context.getString(R.string.cannot_encrypt_microsoft_credentials) }
        val bytes = cipher.iv + cipher.doFinal(token.encodeToByteArray())
        val stream = target.startWrite()
        try {
            stream.write(bytes)
            target.finishWrite(stream)
        } catch (failure: Exception) {
            target.failWrite(stream)
            throw failure
        }
    }

    suspend fun remove(id: String) = withContext(Dispatchers.IO) {
        val target = file(id)
        target.delete()
        check(listOf("", ".bak", ".new").all { suffix ->
            java.nio.file.Files.notExists(target.baseFile.toPath().resolveSibling(id + suffix))
        }) { context.getString(R.string.microsoft_cleanup_pending) }
    }

    private fun file(id: String): AtomicFile {
        require(accountId.matches(id)) { context.getString(R.string.invalid_microsoft_player_uuid) }
        return AtomicFile(context.noBackupFilesDir.resolve("microsoft-accounts/$id"))
    }

    private fun keys() = KeyStore.getInstance(PROVIDER).apply { load(null) }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val KEY = "anmican.microsoft.refresh-token"
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val IV_SIZE = 12
        val accountId = Regex("[0-9a-f]{32}")
    }
}
