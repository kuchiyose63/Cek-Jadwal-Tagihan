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

    private enum class SectionMode {
        JADWAL,
        BELUM_TUNTAS
    }

    private class RowData {
        private val cells = mutableMapOf<Int, String>()

        operator fun get(colIndex: Int): String? = cells[colIndex]

        operator fun set(colIndex: Int, value: String) {
            cells[colIndex] = value
        }

        val values: Collection<String>
            get() = cells.values

        val nonBlankEntries: List<Pair<Int, String>>
            get() = cells.entries
                .filter { it.value.isNotBlank() }
                .sortedBy { it.key }
                .map { it.key to it.value.trim() }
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
            return ParsedReport(
                jadwalTitle = "DATA KOSONG",
                jadwalItems = emptyList(),
                jadwalTotal = 0L,
                belumTuntasTitle = "BELUM TUNTAS",
                belumTuntasItems = emptyList(),
                belumTuntasTotal = 0L
            )
        }

        val jadwalTitle = rows.firstOrNull { row ->
            row.values.any { it.contains("TAGIHAN TANGGAL", ignoreCase = true) }
        }?.values?.firstOrNull { it.isNotBlank() }
            ?: rows.firstOrNull()?.values?.firstOrNull { it.isNotBlank() }
            ?: sheet.name

        var belumTuntasTitle = "BELUM TUNTAS & RS SUSPEND/ZERO"

        val jadwalItems = mutableListOf<TagihanItem>()
        val jadwalTotals = mutableListOf<Long>()

        val belumTuntasItems = mutableListOf<TagihanItem>()
        val belumTuntasTotals = mutableListOf<Long>()

        var mode = SectionMode.JADWAL
        var currentBelumTuntasSales = ""

        // Indeks kolom default untuk tabel BELUM TUNTAS (diperbarui dinamis saat membaca header)
        var btColNo = 0
        var btColId = 1
        var btColUpline = 2
        var btColNamaToko = 3
        var btColLimit = 4
        var btColSaldo = 5
        var btColPenjab = 6
        var btColJadwal = 7
        var btColAktivitas = 8
        var btColKeterangan = -1
        var btColKeteranganTelp = -1

        for (row in rows) {
            if (row.values.all { it.isBlank() }) continue

            val col0 = row[0].orEmpty().trim()
            val col1 = row[1].orEmpty().trim()
            val isDataSusRow = col1.equals("TRUE", ignoreCase = true) || col1.equals("FALSE", ignoreCase = true)

            // 1. Deteksi banner judul bagian (BELUM TUNTAS vs TAGIHAN TANGGAL)
            if (!isDataSusRow) {
                val belumTuntasBanner = row.values.firstOrNull {
                    it.contains("BELUM TUNTAS", ignoreCase = true) ||
                        it.contains("RS SUSPEND", ignoreCase = true) ||
                        it.contains("SUSPEND/ZERO", ignoreCase = true)
                }
                if (belumTuntasBanner != null) {
                    mode = SectionMode.BELUM_TUNTAS
                    belumTuntasTitle = belumTuntasBanner.trim()
                    continue
                }

                val isJadwalBanner = row.values.any {
                    it.contains("TAGIHAN TANGGAL", ignoreCase = true)
                }
                if (isJadwalBanner) {
                    mode = SectionMode.JADWAL
                    continue
                }
            }

            // 2. Deteksi baris header kolom
            val isHeaderRow = row.values.any { it.equals("NAMA TOKO", ignoreCase = true) } ||
                (col0.equals("NO", ignoreCase = true) && (col1.equals("SUS", ignoreCase = true) || col1.equals("ID", ignoreCase = true)))

            if (isHeaderRow) {
                if (col1.equals("SUS", ignoreCase = true)) {
                    mode = SectionMode.JADWAL
                } else {
                    mode = SectionMode.BELUM_TUNTAS
                    btColKeterangan = -1
                    btColKeteranganTelp = -1
                    for ((idx, label) in row.nonBlankEntries) {
                        val upper = label.trim().uppercase()
                        when {
                            upper == "NO" -> btColNo = idx
                            upper == "ID" -> btColId = idx
                            upper == "UPLINE" -> btColUpline = idx
                            upper == "NAMA TOKO" -> btColNamaToko = idx
                            upper == "LIMIT" -> btColLimit = idx
                            upper == "SALDO" -> btColSaldo = idx
                            upper == "PENJAB" -> btColPenjab = idx
                            upper == "JADWAL" -> btColJadwal = idx
                            upper.contains("AKTIVITAS") || upper.contains("AKTIFITAS") -> btColAktivitas = idx
                            upper.contains("KETERANGAN") && (upper.contains("TELP") || upper.contains("TLP")) -> btColKeteranganTelp = idx
                            upper == "KETERANGAN" || (upper.contains("KETERANGAN") && !upper.contains("TELP") && !upper.contains("TLP")) -> btColKeterangan = idx
                        }
                    }
                }
                continue
            }

            // 3. Proses baris sesuai bagian aktif
            if (mode == SectionMode.JADWAL) {
                val isTotalRow = row.values.any { it.equals("TOTAL TAGIHAN", ignoreCase = true) }
                if (isTotalRow) {
                    val totalColJ = row[9].orEmpty().trim()
                    if (totalColJ.isNotBlank()) {
                        jadwalTotals.add(parseNumber(totalColJ))
                    }
                    continue
                }

                if (!isDataSusRow) continue

                val upline = row[2].orEmpty().trim()
                val id = row[3].orEmpty().trim()
                val namaToko = row[4].orEmpty().trim()
                val penjab = row[5].orEmpty().trim()
                val jadwalRaw = row[6].orEmpty().trim()
                val aktivitasRaw = row[7].orEmpty().trim()
                val limitRaw = row[8].orEmpty().trim()
                val saldoRaw = row[9].orEmpty().trim()

                if (isNumericOnly(penjab)) continue
                if (namaToko.isBlank() && id.isBlank()) continue

                val (kodeJadwal, catatanJadwal) = splitJadwal(jadwalRaw)

                jadwalItems.add(
                    TagihanItem(
                        no = col0.ifBlank { (jadwalItems.size + 1).toString() },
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
            } else {
                // Bagian BELUM TUNTAS & RS SUSPEND/ZERO
                val isTotalRow = row.values.any { it.equals("TOTAL TAGIHAN", ignoreCase = true) }
                if (isTotalRow) {
                    val totalSaldo = row[btColSaldo].orEmpty().trim()
                    if (totalSaldo.isNotBlank()) {
                        belumTuntasTotals.add(parseNumber(totalSaldo))
                    }
                    continue
                }

                // Deteksi baris sub-judul nama sales (misal baris cyan berisi "ADI", "AGUS", "AZIZ HERU")
                val entriesNonBlank = row.nonBlankEntries
                if (entriesNonBlank.size == 1) {
                    val singleText = entriesNonBlank[0].second
                    if (singleText.any { it.isLetter() } &&
                        !singleText.equals("NIHIL", ignoreCase = true) &&
                        !singleText.equals("CLEAR", ignoreCase = true)
                    ) {
                        currentBelumTuntasSales = singleText
                    }
                    continue
                }

                val noVal = row[btColNo].orEmpty().trim()
                val id = row[btColId].orEmpty().trim()
                val upline = row[btColUpline].orEmpty().trim()
                val namaToko = row[btColNamaToko].orEmpty().trim()
                val limitRaw = row[btColLimit].orEmpty().trim()
                val saldoRaw = row[btColSaldo].orEmpty().trim()
                val penjabCell = row[btColPenjab].orEmpty().trim()
                val jadwalRaw = row[btColJadwal].orEmpty().trim()
                val aktivitasRaw = row[btColAktivitas].orEmpty().trim()
                val keteranganVal = if (btColKeterangan >= 0) row[btColKeterangan].orEmpty().trim() else ""
                val keteranganTelpVal = if (btColKeteranganTelp >= 0) row[btColKeteranganTelp].orEmpty().trim() else ""

                if (namaToko.isBlank() && id.isBlank()) continue

                val resolvedPenjab = when {
                    penjabCell.isNotBlank() && !isNumericOnly(penjabCell) -> penjabCell
                    currentBelumTuntasSales.isNotBlank() -> currentBelumTuntasSales
                    else -> "-"
                }

                val (kodeJadwal, catatanJadwal) = splitJadwal(jadwalRaw)

                belumTuntasItems.add(
                    TagihanItem(
                        no = noVal.ifBlank { (belumTuntasItems.size + 1).toString() },
                        isSuspended = false,
                        upline = upline,
                        id = id,
                        namaToko = namaToko,
                        penjab = resolvedPenjab,
                        jadwalRaw = jadwalRaw,
                        jadwalKode = kodeJadwal,
                        jadwalCatatan = catatanJadwal,
                        aktivitasTerakhir = formatAktivitas(aktivitasRaw),
                        limit = parseNumber(limitRaw),
                        saldo = parseNumber(saldoRaw),
                        keterangan = keteranganVal,
                        keteranganTelp = keteranganTelpVal
                    )
                )
            }
        }

        val grandTotalJadwal = if (jadwalTotals.isNotEmpty()) {
            jadwalTotals.sum()
        } else {
            jadwalItems.sumOf { it.saldo }
        }

        val grandTotalBelumTuntas = if (belumTuntasTotals.isNotEmpty()) {
            belumTuntasTotals.sum()
        } else {
            belumTuntasItems.sumOf { it.saldo }
        }

        return ParsedReport(
            jadwalTitle = jadwalTitle,
            jadwalItems = jadwalItems,
            jadwalTotal = grandTotalJadwal,
            belumTuntasTitle = belumTuntasTitle,
            belumTuntasItems = belumTuntasItems,
            belumTuntasTotal = grandTotalBelumTuntas
        )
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
