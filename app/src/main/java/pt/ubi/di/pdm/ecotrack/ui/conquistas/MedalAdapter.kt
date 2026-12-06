package pt.ubi.di.pdm.ecotrack.ui.conquistas

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.databinding.ItemMedalhaBinding

class MedalAdapter(private val onClick: (MedalUi) -> Unit) : ListAdapter<MedalUi, MedalAdapter.Holder>(Diff) {
    class Holder(val binding: ItemMedalhaBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int) =
        Holder(ItemMedalhaBinding.inflate(LayoutInflater.from(parent.context), parent, false))

    override fun onBindViewHolder(holder: Holder, position: Int) {
        val item = getItem(position)
        val b = holder.binding
        val ctx = b.root.context
        b.medalCircle.setBackgroundResource(if (item.unlocked) R.drawable.painel_circulo_primary else R.drawable.painel_circulo_alto)
        b.medalStar.isVisible = item.unlocked
        b.medalUnknown.isVisible = !item.unlocked
        b.textName.text = medalName(ctx, item.medal)
        b.root.contentDescription = medalDescription(ctx, item.medal, item.unlocked)
        b.root.setOnClickListener { onClick(item) }
    }

    private object Diff : DiffUtil.ItemCallback<MedalUi>() {
        override fun areItemsTheSame(a: MedalUi, b: MedalUi) = a.medal == b.medal
        override fun areContentsTheSame(a: MedalUi, b: MedalUi) = a == b
    }
}
