package pt.ubi.di.pdm.ecotrack.ui.historico

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.os.bundleOf
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentHistoricoBinding
import pt.ubi.di.pdm.ecotrack.domain.Category
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.sync.bind

class HistoricoFragment : Fragment() {
    private var _binding: FragmentHistoricoBinding? = null
    private val binding get() = _binding!!

    private val viewModel: HistoricoViewModel by viewModels {
        viewModelFactory {
            initializer {
                HistoricoViewModel(appContainer.actionRepository, requireContext().applicationContext.observeOnline())
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentHistoricoBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }

        val adapter = HistoricoAdapter(
            onOpen = { id ->
                findNavController().navigate(R.id.detalheFragment, bundleOf(ARG_ACTION_ID to id))
            },
            onDelete = { id -> confirmDelete(id, onCancel = {}) },
        )
        binding.list.layoutManager = LinearLayoutManager(requireContext())
        binding.list.adapter = adapter
        ItemTouchHelper(object : ItemTouchHelper.SimpleCallback(0, ItemTouchHelper.START or ItemTouchHelper.END) {
            override fun getSwipeDirs(rv: RecyclerView, vh: RecyclerView.ViewHolder) =
                if (vh is HistoricoAdapter.RowHolder) super.getSwipeDirs(rv, vh) else 0

            override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) = false

            override fun onSwiped(vh: RecyclerView.ViewHolder, direction: Int) {
                val position = vh.bindingAdapterPosition
                val row = adapter.currentList.getOrNull(position) as? HistoricoItem.Row
                    ?: return adapter.notifyDataSetChanged()
                confirmDelete(row.id, onCancel = { adapter.notifyItemChanged(position) })
            }
        }).attachToRecyclerView(binding.list)

        val filters = mapOf(
            binding.chipTudo.id to null,
            binding.chipTransporte.id to Category.TRANSPORTE,
            binding.chipAlimentacao.id to Category.ALIMENTACAO,
            binding.chipAgua.id to Category.AGUA,
            binding.chipReciclagem.id to Category.RECICLAGEM,
            binding.chipEnergia.id to Category.ENERGIA,
        )
        binding.chipGroupFiltro.setOnCheckedStateChangeListener { _, ids ->
            val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
            viewModel.setFilter(filters[id])
        }
        binding.buttonEmptyRegistar.setOnClickListener { findNavController().navigate(R.id.registarFragment) }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { render(it, adapter, filters) }
            }
        }
    }

    private fun render(state: HistoricoUiState, adapter: HistoricoAdapter, filters: Map<Int, Category?>) {
        binding.syncBanner.bind(state.banner)
        val chipId = filters.entries.first { it.value == state.filter }.key
        if (binding.chipGroupFiltro.checkedChipId != chipId) binding.chipGroupFiltro.check(chipId)
        adapter.submitList(state.items)

        val empty = state.empty
        binding.emptyState.isVisible = state.loaded && empty != null
        binding.textRodape.isVisible = state.loaded && empty == null
        when (empty) {
            HistoricoEmpty.NEVER_SYNCED_OFFLINE -> showEmpty(R.string.historico_vazio_offline_titulo, R.string.historico_vazio_offline_texto, false)
            HistoricoEmpty.NO_ACTIONS -> showEmpty(R.string.historico_vazio_titulo, null, true)
            HistoricoEmpty.FILTER_EMPTY -> showEmpty(R.string.historico_vazio_filtro, null, false)
            null -> Unit
        }
    }

    private fun showEmpty(title: Int, body: Int?, showButton: Boolean) {
        binding.textEmptyTitle.setText(title)
        binding.textEmptyBody.isVisible = body != null
        if (body != null) binding.textEmptyBody.setText(body)
        binding.buttonEmptyRegistar.isVisible = showButton
    }

    private fun confirmDelete(id: String, onCancel: () -> Unit) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.historico_apagar_titulo)
            .setMessage(R.string.historico_apagar_mensagem)
            .setPositiveButton(R.string.historico_apagar_confirmar) { _, _ -> viewModel.delete(id) }
            .setNegativeButton(R.string.historico_apagar_cancelar) { _, _ -> onCancel() }
            .setOnCancelListener { onCancel() }
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        binding.list.adapter = null
        _binding = null
    }
}
