package app.aks.journal

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase.CONFLICT_ABORT
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory
import java.util.UUID

data class Entry(
    val id: String = UUID.randomUUID().toString(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = createdAt,
    val title: String = "",
    val body: String = "",
    val mood: Int = 0,
    val tags: List<String> = emptyList(),
    val audioMs: Long = 0,
    val audioBytes: Long = 0,
    val audioMime: String = "",
    /** True when the text was produced from speech, so the user knows to proofread it. */
    val fromVoice: Boolean = false,
) {
    val hasAudio get() = audioBytes > 0
    val isEmpty get() = title.isBlank() && body.isBlank() && !hasAudio
    val heading get() = title.ifBlank { body.lineSequence().firstOrNull { it.isNotBlank() }?.take(60) ?: if (hasAudio) "Voice note" else "Untitled" }
}

/** Encrypted SQLite (SQLCipher). One row per entry, plus an FTS4 index of normalised text. */
class JournalDb(context: Context) {
    private val db: SupportSQLiteDatabase

    init {
        System.loadLibrary("sqlcipher")
        val callback = object : SupportSQLiteOpenHelper.Callback(1) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE entries (id TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                       title TEXT NOT NULL, body TEXT NOT NULL, mood INTEGER NOT NULL, tags TEXT NOT NULL,
                       audio_ms INTEGER NOT NULL, audio_bytes INTEGER NOT NULL, audio_mime TEXT NOT NULL, from_voice INTEGER NOT NULL)"""
                )
                db.execSQL("CREATE INDEX entries_created ON entries(created_at)")
                db.execSQL("CREATE VIRTUAL TABLE entries_fts USING fts4(norm)")
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context).name("aks.db").callback(callback).build()
        db = SupportOpenHelperFactory(KeyBox.databasePassphrase(context)).create(config).writableDatabase
    }

    fun all(): List<Entry> = db.query("SELECT * FROM entries ORDER BY created_at DESC").use { c -> buildList { while (c.moveToNext()) add(c.entry()) } }

    fun get(id: String): Entry? = db.query("SELECT * FROM entries WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.entry() else null }

    fun save(e: Entry) = tx {
        val values = ContentValues().apply {
            put("id", e.id); put("created_at", e.createdAt); put("updated_at", e.updatedAt)
            put("title", e.title.take(200)); put("body", e.body.take(200_000)); put("mood", e.mood.coerceIn(0, 5))
            put("tags", e.tags.joinToString(",") { it.replace(",", " ").trim().take(40) })
            put("audio_ms", e.audioMs); put("audio_bytes", e.audioBytes); put("audio_mime", e.audioMime)
            put("from_voice", if (e.fromVoice) 1 else 0)
        }
        val rowId = rowId(e.id)
        val docId = if (rowId == null) db.insert("entries", CONFLICT_ABORT, values)
        else { db.update("entries", CONFLICT_ABORT, values, "rowid = ?", arrayOf(rowId)); rowId }
        db.execSQL("DELETE FROM entries_fts WHERE docid = ?", arrayOf(docId))
        db.execSQL("INSERT INTO entries_fts(docid, norm) VALUES (?, ?)", arrayOf<Any>(docId, Search.normalize("${e.title} ${e.body} ${e.tags.joinToString(" ")}")))
    }

    fun delete(id: String) = tx {
        rowId(id)?.let { db.execSQL("DELETE FROM entries_fts WHERE docid = ?", arrayOf(it)) }
        db.delete("entries", "id = ?", arrayOf(id))
    }

    fun deleteAll() = tx { db.execSQL("DELETE FROM entries_fts"); db.execSQL("DELETE FROM entries") }

    /** Ids whose text contains every term (prefix match). Terms must already be normalised. */
    fun match(terms: List<String>): Set<String> {
        // Keep letters, digits and Indic vowel signs (matras are marks, not letters); drop FTS syntax.
        val safe = terms.map { t -> t.filter { it.isLetterOrDigit() || it.category == CharCategory.NON_SPACING_MARK || it.category == CharCategory.COMBINING_SPACING_MARK } }
            .filter { it.length >= 2 }
        if (safe.isEmpty()) return emptySet()
        val query = safe.joinToString(" ") { "$it*" }
        return db.query("SELECT e.id FROM entries_fts f JOIN entries e ON e.rowid = f.docid WHERE entries_fts MATCH ?", arrayOf(query))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }
    }

    private fun rowId(id: String): Long? = db.query("SELECT rowid FROM entries WHERE id = ?", arrayOf(id)).use { if (it.moveToFirst()) it.getLong(0) else null }

    private fun tx(block: () -> Unit) {
        db.beginTransaction()
        try { block(); db.setTransactionSuccessful() } finally { db.endTransaction() }
    }

    private fun Cursor.entry() = Entry(
        id = str("id"), createdAt = long("created_at"), updatedAt = long("updated_at"), title = str("title"), body = str("body"),
        mood = long("mood").toInt(), tags = str("tags").split(',').map(String::trim).filter(String::isNotEmpty),
        audioMs = long("audio_ms"), audioBytes = long("audio_bytes"), audioMime = str("audio_mime"), fromVoice = long("from_voice") == 1L,
    )
    private fun Cursor.str(col: String) = getString(getColumnIndexOrThrow(col)) ?: ""
    private fun Cursor.long(col: String) = getLong(getColumnIndexOrThrow(col))
}
