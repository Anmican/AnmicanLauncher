/*
 * Copyright (c) 2026 Anmican
 *
 * This Source Code Form is subject to the terms of the Mozilla Public License, v. 2.0. If a copy of the MPL was not distributed with this file, You can obtain one at https://mozilla.org/MPL/2.0/.
 */

package org.anmican.launcher.utils

import java.nio.channels.FileChannel
import java.nio.channels.FileLock
import java.nio.channels.OverlappingFileLockException
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.CREATE
import java.nio.file.StandardOpenOption.READ
import java.nio.file.StandardOpenOption.WRITE

class FileLeaseBusyException(message: String) : IllegalStateException(message)

/** JVM shared readers reuse one OS lock; other processes still observe the same lock file. */
class FileLease private constructor(private val path: Path, private val entry: Entry) :
    AutoCloseable {
    private var closed = false
    override fun close() = synchronized(entries) {
        if (!closed) {
            closed = true
            if (--entry.readers == 0) {
                entries.remove(path)
                try {
                    entry.lock.release()
                } finally {
                    entry.channel.close()
                }
            }
        }
    }

    private class Entry(
        val channel: FileChannel,
        val lock: FileLock,
        val shared: Boolean,
        var readers: Int = 1
    )

    companion object {
        private val entries = mutableMapOf<Path, Entry>()
        fun acquire(file: Path, shared: Boolean, busyMessage: String): FileLease =
            synchronized(entries) {
                val path = file.toAbsolutePath().normalize()
                entries[path]?.let {
                    if (!shared || !it.shared) throw FileLeaseBusyException(busyMessage)
                    it.readers++
                    return@synchronized FileLease(path, it)
                }
                Files.createDirectories(path.parent)
                val channel = FileChannel.open(path, CREATE, READ, WRITE)
                try {
                    val lock = try {
                        channel.tryLock(0, Long.MAX_VALUE, shared)
                    } catch (_: OverlappingFileLockException) {
                        null
                    }
                    if (lock == null) throw FileLeaseBusyException(busyMessage)
                    val entry = Entry(channel, lock, shared)
                    entries[path] = entry
                    FileLease(path, entry)
                } catch (error: Throwable) {
                    channel.close(); throw error
                }
            }
    }
}
