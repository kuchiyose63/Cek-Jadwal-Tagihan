package com.bep.tagihanrs.util

import android.util.Base64
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets

object OneDriveHelper {

    fun toDirectDownloadUrl(shareUrl: String): String {
        val cleanUrl = shareUrl.trim()
        if (cleanUrl.contains("api.onedrive.com/v1.0/shares/")) {
            return cleanUrl
        }
        val base64 = Base64.encodeToString(
            cleanUrl.toByteArray(StandardCharsets.UTF_8),
            Base64.NO_WRAP or Base64.URL_SAFE or Base64.NO_PADDING
        )
        return "https://api.onedrive.com/v1.0/shares/u!$base64/root/content"
    }

    fun downloadXlsxFile(shareUrl: String, destinationFile: File) {
        var currentUrl = toDirectDownloadUrl(shareUrl)
        var redirectCount = 0

        while (redirectCount < 6) {
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 25000
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }

            val responseCode = connection.responseCode
            if (responseCode in 300..399) {
                val location = connection.getHeaderField("Location")
                    ?: throw IllegalStateException("Redirect URL kosong dari OneDrive")
                currentUrl = if (location.startsWith("http")) {
                    location
                } else {
                    URL(URL(currentUrl), location).toString()
                }
                connection.disconnect()
                redirectCount++
                continue
            }

            if (responseCode != HttpURLConnection.HTTP_OK) {
                connection.disconnect()
                throw IllegalStateException("Gagal mengunduh file (HTTP $responseCode). Pastikan izin link publik aktif.")
            }

            val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")
            connection.inputStream.use { input ->
                FileOutputStream(tempFile).use { output ->
                    input.copyTo(output)
                }
            }
            connection.disconnect()

            if (destinationFile.exists()) destinationFile.delete()
            tempFile.renameTo(destinationFile)
            return
        }

        throw IllegalStateException("Terlalu banyak pengalihan URL dari OneDrive.")
    }
}
