package com.rn.library.ui.screens

import org.json.JSONObject
import org.json.JSONArray

data class ReaderPosition(val location: String = "", val page: Int = 0, val total: Int = 1)
data class ReaderNote(val id: String, val quote: String, val text: String, val location: String,
    val kind: String = "note", val color: Int = 0, val start: Int = -1, val end: Int = -1)
data class ReaderSearchHit(val start: Int, val end: Int, val page: Int, val text: String)
data class ReaderSearchBatch(val items: List<ReaderSearchHit>, val total: Int, val hasText: Boolean)

fun readReaderNotes(raw: String?): List<ReaderNote> = runCatching {
    val array = JSONArray(raw ?: "[]")
    List(array.length()) { i ->
        val note = array.getJSONObject(i)
        ReaderNote(note.getString("id"),note.optString("quote"),note.getString("text"),note.getString("location"),
            note.optString("kind","note"),note.optInt("color"),note.optInt("start",-1),note.optInt("end",-1))
    }
}.getOrDefault(emptyList())

fun writeReaderNotes(notes: List<ReaderNote>): String = JSONArray().apply {
    notes.forEach { note -> put(JSONObject().put("id",note.id).put("quote",note.quote).put("text",note.text).put("location",note.location)
        .put("kind",note.kind).put("color",note.color).put("start",note.start).put("end",note.end)) }
}.toString()
