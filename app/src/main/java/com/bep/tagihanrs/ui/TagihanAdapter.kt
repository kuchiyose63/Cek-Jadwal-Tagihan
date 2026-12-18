package com.bep.tagihanrs.ui

import android.graphics.Color
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.bep.tagihanrs.databinding.ItemTagihanBinding
import com.bep.tagihanrs.model.TagihanItem
import com.bep.tagihanrs.util.FollowUpStorage
import java.text.NumberFormat
import java.util.Locale

class TagihanAdapter(
    private val onItemClick: (TagihanItem) -> Unit
) : RecyclerView.Adapter<TagihanAdapter.ViewHolder>() {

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
            val context = binding.root.context
            binding.tvNo.text = "#${item.no}"
            binding.tvNamaToko.text = item.namaToko.ifBlank { item.id }
            binding.tvSuspendBadge.visibility = if (item.isSuspended) View.VISIBLE else View.GONE

            val inRecap = FollowUpStorage.isInRecap(context, item.id)
            binding.tvRecapBadge.visibility = if (inRecap) View.VISIBLE else View.GONE

            val subParts = mutableListOf<String>()
            if (item.id.isNotBlank()) subParts.add("ID: ${item.id}")
            if (item.upline.isNotBlank()) subParts.add("Upline: ${item.upline}")
            if (item.penjab.isNotBlank() && item.penjab != "-") subParts.add("Penjab: ${item.penjab}")
            binding.tvInfoSub.text = subParts.joinToString(" • ")

            binding.tvJadwalKode.text = "Jadwal: ${item.jadwalKode.ifBlank { "-" }}"
            if (item.jadwalCatatan.isNotBlank()) {
                binding.tvJadwalCatatan.visibility = View.VISIBLE
                binding.tvJadwalCatatan.text = item.jadwalCatatan
            } else {
                binding.tvJadwalCatatan.visibility = View.GONE
            }

            if (item.keterangan.isNotBlank()) {
                binding.tvKeterangan.visibility = View.VISIBLE
                binding.tvKeterangan.text = "Keterangan: ${item.keterangan}"
            } else {
                binding.tvKeterangan.visibility = View.GONE
            }

            if (item.keteranganTelp.isNotBlank()) {
                binding.tvKeteranganTelp.visibility = View.VISIBLE
                binding.tvKeteranganTelp.text = "Ket. Telp: ${item.keteranganTelp}"
            } else {
                binding.tvKeteranganTelp.visibility = View.GONE
            }

            val latestNote = FollowUpStorage.getLatestNoteText(context, item.id)
            if (!latestNote.isNullOrBlank()) {
                binding.tvFollowUpNotePreview.visibility = View.VISIBLE
                binding.tvFollowUpNotePreview.text = "Follow-Up: $latestNote"
            } else {
                binding.tvFollowUpNotePreview.visibility = View.GONE
            }

            binding.tvSaldo.text = numberFormat.format(item.saldo)
            binding.tvSaldo.setTextColor(
                if (item.saldo < 0) Color.parseColor("#DC2626") else Color.parseColor("#0F766E")
            )

            binding.tvLimit.text = "Limit: ${numberFormat.format(item.limit)}"
            binding.tvAktivitas.text = item.aktivitasTerakhir

            binding.root.setOnClickListener {
                onItemClick(item)
            }
        }
    }
}
