/*
 * Nextcloud Photos - Android Client
 *
 * SPDX-FileCopyrightText: 2026 Nextcloud GmbH and Nextcloud contributors
 * SPDX-License-Identifier: AGPL-3.0-or-later
 */
package com.nextcloud.photos.core.testing

import android.app.PendingIntent
import android.content.ClipData
import android.content.ContentProvider
import android.content.ContentValues
import android.content.Intent
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import java.io.File

/**
 * An in-memory MediaStore for Robolectric tests (`Robolectric.setupContentProvider(FakeMediaStore::class.java,
 * MediaStore.AUTHORITY)`): the images and video collections per volume (`content://media/<volume>/images/media`),
 * `MediaStore.getVersion` and `MediaStore.getGeneration`, with `GENERATION_ADDED`/`GENERATION_MODIFIED` kept as
 * MediaProvider keeps them, `IS_PENDING` rows left out, and partial access ([showOnly]) as Android 14's "Select
 * photos". File contents ([insert] `bytes`) can be opened.
 *
 * Removal as Android 11+ has it: `MediaStore.createTrashRequest`/`createDeleteRequest` are recorded ([requests]) and
 * only applied when the test plays the user who allows them ([allowRequests]); trashed files are left out of queries.
 * `ContentResolver.delete` (Android 10 and older) removes a file directly.
 */
@Suppress("TooManyFunctions") // a ContentProvider plus what tests change
class FakeMediaStore : ContentProvider() {
    private lateinit var db: SQLiteDatabase
    private val contents = HashMap<Long, ByteArray>()

    /** `MediaStore.getVersion`; [rebuild] changes it. */
    var version: String = "1"
        private set

    /** `MediaStore.getGeneration`, the same for every volume here. */
    var generation: Long = 0
        private set

    /** How many queries ran, and how many rows they returned, to show what a pass read. */
    var queries: Int = 0
        private set
    var rowsReturned: Int = 0
        private set

    private var visibleIds: Set<Long>? = null

    /** A request of `MediaStore.create*Request` that waits for the user: the method and the files' URIs. */
    data class Request(val method: String, val uris: List<Uri>)

    /** The system requests the app created, in order; [allowRequests] applies and clears them. */
    val requests = mutableListOf<Request>()

    /** Every file a request or a delete ever removed or trashed. */
    val removed = mutableListOf<Long>()

    override fun onCreate(): Boolean {
        db = SQLiteDatabase.create(null)
        db.execSQL(
            """CREATE TABLE files (_id INTEGER PRIMARY KEY AUTOINCREMENT, volume_name TEXT, relative_path TEXT,
            _display_name TEXT, mime_type TEXT, media_type INTEGER, _size INTEGER, datetaken INTEGER,
            date_modified INTEGER, date_added INTEGER, generation_added INTEGER, generation_modified INTEGER,
            _data TEXT, is_pending INTEGER DEFAULT 0, is_favorite INTEGER DEFAULT 0, is_trashed INTEGER DEFAULT 0)""",
        )
        return true
    }

    /** Adds a file as a camera app would, and returns its `_ID`. */
    @Suppress("LongParameterList")
    fun insert(
        relativePath: String,
        displayName: String,
        video: Boolean = false,
        volume: String = PRIMARY,
        size: Long = DEFAULT_SIZE,
        dateModified: Long = DEFAULT_TIME,
        dateAdded: Long = dateModified,
        dateTaken: Long? = dateModified * MILLIS,
        bytes: ByteArray? = null,
        pending: Boolean = false,
        favorite: Boolean = false,
        data: String = "/storage/emulated/0/$relativePath$displayName",
    ): Long {
        generation++
        val values = ContentValues().apply {
            put("volume_name", volume)
            put("relative_path", relativePath)
            put("_display_name", displayName)
            put("mime_type", if (video) "video/mp4" else "image/jpeg")
            put("media_type", if (video) MEDIA_TYPE_VIDEO else MEDIA_TYPE_IMAGE)
            put("_size", bytes?.size?.toLong() ?: size)
            put("datetaken", dateTaken)
            put("date_modified", dateModified)
            put("date_added", dateAdded)
            put("generation_added", generation)
            put("generation_modified", generation)
            put("_data", data)
            put("is_pending", if (pending) 1 else 0)
            put("is_favorite", if (favorite) 1 else 0)
        }
        val id = db.insert("files", null, values)
        bytes?.let { contents[id] = it }
        return id
    }

    /** Changes columns of a file ("_size", "date_modified", "relative_path", …), as MediaProvider does. */
    fun update(id: Long, vararg columns: Pair<String, Any?>, bytes: ByteArray? = null) {
        generation++
        val values = ContentValues().apply {
            columns.forEach { (column, value) -> putValue(column, value) }
            bytes?.let { put("_size", it.size.toLong()) }
            put("generation_modified", generation)
        }
        bytes?.let { contents[id] = it }
        db.update("files", values, "_id = ?", arrayOf(id.toString()))
    }

    /** Deletes a file. Whether MediaProvider moves the generation on a delete is not documented; this one does not. */
    fun remove(id: Long) {
        db.delete("files", "_id = ?", arrayOf(id.toString()))
        contents.remove(id)
    }

    /** The user allows every waiting request: trash requests move the files to the trash, delete requests delete. */
    fun allowRequests() {
        requests.forEach { request ->
            request.uris.forEach { uri ->
                val id = uri.lastPathSegment!!.toLong()
                removed += id
                if (request.method == TRASH_REQUEST) {
                    db.execSQL("UPDATE files SET is_trashed = 1 WHERE _id = ?", arrayOf(id))
                } else {
                    remove(id)
                }
            }
        }
        requests.clear()
    }

    /** Whether the file [id] is in the trash. */
    fun trashed(id: Long): Boolean =
        db.rawQuery("SELECT is_trashed FROM files WHERE _id = ?", arrayOf(id.toString())).use {
            it.moveToFirst() && it.getInt(0) == 1
        }

    /** Whether the file [id] is still in the media database (also in the trash). */
    fun exists(id: Long): Boolean =
        db.rawQuery("SELECT _id FROM files WHERE _id = ?", arrayOf(id.toString())).use { it.moveToFirst() }

    /** Partial access: only [ids] are visible to the app (null: all). Picking photos does not change generations. */
    fun showOnly(ids: Set<Long>?) {
        visibleIds = ids
    }

    /** The media database is built again: a new version, new ids for the same files, generations from the start. */
    fun rebuild(): Map<Long, Long> {
        version = (version.toInt() + 1).toString()
        val rows = db.rawQuery("SELECT * FROM files ORDER BY _id", null).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(
                        ContentValues().apply {
                            for (i in 0 until cursor.columnCount) {
                                when (cursor.getType(i)) {
                                    Cursor.FIELD_TYPE_INTEGER -> put(cursor.getColumnName(i), cursor.getLong(i))
                                    Cursor.FIELD_TYPE_NULL -> putNull(cursor.getColumnName(i))
                                    else -> put(cursor.getColumnName(i), cursor.getString(i))
                                }
                            }
                        },
                    )
                }
            }
        }
        val maxId = rows.maxOfOrNull { it.getAsLong("_id") } ?: 0
        db.delete("files", null, null)
        generation = 0
        val moved = HashMap<Long, Long>()
        rows.forEach { row ->
            val old = row.getAsLong("_id")
            generation++
            row.put("_id", old + maxId + ID_GAP)
            row.put("generation_added", generation)
            row.put("generation_modified", generation)
            db.insert("files", null, row)
            moved[old] = old + maxId + ID_GAP
        }
        moved.forEach { (old, new) -> contents.remove(old)?.let { contents[new] = it } }
        return moved
    }

    fun resetCounters() {
        queries = 0
        rowsReturned = 0
    }

    override fun query(
        uri: Uri,
        projection: Array<out String>?,
        selection: String?,
        selectionArgs: Array<out String>?,
        sortOrder: String?,
    ): Cursor {
        val segments = uri.pathSegments
        val volume = segments[0]
        val mediaType = if (segments[1] == "video") MEDIA_TYPE_VIDEO else MEDIA_TYPE_IMAGE
        val where = buildList {
            add("media_type = $mediaType")
            add("is_pending = 0")
            add("is_trashed = 0")
            if (volume != "external") add("volume_name = '$volume'")
            segments.getOrNull(ID_SEGMENT)?.let { add("_id = $it") }
            visibleIds?.let { ids -> add("_id IN (${ids.joinToString(",").ifEmpty { "-1" }})") }
            selection?.let { add("($it)") }
        }.joinToString(" AND ")
        queries++
        val cursor = db.query("files", projection, where, selectionArgs, null, null, sortOrder)
        rowsReturned += cursor.count
        return cursor
    }

    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
        "get_version" -> Bundle().apply { putString(Intent.EXTRA_TEXT, version) }
        "get_generation" -> Bundle().apply { putLong(Intent.EXTRA_INDEX, generation) }
        TRASH_REQUEST, DELETE_REQUEST -> request(method, extras)
        else -> null
    }

    @Suppress("DEPRECATION")
    private fun request(method: String, extras: Bundle?): Bundle {
        val clip = extras?.getParcelable<ClipData>("clip_data")
        val uris = clip?.let { (0 until it.itemCount).map { index -> it.getItemAt(index).uri } }.orEmpty()
        requests += Request(method, uris)
        val intent = PendingIntent.getActivity(
            context,
            requests.size,
            Intent("com.nextcloud.photos.test.MEDIA_REQUEST"),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return Bundle().apply { putParcelable("result", intent) }
    }

    override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor? {
        val bytes = contents[uri.lastPathSegment?.toLongOrNull()] ?: return null
        val file = File.createTempFile("media", null).apply {
            writeBytes(bytes)
            deleteOnExit()
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
    }

    override fun getType(uri: Uri): String? = null

    override fun insert(uri: Uri, values: ContentValues?): Uri? = null

    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int {
        val id = uri.lastPathSegment?.toLongOrNull() ?: return 0
        if (!exists(id)) return 0
        removed += id
        remove(id)
        return 1
    }

    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int =
        0

    private fun ContentValues.putValue(column: String, value: Any?) {
        when (value) {
            null -> putNull(column)
            is Long -> put(column, value)
            is Int -> put(column, value)
            is Boolean -> put(column, if (value) 1 else 0)
            else -> put(column, value.toString())
        }
    }

    companion object {
        const val PRIMARY = "external_primary"
        const val TRASH_REQUEST = "create_trash_request"
        const val DELETE_REQUEST = "create_delete_request"
        const val DEFAULT_SIZE = 1000L
        const val DEFAULT_TIME = 1_764_900_000L
        private const val MILLIS = 1000L
        private const val MEDIA_TYPE_IMAGE = 1
        private const val MEDIA_TYPE_VIDEO = 3
        private const val ID_SEGMENT = 3
        private const val ID_GAP = 1000L
    }
}
