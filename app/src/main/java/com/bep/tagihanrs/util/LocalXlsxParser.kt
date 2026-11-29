package com.bep.tagihanrs.util

import com.bep.tagihanrs.model.LocalColumnValue
import com.bep.tagihanrs.model.LocalExcelItem
import com.bep.tagihanrs.model.LocalParsedSheet
import com.bep.tagihanrs.model.SheetInfo
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.ByteArrayInputStream
import java.io.File
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.TimeZone
import java.util.zip.ZipInputStream
import kotlin.math.roundToLong

object LocalXlsxParser {

    private class RowData {
        private val cells = mutableMapOf<Int, String>()

        operator fun get(colIndex: Int): String? = cells[colIndex]

        operator fun set(colIndex: Int, value: String) {
            cells[colIndex] = value
        }

        val keys: Set<Int>
            get() = cells.keys

        val values: Collection<String>
            get() = cells.values
    }

    fun getSheets(xlsxFile: File): List<SheetInfo> {
        return XlsxParser.getSheets(xlsxFile)
    }

    fun parseSheet(xlsxFile: File, sheet: SheetInfo, menuType: Int): LocalParsedSheet {
        val entries = readZipEntries(xlsxFile)
        val sharedStrings = entries["xl/sharedStrings.xml"]?.let { parseSharedStrings(it) } ?: emptyList()

        val cleanTarget = sheet.targetPath.removePrefix("/")
        val normalizedPath = if (cleanTarget.startsWith("xl/")) cleanTarget else "xl/$cleanTarget"

        val sheetBytes = entries[normalizedPath]
            ?: throw IllegalStateException("Sheet '${sheet.name}' tidak ditemukan.")

        val rows = parseWorksheetRows(sheetBytes, sharedStrings)
        if (rows.isEmpty()) {
            return LocalParsedSheet(sheet.name, emptyList(), 0L, false)
        }

        val headerRowIndex = findHeaderRowIndex(rows)
        val headerRow = rows[headerRowIndex]

        val maxCol = rows.maxOfOrNull { it.keys.maxOrNull() ?: 0 } ?: 0
        val headers = (0..maxCol).map { col ->
            headerRow[col].orEmpty().trim().ifBlank { "Kolom ${col + 1}" }
        }

        val idxNo = findColumnIndex(headers, listOf("NO", "NO.", "URUT"))
        val idxId = findColumnIndex(headers, listOf("ID", "KODE", "ID RS", "KODE RS", "ID RESELLER", "KODE RESELLER", "MEMBER"))
        val idxNama = findColumnIndex(headers, listOf("NAMA TOKO", "NAMA RS", "NAMA RESELLER", "RESELLER", "NAMA", "OUTLET", "MITRA"))
        val idxUpline = findColumnIndex(headers, listOf("UPLINE", "KODE UPLINE", "DEALER", "MD", "INDUK"))
        val idxPenjab = findColumnIndex(headers, listOf("PENJAB", "SALES", "MARKETING", "CANVASER", "ADMIN"))
        val idxPhone = findColumnIndex(headers, listOf("NO TELP", "NO. TELP", "TELP", "NO HP", "NO. HP", "HP", "PENGIRIM", "NO PENGIRIM", "SENDER", "TUJUAN", "MSISDN", "WHATSAPP", "WA", "NOMOR"))
        val idxStatus = findColumnIndex(headers, listOf("SUS", "SUSPEND", "STATUS", "TIPE", "JENIS", "AKTIF", "BANK"))
        val idxJadwal = findColumnIndex(headers, listOf("KETERANGAN / JADWAL", "KETERANGAN", "JADWAL", "KET", "BERITA", "DESKRIPSI"))
        val idxLimit = findColumnIndex(headers, listOf("LIMIT SALDO", "LIMIT", "PLAFON"))
        val idxTanggal = findColumnIndex(headers, listOf("AKTIF TERAKHIR", "TANGGAL", "TGL", "WAKTU", "JAM", "AKTIVITAS", "UPDATE", "CREATED", "LAST"))

        val idxNominal: Int
        val idxSaldoAkhir: Int
        if (menuType == 3) {
            idxNominal = findColumnIndex(headers, listOf("JUMLAH", "NOMINAL", "DEPOSIT", "DEPO", "MUTASI", "KREDIT", "NILAI"))
            idxSaldoAkhir = findColumnIndex(headers, listOf("SALDO AKHIR", "SISA SALDO", "SALDO SESUDAH", "SALDO"))
        } else {
            idxNominal = findColumnIndex(headers, listOf("SALDO", "SALDO RS", "NOMINAL", "JUMLAH", "DEPOSIT", "DEPO", "KREDIT", "NILAI", "TOTAL"))
            idxSaldoAkhir = -1
        }

        val mappedIndices = setOf(
            idxNo, idxId, idxNama, idxUpline, idxPenjab,
            idxPhone, idxStatus, idxJadwal, idxLimit, idxTanggal, idxNominal, idxSaldoAkhir
        ).filter { it >= 0 }.toSet()

        val items = mutableListOf<LocalExcelItem>()
        val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

        for (r in (headerRowIndex + 1) until rows.size) {
            val row = rows[r]
            if (row.values.all { it.isBlank() }) continue

            val isSummaryRow = row.values.any {
                it.equals("TOTAL", ignoreCase = true) ||
                    it.contains("TOTAL SALDO", ignoreCase = true) ||
                    it.contains("TOTAL DEPOSIT", ignoreCase = true) ||
                    it.contains("GRAND TOTAL", ignoreCase = true)
            }
            if (isSummaryRow) continue

            val noVal = getCell(row, idxNo)
            val idVal = getCell(row, idxId)
            var namaVal = getCell(row, idxNama)
            val uplineVal = getCell(row, idxUpline)
            val penjabVal = getCell(row, idxPenjab)
            var phoneVal = formatPhoneCell(getCell(row, idxPhone))
            val statusVal = getCell(row, idxStatus)
            val jadwalVal = getCell(row, idxJadwal)
            val tanggalVal = formatDateCell(getCell(row, idxTanggal), includeSeconds = (menuType == 3))

            val limitRaw = getCell(row, idxLimit)
            val hasLimit = idxLimit >= 0 && limitRaw.isNotBlank() && parseNumberOrNull(limitRaw) != null
            val limitVal = if (hasLimit) parseNumberOrNull(limitRaw) ?: 0L else 0L

            val nominalRaw = getCell(row, idxNominal)
            val hasNominal = idxNominal >= 0 && nominalRaw.isNotBlank() && parseNumberOrNull(nominalRaw) != null
            val nominalVal = if (hasNominal) parseNumberOrNull(nominalRaw) ?: 0L else 0L

            val saldoAkhirRaw = getCell(row, idxSaldoAkhir)
            val hasSaldoAkhir = idxSaldoAkhir >= 0 && saldoAkhirRaw.isNotBlank() && parseNumberOrNull(saldoAkhirRaw) != null
            val saldoAkhirVal = if (hasSaldoAkhir) parseNumberOrNull(saldoAkhirRaw) ?: 0L else 0L

            // Khusus menu Histori Deposit (menuType == 3): hanya ambil DEPOSIT MASUK saja
            if (menuType == 3) {
                if (!hasNominal || nominalVal <= 0L) continue
                val ketLower = "$jadwalVal $statusVal".lowercase()
                if (ketLower.contains("transfer ke ") ||
                    ketLower.contains("kirim ke ") ||
                    ketLower.contains("penarikan") ||
                    ketLower.contains("potong saldo")
                ) {
                    continue
                }
            }

            if (namaVal.isBlank()) {
                namaVal = (0..maxCol).firstNotNullOfOrNull { col ->
                    if (col in mappedIndices) null
                    else getCell(row, col).takeIf { it.any { ch -> ch.isLetter() } }
                }.orEmpty()
            }

            if (phoneVal.isBlank() && menuType == 4) {
                phoneVal = (0..maxCol).firstNotNullOfOrNull { col ->
                    if (col == idxNo || col == idxId || col == idxNominal) null
                    else {
                        val raw = formatPhoneCell(getCell(row, col))
                        if (looksLikeSenderContact(raw)) raw else null
                    }
                }.orEmpty()
            }

            val extras = mutableListOf<LocalColumnValue>()
            for (col in 0..maxCol) {
                if (col in mappedIndices) continue
                val rawCell = getCell(row, col)
                if (rawCell.isBlank()) continue
                val headerName = headers.getOrElse(col) { "Kolom ${col + 1}" }
                val formattedCell = formatExtraValue(headerName, rawCell, numberFormat)
                extras.add(LocalColumnValue(headerName, formattedCell))
            }

            if (namaVal.isBlank() && idVal.isBlank() && phoneVal.isBlank() && extras.isEmpty() && !hasNominal) {
                continue
            }

            val detectedSenderType = detectSenderType(statusVal, phoneVal)

            val searchTarget = if (menuType == 4) {
                "$idVal $namaVal $phoneVal".lowercase()
            } else {
                "$idVal $namaVal".lowercase()
            }

            items.add(
                LocalExcelItem(
                    no = noVal.ifBlank { (items.size + 1).toString() },
                    id = idVal,
                    nama = namaVal.ifBlank { idVal.ifBlank { phoneVal } },
                    upline = uplineVal,
                    penjab = penjabVal,
                    phone = phoneVal,
                    senderType = detectedSenderType,
                    status = statusVal,
                    jadwal = jadwalVal,
                    limit = limitVal,
                    hasLimit = hasLimit,
                    tanggal = tanggalVal,
                    nominal = nominalVal,
                    hasNominal = hasNominal,
                    saldoAkhir = saldoAkhirVal,
                    hasSaldoAkhir = hasSaldoAkhir,
                    extraDetails = extras,
                    searchBlob = searchTarget
                )
            )
        }

        val defaultTitle = when (menuType) {
            2 -> "DATA ALL RESELLER (${sheet.name})"
            3 -> "HISTORI DEPOSIT MASUK (${sheet.name})"
            4 -> "DAFTAR NO. TELP / PENGIRIM (${sheet.name})"
            else -> sheet.name
        }

        val totalNominal = items.sumOf { it.nominal }
        val anyNominal = items.any { it.hasNominal }

        return LocalParsedSheet(
            title = defaultTitle,
            items = items,
            totalNominal = totalNominal,
            hasNominalData = anyNominal
        )
    }

    private fun detectSenderType(statusVal: String, contactVal: String): String {
        val upperStatus = statusVal.trim().uppercase()
        val cleanContact = contactVal.trim()

        if (upperStatus == "WA" || upperStatus.contains("WHATSAPP")) return "WA"
        if (upperStatus == "TELE" || upperStatus.contains("TELEGRAM") || upperStatus == "TG") return "TELE"

        val digits = cleanContact.filter { it.isDigit() }
        if (digits.startsWith("08") || digits.startsWith("628")) {
            return "WA"
        }
        if (cleanContact.startsWith("@") || (digits.length in 7..12 && digits == cleanContact)) {
            return "TELE"
        }
        return "LAINNYA"
    }

    private fun findHeaderRowIndex(rows: List<RowData>): Int {
        val keywords = listOf(
            "ID", "KODE", "NAMA", "RESELLER", "TOKO", "SALDO",
            "DEPOSIT", "NOMINAL", "JUMLAH", "PENGIRIM", "TELP", "HP", "UPLINE", "KETERANGAN"
        )
        val limit = minOf(12, rows.size)
        var bestRow = 0
        var bestScore = -1

        for (i in 0 until limit) {
            val row = rows[i]
            var score = 0
            for (cell in row.values) {
                val upper = cell.trim().uppercase()
                if (keywords.any { kw -> upper == kw || upper.contains(kw) }) {
                    score++
                }
            }
            if (score > bestScore) {
                bestScore = score
                bestRow = i
            }
        }
        return if (bestScore > 0) bestRow else 0
    }

    private fun findColumnIndex(headers: List<String>, candidates: List<String>): Int {
        for (candidate in candidates) {
            val exact = headers.indexOfFirst { it.equals(candidate, ignoreCase = true) }
            if (exact >= 0) return exact
        }
        for (candidate in candidates) {
            if (candidate.length < 3) continue
            val partial = headers.indexOfFirst { it.contains(candidate, ignoreCase = true) }
            if (partial >= 0) return partial
        }
        return -1
    }

    private fun getCell(row: RowData, index: Int): String {
        return if (index >= 0) row[index].orEmpty().trim() else ""
    }

    private fun formatPhoneCell(raw: String): String {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.contains("E+", ignoreCase = true) || trimmed.endsWith(".0")) {
            val asLong = trimmed.toDoubleOrNull()?.roundToLong()
            if (asLong != null) {
                val str = asLong.toString()
                return if (str.startsWith("8") && str.length in 9..13) "0$str" else str
            }
        }
        if (trimmed.all { it.isDigit() } && trimmed.startsWith("8") && trimmed.length in 9..13) {
            return "0$trimmed"
        }
        return trimmed
    }

    private fun looksLikeSenderContact(text: String): Boolean {
        if (text.startsWith("@") && text.length >= 4) return true
        val digits = text.filter { it.isDigit() }
        return digits.length in 7..15
    }

    private fun formatDateCell(raw: String, includeSeconds: Boolean = false): String {
        val numeric = raw.toDoubleOrNull() ?: return raw
        if (numeric in 20000.0..100000.0) {
            val millis = ((numeric - 25569.0) * 86400.0 * 1000.0).roundToLong()
            val cal = Calendar.getInstance(TimeZone.getTimeZone("UTC")).apply {
                timeInMillis = millis
            }
            val pattern = if (includeSeconds) "dd/MM/yy HH.mm.ss" else "dd/MM/yyyy HH.mm"
            val sdf = SimpleDateFormat(pattern, Locale.US).apply {
                timeZone = TimeZone.getTimeZone("UTC")
            }
            return sdf.format(cal.time)
        }
        return raw
    }

    private fun formatExtraValue(header: String, raw: String, nf: NumberFormat): String {
        val upperHeader = header.uppercase()
        if (upperHeader.contains("TGL") ||
            upperHeader.contains("TANGGAL") ||
            upperHeader.contains("WAKTU") ||
            upperHeader.contains("AKTIF") ||
            upperHeader.contains("TERAKHIR") ||
            upperHeader.contains("AKTIVITAS") ||
            upperHeader.contains("UPDATE")
        ) {
            return formatDateCell(raw)
        }
        if (upperHeader.contains("HP") || upperHeader.contains("TELP") || upperHeader.contains("PENGIRIM")) {
            return formatPhoneCell(raw)
        }
        val num = parseNumberOrNull(raw)
        if (num != null && (upperHeader.contains("LIMIT") || upperHeader.contains("HARGA") || upperHeader.contains("SALDO") || upperHeader.contains("DEBIT") || upperHeader.contains("KREDIT"))) {
            return nf.format(num)
        }
        return raw
    }

    private fun parseNumberOrNull(raw: String): Long? {
        val cleaned = raw.trim().replace("Rp", "", ignoreCase = true).trim()
        if (cleaned.isEmpty() || cleaned == "-") return null
        cleaned.toDoubleOrNull()?.let { return it.roundToLong() }
        val normalized = cleaned.replace(".", "").replace(",", ".")
        return normalized.toDoubleOrNull()?.roundToLong()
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
}
