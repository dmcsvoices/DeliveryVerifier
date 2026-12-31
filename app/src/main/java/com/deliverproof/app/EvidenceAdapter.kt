package com.deliverproof.app

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.deliverproof.app.data.EvidenceRecord
import com.deliverproof.app.databinding.ItemEvidenceBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class EvidenceAdapter(
    private val onClick: (EvidenceRecord) -> Unit
) : RecyclerView.Adapter<EvidenceAdapter.VH>() {

    private val items = mutableListOf<EvidenceRecord>()
    private val timeFormat = SimpleDateFormat("EEE yyyy-MM-dd  HH:mm:ss", Locale.US)

    fun submit(records: List<EvidenceRecord>) {
        items.clear()
        items.addAll(records)
        notifyDataSetChanged()
    }

    class VH(val binding: ItemEvidenceBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH =
        VH(ItemEvidenceBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun getItemCount(): Int = items.size

    override fun onBindViewHolder(holder: VH, position: Int) {
        val record = items[position]
        with(holder.binding) {
            time.text = timeFormat.format(Date(record.capturedAtMs))
            note.text = record.note?.ifBlank { null }
                ?: record.addressText?.ifBlank { null }?.let { "📍 $it" }
                ?: "—"
            subline.text = buildString {
                append("±${record.accuracyM?.let { "%.0f".format(it) } ?: "?"} m")
                if (record.latitude != null && record.longitude != null) {
                    append("  •  %.5f, %.5f".format(record.latitude, record.longitude))
                } else {
                    append("  •  no GPS fix")
                }
                if (record.extraPhotoPath != null) append("  •  📎 extra photo")
                append("\nsha256:${record.photoSha256.take(16)}…")
            }
            root.setOnClickListener { onClick(record) }
        }
    }
}
