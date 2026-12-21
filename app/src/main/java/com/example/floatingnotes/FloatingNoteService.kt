package com.example.floatingnotes

import android.annotation.SuppressLint
import android.app.*
import android.content.*
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.*
import android.view.inputmethod.InputMethodManager
import android.widget.*
import androidx.core.app.NotificationCompat
import kotlin.math.abs

class FloatingNoteService : Service() {

    companion object {
        const val ACTION_NOTES_UPDATED = "com.example.floatingnotes.NOTES_UPDATED"
        private const val CHANNEL_ID = "floating_notes_channel"
        private const val NOTIF_ID = 1001
    }

    private lateinit var windowManager: WindowManager
    private val activeWindows = mutableListOf<View>()

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        startForegroundNotification()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val noteId = intent?.getStringExtra("note_id")
        val colorName = intent?.getStringExtra("color")
        val note = if (noteId != null) {
            NoteRepository.getById(this, noteId) ?: Note(id = noteId)
        } else {
            val c = runCatching { NoteColor.valueOf(colorName ?: "") }.getOrDefault(NoteColor.YELLOW)
            Note(color = c)
        }
        addFloatingWindow(note)
        return START_NOT_STICKY
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun startForegroundNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID, "Floating Notes", NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setContentTitle("Floating Notes")
            .setContentText("النوتس العائمة نشطة")
            .setSmallIcon(android.R.drawable.ic_menu_edit)
            .build()
        startForeground(NOTIF_ID, notification)
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun addFloatingWindow(note: Note) {
        val density = resources.displayMetrics.density
        val screenWidth = resources.displayMetrics.widthPixels
        val minW = (160 * density).toInt()
        val minH = (140 * density).toInt()
        val maxW = (screenWidth * 0.92f).toInt()
        val maxH = (resources.displayMetrics.heightPixels * 0.75f).toInt()

        val root = LayoutInflater.from(this).inflate(R.layout.layout_floating_note, null)
        val container = root.findViewById<RelativeLayout>(R.id.floatingContainer)
        val header = root.findViewById<LinearLayout>(R.id.floatingHeader)
        val edgeTab = root.findViewById<LinearLayout>(R.id.edgeDockTab)
        val tvTitle = root.findViewById<TextView>(R.id.tvFloatingTitle)
        val etBody = root.findViewById<EditText>(R.id.etFloatingBody)
        val btnAdd = root.findViewById<ImageButton>(R.id.btnFloatingAdd)
        val btnCopyPaste = root.findViewById<ImageButton>(R.id.btnFloatingCopyPaste)
        val btnClose = root.findViewById<ImageButton>(R.id.btnFloatingClose)
        val resizeBL = root.findViewById<View>(R.id.resizeBottomLeft)
        val resizeBR = root.findViewById<View>(R.id.resizeBottomRight)

        // تطبيق الألوان
        val textColor = if (note.color.isLightText) 0xFFFFFFFF.toInt() else 0xFF212121.toInt()
        container.setBackgroundColor(note.color.bodyColor())
        header.setBackgroundColor(note.color.headerColor())
        edgeTab.setBackgroundColor(note.color.headerColor())
        tvTitle.setTextColor(textColor)
        etBody.setTextColor(textColor)
        etBody.setHintTextColor(textColor and 0x80FFFFFF.toInt())
        btnAdd.setColorFilter(textColor)
        btnCopyPaste.setColorFilter(textColor)
        btnClose.setColorFilter(textColor)

        tvTitle.text = note.title.ifBlank { "ملاحظة" }
        etBody.setText(note.content)

        val offset = (activeWindows.size * 24 * density).toInt()
        var savedWidth = (240 * density).toInt()
        var savedHeight = (220 * density).toInt()

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        // استخدام TOP | LEFT دائماً لضمان ثبات الإحداثيات في الأجهزة العربية
        val params = WindowManager.LayoutParams(
            savedWidth,
            savedHeight,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_WATCH_OUTSIDE_TOUCH,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.LEFT
            x = (40 * density).toInt() + offset
            y = (120 * density).toInt() + offset
        }

        // تفعيل الكيبورد عند لمس حقل الكتابة وإلغاء التركيز عند اللمس خارجه
        etBody.setOnTouchListener { v, event ->
            if (event.action == MotionEvent.ACTION_DOWN) {
                params.flags = params.flags and WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE.inv()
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
                windowManager.updateViewLayout(root, params)
            }
            false
        }

        // 1) سحب الشريط العلوي + الالتصاق بحافة الشاشة كقطعة صغيرة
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
                            savedWidth = params.width; savedHeight = params.height
                            container.visibility = View.GONE
                            edgeTab.visibility = View.VISIBLE
                            params.width = WindowManager.LayoutParams.WRAP_CONTENT
                            params.height = WindowManager.LayoutParams.WRAP_CONTENT
                            params.x = 0
                            windowManager.updateViewLayout(root, params)
                        }
                        params.x + params.width >= screenWidth - edgeThreshold -> {
                            isDockedRight = true
                            savedWidth = params.width; savedHeight = params.height
                            container.visibility = View.GONE
                            edgeTab.visibility = View.VISIBLE
                            params.width = WindowManager.LayoutParams.WRAP_CONTENT
                            params.height = WindowManager.LayoutParams.WRAP_CONTENT
                            params.x = screenWidth - (34 * density).toInt()
                            windowManager.updateViewLayout(root, params)
                        }
                    }
                    true
                }
                else -> false
            }
        }

        // الضغط على القطعة الصغيرة يعيد فتح النوت
        edgeTab.setOnClickListener {
            edgeTab.visibility = View.GONE
            container.visibility = View.VISIBLE
            params.width = savedWidth
            params.height = savedHeight
            params.x = if (isDockedRight) screenWidth - savedWidth - (8 * density).toInt()
            else (8 * density).toInt()
            windowManager.updateViewLayout(root, params)
        }

        // 2) التكبير والتصغير من الركن السفلي الأيمن
        var rInitW = 0; var rInitH = 0; var rTouchX = 0f; var rTouchY = 0f
        resizeBR.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    rInitW = params.width; rInitH = params.height
                    rTouchX = event.rawX; rTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.width = (rInitW + (event.rawX - rTouchX).toInt()).coerceIn(minW, maxW)
                    params.height = (rInitH + (event.rawY - rTouchY).toInt()).coerceIn(minH, maxH)
                    windowManager.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }

        // 3) التكبير والتصغير من الركن السفلي الأيسر (مع تثبيت الحافة اليمنى)
        var lInitX = 0; var lInitW = 0; var lInitH = 0; var lTouchX = 0f; var lTouchY = 0f
        resizeBL.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    lInitX = params.x; lInitW = params.width; lInitH = params.height
                    lTouchX = event.rawX; lTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - lTouchX).toInt()
                    val newW = (lInitW - dx).coerceIn(minW, maxW)
                    val deltaW = newW - lInitW
                    params.width = newW
                    params.x = lInitX - deltaW
                    params.height = (lInitH + (event.rawY - lTouchY).toInt()).coerceIn(minH, maxH)
                    windowManager.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }

        // 4) زر + في الشريط العلوي: يفتح نوت أخرى بلون مختلف
        btnAdd.setOnClickListener {
            addFloatingWindow(Note(color = note.color.nextColor()))
        }

        // 5) زر Copy / Paste بجانب +
        btnCopyPaste.setOnClickListener { anchor ->
            val popup = PopupMenu(ContextThemeWrapper(this, android.R.style.Theme_Material_Light), anchor)
            popup.menu.add(0, 1, 0, "Copy (نسخ)")
            popup.menu.add(0, 2, 1, "Paste (لصق)")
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

        // 6) زر x: يحفظ البيانات تلقائياً إن وجدت ثم يغلق النوت
        btnClose.setOnClickListener {
            note.content = etBody.text.toString()
            if (note.content.isNotBlank() || note.title.isNotBlank()) {
                NoteRepository.saveOrUpdate(this, note)
                sendBroadcast(Intent(ACTION_NOTES_UPDATED).setPackage(packageName))
            }
            windowManager.removeView(root)
            activeWindows.remove(root)
            if (activeWindows.isEmpty()) stopSelf()
        }

        windowManager.addView(root, params)
        activeWindows.add(root)
    }

    override fun onDestroy() {
        activeWindows.forEach { runCatching { windowManager.removeView(it) } }
        activeWindows.clear()
        super.onDestroy()
    }
}
