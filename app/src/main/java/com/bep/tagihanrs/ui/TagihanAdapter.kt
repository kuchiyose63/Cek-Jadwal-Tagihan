package com.bep.tagihanrs.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bep.tagihanrs.databinding.ItemTagihanBinding
import com.bep.tagihanrs.model.TagihanItem
import java.text.NumberFormat
import java.util.Locale

class TagihanAdapter : RecyclerView.Adapter<TagihanAdapter.ViewHolder>() {

    private var items: List<TagihanItem> = emptyList()
    private val numberFormat = NumberFormat.getNumberInstance(Locale("in", "ID"))

    fun submitList(newItems: List<TagihanItem>) {
        items = newItems
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemTagihanBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        holder.bind(items[position])
    }

    override fun getItemCount(): Int = items.size

    inner class ViewHolder(private val binding: ItemTagihanBinding) :
        RecyclerView.ViewHolder(binding.root) {

        fun bind(item: TagihanItem) {
            binding.tvNo.text = "#${item.no}"
            binding.tvNamaToko.text = item.namaToko
            binding.tvBadgeSus.visibility = if (item.isSuspended) View.VISIBLE else View.GONE

            binding.tvIdUpline.text = "ID: ${item.id}  •  Upline: ${item.upline}  •  Penjab: ${item.penjab}"
            binding.tvJadwalKode.text = "Jadwal: ${item.jadwalKode}"

            if (item.jadwalCatatan.isNotBlank()) {
                binding.tvJadwalCatatan.visibility = View.VISIBLE
                binding.tvJadwalCatatan.text = item.jadwalCatatan
            } else {
                binding.tvJadwalCatatan.visibility = View.GONE
            }

            binding.tvSaldo.text = formatRupiah(item.saldo)
            binding.tvLimit.text = "Limit: ${formatRupiah(item.limit)}"
            binding.tvAktivitas.text = "Aktivitas: ${item.aktivitasTerakhir.ifBlank { "-" }}"
        }

        private fun formatRupiah(value: Long): String {
            return numberFormat.format(value)
        }
    }
}
