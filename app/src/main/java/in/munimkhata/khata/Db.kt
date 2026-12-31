package `in`.munimkhata.khata

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import org.json.JSONArray
import org.json.JSONObject

data class Wallet(
    val id: Long,
    val name: String,
    val openingPaise: Long,
    val currentPaise: Long
)

data class Tag(
    val id: Long,
    val name: String,
    val usageCount: Int,
    val lastUsedAt: Long
)

data class Entry(
    val id: Long,
    val amountPaise: Long,
    val isIncome: Boolean,
    val walletId: Long,
    val walletName: String,
    val occurredAt: Long,
    val note: String,
    val tagIds: List<Long>,
    val tagNames: List<String>
)

data class PinnedCombo(
    val id: Long,
    val label: String,
    val tagIds: List<Long>,
    val matchAll: Boolean
)

data class Metrics(
    val expensePaise: Long,
    val incomePaise: Long,
    val outOfPocketPaise: Long
)

data class CoTag(
    val tagId: Long,
    val name: String,
    val expensePaise: Long
)

class KhataDb(context: Context) : SQLiteOpenHelper(context, "khata.db", null, 1) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("""
            CREATE TABLE wallets (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE,
                opening_paise INTEGER NOT NULL DEFAULT 0
            )
        """)
        db.execSQL("""
            CREATE TABLE entries (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                amount_paise INTEGER NOT NULL,
                is_income INTEGER NOT NULL DEFAULT 0,
                wallet_id INTEGER NOT NULL REFERENCES wallets(id) ON DELETE RESTRICT,
                occurred_at INTEGER NOT NULL,
                note TEXT NOT NULL DEFAULT ''
            )
        """)
        db.execSQL("CREATE INDEX idx_entries_time ON entries(occurred_at)")
        db.execSQL("CREATE INDEX idx_entries_wallet ON entries(wallet_id)")

        db.execSQL("""
            CREATE TABLE tags (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL UNIQUE COLLATE NOCASE,
                usage_count INTEGER NOT NULL DEFAULT 0,
                last_used_at INTEGER NOT NULL DEFAULT 0
            )
        """)
        db.execSQL("""
            CREATE TABLE entry_tags (
                entry_id INTEGER NOT NULL REFERENCES entries(id) ON DELETE CASCADE,
                tag_id INTEGER NOT NULL REFERENCES tags(id) ON DELETE CASCADE,
                PRIMARY KEY (entry_id, tag_id)
            )
        """)
        db.execSQL("CREATE INDEX idx_entry_tags_tag ON entry_tags(tag_id, entry_id)")

        db.execSQL("""
            CREATE TABLE pinned_combos (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                label TEXT NOT NULL,
                tag_ids_csv TEXT NOT NULL,
                match_all INTEGER NOT NULL DEFAULT 1
            )
        """)

        listOf("Cash", "Bank", "Pocket Money").forEach { w ->
            db.insert("wallets", null, ContentValues().apply {
                put("name", w)
                put("opening_paise", 0L)
            })
        }
        listOf("Mother", "Medical", "Household", "Groceries", "Self", "Travel").forEach { t ->
            db.insert("tags", null, ContentValues().apply {
                put("name", t)
            })
        }
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    fun getWallets(): List<Wallet> {
        val list = mutableListOf<Wallet>()
        val sql = """
            SELECT w.id, w.name, w.opening_paise,
                   w.opening_paise + COALESCE(SUM(
                       CASE WHEN e.is_income = 1 THEN e.amount_paise ELSE -e.amount_paise END
                   ), 0) AS current_paise
            FROM wallets w
            LEFT JOIN entries e ON e.wallet_id = w.id
            GROUP BY w.id
            ORDER BY w.id ASC
        """
        readableDatabase.rawQuery(sql, null).use { c ->
            while (c.moveToNext()) {
                list += Wallet(c.getLong(0), c.getString(1), c.getLong(2), c.getLong(3))
            }
        }
        return list
    }

    fun totalCapitalPaise(): Long = getWallets().sumOf { it.currentPaise }

    fun addWallet(name: String, openingPaise: Long): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return -1L
        return writableDatabase.insertWithOnConflict(
            "wallets", null,
            ContentValues().apply {
                put("name", clean)
                put("opening_paise", openingPaise)
            },
            SQLiteDatabase.CONFLICT_IGNORE
        )
    }

    fun updateWallet(walletId: Long, newName: String, desiredCurrentPaise: Long) {
        val current = getWallets().firstOrNull { it.id == walletId } ?: return
        val delta = desiredCurrentPaise - current.currentPaise
        val newOpening = current.openingPaise + delta
        writableDatabase.update(
            "wallets",
            ContentValues().apply {
                put("name", newName.trim().ifEmpty { current.name })
                put("opening_paise", newOpening)
            },
            "id = ?",
            arrayOf(walletId.toString())
        )
    }

    fun deleteWallet(walletId: Long): Boolean {
        val wallets = getWallets()
        if (wallets.size <= 1) return false
        val hasEntries = readableDatabase.rawQuery(
            "SELECT 1 FROM entries WHERE wallet_id = ? LIMIT 1",
            arrayOf(walletId.toString())
        ).use { it.moveToFirst() }
        if (hasEntries) return false
        return writableDatabase.delete("wallets", "id = ?", arrayOf(walletId.toString())) > 0
    }

    fun getTags(): List<Tag> {
        val list = mutableListOf<Tag>()
        readableDatabase.rawQuery(
            "SELECT id, name, usage_count, last_used_at FROM tags ORDER BY usage_count DESC, last_used_at DESC, name ASC",
            null
        ).use { c ->
            while (c.moveToNext()) {
                list += Tag(c.getLong(0), c.getString(1), c.getInt(2), c.getLong(3))
            }
        }
        return list
    }

    fun getOrCreateTag(name: String): Long {
        val clean = name.trim()
        if (clean.isEmpty()) return -1L
        readableDatabase.rawQuery(
            "SELECT id FROM tags WHERE name = ? COLLATE NOCASE LIMIT 1",
            arrayOf(clean)
        ).use { c ->
            if (c.moveToFirst()) return c.getLong(0)
        }
        return writableDatabase.insert("tags", null, ContentValues().apply {
            put("name", clean)
            put("usage_count", 0)
            put("last_used_at", System.currentTimeMillis())
        })
    }

    fun getRecentCombos(limit: Int = 3): List<List<Tag>> {
        val tagMap = getTags().associateBy { it.id }
        val sql = """
            SELECT combo, COUNT(*) AS cnt, MAX(occurred_at) AS recent
            FROM (
                SELECT e.id, e.occurred_at, GROUP_CONCAT(et.tag_id, ',') AS combo
                FROM entries e
                INNER JOIN (SELECT entry_id, tag_id FROM entry_tags ORDER BY tag_id ASC) et ON et.entry_id = e.id
                GROUP BY e.id
                HAVING COUNT(et.tag_id) >= 2
            )
            GROUP BY combo
            ORDER BY cnt DESC, recent DESC
            LIMIT ?
        """
        val out = mutableListOf<List<Tag>>()
        readableDatabase.rawQuery(sql, arrayOf(limit.toString())).use { c ->
            while (c.moveToNext()) {
                val ids = c.getString(0).split(",").mapNotNull { it.toLongOrNull() }
                val resolved = ids.mapNotNull { tagMap[it] }
                if (resolved.size >= 2) out += resolved
            }
        }
        return out
    }

    fun insertEntry(
        amountPaise: Long,
        isIncome: Boolean,
        walletId: Long,
        occurredAt: Long,
        note: String,
        tagIds: Collection<Long>
    ): Long {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val entryId = db.insert("entries", null, ContentValues().apply {
                put("amount_paise", amountPaise)
                put("is_income", if (isIncome) 1 else 0)
                put("wallet_id", walletId)
                put("occurred_at", occurredAt)
                put("note", note.trim())
            })
            val now = System.currentTimeMillis()
            tagIds.distinct().forEach { tid ->
                db.insert("entry_tags", null, ContentValues().apply {
                    put("entry_id", entryId)
                    put("tag_id", tid)
                })
                db.execSQL(
                    "UPDATE tags SET usage_count = usage_count + 1, last_used_at = ? WHERE id = ?",
                    arrayOf<Any>(now, tid)
                )
            }
            db.setTransactionSuccessful()
            return entryId
        } finally {
            db.endTransaction()
        }
    }

    fun updateEntry(
        entryId: Long,
        amountPaise: Long,
        isIncome: Boolean,
        walletId: Long,
        occurredAt: Long,
        note: String,
        tagIds: Collection<Long>
    ) {
        val db = writableDatabase
        db.beginTransaction()
        try {
            db.update("entries", ContentValues().apply {
                put("amount_paise", amountPaise)
                put("is_income", if (isIncome) 1 else 0)
                put("wallet_id", walletId)
                put("occurred_at", occurredAt)
                put("note", note.trim())
            }, "id = ?", arrayOf(entryId.toString()))
            db.delete("entry_tags", "entry_id = ?", arrayOf(entryId.toString()))
            tagIds.distinct().forEach { tid ->
                db.insert("entry_tags", null, ContentValues().apply {
                    put("entry_id", entryId)
                    put("tag_id", tid)
                })
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    fun deleteEntry(entryId: Long) {
        writableDatabase.delete("entries", "id = ?", arrayOf(entryId.toString()))
    }

    fun queryMetrics(
        startMs: Long,
        endMs: Long,
        tagIds: List<Long>,
        matchAll: Boolean,
        walletId: Long?
    ): Metrics {
        val args = mutableListOf(startMs.toString(), endMs.toString())
        val walletClause = if (walletId != null) {
            args += walletId.toString()
            " AND e.wallet_id = ?"
        } else ""

        val sql = if (tagIds.isEmpty()) {
            """
                SELECT
                    COALESCE(SUM(CASE WHEN e.is_income = 0 THEN e.amount_paise ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN e.is_income = 1 THEN e.amount_paise ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN e.is_income = 0 THEN e.amount_paise ELSE -e.amount_paise END), 0)
                FROM entries e
                WHERE e.occurred_at BETWEEN ? AND ? $walletClause
            """
        } else {
            val ph = tagIds.joinToString(",") { "?" }
            tagIds.forEach { args += it.toString() }
            val having = if (matchAll) "HAVING COUNT(DISTINCT et.tag_id) = ${tagIds.size}"
                         else "HAVING COUNT(DISTINCT et.tag_id) >= 1"
            """
                WITH matched AS (
                    SELECT e.id, e.amount_paise, e.is_income
                    FROM entries e
                    INNER JOIN entry_tags et ON et.entry_id = e.id
                    WHERE e.occurred_at BETWEEN ? AND ? $walletClause
                      AND et.tag_id IN ($ph)
                    GROUP BY e.id
                    $having
                )
                SELECT
                    COALESCE(SUM(CASE WHEN is_income = 0 THEN amount_paise ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN is_income = 1 THEN amount_paise ELSE 0 END), 0),
                    COALESCE(SUM(CASE WHEN is_income = 0 THEN amount_paise ELSE -amount_paise END), 0)
                FROM matched
            """
        }

        return readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            if (c.moveToFirst()) Metrics(c.getLong(0), c.getLong(1), c.getLong(2))
            else Metrics(0, 0, 0)
        }
    }

    fun queryEntries(
        startMs: Long,
        endMs: Long,
        tagIds: List<Long>,
        matchAll: Boolean,
        walletId: Long?
    ): List<Entry> {
        val args = mutableListOf(startMs.toString(), endMs.toString())
        val walletClause = if (walletId != null) {
            args += walletId.toString()
            " AND e.wallet_id = ?"
        } else ""

        val filterSql = if (tagIds.isEmpty()) {
            """
                SELECT e.id, e.amount_paise, e.is_income, e.wallet_id, w.name, e.occurred_at, e.note
                FROM entries e
                INNER JOIN wallets w ON w.id = e.wallet_id
                WHERE e.occurred_at BETWEEN ? AND ? $walletClause
                ORDER BY e.occurred_at DESC, e.id DESC
            """
        } else {
            val ph = tagIds.joinToString(",") { "?" }
            tagIds.forEach { args += it.toString() }
            val having = if (matchAll) "HAVING COUNT(DISTINCT et.tag_id) = ${tagIds.size}"
                         else "HAVING COUNT(DISTINCT et.tag_id) >= 1"
            """
                SELECT e.id, e.amount_paise, e.is_income, e.wallet_id, w.name, e.occurred_at, e.note
                FROM entries e
                INNER JOIN wallets w ON w.id = e.wallet_id
                INNER JOIN entry_tags et ON et.entry_id = e.id
                WHERE e.occurred_at BETWEEN ? AND ? $walletClause
                  AND et.tag_id IN ($ph)
                GROUP BY e.id
                $having
                ORDER BY e.occurred_at DESC, e.id DESC
            """
        }

        val entries = mutableListOf<Entry>()
        val tagMap = getTags().associateBy { it.id }
        val entryTagsMap = mutableMapOf<Long, MutableList<Long>>()
        readableDatabase.rawQuery("SELECT entry_id, tag_id FROM entry_tags", null).use { c ->
            while (c.moveToNext()) {
                entryTagsMap.getOrPut(c.getLong(0)) { mutableListOf() }.add(c.getLong(1))
            }
        }

        readableDatabase.rawQuery(filterSql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val tids = entryTagsMap[id].orEmpty()
                entries += Entry(
                    id = id,
                    amountPaise = c.getLong(1),
                    isIncome = c.getInt(2) == 1,
                    walletId = c.getLong(3),
                    walletName = c.getString(4),
                    occurredAt = c.getLong(5),
                    note = c.getString(6),
                    tagIds = tids,
                    tagNames = tids.mapNotNull { tagMap[it]?.name }
                )
            }
        }
        return entries
    }

    fun queryCoOccurringTags(
        startMs: Long,
        endMs: Long,
        selectedTagIds: List<Long>,
        walletId: Long?
    ): List<CoTag> {
        if (selectedTagIds.isEmpty()) return emptyList()
        val args = mutableListOf(startMs.toString(), endMs.toString())
        val walletClause = if (walletId != null) {
            args += walletId.toString()
            " AND e.wallet_id = ?"
        } else ""
        val ph = selectedTagIds.joinToString(",") { "?" }
        selectedTagIds.forEach { args += it.toString() }
        selectedTagIds.forEach { args += it.toString() }

        val sql = """
            WITH matched_ids AS (
                SELECT et.entry_id
                FROM entry_tags et
                INNER JOIN entries e ON e.id = et.entry_id
                WHERE e.occurred_at BETWEEN ? AND ? $walletClause
                  AND et.tag_id IN ($ph)
                GROUP BY et.entry_id
                HAVING COUNT(DISTINCT et.tag_id) = ${selectedTagIds.size}
            )
            SELECT t.id, t.name,
                   COALESCE(SUM(CASE WHEN e.is_income = 0 THEN e.amount_paise ELSE 0 END), 0) AS exp
            FROM matched_ids m
            INNER JOIN entries e ON e.id = m.entry_id
            INNER JOIN entry_tags et ON et.entry_id = m.entry_id
            INNER JOIN tags t ON t.id = et.tag_id
            WHERE t.id NOT IN ($ph)
            GROUP BY t.id
            ORDER BY exp DESC
            LIMIT 6
        """
        val out = mutableListOf<CoTag>()
        readableDatabase.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out += CoTag(c.getLong(0), c.getString(1), c.getLong(2))
        }
        return out
    }

    fun getPinnedCombos(): List<PinnedCombo> {
        val list = mutableListOf<PinnedCombo>()
        readableDatabase.rawQuery("SELECT id, label, tag_ids_csv, match_all FROM pinned_combos ORDER BY id DESC", null).use { c ->
            while (c.moveToNext()) {
                val ids = c.getString(2).split(",").mapNotNull { it.toLongOrNull() }
                list += PinnedCombo(c.getLong(0), c.getString(1), ids, c.getInt(3) == 1)
            }
        }
        return list
    }

    fun pinCombo(label: String, tagIds: List<Long>, matchAll: Boolean) {
        if (tagIds.isEmpty()) return
        val csv = tagIds.sorted().joinToString(",")
        writableDatabase.insert("pinned_combos", null, ContentValues().apply {
            put("label", label)
            put("tag_ids_csv", csv)
            put("match_all", if (matchAll) 1 else 0)
        })
    }

    fun unpinCombo(id: Long) {
        writableDatabase.delete("pinned_combos", "id = ?", arrayOf(id.toString()))
    }

    fun exportJson(): String {
        val root = JSONObject()
        val wArr = JSONArray()
        getWallets().forEach { w ->
            wArr.put(JSONObject().put("name", w.name).put("opening_paise", w.openingPaise))
        }
        val eArr = JSONArray()
        queryEntries(0L, Long.MAX_VALUE, emptyList(), true, null).forEach { e ->
            eArr.put(JSONObject().apply {
                put("amount_paise", e.amountPaise)
                put("is_income", e.isIncome)
                put("wallet", e.walletName)
                put("occurred_at", e.occurredAt)
                put("note", e.note)
                put("tags", JSONArray(e.tagNames))
            })
        }
        root.put("wallets", wArr)
        root.put("entries", eArr)
        return root.toString(2)
    }

    fun importJson(raw: String): Boolean {
        return try {
            val root = JSONObject(raw)
            val db = writableDatabase
            db.beginTransaction()
            try {
                db.delete("entry_tags", null, null)
                db.delete("entries", null, null)
                db.delete("wallets", null, null)
                val walletIds = mutableMapOf<String, Long>()
                val wArr = root.getJSONArray("wallets")
                for (i in 0 until wArr.length()) {
                    val w = wArr.getJSONObject(i)
                    val name = w.getString("name")
                    val id = db.insert("wallets", null, ContentValues().apply {
                        put("name", name)
                        put("opening_paise", w.getLong("opening_paise"))
                    })
                    walletIds[name] = id
                }
                val fallbackWallet = walletIds.values.firstOrNull() ?: addWallet("Cash", 0L)
                val eArr = root.getJSONArray("entries")
                for (i in 0 until eArr.length()) {
                    val e = eArr.getJSONObject(i)
                    val tArr = e.optJSONArray("tags")
                    val tids = mutableListOf<Long>()
                    if (tArr != null) {
                        for (j in 0 until tArr.length()) {
                            val tid = getOrCreateTag(tArr.getString(j))
                            if (tid > 0) tids += tid
                        }
                    }
                    insertEntry(
                        amountPaise = e.getLong("amount_paise"),
                        isIncome = e.getBoolean("is_income"),
                        walletId = walletIds[e.optString("wallet")] ?: fallbackWallet,
                        occurredAt = e.getLong("occurred_at"),
                        note = e.optString("note", ""),
                        tagIds = tids
                    )
                }
                db.setTransactionSuccessful()
                true
            } finally {
                db.endTransaction()
            }
        } catch (_: Exception) {
            false
        }
    }
}
