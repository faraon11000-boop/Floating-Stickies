package com.example.floatingnotes

import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.Spannable
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.View
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class NoteEditorActivity : AppCompatActivity() {

    private data class MatchItem(val isTitle: Boolean, val start: Int, val end: Int)

    private lateinit var note: Note
    private lateinit var etTitle: EditText
    private lateinit var etBody: EditText
    private lateinit var tvCategory: TextView
    private lateinit var scrollView: ScrollView
    private lateinit var noteSearchBar: LinearLayout
    private lateinit var etNoteSearch: EditText
    private lateinit var tvMatchCount: TextView

    private val matches = mutableListOf<MatchItem>()
    private val appliedSpans = mutableListOf<Any>()
    private var currentMatchIndex = -1
    private var activeSearchQuery = ""
    private var isUpdatingText = false

    private val createJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val ok = BackupManager.writeTextToUri(this, uri, BackupManager.exportSingleNoteToJson(note))
            Toast.makeText(this, if (ok) "Exported successfully" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    private val createTxtLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        if (uri != null) {
            val ok = BackupManager.writeTextToUri(this, uri, BackupManager.exportSingleNoteToText(note))
            Toast.makeText(this, if (ok) "Exported successfully" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_note_editor)

        val noteId = intent.getStringExtra("note_id") ?: ""
        activeSearchQuery = intent.getStringExtra("search_query")?.trim() ?: ""
        note = NoteRepository.getById(this, noteId) ?: Note()

        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightNavigationBars = !note.color.isLightText
        }

        val root = findViewById<LinearLayout>(R.id.editorRoot)
        val headerWrapper = findViewById<LinearLayout>(R.id.editorHeaderWrapper)
        etTitle = findViewById(R.id.etEditorTitle)
        etBody = findViewById(R.id.etEditorBody)
        tvCategory = findViewById(R.id.tvEditorCategory)
        scrollView = findViewById(R.id.editorScrollView)
        noteSearchBar = findViewById(R.id.noteSearchBar)
        etNoteSearch = findViewById(R.id.etNoteSearch)
        tvMatchCount = findViewById(R.id.tvMatchCount)

        val density = resources.displayMetrics.density
        noteSearchBar.background = GradientDrawable().apply {
            setColor(Color.WHITE)
            cornerRadius = 24f * density
        }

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

        findViewById<ImageButton>(R.id.btnExportNote).apply {
            setColorFilter(textColor)
            setOnClickListener {
                note.title = etTitle.text.toString()
                note.content = etBody.text.toString()
                val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                val baseName = note.title.ifBlank { "Note_$stamp" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
                AlertDialog.Builder(this@NoteEditorActivity)
                    .setTitle("Export / Share Note")
                    .setItems(arrayOf("Export as Backup (.json)", "Export as Text (.txt)", "Share Text")) { _, which ->
                        when (which) {
                            0 -> createJsonLauncher.launch("$baseName.json")
                            1 -> createTxtLauncher.launch("$baseName.txt")
                            2 -> {
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_SUBJECT, note.title)
                                    putExtra(Intent.EXTRA_TEXT, BackupManager.exportSingleNoteToText(note))
                                }
                                startActivity(Intent.createChooser(sendIntent, "Share Note"))
                            }
                        }
                    }
                    .show()
            }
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

        findViewById<ImageButton>(R.id.btnPrevMatch).setOnClickListener {
            if (matches.isNotEmpty()) {
                currentMatchIndex = if (currentMatchIndex <= 0) matches.size - 1 else currentMatchIndex - 1
                renderHighlightsAndScroll(scrollToCurrent = true)
            }
        }

        findViewById<ImageButton>(R.id.btnNextMatch).setOnClickListener {
            if (matches.isNotEmpty()) {
                currentMatchIndex = (currentMatchIndex + 1) % matches.size
                renderHighlightsAndScroll(scrollToCurrent = true)
            }
        }

        findViewById<ImageButton>(R.id.btnCloseNoteSearch).setOnClickListener {
            activeSearchQuery = ""
            noteSearchBar.visibility = View.GONE
            clearHighlights()
        }

        etNoteSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                if (isUpdatingText) return
                activeSearchQuery = s?.toString()?.trim() ?: ""
                rebuildMatches(resetIndex = true)
                renderHighlightsAndScroll(scrollToCurrent = true)
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        val bodyWatcher = object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                if (noteSearchBar.visibility == View.VISIBLE && activeSearchQuery.isNotEmpty()) {
                    rebuildMatches(resetIndex = false)
                    renderHighlightsAndScroll(scrollToCurrent = false)
                }
            }
        }
        etTitle.addTextChangedListener(bodyWatcher)
        etBody.addTextChangedListener(bodyWatcher)

        if (activeSearchQuery.isNotEmpty()) {
            noteSearchBar.visibility = View.VISIBLE
            isUpdatingText = true
            etNoteSearch.setText(activeSearchQuery)
            isUpdatingText = false
            etBody.post {
                rebuildMatches(resetIndex = true)
                renderHighlightsAndScroll(scrollToCurrent = true)
            }
        }
    }

    private fun rebuildMatches(resetIndex: Boolean) {
        matches.clear()
        val q = activeSearchQuery
        if (q.isEmpty()) {
            currentMatchIndex = -1
            tvMatchCount.text = "0/0"
            return
        }

        val titleStr = etTitle.text.toString()
        var idx = titleStr.indexOf(q, ignoreCase = true)
        while (idx >= 0) {
            matches.add(MatchItem(true, idx, idx + q.length))
            idx = titleStr.indexOf(q, idx + q.length, ignoreCase = true)
        }

        val bodyStr = etBody.text.toString()
        idx = bodyStr.indexOf(q, ignoreCase = true)
        while (idx >= 0) {
            matches.add(MatchItem(false, idx, idx + q.length))
            idx = bodyStr.indexOf(q, idx + q.length, ignoreCase = true)
        }

        currentMatchIndex = when {
            matches.isEmpty() -> -1
            resetIndex || currentMatchIndex < 0 || currentMatchIndex >= matches.size -> 0
            else -> currentMatchIndex
        }
    }

    private fun clearHighlights() {
        val titleEditable = etTitle.text
        val bodyEditable = etBody.text
        appliedSpans.forEach { span ->
            titleEditable?.removeSpan(span)
            bodyEditable?.removeSpan(span)
        }
        appliedSpans.clear()
    }

    private fun renderHighlightsAndScroll(scrollToCurrent: Boolean) {
        clearHighlights()

        if (matches.isEmpty()) {
            tvMatchCount.text = "0/0"
            return
        }

        tvMatchCount.text = "${currentMatchIndex + 1}/${matches.size}"

        val normalBg = if (note.color.isLightText) 0x88000000.toInt() else 0xFFFFB300.toInt()
        val activeBg = if (note.color.isLightText) 0xDD000000.toInt() else 0xFFFB8C00.toInt()

        val titleEditable = etTitle.text
        val bodyEditable = etBody.text

        matches.forEachIndexed { index, item ->
            val bg = if (index == currentMatchIndex) activeBg else normalBg
            val span = BackgroundColorSpan(bg)
            val target = if (item.isTitle) titleEditable else bodyEditable
            if (target != null && item.end <= target.length) {
                target.setSpan(span, item.start, item.end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
                appliedSpans.add(span)
            }
        }

        if (scrollToCurrent && currentMatchIndex in matches.indices) {
            val current = matches[currentMatchIndex]
            if (current.isTitle) {
                scrollView.smoothScrollTo(0, 0)
            } else {
                val layout = etBody.layout
                if (layout != null) {
                    val line = layout.getLineForOffset(current.start.coerceAtMost(etBody.text.length))
                    val y = layout.getLineTop(line)
                    val margin = (40 * resources.displayMetrics.density).toInt()
                    scrollView.smoothScrollTo(0, (y - margin).coerceAtLeast(0))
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
