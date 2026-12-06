package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentPerfilBinding
import pt.ubi.di.pdm.ecotrack.settings.Settings
import pt.ubi.di.pdm.ecotrack.settings.settings
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import pt.ubi.di.pdm.ecotrack.ui.historico.RelativeDay
import pt.ubi.di.pdm.ecotrack.ui.historico.dayLabel
import pt.ubi.di.pdm.ecotrack.ui.historico.relativeDay
import pt.ubi.di.pdm.ecotrack.ui.historico.timeLabel
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

class PerfilFragment : Fragment() {
    private var _binding: FragmentPerfilBinding? = null
    private val binding get() = _binding!!

    private val viewModel: PerfilViewModel by viewModels {
        viewModelFactory {
            initializer {
                PerfilViewModel(
                    appContainer.authRepository, appContainer.actionRepository, appContainer.settings,
                    appContainer.context.observeOnline(),
                )
            }
        }
    }

    private val ask = NotificationAsk(this) { viewModel.setDailyReminder(false) }
    private var current: PerfilUiState? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentPerfilBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val nav = findNavController()
        binding.switchDaily.setOnCheckedChangeListener { _, on ->
            if (on == current?.settings?.dailyReminder) return@setOnCheckedChangeListener
            viewModel.setDailyReminder(on)
            if (on) ask.ask()
        }
        binding.switchNotifications.setOnCheckedChangeListener { _, on ->
            if (on != current?.settings?.notificationsEnabled) viewModel.setNotifications(on)
        }
        binding.rowHour.setOnClickListener { nav.navigate(R.id.lembretesFragment) }
        binding.rowSecurity.setOnClickListener { nav.navigate(R.id.segurancaFragment) }
        binding.rowGoal.setOnClickListener { chooseGoal() }
        binding.rowSync.setOnClickListener {
            if (current?.sync is SyncLine.Attention) nav.navigate(R.id.historicoFragment)
        }
        binding.buttonSignout.setOnClickListener {
            viewLifecycleOwner.lifecycleScope.launch {
                confirmSignOut(viewModel.exit.unsyncedCount()) { viewModel.exit.signOut() }
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                launch { viewModel.state.collect { it?.let(::render) } }
                launch { viewModel.exit.finished.collect { if (it) goToWelcome() } }
            }
        }
    }

    private fun render(state: PerfilUiState) {
        current = state
        val s = state.settings
        binding.textInitial.text = state.name.trim().take(1).uppercase()
        binding.textName.text = state.name
        binding.textLevel.text = getString(R.string.perfil_nivel, state.level, state.xpInLevel)
        binding.switchDaily.isChecked = s.dailyReminder
        binding.switchNotifications.isChecked = s.notificationsEnabled
        binding.textHour.text = getString(R.string.perfil_hora_valor, s.reminderHour, s.reminderMinute)
        binding.textGoal.text = resources.getQuantityString(R.plurals.perfil_meta_valor, s.weeklyGoal, s.weeklyGoal)
        binding.textSync.text = syncText(state.sync)
        binding.rowSync.isClickable = state.sync is SyncLine.Attention
    }

    private fun syncText(line: SyncLine): String = when (line) {
        is SyncLine.Synced -> {
            val base = getString(R.string.perfil_sync_ok)
            line.lastPullAt?.let { base + "\n" + lastUpdate(it) } ?: base
        }
        is SyncLine.Pending -> resources.getQuantityString(R.plurals.perfil_sync_pendentes, line.count, line.count) +
            if (line.offline) " · " + getString(R.string.perfil_sync_sem_ligacao) else ""
        is SyncLine.Attention -> resources.getQuantityString(R.plurals.perfil_sync_atencao, line.count, line.count)
        SyncLine.AuthRequired -> getString(R.string.perfil_sync_expirada)
    }

    private fun lastUpdate(epochMs: Long): String {
        val clock = Clock.systemDefaultZone()
        val at = Instant.ofEpochMilli(epochMs).atZone(clock.zone)
        val date = at.toLocalDate()
        val time = timeLabel(at.toLocalTime())
        return when (val rel = relativeDay(date, LocalDate.now(clock))) {
            RelativeDay.TODAY -> getString(R.string.perfil_sync_ultima_hoje, time)
            RelativeDay.YESTERDAY -> getString(R.string.perfil_sync_ultima_ontem, time)
            RelativeDay.OTHER -> getString(R.string.perfil_sync_ultima_outro, dayLabel(requireContext(), date, rel), time)
        }
    }

    private fun chooseGoal() {
        val goals = (Settings.MIN_GOAL..Settings.MAX_GOAL).toList()
        val items = goals.map { resources.getQuantityString(R.plurals.perfil_meta_valor, it, it) }.toTypedArray()
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.perfil_meta)
            .setSingleChoiceItems(items, goals.indexOf(current?.settings?.weeklyGoal)) { dialog, which ->
                viewModel.setWeeklyGoal(goals[which])
                dialog.dismiss()
            }
            .setNegativeButton(R.string.perfil_cancelar, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
