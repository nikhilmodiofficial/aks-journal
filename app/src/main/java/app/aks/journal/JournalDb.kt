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

/** One stored passage vector: which entry, which part of its body (start = -1 for the title). */
class StoredPassage(val entryId: String, val start: Int, val end: Int, val vector: ByteArray)

/**
 * Encrypted SQLite (SQLCipher). One row per entry, an FTS4 index of normalised text, and the
 * meaning-search vectors of each entry's passages (also inside the encrypted database).
 */
class JournalDb(context: Context) {
    private val db: SupportSQLiteDatabase

    /** Turns an entry into passage vectors when it is saved; null while the model is loading. */
    @Volatile var indexer: ((Entry) -> Pair<String, List<Passage>>?)? = null
    /** Embeds a passage's text; set together with [indexer]. */
    @Volatile var vectorOf: ((String) -> FloatArray?)? = null

    init {
        System.loadLibrary("sqlcipher")
        val callback = object : SupportSQLiteOpenHelper.Callback(4) {
            override fun onCreate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """CREATE TABLE entries (id TEXT NOT NULL UNIQUE, created_at INTEGER NOT NULL, updated_at INTEGER NOT NULL,
                       title TEXT NOT NULL, body TEXT NOT NULL, mood INTEGER NOT NULL, tags TEXT NOT NULL,
                       audio_ms INTEGER NOT NULL, audio_bytes INTEGER NOT NULL, audio_mime TEXT NOT NULL, from_voice INTEGER NOT NULL)"""
                )
                db.execSQL("CREATE INDEX entries_created ON entries(created_at)")
                db.execSQL("CREATE VIRTUAL TABLE entries_fts USING fts4(norm)")
                createV2(db); createV3(db)
            }
            override fun onUpgrade(db: SupportSQLiteDatabase, oldVersion: Int, newVersion: Int) {
                if (oldVersion < 2) createV2(db)
                if (oldVersion < 3) createV3(db)
                if (oldVersion < 4) rebuildFts(db)
            }
        }
        val config = SupportSQLiteOpenHelper.Configuration.builder(context).name("aks.db").callback(callback).build()
        db = SupportOpenHelperFactory(KeyBox.databasePassphrase(context)).create(config).writableDatabase
    }

    private fun createV2(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE passages (entry_id TEXT NOT NULL, model TEXT NOT NULL, start INTEGER NOT NULL, finish INTEGER NOT NULL, vec BLOB NOT NULL)")
        db.execSQL("CREATE INDEX passages_entry ON passages(entry_id)")
    }

    private fun createV3(db: SupportSQLiteDatabase) {
        db.execSQL("CREATE TABLE search_checks (id INTEGER PRIMARY KEY AUTOINCREMENT, question TEXT NOT NULL, entry_id TEXT NOT NULL)")
    }

    private fun rebuildFts(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM entries_fts")
        db.query("SELECT rowid, title, body, tags FROM entries").use { c ->
            while (c.moveToNext()) {
                val docId = c.getLong(0)
                val tags = c.getString(3).replace(',', ' ')
                val norm = Search.normalize("${c.getString(1)} ${c.getString(2)} $tags")
                db.execSQL("INSERT INTO entries_fts(docid, norm) VALUES (?, ?)", arrayOf<Any>(docId, norm))
            }
        }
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
        index(e)
    }

    /** Replaces an entry's passage vectors. Skipped (left for the next backfill) while the model is loading. */
    private fun index(e: Entry) {
        val make = indexer ?: return
        val embed = vectorOf ?: return
        val (model, passages) = make(e) ?: return
        db.execSQL("DELETE FROM passages WHERE entry_id = ?", arrayOf(e.id))
        for (p in passages) {
            val v = embed(p.text) ?: continue
            val values = ContentValues().apply { put("entry_id", e.id); put("model", model); put("start", p.start); put("finish", p.end); put("vec", Vectors.pack(v)) }
            db.insert("passages", CONFLICT_ABORT, values)
        }
    }

    /** Entries with no vectors from [model] yet: new installs, a model update, or saves made while it loaded. */
    fun unindexed(model: String): List<String> = db.query(
        "SELECT id FROM entries WHERE id NOT IN (SELECT DISTINCT entry_id FROM passages WHERE model = ?)", arrayOf(model),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }

    /** Re-indexes one entry without touching anything else. */
    fun reindex(id: String) = tx { get(id)?.let(::index) }

    fun dropOtherModels(model: String) = tx { db.execSQL("DELETE FROM passages WHERE model != ?", arrayOf(model)) }

    fun passages(model: String): List<StoredPassage> = db.query("SELECT entry_id, start, finish, vec FROM passages WHERE model = ?", arrayOf(model))
        .use { c -> buildList { while (c.moveToNext()) add(StoredPassage(c.getString(0), c.getInt(1), c.getInt(2), c.getBlob(3))) } }

    // ---- The private search check (Settings › Search check): question -> the entry it should find.
    fun checks(): List<Triple<Long, String, String>> = db.query("SELECT id, question, entry_id FROM search_checks ORDER BY id")
        .use { c -> buildList { while (c.moveToNext()) add(Triple(c.getLong(0), c.getString(1), c.getString(2))) } }
    fun addCheck(question: String, entryId: String) = tx {
        db.insert("search_checks", CONFLICT_ABORT, ContentValues().apply { put("question", question.take(300)); put("entry_id", entryId) })
    }
    fun deleteCheck(id: Long) = tx { db.delete("search_checks", "id = ?", arrayOf(id)) }

    fun delete(id: String) = tx {
        rowId(id)?.let { db.execSQL("DELETE FROM entries_fts WHERE docid = ?", arrayOf(it)) }
        db.delete("passages", "entry_id = ?", arrayOf(id))
        db.delete("search_checks", "entry_id = ?", arrayOf(id))
        db.delete("entries", "id = ?", arrayOf(id))
    }

    fun deleteAll() = tx {
        db.execSQL("DELETE FROM entries_fts"); db.execSQL("DELETE FROM passages"); db.execSQL("DELETE FROM search_checks"); db.execSQL("DELETE FROM entries")
    }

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
