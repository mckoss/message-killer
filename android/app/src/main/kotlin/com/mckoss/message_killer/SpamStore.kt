package com.mckoss.message_killer

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.util.concurrent.TimeUnit

/**
 * The in-app Spam folder: a copy of every political message we silenced or
 * removed from the inbox. Entries are kept for [RETENTION_DAYS] days.
 */
class SpamStore private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "spam.db", null, 9) {

    data class Entry(
        val id: Long,
        val source: String,
        val status: String,
        val sender: String,
        val body: String,
        val messageTime: Long,
        val filedAt: Long,
        val score: Double,
        val reasons: List<String>,
        val smsId: Long?,
        val category: String,
        /** You confirmed this really is spam; never offered for restore. */
        val confirmed: Boolean = false,
    ) {
        fun toMap(): Map<String, Any?> = mapOf(
            "id" to id,
            "source" to source,
            "status" to status,
            "sender" to sender,
            "body" to body,
            "messageTime" to messageTime,
            "filedAt" to filedAt,
            "score" to score,
            "reasons" to reasons,
            "smsId" to smsId,
            "category" to category,
            "confirmed" to confirmed,
        )
    }

    override fun onCreate(db: SQLiteDatabase) {
        createSpamTable(db, "spam")
        createIndexes(db)
        createTainted(db)
        createHistory(db)
        createStopTables(db)
    }

    /**
     * sms_id is the inbox row id (negative for picture messages). It is NOT
     * unique: Android reuses the ids of deleted texts, so after the newest spam
     * is deleted the next texts to arrive get the same ids back.
     */
    private fun createSpamTable(db: SQLiteDatabase, name: String) {
        db.execSQL(
            """
            CREATE TABLE $name (
              id INTEGER PRIMARY KEY AUTOINCREMENT,
              source TEXT NOT NULL,
              status TEXT NOT NULL,
              sender TEXT NOT NULL,
              body TEXT NOT NULL,
              message_time INTEGER NOT NULL,
              filed_at INTEGER NOT NULL,
              score REAL NOT NULL,
              reasons TEXT NOT NULL,
              sms_id INTEGER,
              category TEXT NOT NULL DEFAULT 'political',
              confirmed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
    }

    /** For pending-delete lookups, inbox-id lookups and the 90-day purge. */
    private fun createIndexes(db: SQLiteDatabase) {
        db.execSQL("CREATE INDEX IF NOT EXISTS spam_time ON spam(message_time)")
        db.execSQL("CREATE INDEX IF NOT EXISTS spam_status ON spam(status)")
        db.execSQL("CREATE INDEX IF NOT EXISTS spam_filed ON spam(filed_at)")
        db.execSQL("CREATE INDEX IF NOT EXISTS spam_sms_id ON spam(sms_id)")
    }

    /** SQLite can't drop a UNIQUE constraint: rebuild the table without it. */
    private fun dropSmsIdUnique(db: SQLiteDatabase) {
        createSpamTable(db, "spam_new")
        db.execSQL("INSERT INTO spam_new ($SPAM_COLUMNS) SELECT $SPAM_COLUMNS FROM spam")
        db.execSQL("DROP TABLE spam")
        db.execSQL("ALTER TABLE spam_new RENAME TO spam")
    }

    /**
     * Bumped on every write, so callers can cache results computed from the
     * Spam folder (e.g. the restorable list) until something changes.
     */
    @Volatile var version = 0L
        private set

    override fun onOpen(db: SQLiteDatabase) {
        super.onOpen(db)
        version++
    }

    private fun changed() {
        version++
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            createTainted(db)
            db.rawQuery("SELECT DISTINCT sender FROM spam", null).use { c ->
                while (c.moveToNext()) addTainted(db, c.getString(0))
            }
        }
        if (oldVersion in 1..2) {
            // Everything filed before categories existed was political.
            db.execSQL("ALTER TABLE spam ADD COLUMN category TEXT NOT NULL DEFAULT 'political'")
        }
        if (oldVersion in 1..3) {
            db.execSQL("ALTER TABLE spam ADD COLUMN confirmed INTEGER NOT NULL DEFAULT 0")
        }
        if (oldVersion in 1..4) createHistory(db)
        if (oldVersion in 1..6) dropSmsIdUnique(db)
        if (oldVersion in 1..7) createStopTables(db)
        if (oldVersion == 8) addStopEvidence(db)
        createIndexes(db)
    }

    /**
     * Monthly spam counts for entries already purged from the Spam folder, so the
     * "Spam over time" chart keeps its full history after the 90-day retention.
     */
    private fun createHistory(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS history (month TEXT NOT NULL, category TEXT NOT NULL, " +
                "count INTEGER NOT NULL, PRIMARY KEY (month, category))"
        )
    }

    /** "2026-09" for an entry's received time, in local time. */
    private val monthExpr = "strftime('%Y-%m', message_time / 1000, 'unixepoch', 'localtime')"

    /** Spam texts per month and category (Spam folder + purged history), oldest first. */
    @Synchronized
    fun monthlyCounts(): List<Triple<String, String, Int>> {
        val totals = LinkedHashMap<Pair<String, String>, Int>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT $monthExpr, category, COUNT(*) FROM spam WHERE category != ? GROUP BY 1, 2",
            arrayOf(CATEGORY_PRUNED),
        ).use { c -> while (c.moveToNext()) totals[c.getString(0) to c.getString(1)] = c.getInt(2) }
        db.rawQuery("SELECT month, category, count FROM history", null).use { c ->
            while (c.moveToNext()) {
                val key = c.getString(0) to c.getString(1)
                totals[key] = (totals[key] ?: 0) + c.getInt(2)
            }
        }
        return totals.map { (k, n) -> Triple(k.first, k.second, n) }.sortedBy { it.first }
    }

    /**
     * STOP replies you sent (one per normalized sender) and texts those senders
     * sent afterwards ("violations"), kept indefinitely: they're a record of who
     * ignored an opt-out.
     */
    private fun createStopTables(db: SQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stop_requests (sender TEXT PRIMARY KEY, address TEXT NOT NULL, " +
                "keyword TEXT NOT NULL, sent_at INTEGER NOT NULL, status TEXT NOT NULL, " +
                "original_body TEXT, original_time INTEGER, status_at INTEGER)"
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS stop_violations (id INTEGER PRIMARY KEY AUTOINCREMENT, " +
                "sender TEXT NOT NULL, message_time INTEGER NOT NULL, body TEXT NOT NULL, " +
                "UNIQUE (sender, message_time, body))"
        )
    }

    /** v9: the text that prompted the STOP, and when the radio confirmed the send. */
    private fun addStopEvidence(db: SQLiteDatabase) {
        db.execSQL("ALTER TABLE stop_requests ADD COLUMN original_body TEXT")
        db.execSQL("ALTER TABLE stop_requests ADD COLUMN original_time INTEGER")
        db.execSQL("ALTER TABLE stop_requests ADD COLUMN status_at INTEGER")
    }

    data class StopRequest(
        val sender: String, val address: String, val keyword: String, val sentAt: Long, val status: String,
        val statusAt: Long?, val originalBody: String?, val originalTime: Long?,
        /** Texts after the grace period (the FCC's 10 business days to honor a STOP). */
        val violations: Int,
        /** Texts within the grace period (allowed, but recorded). */
        val earlyTexts: Int,
        val lastViolation: Long?,
    ) {
        val graceEndsAt: Long get() = sentAt + STOP_GRACE_MS
    }

    /**
     * Records a STOP reply about to be sent (replacing an earlier one for that
     * sender), with the text that prompted it, as evidence.
     */
    @Synchronized
    fun recordStop(
        address: String, keyword: String, originalBody: String?, originalTime: Long?,
        sentAt: Long = System.currentTimeMillis(),
    ) {
        writableDatabase.insertWithOnConflict("stop_requests", null, ContentValues().apply {
            put("sender", Classifier.normalizeSender(address))
            put("address", address)
            put("keyword", keyword)
            put("sent_at", sentAt)
            put("status", STOP_QUEUED)
            if (originalBody != null) put("original_body", originalBody)
            if (originalTime != null) put("original_time", originalTime)
        }, SQLiteDatabase.CONFLICT_REPLACE)
        stopCache = null
        changed()
    }

    @Synchronized
    fun setStopStatus(address: String, status: String) {
        writableDatabase.update(
            "stop_requests",
            ContentValues().apply {
                put("status", status)
                put("status_at", System.currentTimeMillis())
            },
            "sender = ?", arrayOf(Classifier.normalizeSender(address)),
        )
        changed()
    }

    @Volatile private var stopCache: Map<String, Long>? = null

    /** Normalized sender → when you sent it STOP. Cached: checked for every text scanned. */
    @Synchronized
    fun stoppedSenders(): Map<String, Long> = stopCache ?: readableDatabase
        .rawQuery("SELECT sender, sent_at FROM stop_requests WHERE status != ?", arrayOf(STOP_FAILED))
        .use { c -> buildMap { while (c.moveToNext()) put(c.getString(0), c.getLong(1)) } }
        .also { stopCache = it }

    /**
     * Saves texts that arrived from a sender after you sent it STOP, except the
     * one "you've been unsubscribed" confirmation. Returns how many were new.
     */
    @Synchronized
    fun recordViolations(messages: Collection<Triple<String, Long, String>>): Int {
        val stopped = stoppedSenders()
        if (stopped.isEmpty() || messages.isEmpty()) return 0
        var added = 0
        inTransaction {
            for ((sender, time, body) in messages) {
                val key = Classifier.normalizeSender(sender)
                val sentAt = stopped[key] ?: continue
                if (time <= sentAt || Classifier.isOptOutConfirmation(body)) continue
                val row = writableDatabase.insertWithOnConflict("stop_violations", null, ContentValues().apply {
                    put("sender", key)
                    put("message_time", time)
                    put("body", body)
                }, SQLiteDatabase.CONFLICT_IGNORE)
                if (row != -1L) added++
            }
        }
        return added
    }

    /** Every STOP you sent, with how many texts each sender sent afterwards. */
    @Synchronized
    fun stopRequests(): List<StopRequest> {
        val late = "v.message_time > r.sent_at + $STOP_GRACE_MS"
        return readableDatabase.rawQuery(
            "SELECT r.sender, r.address, r.keyword, r.sent_at, r.status, r.status_at, r.original_body, " +
                "r.original_time, COUNT(CASE WHEN $late THEN 1 END), " +
                "COUNT(CASE WHEN v.id IS NOT NULL AND NOT ($late) THEN 1 END), " +
                "MAX(CASE WHEN $late THEN v.message_time END) " +
                "FROM stop_requests r LEFT JOIN stop_violations v ON v.sender = r.sender " +
                "GROUP BY r.sender ORDER BY 9 DESC, 10 DESC, r.sent_at DESC",
            null,
        ).use { c ->
            fun long(i: Int) = if (c.isNull(i)) null else c.getLong(i)
            buildList {
                while (c.moveToNext()) add(StopRequest(
                    sender = c.getString(0), address = c.getString(1), keyword = c.getString(2),
                    sentAt = c.getLong(3), status = c.getString(4), statusAt = long(5),
                    originalBody = c.getString(6), originalTime = long(7),
                    violations = c.getInt(8), earlyTexts = c.getInt(9), lastViolation = long(10),
                ))
            }
        }
    }

    /** Texts [sender] (normalized) sent after your STOP, newest first. */
    @Synchronized
    fun violations(sender: String): List<Pair<Long, String>> = readableDatabase.rawQuery(
        "SELECT message_time, body FROM stop_violations WHERE sender = ? ORDER BY message_time DESC",
        arrayOf(sender),
    ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0) to c.getString(1)) } }

    /** Per month: senders you sent STOP to, and senders who texted again after it. */
    @Synchronized
    fun monthlyStops(): List<Triple<String, Int, Int>> {
        val stops = HashMap<String, Int>()
        val violators = HashMap<String, Int>()
        val db = readableDatabase
        db.rawQuery(
            "SELECT strftime('%Y-%m', sent_at / 1000, 'unixepoch', 'localtime'), COUNT(*) FROM stop_requests " +
                "WHERE status != ? GROUP BY 1", arrayOf(STOP_FAILED),
        ).use { c -> while (c.moveToNext()) stops[c.getString(0)] = c.getInt(1) }
        db.rawQuery(
            "SELECT strftime('%Y-%m', v.message_time / 1000, 'unixepoch', 'localtime'), COUNT(DISTINCT v.sender) " +
                "FROM stop_violations v JOIN stop_requests r ON r.sender = v.sender " +
                "WHERE v.message_time > r.sent_at + $STOP_GRACE_MS GROUP BY 1", null,
        ).use { c -> while (c.moveToNext()) violators[c.getString(0)] = c.getInt(1) }
        return (stops.keys + violators.keys).sorted().map { Triple(it, stops[it] ?: 0, violators[it] ?: 0) }
    }

    /**
     * Normalized senders that have sent at least one political text. Kept separately
     * from the Spam folder so a sender stays flagged after its entries are purged.
     */
    private fun createTainted(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE IF NOT EXISTS tainted_senders (sender TEXT PRIMARY KEY, added_at INTEGER NOT NULL)")
    }

    private fun addTainted(db: SQLiteDatabase, sender: String) {
        val normalized = Classifier.normalizeSender(sender)
        if (normalized.isEmpty()) return
        db.insertWithOnConflict("tainted_senders", null, ContentValues().apply {
            put("sender", normalized)
            put("added_at", System.currentTimeMillis())
        }, SQLiteDatabase.CONFLICT_IGNORE)
    }

    /** Senders flagged after [since] (ms), e.g. by the live filter between scans. */
    @Synchronized
    fun taintedSince(since: Long): Set<String> =
        readableDatabase.rawQuery("SELECT sender FROM tainted_senders WHERE added_at > ?", arrayOf(since.toString()))
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    @Synchronized
    fun taintedSenders(): Set<String> =
        readableDatabase.rawQuery("SELECT sender FROM tainted_senders", null)
            .use { c -> buildSet { while (c.moveToNext()) add(c.getString(0)) } }

    @Synchronized
    fun markTainted(senders: Collection<String>) = inTransaction {
        val db = writableDatabase
        for (s in senders) addTainted(db, s)
    }

    /** Runs [block] in one database transaction (one disk sync instead of one per write). */
    @Synchronized
    fun <T> inTransaction(block: () -> T): T {
        val db = writableDatabase
        db.beginTransaction()
        try {
            val result = block()
            db.setTransactionSuccessful()
            return result
        } finally {
            db.endTransaction()
            changed()
        }
    }

    data class FlaggedSender(val sender: String, val addedAt: Long, val messages: Int)

    /** Every flagged sender (newest first) with how many of its texts are in the Spam folder. */
    @Synchronized
    fun flaggedSenders(): List<FlaggedSender> {
        val counts = HashMap<String, Int>()
        readableDatabase.rawQuery("SELECT sender FROM spam", null).use { c ->
            while (c.moveToNext()) {
                val key = Classifier.normalizeSender(c.getString(0))
                counts[key] = (counts[key] ?: 0) + 1
            }
        }
        return readableDatabase.rawQuery("SELECT sender, added_at FROM tainted_senders ORDER BY added_at DESC", null)
            .use { c ->
                buildList {
                    while (c.moveToNext()) add(FlaggedSender(c.getString(0), c.getLong(1), counts[c.getString(0)] ?: 0))
                }
            }
    }

    /**
     * Replaces the flagged-sender list with [senders] (normalized), keeping the
     * original flag time of senders that stay. Used by full rescans so a sender
     * flagged by an old rule (e.g. a bank alert mentioning ActBlue) un-flags itself.
     */
    @Synchronized
    fun replaceTainted(senders: Set<String>) = inTransaction {
        val db = writableDatabase
        val current = taintedSenders()
        for (s in current - senders) db.delete("tainted_senders", "sender = ?", arrayOf(s))
        for (s in senders - current) addTainted(db, s)
    }

    @Synchronized
    fun untaint(sender: String) {
        writableDatabase.delete("tainted_senders", "sender = ?", arrayOf(Classifier.normalizeSender(sender)))
        changed()
    }

    /** Records a message whose notification we cancelled. Returns false if it was already recorded. */
    @Synchronized
    fun recordSilenced(sender: String, body: String, messageTime: Long, result: Classifier.Result): Boolean {
        if (findSimilar(body, messageTime, requireNoSmsId = false) != null) return false
        insert(SOURCE_NOTIFICATION, STATUS_SILENCED, sender, body, messageTime, result, smsId = null)
        recordViolations(listOf(Triple(sender, messageTime, body)))
        return true
    }

    /**
     * Files a political SMS found in the inbox as pending deletion, merging it with
     * the matching silenced-notification entry if there is one. Returns true if new.
     */
    @Synchronized
    fun fileFromInbox(sms: SmsInbox.Message, result: Classifier.Result): Boolean {
        val db = writableDatabase
        if (isFiled(sms)) return false
        val match = findSimilar(sms.body, sms.date, requireNoSmsId = true)
        if (match != null) {
            changed()
            db.update(
                "spam",
                ContentValues().apply {
                    put("sms_id", sms.id)
                    put("status", STATUS_PENDING)
                    put("sender", sms.address)
                    put("message_time", sms.date) // the notification's time was approximate
                },
                "id = ?",
                arrayOf(match.toString()),
            )
        } else {
            insert(SOURCE_SMS, STATUS_PENDING, sms.address, sms.body, sms.date, result, sms.id)
        }
        return true
    }

    /**
     * Is this inbox row already in the Spam folder? A live (not yet deleted)
     * entry with the same id is the same text. A deleted entry only counts if
     * the time matches too: Android reuses deleted texts' ids for new ones.
     */
    private fun isFiled(sms: SmsInbox.Message): Boolean =
        readableDatabase.rawQuery(
            "SELECT 1 FROM spam WHERE sms_id = ? AND (status != ? OR message_time = ?) LIMIT 1",
            arrayOf(sms.id.toString(), STATUS_DELETED, sms.date.toString()),
        ).use { it.moveToFirst() }

    /** Files an SMS that arrived while we were the default app and never reached the inbox. */
    @Synchronized
    fun recordIntercepted(sender: String, body: String, messageTime: Long, result: Classifier.Result) {
        insert(SOURCE_SMS, STATUS_DELETED, sender, body, messageTime, result, smsId = null)
        recordViolations(listOf(Triple(sender, messageTime, body)))
    }

    @Synchronized
    fun pendingSmsIds(): List<Long> =
        readableDatabase.rawQuery(
            "SELECT sms_id FROM spam WHERE status = ? AND sms_id IS NOT NULL",
            arrayOf(STATUS_PENDING),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getLong(0)) } }

    /** Removes pending (not yet deleted) entries matching [predicate]; returns how many. */
    @Synchronized
    fun removePendingWhere(predicate: (Entry) -> Boolean): Int {
        val doomed = query("WHERE status = ?", STATUS_PENDING).filter(predicate).map { it.id }
        inTransaction { forEachChunk(doomed) { where, args -> writableDatabase.delete("spam", "id $where", args) } }
        return doomed.size
    }

    @Synchronized
    fun markDeleted(smsIds: Collection<Long>) = inTransaction {
        val values = ContentValues().apply { put("status", STATUS_DELETED) }
        forEachChunk(smsIds) { where, args ->
            writableDatabase.update("spam", values, "status = ? AND sms_id $where", arrayOf(STATUS_PENDING) + args)
        }
    }

    /** Runs [block] with "IN (?, ?, …)" and its arguments for each chunk of [ids]. */
    private fun forEachChunk(ids: Collection<Long>, block: (String, Array<String>) -> Unit) {
        for (chunk in ids.chunked(500)) {
            block("IN (${chunk.joinToString(",") { "?" }})", chunk.map { it.toString() }.toTypedArray())
        }
    }

    @Synchronized
    fun get(id: Long): Entry? = query("WHERE id = ?", id.toString()).firstOrNull()

    /** Entries by id, in one query per 500. */
    @Synchronized
    fun getAll(ids: Collection<Long>): List<Entry> = buildList {
        forEachChunk(ids) { where, args -> addAll(query("WHERE id $where", *args)) }
    }

    @Synchronized
    fun list(limit: Int = 100_000): List<Entry> = query("ORDER BY message_time DESC LIMIT ?", limit.toString())

    private fun query(clause: String, vararg args: String): List<Entry> =
        readableDatabase.rawQuery("SELECT * FROM spam $clause", args).use { c -> c.entries() }

    /** Marks entries as confirmed spam so they're never offered for restore. */
    @Synchronized
    fun confirm(ids: Collection<Long>) = inTransaction {
        val values = ContentValues().apply { put("confirmed", 1) }
        forEachChunk(ids) { where, args -> writableDatabase.update("spam", values, "id $where", args) }
    }

    @Synchronized
    fun remove(id: Long) = removeAll(listOf(id))

    @Synchronized
    fun removeAll(ids: Collection<Long>) = inTransaction {
        forEachChunk(ids) { where, args -> writableDatabase.delete("spam", "id $where", args) }
    }

    @Synchronized
    fun purgeExpired(now: Long = System.currentTimeMillis()): Int = inTransaction {
        val cutoff = (now - TimeUnit.DAYS.toMillis(RETENTION_DAYS)).toString()
        val db = writableDatabase
        // Keep the monthly counts for the chart before the entries go.
        // (No UPSERT: Android 10 ships SQLite 3.22.)
        db.rawQuery(
            "SELECT $monthExpr, category, COUNT(*) FROM spam WHERE filed_at < ? AND category != ? GROUP BY 1, 2",
            arrayOf(cutoff, CATEGORY_PRUNED),
        ).use { c ->
            while (c.moveToNext()) {
                val args = arrayOf(c.getInt(2).toString(), c.getString(0), c.getString(1))
                db.execSQL("UPDATE history SET count = count + ? WHERE month = ? AND category = ?", args)
                db.execSQL("INSERT OR IGNORE INTO history (count, month, category) VALUES (?, ?, ?)", args)
            }
        }
        db.delete("spam", "filed_at < ?", arrayOf(cutoff))
    }

    @Synchronized
    fun counts(now: Long = System.currentTimeMillis()): Map<String, Int> {
        val db = readableDatabase
        fun count(where: String, vararg args: String) =
            db.rawQuery("SELECT COUNT(*) FROM spam WHERE $where", args).use { it.moveToFirst(); it.getInt(0) }
        return mapOf(
            "total" to count("1"),
            "pending" to count("status = ? AND sms_id IS NOT NULL", STATUS_PENDING),
            "silencedToday" to count("source = ? AND filed_at >= ?", SOURCE_NOTIFICATION,
                (now - TimeUnit.DAYS.toMillis(1)).toString()),
        )
    }

    /**
     * Files an old message from a conversation you never replied to, about to be
     * pruned. Returns its sms id (also if it was already in the Spam folder).
     */
    @Synchronized
    fun filePruned(sms: SmsInbox.Message): Long {
        if (!isFiled(sms)) {
            insert(
                SOURCE_PRUNE, STATUS_PENDING, sms.address, sms.body, sms.date,
                Classifier.Result(0.0, listOf(PRUNE_REASON), null), sms.id, category = CATEGORY_PRUNED,
            )
        }
        return sms.id
    }

    private fun insert(
        source: String, status: String, sender: String, body: String,
        messageTime: Long, result: Classifier.Result, smsId: Long?,
        category: String = (result.category ?: Classifier.Category.POLITICAL).key,
    ) {
        changed()
        writableDatabase.insert("spam", null, ContentValues().apply {
            put("source", source)
            put("status", status)
            put("sender", sender)
            put("body", body)
            put("message_time", messageTime)
            put("filed_at", System.currentTimeMillis())
            put("score", result.score)
            put("reasons", result.reasons.joinToString("\n"))
            if (smsId != null) put("sms_id", smsId)
            put("category", category)
        })
        // Only political senders are flagged wholesale; a store that sent one
        // coupon may also send prescription alerts.
        if (result.category == Classifier.Category.POLITICAL) addTainted(writableDatabase, sender)
    }

    /** Same text received within [MATCH_WINDOW_MS] of [time] is treated as the same message. */
    private fun findSimilar(body: String, time: Long, requireNoSmsId: Boolean): Long? {
        // The time range uses the message_time index; matching on body alone
        // scanned the whole table for every message filed.
        val extra = if (requireNoSmsId) " AND sms_id IS NULL" else ""
        return readableDatabase.rawQuery(
            "SELECT id FROM spam WHERE message_time BETWEEN ? AND ? AND body = ?$extra LIMIT 1",
            arrayOf((time - MATCH_WINDOW_MS).toString(), (time + MATCH_WINDOW_MS).toString(), body),
        ).use { c -> if (c.moveToFirst()) c.getLong(0) else null }
    }

    /** Reads every row, looking up column indexes once rather than per row. */
    private fun android.database.Cursor.entries(): List<Entry> {
        val id = getColumnIndexOrThrow("id")
        val source = getColumnIndexOrThrow("source")
        val status = getColumnIndexOrThrow("status")
        val sender = getColumnIndexOrThrow("sender")
        val body = getColumnIndexOrThrow("body")
        val messageTime = getColumnIndexOrThrow("message_time")
        val filedAt = getColumnIndexOrThrow("filed_at")
        val score = getColumnIndexOrThrow("score")
        val reasons = getColumnIndexOrThrow("reasons")
        val smsId = getColumnIndexOrThrow("sms_id")
        val category = getColumnIndexOrThrow("category")
        val confirmed = getColumnIndexOrThrow("confirmed")
        return buildList(count) {
            while (moveToNext()) add(Entry(
                id = getLong(id),
                source = getString(source),
                status = getString(status),
                sender = getString(sender),
                body = getString(body),
                messageTime = getLong(messageTime),
                filedAt = getLong(filedAt),
                score = getDouble(score),
                reasons = getString(reasons).split('\n').filter { it.isNotEmpty() },
                smsId = if (isNull(smsId)) null else getLong(smsId),
                category = getString(category),
                confirmed = getInt(confirmed) != 0,
            ))
        }
    }

    companion object {
        const val RETENTION_DAYS = 90L
        const val STOP_QUEUED = "queued"
        const val STOP_SENT = "sent"
        const val STOP_FAILED = "failed"

        /**
         * The FCC gives senders 10 business days to honor an opt-out; 16 calendar
         * days covers weekends and holidays, so texts after that are clear violations.
         */
        val STOP_GRACE_MS = TimeUnit.DAYS.toMillis(16)
        const val SOURCE_NOTIFICATION = "notification"
        const val SOURCE_SMS = "sms"
        const val STATUS_SILENCED = "silenced"
        const val STATUS_PENDING = "pending_delete"
        const val STATUS_DELETED = "deleted"
        const val SOURCE_PRUNE = "prune"
        const val CATEGORY_PRUNED = "pruned"
        const val PRUNE_REASON = "Older than 90 days, in a conversation you never replied to"
        private const val MATCH_WINDOW_MS = 15 * 60 * 1000L
        private const val SPAM_COLUMNS =
            "id, source, status, sender, body, message_time, filed_at, score, reasons, sms_id, category, confirmed"

        @Volatile private var instance: SpamStore? = null

        fun get(context: Context): SpamStore =
            instance ?: synchronized(this) { instance ?: SpamStore(context).also { instance = it } }
    }
}
