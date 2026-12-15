package libri.app.store

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import libri.core.platform.Storage
import libri.core.util.Json

/**
 * The library's records in SQLite: a table per store, `key TEXT PRIMARY KEY, value TEXT`, the value JSON. Write-ahead
 * logging is on, so a write never blocks a read. Calls come from the database thread and, while books are added, the
 * import threads: SQLiteDatabase is thread-safe. The first call opens the database. Keys are in code point order. A
 * store name outside [Storage.STORES] throws IllegalArgumentException; a failing database throws SQLiteException; a
 * value that is not JSON (a damaged row) reads as null.
 */
class SqlStorage(context: Context) : Storage {
    private val helper = object : SQLiteOpenHelper(context.applicationContext, NAME, null, VERSION) {
        override fun onCreate(db: SQLiteDatabase) = makeTables(db)

        /** A store added later gets its table here, with VERSION raised. */
        override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = makeTables(db)

        /**
         * An older Libri over a newer one's database opens it all the same, where Android would refuse: a newer version
         * only adds tables, and records are read field by field, keeping fields they do not know.
         */
        override fun onDowngrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    }.apply { setWriteAheadLoggingEnabled(true) }

    private val db: SQLiteDatabase get() = helper.writableDatabase

    override fun get(store: String, key: String): Any? =
        db.rawQuery("SELECT value FROM ${table(store)} WHERE key = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) read(c, 0) else null
        }

    override fun put(store: String, key: String, value: Any?) {
        db.execSQL("INSERT OR REPLACE INTO ${table(store)} (key, value) VALUES (?, ?)", arrayOf<Any?>(key, Json.write(value)))
    }

    /** Whole or not at all: a value that cannot be written as JSON rolls the lot back. */
    override fun putMany(store: String, entries: List<Pair<String, Any?>>) {
        val sql = "INSERT OR REPLACE INTO ${table(store)} (key, value) VALUES (?, ?)"
        val d = db
        d.beginTransactionNonExclusive()
        try {
            d.compileStatement(sql).use { s ->
                for ((key, value) in entries) {
                    s.bindString(1, key)
                    s.bindString(2, Json.write(value))
                    s.executeInsert()
                }
            }
            d.setTransactionSuccessful()
        } finally {
            d.endTransaction()
        }
    }

    override fun delete(store: String, key: String) {
        db.execSQL("DELETE FROM ${table(store)} WHERE key = ?", arrayOf<Any?>(key))
    }

    override fun deletePrefix(store: String, prefix: String) {
        val (where, args) = prefixRange(prefix)
        db.execSQL("DELETE FROM ${table(store)}$where", args)
    }

    override fun all(store: String, prefix: String): List<Any?> {
        val (where, args) = prefixRange(prefix)
        return db.rawQuery("SELECT value FROM ${table(store)}$where ORDER BY key", args).use { c ->
            val out = ArrayList<Any?>(c.count)
            while (c.moveToNext()) out.add(read(c, 0))
            out
        }
    }

    override fun entries(store: String): List<Pair<String, Any?>> =
        db.rawQuery("SELECT key, value FROM ${table(store)} ORDER BY key", null).use { c ->
            val out = ArrayList<Pair<String, Any?>>(c.count)
            while (c.moveToNext()) out.add(c.getString(0) to read(c, 1))
            out
        }

    override fun keys(store: String): List<String> =
        db.rawQuery("SELECT key FROM ${table(store)} ORDER BY key", null).use { c ->
            val out = ArrayList<String>(c.count)
            while (c.moveToNext()) out.add(c.getString(0))
            out
        }

    private fun makeTables(db: SQLiteDatabase) {
        // WITHOUT ROWID keeps each table in key order in one tree, so a store read in key order is one straight walk.
        for (store in Storage.STORES) {
            db.execSQL("CREATE TABLE IF NOT EXISTS \"$store\" (key TEXT PRIMARY KEY NOT NULL, value TEXT NOT NULL) WITHOUT ROWID")
        }
    }

    /** The store's table, quoted. Only the known stores, so no other text ever reaches the SQL. */
    private fun table(store: String): String {
        require(store in Storage.STORES) { "no store named $store" }
        return "\"$store\""
    }

    private fun read(c: Cursor, column: Int): Any? {
        if (c.isNull(column)) return null
        return try {
            Json.parse(c.getString(column))
        } catch (e: Json.JsonError) {
            null
        }
    }

    /** Keys starting with `prefix` as a primary-key range: exact for any text, unlike LIKE (case, escaping). */
    private fun prefixRange(prefix: String): Pair<String, Array<String>> {
        if (prefix.isEmpty()) return "" to emptyArray()
        val after = after(prefix) ?: return " WHERE key >= ?" to arrayOf(prefix)
        return " WHERE key >= ? AND key < ?" to arrayOf(prefix, after)
    }

    /**
     * The smallest text greater than every text that starts with `prefix`: its last code point
     * raised by one (past the surrogates), dropping trailing U+10FFFF first. Null when the prefix
     * is nothing but U+10FFFF: then every key from it on starts with it. SQLite compares text as
     * UTF-8 bytes, which is code point order, so this bound is exact.
     */
    private fun after(prefix: String): String? {
        var end = prefix.length
        while (end > 0) {
            val last = Character.codePointBefore(prefix, end)
            val size = Character.charCount(last)
            if (last < Character.MAX_CODE_POINT) {
                val next = if (last + 1 in 0xD800..0xDFFF) 0xE000 else last + 1
                return StringBuilder(end).append(prefix, 0, end - size).appendCodePoint(next).toString()
            }
            end -= size
        }
        return null
    }

    private companion object {
        const val NAME = "libri.db"

        /** Raise when a store is added to Storage.STORES; onUpgrade makes its table. */
        const val VERSION = 1
    }
}
