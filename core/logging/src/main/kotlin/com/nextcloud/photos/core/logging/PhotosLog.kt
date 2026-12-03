/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.logging

import android.util.Log
import java.io.File
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * The app log (SPEC §4.5): Logcat plus a ring buffer of two files on disk for "Export diagnostics". No personal
 * data: callers log ids and states, never file names or credentials, and hash hosts with [host].
 */
object PhotosLog {
    private var directory: File? = null
    private val writer: ExecutorService = Executors.newSingleThreadExecutor {
        Thread(it, "PhotosLog").apply {
            isDaemon =
                true
        }
    }

    /** Maximum size of the current file before it becomes the previous one. */
    internal const val MAX_FILE_BYTES = 512L * 1024
    internal const val CURRENT = "app.log"
    internal const val PREVIOUS = "app.1.log"

    /** Called once by the Application; until then, messages only go to Logcat. */
    fun init(logDirectory: File) {
        directory = logDirectory.apply { mkdirs() }
    }

    fun d(tag: String, message: String, error: Throwable? = null) = log(Log.DEBUG, tag, message, error)

    fun i(tag: String, message: String, error: Throwable? = null) = log(Log.INFO, tag, message, error)

    fun w(tag: String, message: String, error: Throwable? = null) = log(Log.WARN, tag, message, error)

    fun e(tag: String, message: String, error: Throwable? = null) = log(Log.ERROR, tag, message, error)

    /** A short stable hash of a server host, so logs from one server can be correlated without naming it. */
    fun host(url: String): String {
        val host = url.substringAfter("://").substringBefore('/').substringBefore(':').lowercase()
        val digest = MessageDigest.getInstance("SHA-256").digest(host.toByteArray())
        return "host-" + digest.take(HOST_HASH_BYTES).joinToString("") { "%02x".format(it) }
    }

    /** The log files, oldest first, for the diagnostics export. */
    fun files(): List<File> {
        val dir = directory ?: return emptyList()
        writer.submit {}.get() // flush pending writes
        return listOf(File(dir, PREVIOUS), File(dir, CURRENT)).filter { it.exists() }
    }

    private fun log(priority: Int, tag: String, message: String, error: Throwable?) {
        Log.println(priority, tag, message + (error?.let { "\n" + Log.getStackTraceString(it) } ?: ""))
        val dir = directory ?: return
        val line = "${Instant.now()} ${LEVELS[priority] ?: "?"} $tag: $message" +
            (error?.let { " (${it.javaClass.simpleName})" } ?: "") + "\n"
        writer.execute { append(dir, line) }
    }

    internal fun append(dir: File, line: String) {
        val current = File(dir, CURRENT)
        if (current.length() > MAX_FILE_BYTES) {
            val previous = File(dir, PREVIOUS)
            previous.delete()
            current.renameTo(previous)
        }
        File(dir, CURRENT).appendText(line)
    }

    private const val HOST_HASH_BYTES = 4
    private val LEVELS = mapOf(Log.DEBUG to "D", Log.INFO to "I", Log.WARN to "W", Log.ERROR to "E")
}
