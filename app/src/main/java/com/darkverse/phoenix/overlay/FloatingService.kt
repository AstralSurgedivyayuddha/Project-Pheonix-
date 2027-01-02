package com.darkverse.phoenix.overlay

import android.app.ActivityManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Choreographer
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import org.json.JSONObject
import java.io.File

class FloatingService : Service(), Choreographer.FrameCallback {
    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: TextView
    private lateinit var menuView: LinearLayout
    private lateinit var fpsView: TextView
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var menuParams: WindowManager.LayoutParams
    private lateinit var fpsParams: WindowManager.LayoutParams
    private lateinit var prefs: SharedPreferences

    private var isMenuOpen = false
    private var showFps = false
    private var frameCount = 0
    private var lastTimeNs = 0L

    companion object {
        const val ACTION_EXEC_JS = "com.darkverse.phoenix.EXEC_JS"
        const val EXTRA_JS_CODE = "js_code"
        private const val PREFS_NAME = "phoenix_mod_states"
    }

    override fun onCreate() {
        super.onCreate()
        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        // 1. Draggable Real FPS & RAM Overlay
        fpsView = TextView(this).apply {
            text = "FPS: -- | RAM: --"
            setTextColor(Color.parseColor("#00FF88"))
            textSize = 11f
            setPadding(20, 10, 20, 10)
            background = GradientDrawable().apply {
                cornerRadius = 18f
                setColor(Color.parseColor("#DD0D0F14"))
                setStroke(2, Color.parseColor("#00FF88"))
            }
            visibility = View.GONE
        }
        fpsParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 110
        }

        // 2. Bubble
        bubbleView = TextView(this).apply {
            text = "PX"
            setTextColor(Color.WHITE)
            textSize = 14f
            gravity = Gravity.CENTER
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(Color.parseColor("#E6FF6D00"))
                setStroke(4, Color.WHITE)
            }
        }
        bubbleParams = WindowManager.LayoutParams(
            130, 130, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 320
        }

        // 3. Menu
        menuView = buildMenuFromActiveProfile()
        menuView.visibility = View.GONE
        menuParams = WindowManager.LayoutParams(
            680, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        windowManager.addView(fpsView, fpsParams)
        windowManager.addView(bubbleView, bubbleParams)
        windowManager.addView(menuView, menuParams)

        setupDrag(bubbleView, bubbleParams, onClick = { toggleMenu(!isMenuOpen) })
        setupDrag(fpsView, fpsParams, onClick = null)
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun sendJsToStudio(code: String) {
        if (code.isBlank()) return
        val intent = Intent(ACTION_EXEC_JS).apply {
            setPackage(packageName)
            putExtra(EXTRA_JS_CODE, code)
        }
        sendBroadcast(intent)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == "RELOAD_PROFILE") {
            if (::menuView.isInitialized) {
                runCatching { windowManager.removeView(menuView) }
            }
            menuView = buildMenuFromActiveProfile()
            menuView.visibility = if (isMenuOpen) View.VISIBLE else View.GONE
            windowManager.addView(menuView, menuParams)
        }
        return START_STICKY
    }

    override fun doFrame(frameTimeNanos: Long) {
        if (showFps) {
            frameCount++
            if (lastTimeNs == 0L) lastTimeNs = frameTimeNanos
            val diffNs = frameTimeNanos - lastTimeNs
            if (diffNs >= 1_000_000_000L) {
                val fps = (frameCount * 1_000_000_000L / diffNs).toInt()
                val am = getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val memInfo = ActivityManager.MemoryInfo()
                am.getMemoryInfo(memInfo)
                val availMb = memInfo.availMem / (1024 * 1024)
                fpsView.text = "FPS: $fps | RAM: ${availMb}MB"
                frameCount = 0
                lastTimeNs = frameTimeNanos
            }
        }
        Choreographer.getInstance().postFrameCallback(this)
    }

    private fun loadActiveJson(): String {
        val customFile = File(filesDir, "active.phoenix")
        return if (customFile.exists()) {
            customFile.readText()
        } else {
            assets.open("sample.phoenix").bufferedReader().use { it.readText() }
        }
    }

    private fun buildMenuFromActiveProfile(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 30, 36, 30)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#F00D0F14"))
                setStroke(3, Color.parseColor("#FF6D00"))
            }
        }

        try {
            val root = JSONObject(loadActiveJson())
            layout.addView(TextView(this).apply {
                text = "PHOENIX v4.2 • ${root.optString("profileName", "Profile")}"
                setTextColor(Color.parseColor("#FF6D00"))
                textSize = 14f
                setPadding(0, 0, 0, 16)
            })

            val mods = root.getJSONArray("mods")
            for (i in 0 until mods.length()) {
                val mod = mods.getJSONObject(i)
                val label = mod.optString("label", "Mod $i")
                val id = mod.optString("id", label.lowercase().replace(" ", "_"))
                val modType = mod.optString("type", "toggle")

                when (modType) {
                    "toggle" -> {
                        val defaultVal = mod.optBoolean("default", false)
                        val savedState = prefs.getBoolean("toggle_$id", defaultVal)
                        val jsOn = mod.optString("jsOn", "")
                        val jsOff = mod.optString("jsOff", "")

                        if (id == "fps_overlay") {
                            showFps = savedState
                            fpsView.visibility = if (savedState) View.VISIBLE else View.GONE
                        }

                        layout.addView(Switch(this).apply {
                            text = label
                            setTextColor(Color.WHITE)
                            isChecked = savedState
                            setOnCheckedChangeListener { _, checked ->
                                // Save toggle state persistently
                                prefs.edit().putBoolean("toggle_$id", checked).apply()

                                if (id == "fps_overlay") {
                                    showFps = checked
                                    fpsView.visibility = if (checked) View.VISIBLE else View.GONE
                                } else {
                                    val code = if (checked) jsOn else jsOff
                                    if (code.isNotBlank()) sendJsToStudio(code)
                                    Toast.makeText(
                                        this@FloatingService,
                                        "$label: ${if (checked) "ON" else "OFF"}",
                                        Toast.LENGTH_SHORT
                                    ).show()
                                }
                            }
                        })
                    }
                    "slider" -> {
                        val minVal = mod.optInt("min", 1)
                        val maxVal = mod.optInt("max", 10)
                        val defVal = mod.optInt("default", minVal)
                        val savedVal = prefs.getInt("slider_$id", defVal).coerceIn(minVal, maxVal)
                        val jsTemplate = mod.optString("js", "")
                        val tv = TextView(this).apply {
                            text = "$label: ${savedVal}x"
                            setTextColor(Color.LTGRAY)
                        }
                        val seek = SeekBar(this).apply {
                            max = maxVal - minVal
                            progress = savedVal - minVal
                            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                                override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                                    val v = p + minVal
                                    tv.text = "$label: ${v}x"
                                    if (fromUser) {
                                        prefs.edit().putInt("slider_$id", v).apply()
                                        if (jsTemplate.isNotBlank()) {
                                            sendJsToStudio(jsTemplate.replace("\${val}", v.toString()))
                                        }
                                    }
                                }
                                override fun onStartTrackingTouch(s: SeekBar?) {}
                                override fun onStopTrackingTouch(s: SeekBar?) {}
                            })
                        }
                        layout.addView(tv)
                        layout.addView(seek)
                    }
                }
            }
        } catch (e: Exception) {
            layout.addView(TextView(this).apply {
                text = "JSON Error: ${e.message}"
                setTextColor(Color.RED)
            })
        }

        layout.addView(Button(this).apply {
            text = "Hide Menu"
            setOnClickListener { toggleMenu(false) }
        })

        return layout
    }

    private fun toggleMenu(show: Boolean) {
        isMenuOpen = show
        menuView.visibility = if (show) View.VISIBLE else View.GONE
    }

    private fun setupDrag(
        targetView: View,
        params: WindowManager.LayoutParams,
        onClick: (() -> Unit)?
    ) {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        targetView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initialX + (event.rawX - initialTouchX).toInt()
                    params.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(targetView, params)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = Math.abs(event.rawX - initialTouchX) + Math.abs(event.rawY - initialTouchY)
                    if (moved < 15) onClick?.invoke()
                    true
                }
                else -> false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        Choreographer.getInstance().removeFrameCallback(this)
        if (::bubbleView.isInitialized) windowManager.removeView(bubbleView)
        if (::menuView.isInitialized) windowManager.removeView(menuView)
        if (::fpsView.isInitialized) windowManager.removeView(fpsView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
