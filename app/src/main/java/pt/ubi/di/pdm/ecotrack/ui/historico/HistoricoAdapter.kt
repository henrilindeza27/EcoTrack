package pt.ubi.di.pdm.ecotrack.ui.historico

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.ViewCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.color.MaterialColors
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.databinding.ItemHistoricoHeaderBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemHistoricoRowBinding
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.actionTitle
import pt.ubi.di.pdm.ecotrack.ui.iconRes
import pt.ubi.di.pdm.ecotrack.ui.impactLabel

class HistoricoAdapter(
    private val onOpen: (String) -> Unit,
    private val onDelete: (String) -> Unit,
) : ListAdapter<HistoricoItem, RecyclerView.ViewHolder>(Diff) {

    class HeaderHolder(val binding: ItemHistoricoHeaderBinding) : RecyclerView.ViewHolder(binding.root)
    class RowHolder(val binding: ItemHistoricoRowBinding) : RecyclerView.ViewHolder(binding.root)

    override fun getItemViewType(position: Int) = if (getItem(position) is HistoricoItem.Header) HEADER else ROW

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): RecyclerView.ViewHolder {
        val inflater = LayoutInflater.from(parent.context)
        return if (viewType == HEADER) HeaderHolder(ItemHistoricoHeaderBinding.inflate(inflater, parent, false))
        else RowHolder(ItemHistoricoRowBinding.inflate(inflater, parent, false))
    }

    override fun onBindViewHolder(holder: RecyclerView.ViewHolder, position: Int) {
        val context = holder.itemView.context
        when (val item = getItem(position)) {
            is HistoricoItem.Header ->
                (holder as HeaderHolder).binding.textHeader.text = dayLabel(context, item.date, item.relative)
            is HistoricoItem.Row -> with((holder as RowHolder).binding) {
                val time = timeLabel(item.time)
                icon.setImageResource(item.type.iconRes())
                textTitle.text = actionTitle(context, item.type, item.quantity)
                textImpact.text = impactLabel(context, item.co2Kg, item.waterL)
                textSubtitle.text = when (item.syncState) {
                    SyncState.SYNCED -> time
                    SyncState.PENDING -> context.getString(R.string.historico_hora_pendente, time)
                    SyncState.NEEDS_ATTENTION -> context.getString(R.string.historico_hora_atencao, time)
                }
                textSubtitle.setTextColor(
                    MaterialColors.getColor(
                        root,
                        if (item.syncState == SyncState.NEEDS_ATTENTION) androidx.appcompat.R.attr.colorError
                        else com.google.android.material.R.attr.colorOnSurfaceVariant,
                    ),
                )
                root.setOnClickListener { onOpen(item.id) }
                // Alternativa acessível ao gesto de deslizar.
                ViewCompat.addAccessibilityAction(root, context.getString(R.string.historico_acao_apagar)) { _, _ ->
                    onDelete(item.id)
                    true
                }
            }
        }
    }

    private object Diff : DiffUtil.ItemCallback<HistoricoItem>() {
        override fun areItemsTheSame(a: HistoricoItem, b: HistoricoItem) = a.key == b.key
        override fun areContentsTheSame(a: HistoricoItem, b: HistoricoItem) = a == b
    }

    private companion object {
        const val HEADER = 0
        const val ROW = 1
    }
}
