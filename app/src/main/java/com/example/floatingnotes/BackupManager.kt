package com.example.floatingnotes

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

object BackupManager {

    fun exportAllToJson(context: Context): String {
        val categories = CategoryRepository.getAll(context)
        val notes = NoteRepository.getAll(context)

        val catArr = JSONArray()
        categories.forEach { catArr.put(it) }

        val notesArr = JSONArray()
        notes.forEach { notesArr.put(noteToJson(it)) }

        return JSONObject().apply {
            put("type", "floating_stickies_backup")
            put("version", 1)
            put("categories", catArr)
            put("notes", notesArr)
        }.toString(2)
    }

    fun exportSingleNoteToJson(note: Note): String {
        return JSONObject().apply {
            put("type", "floating_stickies_single_note")
            put("version", 1)
            put("note", noteToJson(note))
        }.toString(2)
    }

    fun exportSingleNoteToText(note: Note): String {
        return if (note.title.isNotBlank()) {
            "${note.title}\n\n${note.content}"
        } else {
            note.content
        }
    }

    fun writeTextToUri(context: Context, uri: Uri, content: String): Boolean {
        return runCatching {
            context.contentResolver.openOutputStream(uri)?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            }
            true
        }.getOrDefault(false)
    }

    fun importFromUri(context: Context, uri: Uri): Int {
        val rawText = runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText()
            }
        }.getOrNull() ?: return 0

        val trimmed = rawText.trim()
        if (trimmed.isEmpty()) return 0

        // محاولة القراءة كملف JSON (سواء نسخة شاملة أو نوت واحدة)
        val jsonResult = runCatching {
            val obj = JSONObject(trimmed)
            var importedCount = 0

            val catArr = obj.optJSONArray("categories")
            if (catArr != null) {
                for (i in 0 until catArr.length()) {
                    val catName = catArr.optString(i).trim()
                    if (catName.isNotEmpty()) {
                        CategoryRepository.add(context, catName)
                    }
                }
            }

            val notesArr = obj.optJSONArray("notes")
            if (notesArr != null) {
                for (i in 0 until notesArr.length()) {
                    val nObj = notesArr.optJSONObject(i) ?: continue
                    val note = jsonToNote(nObj)
                    CategoryRepository.add(context, note.category)
                    NoteRepository.saveOrUpdate(context, note)
                    importedCount++
                }
                return@runCatching importedCount
            }

            val singleObj = obj.optJSONObject("note")
            if (singleObj != null) {
                val note = jsonToNote(singleObj)
                CategoryRepository.add(context, note.category)
                NoteRepository.saveOrUpdate(context, note)
                return@runCatching 1
            }

            0
        }.getOrNull()

        if (jsonResult != null && jsonResult > 0) {
            return jsonResult
        }

        // إذا كان ملفاً نصياً (.txt) نستورده كنوت جديدة بعنوان الملف
        val fileName = getDisplayName(context, uri)
            .substringBeforeLast('.')
            .trim()
        val txtNote = Note(
            id = UUID.randomUUID().toString(),
            title = fileName,
            content = rawText,
            color = NoteColor.YELLOW,
            category = CategoryRepository.DEFAULT_CATEGORY
        )
        NoteRepository.saveOrUpdate(context, txtNote)
        return 1
    }

    private fun noteToJson(note: Note): JSONObject {
        return JSONObject().apply {
            put("id", note.id)
            put("title", note.title)
            put("content", note.content)
            put("color", note.color.name)
            put("category", note.category)
            put("updatedAt", note.updatedAt)
        }
    }

    private fun jsonToNote(obj: JSONObject): Note {
        val colorName = obj.optString("color", NoteColor.YELLOW.name)
        val color = runCatching { NoteColor.valueOf(colorName) }.getOrDefault(NoteColor.YELLOW)
        return Note(
            id = obj.optString("id").ifBlank { UUID.randomUUID().toString() },
            title = obj.optString("title", ""),
            content = obj.optString("content", ""),
            color = color,
            category = obj.optString("category", CategoryRepository.DEFAULT_CATEGORY)
                .ifBlank { CategoryRepository.DEFAULT_CATEGORY },
            updatedAt = obj.optLong("updatedAt", System.currentTimeMillis())
        )
    }

    private fun getDisplayName(context: Context, uri: Uri): String {
        var name = ""
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val idx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                        if (idx >= 0) name = cursor.getString(idx) ?: ""
                    }
                }
        }
        return name
    }
}
