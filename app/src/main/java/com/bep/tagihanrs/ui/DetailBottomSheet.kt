package com.bep.tagihanrs.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import com.bep.tagihanrs.databinding.BottomSheetDetailBinding
import com.bep.tagihanrs.model.LocalExcelItem
import com.bep.tagihanrs.model.TagihanItem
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
        pengirimItems: List<LocalExcelItem>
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

        // Cari kecocokan di data Master RS, Histori Depo, dan No. Pengirim berdasarkan ID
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

        // Gabungkan data terbaik dari sumber yang tersedia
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

        // Tampilkan Header & Ringkasan
        binding.tvDetailHeader.text = if (resolvedId.isNotBlank() && !resolvedId.equals(resolvedName, true)) {
            "$resolvedId • $resolvedName"
        } else {
            resolvedName
        }
        binding.tvDetailSub.text = "Upline: $resolvedUpline  |  Penjab: $resolvedPenjab"

        binding.tvDetailSaldo.text = if (resolvedSaldo != null) {
            "Rp ${nf.format(resolvedSaldo)}"
        } else {
            "-"
        }
        binding.tvDetailSaldo.setTextColor(
            if ((resolvedSaldo ?: 0L) < 0) Color.parseColor("#DC2626") else Color.parseColor("#0F766E")
        )

        binding.tvDetailLimit.text = if (resolvedLimit != null) {
            "Rp ${nf.format(resolvedLimit)}"
        } else {
            "-"
        }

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

        if (tagihanItem != null && tagihanItem.jadwalCatatan.isNotBlank()) {
            binding.tvDetailKeterangan.visibility = View.VISIBLE
            binding.tvDetailKeterangan.text = "Catatan Jadwal: ${tagihanItem.jadwalCatatan}"
        } else {
            binding.tvDetailKeterangan.visibility = View.GONE
        }

        // Isi Bagian 1: Kontak Pengirim (WA & Tele)
        binding.tvContactSectionTitle.text = "Nomor Pengirim Terdaftar (${matchedContacts.size}):"
        binding.containerContacts.removeAllViews()
        if (matchedContacts.isEmpty()) {
            binding.tvEmptyContacts.visibility = View.VISIBLE
        } else {
            binding.tvEmptyContacts.visibility = View.GONE
            for (contact in matchedContacts) {
                if (contact.phone.isBlank()) continue
                binding.containerContacts.addView(
                    createContactRowView(context, contact)
                )
            }
        }

        // Isi Bagian 2: Riwayat Mutasi Deposit
        binding.tvDepoSectionTitle.text = "Riwayat Mutasi Deposit (${matchedDepos.size}):"
        binding.containerDeposits.removeAllViews()
        if (matchedDepos.isEmpty()) {
            binding.tvEmptyDeposits.visibility = View.VISIBLE
        } else {
            binding.tvEmptyDeposits.visibility = View.GONE
            for (depo in matchedDepos.take(15)) {
                binding.containerDeposits.addView(
                    createDepositRowView(context, depo, nf)
                )
            }
        }

        // Isi Bagian 3: Detail Master RS jika tersedia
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

        // Tombol Tutup & Salin
        binding.btnCloseDetail.setOnClickListener { dialog.dismiss() }

        binding.btnCopyId.visibility = if (resolvedId.isNotBlank()) View.VISIBLE else View.GONE
        binding.btnCopyId.setOnClickListener {
            copyText(context, resolvedId, "ID disalin: $resolvedId")
        }

        binding.btnCopySummary.setOnClickListener {
            val summary = buildString {
                if (resolvedId.isNotBlank()) appendLine("ID: $resolvedId")
                appendLine("Nama: $resolvedName")
                if (resolvedUpline != "-") appendLine("Upline: $resolvedUpline")
                if (resolvedPenjab != "-") appendLine("Sales: $resolvedPenjab")
                if (resolvedSaldo != null) appendLine("Saldo/Tagihan: Rp ${nf.format(resolvedSaldo)}")
                if (resolvedLimit != null) appendLine("Limit: Rp ${nf.format(resolvedLimit)}")
                if (resolvedJadwal != "-") appendLine("Jadwal: $resolvedJadwal")
                if (resolvedAktivitas != "-") appendLine("Aktif Terakhir: $resolvedAktivitas")
                if (matchedContacts.isNotEmpty()) {
                    val contactsStr = matchedContacts.joinToString(", ") { "${it.phone} (${it.senderType})" }
                    appendLine("Pengirim: $contactsStr")
                }
            }.trim()
            copyText(context, summary, "Ringkasan akun disalin")
        }

        dialog.show()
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

    private fun createDepositRowView(context: Context, depo: LocalExcelItem, nf: NumberFormat): View {
        val dp = context.resources.displayMetrics.density
        val card = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#F8FAFC"))
            setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (6 * dp).toInt()
            }
        }

        val topRow = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val tvAmount = TextView(context).apply {
            text = if (depo.hasNominal) "Rp ${nf.format(depo.nominal)}" else depo.nama
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F766E"))
            layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        }

        val tvDate = TextView(context).apply {
            text = depo.tanggal
            textSize = 11f
            setTextColor(Color.parseColor("#64748B"))
        }

        topRow.addView(tvAmount)
        topRow.addView(tvDate)
        card.addView(topRow)

        val infoParts = mutableListOf<String>()
        if (depo.status.isNotBlank()) infoParts.add(depo.status)
        if (depo.jadwal.isNotBlank()) infoParts.add(depo.jadwal)
        depo.extraDetails.forEach { infoParts.add("${it.header}: ${it.value}") }

        if (infoParts.isNotEmpty()) {
            val tvNote = TextView(context).apply {
                text = infoParts.joinToString(" • ")
                textSize = 11f
                setTextColor(Color.parseColor("#475569"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (3 * dp).toInt()
                }
            }
            card.addView(tvNote)
        }

        return card
    }

    private fun copyText(context: Context, text: String, toastMsg: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("Info Akun", text))
        Toast.makeText(context, toastMsg, Toast.LENGTH_SHORT).show()
    }
}
