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
        val btnMenu = findViewById<ImageButton>(R.id.btnMenu)
        val btnSearch = findViewById<ImageButton>(R.id.btnSearch)
        val btnToggleLayout = findViewById<ImageButton>(R.id.btnToggleLayout)
        val btnClearSearch = findViewById<ImageButton>(R.id.btnClearSearch)
        val btnNewCategory = findViewById<Button>(R.id.btnNewCategory)
        val btnExportAll = findViewById<Button>(R.id.btnExportAll)
        val btnImportNotes = findViewById<Button>(R.id.btnImportNotes)
        val fabAdd = findViewById<FloatingActionButton>(R.id.fabAdd)
        searchBarWrapper = findViewById(R.id.searchBarWrapper)
        etSearch = findViewById(R.id.etSearch)
        tvActiveCategoryBar = findViewById(R.id.tvActiveCategoryBar)
        tvAccountStatus = findViewById(R.id.tvAccountStatus)
        btnAccountAction = findViewById(R.id.btnAccountAction)
        btnSyncNow = findViewById(R.id.btnSyncNow)

        recyclerNotes = findViewById(R.id.recyclerNotes)
        gridLayoutManager = GridLayoutManager(this, if (isSingleColumn) 1 else 2)
        recyclerNotes.layoutManager = gridLayoutManager

        rvCategories = findViewById(R.id.rvCategories)
        rvCategories.layoutManager = LinearLayoutManager(this)

        val density = resources.displayMetrics.density
        val baseFabMargin = (20 * density).toInt()

        ViewCompat.setOnApplyWindowInsetsListener(drawerLayout) { _, windowInsets ->
            val insets = windowInsets.getInsets(
                WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout()
            )
            headerWrapper.setPadding(0, insets.top, 0, 0)
            drawerHeader.setPadding(
                (16 * density).toInt(),
                insets.top + (12 * density).toInt(),
                (16 * density).toInt(),
                (14 * density).toInt()
            )
            drawerPanel.setPadding(0, 0, 0, insets.bottom)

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
            notes = visibleNotes,
            isSingleColumnProvider = { isSingleColumn },
            searchQueryProvider = { searchQuery },
            onOpenFullScreen = { note ->
                startActivity(
                    Intent(this, NoteEditorActivity::class.java)
                        .putExtra("note_id", note.id)
                        .putExtra("search_query", searchQuery)
                )
            },
            onFloatNote = { note -> launchFloatingNote(note) },
            onDeleteNote = { note ->
                NoteRepository.delete(this, note.id)
                reloadData()
            },
            onChangeCategory = { note -> showMoveCategoryDialog(note) },
            onLongPressNote = { note -> showNoteOptionsDialog(note) }
        )
        recyclerNotes.adapter = adapter

        categoryAdapter = CategoriesAdapter(
            onSelect = { categoryOrNull ->
                selectedCategory = categoryOrNull
                drawerLayout.closeDrawer(GravityCompat.START)
                applyFilterAndRefresh()
            },
            onDelete = { categoryName ->
                AlertDialog.Builder(this)
                    .setTitle("Delete Category")
                    .setMessage("Delete \"$categoryName\"? Notes inside will move to General.")
                    .setPositiveButton("Delete") { _, _ ->
                        if (selectedCategory == categoryName) selectedCategory = null
                        CategoryRepository.delete(this, categoryName)
                        reloadData()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            }
        )
        rvCategories.adapter = categoryAdapter

        btnMenu.setOnClickListener {
            updateAccountUi()
            drawerLayout.openDrawer(GravityCompat.START)
        }

        btnSearch.setOnClickListener {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            if (searchBarWrapper.visibility == View.GONE) {
                searchBarWrapper.visibility = View.VISIBLE
                etSearch.requestFocus()
                imm.showSoftInput(etSearch, InputMethodManager.SHOW_IMPLICIT)
            } else {
                etSearch.setText("")
                searchQuery = ""
                searchBarWrapper.visibility = View.GONE
                imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
                applyFilterAndRefresh()
            }
        }

        btnClearSearch.setOnClickListener {
            if (etSearch.text.isNotEmpty()) {
                etSearch.setText("")
            } else {
                searchBarWrapper.visibility = View.GONE
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(etSearch.windowToken, 0)
            }
        }

        etSearch.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {
                searchQuery = s?.toString()?.trim() ?: ""
                applyFilterAndRefresh()
            }
            override fun afterTextChanged(s: Editable?) {}
        })

        btnToggleLayout.setOnClickListener {
            isSingleColumn = !isSingleColumn
            prefs.edit().putBoolean("is_single_column", isSingleColumn).apply()
            gridLayoutManager.spanCount = if (isSingleColumn) 1 else 2
            adapter.notifyDataSetChanged()
        }

        btnNewCategory.setOnClickListener {
            showCreateCategoryDialog()
        }

        btnExportAll.setOnClickListener {
            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
            exportAllLauncher.launch("FloatingStickies_Backup_$stamp.json")
        }

        btnImportNotes.setOnClickListener {
            importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
        }

        btnAccountAction.setOnClickListener {
            if (CloudSyncManager.isSignedIn()) {
                AlertDialog.Builder(this)
                    .setTitle("Sign Out")
                    .setMessage("Signed in as ${CloudSyncManager.currentEmail()}.\nSign out?")
                    .setPositiveButton("Sign Out") { _, _ ->
                        CloudSyncManager.signOut()
                        updateAccountUi()
                        Toast.makeText(this, "Signed out", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Cancel", null)
                    .show()
            } else {
                showAuthDialog()
            }
        }

        btnSyncNow.setOnClickListener {
            Toast.makeText(this, "Syncing...", Toast.LENGTH_SHORT).show()
            CloudSyncManager.mergeLocalAndCloud(this) { ok, err ->
                runOnUiThread {
                    if (ok) {
                        reloadData()
                        Toast.makeText(this, "Synced successfully", Toast.LENGTH_SHORT).show()
                    } else {
                        Toast.makeText(this, err ?: "Sync failed", Toast.LENGTH_LONG).show()
                    }
                }
            }
        }

        fabAdd.setOnClickListener {
            val nextColor = allNotes.firstOrNull()?.color?.nextColor() ?: NoteColor.YELLOW
            val targetCategory = selectedCategory ?: CategoryRepository.DEFAULT_CATEGORY
            val newNote = Note(color = nextColor, category = targetCategory)
            launchFloatingNote(newNote)
        }

        updateAccountUi()
    }

    override fun onResume() {
        super.onResume()
        val filter = IntentFilter(FloatingNoteService.ACTION_NOTES_UPDATED)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(updateReceiver, filter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(updateReceiver, filter)
        }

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
        reloadData()
        updateAccountUi()

        if (CloudSyncManager.isSignedIn()) {
            CloudSyncManager.pullFromCloud(this) { ok ->
                if (ok) runOnUiThread { reloadData() }
            }
        }
    }

    override fun onPause() {
        super.onPause()
        unregisterReceiver(updateReceiver)
    }

    private fun updateAccountUi() {
        val email = CloudSyncManager.currentEmail()
        if (email != null) {
            tvAccountStatus.text = "Synced: $email"
            btnAccountAction.text = "Sign Out"
            btnSyncNow.visibility = View.VISIBLE
        } else {
            tvAccountStatus.text = "Not signed in"
            btnAccountAction.text = "Sign In / Sync"
            btnSyncNow.visibility = View.GONE
        }
    }

    private fun showAuthDialog() {
        val density = resources.displayMetrics.density
        val pad = (20 * density).toInt()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, (12 * density).toInt(), pad, 0)
        }

        val tilEmail = TextInputLayout(this).apply {
            hint = "Email (e.g. name@gmail.com)"
        }
        val etEmail = TextInputEditText(tilEmail.context).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS
            isSingleLine = true
        }
        tilEmail.addView(etEmail)

        val tilPassword = TextInputLayout(this).apply {
            hint = "Password (min 6 characters)"
            endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            setPadding(0, (10 * density).toInt(), 0, 0)
        }
        val etPassword = TextInputEditText(tilPassword.context).apply {
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
        }
        tilPassword.addView(etPassword)

        container.addView(tilEmail)
        container.addView(tilPassword)

        AlertDialog.Builder(this)
            .setTitle("Email Cloud Sync")
            .setMessage("Sign in with your Gmail or create a new account to sync and restore notes anytime.")
            .setView(container)
            .setPositiveButton("Sign In") { _, _ ->
                val email = etEmail.text?.toString()?.trim() ?: ""
                val pass = etPassword.text?.toString() ?: ""
                if (email.isEmpty() || pass.length < 6) {
                    Toast.makeText(this, "Enter valid email & password (6+ chars)", Toast.LENGTH_LONG).show()
                    return@setPositiveButton
                }
                Toast.makeText(this, "Signing in...", Toast.LENGTH_SHORT).show()
                CloudSyncManager.signIn(this, email, pass) { ok, err ->
                    runOnUiThread {
                        if (ok) {
                            updateAccountUi()
                            reloadData()
                            Toast.makeText(this, "Signed in & synced!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, err ?: "Sign in failed", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNeutralButton("Create Account") { _, _ ->
                val email = etEmail.text?.toString()?.trim() ?: ""
                val pass = etPassword.text?.toString() ?: ""
                if (email.isEmpty() || pass.length < 6) {
                    Toast.makeText(this, "Enter valid email & password (6+ chars)", Toast.LENGTH_LONG).show()
                    return@setNeutralButton
                }
                Toast.makeText(this, "Creating account...", Toast.LENGTH_SHORT).show()
                CloudSyncManager.signUp(this, email, pass) { ok, err ->
                    runOnUiThread {
                        if (ok) {
                            updateAccountUi()
                            reloadData()
                            Toast.makeText(this, "Account created & synced!", Toast.LENGTH_SHORT).show()
                        } else {
                            Toast.makeText(this, err ?: "Failed to create account", Toast.LENGTH_LONG).show()
                        }
                    }
                }
            }
            .setNegativeButton("Forgot?") { _, _ ->
                val email = etEmail.text?.toString()?.trim() ?: ""
                if (email.isEmpty()) {
                    Toast.makeText(this, "Enter your email first", Toast.LENGTH_SHORT).show()
                } else {
                    CloudSyncManager.resetPassword(email) { ok, err ->
                        runOnUiThread {
                            Toast.makeText(
                                this,
                                if (ok) "Reset link sent to $email" else (err ?: "Error"),
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    }
                }
            }
            .show()
    }

    private fun showNoteOptionsDialog(note: Note) {
        val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
        val baseName = note.title.ifBlank { "Note_$stamp" }.replace(Regex("[\\\\/:*?\"<>|]"), "_")
        val options = arrayOf(
            "Move to Category",
            "Export Note (.json)",
            "Export Note (.txt)",
            "Share Text"
        )
        AlertDialog.Builder(this)
            .setTitle(note.title.ifBlank { "Note Options" })
            .setItems(options) { _, which ->
                when (which) {
                    0 -> showMoveCategoryDialog(note)
                    1 -> {
                        pendingExportNote = note
                        exportSingleJsonLauncher.launch("$baseName.json")
                    }
                    2 -> {
                        pendingExportNote = note
                        exportSingleTxtLauncher.launch("$baseName.txt")
                    }
                    3 -> {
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

    private fun reloadData() {
        allNotes.clear()
        allNotes.addAll(NoteRepository.getAll(this))
        categories.clear()
        categories.addAll(CategoryRepository.getAll(this))
        applyFilterAndRefresh()
    }

    private fun applyFilterAndRefresh() {
        visibleNotes.clear()
        val byCategory = if (selectedCategory == null) {
            allNotes
        } else {
            allNotes.filter { it.category == selectedCategory }
        }

        if (searchQuery.isBlank()) {
            visibleNotes.addAll(byCategory)
        } else {
            visibleNotes.addAll(
                byCategory.filter {
                    it.title.contains(searchQuery, ignoreCase = true) ||
                        it.content.contains(searchQuery, ignoreCase = true)
                }
            )
        }

        if (selectedCategory == null) {
            tvActiveCategoryBar.visibility = View.GONE
        } else {
            tvActiveCategoryBar.text = "Category: $selectedCategory"
            tvActiveCategoryBar.visibility = View.VISIBLE
        }

        adapter.notifyDataSetChanged()
        categoryAdapter.submit(categories, allNotes, selectedCategory)
    }

    private fun showCreateCategoryDialog(onCreated: ((String) -> Unit)? = null) {
        val input = EditText(this).apply {
            hint = "Category name..."
            setPadding(48, 32, 48, 24)
        }
        AlertDialog.Builder(this)
            .setTitle("New Category")
            .setView(input)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim()
                if (CategoryRepository.add(this, name)) {
                    reloadData()
                    onCreated?.invoke(name)
                } else {
                    Toast.makeText(this, "Enter a unique category name", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun showMoveCategoryDialog(note: Note) {
        val cats = CategoryRepository.getAll(this)
        val items = cats.toTypedArray()
        val checked = cats.indexOf(note.category).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("Select Category")
            .setSingleChoiceItems(items, checked) { dialog, which ->
                note.category = cats[which]
                NoteRepository.saveOrUpdate(this, note)
                reloadData()
                dialog.dismiss()
            }
            .setNeutralButton("+ New Category") { _, _ ->
                showCreateCategoryDialog { createdName ->
                    note.category = createdName
                    NoteRepository.saveOrUpdate(this, note)
                    reloadData()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    fun launchFloatingNote(note: Note) {
        if (!Settings.canDrawOverlays(this)) {
            Toast.makeText(this, "يرجى تفعيل صلاحية الظهور فوق التطبيقات الأخرى", Toast.LENGTH_LONG).show()
            startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
            return
        }
        try {
            FloatingNoteService.lastLaunchTime = System.currentTimeMillis()
            val serviceIntent = Intent(this, FloatingNoteService::class.java).apply {
                putExtra("note_id", note.id)
                putExtra("color", note.color.name)
                putExtra("title", note.title)
                putExtra("content", note.content)
                putExtra("category", note.category)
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
    private val isSingleColumnProvider: () -> Boolean,
    private val searchQueryProvider: () -> String,
    private val onOpenFullScreen: (Note) -> Unit,
    private val onFloatNote: (Note) -> Unit,
    private val onDeleteNote: (Note) -> Unit,
    private val onChangeCategory: (Note) -> Unit,
    private val onLongPressNote: (Note) -> Unit
) : RecyclerView.Adapter<NotesAdapter.NoteVH>() {

    class NoteVH(view: View) : RecyclerView.ViewHolder(view) {
        val cardNote: CardView = view.findViewById(R.id.cardNote)
        val bodyContainer: LinearLayout = view.findViewById(R.id.noteBodyContainer)
        val header: LinearLayout = view.findViewById(R.id.noteHeader)
        val title: TextView = view.findViewById(R.id.tvCardTitle)
        val content: TextView = view.findViewById(R.id.tvCardContent)
        val category: TextView = view.findViewById(R.id.tvCardCategory)
        val btnDelete: ImageButton = view.findViewById(R.id.btnDeleteCard)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): NoteVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_note, parent, false)
        return NoteVH(v)
    }

    override fun getItemCount(): Int = notes.size

    override fun onBindViewHolder(holder: NoteVH, position: Int) {
        val note = notes[position]
        val density = holder.itemView.resources.displayMetrics.density
        val lp = holder.cardNote.layoutParams
        lp.height = ((if (isSingleColumnProvider()) 125 else 180) * density).toInt()
        holder.cardNote.layoutParams = lp

        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()
        holder.bodyContainer.setBackgroundColor(note.color.bodyColor())
        holder.header.setBackgroundColor(note.color.headerColor())
        holder.title.setTextColor(textColor)
        holder.content.setTextColor(textColor)
        holder.category.setTextColor(textColor)

        val q = searchQueryProvider().trim()
        val hlColor = if (note.color.isLightText) 0x88000000.toInt() else 0xFFFFB300.toInt()

        holder.title.text = highlightText(note.title, q, hlColor)
        holder.content.text = highlightText(note.content, q, hlColor)
        holder.category.text = note.category

        holder.header.setOnClickListener { onFloatNote(note) }
        holder.content.setOnClickListener { onOpenFullScreen(note) }
        holder.content.setOnLongClickListener { onLongPressNote(note); true }
        holder.category.setOnClickListener { onChangeCategory(note) }
        holder.btnDelete.setOnClickListener { onDeleteNote(note) }
    }

    private fun highlightText(text: String, query: String, color: Int): CharSequence {
        if (query.isEmpty() || text.isEmpty()) return text
        val spannable = SpannableString(text)
        var idx = text.indexOf(query, ignoreCase = true)
        while (idx >= 0) {
            spannable.setSpan(
                BackgroundColorSpan(color),
                idx,
                idx + query.length,
                Spannable.SPAN_EXCLUSIVE_EXCLUSIVE
            )
            idx = text.indexOf(query, idx + query.length, ignoreCase = true)
        }
        return spannable
    }
}

class CategoriesAdapter(
    private val onSelect: (String?) -> Unit,
    private val onDelete: (String) -> Unit
) : RecyclerView.Adapter<CategoriesAdapter.CatVH>() {

    private data class Row(val name: String, val filterValue: String?, val count: Int, val deletable: Boolean)

    private val rows = mutableListOf<Row>()
    private var selected: String? = null

    fun submit(categories: List<String>, notes: List<Note>, selectedCategory: String?) {
        selected = selectedCategory
        rows.clear()
        rows.add(Row("All Notes", null, notes.size, false))
        categories.forEach { cat ->
            rows.add(Row(cat, cat, notes.count { it.category == cat }, cat != CategoryRepository.DEFAULT_CATEGORY))
        }
        notifyDataSetChanged()
    }

    class CatVH(view: View) : RecyclerView.ViewHolder(view) {
        val rowLayout: LinearLayout = view.findViewById(R.id.categoryRow)
        val tvName: TextView = view.findViewById(R.id.tvCategoryName)
        val tvCount: TextView = view.findViewById(R.id.tvCategoryCount)
        val btnDelete: ImageButton = view.findViewById(R.id.btnDeleteCategory)
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): CatVH {
        val v = LayoutInflater.from(parent.context).inflate(R.layout.item_category, parent, false)
        return CatVH(v)
    }

    override fun getItemCount(): Int = rows.size

    override fun onBindViewHolder(holder: CatVH, position: Int) {
        val item = rows[position]
        val isSelected = item.filterValue == selected
        holder.rowLayout.setBackgroundColor(if (isSelected) 0xFFFFF59D.toInt() else Color.TRANSPARENT)
        holder.tvName.text = item.name
        holder.tvName.setTextColor(if (isSelected) 0xFF283593.toInt() else 0xFF212121.toInt())
        holder.tvCount.text = "(${item.count})"
        holder.btnDelete.visibility = if (item.deletable) View.VISIBLE else View.GONE

        holder.rowLayout.setOnClickListener { onSelect(item.filterValue) }
        holder.btnDelete.setOnClickListener { onDelete(item.name) }
    }
}
