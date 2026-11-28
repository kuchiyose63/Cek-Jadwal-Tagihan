package com.bep.tagihanrs.util

import android.net.Uri
import android.util.Base64
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.CookieHandler
import java.net.CookieManager
import java.net.CookiePolicy
import java.net.HttpURLConnection
import java.net.URL
import java.nio.charset.StandardCharsets
import java.util.regex.Pattern

object OneDriveHelper {

    private const val USER_AGENT =
        "Mozilla/5.0 (Linux; Android 14; Mobile) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"

    private data class HttpResult(
        val finalUrl: String,
        val statusCode: Int,
        val bytes: ByteArray
    )

    fun normalizeUrl(rawUrl: String): String {
        val trimmed = rawUrl.trim()
        return when {
            trimmed.startsWith("https://", ignoreCase = true) ->
                "https://" + trimmed.substring(8)
            trimmed.startsWith("http://", ignoreCase = true) ->
                "http://" + trimmed.substring(7)
            else -> "https://$trimmed"
        }
    }

    fun toLegacyDirectDownloadUrl(shareUrl: String): String {
        val cleanUrl = normalizeUrl(shareUrl)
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
        val cleanShareUrl = normalizeUrl(shareUrl)

        // Aktifkan CookieManager sementara agar cookie sesi OneDrive/SharePoint tersimpan saat redirect
        val previousHandler = CookieHandler.getDefault()
        val cookieManager = CookieManager(null, CookiePolicy.ACCEPT_ALL)
        CookieHandler.setDefault(cookieManager)

        try {
            // 1. Ikuti redirect link 1drv.ms untuk mendapatkan URL tujuan & cookie sesi
            val initialResponse = executeGet(cleanShareUrl)
            if (isValidXlsx(initialResponse.bytes)) {
                saveBytes(initialResponse.bytes, destinationFile)
                return
            }

            val resolvedUrl = initialResponse.finalUrl
            val candidateUrls = buildDownloadCandidates(cleanShareUrl, resolvedUrl, initialResponse.bytes)

            var lastStatus = initialResponse.statusCode
            for (candidate in candidateUrls) {
                try {
                    val result = executeGet(candidate)
                    lastStatus = result.statusCode
                    if (result.statusCode == HttpURLConnection.HTTP_OK && isValidXlsx(result.bytes)) {
                        saveBytes(result.bytes, destinationFile)
                        return
                    }
                } catch (_: Exception) {
                    // Lanjut ke kandidat URL berikutnya
                }
            }

            throw IllegalStateException(
                "Gagal mengunduh file Excel (HTTP $lastStatus). Pastikan link disetel ke 'Siapa saja yang memiliki tautan dapat melihat'."
            )
        } finally {
            CookieHandler.setDefault(previousHandler)
        }
    }

    private fun buildDownloadCandidates(
        originalUrl: String,
        resolvedUrl: String,
        resolvedBody: ByteArray
    ): List<String> {
        val candidates = LinkedHashSet<String>()
        val resolvedUri = Uri.parse(resolvedUrl)

        // Kandidat A: Tambahkan parameter download=1 pada URL hasil redirect
        val withDownloadParam = resolvedUri.buildUpon()
            .appendQueryParameter("download", "1")
            .build()
            .toString()
        candidates.add(withDownloadParam)

        // Kandidat B: Ubah path /edit, /view.aspx, atau /redir menjadi /download
        val path = resolvedUri.path.orEmpty()
        if (path.contains("edit", ignoreCase = true) ||
            path.contains("view.aspx", ignoreCase = true) ||
            path.contains("redir", ignoreCase = true)
        ) {
            val newPath = path
                .replace("/edit.aspx", "/download", ignoreCase = true)
                .replace("/edit", "/download", ignoreCase = true)
                .replace("/view.aspx", "/download", ignoreCase = true)
                .replace("/redir", "/download", ignoreCase = true)
            candidates.add(resolvedUri.buildUpon().path(newPath).build().toString())
        }

        // Kandidat C: Endpoint download.aspx SharePoint/OneDrive baru (/personal/{cid}/_layouts/15/download.aspx)
        val sourcedoc = resolvedUri.getQueryParameter("sourcedoc")
            ?: resolvedUri.getQueryParameter("id")
            ?: resolvedUri.getQueryParameter("resid")
        val personalMatch = Pattern.compile("(https?://[^/]+/personal/[^/]+)").matcher(resolvedUrl)
        if (personalMatch.find() && !sourcedoc.isNullOrBlank()) {
            val basePersonal = personalMatch.group(1)
            val cleanDocId = sourcedoc.removePrefix("{").removeSuffix("}")
            candidates.add("$basePersonal/_layouts/15/download.aspx?UniqueId=$cleanDocId")
        }

        // Kandidat D: Ekstrak URL download langsung dari HTML viewer OneDrive jika ada
        if (resolvedBody.isNotEmpty()) {
            val html = String(resolvedBody, StandardCharsets.UTF_8)
            val patterns = listOf(
                "\"@content\\.downloadUrl\"\\s*:\\s*\"([^\"]+)\"",
                "\"downloadUrl\"\\s*:\\s*\"([^\"]+)\"",
                "\"FileGetUrl\"\\s*:\\s*\"([^\"]+)\""
            )
            for (regex in patterns) {
                val matcher = Pattern.compile(regex).matcher(html)
                if (matcher.find()) {
                    val extracted = matcher.group(1).orEmpty()
                        .replace("\\u0026", "&")
                        .replace("\\/", "/")
                    if (extracted.startsWith("http")) {
                        candidates.add(extracted)
                    }
                }
            }
        }

        // Kandidat E: Endpoint API OneDrive klasik (untuk link format lama 1drv.ms/x/s!...)
        candidates.add(toLegacyDirectDownloadUrl(originalUrl))

        return candidates.toList()
    }

    private fun executeGet(startUrl: String): HttpResult {
        var currentUrl = startUrl
        var redirectCount = 0

        while (redirectCount < 10) {
            val connection = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                instanceFollowRedirects = false
                connectTimeout = 20000
                readTimeout = 25000
                setRequestProperty("User-Agent", USER_AGENT)
                setRequestProperty("Accept", "*/*")
            }

            val code = connection.responseCode
            if (code in 300..399) {
                val location = connection.getHeaderField("Location")
                connection.disconnect()
                if (location.isNullOrBlank()) {
                    return HttpResult(currentUrl, code, ByteArray(0))
                }
                currentUrl = if (location.startsWith("http", ignoreCase = true)) {
                    location
                } else {
                    URL(URL(currentUrl), location).toString()
                }
                redirectCount++
                continue
            }

            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val data = stream?.use { input ->
                val buffer = ByteArrayOutputStream()
                input.copyTo(buffer)
                buffer.toByteArray()
            } ?: ByteArray(0)

            connection.disconnect()
            return HttpResult(currentUrl, code, data)
        }

        throw IllegalStateException("Terlalu banyak pengalihan URL dari OneDrive.")
    }

    private fun isValidXlsx(bytes: ByteArray): Boolean {
        // File .xlsx adalah arsip ZIP yang selalu diawali magic bytes 'PK' (0x50, 0x4B)
        return bytes.size > 4 &&
            bytes[0] == 0x50.toByte() &&
            bytes[1] == 0x4B.toByte()
    }

    private fun saveBytes(bytes: ByteArray, destinationFile: File) {
        val tempFile = File(destinationFile.parentFile, "${destinationFile.name}.tmp")
        FileOutputStream(tempFile).use { output ->
            output.write(bytes)
        }
        if (destinationFile.exists()) {
            destinationFile.delete()
        }
        tempFile.renameTo(destinationFile)
    }
}
