package com.example.chestbot

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.Button
import android.widget.TextView

enum class BotState {
    IDLE,
    SCAN,
    WAIT,
    OPEN_CHEST,
    SPAM_CLAIM
}

class ChestBotService : AccessibilityService() {

    private val handler = Handler(Looper.getMainLooper())
    private var state = BotState.IDLE
    private var isModalOpen = false

    private var chestX = 120f
    private var chestY = 380f
    private var claimX = 540f
    private var claimY = 1400f

    private var unlockAtElapsedMs: Long = 0L
    private var chestTapSent = false

    private val chestCycleMs = 300_000L
    private val preWindowMs = 10_000L
    private val postWindowMs = 1_500L
    private val scanCooldownMs = 2_000L

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var tvStatus: TextView? = null

    private val loopRunnable = object : Runnable {
        override fun run() {
            val now = SystemClock.elapsedRealtime()

            when (state) {
                BotState.IDLE -> {
                    updateStatus("STOP")
                    handler.postDelayed(this, 500L)
                }

                BotState.SCAN -> {
                    if (!isModalOpen) {
                        updateStatus("SCAN...")
                        if (findChest()) {
                            unlockAtElapsedMs = now + chestCycleMs
                            chestTapSent = false
                            state = BotState.WAIT
                        }
                    } else {
                        updateStatus("PAUSED (Modal)")
                    }
                    handler.postDelayed(this, 350L)
                }

                BotState.WAIT -> {
                    val remaining = unlockAtElapsedMs - now
                    val remSec = (remaining / 1000).coerceAtLeast(0)
                    updateStatus("WAIT: ${remSec}s")

                    when {
                        remaining <= preWindowMs && remaining > -postWindowMs -> {
                            state = BotState.OPEN_CHEST
                            handler.post(this)
                        }
                        remaining <= -postWindowMs -> {
                            resetToScan()
                            handler.postDelayed(this, scanCooldownMs)
                        }
                        else -> {
                            val nextDelay = minOf(500L, maxOf(50L, remaining - preWindowMs))
                            handler.postDelayed(this, nextDelay)
                        }
                    }
                }

                BotState.OPEN_CHEST -> {
                    val remaining = unlockAtElapsedMs - now
                    if (remaining <= -postWindowMs) {
                        resetToScan()
                        handler.postDelayed(this, scanCooldownMs)
                        return
                    }

                    updateStatus("OPENING...")
                    if (!chestTapSent) {
                        isModalOpen = true
                        tap(chestX, chestY)
                        chestTapSent = true
                        state = BotState.SPAM_CLAIM
                        handler.postDelayed(this, 350L)
                    } else {
                        state = BotState.SPAM_CLAIM
                        handler.post(this)
                    }
                }

                BotState.SPAM_CLAIM -> {
                    val hardStopAt = unlockAtElapsedMs + postWindowMs

                    if (now >= hardStopAt) {
                        resetToScan()
                        handler.postDelayed(this, scanCooldownMs)
                        return
                    }

                    if (now >= unlockAtElapsedMs - preWindowMs && isModalOpen) {
                        updateStatus("SPAM!")
                        tap(claimX, claimY)
                        handler.postDelayed(this, 50L)
                    } else {
                        state = BotState.WAIT
                        handler.postDelayed(this, 100L)
                    }
                }
            }
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        showOverlay()
        handler.post(loopRunnable)
    }

    private fun showOverlay() {
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        overlayView = LayoutInflater.from(this).inflate(R.layout.overlay_controls, null)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 20
            y = 180
        }

        tvStatus = overlayView?.findViewById(R.id.tvStatus)

        overlayView?.findViewById<Button>(R.id.btnStart)?.setOnClickListener {
            isModalOpen = false
            state = BotState.SCAN
        }

        overlayView?.findViewById<Button>(R.id.btnStop)?.setOnClickListener {
            handler.removeCallbacks(loopRunnable)
            state = BotState.IDLE
            isModalOpen = false
            updateStatus("STOP")
            handler.post(loopRunnable)
        }

        overlayView?.findViewById<Button>(R.id.btnModalClosed)?.setOnClickListener {
            isModalOpen = false
            state = BotState.SCAN
        }

        windowManager?.addView(overlayView, params)
    }

    private fun resetToScan() {
        handler.removeCallbacks(loopRunnable)
        isModalOpen = false
        chestTapSent = false
        unlockAtElapsedMs = 0L
        state = BotState.SCAN
    }

    private fun updateStatus(text: String) {
        handler.post {
            tvStatus?.text = "Status: $text"
        }
    }

    private fun tap(x: Float, y: Float) {
        val path = Path().apply { moveTo(x, y) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 15))
            .build()
        dispatchGesture(gesture, null, null)
    }

    private fun findChest(): Boolean {
        return false
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
    }

    override fun onInterrupt() {
        handler.removeCallbacksAndMessages(null)
        overlayView?.let { windowManager?.removeView(it) }
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        overlayView?.let { windowManager?.removeView(it) }
    }
}
