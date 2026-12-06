package pt.ubi.di.pdm.ecotrack.ui.comunidade

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.community.communityRepository
import pt.ubi.di.pdm.ecotrack.databinding.FragmentComunidadeBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemComunidadeLinhaBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemComunidadePodioBinding
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import pt.ubi.di.pdm.ecotrack.ui.formatNumber

class ComunidadeFragment : Fragment() {
    private var _binding: FragmentComunidadeBinding? = null
    private val binding get() = _binding!!

    private val viewModel: ComunidadeViewModel by viewModels {
        viewModelFactory {
            initializer {
                val userId = appContainer.authRepository.session.value?.userId ?: "sem-sessao"
                val repository = appContainer.communityRepository
                ComunidadeViewModel(
                    stores = { repository.forUser(userId, it) },
                    actions = appContainer.actionRepository,
                    online = requireContext().applicationContext.observeOnline(),
                )
            }
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentComunidadeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        // Com Firebase o ranking é real; o aviso só vale em demonstração.
        binding.demo.root.isVisible = !appContainer.cloudEnabled
        binding.toggleScope.addOnButtonCheckedListener { _, id, checked ->
            if (checked) viewModel.setScope(if (id == R.id.button_global) RankScope.GLOBAL else RankScope.AMIGOS)
        }
        binding.faixa.buttonTentar.setOnClickListener { viewModel.retry() }
        binding.buttonEmptyTentar.setOnClickListener { viewModel.retry() }
        binding.buttonConvidar.setOnClickListener { invite() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    /** Só abre o seletor do sistema; funciona sem ligação. */
    private fun invite() {
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, getString(R.string.comunidade_convidar_texto))
        startActivity(Intent.createChooser(send, getString(R.string.comunidade_convidar_escolher)))
    }

    private fun render(state: ComunidadeUiState) {
        val buttonId = if (state.scope == RankScope.GLOBAL) R.id.button_global else R.id.button_amigos
        if (binding.toggleScope.checkedButtonId != buttonId) binding.toggleScope.check(buttonId)

        binding.faixa.root.isVisible = state.notice != null
        state.notice?.let {
            binding.faixa.textFaixa.setText(
                if (it == Notice.OFFLINE) R.string.descobrir_faixa_sem_ligacao else R.string.descobrir_faixa_sem_resposta,
            )
        }
        binding.chipEstado.isVisible = state.chip != null
        state.chip?.let {
            binding.chipEstado.setText(
                when (it) {
                    RankChip.SYNCED -> R.string.comunidade_chip_sincronizado
                    RankChip.CACHED -> R.string.comunidade_chip_cache
                    RankChip.OFFLINE -> R.string.comunidade_chip_offline
                    RankChip.REFRESHING -> R.string.comunidade_chip_a_atualizar
                },
            )
        }
        binding.emptyState.isVisible = state.mode == ScreenMode.EMPTY

        binding.podio.removeAllViews()
        binding.lista.removeAllViews()
        binding.lista.contentDescription = null
        if (state.mode == ScreenMode.LOADING) {
            binding.lista.contentDescription = getString(R.string.descobrir_a_carregar)
            repeat(3) { layoutInflater.inflate(R.layout.item_descobrir_esqueleto, binding.lista, true) }
        }
        // Pódio visual: 2.º, 1.º, 3.º.
        listOf(1, 0, 2).mapNotNull { state.podium.getOrNull(it) }.forEach(::addPodium)
        state.rest.forEach(::addRow)
    }

    private fun nameOf(row: RankRow) = if (row.isMe) getString(R.string.comunidade_tu) else row.name

    private fun description(row: RankRow) =
        getString(R.string.comunidade_lugar, row.position, nameOf(row), formatNumber(row.co2Kg))

    private fun addPodium(row: RankRow) {
        val item = ItemComunidadePodioBinding.inflate(layoutInflater, binding.podio, true)
        item.textNumero.text = row.position.toString()
        item.textNome.text = nameOf(row)
        item.textValor.text = getString(R.string.comunidade_kg, formatNumber(row.co2Kg))
        if (row.position == 1) {
            val size = (72 * resources.displayMetrics.density).toInt()
            item.textNumero.layoutParams = item.textNumero.layoutParams.apply { width = size; height = size }
        }
        if (row.isMe) item.root.setBackgroundResource(R.drawable.rede_contorno_eu)
        item.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        item.root.contentDescription = description(row)
    }

    private fun addRow(row: RankRow) {
        val item = ItemComunidadeLinhaBinding.inflate(layoutInflater, binding.lista, true)
        item.textPosicao.text = row.position.toString()
        item.textNome.text = nameOf(row)
        item.textValor.text = getString(R.string.comunidade_kg, formatNumber(row.co2Kg))
        if (row.isMe) item.root.setBackgroundResource(R.drawable.rede_contorno_eu)
        item.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        item.root.contentDescription = description(row)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
