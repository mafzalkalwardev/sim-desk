package dev.simdesk.gateway

import android.content.Context
import android.provider.Telephony
import org.json.JSONArray
import org.json.JSONObject

object InboxReader {
    // Rows after the saved cursor, at most limit of them. The cursor is not
    // moved here; the caller saves max after the desk accepted the rows.
    class Batch(val rows: JSONArray, val max: Long, val scanned: Int)

    fun readNew(context: Context, limit: Int): Batch {
        val rows = JSONArray()
        var scanned = 0
        val last = Store.lastProviderId(context)
        val cursor = context.contentResolver.query(
            Telephony.Sms.CONTENT_URI,
            arrayOf(Telephony.Sms._ID, Telephony.Sms.ADDRESS, Telephony.Sms.BODY, Telephony.Sms.TYPE),
            "${Telephony.Sms._ID} > ?",
            arrayOf(last.toString()),
            "${Telephony.Sms._ID} ASC",
        ) ?: return Batch(rows, last, 0)
        var max = last
        cursor.use {
            val idCol = it.getColumnIndexOrThrow(Telephony.Sms._ID)
            val addressCol = it.getColumnIndexOrThrow(Telephony.Sms.ADDRESS)
            val bodyCol = it.getColumnIndexOrThrow(Telephony.Sms.BODY)
            val typeCol = it.getColumnIndexOrThrow(Telephony.Sms.TYPE)
            while (scanned < limit && it.moveToNext()) {
                scanned += 1
                val id = it.getLong(idCol)
                if (id > max) max = id
                val type = it.getInt(typeCol)
                val direction = when (type) {
                    Telephony.Sms.MESSAGE_TYPE_INBOX -> "in"
                    Telephony.Sms.MESSAGE_TYPE_SENT -> "out"
                    else -> null
                } ?: continue
                rows.put(
                    JSONObject()
                        .put("providerId", id.toString())
                        .put("address", it.getString(addressCol) ?: "")
                        .put("body", it.getString(bodyCol) ?: "")
                        .put("direction", direction),
                )
            }
        }
        return Batch(rows, max, scanned)
    }
}
