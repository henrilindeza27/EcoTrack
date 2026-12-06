package pt.ubi.di.pdm.ecotrack.ui.descobrir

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
import pt.ubi.di.pdm.ecotrack.databinding.FragmentDescobrirBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemDescobrirDicaBinding
import pt.ubi.di.pdm.ecotrack.discover.AirLevel
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.RelativeTime
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.discover.discoverRepository
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import java.time.format.DateTimeFormatter
import java.time.format.FormatStyle
import java.util.Locale

class DescobrirFragment : Fragment() {
    private var _binding: FragmentDescobrirBinding? = null
    private val binding get() = _binding!!

    private val viewModel: DescobrirViewModel by viewModels {
        viewModelFactory {
            initializer {
                val userId = appContainer.authRepository.session.value?.userId ?: "sem-sessao"
                DescobrirViewModel(
                    appContainer.discoverRepository.forUser(userId),
                    requireContext().applicationContext.observeOnline(),
                )
            }
        }
    }

    /** Evita reconstruir a lista (e piscar) quando só muda o indicador ou o rodapé. */
    private var listKey: Any? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDescobrirBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        if (appContainer.cloudEnabled) binding.demo.textDemo.setText(R.string.descobrir_demo_texto_cloud)
        binding.chipGroup.setOnCheckedStateChangeListener { _, ids ->
            val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
            viewModel.setFilter(if (id == binding.chipAr.id) DiscoverFilter.AR else DiscoverFilter.DICAS)
        }
        binding.faixa.buttonTentar.setOnClickListener { viewModel.retry() }
        binding.buttonEmptyTentar.setOnClickListener { viewModel.retry() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: DescobrirUiState) {
        val dicas = state.filter == DiscoverFilter.DICAS
        val chipId = if (dicas) binding.chipDicas.id else binding.chipAr.id
        if (binding.chipGroup.checkedChipId != chipId) binding.chipGroup.check(chipId)

        val content = state.mode == ScreenMode.CONTENT
        binding.progress.isVisible = state.refreshing && state.mode != ScreenMode.EMPTY
        binding.emptyState.isVisible = state.mode == ScreenMode.EMPTY
        binding.cardAr.isVisible = content
        binding.textArExplicacao.isVisible = content && !dicas
        binding.textDicasTitulo.isVisible = content && dicas
        binding.faixa.root.isVisible = state.notice != null
        state.notice?.let {
            binding.faixa.textFaixa.setText(
                if (it == Notice.OFFLINE) R.string.descobrir_faixa_sem_ligacao else R.string.descobrir_faixa_sem_resposta,
            )
        }

        val data = state.data
        if (data != null) {
            val level = when (data.air.level) {
                AirLevel.BOA -> R.string.descobrir_ar_boa
                AirLevel.MODERADA -> R.string.descobrir_ar_moderada
                AirLevel.MA -> R.string.descobrir_ar_ma
            }
            binding.textArValor.text = getString(R.string.descobrir_ar_valor, getString(level), data.air.index)
            binding.textArIndice.text = data.air.index.toString()
        }

        val key = Triple(state.mode, dicas, data?.tips)
        if (key != listKey) {
            listKey = key
            binding.listaDicas.removeAllViews()
            binding.listaDicas.contentDescription = null
            val inflater = layoutInflater
            when {
                state.mode == ScreenMode.LOADING && dicas -> {
                    binding.listaDicas.contentDescription = getString(R.string.descobrir_a_carregar)
                    repeat(3) { inflater.inflate(R.layout.item_descobrir_esqueleto, binding.listaDicas, true) }
                }
                content && dicas -> data?.tips?.forEach { tip ->
                    val item = ItemDescobrirDicaBinding.inflate(inflater, binding.listaDicas, true)
                    item.textTitulo.text = tip.title
                    item.textTexto.text = tip.text
                }
            }
        }

        binding.textRodape.isVisible = content
        val updated = state.updated
        if (content && updated != null) {
            binding.textRodape.text =
                if (state.fresh) getString(R.string.descobrir_rodape_agora)
                else getString(R.string.descobrir_rodape_cache, relativeText(updated))
        }
    }

    private fun relativeText(time: RelativeTime): String = when (time) {
        RelativeTime.Now -> getString(R.string.descobrir_tempo_agora)
        is RelativeTime.Minutes -> getString(R.string.descobrir_tempo_min, time.n)
        is RelativeTime.Hours -> getString(R.string.descobrir_tempo_horas, time.n)
        RelativeTime.Yesterday -> getString(R.string.descobrir_tempo_ontem)
        is RelativeTime.On ->
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.forLanguageTag("pt-PT")).format(time.date)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        listKey = null
        _binding = null
    }
}
