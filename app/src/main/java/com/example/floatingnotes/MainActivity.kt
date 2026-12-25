package com.example.floatingnotes

import android.content.*
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.appbar.MaterialToolbar
import com.google.android.material.floatingactionbutton.FloatingActionButton

class MainActivity : AppCompatActivity() {

    private lateinit var recyclerNotes: RecyclerView
    private lateinit var adapter: NotesAdapter
    private val notes = mutableListOf<Note>()

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reloadNotes()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        setContentView(R.layout.activity_main)

        val toolbar = findViewById<MaterialToolbar>(R.id.toolbar)
        toolbar.setTitleTextColor(Color.parseColor("#283593"))

        val mainRoot = findViewById<View>(R.id.mainRoot)
        val headerWrapper = findViewById<LinearLayout>(R.id.headerWrapper)
        val fabAdd = findViewById<FloatingActionButton>(R.id.fabAdd)
        recyclerNotes = findViewById(R.id.recyclerNotes)
        recyclerNotes.layoutManager = GridLayoutManager(this, 2)

        val density = resources.displayMetrics.density
        val baseFabMargin = (20 * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(mainRoot) { _, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            headerWrapper.setPadding(0, insets.top, 0, 0)
            recyclerNotes.setPadding(
                (8 * density).toInt(),
                (8 * density).toInt(),
                (8 * density).toInt(),
                insets.bottom + (88 * density).toInt()
            )
            val lp = fabAdd.layoutParams as CoordinatorLayout.LayoutParams
            lp.bottomMargin = baseFabMargin + insets.bottom
            fabAdd.layoutParams = lp
            windowInsets
        }

        adapter = NotesAdapter(
            notes = notes,
            onOpenFullScreen = { note ->
                startActivity(Intent(this, NoteEditorActivity::class.java).putExtra("note_id", note.id))
            },
            onFloatNote = { note -> launchFloatingNote(note) },
            onDeleteNote = { note ->
                NoteRepository.delete(this, note.id)
                reloadNotes()
            }
        )
        recyclerNotes.adapter = adapter

        fabAdd.setOnClickListener {
            val nextColor = notes.firstOrNull()?.color?.nextColor() ?: NoteColor.YELLOW
            val newNote = Note(color = nextColor)
            launchFloatingNote(newNote)
        }
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(FloatingNoteService.ACTION_NOTES_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updateReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(updateReceiver, filter)
        }

        // عند العودة لشاشة البرنامج: إخراج النوتس الملتصقة/العائمة وترتيبها داخل شبكة التطبيق
        if (FloatingNoteService.isRunning &&
            System.currentTimeMillis() - FloatingNoteService.lastLaunchTime > 1500L
        ) {
            runCatching {
                startService(
                    Intent(this, FloatingNoteService::class.java)
                        .setAction(FloatingNoteService.ACTION_RETURN_TO_APP)
                )
            }
        }
        reloadNotes()
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(updateReceiver)
    }

    private fun reloadNotes() {
        notes.clear()
        notes.addAll(NoteRepository.getAll(this))
        adapter.notifyDataSetChanged()
    }

    fun launchFloatingNote(note: Note) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "يرجى تفعيل صلاحية الظهور فوق التطبيقات الأخرى", Toast.LENGTH_LONG).show()
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
            return
        }
        try {
            FloatingNoteService.lastLaunchTime = System.currentTimeMillis()
            val serviceIntent = Intent(this, FloatingNoteService::class.java).apply {
                putExtra("note_id", note.id)
                putExtra("color", note.color.name)
                putExtra("title", note.title)
                putExtra("content", note.content)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
            val homeIntent = Intent(Intent.ACTION_MAIN).apply {
                addCategory(Intent.CATEGORY_HOME)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK
            }
            startActivity(homeIntent)
        } catch (e: Exception) {
            Toast.makeText(this, "تعذر فتح النوت العائمة: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}

class NotesAdapter(
    private val notes: List<Note>,
    private val onOpenFullScreen: (Note) -> Unit,
    private val onFloatNote: (Note) -> Unit,
    private val onDeleteNote: (Note) -> Unit
) : RecyclerView.Adapter<NotesAdapter.NoteVH>() {

    class NoteVH(view: View) : RecyclerView.ViewHolder(view) {
        val bodyContainer: LinearLayout = view.findViewById(R.id.noteBodyContainer)
        val header: LinearLayout = view.findViewById(R.id.noteHeader)
        val title: TextView = view.findViewById(R.id.tvCardTitle)
        val content: TextView = view.findViewById(R.id.tvCardContent)
        val btnDelete: ImageButton = view.findViewById(R.id.btnDeleteCard)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_note, parent, false)
        return NoteVH(v)
    }

    override fun getItemCount(): Int = notes.size

    override fun onBindViewHolder(holder: NoteVH, position: Int) {
        val note = notes[position]
        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()

        holder.bodyContainer.setBackgroundColor(note.color.bodyColor())
        holder.header.setBackgroundColor(note.color.headerColor())
        holder.title.setTextColor(textColor)
        holder.content.setTextColor(textColor)

        holder.title.text = note.title
        holder.content.text = note.content

        holder.header.setOnClickListener { onFloatNote(note) }
        holder.content.setOnClickListener { onOpenFullScreen(note) }
        holder.btnDelete.setOnClickListener { onDeleteNote(note) }
    }
}
