package pt.ubi.di.pdm.ecotrack.ui.sync

import androidx.annotation.DrawableRes
import androidx.core.view.isVisible
import pt.ubi.di.pdm.ecotrack.R
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.databinding.ViewSyncBannerBinding
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome

enum class SyncBannerKind { AUTH_REQUIRED, NEEDS_ATTENTION, OFFLINE, SERVER_UNAVAILABLE, SYNCING }

/** [count] é o número de ações a que o subtítulo se refere (pendentes, ou a precisar de revisão). */
data class SyncBanner(val kind: SyncBannerKind, val count: Int)

/**
 * Regras por prioridade. "online" só decide o texto: nunca prova que o servidor respondeu;
 * o que conta é `pending`/`lastOutcome`.
 */
fun syncBanner(summary: SyncSummary, online: Boolean): SyncBanner? = when {
    summary.lastOutcome == SyncOutcome.AUTH_REQUIRED -> SyncBanner(SyncBannerKind.AUTH_REQUIRED, summary.pending)
    summary.needsAttention > 0 -> SyncBanner(SyncBannerKind.NEEDS_ATTENTION, summary.needsAttention)
    summary.pending > 0 && !online -> SyncBanner(SyncBannerKind.OFFLINE, summary.pending)
    summary.pending > 0 && summary.lastOutcome == SyncOutcome.RETRY ->
        SyncBanner(SyncBannerKind.SERVER_UNAVAILABLE, summary.pending)
    summary.pending > 0 -> SyncBanner(SyncBannerKind.SYNCING, summary.pending)
    else -> null
}

@DrawableRes
private fun SyncBannerKind.icon() = when (this) {
    SyncBannerKind.AUTH_REQUIRED, SyncBannerKind.NEEDS_ATTENTION, SyncBannerKind.SERVER_UNAVAILABLE -> R.drawable.ic_sync_warning
    SyncBannerKind.OFFLINE -> R.drawable.ic_sync_cloud_off
    SyncBannerKind.SYNCING -> R.drawable.ic_sync
}

/** Mostra (ou esconde, se null) o banner no layout `view_sync_banner`. */
fun ViewSyncBannerBinding.bind(banner: SyncBanner?) {
    root.isVisible = banner != null
    if (banner == null) return
    val res = root.resources
    icon.setImageResource(banner.kind.icon())
    val n = banner.count
    when (banner.kind) {
        SyncBannerKind.AUTH_REQUIRED -> {
            title.setText(R.string.sync_banner_auth_title)
            subtitle.setText(R.string.sync_banner_auth_subtitle)
        }
        SyncBannerKind.NEEDS_ATTENTION -> {
            title.setText(R.string.sync_banner_attention_title)
            subtitle.text = res.getQuantityString(R.plurals.sync_banner_attention_subtitle, n, n)
        }
        SyncBannerKind.OFFLINE -> {
            title.setText(R.string.sync_banner_offline_title)
            subtitle.text = res.getQuantityString(R.plurals.sync_banner_pending_subtitle, n, n)
        }
        SyncBannerKind.SERVER_UNAVAILABLE -> {
            title.setText(R.string.sync_banner_server_title)
            subtitle.text = res.getQuantityString(R.plurals.sync_banner_server_subtitle, n, n)
        }
        SyncBannerKind.SYNCING -> {
            title.setText(R.string.sync_banner_syncing_title)
            subtitle.text = res.getQuantityString(R.plurals.sync_banner_pending_subtitle, n, n)
        }
    }
}
