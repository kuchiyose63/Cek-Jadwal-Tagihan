package com.bep.tagihanrs.util

import com.bep.tagihanrs.model.ParsedReport
import com.bep.tagihanrs.model.SheetInfo
import com.bep.tagihanrs.model.TagihanItem
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import kotlin.math.roundToLong

object XlsxParser {

    private class RowData {
        private val cells = mutableMapOf<Int, String>()

        operator fun get(colIndex: Int): String? = cells[colIndex]

        operator fun set(colIndex: Int, value: String) {
            cells[colIndex] = value
        }

        val values: Collection<String>
            get() = cells.values
    }

    fun getSheets(xlsxFile: File): List<SheetInfo> {
        val entries = readZipEntries(xlsxFile)
        val workbookBytes = entries["xl/workbook.xml"]
            ?: throw IllegalStateException("File bukan format Excel (.xlsx) yang valid.")
        val relsBytes = entries["xl/_rels/workbook.xml.rels"]
            ?: throw IllegalStateException("Struktur relasi workbook tidak ditemukan.")

        val relMap = parseRelationships(relsBytes)
        return parseWorkbookSheets(workbookBytes, relMap)
    }

    fun parseSheet(xlsxFile: File, sheet: SheetInfo): ParsedReport {
        val entries = readZipEntries(xlsxFile)
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()

        val cleanTarget = sheet.targetPath.removePrefix("/")
        val normalizedPath = if (cleanTarget.startsWith("xl/")) cleanTarget else "xl/$cleanTarget"

        val sheetBytes = entries[normalizedPath]
            ?: throw IllegalStateException("Data sheet '${sheet.name}' tidak ditemukan.")

        val rows = parseWorksheetRows(sheetBytes, sharedStrings)
        if (rows.isEmpty()) {
            return ParsedReport("DATA KOSONG", emptyList(), 0L)
        }

        // Ambil judul laporan dari baris judul jadwal (misal: TAGIHAN TANGGAL 17 NOVEMBER 2026)
        val reportTitle = rows.firstOrNull { row ->
            row.values.any {
                it.contains("TAGIHAN TANGGAL", ignoreCase = true)
            }
        }?.values?.firstOrNull { it.isNotBlank() }
            ?: rows.firstOrNull()?.values?.firstOrNull { it.isNotBlank() }
            ?: sheet.name

        val items = mutableListOf<TagihanItem>()
        val tableTotals = mutableListOf<Long>()
        var isScheduleSection = true

        for (row in rows) {
            if (row.values.all { it.isBlank() }) continue

            val no = row[0].orEmpty().trim()
            val col1 = row[1].orEmpty().trim()
            val upline = row[2].orEmpty().trim()
            val id = row[3].orEmpty().trim()
            val namaToko = row[4].orEmpty().trim()
            val penjab = row[5].orEmpty().trim()
            val jadwalRaw = row[6].orEmpty().trim()
            val aktivitasRaw = row[7].orEmpty().trim()
            val limitRaw = row[8].orEmpty().trim()
            val saldoRaw = row[9].orEmpty().trim()

            val isDataSusRow = col1.equals("TRUE", ignoreCase = true) || col1.equals("FALSE", ignoreCase = true)

            // Deteksi judul banner non-jadwal (BELUM TUNTAS, RS SUSPEND, ZERO, TUNGGAKAN)
            if (!isDataSusRow) {
                val isExcludedBanner = row.values.any {
                    it.contains("BELUM TUNTAS", ignoreCase = true) ||
                        it.contains("RS SUSPEND", ignoreCase = true) ||
                        it.contains("SUSPEND/ZERO", ignoreCase = true) ||
                        it.contains("TUNGGAKAN", ignoreCase = true)
                }
                if (isExcludedBanner) {
                    isScheduleSection = false
                    continue
                }

                // Aktifkan kembali hanya jika menemui banner judul jadwal utama ("TAGIHAN TANGGAL ...")
                val isScheduleBanner = row.values.any {
                    it.contains("TAGIHAN TANGGAL", ignoreCase = true)
                }
                if (isScheduleBanner) {
                    isScheduleSection = true
                    continue
                }
            }

            // Deteksi baris header kolom
            val isHeaderRow = row.values.any { it.equals("NAMA TOKO", ignoreCase = true) } ||
                (no.equals("NO", ignoreCase = true) && (col1.equals("SUS", ignoreCase = true) || col1.equals("ID", ignoreCase = true)))
            if (isHeaderRow) {
                // Tabel jadwal memiliki kolom ke-2 "SUS" dan kolom ke-5 "NAMA TOKO"
                isScheduleSection = col1.equals("SUS", ignoreCase = true) &&
                    namaToko.equals("NAMA TOKO", ignoreCase = true)
                continue
            }

            // Abaikan seluruh baris di luar bagian jadwal
            if (!isScheduleSection) continue

            // Catat nominal TOTAL TAGIHAN hanya dari kolom J (index 9) pada tabel jadwal
            val isTotalRow = row.values.any { it.contains("TOTAL TAGIHAN", ignoreCase = true) }
            if (isTotalRow) {
                val totalColJ = row[9].orEmpty().trim()
                if (totalColJ.isNotBlank()) {
                    tableTotals.add(parseNumber(totalColJ))
                }
                continue
            }

            // Validasi ketat baris data jadwal:
            // 1. Kolom SUS (index 1) wajib TRUE atau FALSE (bukan ID toko seperti BEP...)
            if (!isDataSusRow) continue

            // 2. Kolom PENJAB (index 5) tidak boleh berupa angka saldo
            if (isNumericOnly(penjab)) continue

            if (namaToko.isBlank() && id.isBlank()) continue

            val (kodeJadwal, catatanJadwal) = splitJadwal(jadwalRaw)

            items.add(
                TagihanItem(
                    no = no.ifBlank { (items.size + 1).toString() },
                    isSuspended = col1.equals("TRUE", ignoreCase = true),
                    upline = upline,
                    id = id,
                    namaToko = namaToko,
                    penjab = penjab,
                    jadwalRaw = jadwalRaw,
                    jadwalKode = kodeJadwal,
                    jadwalCatatan = catatanJadwal,
                    aktivitasTerakhir = formatAktivitas(aktivitasRaw),
                    limit = parseNumber(limitRaw),
                    saldo = parseNumber(saldoRaw)
                )
            )
        }

        val grandTotal = if (tableTotals.isNotEmpty()) {
            tableTotals.sum()
        } else {
            items.sumOf { it.saldo }
        }

        return ParsedReport(reportTitle, items, grandTotal)
    }

    private fun isNumericOnly(text: String): Boolean {
        val cleaned = text.trim()
        if (cleaned.isEmpty()) return false
        val stripped = cleaned.replace(".", "").replace(",", "").replace("-", "").replace("+", "")
        return stripped.isNotEmpty() && stripped.all { it.isDigit() }
    }

    private fun readZipEntries(file: File): Map<String, ByteArray> {
        val map = mutableMapOf<String, ByteArray>()
        ZipInputStream(file.inputStream().buffered()).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                if (!entry.isDirectory) {
                    map[entry.name] = zis.readBytes()
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        return map
    }

    private fun parseRelationships(xmlBytes: ByteArray): Map<String, String> {
        val map = mutableMapOf<String, String>()
        val parser = createParser(xmlBytes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "Relationship") {
                val id = parser.getAttributeValue(null, "Id")
                val target = parser.getAttributeValue(null, "Target")
                if (id != null && target != null) {
                    map[id] = target
                }
            }
            event = parser.next()
        }
        return map
    }

    private fun parseWorkbookSheets(xmlBytes: ByteArray, relMap: Map<String, String>): List<SheetInfo> {
        val sheets = mutableListOf<SheetInfo>()
        val parser = createParser(xmlBytes)
        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG && parser.name == "sheet") {
                val name = parser.getAttributeValue(null, "name") ?: "Sheet"
                val rId = parser.getAttributeValue("http://schemas.openxmlformats.org/officeDocument/2006/relationships", "id")
                    ?: parser.getAttributeValue(null, "r:id")
                val target = rId?.let { relMap[it] }
                if (target != null) {
                    sheets.add(SheetInfo(name, target))
                }
            }
            event = parser.next()
        }
        return sheets
    }

    private fun parseSharedStrings(xmlBytes: ByteArray): List<String> {
        val strings = mutableListOf<String>()
        val parser = createParser(xmlBytes)
        var event = parser.eventType
        var insideSi = false
        val sb = StringBuilder()

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    if (parser.name == "si") {
                        insideSi = true
                        sb.clear()
                    } else if (insideSi && parser.name == "t") {
                        sb.append(parser.nextText())
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "si") {
                        strings.add(sb.toString())
                        insideSi = false
                    }
                }
            }
            event = parser.next()
        }
        return strings
    }

    private fun parseWorksheetRows(xmlBytes: ByteArray, sharedStrings: List<String>): List<RowData> {
        val rows = mutableListOf<RowData>()
        val parser = createParser(xmlBytes)
        var event = parser.eventType
        var currentRow = RowData()
        var currentColIndex = -1
        var currentCellType: String? = null

        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> {
                    when (parser.name) {
                        "row" -> currentRow = RowData()
                        "c" -> {
                            val ref = parser.getAttributeValue(null, "r").orEmpty()
                            currentColIndex = cellRefToColIndex(ref)
                            currentCellType = parser.getAttributeValue(null, "t")
                        }
                        "v" -> {
                            val rawVal = parser.nextText()
                            val resolved = when (currentCellType) {
                                "s" -> rawVal.toIntOrNull()?.let { sharedStrings.getOrNull(it) } ?: rawVal
                                "b" -> if (rawVal == "1") "TRUE" else "FALSE"
                                else -> rawVal
                            }
                            if (currentColIndex >= 0) {
                                currentRow[currentColIndex] = resolved
                            }
                        }
                        "t" -> {
                            if (currentCellType == "inlineStr" && currentColIndex >= 0) {
                                currentRow[currentColIndex] = parser.nextText()
                            }
                        }
                    }
                }
                XmlPullParser.END_TAG -> {
                    if (parser.name == "row") {
                        rows.add(currentRow)
                    }
                }
            }
            event = parser.next()
        }
        return rows
    }

    private fun createParser(xmlBytes: ByteArray): XmlPullParser {
        val factory = XmlPullParserFactory.newInstance()
        factory.isNamespaceAware = true
        return factory.newPullParser().apply {
            setInput(ByteArrayInputStream(xmlBytes), "UTF-8")
        }
    }

    private fun cellRefToColIndex(ref: String): Int {
        var col = 0
        for (ch in ref) {
            if (ch in 'A'..'Z') {
                col = col * 26 + (ch - 'A' + 1)
            } else if (ch in 'a'..'z') {
                col = col * 26 + (ch - 'a' + 1)
            } else {
                break
            }
        }
        return col - 1
    }

    private fun splitJadwal(raw: String): Pair<String, String> {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return "-" to ""
        val firstSpace = trimmed.indexOf(' ')
        return if (firstSpace == -1) {
            trimmed to ""
        } else {
            val kode = trimmed.substring(0, firstSpace).trim()
            val catatan = trimmed.substring(firstSpace + 1).trim()
            kode to catatan
        }
    }

    private fun formatAktivitas(raw: String): String {
        val numeric = raw.toDoubleOrNull() ?: return raw
        if (numeric in 20000.0..100000.0) {
            val millis = ((numeric - 25569.0) * 86400.0 * 1000.0).roundToLong()
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = millis
            }
            val sdf = SimpleDateFormat("dd/MM/yyyy HH.mm", Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(cal.time)
        }
        return raw
    }

    private fun parseNumber(raw: String): Long {
        val cleaned = raw.trim()
        if (cleaned.isEmpty() || cleaned == "-") return 0L
        cleaned.toDoubleOrNull()?.let { return it.roundToLong() }
        val normalized = cleaned.replace(".", "").replace(",", ".")
        return normalized.toDoubleOrNull()?.roundToLong() ?: 0L
    }
}
