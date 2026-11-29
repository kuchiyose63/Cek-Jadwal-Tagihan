package com.bep.tagihanrs.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.recyclerview.widget.RecyclerView
import com.bep.tagihanrs.databinding.ItemLocalDataBinding
import com.bep.tagihanrs.model.LocalExcelItem
import java.text.NumberFormat
import java.util.Locale

class LocalExcelAdapter : RecyclerView.Adapter<LocalExcelAdapter.ViewHolder>() {

    private var items: List<LocalExcelItem> = emptyList()
    private var amountLabel: String = "NOMINAL"
    private val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

    fun submitList(newItems: List<LocalExcelItem>, label: String) {
        items = newItems
        amountLabel = label
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemLocalDataBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemLocalDataBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: LocalExcelItem) {
            binding.tvLocalNo.text = "#${item.no}"
            binding.tvLocalTitle.text = item.nama

            if (item.status.isNotBlank()) {
                binding.tvLocalBadge.visibility = View.VISIBLE
                binding.tvLocalBadge.text = item.status.uppercase()
                val isAlert = item.status.equals("TRUE", ignoreCase = true) ||
                    item.status.contains("SUSPEND", ignoreCase = true) ||
                    item.status.contains("NONAKTIF", ignoreCase = true) ||
                    item.status.contains("GAGAL", ignoreCase = true)
                if (isAlert) {
                    binding.tvLocalBadge.setBackgroundColor(Color.parseColor("#FEE2E2"))
                    binding.tvLocalBadge.setTextColor(Color.parseColor("#DC2626"))
                } else {
                    binding.tvLocalBadge.setBackgroundColor(Color.parseColor("#DBEAFE"))
                    binding.tvLocalBadge.setTextColor(Color.parseColor("#1D4ED8"))
                }
            } else {
                binding.tvLocalBadge.visibility = View.GONE
            }

            val subParts = mutableListOf<String>()
            if (item.id.isNotBlank()) subParts.add("ID: ${item.id}")
            if (item.upline.isNotBlank()) subParts.add("Upline: ${item.upline}")
            if (item.penjab.isNotBlank()) subParts.add("Sales: ${item.penjab}")

            if (subParts.isNotEmpty()) {
                binding.tvLocalSubtitle.visibility = View.VISIBLE
                binding.tvLocalSubtitle.text = subParts.joinToString("  •  ")
            } else {
                binding.tvLocalSubtitle.visibility = View.GONE
            }

            if (item.phone.isNotBlank()) {
                binding.layoutPhoneRow.visibility = View.VISIBLE
                binding.tvLocalPhone.text = item.phone
                binding.btnCopyPhone.setOnClickListener {
                    copyToClipboard(binding.root.context, item.phone)
                }
                binding.btnOpenWa.setOnClickListener {
                    openWhatsApp(binding.root.context, item.phone)
                }
            } else {
                binding.layoutPhoneRow.visibility = View.GONE
            }

            if (item.extraDetails.isNotEmpty()) {
                binding.tvLocalDetails.visibility = View.VISIBLE
                binding.tvLocalDetails.text = item.extraDetails.joinToString("\n") {
                    "${it.header}: ${it.value}"
                }
            } else {
                binding.tvLocalDetails.visibility = View.GONE
            }

            if (item.hasNominal || item.tanggal.isNotBlank()) {
                binding.layoutAmountRow.visibility = View.VISIBLE
                binding.tvLocalAmountLabel.text = if (item.hasNominal) amountLabel else ""
                binding.tvLocalAmount.text = if (item.hasNominal) {
                    "Rp ${numberFormat.format(item.nominal)}"
                } else {
                    ""
                }
                binding.tvLocalAmount.setTextColor(
                    if (item.nominal < 0) Color.parseColor("#DC2626") else Color.parseColor("#0F766E")
                )
                binding.tvLocalDate.text = item.tanggal
            } else {
                binding.layoutAmountRow.visibility = View.GONE
            }
        }

        private fun copyToClipboard(context: Context, text: String) {
            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("Nomor", text))
            Toast.makeText(context, "Nomor disalin: $text", Toast.LENGTH_SHORT).show()
        }

        private fun openWhatsApp(context: Context, rawPhone: String) {
            val digits = rawPhone.filter { it.isDigit() }
            val waNumber = when {
                digits.startsWith("0") -> "62" + digits.substring(1)
                digits.startsWith("8") -> "62$digits"
                else -> digits
            }
            try {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://wa.me/$waNumber"))
                context.startActivity(intent)
            } catch (_: Exception) {
                Toast.makeText(context, "Aplikasi WhatsApp tidak ditemukan", Toast.LENGTH_SHORT).show()
            }
        }
    }
}
