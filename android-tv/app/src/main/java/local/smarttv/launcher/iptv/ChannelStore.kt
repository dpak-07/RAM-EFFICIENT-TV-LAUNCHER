package local.smarttv.launcher.iptv

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

class ChannelStore(context: Context) : SQLiteOpenHelper(context, "channels.db", null, 4) {
    data class Entry(val id: Long, val channel: Channel, val favorite: Boolean, val watched: Long,
        val backups: List<String> = emptyList())

    companion object {
        private val catalogRevision = MutableStateFlow(0)
        val catalogChanges = catalogRevision.asStateFlow()
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE channel (
            id INTEGER PRIMARY KEY, url TEXT NOT NULL UNIQUE, name TEXT NOT NULL,
            category TEXT NOT NULL, language TEXT NOT NULL,
            favorite INTEGER NOT NULL DEFAULT 0, watched INTEGER NOT NULL DEFAULT 0,
            guide_id TEXT NOT NULL DEFAULT "", hls INTEGER NOT NULL DEFAULT 0, logo_url TEXT NOT NULL DEFAULT ""
        )""")
        db.execSQL("CREATE INDEX channel_name ON channel(name COLLATE NOCASE)")
        createGuide(db)
        createVerification(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE channel ADD COLUMN guide_id TEXT NOT NULL DEFAULT ''")
            db.execSQL("ALTER TABLE channel ADD COLUMN hls INTEGER NOT NULL DEFAULT 0")
            createGuide(db)
        }
        if (oldVersion < 3) db.execSQL("ALTER TABLE channel ADD COLUMN logo_url TEXT NOT NULL DEFAULT ''")
        if (oldVersion < 4) createVerification(db)
    }

    private fun createVerification(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE verified (identity TEXT PRIMARY KEY, channel_id INTEGER NOT NULL UNIQUE, backups TEXT NOT NULL)")
        db.execSQL("CREATE TABLE hidden_verified (identity TEXT PRIMARY KEY)")
        db.execSQL("CREATE TABLE verification_snapshot (checked_at TEXT NOT NULL)")
    }

    private fun createGuide(db: SQLiteDatabase) {
        db.execSQL("""CREATE TABLE programme (
            channel TEXT NOT NULL, start INTEGER NOT NULL, stop INTEGER NOT NULL, title TEXT NOT NULL,
            PRIMARY KEY(channel, start, stop)
        )""")
    }

    fun importGuide(input: java.io.InputStream) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.delete("programme", null, null)
            db.compileStatement("INSERT OR REPLACE INTO programme(channel,start,stop,title) VALUES(?,?,?,?)").use { insert ->
                XmlGuide.read(input) {
                    insert.bindString(1, it.channel)
                    insert.bindLong(2, it.start)
                    insert.bindLong(3, it.stop)
                    insert.bindString(4, it.title)
                    insert.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun programmes(channel: String): List<Programme> = readableDatabase.rawQuery(
        "SELECT start,stop,title FROM programme WHERE channel=? AND stop>? ORDER BY start LIMIT 12",
        arrayOf(channel, System.currentTimeMillis().toString())
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Programme(channel, cursor.getLong(0), cursor.getLong(1), cursor.getString(2)))
        }
    }

    fun delete(id: Long) {
        writableDatabase.execSQL("INSERT OR IGNORE INTO hidden_verified SELECT identity FROM verified WHERE channel_id=?", arrayOf(id))
        catalogRevision.update { it + 1 }
    }

    fun list(): List<Entry> = readableDatabase.rawQuery(
        """SELECT id,url,name,category,language,favorite,watched,guide_id,hls,logo_url,backups
            FROM channel JOIN verified ON id=channel_id
            WHERE identity NOT IN (SELECT identity FROM hidden_verified)
            ORDER BY name COLLATE NOCASE""", null
    ).use { cursor ->
        buildList {
            while (cursor.moveToNext()) add(Entry(cursor.getLong(0), Channel(
                cursor.getString(1), cursor.getString(2), cursor.getString(3), cursor.getString(4), cursor.getString(7), cursor.getInt(8) == 1, cursor.getString(9)
            ), cursor.getInt(5) == 1, cursor.getLong(6), cursor.getString(10).split("\n").filter { it.isNotBlank() }))
        }
    }

    internal fun replaceVerified(entries: List<VerifiedCatalog.Verified>, timestamp: String) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val current = db.rawQuery("SELECT checked_at FROM verification_snapshot", null).use {
                if (it.moveToFirst()) it.getString(0) else null
            }
            if (current != null && current >= timestamp) return
            db.delete("verified", null, null)
            for (entry in entries) {
                val channel = entry.channel
                val fields = ContentValues().apply {
                    put("name", channel.name)
                    put("category", channel.group)
                    put("language", channel.language)
                    put("guide_id", channel.guideId)
                    put("hls", 1)
                    put("logo_url", channel.logoUrl)
                    put("url", channel.url)
                }
                var matchingId: Long? = null
                var latest = 0L
                var favorite = false
                var storedFavorite: Boolean? = null
                db.rawQuery(
                    "SELECT id,url,favorite,watched,guide_id FROM channel WHERE url=? OR guide_id=? OR guide_id LIKE ?",
                    arrayOf(channel.url, entry.id, "${entry.id}@%")
                ).use { rows ->
                    while (rows.moveToNext()) {
                        if (matchingId == null || rows.getString(1) == channel.url) matchingId = rows.getLong(0)
                        latest = maxOf(latest, rows.getLong(3))
                        favorite = favorite || rows.getInt(2) != 0
                        if (current != null && rows.getString(4) == entry.id) storedFavorite = rows.getInt(2) != 0
                    }
                }
                fields.put("favorite", if (storedFavorite ?: favorite) 1 else 0)
                fields.put("watched", latest)
                val id = matchingId?.also { db.update("channel", fields, "id=?", arrayOf(it.toString())) }
                    ?: db.insertOrThrow("channel", null, fields)
                db.execSQL("INSERT INTO verified VALUES(?,?,?)", arrayOf(entry.id, id, entry.backups.joinToString("\n")))
            }
            db.delete("verification_snapshot", null, null)
            db.execSQL("INSERT INTO verification_snapshot VALUES(?)", arrayOf(timestamp))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        catalogRevision.update { it + 1 }
    }

    fun setFavorite(id: Long, favorite: Boolean) {
        writableDatabase.update("channel", ContentValues().apply { put("favorite", if (favorite) 1 else 0) },
            "id=?", arrayOf(id.toString()))
    }

    fun watch(id: Long) {
        writableDatabase.update("channel", ContentValues().apply { put("watched", System.currentTimeMillis()) },
            "id=?", arrayOf(id.toString()))
    }
}
