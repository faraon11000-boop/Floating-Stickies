package com.example.floatingnotes

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.app.NotificationCompat

class FloatingNoteService : Service() {

    companion object {
        const val ACTION_NOTES_UPDATED = "com.example.floatingnotes.NOTES_UPDATED"
        const val ACTION_RETURN_TO_APP = "com.example.floatingnotes.RETURN_TO_APP"
        private const val CHANNEL_ID = "floating_notes_channel"
        private const val NOTIF_ID = 1001

        var isRunning: Boolean = false
        var lastLaunchTime: Long = 0L
    }

    private data class WindowEntry(
        val note: Note,
        val root: View,
        val edgeTab: View,
        val container: View,
        val etBody: EditText,
        val params: WindowManager.LayoutParams,
        var isDocked: Boolean = false
    )

    private lateinit var windowManager: WindowManager
    private val activeWindows = linkedMapOf<String, WindowEntry>()
    private var lastColor: NoteColor = NoteColor.YELLOW

    override fun onCreate() {
        super.onCreate()
        isRunning = true
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_RETURN_TO_APP) {
            collapseAllToAppGrid()
            return START_NOT_STICKY
        }

        startForegroundNotification()
        val noteId = intent?.getStringExtra("note_id")
        val colorName = intent?.getStringExtra("color")
        val titleExtra = intent?.getStringExtra("title") ?: ""
        val contentExtra = intent?.getStringExtra("content") ?: ""
        val categoryExtra = intent?.getStringExtra("category") ?: CategoryRepository.DEFAULT_CATEGORY
        val fallbackColor = runCatching { NoteColor.valueOf(colorName ?: "") }.getOrDefault(NoteColor.YELLOW)

        val note = if (noteId != null) {
            NoteRepository.getById(this, noteId) ?: Note(
                id = noteId,
                title = titleExtra,
                content = contentExtra,
                color = fallbackColor,
                category = categoryExtra
            )
        } else {
            Note(
                title = titleExtra,
                content = contentExtra,
                color = fallbackColor,
                category = categoryExtra
            )
        }

        try {
            addFloatingWindow(note)
        } catch (e: Exception) {
            Toast.makeText(this, "يرجى التأكد من تفعيل صلاحية الظهور فوق التطبيقات", Toast.LENGTH_LONG).show()
            if (activeWindows.isEmpty()) stopSelf()
        }
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun collapseAllToAppGrid() {
        activeWindows.values.forEach { entry ->
            entry.note.content = entry.etBody.text.toString()
            if (entry.note.content.isNotBlank() || entry.note.title.isNotBlank() || entry.isDocked) {
                NoteRepository.saveOrUpdate(this, entry.note)
            }
            runCatching { windowManager.removeView(entry.root) }
        }
        activeWindows.clear()
        sendBroadcast(Intent(ACTION_NOTES_UPDATED).setPackage(packageName))
        stopSelf()
    }

    private fun startForegroundNotification() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val channel = NotificationChannel(
                    CHANNEL_ID, "Floating Stickies", NotificationManager.IMPORTANCE_LOW
                )
                getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
            }
            val notification = NotificationCompat.Builder(this, CHANNEL_ID)
                .setContentTitle("Floating Stickies")
                .setContentText("النوتس العائمة نشطة")
                .setSmallIcon(android.R.drawable.ic_menu_edit)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
            } else {
                startForeground(NOTIF_ID, notification)
            }
        } catch (_: Exception) {
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addFloatingWindow(note: Note) {
        val existing = activeWindows[note.id]
        if (existing != null) {
            if (existing.edgeTab.visibility == View.VISIBLE) {
                existing.edgeTab.performClick()
            }
            runCatching {
                windowManager.removeView(existing.root)
                windowManager.addView(existing.root, existing.params)
            }
            return
        }

        lastColor = note.color

        val themedContext = ContextThemeWrapper(
            this,
            com.google.android.material.R.style.Theme_Material3_Light_NoActionBar
        )
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val minW = (130 * density).toInt()
        val minH = (120 * density).toInt()
        val maxW = (screenWidth * 0.95f).toInt()
        val maxH = (resources.displayMetrics.heightPixels * 0.80f).toInt()

        val root = LayoutInflater.from(themedContext).inflate(R.layout.layout_floating_note, null)
        val container = root.findViewById<RelativeLayout>(R.id.floatingContainer)
        val header = root.findViewById<LinearLayout>(R.id.floatingHeader)
        val edgeTab = root.findViewById<LinearLayout>(R.id.edgeDockTab)
        val tvTitle = root.findViewById<TextView>(R.id.tvFloatingTitle)
        val etBody = root.findViewById<EditText>(R.id.etFloatingBody)
        val btnAdd = root.findViewById<ImageButton>(R.id.btnFloatingAdd)
        val btnCopyPaste = root.findViewById<ImageButton>(R.id.btnFloatingCopyPaste)
        val btnClose = root.findViewById<ImageButton>(R.id.btnFloatingClose)
        val resizeBR = root.findViewById<View>(R.id.resizeBottomRight)

        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()
        container.setBackgroundColor(note.color.bodyColor())
        header.setBackgroundColor(note.color.headerColor())
        edgeTab.setBackgroundColor(note.color.headerColor())
        tvTitle.setTextColor(0xFFFFFFFF.toInt())
        etBody.setTextColor(textColor)
        etBody.setHintTextColor(textColor and 0x80FFFFFF.toInt())

        tvTitle.text = note.title
        etBody.setText(note.content)

        val offset = ((activeWindows.size % 6) * 24 * density).toInt()
        var savedWidth = (180 * density).toInt()
        var savedHeight = (165 * density).toInt()

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val params = WindowManager.LayoutParams(
            savedWidth,
            savedHeight,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (45 * density).toInt() + offset
            y = (130 * density).toInt() + offset
        }

        val entry = WindowEntry(note, root, edgeTab, container, etBody, params)

        etBody.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                activeWindows.values.forEach { other ->
                    if (other.root !== root &&
                        (other.params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE) == 0
                    ) {
                        other.params.flags = other.params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        runCatching { windowManager.updateViewLayout(other.root, other.params) }
                    }
                }
                params.flags = (params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()) or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                windowManager.updateViewLayout(root, params)
                v.requestFocus()
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.showSoftInput(v, InputMethodManager.SHOW_IMPLICIT)
            }
            false
        }

        root.setOnTouchListener { _, event ->
            if (event.action == MotionEvent.ACTION_OUTSIDE) {
                params.flags = params.flags or WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                runCatching { windowManager.updateViewLayout(root, params) }
            }
            false
        }

        var isDockedRight = false
        var initX = 0; var initY = 0
        var touchX = 0f; var touchY = 0f

        header.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x; initY = params.y
                    touchX = event.rawX; touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).toInt()
                    params.y = (initY + (event.rawY - touchY).toInt()).coerceAtLeast(0)
                    windowManager.updateViewLayout(root, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val edgeThreshold = (18 * density).toInt()
                    when {
                        params.x <= edgeThreshold -> {
                            isDockedRight = false
                            entry.isDocked = true
                            val dockedCount = activeWindows.values.count { it !== entry && it.isDocked }
                            savedWidth = params.width; savedHeight = params.height
                            container.visibility = View.GONE
                            edgeTab.visibility = View.VISIBLE
                            params.width = WindowManager.LayoutParams.WRAP_CONTENT
                            params.height = WindowManager.LayoutParams.WRAP_CONTENT
                            params.x = 0
                            params.y = (100 * density).toInt() + dockedCount * (84 * density).toInt()
                            windowManager.updateViewLayout(root, params)
                        }
                        params.x + params.width >= screenWidth - edgeThreshold -> {
                            isDockedRight = true
                            entry.isDocked = true
                            val dockedCount = activeWindows.values.count { it !== entry && it.isDocked }
                            savedWidth = params.width; savedHeight = params.height
                            container.visibility = View.GONE
                            edgeTab.visibility = View.VISIBLE
                            params.width = WindowManager.LayoutParams.WRAP_CONTENT
                            params.height = WindowManager.LayoutParams.WRAP_CONTENT
                            params.x = screenWidth - (34 * density).toInt()
                            params.y = (100 * density).toInt() + dockedCount * (84 * density).toInt()
                            windowManager.updateViewLayout(root, params)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        edgeTab.setOnClickListener {
            entry.isDocked = false
            edgeTab.visibility = View.GONE
            container.visibility = View.VISIBLE
            val clp = container.layoutParams
            clp.width = savedWidth
            clp.height = savedHeight
            container.layoutParams = clp
            params.width = savedWidth
            params.height = savedHeight
            params.x = if (isDockedRight) screenWidth - savedWidth - (8 * density).toInt()
            else (8 * density).toInt()
            windowManager.updateViewLayout(root, params)
        }

        var rInitW = 0; var rInitH = 0; var rTouchX = 0f; var rTouchY = 0f
        resizeBR.setOnTouchListener { v, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    v.parent?.requestDisallowInterceptTouchEvent(true)
                    rInitW = params.width; rInitH = params.height
                    rTouchX = event.rawX; rTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val newW = (rInitW + (event.rawX - rTouchX).toInt()).coerceIn(minW, maxW)
                    val newH = (rInitH + (event.rawY - rTouchY).toInt()).coerceIn(minH, maxH)
                    params.width = newW
                    params.height = newH
                    val clp = container.layoutParams
                    clp.width = newW
                    clp.height = newH
                    container.layoutParams = clp
                    savedWidth = newW
                    savedHeight = newH
                    windowManager.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }

        btnAdd.setOnClickListener {
            val nextColor = lastColor.nextColor()
            addFloatingWindow(Note(color = nextColor, category = note.category))
        }

        btnCopyPaste.setOnClickListener { anchor ->
            val popup = PopupMenu(themedContext, anchor)
            popup.menu.add(0, 1, 0, "Copy")
            popup.menu.add(0, 2, 1, "Paste")
            popup.setOnMenuItemClickListener { item ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as ClipboardManager
                when (item.itemId) {
                    1 -> {
                        val txt = etBody.text.toString()
                        if (txt.isNotEmpty()) {
                            clipboard.setPrimaryClip(ClipData.newPlainText("Note", txt))
                            Toast.makeText(this, "تم النسخ", Toast.LENGTH_SHORT).show()
                        }
                    }
                    2 -> {
                        val clip = clipboard.primaryClip
                        if (clip != null && clip.itemCount > 0) {
                            val pasted = clip.getItemAt(0).coerceToText(this).toString()
                            val start = etBody.selectionStart.coerceAtLeast(0)
                            etBody.text.insert(start, pasted)
                        }
                    }
                }
                true
            }
            popup.show()
        }

        btnClose.setOnClickListener {
            runCatching {
                val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
                imm.hideSoftInputFromWindow(etBody.windowToken, 0)
            }
            note.content = etBody.text.toString()
            if (note.content.isNotBlank() || note.title.isNotBlank()) {
                NoteRepository.saveOrUpdate(this, note)
            } else {
                NoteRepository.delete(this, note.id)
            }
            sendBroadcast(Intent(ACTION_NOTES_UPDATED).setPackage(packageName))
            runCatching { windowManager.removeView(root) }
            activeWindows.remove(note.id)
            if (activeWindows.isEmpty()) stopSelf()
        }

        windowManager.addView(root, params)
        activeWindows[note.id] = entry
    }

    override fun onDestroy() {
        isRunning = false
        activeWindows.values.forEach { runCatching { windowManager.removeView(it.root) } }
        activeWindows.clear()
        super.onDestroy()
    }
}
