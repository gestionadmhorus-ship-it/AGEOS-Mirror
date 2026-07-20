package com.ageos.mirror

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.widget.Button
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

class MainActivity : AppCompatActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private var serverUrl: String = ""
    private var roomId: String = ""

    private val screenCaptureLauncher = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) {
            val data = result.data
            if (data != null) {
                val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                    putExtra("resultCode", result.resultCode)
                    putExtra("data", data)
                    putExtra("serverUrl", serverUrl)
                    putExtra("roomId", roomId)
                }
                ContextCompat.startForegroundService(this, serviceIntent)
                Toast.makeText(this, "Vinculado y Transmitiendo...", Toast.LENGTH_LONG).show()
                finish() // Cierra la UI, el servicio sigue en fondo
            }
        } else {
            Toast.makeText(this, "Permiso de captura denegado", Toast.LENGTH_SHORT).show()
        }
    }

    private val barcodeLauncher = registerForActivityResult(ScanContract()) { result ->
        if (result.contents == null) {
            Toast.makeText(this, "Escaneo cancelado", Toast.LENGTH_LONG).show()
        } else {
            try {
                // Parseamos el JSON del QR {"s":"http://...", "r":"uuid"}
                val qrData = Gson().fromJson(result.contents, QRData::class.java)
                serverUrl = qrData.s
                roomId = qrData.r
                
                // Pedimos grabar la pantalla ahora que tenemos la info del QR
                val captureIntent = mediaProjectionManager.createScreenCaptureIntent()
                screenCaptureLauncher.launch(captureIntent)
                
            } catch (e: Exception) {
                Toast.makeText(this, "QR Inválido", Toast.LENGTH_LONG).show()
            }
        }
    }

    private val requestCameraPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { isGranted ->
        if (isGranted) {
            startQRScanner()
        } else {
            Toast.makeText(this, "Se requiere cámara para vincular con la web", Toast.LENGTH_LONG).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        
        // 1. Revisar actualizaciones OTA en segundo plano
        GitHubUpdater(this).checkForUpdates()

        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val startButton = Button(this).apply {
            text = "Escanear QR y Transmitir"
            textSize = 20f
            setBackgroundColor(0xFF007BFF.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            setOnClickListener {
                checkCameraAndScan()
            }
        }

        setContentView(startButton)
    }

    private fun checkCameraAndScan() {
        if (ContextCompat.checkSelfPermission(this, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
            startQRScanner()
        } else {
            requestCameraPermission.launch(Manifest.permission.CAMERA)
        }
    }

    private fun startQRScanner() {
        val options = ScanOptions()
        options.setPrompt("Escanea el código QR de la Web App")
        options.setBeepEnabled(true)
        options.setOrientationLocked(false)
        barcodeLauncher.launch(options)
    }
}

data class QRData(val s: String, val r: String)
