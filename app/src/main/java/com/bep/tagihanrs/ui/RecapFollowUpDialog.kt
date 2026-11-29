package com.bep.tagihanrs.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.net.Uri
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import com.bep.tagihanrs.util.FollowUpRecapItem
import com.bep.tagihanrs.util.FollowUpStorage
import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object RecapFollowUpDialog {

    fun show(context: Context, onChanged: () -> Unit) {
        val items = FollowUpStorage.getRecapList(context)
        if (items.isEmpty()) {
            Toast.makeText(
                context,
                "Rekap Follow-Up masih kosong.\nKetuk salah satu ID RS lalu tekan '+ Tambah ke Rekap Follow-Up'.",
                Toast.LENGTH_LONG
            ).show()
            return
        }

        val nf = NumberFormat.getNumberInstance(Locale("in", "ID"))
        val dp = context.resources.displayMetrics.density

        val container = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((14 * dp).toInt(), (8 * dp).toInt(), (14 * dp).toInt(), (8 * dp).toInt())
        }

        val totalNominal = items.sumOf { it.saldo }
        val tvSummary = TextView(context).apply {
            text = "Total: ${items.size} Akun RS  •  Rp ${nf.format(totalNominal)}"
            textSize = 13f
            setTypeface(null, Typeface.BOLD)
            setTextColor(Color.parseColor("#0F766E"))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply {
                bottomMargin = (10 * dp).toInt()
            }
        }
        container.addView(tvSummary)

        var dialogRef: AlertDialog? = null

        items.forEachIndexed { idx, item ->
            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setBackgroundColor(Color.parseColor("#F8FAFC"))
                setPadding((10 * dp).toInt(), (8 * dp).toInt(), (10 * dp).toInt(), (8 * dp).toInt())
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    bottomMargin = (8 * dp).toInt()
                }
            }

            val topRow = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val tvTitle = TextView(context).apply {
                text = "${idx + 1}. ${item.rsId} • ${item.namaToko}"
                textSize = 13f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#0F172A"))
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }

            val btnRemove = TextView(context).apply {
                text = "Hapus"
                textSize = 10f
                setTypeface(null, Typeface.BOLD)
                setTextColor(Color.parseColor("#DC2626"))
                setBackgroundColor(Color.parseColor("#FEE2E2"))
                setPadding((7 * dp).toInt(), (3 * dp).toInt(), (7 * dp).toInt(), (3 * dp).toInt())
                setOnClickListener {
                    FollowUpStorage.removeFromRecap(context, item.rsId)
                    onChanged()
                    dialogRef?.dismiss()
                    if (FollowUpStorage.getRecapList(context).isNotEmpty()) {
                        show(context, onChanged)
                    }
                }
            }

            topRow.addView(tvTitle)
            topRow.addView(btnRemove)
            card.addView(topRow)

            val tvSub = TextView(context).apply {
                text = "Tagihan: Rp ${nf.format(item.saldo)}  •  Jadwal: ${item.jadwal}  •  Sales: ${item.penjab}"
                textSize = 11f
                setTextColor(Color.parseColor("#475569"))
                layoutParams = LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                ).apply {
                    topMargin = (3 * dp).toInt()
                }
            }
            card.addView(tvSub)

            if (item.latestNote.isNotBlank()) {
                val tvNote = TextView(context).apply {
                    text = "Catatan: ${item.latestNote}"
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#0F766E"))
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (3 * dp).toInt()
                    }
                }
                card.addView(tvNote)
            }

            if (item.waPhone.isNotBlank()) {
                val waRow = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    layoutParams = LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT
                    ).apply {
                        topMargin = (5 * dp).toInt()
                    }
                }

                val tvWa = TextView(context).apply {
                    text = "WA: ${item.waPhone}"
                    textSize = 11f
                    setTextColor(Color.parseColor("#15803D"))
                    layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
                }

                val btnChat = TextView(context).apply {
                    text = "Chat WA"
                    textSize = 11f
                    setTypeface(null, Typeface.BOLD)
                    setTextColor(Color.parseColor("#15803D"))
                    setBackgroundColor(Color.parseColor("#DCFCE7"))
                    setPadding((8 * dp).toInt(), (3 * dp).toInt(), (8 * dp).toInt(), (3 * dp).toInt())
                    setOnClickListener {
                        val digits = item.waPhone.filter { it.isDigit() }
                        val waNum = when {
                            digits.startsWith("0") -> "62" + digits.substring(1)
                            digits.startsWith("8") -> "62$digits"
                            else -> digits
                        }
                        try {
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$waNum")))
                        } catch (_: Exception) {
                            Toast.makeText(context, "WhatsApp tidak ditemukan", Toast.LENGTH_SHORT).show()
                        }
                    }
                }

                waRow.addView(tvWa)
                waRow.addView(btnChat)
                card.addView(waRow)
            }

            container.addView(card)
        }

        val scrollView = ScrollView(context).apply {
            addView(container)
        }

        val recapText = buildRecapShareText(items, nf)

        dialogRef = AlertDialog.Builder(context)
            .setTitle("Rekap Follow-Up (${items.size} RS)")
            .setView(scrollView)
            .setPositiveButton("Salin Rekap WA") { _, _ ->
                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                clipboard.setPrimaryClip(ClipData.newPlainText("Rekap Follow-Up", recapText))
                Toast.makeText(context, "Rekap Follow-Up disalin ke clipboard", Toast.LENGTH_SHORT).show()
            }
            .setNeutralButton("Bagikan") { _, _ ->
                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, recapText)
                }
                context.startActivity(Intent.createChooser(sendIntent, "Bagikan Rekap Follow-Up"))
            }
            .setNegativeButton("Kosongkan") { _, _ ->
                AlertDialog.Builder(context)
                    .setTitle("Kosongkan Rekap?")
                    .setMessage("Hapus semua daftar RS di Rekap Follow-Up?")
                    .setPositiveButton("Ya, Kosongkan") { _, _ ->
                        FollowUpStorage.clearRecap(context)
                        onChanged()
                        Toast.makeText(context, "Rekap Follow-Up dikosongkan", Toast.LENGTH_SHORT).show()
                    }
                    .setNegativeButton("Batal", null)
                    .show()
            }
            .create()

        dialogRef.show()
    }

    private fun buildRecapShareText(items: List<FollowUpRecapItem>, nf: NumberFormat): String {
        val dateStr = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date())
        return buildString {
            appendLine("*REKAP FOLLOW-UP TAGIHAN RS*")
            appendLine("Waktu: $dateStr")
            appendLine("Total Akun: ${items.size} RS | Rp ${nf.format(items.sumOf { it.saldo })}")
            appendLine("--------------------------------")
            items.forEachIndexed { i, item ->
                appendLine("${i + 1}. *${item.rsId} - ${item.namaToko}*")
                appendLine("   Tagihan: Rp ${nf.format(item.saldo)} (Jadwal: ${item.jadwal})")
                if (item.penjab.isNotBlank() && item.penjab != "-") {
                    appendLine("   Sales: ${item.penjab}")
                }
                if (item.waPhone.isNotBlank()) {
                    appendLine("   WA: ${item.waPhone}")
                }
                if (item.latestNote.isNotBlank()) {
                    appendLine("   Hasil Follow-Up: ${item.latestNote}")
                }
            }
        }.trim()
    }
}
