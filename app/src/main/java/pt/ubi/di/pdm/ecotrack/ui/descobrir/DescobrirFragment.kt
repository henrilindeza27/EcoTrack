package pt.ubi.di.pdm.ecotrack.ui.descobrir

import android.Manifest
import android.animation.ValueAnimator
import android.content.Context
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.color.MaterialColors
import com.google.android.material.R as MR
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

    /** Com a localização aceite, volta a pedir a qualidade do ar para a zona certa (em vez da Covilhã). */
    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        if (result.values.any { it }) viewModel.retry()
    }

    private var shownAirIndex: Int? = null
    private var airAnimator: ValueAnimator? = null

    /** Evita reconstruir a lista (e piscar) quando só muda o indicador ou o rodapé. */
    private var listKey: Any? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDescobrirBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.chipGroup.setOnCheckedStateChangeListener { _, ids ->
            val id = ids.firstOrNull() ?: return@setOnCheckedStateChangeListener
            viewModel.setFilter(if (id == binding.chipAr.id) DiscoverFilter.AR else DiscoverFilter.DICAS)
            if (id == binding.chipAr.id) askLocationOnce()
        }
        binding.faixa.buttonTentar.setOnClickListener { viewModel.retry() }
        binding.buttonEmptyTentar.setOnClickListener { viewModel.retry() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    /**
     * Pede a localização uma única vez (na primeira ida à qualidade do ar), só com o
     * diálogo do sistema. Recusar não tem consequências: o valor fica o da Covilhã e não volta a pedir.
     */
    private fun askLocationOnce() {
        val ctx = requireContext()
        if (LOCATION.any { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }) return
        val prefs = ctx.getSharedPreferences("descobrir", Context.MODE_PRIVATE)
        if (prefs.getBoolean(KEY_ASKED, false)) return
        prefs.edit().putBoolean(KEY_ASKED, true).apply()
        locationPermission.launch(LOCATION)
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
            showAirIndex(data.air.index, data.air.level)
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
                content && dicas -> data?.tips?.forEachIndexed { i, tip ->
                    val item = ItemDescobrirDicaBinding.inflate(inflater, binding.listaDicas, true)
                    item.textTitulo.text = tip.title
                    item.textTexto.text = tip.text
                    item.icone.setImageResource(tipIcon(tip.title))
                    enter(item.root, delay = i * 60L)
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

    /** Entrada suave (sobe e aparece). Respeita "remover animações" do sistema (escala de duração 0). */
    private fun enter(view: View, delay: Long = 0) {
        view.alpha = 0f
        view.translationY = 24 * resources.displayMetrics.density
        view.animate().alpha(1f).translationY(0f).setStartDelay(delay).setDuration(280)
            .setInterpolator(DecelerateInterpolator()).start()
    }

    /** O círculo muda de cor com o nível e o número conta até ao valor novo (só quando o valor muda). */
    private fun showAirIndex(index: Int, level: AirLevel) {
        val circle = binding.textArIndice
        val (bg, fg) = when (level) {
            AirLevel.BOA -> MR.attr.colorPrimaryContainer to MR.attr.colorOnPrimaryContainer
            AirLevel.MODERADA -> MR.attr.colorTertiaryContainer to MR.attr.colorOnTertiaryContainer
            AirLevel.MA -> MR.attr.colorErrorContainer to MR.attr.colorOnErrorContainer
        }
        circle.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(circle, bg))
        circle.setTextColor(MaterialColors.getColor(circle, fg))
        if (index == shownAirIndex) return
        val from = shownAirIndex ?: 0
        shownAirIndex = index
        airAnimator?.cancel()
        airAnimator = ValueAnimator.ofInt(from, index).apply {
            duration = 600
            interpolator = DecelerateInterpolator()
            addUpdateListener { circle.text = (it.animatedValue as Int).toString() }
            start()
        }
        circle.scaleX = 0.8f
        circle.scaleY = 0.8f
        circle.animate().scaleX(1f).scaleY(1f).setDuration(400).setInterpolator(OvershootInterpolator()).start()
    }

    private fun relativeText(time: RelativeTime): String = when (time) {
        RelativeTime.Now -> getString(R.string.descobrir_tempo_agora)
        is RelativeTime.Minutes -> getString(R.string.descobrir_tempo_min, time.n)
        is RelativeTime.Hours -> getString(R.string.descobrir_tempo_horas, time.n)
        RelativeTime.Yesterday -> getString(R.string.descobrir_tempo_ontem)
        is RelativeTime.On ->
            DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(Locale.forLanguageTag("pt-PT")).format(time.date)
    }

    private companion object {
        const val KEY_ASKED = "location_asked"

        // As dicas são fixas na app (TIPS); uma dica desconhecida fica com a folha.
        fun tipIcon(title: String) = when (title) {
            "Tomada em standby" -> R.drawable.descobrir_ic_energia
            "Garrafa reutilizável" -> R.drawable.descobrir_ic_garrafa
            "Duche mais curto" -> R.drawable.descobrir_ic_agua
            "Transporte público" -> R.drawable.descobrir_ic_autocarro
            "Refeição vegetariana" -> R.drawable.descobrir_ic_refeicao
            "Lâmpadas LED" -> R.drawable.descobrir_ic_lampada
            else -> R.drawable.descobrir_ic_folha
        }

        // As duas: no Android 12+ o utilizador escolhe "precisa" ou "aproximada" no mesmo diálogo.
        val LOCATION = arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)
    }

    override fun onDestroyView() {
        super.onDestroyView()
        listKey = null
        airAnimator?.cancel()
        airAnimator = null
        shownAirIndex = null
        _binding = null
    }
}
