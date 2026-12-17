package pt.ubi.di.pdm.ecotrack.ui.inicio

import pt.ubi.di.pdm.ecotrack.ui.co2Equivalent
import pt.ubi.di.pdm.ecotrack.ui.waterEquivalent
import pt.ubi.di.pdm.ecotrack.ui.showEquivalent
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
import com.google.android.material.color.MaterialColors
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentInicioBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemInicioDiaBinding
import pt.ubi.di.pdm.ecotrack.domain.Impact
import pt.ubi.di.pdm.ecotrack.domain.Period
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos
import pt.ubi.di.pdm.ecotrack.settings.settings
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.impacto.chartDescription
import pt.ubi.di.pdm.ecotrack.ui.impacto.chartLabels
import pt.ubi.di.pdm.ecotrack.ui.perfil.NotificationAsk
import pt.ubi.di.pdm.ecotrack.ui.show
import pt.ubi.di.pdm.ecotrack.ui.sync.bind

class InicioFragment : Fragment() {
    private var _binding: FragmentInicioBinding? = null
    private val binding get() = _binding!!

    private val viewModel: InicioViewModel by viewModels {
        viewModelFactory {
            initializer {
                InicioViewModel(
                    appContainer.actionRepository,
                    appContainer.authRepository.session.map { it?.name },
                    requireContext().applicationContext.observeOnline(),
                )
            }
        }
    }

    /** Recusar desliga o lembrete, por isso não se volta a pedir até o utilizador o ligar outra vez. */
    private val askNotifications = NotificationAsk(this) { appContainer.settings.update { it.copy(dailyReminder = false) } }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentInicioBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.syncBanner.root.setOnClickListener { findNavController().navigate(R.id.historicoFragment) }
        binding.buttonRegistar.setOnClickListener { findNavController().navigate(R.id.registarFragment) }
        // Só o layout de telemóvel tem os círculos da semana.
        binding.weekGroup?.let { group ->
            val letters = resources.getStringArray(R.array.painel_dias_letras)
            repeat(7) { i ->
                val dia = ItemInicioDiaBinding.inflate(layoutInflater, group, false)
                dia.textDia.text = letters[i]
                group.addView(dia.root)
            }
        }
        val settings = appContainer.settings.state.value
        if (savedInstanceState == null && settings.notificationsEnabled && settings.dailyReminder) askNotifications.ask()
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect { render(it) } }
        }
    }

    private fun render(s: InicioUiState) {
        val ctx = requireContext()
        binding.syncBanner.bind(s.banner)
        binding.textGreeting.text =
            if (s.firstName.isEmpty()) getString(R.string.inicio_ola) else getString(R.string.inicio_ola_nome, s.firstName)
        // O layout de tablet não tem avatar.
        binding.avatar?.show(
            s.firstName,
            appContainer.authRepository.session.value?.let { appContainer.profilePhotos.bitmap(it.userId) },
        )
        val streak = streakText(ctx, s.streak)
        binding.textStreak.text = streak

        binding.weekGroup?.let { group ->
            val on = MaterialColors.getColor(group, com.google.android.material.R.attr.colorOnPrimary)
            val off = MaterialColors.getColor(group, com.google.android.material.R.attr.colorOnSurfaceVariant)
            s.week.forEachIndexed { i, done ->
                val dia = group.getChildAt(i)?.findViewById<android.widget.TextView>(R.id.text_dia) ?: return@forEachIndexed
                dia.setBackgroundResource(if (done) R.drawable.painel_circulo_primary else R.drawable.painel_circulo_alto)
                dia.setTextColor(if (done) on else off)
            }
            binding.cardStreak.contentDescription =
                getString(R.string.inicio_streak_desc, streak, s.week.count { it })
        }

        binding.cardNivel?.bind(s.level, s.xpInLevel)
        binding.textLevelXp?.text = getString(R.string.inicio_nivel_xp_curto, s.level, s.xpInLevel, Impact.XP_PER_LEVEL)

        binding.textCo2Hoje.text = getString(R.string.painel_kg, formatNumber(s.todayCo2Kg))
        binding.textAguaHoje.text = getString(R.string.painel_litros, formatNumber(s.todayWaterL))
        binding.textCo2Equiv?.showEquivalent(co2Equivalent(requireContext(), s.todayCo2Kg))
        binding.textAguaEquiv?.showEquivalent(waterEquivalent(requireContext(), s.todayWaterL))

        binding.textSemanaCo2?.text = getString(R.string.painel_kg, formatNumber(s.weekCo2Kg))
        binding.textSemanaDelta?.apply {
            isVisible = s.weekChangePercent != null
            text = s.weekChangePercent?.let { getString(R.string.inicio_semana_delta, signedPercent(it)) }
        }
        binding.chart?.let { chart ->
            val bars = s.weekBars
            chart.setData(bars.map { it.co2Kg }, chartLabels(ctx, Period.WEEK, bars), getString(R.string.impacto_sem_dados))
            chart.contentDescription = chartDescription(
                ctx, getString(R.string.impacto_chart_dia), Period.WEEK, bars, bars.any { it.co2Kg > 0 },
            )
        }

        // O layout de tablet mostra até 4, o de telemóvel 3.
        val limit = if (binding.chart != null) InicioUiState.MAX_RECENT else InicioUiState.PHONE_RECENT
        bindRecent(binding.recentList, s.recent.take(limit)) { id ->
            findNavController().navigate(R.id.detalheFragment, bundleOf(ARG_ACTION_ID to id))
        }
        binding.textRecentEmpty.isVisible = s.recent.isEmpty()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
