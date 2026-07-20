package com.ageos.mirror

import android.Manifest
import android.app.AlertDialog
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.view.Gravity
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.google.gson.Gson
import com.journeyapps.barcodescanner.BarcodeEncoder
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions

class MainActivity : AppCompatActivity() {

    private lateinit var mediaProjectionManager: MediaProjectionManager
    private var serverUrl: String = ""
    private var roomId: String = ""
    private lateinit var updater: GitHubUpdater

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
                finish()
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
                val qrData = Gson().fromJson(result.contents, QRData::class.java)
                serverUrl = qrData.s
                roomId = qrData.r
                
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
        
        updater = GitHubUpdater(this)
        updater.checkForUpdates(silent = true)

        mediaProjectionManager = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager

        val mainLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(0xFFF0F0F0.toInt())
        }

        // --- Top App Bar ---
        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(0xFF333333.toInt())
            setPadding(30, 30, 30, 30)
            gravity = Gravity.CENTER_VERTICAL
        }

        val title = TextView(this).apply {
            text = "AGEO Mirror"
            setTextColor(0xFFFFFFFF.toInt())
            textSize = 20f
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val updatesBtn = Button(this).apply {
            text = "Actualizar"
            setBackgroundColor(0x00000000)
            setTextColor(0xFF00BFFF.toInt())
            setOnClickListener { updater.checkForUpdates(silent = false) }
        }

        val shareBtn = Button(this).apply {
            text = "Compartir"
            setBackgroundColor(0x00000000)
            setTextColor(0xFFFFD700.toInt())
            setOnClickListener { showShareDialog() }
        }

        topBar.addView(title)
        topBar.addView(updatesBtn)
        topBar.addView(shareBtn)

        // --- Content ---
        val contentLayout = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(50, 50, 50, 50)
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT
            )
        }

        val transmitterButton = Button(this).apply {
            text = "Soy Transmisor"
            textSize = 20f
            setBackgroundColor(0xFF007BFF.toInt())
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { setMargins(0, 0, 0, 50) }
            setOnClickListener {
                checkCameraAndScan()
            }
        }

        val receiverButton = Button(this).apply {
            text = "Soy Receptor"
            textSize = 20f
            setBackgroundColor(0xFF28A745.toInt()) // Verde
            setTextColor(0xFFFFFFFF.toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            )
            setOnClickListener {
                startActivity(Intent(this@MainActivity, ReceiverActivity::class.java))
            }
        }

        contentLayout.addView(transmitterButton)
        contentLayout.addView(receiverButton)

        mainLayout.addView(topBar)
        mainLayout.addView(contentLayout)

        setContentView(mainLayout)
    }

    private fun showShareDialog() {
        updater.fetchLatestReleaseInfo { version, url ->
            if (url == null) {
                Toast.makeText(this, "No se pudo obtener el enlace de descarga", Toast.LENGTH_SHORT).show()
                return@fetchLatestReleaseInfo
            }

            val options = arrayOf("Compartir por Enlace", "Mostrar Código QR")
            AlertDialog.Builder(this)
                .setTitle("Compartir AGEO Mirror")
                .setItems(options) { _, which ->
                    when (which) {
                        0 -> shareViaLink(url, version)
                        1 -> showQRDialog(url)
                    }
                }
                .show()
        }
    }

    private fun shareViaLink(url: String, version: String?) {
        val shareIntent = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Descarga AGEO Mirror")
            val verText = if (version != null) " (v$version)" else ""
            putExtra(Intent.EXTRA_TEXT, "¡Hola! Descarga la aplicación AGEO Mirror$verText desde aquí: $url")
        }
        startActivity(Intent.createChooser(shareIntent, "Compartir mediante..."))
    }

    private fun showQRDialog(url: String) {
        try {
            val barcodeEncoder = BarcodeEncoder()
            val bitmap: Bitmap = barcodeEncoder.encodeBitmap(url, com.google.zxing.BarcodeFormat.QR_CODE, 600, 600)
            
            val imageView = ImageView(this).apply {
                setImageBitmap(bitmap)
                setPadding(20, 20, 20, 20)
            }
            
            AlertDialog.Builder(this)
                .setTitle("Escanea para Descargar")
                .setView(imageView)
                .setPositiveButton("Cerrar", null)
                .show()
        } catch (e: Exception) {
            Toast.makeText(this, "Error generando QR", Toast.LENGTH_SHORT).show()
        }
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
