package com.bep.tagihanrs.util

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class FollowUpNote(
    val noteId: String,
    val timestamp: String,
    val text: String
)

data class FollowUpRecapItem(
    val rsId: String,
    val namaToko: String,
    val upline: String,
    val penjab: String,
    val saldo: Long,
    val limit: Long,
    val jadwal: String,
    val waPhone: String,
    val latestNote: String,
    val addedAt: String
)

object FollowUpStorage {

    private const val PREF_NAME = "cek_tagihan_followup_prefs"
    private const val KEY_NOTES_MAP = "followup_notes_map"
    private const val KEY_RECAP_LIST = "followup_recap_list"

    private fun prefs(context: Context) =
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)

    private fun nowFormatted(): String =
        SimpleDateFormat("dd/MM/yyyy HH.mm", Locale.getDefault()).format(Date())

    // ==========================================
    // CATATAN HASIL FOLLOW-UP PER ID RS
    // ==========================================

    fun getNotes(context: Context, rsId: String): List<FollowUpNote> {
        val key = rsId.trim().uppercase()
        if (key.isEmpty()) return emptyList()

        val root = JSONObject(prefs(context).getString(KEY_NOTES_MAP, "{}") ?: "{}")
        val arr = root.optJSONArray(key) ?: return emptyList()
        val list = mutableListOf<FollowUpNote>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                FollowUpNote(
                    noteId = obj.optString("noteId"),
                    timestamp = obj.optString("timestamp"),
                    text = obj.optString("text")
                )
            )
        }
        return list
    }

    fun getLatestNoteText(context: Context, rsId: String): String? {
        return getNotes(context, rsId).firstOrNull()?.text
    }

    fun addNote(context: Context, rsId: String, noteText: String) {
        val key = rsId.trim().uppercase()
        val cleanText = noteText.trim()
        if (key.isEmpty() || cleanText.isEmpty()) return

        val root = JSONObject(prefs(context).getString(KEY_NOTES_MAP, "{}") ?: "{}")
        val existingArr = root.optJSONArray(key) ?: JSONArray()

        val newArr = JSONArray()
        val newObj = JSONObject().apply {
            put("noteId", System.currentTimeMillis().toString())
            put("timestamp", nowFormatted())
            put("text", cleanText)
        }
        newArr.put(newObj)
        for (i in 0 until existingArr.length()) {
            newArr.put(existingArr.get(i))
        }

        root.put(key, newArr)
        prefs(context).edit().putString(KEY_NOTES_MAP, root.toString()).apply()

        syncLatestNoteToRecap(context, key)
    }

    fun deleteNote(context: Context, rsId: String, noteId: String) {
        val key = rsId.trim().uppercase()
        if (key.isEmpty()) return

        val root = JSONObject(prefs(context).getString(KEY_NOTES_MAP, "{}") ?: "{}")
        val existingArr = root.optJSONArray(key) ?: return
        val newArr = JSONArray()
        for (i in 0 until existingArr.length()) {
            val obj = existingArr.optJSONObject(i) ?: continue
            if (obj.optString("noteId") != noteId) {
                newArr.put(obj)
            }
        }
        root.put(key, newArr)
        prefs(context).edit().putString(KEY_NOTES_MAP, root.toString()).apply()

        syncLatestNoteToRecap(context, key)
    }

    // ==========================================
    // DAFTAR REKAP FOLLOW-UP
    // ==========================================

    fun getRecapList(context: Context): List<FollowUpRecapItem> {
        val raw = prefs(context).getString(KEY_RECAP_LIST, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<FollowUpRecapItem>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            list.add(
                FollowUpRecapItem(
                    rsId = obj.optString("rsId"),
                    namaToko = obj.optString("namaToko"),
                    upline = obj.optString("upline"),
                    penjab = obj.optString("penjab"),
                    saldo = obj.optLong("saldo", 0L),
                    limit = obj.optLong("limit", 0L),
                    jadwal = obj.optString("jadwal"),
                    waPhone = obj.optString("waPhone"),
                    latestNote = obj.optString("latestNote"),
                    addedAt = obj.optString("addedAt")
                )
            )
        }
        return list
    }

    fun isInRecap(context: Context, rsId: String): Boolean {
        val key = rsId.trim().uppercase()
        if (key.isEmpty()) return false
        return getRecapList(context).any { it.rsId.equals(key, ignoreCase = true) }
    }

    fun addOrUpdateRecap(context: Context, item: FollowUpRecapItem) {
        val key = item.rsId.trim().uppercase()
        if (key.isEmpty()) return

        val current = getRecapList(context).filterNot { it.rsId.equals(key, ignoreCase = true) }.toMutableList()
        val latestNote = getLatestNoteText(context, key).orEmpty().ifBlank { item.latestNote }
        current.add(
            0,
            item.copy(
                rsId = key,
                latestNote = latestNote,
                addedAt = nowFormatted()
            )
        )
        saveRecapList(context, current)
    }

    fun removeFromRecap(context: Context, rsId: String) {
        val key = rsId.trim().uppercase()
        val updated = getRecapList(context).filterNot { it.rsId.equals(key, ignoreCase = true) }
        saveRecapList(context, updated)
    }

    fun clearRecap(context: Context) {
        prefs(context).edit().putString(KEY_RECAP_LIST, "[]").apply()
    }

    private fun syncLatestNoteToRecap(context: Context, rsId: String) {
        val list = getRecapList(context)
        if (list.none { it.rsId.equals(rsId, ignoreCase = true) }) return
        val latest = getLatestNoteText(context, rsId).orEmpty()
        val updated = list.map {
            if (it.rsId.equals(rsId, ignoreCase = true)) it.copy(latestNote = latest) else it
        }
        saveRecapList(context, updated)
    }

    private fun saveRecapList(context: Context, list: List<FollowUpRecapItem>) {
        val arr = JSONArray()
        for (item in list) {
            arr.put(
                JSONObject().apply {
                    put("rsId", item.rsId)
                    put("namaToko", item.namaToko)
                    put("upline", item.upline)
                    put("penjab", item.penjab)
                    put("saldo", item.saldo)
                    put("limit", item.limit)
                    put("jadwal", item.jadwal)
                    put("waPhone", item.waPhone)
                    put("latestNote", item.latestNote)
                    put("addedAt", item.addedAt)
                }
            )
        }
        prefs(context).edit().putString(KEY_RECAP_LIST, arr.toString()).apply()
    }
}
