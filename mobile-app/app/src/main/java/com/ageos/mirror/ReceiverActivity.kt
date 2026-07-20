package com.ageos.mirror

import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.gson.Gson
import com.journeyapps.barcodescanner.BarcodeEncoder
import org.webrtc.EglBase
import org.webrtc.RendererCommon
import org.webrtc.SurfaceViewRenderer
import java.util.UUID

class ReceiverActivity : AppCompatActivity() {

    private lateinit var surfaceViewRenderer: SurfaceViewRenderer
    private lateinit var qrImageView: ImageView
    private lateinit var statusTextView: TextView
    private lateinit var webRTCManager: WebRTCManager
    private var roomId: String = ""
    private var serverUrl: String = "http://192.168.100.2:3001" // Default, can be configurable

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val frameLayout = FrameLayout(this).apply {
            setBackgroundColor(Color.BLACK)
        }

        surfaceViewRenderer = SurfaceViewRenderer(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        }

        qrImageView = ImageView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                600,
                600,
                Gravity.CENTER
            )
            setPadding(50, 50, 50, 50)
        }

        statusTextView = TextView(this).apply {
            layoutParams = FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.WRAP_CONTENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP or Gravity.CENTER_HORIZONTAL
            ).apply { setMargins(0, 50, 0, 0) }
            text = "Estado: Esperando..."
            setTextColor(Color.WHITE)
            setBackgroundColor(Color.parseColor("#80000000")) // Semi-transparent black
            setPadding(20, 10, 20, 10)
            textSize = 16f
        }

        frameLayout.addView(surfaceViewRenderer)
        frameLayout.addView(qrImageView)
        frameLayout.addView(statusTextView)
        
        setContentView(frameLayout)

        val eglBaseContext = EglBase.create().eglBaseContext
        surfaceViewRenderer.init(eglBaseContext, null)
        surfaceViewRenderer.setScalingType(RendererCommon.ScalingType.SCALE_ASPECT_FIT)
        surfaceViewRenderer.setEnableHardwareScaler(true)

        roomId = UUID.randomUUID().toString()
        generateQR()

        webRTCManager = WebRTCManager(this, serverUrl, roomId, WebRTCManager.Role.RECEIVER)
        
        webRTCManager.onStateChange = { state ->
            runOnUiThread {
                statusTextView.text = state
                if (state == "Conexión: ¡Vinculado!") {
                    statusTextView.setBackgroundColor(Color.parseColor("#8028A745")) // Green
                }
            }
        }

        webRTCManager.startReceiving(surfaceViewRenderer) {
            runOnUiThread {
                qrImageView.visibility = View.GONE
            }
        }
    }

    private fun generateQR() {
        try {
            val qrData = QRData(serverUrl, roomId)
            val json = Gson().toJson(qrData)
            val barcodeEncoder = BarcodeEncoder()
            val bitmap: Bitmap = barcodeEncoder.encodeBitmap(json, com.google.zxing.BarcodeFormat.QR_CODE, 600, 600)
            qrImageView.setImageBitmap(bitmap)
        } catch (e: Exception) {
            Toast.makeText(this, "Error generando QR", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        webRTCManager.stopCapture()
        surfaceViewRenderer.release()
    }
}
