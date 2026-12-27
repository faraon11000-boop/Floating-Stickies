package com.example.floatingnotes

import android.content.*
import android.graphics.Color
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.InputType
import android.text.Spannable
import android.text.SpannableString
import android.text.TextWatcher
import android.text.style.BackgroundColorSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.cardview.widget.CardView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.GravityCompat
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.drawerlayout.widget.DrawerLayout
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class MainActivity : AppCompatActivity() {

    private lateinit var drawerLayout: DrawerLayout
    private lateinit var recyclerNotes: RecyclerView
    private lateinit var rvCategories: RecyclerView
    private lateinit var tvActiveCategoryBar: TextView
    private lateinit var searchBarWrapper: LinearLayout
    private lateinit var etSearch: EditText
    private lateinit var tvAccountStatus: TextView
    private lateinit var btnAccountAction: Button
    private lateinit var btnSyncNow: Button
    private lateinit var gridLayoutManager: GridLayoutManager
    private lateinit var adapter: NotesAdapter
    private lateinit var categoryAdapter: CategoriesAdapter

    private val allNotes = mutableListOf<Note>()
    private val visibleNotes = mutableListOf<Note>()
    private val categories = mutableListOf<String>()
    private var selectedCategory: String? = null
    private var searchQuery: String = ""
    private var isSingleColumn = false
    private var pendingExportNote: Note? = null

    private val exportAllLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val ok = BackupManager.writeTextToUri(this, uri, BackupManager.exportAllToJson(this))
            Toast.makeText(this, if (ok) "All notes exported!" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportSingleJsonLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        val note = pendingExportNote
        pendingExportNote = null
        if (uri != null && note != null) {
            val ok = BackupManager.writeTextToUri(this, uri, BackupManager.exportSingleNoteToJson(note))
            Toast.makeText(this, if (ok) "Note exported!" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    private val exportSingleTxtLauncher = registerForActivityResult(
        ActivityResultContracts.CreateDocument("text/plain")
    ) { uri ->
        val note = pendingExportNote
        pendingExportNote = null
        if (uri != null && note != null) {
            val ok = BackupManager.writeTextToUri(this, uri, BackupManager.exportSingleNoteToText(note))
            Toast.makeText(this, if (ok) "Note exported!" else "Export failed", Toast.LENGTH_SHORT).show()
        }
    }

    private val importLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val count = BackupManager.importFromUri(this, uri)
            if (count > 0) {
                reloadData()
                Toast.makeText(this, "Imported $count note(s)!", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "No valid notes found in file", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val updateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            reloadData()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.VANILLA_ICE_CREAM) {
            @Suppress("DEPRECATION")
            window.navigationBarColor = Color.parseColor("#F5F5F5")
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            window.isNavigationBarContrastEnforced = false
        }
        WindowCompat.getInsetsController(window, window.decorView).apply {
            isAppearanceLightNavigationBars = true
        }

        setContentView(R.layout.activity_main)

        val prefs = getSharedPreferences("floating_notes_prefs", Context.MODE_PRIVATE)
        isSingleColumn = prefs.getBoolean("is_single_column", false)

        drawerLayout = findViewById(R.id.drawerLayout)
        val headerWrapper = findViewById<LinearLayout>(R.id.headerWrapper)
        val drawerHeader = findViewById<LinearLayout>(R.id.drawerHeader)
        val drawerPanel = findViewById<LinearLayout>(R.id.drawerPanel)
        val btnMenu = findViewById<ImageButton>(R.
