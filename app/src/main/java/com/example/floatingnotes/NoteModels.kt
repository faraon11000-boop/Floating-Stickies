package com.example.floatingnotes

import android.content.Context
import android.graphics.Color
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

enum class NoteColor(val bodyHex: String, val headerHex: String, val isLightText: Boolean) {
    YELLOW("#FDE442", "#FDD835", false),
    BLUE("#3949AB", "#283593", true),
    PINK("#EC407A", "#D81B60", true),
    GREEN("#43A047", "#2E7D32", true);

    fun bodyColor(): Int = Color.parseColor(bodyHex)
    fun headerColor(): Int = Color.parseColor(headerHex)

    fun nextColor(): NoteColor {
        val values = entries
        return values[(ordinal + 1) % values.size]
    }
}

data class Note(
    val id: String = UUID.randomUUID().toString(),
    var title: String = "",
    var content: String = "",
    var color: NoteColor = NoteColor.YELLOW,
    var updatedAt: Long = System.currentTimeMillis()
)

object NoteRepository {
    private const val PREF_NAME = "floating_notes_prefs"
    private const val KEY_NOTES = "notes_json"

    fun getAll(context: Context): MutableList<Note> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_NOTES, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val list = mutableListOf<Note>()
        for (i in 0 until arr.length()) {
            val obj = arr.getJSONObject(i)
            val colorName = obj.optString("color", NoteColor.YELLOW.name)
            val color = runCatching { NoteColor.valueOf(colorName) }.getOrDefault(NoteColor.YELLOW)
            list.add(
                Note(
                    id = obj.getString("id"),
                    title = obj.optString("title", ""),
                    content = obj.optString("content", ""),
                    color = color,
                    updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
                )
            )
        }
        return list
    }

    fun getById(context: Context, id: String): Note? = getAll(context).find { it.id == id }

    fun saveOrUpdate(context: Context, note: Note) {
        val list = getAll(context)
        val idx = list.indexOfFirst { it.id == note.id }
        note.updatedAt = System.currentTimeMillis()
        if (idx >= 0) list[idx] = note else list.add(0, note)
        persist(context, list)
    }

    fun delete(context: Context, id: String) {
        val list = getAll(context).filterNot { it.id == id }
        persist(context, list)
    }

    private fun persist(context: Context, list: List<Note>) {
        val arr = JSONArray()
        list.forEach { n ->
            arr.put(JSONObject().apply {
                put("id", n.id)
                put("title", n.title)
                put("content", n.content)
                put("color", n.color.name)
                put("updatedAt", n.updatedAt)
            })
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit().putString(KEY_NOTES, arr.toString()).apply()
    }
}
