package com.ageos.mirror

import android.app.AlertDialog
import android.app.DownloadManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.net.Uri
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.util.Log
import com.google.gson.Gson
import com.google.gson.JsonObject
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

class GitHubUpdater(private val context: Context) {

    private val GITHUB_API_URL = "https://api.github.com/repos/gestionadmhorus-ship-it/AGEOS-Mirror/releases/latest"

    fun checkForUpdates() {
        thread {
            try {
                val url = URL(GITHUB_API_URL)
                val connection = url.openConnection() as HttpURLConnection
                connection.requestMethod = "GET"
                connection.setRequestProperty("Accept", "application/vnd.github.v3+json")

                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val response = connection.inputStream.bufferedReader().use { it.readText() }
                    val json = Gson().fromJson(response, JsonObject::class.java)
                    
                    val tagName = json.get("tag_name").asString.replace("v", "") // Ej: "1.1.0"
                    val currentVersion = BuildConfig.VERSION_NAME

                    if (isNewerVersion(tagName, currentVersion)) {
                        val assets = json.getAsJsonArray("assets")
                        if (assets.size() > 0) {
                            val downloadUrl = assets[0].asJsonObject.get("browser_download_url").asString
                            
                            Handler(Looper.getMainLooper()).post {
                                showUpdateDialog(tagName, downloadUrl)
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                Log.e("GitHubUpdater", "Error checking for updates", e)
            }
        }
    }

    private fun isNewerVersion(remote: String, local: String): Boolean {
        // Lógica simplificada. Ej: remote="1.1.0", local="1.0.0"
        return remote > local
    }

    private fun showUpdateDialog(version: String, downloadUrl: String) {
        AlertDialog.Builder(context)
            .setTitle("Actualización Disponible")
            .setMessage("La versión $version está lista. ¿Deseas descargarla e instalarla ahora?")
            .setPositiveButton("Actualizar") { _, _ ->
                downloadAndInstall(downloadUrl, "AGEOS_Mirror_v$version.apk")
            }
            .setNegativeButton("Más tarde", null)
            .setCancelable(false)
            .show()
    }

    private fun downloadAndInstall(url: String, fileName: String) {
        val request = DownloadManager.Request(Uri.parse(url))
            .setTitle("Actualizando AGEO Mirror")
            .setDescription("Descargando nueva versión...")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, fileName)

        val downloadManager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val downloadId = downloadManager.enqueue(request)

        val onComplete = object : BroadcastReceiver() {
            override fun onReceive(ctxt: Context?, intent: Intent?) {
                val id = intent?.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1)
                if (downloadId == id) {
                    val installIntent = Intent(Intent.ACTION_VIEW)
                    installIntent.setDataAndType(
                        downloadManager.getUriForDownloadedFile(downloadId),
                        "application/vnd.android.package-archive"
                    )
                    installIntent.flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_GRANT_READ_URI_PERMISSION
                    context.startActivity(installIntent)
                    context.unregisterReceiver(this)
                }
            }
        }
        
        context.registerReceiver(onComplete, IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE), Context.RECEIVER_EXPORTED)
    }
}
