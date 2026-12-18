package com.bep.tagihanrs.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.bep.tagihanrs.databinding.BottomSheetDetailBinding
import com.bep.tagihanrs.model.LocalExcelItem
import com.bep.tagihanrs.model.TagihanItem
import com.bep.tagihanrs.util.FollowUpNote
import com.bep.tagihanrs.util.FollowUpRecapItem
import com.bep.tagihanrs.util.FollowUpStorage
import com.google.android.material.bottomsheet.BottomSheetBehavior
import com.google.android.material.bottomsheet.BottomSheetDialog
import java.text.NumberFormat
import java.util.Locale

object DetailBottomSheet {

    fun show(
        context: Context,
        targetId: String,
        fallbackName: String,
        fallbackUpline: String,
        fallbackPenjab: String,
        tagihanItem: TagihanItem?,
        allRsItems: List<LocalExcelItem>,
        depoItems: List<LocalExcelItem>,
        pengirimItems: List<LocalExcelItem>,
        onStateChanged: (() -> Unit)? = null
    ) {
        val dialog = BottomSheetDialog(context)
        val binding = BottomSheetDetailBinding.inflate(LayoutInflater.from(context))
        dialog.setContentView(binding.root)

        dialog.behavior.apply {
            state = BottomSheetBehavior.STATE_EXPANDED
            skipCollapsed = true
        }

        val nf = NumberFormat.getNumberInstance(Locale("in", "ID"))
        val cleanId = targetId.trim()

        val matchedMaster = if (cleanId.isNotEmpty()) {
            allRsItems.firstOrNull { it.id.equals(cleanId, ignoreCase = true) }
        } else {
            allRsItems.firstOrNull { it.nama.equals(fallbackName.trim(), ignoreCase = true) }
        }

        val matchedDepos = if (cleanId.isNotEmpty()) {
            depoItems.filter { it.id.equals(cleanId, ignoreCase = true) }
        } else {
            depoItems.filter { it.nama.equals(fallbackName.trim(), ignoreCase = true) }
        }

        val matchedContacts = if (cleanId.isNotEmpty()) {
            pengirimItems.filter { it.id.equals(cleanId, ignoreCase = true) }
        } else {
            pengirimItems.filter { it.nama.equals(fallbackName.trim(), ignoreCase = true) }
        }

        val resolvedId = cleanId.ifBlank { matchedMaster?.id.orEmpty() }
        val resolvedName = when {
            tagihanItem != null && tagihanItem.namaToko.isNotBlank() -> tagihanItem.namaToko
            matchedMaster != null && matchedMaster.nama.isNotBlank() -> matchedMaster.nama
            fallbackName.isNotBlank() -> fallbackName
            else -> resolvedId.ifBlank { "DETAIL AKUN" }
        }
        val resolvedUpline = listOfNotNull(
            tagihanItem?.upline?.takeIf { it.isNotBlank() },
            matchedMaster?.upline?.takeIf { it.isNotBlank() },
            fallbackUpline.takeIf { it.isNotBlank() }
        ).firstOrNull() ?: "-"

        val resolvedPenjab = listOfNotNull(
            tagihanItem?.penjab?.takeIf { it.isNotBlank() && it != "-" },
            matchedMaster?.penjab?.takeIf { it.isNotBlank() && it != "-" },
            fallbackPenjab.takeIf { it.isNotBlank() && it != "-" }
        ).firstOrNull() ?: "-"

        val resolvedSaldo: Long? = when {
            tagihanItem != null -> tagihanItem.saldo
            matchedMaster != null && matchedMaster.hasNominal -> matchedMaster.nominal
            else -> null
        }

        val resolvedLimit: Long? = when {
            tagihanItem != null -> tagihanItem.limit
            matchedMaster != null && matchedMaster.hasLimit -> matchedMaster.limit
            else -> null
        }

        val resolvedJadwal = when {
            tagihanItem != null && tagihanItem.jadwalRaw.isNotBlank() -> tagihanItem.jadwalRaw
            matchedMaster != null && matchedMaster.jadwal.isNotBlank() -> matchedMaster.jadwal
            else -> "-"
        }

        val resolvedAktivitas = when {
            tagihanItem != null && tagihanItem.aktivitasTerakhir.isNotBlank() -> tagihanItem.aktivitasTerakhir
            matchedMaster != null && matchedMaster.tanggal.isNotBlank() -> matchedMaster.tanggal
            else -> "-"
        }

        val isSuspended = tagihanItem?.isSuspended == true ||
            matchedMaster?.status.equals("TRUE", ignoreCase = true) ||
            matchedMaster?.status?.contains("SUSPEND", ignoreCase = true) == true

        val firstWaPhone = matchedContacts.firstOrNull { it.senderType == "WA" }?.phone.orEmpty()

        // Tampilkan Header & Ringkasan
        binding.tvDetailHeader.text = if (resolvedId.isNotBlank() && !resolvedId.equals(resolvedName, true)) {
            "$resolvedId • $resolvedName"
        } else {
            resolvedName
        }
        binding.tvDetailSub.text = "Upline: $resolvedUpline  |  Penjab: $resolvedPenjab"

        binding.tvDetailSaldo.text = if (resolvedSaldo != null) "Rp ${nf.format(resolvedSaldo)}" else "-"
        binding.tvDetailSaldo.setTextColor(
            if ((resolvedSaldo ?: 0L) < 0) Color.parseColor("#DC2626") else Color.parseColor("#0F766E")
        )

        binding.tvDetailLimit.text = if (resolvedLimit != null) "Rp ${nf.format(resolvedLimit)}" else "-"

        val latestDepo = matchedDepos.firstOrNull()
        binding.tvDetailLastDepo.text = if (latestDepo != null) {
            val nomStr = if (latestDepo.hasNominal) "Rp ${nf.format(latestDepo.nominal)}" else ""
            val tglStr = if (latestDepo.tanggal.isNotBlank()) " (${latestDepo.tanggal})" else ""
            "$nomStr$tglStr".ifBlank { "-" }
        } else {
            "-"
        }

        binding.tvDetailJadwal.text = "Jadwal: $resolvedJadwal"
        binding.tvDetailAktivitas.text = "Aktif: $resolvedAktivitas"
        binding.tvDetailSuspend.visibility = if (isSuspended) View.VISIBLE else View.GONE

        val ketLines = mutableListOf<String>()
        if (tagihanItem != null && tagihanItem.jadwalCatatan.isNotBlank()) {
            ketLines.add("Catatan Jadwal: ${tagihanItem.jadwalCatatan}")
        }
        if (tagihanItem != null && tagihanItem.keterangan.isNotBlank()) {
            ketLines.add("Keterangan: ${tagihanItem.keterangan}")
        }
        if (tagihanItem != null && tagihanItem.keteranganTelp.isNotBlank()) {
            ketLines.add("Keterangan Telp: ${tagihanItem.keteranganTelp}")
        }

        if (ketLines.isNotEmpty()) {
            binding.tvDetailKeterangan.visibility = View.VISIBLE
            binding.tvDetailKeterangan.text = ketLines.joinToString("\n")
        } else {
            binding.tvDetailKeterangan.visibility = View.GONE
        }

        // Tombol Rekap Follow-Up (Toggle Tambah / Hapus)
        val recapKey = resolvedId.ifBlank { resolvedName }
        fun refreshRecapButton() {
            val inRecap = FollowUpStorage.isInRecap(context, recapKey)
            if (inRecap) {
                binding.btnToggleRecap.text = "✓ Tersimpan di Rekap Follow-Up (Hapus)"
                binding.btnToggleRecap.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#15803D"))
            } else {
                binding.btnToggleRecap.text = "+ Tambah ke Rekap Follow-Up"
                binding.btnToggleRecap.backgroundTintList = ColorStateList.valueOf(Color.parseColor("#0F766E"))
            }
        }
        refreshRecapButton()

        binding.btnToggleRecap.setOnClickListener {
            if (FollowUpStorage.isInRecap(context, recapKey)) {
                FollowUpStorage.removeFromRecap(context, recapKey)
                Toast.makeText(context, "Dihapus dari Rekap Follow-Up", Toast.LENGTH_SHORT).show()
            } else {
                FollowUpStorage.addOrUpdateRecap(
                    context,
                    FollowUpRecapItem(
                        rsId = recapKey,
                        namaToko = resolvedName,
                        upline = resolvedUpline,
                        penjab = resolvedPenjab,
                        saldo = resolvedSaldo ?: 0L,
                        limit = resolvedLimit ?: 0L,
                        jadwal = resolvedJadwal,
                        waPhone = firstWaPhone,
                        latestNote = FollowUpStorage.getLatestNoteText(context, recapKey).orEmpty(),
                        addedAt = ""
                    )
                )
                Toast.makeText(context, "Ditambahkan ke Rekap Follow-Up", Toast.LENGTH_SHORT).show()
            }
            refreshRecapButton()
            onStateChanged?.invoke()
        }

        // Bagian 1: Catatan Hasil Follow-Up
        fun renderFollowUpNotes() {
            val notes = FollowUpStorage.getNotes(context, recapKey)
            binding.containerFollowUpNotes.removeAllViews()
            if (notes.isEmpty()) {
                binding.tvEmptyFollowUpNotes.visibility = View.VISIBLE
            } else {
                binding.tvEmptyFollowUpNotes.visibility = View.GONE
                for (note in notes) {
                    binding.containerFollowUpNotes.addView(
                        createNoteRowView(context, note) {
                            FollowUpStorage.deleteNote(context, recapKey, note.noteId)
                            renderFollowUpNotes()
                            onStateChanged?.invoke()
                        }
                    )
                }
            }
        }
        renderFollowUpNotes()

        binding.btnAddFollowUpNote.setOnClickListener {
            showAddNoteDialog(context, recapKey, resolvedName) {
                renderFollowUpNotes()
                onStateChanged?.invoke()
            }
        }

        // Bagian 2: Kontak Pengirim (WA & Tele)
        binding.tvContactSectionTitle.text = "Nomor Pengirim Terdaftar (${matchedContacts.size}):"
        binding.containerContacts.removeAllViews()
        if (matchedContacts.isEmpty()) {
            binding.tvEmptyContacts.visibility = View.VISIBLE
        } else {
            binding.tvEmptyContacts.visibility = View.GONE
            for (contact in matchedContacts) {
                if (contact.phone.isBlank()) continue
                binding.containerContacts.addView(createContactRowView(context, contact))
            }
        }

        // Bagian 3: Tabel Riwayat Mutasi Deposit Masuk (Tanggal | Jumlah | Saldo Akhir | Keterangan)
        binding.tvDepoSectionTitle.text = "Riwayat Mutasi Deposit Masuk (${matchedDepos.size}):"
        binding.tableDepositRows.removeAllViews()
        if (matchedDepos.isEmpty()) {
            binding.scrollDepositTable.visibility = View.GONE
            binding.tvEmptyDeposits.visibility = View.VISIBLE
        } else {
            binding.scrollDepositTable.visibility = View.VISIBLE
            binding.tvEmptyDeposits.visibility = View.GONE
            binding.tableDepositRows.addView(createDepositTableHeader(context))
            matchedDepos.take(20).forEachIndexed { idx, depo ->
                binding.tableDepositRows.addView(createDepositTableRow(context, depo, idx, nf))
            }
        }

        // Bagian 4: Detail Master RS jika tersedia
        if (matchedMaster != null) {
            val lines = mutableListOf<String>()
            if (matchedMaster.status.isNotBlank()) lines.add("Status: ${matchedMaster.status}")
            if (matchedMaster.jadwal.isNotBlank()) lines.add("Keterangan / Jadwal: ${matchedMaster.jadwal}")
            if (matchedMaster.tanggal.isNotBlank()) lines.add("Aktif Terakhir: ${matchedMaster.tanggal}")
            matchedMaster.extraDetails.forEach { extra ->
                lines.add("${extra.header}: ${extra.value}")
            }
            if (lines.isNotEmpty()) {
                binding.layoutMasterSection.visibility = View.VISIBLE
                binding.tvDetailMasterExtra.text = lines.joinToString("\n")
            }
        }

        binding.btnCloseDetail.setOnClickListener { dialog.dismiss() }

        binding.btnCopyId.visibility = if (resolvedId.isNotBlank()) View.VISIBLE else View.GONE
        binding.btnCopyId.setOnClickListener {
            copyText(context, resolvedId, "ID disalin: $resolvedId")
        }

        binding.btnCopySummary.setOnClickListener {
            val latestNote = FollowUpStorage.getLatestNoteText(context, recapKey).orEmpty()
            val summary = buildString {
                if (resolvedId.isNotBlank()) appendLine("ID: $resolvedId")
                appendLine("Nama: $resolvedName")
                if (resolvedUpline != "-") appendLine("Upline: $resolvedUpline")
                if (resolvedPenjab != "-") appendLine("Sales: $resolvedPenjab")
                if (resolvedSaldo != null) appendLine("Saldo/Tagihan: Rp ${nf.format(resolvedSaldo)}")
                if (resolvedLimit != null) appendLine("Limit: Rp ${nf.format(resolvedLimit)}")
                if (resolvedJadwal != "-") appendLine("Jadwal: $resolvedJadwal")
                if (tagihanItem != null && tagihanItem.keterangan.isNotBlank()) {
                    appendLine("Keterangan: ${tagihanItem.keterangan}")
                }
                if (tagihanItem != null && tagihanItem.keteranganTelp.isNotBlank()) {
                    appendLine("Keterangan Telp: ${tagihanItem.keteranganTelp}")
                }
                if (latestNote.isNotBlank()) appendLine("Catatan Follow-Up: $latestNote")
                if (matchedContacts.isNotEmpty()) {
                    val contactsStr = matchedContacts.joinToString(", ") { "${it.phone} (${it.senderType})" }
                    appendLine("Pengirim: $contactsStr")
                }
            }.trim()
            copyText(context, summary, "Ringkasan akun disalin")
        }

        dialog.show()
    }

    private fun showAddNoteDialog(
        context: Context,
        rsId: String,
        rsName: String,
        onSaved: () -> Unit
    ) {
        val dp = context.resources.displayMetrics.density
        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((16 * dp).toInt(), (10 * dp).toInt(), (16 * dp).toInt(), (4 * dp).toInt())
        }

        val input = EditText(context).apply {
            hint = "Contoh: Sudah di-WA / telp, janji transfer sore ini..."
            minLines = 3
            gravity = Gravity.TOP or Gravity.START
        }
        container.addView(input)

        val presets = listOf(
            "Sudah di-WA, menunggu balasan",
            "Janji bayar hari ini",
            "Janji bayar besok",
            "Ditelp tidak diangkat"
        )
        for (preset in presets) {
            val chipBtn = TextView(context).apply {
                text = "+ $preset"
                textSize = 11f
                setTextColor(Color.parseColor("#0F766E"))
                setBackgroundColor(Color.parseColor("#F0FDFA"))
                setPadding((8 * dp).toInt(), (5 * dp).toInt(), (8 * dp).toInt(), (5 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (5 * dp).toInt()
                }
                setOnClickListener {
                    input.setText(preset)
                    input.setSelection(preset.length)
                }
            }
            container.addView(chipBtn)
        }

        AlertDialog.Builder(context)
            .setTitle("Input Catatan Follow-Up ($rsName)")
            .setView(container)
            .setPositiveButton("Simpan") { _, _ ->
                val text = input.text.toString().trim()
                if (text.isNotEmpty()) {
                    FollowUpStorage.addNote(context, rsId, text)
                    Toast.makeText(context, "Catatan follow-up disimpan", Toast.LENGTH_SHORT).show()
                    onSaved()
                }
            }
            .setNegativeButton("Batal", null)
            .show()
    }

    private fun createNoteRowView(
        context: Context,
        note: FollowUpNote,
        onDelete: () -> Unit
    ): View {
        val dp = context.resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F0FDFA"))
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }
        }

        val textCol = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvTime = TextView(context).apply {
            text = note.timestamp
            textSize = 10f
            setTextColor(Color.parseColor("#0F766E"))
            setTypeface(null, Typeface.BOLD)
        }

        val tvBody = TextView(context).apply {
            text = note.text
            textSize = 12f
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                topMargin = (2 * dp).toInt()
            }
        }

        textCol.addView(tvTime)
        textCol.addView(tvBody)

        val btnDel = TextView(context).apply {
            text = "Hapus"
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#DC2626"))
            setBackgroundColor(Color.parseColor("#FEE2E2"))
            setPadding((7 * dp).toInt(), (4 * dp).toInt(), (7 * dp).toInt(), (4 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                marginStart = (8 * dp).toInt()
            }
            setOnClickListener { onDelete() }
        }

        card.addView(textCol)
        card.addView(btnDel)
        return card
    }

    private fun createDepositTableHeader(context: Context): View {
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(Color.parseColor("#E2E8F0"))
        }

        fun headerCell(label: String, widthDp: Int, align: Int): TextView {
            return TextView(context).apply {
                text = label
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#1E293B"))
                gravity = align or Gravity.CENTER_VERTICAL
                setPadding((8 * dp).toInt(), (7 * dp).toInt(), (8 * dp).toInt(), (7 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams((widthDp * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
        }

        fun divider(): View = View(context).apply {
            setBackgroundColor(Color.parseColor("#CBD5E1"))
            layoutParams = LinearLayout.LayoutParams((1 * dp).toInt(), LinearLayout.LayoutParams.MATCH_PARENT)
        }

        row.addView(headerCell("Tanggal", 115, Gravity.START))
        row.addView(divider())
        row.addView(headerCell("Jumlah", 95, Gravity.END))
        row.addView(divider())
        row.addView(headerCell("Saldo Akhir", 95, Gravity.END))
        row.addView(divider())
        row.addView(headerCell("Keterangan", 260, Gravity.START))
        return row
    }

    private fun createDepositTableRow(
        context: Context,
        depo: LocalExcelItem,
        index: Int,
        nf: NumberFormat
    ): View {
        val dp = context.resources.displayMetrics.density
        val wrapper = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(if (index % 2 == 0) Color.parseColor("#FFFFFF") else Color.parseColor("#F8FAFC"))
        }

        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        fun cell(textVal: String, widthDp: Int, align: Int, colorHex: String, bold: Boolean = false): TextView {
            return TextView(context).apply {
                text = textVal
                textSize = 11f
                if (bold) setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor(colorHex))
                gravity = align or Gravity.CENTER_VERTICAL
                setPadding((8 * dp).toInt(), (6 * dp).toInt(), (8 * dp).toInt(), (6 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams((widthDp * dp).toInt(), LinearLayout.LayoutParams.WRAP_CONTENT)
            }
        }

        fun divider(): View = View(context).apply {
            setBackgroundColor(Color.parseColor("#E2E8F0"))
            layoutParams = LinearLayout.LayoutParams((1 * dp).toInt(), LinearLayout.LayoutParams.MATCH_PARENT)
        }

        val tglText = depo.tanggal.ifBlank { "-" }
        val jumlahText = if (depo.hasNominal) nf.format(depo.nominal) else "-"
        val saldoText = if (depo.hasSaldoAkhir) nf.format(depo.saldoAkhir) else "-"
        val saldoColor = if (depo.hasSaldoAkhir && depo.saldoAkhir < 0) "#DC2626" else "#0F172A"
        val ketText = depo.jadwal.ifBlank {
            depo.extraDetails.joinToString(" • ") { "${it.header}: ${it.value}" }.ifBlank { "-" }
        }

        row.addView(cell(tglText, 115, Gravity.START, "#0F172A"))
        row.addView(divider())
        row.addView(cell(jumlahText, 95, Gravity.END, "#0F766E", bold = true))
        row.addView(divider())
        row.addView(cell(saldoText, 95, Gravity.END, saldoColor))
        row.addView(divider())
        row.addView(cell(ketText, 260, Gravity.START, "#334155"))

        val bottomBorder = View(context).apply {
            setBackgroundColor(Color.parseColor("#E2E8F0"))
            layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, (1 * dp).toInt())
        }

        wrapper.addView(row)
        wrapper.addView(bottomBorder)
        return wrapper
    }

    private fun createContactRowView(context: Context, contact: LocalExcelItem): View {
        val dp = context.resources.displayMetrics.density
        val row = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(Color.parseColor("#F8FAFC"))
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }
        }

        val badgeLabel = contact.status.ifBlank { contact.senderType }
        val tvType = TextView(context).apply {
            text = badgeLabel.uppercase()
            textSize = 10f
            setTypeface(null, Typeface.BOLD)
            setPadding((6 * dp).toInt(), (2 * dp).toInt(), (6 * dp).toInt(), (2 * dp).toInt())
            when (contact.senderType) {
                "WA" -> {
                    setBackgroundColor(Color.parseColor("#DCFCE7"))
                    setTextColor(Color.parseColor("#15803D"))
                }
                "TELE" -> {
                    setBackgroundColor(Color.parseColor("#E0F2FE"))
                    setTextColor(Color.parseColor("#0369A1"))
                }
                else -> {
                    setBackgroundColor(Color.parseColor("#E2E8F0"))
                    setTextColor(Color.parseColor("#334155"))
                }
            }
        }

        val tvPhone = TextView(context).apply {
            text = contact.phone
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F172A"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginStart = (8 * dp).toInt()
            }
        }

        val btnCopy = TextView(context).apply {
            text = "Salin"
            textSize = 11f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#1E293B"))
            setBackgroundColor(Color.parseColor("#E2E8F0"))
            setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
            setOnClickListener {
                copyText(context, contact.phone, "Nomor disalin: ${contact.phone}")
            }
        }

        row.addView(tvType)
        row.addView(tvPhone)
        row.addView(btnCopy)

        if (contact.senderType == "WA") {
            val btnWa = TextView(context).apply {
                text = "Chat WA"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#15803D"))
                setBackgroundColor(Color.parseColor("#DCFCE7"))
                setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (6 * dp).toInt()
                }
                setOnClickListener {
                    val digits = contact.phone.filter { it.isDigit() }
                    val waNumber = when {
                        digits.startsWith("0") -> "62" + digits.substring(1)
                        digits.startsWith("8") -> "62$digits"
                        else -> digits
                    }
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$waNumber")))
                    } catch (_: Exception) {
                        Toast.makeText(context, "WhatsApp tidak ditemukan", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            row.addView(btnWa)
        } else if (contact.senderType == "TELE" && contact.phone.startsWith("@")) {
            val btnTele = TextView(context).apply {
                text = "Buka Tele"
                textSize = 11f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0369A1"))
                setBackgroundColor(Color.parseColor("#E0F2FE"))
                setPadding((8 * dp).toInt(), (4 * dp).toInt(), (8 * dp).toInt(), (4 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    marginStart = (6 * dp).toInt()
                }
                setOnClickListener {
                    val cleanUser = contact.phone.removePrefix("@").trim()
                    try {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/$cleanUser")))
                    } catch (_: Exception) {
                        Toast.makeText(context, "Telegram tidak ditemukan", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            row.addView(btnTele)
        }

        return row
    }

    private fun copyText(context: Context, text: String, toastMsg: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Info Akun", text))
        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
    }
}
