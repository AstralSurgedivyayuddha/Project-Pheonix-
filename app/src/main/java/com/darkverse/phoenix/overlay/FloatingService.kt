package com.darkverse.phoenix.overlay

import android.app.Service
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.*
import org.json.JSONObject

class FloatingService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var bubbleView: TextView
    private lateinit var menuView: LinearLayout
    private lateinit var bubbleParams: WindowManager.LayoutParams
    private lateinit var menuParams: WindowManager.LayoutParams
    private var isMenuOpen = false

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else WindowManager.LayoutParams.TYPE_PHONE

        // Bubble setup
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
            y = 250
        }

        // Menu setup (loaded dynamically from sample.phoenix JSON)
        menuView = buildMenuFromJson()
        menuView.visibility = View.GONE

        menuParams = WindowManager.LayoutParams(
            620, WindowManager.LayoutParams.WRAP_CONTENT, overlayType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.CENTER
        }

        windowManager.addView(bubbleView, bubbleParams)
        windowManager.addView(menuView, menuParams)

        setupDragAndClick()
    }

    private fun buildMenuFromJson(): LinearLayout {
        val layout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(36, 30, 36, 30)
            background = GradientDrawable().apply {
                cornerRadius = 32f
                setColor(Color.parseColor("#EE0D0F14"))
                setStroke(3, Color.parseColor("#FF6D00"))
            }
        }

        val jsonText = assets.open("sample.phoenix").bufferedReader().use { it.readText() }
        val root = JSONObject(jsonText)

        layout.addView(TextView(this).apply {
            text = "PHOENIX MENU • ${root.getString("profileName")}"
            setTextColor(Color.parseColor("#FF6D00"))
            textSize = 14f
            setPadding(0, 0, 0, 16)
        })

        val mods = root.getJSONArray("mods")
        for (i in 0 until mods.length()) {
            val mod = mods.getJSONObject(i)
            when (mod.getString("type")) {
                "toggle" -> {
                    layout.addView(Switch(this).apply {
                        text = mod.getString("label")
                        setTextColor(Color.WHITE)
                        isChecked = mod.getBoolean("default")
                    })
                }
                "slider" -> {
                    val label = mod.getString("label")
                    val tv = TextView(this).apply {
                        text = "$label: ${mod.getInt("default")}x"
                        setTextColor(Color.LTGRAY)
                    }
                    val seek = SeekBar(this).apply {
                        max = mod.getInt("max") - mod.getInt("min")
                        progress = mod.getInt("default") - mod.getInt("min")
                        setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                            override fun onProgressChanged(s: SeekBar?, p: Int, fromUser: Boolean) {
                                tv.text = "$label: ${p + mod.getInt("min")}x"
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

    private fun setupDragAndClick() {
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f

        bubbleView.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = bubbleParams.x
                    initialY = bubbleParams.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    bubbleParams.x = initialX + (event.rawX - initialTouchX).toInt()
                    bubbleParams.y = initialY + (event.rawY - initialTouchY).toInt()
                    windowManager.updateViewLayout(bubbleView, bubbleParams)
                    true
                }
                MotionEvent.ACTION_UP -> {
                    val moved = Math.abs(event.rawX - initialTouchX) + Math.abs(event.rawY - initialTouchY)
                    if (moved < 15) toggleMenu(!isMenuOpen)
                    true
                }
                else -> false
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (::bubbleView.isInitialized) windowManager.removeView(bubbleView)
        if (::menuView.isInitialized) windowManager.removeView(menuView)
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
