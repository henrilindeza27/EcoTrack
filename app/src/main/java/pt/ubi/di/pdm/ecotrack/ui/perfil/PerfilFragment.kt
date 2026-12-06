package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.community.communityRepository
import pt.ubi.di.pdm.ecotrack.profile.ProfilePhotoStore
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos
import pt.ubi.di.pdm.ecotrack.ui.show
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
        binding.avatarFrame.setOnClickListener { choosePhoto() }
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
        binding.avatar.show(state.name, userId?.let { appContainer.profilePhotos.bitmap(it) })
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

    private val userId get() = appContainer.authRepository.session.value?.userId

    /** Seletor de fotos do sistema: não precisa de permissões e só dá acesso à imagem escolhida. */
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) savePhoto(uri)
    }

    private fun choosePhoto() {
        val id = userId ?: return
        val hasPhoto = appContainer.profilePhotos.jpeg(id) != null
        val options = listOfNotNull(R.string.perfil_foto_escolher, R.string.perfil_foto_remover.takeIf { hasPhoto })
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.perfil_foto_alterar)
            .setItems(options.map { getString(it) }.toTypedArray()) { _, which ->
                if (options[which] == R.string.perfil_foto_escolher) {
                    pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                } else {
                    appContainer.profilePhotos.clear(id)
                    afterPhotoChange(id)
                }
            }
            .show()
    }

    private fun savePhoto(uri: Uri) {
        val id = userId ?: return
        val app = requireContext().applicationContext
        viewLifecycleOwner.lifecycleScope.launch {
            val ok = withContext(Dispatchers.IO) {
                runCatching { appContainer.profilePhotos.save(id, ProfilePhotoStore.compress(ProfilePhotoStore.decode(app, uri))) }.isSuccess
            }
            if (ok) {
                afterPhotoChange(id)
                Toast.makeText(app, R.string.perfil_foto_nota, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(app, R.string.perfil_foto_erro, Toast.LENGTH_SHORT).show()
            }
        }
    }

    /** Atualiza o avatar e publica já no ranking (a entrada leva a foto nova ou fica sem ela). */
    private fun afterPhotoChange(id: String) {
        current?.let(::render)
        val store = appContainer.communityRepository.forUser(id, RankScope.GLOBAL)
        lifecycleScope.launch { store.refresh() }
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
