package com.example.floatingnotes

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat

class NoteEditorActivity : AppCompatActivity() {

    private lateinit var note: Note
    private lateinit var etTitle: EditText
    private lateinit var etBody: EditText
    private lateinit var tvCategory: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_note_editor)

        val noteId = intent.getStringExtra("note_id") ?: ""
        note = NoteRepository.getById(this, noteId) ?: Note()

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightNavigationBars = !note.color.isLightText
        }

        val root = findViewById<LinearLayout>(R.id.editorRoot)
        val headerWrapper = findViewById<LinearLayout>(R.id.editorHeaderWrapper)
        etTitle = findViewById(R.id.etEditorTitle)
        etBody = findViewById(R.id.etEditorBody)
        tvCategory = findViewById(R.id.tvEditorCategory)

        ViewCompat.setOnApplyWindowInsetsListener(root) { _, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars()
                    or WindowInsetsCompat.Type.displayCutout()
                    or WindowInsetsCompat.Type.ime()
            )
            headerWrapper.setPadding(0, insets.top, 0, 0)
            root.setPadding(0, 0, 0, insets.bottom)
            windowInsets
        }

        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()
        root.setBackgroundColor(note.color.bodyColor())
        headerWrapper.setBackgroundColor(note.color.headerColor())
        etTitle.setTextColor(textColor)
        etTitle.setHintTextColor(textColor and 0x80FFFFFF.toInt())
        etBody.setTextColor(textColor)
        etBody.setHintTextColor(textColor and 0x80FFFFFF.toInt())
        tvCategory.setTextColor(textColor)

        etTitle.setText(note.title)
        etBody.setText(note.content)
        tvCategory.text = "Category: ${note.category} ▾"

        tvCategory.setOnClickListener {
            val cats = CategoryRepository.getAll(this)
            val checked = cats.indexOf(note.category).coerceAtLeast(0)
            AlertDialog.Builder(this)
                .setTitle("Select Category")
                .setSingleChoiceItems(cats.toTypedArray(), checked) { dialog, which ->
                    note.category = cats[which]
                    tvCategory.text = "Category: ${note.category} ▾"
                    dialog.dismiss()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        findViewById<ImageButton>(R.id.btnBack).apply {
            setColorFilter(textColor)
            setOnClickListener { finish() }
        }

        findViewById<ImageButton>(R.id.btnFloatFromEditor).apply {
            setColorFilter(textColor)
            setOnClickListener {
                saveNote()
                if (!Settings.canDrawOverlays(this@NoteEditorActivity)) {
                    Toast.makeText(this@NoteEditorActivity, "يرجى تفعيل صلاحية الظهور فوق التطبيقات", Toast.LENGTH_LONG).show()
                    startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
                } else {
                    FloatingNoteService.lastLaunchTime = System.currentTimeMillis()
                    val sIntent = Intent(this@NoteEditorActivity, FloatingNoteService::class.java).apply {
                        putExtra("note_id", note.id)
                        putExtra("color", note.color.name)
                        putExtra("title", note.title)
                        putExtra("content", note.content)
                        putExtra("category", note.category)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(sIntent)
                    else startService(sIntent)

                    val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                        addCategory(Intent.CATEGORY_HOME)
                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                    }
                    startActivity(homeIntent)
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
