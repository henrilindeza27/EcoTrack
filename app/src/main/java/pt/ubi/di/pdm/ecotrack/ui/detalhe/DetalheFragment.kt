package pt.ubi.di.pdm.ecotrack.ui.detalhe

import pt.ubi.di.pdm.ecotrack.ui.co2Equivalent
import pt.ubi.di.pdm.ecotrack.ui.waterEquivalent
import pt.ubi.di.pdm.ecotrack.ui.showEquivalent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Toast
import androidx.annotation.StringRes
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
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.data.local.ActionEntity
import pt.ubi.di.pdm.ecotrack.databinding.FragmentDetalheBinding
import pt.ubi.di.pdm.ecotrack.domain.ActionSource
import pt.ubi.di.pdm.ecotrack.domain.SyncState
import pt.ubi.di.pdm.ecotrack.ui.ARG_ACTION_ID
import pt.ubi.di.pdm.ecotrack.ui.actionTitle
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.historico.dayLabel
import pt.ubi.di.pdm.ecotrack.ui.historico.relativeDay
import pt.ubi.di.pdm.ecotrack.ui.historico.timeLabel
import pt.ubi.di.pdm.ecotrack.ui.impactLabel
import pt.ubi.di.pdm.ecotrack.ui.labelRes
import java.time.Clock
import java.time.Instant
import java.time.LocalDate

class DetalheFragment : Fragment() {
    private var _binding: FragmentDetalheBinding? = null
    private val binding get() = _binding!!

    private val actionId: String get() = requireArguments().getString(ARG_ACTION_ID)!!

    private val viewModel: DetalheViewModel by viewModels {
        viewModelFactory { initializer { DetalheViewModel(appContainer.actionRepository, actionId) } }
    }

    private var leaving = false

    private class PanelButton(@StringRes val label: Int, val confirm: Boolean, val run: () -> Unit)

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentDetalheBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { findNavController().navigateUp() }
        binding.buttonEditar.setOnClickListener { edit() }
        binding.buttonApagar.setOnClickListener { confirmDelete() }
        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.state.collect { render(it) }
            }
        }
    }

    private fun edit() = findNavController().navigate(R.id.registarFragment, bundleOf(ARG_ACTION_ID to actionId))

    private fun render(state: DetalheUiState) {
        when (state) {
            DetalheUiState.Loading -> Unit
            is DetalheUiState.Gone -> {
                if (leaving) return
                leaving = true
                if (!state.byUser) Toast.makeText(requireContext(), R.string.detalhe_ja_nao_existe, Toast.LENGTH_SHORT).show()
                findNavController().navigateUp()
            }
            is DetalheUiState.Content -> {
                renderAction(state.action)
                renderAttention(state.action, state.attention)
            }
        }
    }

    private fun renderAction(a: ActionEntity) {
        val context = requireContext()
        binding.imagePhoto.isVisible = a.photoUri != null
        a.photoUri?.let { binding.imagePhoto.setImageURI(Uri.parse(it)) }
        binding.textTitle.text = actionTitle(context, a.type, a.quantity)

        val clock = Clock.systemDefaultZone()
        val at = Instant.ofEpochMilli(a.occurredAt).atZone(clock.zone)
        binding.textMeta.text = getString(
            R.string.detalhe_meta,
            dayLabel(context, at.toLocalDate(), relativeDay(at.toLocalDate(), LocalDate.now(clock))),
            timeLabel(at.toLocalTime()),
            getString(a.type.category.labelRes()),
            getString(if (a.source == ActionSource.SENSOR) R.string.detalhe_origem_sensor else R.string.detalhe_origem_manual),
        )

        if (a.waterL > 0 && a.co2Kg == 0.0) {
            binding.textImpactLabel.setText(R.string.detalhe_agua_titulo)
            binding.textImpactValue.text = getString(R.string.detalhe_agua_valor, formatNumber(a.waterL))
            binding.textImpactEquiv.showEquivalent(waterEquivalent(requireContext(), a.waterL))
        } else {
            binding.textImpactLabel.setText(R.string.detalhe_co2_titulo)
            binding.textImpactValue.text = getString(R.string.detalhe_co2_valor, formatNumber(a.co2Kg))
            binding.textImpactEquiv.showEquivalent(co2Equivalent(requireContext(), a.co2Kg))
        }
        binding.textXp.text = getString(R.string.detalhe_recompensa_valor, a.xp)

        val (icon, title) = when (a.syncState) {
            SyncState.PENDING -> R.drawable.ic_sync to R.string.sync_pending
            SyncState.SYNCED -> R.drawable.ic_sync_done to R.string.sync_synced
            SyncState.NEEDS_ATTENTION -> R.drawable.ic_sync_warning to R.string.sync_attention
        }
        val tint = MaterialColors.getColor(
            binding.root,
            if (a.syncState == SyncState.NEEDS_ATTENTION) androidx.appcompat.R.attr.colorError
            else com.google.android.material.R.attr.colorOnSurfaceVariant,
        )
        binding.iconSync.setImageResource(icon)
        binding.iconSync.setColorFilter(tint)
        binding.textSyncTitle.setText(title)
        binding.textSyncTitle.setTextColor(tint)
        binding.textSyncLong.isVisible = a.syncState == SyncState.PENDING
        binding.textLink.text = getString(R.string.detalhe_link, a.id)
    }

    private fun renderAttention(a: ActionEntity, panel: AttentionPanel?) {
        binding.cardAttention.isVisible = panel != null
        if (panel == null) return
        val context = requireContext()
        val vm = viewModel
        val (message, first, second) = when (panel.kind) {
            AttentionKind.CONFLICT_EDIT -> Triple(
                getString(R.string.detalhe_atencao_conflito),
                PanelButton(R.string.detalhe_btn_manter_minha, true, vm::keepMine),
                PanelButton(R.string.detalhe_btn_usar_servidor, true, vm::useServer),
            )
            AttentionKind.CONFLICT_DELETE -> Triple(
                getString(R.string.detalhe_atencao_conflito_apagar),
                PanelButton(R.string.detalhe_btn_apagar_mesmo_assim, true, vm::keepMine),
                PanelButton(R.string.detalhe_btn_manter_servidor, true, vm::useServer),
            )
            AttentionKind.NOT_FOUND -> Triple(
                getString(R.string.detalhe_atencao_nao_encontrada),
                PanelButton(R.string.detalhe_btn_voltar_criar, false, vm::keepMine),
                PanelButton(R.string.detalhe_btn_apagar_tambem, true, vm::useServer),
            )
            AttentionKind.INVALID -> Triple(
                getString(R.string.detalhe_atencao_invalida, panel.errorMessage.orEmpty()),
                PanelButton(R.string.detalhe_editar, false, ::edit),
                PanelButton(R.string.detalhe_btn_descartar, true, vm::useServer),
            )
        }
        binding.textAttentionMessage.text = message

        val server = panel.serverCopy.takeIf { panel.kind == AttentionKind.CONFLICT_EDIT }
        binding.textAttentionLocal.isVisible = server != null
        binding.textAttentionServer.isVisible = server != null
        if (server != null) {
            binding.textAttentionLocal.text = getString(
                R.string.detalhe_versao_local,
                "${actionTitle(context, a.type, a.quantity)} · ${impactLabel(context, a.co2Kg, a.waterL)}",
            )
            binding.textAttentionServer.text = getString(
                R.string.detalhe_versao_servidor,
                "${actionTitle(context, server.type, server.quantity)} · ${impactLabel(context, server.co2Kg, server.waterL)}",
            )
        }
        bindPanelButton(binding.buttonAttentionPrimary, first)
        bindPanelButton(binding.buttonAttentionSecondary, second)
    }

    private fun bindPanelButton(button: com.google.android.material.button.MaterialButton, spec: PanelButton) {
        button.setText(spec.label)
        button.setOnClickListener {
            if (!spec.confirm) spec.run()
            else MaterialAlertDialogBuilder(requireContext())
                .setTitle(spec.label)
                .setMessage(R.string.detalhe_confirmar_mensagem)
                .setPositiveButton(spec.label) { _, _ -> spec.run() }
                .setNegativeButton(R.string.detalhe_cancelar, null)
                .show()
        }
    }

    private fun confirmDelete() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.detalhe_apagar_titulo)
            .setMessage(R.string.detalhe_apagar_mensagem)
            .setPositiveButton(R.string.detalhe_apagar_confirmar) { _, _ -> viewModel.delete() }
            .setNegativeButton(R.string.detalhe_cancelar, null)
            .show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _binding = null
    }
}
