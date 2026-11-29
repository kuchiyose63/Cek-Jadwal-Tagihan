package com.bep.tagihanrs.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bep.tagihanrs.databinding.ItemDepositTableRowBinding
import com.bep.tagihanrs.model.LocalExcelItem
import java.text.NumberFormat
import java.util.Locale

class DepositTableAdapter(
    private val onItemClick: (LocalExcelItem) -> Unit
) : RecyclerView.Adapter<DepositTableAdapter.ViewHolder>() {

    private var items: List<LocalExcelItem> = emptyList()
    private val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

    fun submitList(newItems: List<LocalExcelItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemDepositTableRowBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position], position)
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemDepositTableRowBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: LocalExcelItem, position: Int) {
            binding.rowContainer.setBackgroundColor(
                if (position % 2 == 0) Color.parseColor("#FFFFFF") else Color.parseColor("#F8FAFC")
            )

            binding.tvColTanggal.text = item.tanggal.ifBlank { "-" }
            binding.tvColJumlah.text = if (item.hasNominal) numberFormat.format(item.nominal) else "-"

            if (item.hasSaldoAkhir) {
                binding.tvColSaldoAkhir.text = numberFormat.format(item.saldoAkhir)
                binding.tvColSaldoAkhir.setTextColor(
                    if (item.saldoAkhir < 0) Color.parseColor("#DC2626") else Color.parseColor("#0F172A")
                )
            } else {
                binding.tvColSaldoAkhir.text = "-"
                binding.tvColSaldoAkhir.setTextColor(Color.parseColor("#64748B"))
            }

            val idPrefix = if (item.id.isNotBlank()) "[${item.id}] " else ""
            val ketBody = item.jadwal.ifBlank {
                item.extraDetails.joinToString(" • ") { "${it.header}: ${it.value}" }.ifBlank { item.nama }
            }
            binding.tvColKeterangan.text = "$idPrefix$ketBody"

            binding.rowContainer.setOnClickListener {
                onItemClick(item)
            }
        }
    }
}
