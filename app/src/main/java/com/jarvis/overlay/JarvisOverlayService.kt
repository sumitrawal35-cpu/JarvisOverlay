package com.jarvis.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.*
import android.hardware.camera2.CameraManager
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.*
import android.widget.FrameLayout
import android.widget.Toast
import kotlin.math.sin

class JarvisOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var overlayView: View
    private lateinit var waveView: VoiceWaveView
    private var speechRecognizer: SpeechRecognizer? = null
    private var isListening = false
    private val mainHandler = Handler(Looper.getMainLooper())

    override fun onCreate() {
        super.onCreate()
        startForegroundServiceNotification()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        setupFloatingOverlay()
        setupSpeechRecognizer()
    }

    private fun startForegroundServiceNotification() {
        val channelId = "jarvis_overlay_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                channelId,
                "Jarvis Overlay",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, channelId)
                .setContentTitle("J.A.R.V.I.S Active")
                .setContentText("Tap orb & speak a command...")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
                .setContentTitle("J.A.R.V.I.S Active")
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .build()
        }
        startForeground(1, notification)
    }

    private fun setupSpeechRecognizer() {
        mainHandler.post {
            if (!SpeechRecognizer.isRecognitionAvailable(this)) return@post
            speechRecognizer = SpeechRecognizer.createSpeechRecognizer(this)
            speechRecognizer?.setRecognitionListener(object : RecognitionListener {
                override fun onReadyForSpeech(params: Bundle?) {
                    isListening = true
                    waveView.setListening(true)
                }

                override fun onBeginningOfSpeech() {}

                override fun onRmsChanged(rmsdB: Float) {
                    val level = ((rmsdB + 2f) / 10f).coerceIn(0.2f, 2.5f)
                    waveView.setAudioLevel(level)
                }

                override fun onBufferReceived(buffer: ByteArray?) {}

                override fun onEndOfSpeech() {
                    isListening = false
                    waveView.setListening(false)
                }

                override fun onError(error: Int) {
                    isListening = false
                    waveView.setListening(false)
                    Toast.makeText(this@JarvisOverlayService, "Speech error: $error", Toast.LENGTH_SHORT).show()
                }

                override fun onResults(results: Bundle?) {
                    isListening = false
                    waveView.setListening(false)
                    val matches = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    val command = matches?.firstOrNull()?.lowercase() ?: return
                    handleCommand(command)
                }

                override fun onPartialResults(partialResults: Bundle?) {}
                override fun onEvent(eventType: Int, params: Bundle?) {}
            })
        }
    }

    private fun startListening() {
        mainHandler.post {
            Toast.makeText(this, "Listening...", Toast.LENGTH_SHORT).show()
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            }
            speechRecognizer?.startListening(intent)
        }
    }

    private fun handleCommand(cmd: String) {
        Toast.makeText(this, "Heard: $cmd", Toast.LENGTH_SHORT).show()
        when {
            cmd.contains("youtube") -> openApp("com.google.android.youtube")
            cmd.contains("chrome") -> openApp("com.android.chrome")
            cmd.contains("whatsapp") -> openApp("com.whatsapp")
            cmd.contains("flashlight on") || cmd.contains("torch on") -> toggleFlashlight(true)
            cmd.contains("flashlight off") || cmd.contains("torch off") -> toggleFlashlight(false)
        }
    }

    private fun openApp(packageName: String) {
        val intent = packageManager.getLaunchIntentForPackage(packageName)
        if (intent != null) {
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            startActivity(intent)
        } else {
            Toast.makeText(this, "App not found", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleFlashlight(turnOn: Boolean) {
        try {
            val cm = getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList[0]
            cm.setTorchMode(cameraId, turnOn)
        } catch (e: Exception) {
            Toast.makeText(this, "Flashlight error", Toast.LENGTH_SHORT).show()
        }
    }

    private fun setupFloatingOverlay() {
        val container = FrameLayout(this)
        waveView = VoiceWaveView(this)
        val waveParams = FrameLayout.LayoutParams(220, 220, Gravity.CENTER)
        container.addView(waveView, waveParams)

        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            240,
            240,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )
        params.gravity = Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
        params.y = 120

        container.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var initialTouchX = 0f
            private var initialTouchY = 0f
            private var moved = false

            override fun onTouch(v: View?, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        initialTouchX = event.rawX
                        initialTouchY = event.rawY
                        moved = false
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (kotlin.math.abs(dx) > 10 || kotlin.math.abs(dy) > 10) {
                            moved = true
                            params.x = initialX + dx
                            params.y = initialY - dy
                            windowManager.updateViewLayout(overlayView, params)
                        }
                        return true
                    }
                    MotionEvent.ACTION_UP -> {
                        if (!moved) {
                            if (isListening) {
                                speechRecognizer?.stopListening()
                            } else {
                                startListening()
                            }
                        }
                        return true
                    }
                }
                return false
            }
        })

        overlayView = container
        windowManager.addView(overlayView, params)
    }

    override fun onDestroy() {
        super.onDestroy()
        speechRecognizer?.destroy()
        if (::overlayView.isInitialized) {
            windowManager.removeView(overlayView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}

class VoiceWaveView(context: Context) : View(context) {
    private var phase = 0f
    private var isListening = false
    private var audioLevel = 1f
    private val orbPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val wavePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 6f
    }

    fun setListening(listening: Boolean) {
        isListening = listening
        if (!listening) audioLevel = 0.5f
        invalidate()
    }

    fun setAudioLevel(level: Float) {
        audioLevel = level
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        val cx = width / 2f
        val cy = height / 2f
        val baseRadius = width / 4f

        val shader = RadialGradient(
            cx, cy, baseRadius * (if (isListening) 1.8f else 1.2f),
            intArrayOf(
                Color.parseColor("#CC4285F4"),
                Color.parseColor("#889B72CB"),
                Color.TRANSPARENT
            ),
            null,
            Shader.TileMode.CLAMP
        )
        orbPaint.shader = shader
        canvas.drawCircle(cx, cy, baseRadius * 1.8f, orbPaint)

        val colors = intArrayOf(
            Color.parseColor("#4285F4"),
            Color.parseColor("#9B72CB"),
            Color.parseColor("#D96570")
        )
        for (i in 0..2) {
            wavePaint.color = colors[i]
            val path = Path()
            val amplitude = (if (isListening) 18f * audioLevel else 6f) + (i * 6f)
            val frequency = 0.08f
            for (x in 20 until width - 20 step 4) {
                val norm = sin((x - 20).toFloat() / (width - 40) * Math.PI).toFloat()
                val y = cy + sin(x * frequency + phase + i * 1.2f) * amplitude * norm
                if (x == 20) path.moveTo(x.toFloat(), y) else path.lineTo(x.toFloat(), y)
            }
            canvas.drawPath(path, wavePaint)
        }
        phase += if (isListening) 0.25f else 0.08f
        postInvalidateDelayed(30)
    }
}
