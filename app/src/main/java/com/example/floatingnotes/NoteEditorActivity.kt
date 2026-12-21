package com.example.floatingnotes

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import androidx.appcompat.app.AppCompatActivity

class NoteEditorActivity : AppCompatActivity() {

    private lateinit var note: Note
    private lateinit var etTitle: EditText
    private lateinit var etBody: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_note_editor)

        val noteId = intent.getStringExtra("note_id") ?: ""
        note = NoteRepository.getById(this, noteId) ?: Note()

        val root = findViewById<LinearLayout>(R.id.editorRoot)
        val header = findViewById<LinearLayout>(R.id.editorHeader)
        etTitle = findViewById(R.id.etEditorTitle)
        etBody = findViewById(R.id.etEditorBody)

        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()
        root.setBackgroundColor(note.color.bodyColor())
        header.setBackgroundColor(note.color.headerColor())
        etTitle.setTextColor(textColor)
        etTitle.setHintTextColor(textColor and 0x80FFFFFF.toInt())
        etBody.setTextColor(textColor)
        etBody.setHintTextColor(textColor and 0x80FFFFFF.toInt())

        etTitle.setText(note.title)
        etBody.setText(note.content)

        findViewById<ImageButton>(R.id.btnBack).apply {
            setColorFilter(textColor)
            setOnClickListener { finish() }
        }

        findViewById<ImageButton>(R.id.btnFloatFromEditor).apply {
            setColorFilter(textColor)
            setOnClickListener {
                saveNote()
                if (!Settings.canDrawOverlays(this@NoteEditorActivity)) {
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    val sIntent = Intent(this@NoteEditorActivity, FloatingNoteService::class.java).apply {
                        putExtra("note_id", note.id)
                        putExtra("color", note.color.name)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(sIntent)
                    else startService(sIntent)
                    finish()
                }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        saveNote()
    }

    private fun saveNote() {
        note.title = etTitle.text.toString()
        note.content = etBody.text.toString()
        if (note.title.isNotBlank() || note.content.isNotBlank()) {
            NoteRepository.saveOrUpdate(this, note)
        } else {
            NoteRepository.delete(this, note.id)
        }
    }
}
