package pt.ubi.di.pdm.ecotrack.ui.comunidade

import android.content.Intent
import android.graphics.Typeface
import android.graphics.Bitmap
import android.content.res.ColorStateList
import android.os.Bundle
import android.text.InputFilter
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.view.animation.DecelerateInterpolator
import android.view.animation.OvershootInterpolator
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.view.accessibility.AccessibilityNodeInfoCompat.AccessibilityActionCompat
import androidx.core.view.isVisible
import androidx.fragment.app.Fragment
import androidx.fragment.app.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.google.android.material.color.MaterialColors
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.R as MR
import kotlinx.coroutines.launch
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.appContainer
import pt.ubi.di.pdm.ecotrack.community.AddFriendResult
import pt.ubi.di.pdm.ecotrack.community.FRIEND_CODE_LENGTH
import pt.ubi.di.pdm.ecotrack.community.RankScope
import pt.ubi.di.pdm.ecotrack.community.communityRepository
import pt.ubi.di.pdm.ecotrack.databinding.DialogAdicionarAmigoBinding
import pt.ubi.di.pdm.ecotrack.databinding.FragmentComunidadeBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemComunidadeLinhaBinding
import pt.ubi.di.pdm.ecotrack.databinding.ItemComunidadePodioBinding
import pt.ubi.di.pdm.ecotrack.discover.Notice
import pt.ubi.di.pdm.ecotrack.discover.ScreenMode
import pt.ubi.di.pdm.ecotrack.sync.observeOnline
import pt.ubi.di.pdm.ecotrack.profile.ProfilePhotoStore
import pt.ubi.di.pdm.ecotrack.profile.profilePhotos
import pt.ubi.di.pdm.ecotrack.ui.formatNumber
import pt.ubi.di.pdm.ecotrack.ui.show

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
                    friends = repository.api,
                )
            }
        }
    }

    private var rankingKey: Any? = null
    private val decoded = HashMap<String, Bitmap?>()
    private val myName get() = appContainer.authRepository.session.value?.name.orEmpty()
    private var myPhoto: Bitmap? = null

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View {
        _binding = FragmentComunidadeBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        myPhoto = appContainer.authRepository.session.value?.userId?.let { appContainer.profilePhotos.bitmap(it) }
        // Com Firebase o ranking é real; o aviso só vale em demonstração.
        binding.demo.root.isVisible = !appContainer.cloudEnabled
        binding.toggleScope.addOnButtonCheckedListener { _, id, checked ->
            if (checked) viewModel.setScope(if (id == R.id.button_global) RankScope.GLOBAL else RankScope.AMIGOS)
        }
        binding.faixa.buttonTentar.setOnClickListener { viewModel.retry() }
        binding.buttonEmptyTentar.setOnClickListener { viewModel.retry() }
        binding.buttonPartilharCodigo.setOnClickListener { invite() }
        binding.buttonAdicionar.setOnClickListener { askFriendCode() }

        viewLifecycleOwner.lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                viewModel.loadFriendCode()
                launch { viewModel.state.collect(::render) }
                viewModel.friendCode.collect { code ->
                    binding.textCodigo.text = code ?: getString(R.string.comunidade_codigo_vazio)
                    binding.blocoCodigo.contentDescription = code?.let { getString(R.string.comunidade_codigo_desc, it.toList().joinToString(" ")) }
                }
            }
        }
    }

    /** Só abre o seletor do sistema; funciona sem ligação (sem código, convida sem ele). */
    private fun invite() {
        val code = viewModel.friendCode.value
        val text = code?.let { getString(R.string.comunidade_convidar_texto, it) }
            ?: getString(R.string.comunidade_convidar_texto_sem_codigo)
        val send = Intent(Intent.ACTION_SEND)
            .setType("text/plain")
            .putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, getString(R.string.comunidade_convidar_escolher)))
    }

    private fun askFriendCode() {
        val dialogBinding = DialogAdicionarAmigoBinding.inflate(layoutInflater)
        // Também com teclado físico, onde textCapCharacters não se aplica.
        dialogBinding.editCodigo.filters = arrayOf(InputFilter.AllCaps(), InputFilter.LengthFilter(FRIEND_CODE_LENGTH))
        val dialog = MaterialAlertDialogBuilder(requireContext())
            .setTitle(R.string.comunidade_adicionar)
            .setView(dialogBinding.root)
            .setNegativeButton(R.string.comunidade_cancelar, null)
            .setPositiveButton(R.string.comunidade_adicionar_ok) { _, _ -> addFriend(dialogBinding.editCodigo.text?.toString().orEmpty()) }
            .create()
        dialogBinding.editCodigo.setOnEditorActionListener { _, _, _ ->
            dialog.dismiss()
            addFriend(dialogBinding.editCodigo.text?.toString().orEmpty())
            true
        }
        dialog.show()
        dialogBinding.editCodigo.requestFocus()
    }

    private fun addFriend(code: String) {
        binding.buttonAdicionar.isEnabled = false
        viewModel.addFriend(code) { result ->
            val b = _binding ?: return@addFriend
            b.buttonAdicionar.isEnabled = true
            val message = when (result) {
                AddFriendResult.ADDED -> R.string.comunidade_adicionado
                AddFriendResult.NOT_FOUND -> R.string.comunidade_nao_encontrado
                AddFriendResult.SELF -> R.string.comunidade_proprio_codigo
                AddFriendResult.FAILED -> R.string.comunidade_falhou
            }
            Snackbar.make(b.root, message, Snackbar.LENGTH_LONG).setAnchorView(b.buttonAdicionar).show()
        }
    }

    private fun confirmRemove(row: RankRow) {
        val id = row.id ?: return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(getString(R.string.comunidade_remover_titulo, row.name))
            .setMessage(R.string.comunidade_remover_texto)
            .setNegativeButton(R.string.comunidade_cancelar, null)
            .setPositiveButton(R.string.comunidade_remover) { _, _ ->
                viewModel.removeFriend(id) { ok ->
                    val b = _binding ?: return@removeFriend
                    Snackbar.make(b.root, if (ok) R.string.comunidade_removido else R.string.comunidade_falhou, Snackbar.LENGTH_LONG)
                        .setAnchorView(b.buttonAdicionar).show()
                }
            }
            .show()
    }

    /** Nos Amigos, manter premido (ou a ação de acessibilidade) remove o amigo. */
    private fun allowRemove(view: View, row: RankRow, scope: RankScope) {
        if (scope != RankScope.AMIGOS || row.isMe || row.id == null) return
        view.setOnLongClickListener { confirmRemove(row); true }
        ViewCompat.replaceAccessibilityAction(
            view,
            AccessibilityActionCompat.ACTION_LONG_CLICK,
            getString(R.string.comunidade_remover),
        ) { _, _ -> confirmRemove(row); true }
    }

    private fun render(state: ComunidadeUiState) {
        val buttonId = if (state.scope == RankScope.GLOBAL) R.id.button_global else R.id.button_amigos
        if (binding.toggleScope.checkedButtonId != buttonId) binding.toggleScope.check(buttonId)
        binding.cardAmigos.isVisible = state.scope == RankScope.AMIGOS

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

        if (state.mode == ScreenMode.LOADING) {
            rankingKey = null
            binding.podio.removeAllViews()
            binding.lista.removeAllViews()
            binding.lista.contentDescription = getString(R.string.descobrir_a_carregar)
            repeat(3) { layoutInflater.inflate(R.layout.item_descobrir_esqueleto, binding.lista, true) }
            return
        }
        // Só reconstrói (e anima) quando o ranking muda, não a cada mudança do indicador de estado.
        val key = Triple(state.scope, state.podium, state.rest)
        if (key == rankingKey) return
        rankingKey = key
        binding.podio.removeAllViews()
        binding.lista.removeAllViews()
        binding.lista.contentDescription = null
        val leader = state.podium.firstOrNull()?.co2Kg ?: 0.0
        // Pódio visual: 2.º, 1.º, 3.º.
        // Sempre três colunas, para o pódio ficar centrado mesmo com uma ou duas pessoas.
        listOf(1, 0, 2).forEach { i ->
            state.podium.getOrNull(i)?.let { addPodium(it, state.scope) }
                ?: binding.podio.addView(View(requireContext()), LinearLayout.LayoutParams(0, 0, 1f))
        }
        state.rest.forEachIndexed { i, row -> addRow(row, leader, i, state.scope) }
    }

    private fun nameOf(row: RankRow) = if (row.isMe) getString(R.string.comunidade_tu) else row.name

    private fun description(row: RankRow) =
        getString(R.string.comunidade_lugar, row.position, nameOf(row), formatNumber(row.co2Kg))

    /** A minha foto vem do dispositivo; a dos outros vem do ranking (base64), descodificada uma vez. */
    private fun photoOf(row: RankRow): Bitmap? =
        if (row.isMe) myPhoto
        else row.photo?.let { p -> decoded.getOrPut(p) { ProfilePhotoStore.fromBase64(p) } }

    private fun avatarName(row: RankRow) = if (row.isMe) myName else row.name

    private fun addPodium(row: RankRow, scope: RankScope) {
        val item = ItemComunidadePodioBinding.inflate(layoutInflater, binding.podio, true)
        val density = resources.displayMetrics.density
        item.avatar.show(avatarName(row), photoOf(row))
        item.textNome.text = nameOf(row)
        item.textValor.text = getString(R.string.comunidade_kg, formatNumber(row.co2Kg))
        item.pedestal.text = row.position.toString()
        val (height, avatar, medal) = when (row.position) {
            1 -> Triple(96, 80, R.color.medalha_ouro)
            2 -> Triple(68, 64, R.color.medalha_prata)
            else -> Triple(48, 64, R.color.medalha_bronze)
        }
        item.pedestal.layoutParams.height = (height * density).toInt()
        item.avatar.root.layoutParams.apply { width = (avatar * density).toInt(); this.height = width }
        item.medalha.backgroundTintList = ColorStateList.valueOf(ContextCompat.getColor(requireContext(), medal))
        if (row.position == 1) {
            item.pedestal.backgroundTintList = ColorStateList.valueOf(MaterialColors.getColor(item.pedestal, androidx.appcompat.R.attr.colorPrimary))
            item.pedestal.setTextColor(MaterialColors.getColor(item.pedestal, MR.attr.colorOnPrimary))
        }
        if (row.isMe) item.textNome.setTypeface(item.textNome.typeface, Typeface.BOLD)
        item.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        item.root.contentDescription = description(row)
        allowRemove(item.root, row, scope)

        // O degrau sobe a partir do chão e o avatar aparece por cima; o 1.º lugar primeiro.
        val delay = when (row.position) { 1 -> 0L; 2 -> 120L; else -> 220L }
        item.pedestal.pivotY = item.pedestal.layoutParams.height.toFloat()
        item.pedestal.scaleY = 0f
        item.pedestal.animate().scaleY(1f).setStartDelay(delay).setDuration(450).setInterpolator(DecelerateInterpolator()).start()
        item.avatarFrame.alpha = 0f
        item.avatarFrame.scaleX = 0.6f
        item.avatarFrame.scaleY = 0.6f
        item.avatarFrame.animate().alpha(1f).scaleX(1f).scaleY(1f).setStartDelay(delay + 250).setDuration(350)
            .setInterpolator(OvershootInterpolator()).start()
    }

    private fun addRow(row: RankRow, leader: Double, index: Int, scope: RankScope) {
        val item = ItemComunidadeLinhaBinding.inflate(layoutInflater, binding.lista, true)
        item.textPosicao.text = row.position.toString()
        item.avatar.show(avatarName(row), photoOf(row))
        item.textNome.text = nameOf(row)
        item.textValor.text = getString(R.string.comunidade_kg, formatNumber(row.co2Kg))
        if (row.isMe) item.root.setBackgroundResource(R.drawable.comunidade_linha_eu)
        item.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
        item.root.contentDescription = description(row)
        allowRemove(item.root, row, scope)

        val percent = if (leader > 0) (row.co2Kg / leader * 100).toInt().coerceIn(0, 100) else 0
        item.root.alpha = 0f
        item.root.translationY = 24 * resources.displayMetrics.density
        item.root.animate().alpha(1f).translationY(0f).setStartDelay(300L + index * 50L).setDuration(280)
            .setInterpolator(DecelerateInterpolator())
            .withEndAction { _binding?.let { item.barra.setProgressCompat(percent, true) } }
            .start()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        rankingKey = null
        _binding = null
    }
}
