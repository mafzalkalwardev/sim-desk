package dev.simdesk.gateway

import android.content.Context

object Store {
    private const val PREFS = "simdesk"
    private const val JOURNAL = "simdesk_sent"
    private const val KEEP_MS = 8L * 24 * 60 * 60 * 1000

    fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun journal(context: Context) = context.getSharedPreferences(JOURNAL, Context.MODE_PRIVATE)

    fun baseUrl(context: Context) = prefs(context).getString("baseUrl", "http://127.0.0.1:3000") ?: "http://127.0.0.1:3000"

    fun deviceId(context: Context) = prefs(context).getString("deviceId", "") ?: ""

    fun token(context: Context) = prefs(context).getString("token", "") ?: ""

    fun ready(context: Context) = deviceId(context).isNotEmpty() && token(context).isNotEmpty()

    fun lastProviderId(context: Context) = prefs(context).getLong("lastProviderId", 0L)

    // Written with commit so the cursor only moves after the desk stored the rows
    fun setLastProviderId(context: Context, id: Long) {
        prefs(context).edit().putLong("lastProviderId", id).commit()
    }

    data class Entry(val state: String, val atMs: Long, val reported: Boolean)

    private fun parse(value: String?): Entry? {
        val parts = value?.split('|') ?: return null
        return Entry(parts[0], parts.getOrNull(1)?.toLongOrNull() ?: 0L, parts.getOrNull(2) == "r")
    }

    // The last state this phone knows for a desk message, or null if the
    // phone never handed it to the radio.
    fun sendEntry(context: Context, id: String): Entry? = parse(journal(context).getString(id, null))

    // Results the desk has not acknowledged yet, oldest first.
    fun unreported(context: Context, limit: Int): List<Pair<String, Entry>> =
        journal(context).all.mapNotNull { (id, value) ->
            val entry = parse(value as? String) ?: return@mapNotNull null
            if (entry.reported || entry.state == "sending") null else id to entry
        }.sortedBy { it.second.atMs }.take(limit)

    fun markReported(context: Context, id: String) {
        val entry = sendEntry(context, id) ?: return
        journal(context).edit().putString(id, "${entry.state}|${entry.atMs}|r").commit()
    }

    // Written to disk before the radio call. False when the write failed,
    // and then the text is not sent.
    fun beginSend(context: Context, id: String): Boolean {
        prune(context)
        return journal(context).edit().putString(id, "sending|${System.currentTimeMillis()}").commit()
    }

    // A late "sent" for one part never replaces "delivered".
    fun setSendState(context: Context, id: String, state: String) {
        val current = sendEntry(context, id)
        if (current?.state == "delivered" && state == "sent") return
        journal(context).edit().putString(id, "$state|${System.currentTimeMillis()}").commit()
    }

    private fun prune(context: Context) {
        val prefs = journal(context)
        val cutoff = System.currentTimeMillis() - KEEP_MS
        val old = prefs.all.filter { (_, value) ->
            val at = parse(value as? String)?.atMs ?: 0L
            at in 1 until cutoff
        }.keys
        if (old.isEmpty()) return
        val edit = prefs.edit()
        old.forEach { edit.remove(it) }
        edit.apply()
    }
}
