package pt.ubi.di.pdm.ecotrack.ui.perfil

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.appcompat.content.res.AppCompatResources
import androidx.core.app.NotificationManagerCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import androidx.navigation.fragment.findNavController
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipDrawable
import com.google.android.material.timepicker.MaterialTimePicker
import com.google.android.material.timepicker.TimeFormat
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.databinding.FragmentLembretesBinding
import pt.ubi.di.pdm.ecotrack.reminders.body
import pt.ubi.di.pdm.ecotrack.reminders.title
import pt.ubi.di.pdm.ecotrack.settings.settings
import java.time.DayOfWeek
import java.time.format.TextStyle
import java.util.Locale

class LembretesFragment : Fragment() {
    private var _binding: FragmentLembretesBinding? = null
    private val binding get() = _binding!!

    private val viewModel: LembretesViewModel by viewModels {
        viewModelFactory { initializer { LembretesViewModel(appContainer.settings, appContainer.actionRepository) } }
    }

    private var denied = false
    private val ask = NotificationAsk(this) {
        denied = true
        viewModel.setDailyReminder(false)
        showPermission()
    }
    private var current: LembretesUiState? = null
    private val chips = mutableMapOf<DayOfWeek, Chip>()

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentLembretesBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        val pt = Locale.forLanguageTag("pt-PT")
        // Segunda a domingo: S T Q Q S S D
        DayOfWeek.entries.forEach { day ->
            chips[day] = Chip(requireContext()).apply {
                setChipDrawable(
                    ChipDrawable.createFromAttributes(
                        requireContext(), null, 0, com.google.android.material.R.style.Widget_Material3_Chip_Filter,
                    ),
                )
                text = day.getDisplayName(TextStyle.NARROW, pt).uppercase()
                contentDescription = day.getDisplayName(TextStyle.FULL, pt)
                isCheckable = true
                isCheckedIconVisible = false
                setChipBackgroundColorResource(R.color.lembretes_dia_fundo)
                setTextColor(AppCompatResources.getColorStateList(context, R.color.lembretes_dia_texto))
                // Clique e não OnCheckedChange: este também dispara em render() e gravava dias a menos.
                setOnClickListener { onDaysChanged() }
                binding.chipGroupDays.addView(this)
            }
        }
        binding.switchDaily.setOnCheckedChangeListener { _, on ->
            if (on == current?.settings?.dailyReminder) return@setOnCheckedChangeListener
            if (on) denied = false
            viewModel.setDailyReminder(on)
            if (on) ask.ask()
        }
        binding.switchWifi.setOnCheckedChangeListener { _, on ->
            if (on != current?.settings?.wifiOnly) viewModel.setWifiOnly(on)
        }
        binding.switchStreak.setOnCheckedChangeListener { _, on ->
            if (on != current?.settings?.streakAlert) viewModel.setStreakAlert(on)
        }
        binding.rowTime.setOnClickListener { pickTime() }
        binding.buttonSettings.setOnClickListener {
            startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, requireContext().packageName),
            )
        }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect { render(it) } }
        }
    }

    override fun onResume() {
        super.onResume()
        showPermission()
    }

    private fun showPermission() {
        val b = _binding ?: return
        val on = NotificationManagerCompat.from(requireContext()).areNotificationsEnabled()
        b.textPermission.setText(if (on) R.string.lembretes_permissao_ativa else R.string.lembretes_permissao_desativada)
        b.textPermissionNote.isVisible = denied && !on
    }

    private fun render(state: LembretesUiState) {
        current = state
        val s = state.settings
        binding.switchDaily.isChecked = s.dailyReminder
        binding.switchWifi.isChecked = s.wifiOnly
        binding.switchStreak.isChecked = s.streakAlert
        binding.textTime.text = getString(R.string.perfil_hora_valor, s.reminderHour, s.reminderMinute)
        chips.forEach { (day, chip) -> if (chip.isChecked != (day in s.reminderDays)) chip.isChecked = day in s.reminderDays }
        binding.textPreviewTitle.text = state.preview.title(resources)
        binding.textPreviewBody.text = state.preview.body(resources)
    }

    private fun onDaysChanged() {
        val picked = chips.filterValues { it.isChecked }.keys
        if (picked != current?.settings?.reminderDays) viewModel.setDays(picked)
    }

    private fun pickTime() {
        val s = current?.settings ?: return
        MaterialTimePicker.Builder()
            .setTimeFormat(TimeFormat.CLOCK_24H)
            .setHour(s.reminderHour)
            .setMinute(s.reminderMinute)
            .setTitleText(R.string.lembretes_hora)
            .build()
            .also { picker -> picker.addOnPositiveButtonClickListener { viewModel.setTime(picker.hour, picker.minute) } }
            .show(childFragmentManager, "time")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        chips.clear()
        _binding = null
    }
}
