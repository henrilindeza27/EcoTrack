package pt.ubi.di.pdm.ecotrack.ui.sync

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import pt.ubi.di.pdm.ecotrack.data.SyncSummary
import pt.ubi.di.pdm.ecotrack.sync.SyncOutcome

class SyncBannerTest {
    private fun summary(pending: Int = 0, attention: Int = 0, outcome: SyncOutcome? = null) =
        SyncSummary(pending, attention, lastPullAt = 1L, lastOutcome = outcome)

    @Test fun authRequired() =
        assertEquals(SyncBanner(SyncBannerKind.AUTH_REQUIRED, 0), syncBanner(summary(outcome = SyncOutcome.AUTH_REQUIRED), true))

    @Test fun authRequiredBeatsEverything() =
        assertEquals(
            SyncBannerKind.AUTH_REQUIRED,
            syncBanner(summary(pending = 3, attention = 2, outcome = SyncOutcome.AUTH_REQUIRED), false)?.kind,
        )

    @Test fun needsAttention() =
        assertEquals(SyncBanner(SyncBannerKind.NEEDS_ATTENTION, 2), syncBanner(summary(attention = 2), true))

    @Test fun attentionBeatsPending() =
        assertEquals(SyncBanner(SyncBannerKind.NEEDS_ATTENTION, 1), syncBanner(summary(pending = 4, attention = 1), false))

    @Test fun offlineWithPending() =
        assertEquals(SyncBanner(SyncBannerKind.OFFLINE, 3), syncBanner(summary(pending = 3), false))

    @Test fun onlineRetryIsServerUnavailable() =
        assertEquals(SyncBanner(SyncBannerKind.SERVER_UNAVAILABLE, 2), syncBanner(summary(pending = 2, outcome = SyncOutcome.RETRY), true))

    @Test fun offlineWithRetryStillOffline() =
        assertEquals(SyncBannerKind.OFFLINE, syncBanner(summary(pending = 2, outcome = SyncOutcome.RETRY), false)?.kind)

    @Test fun onlinePendingIsSyncing() =
        assertEquals(SyncBanner(SyncBannerKind.SYNCING, 1), syncBanner(summary(pending = 1, outcome = SyncOutcome.DONE), true))

    @Test fun nothingToShow() {
        assertNull(syncBanner(summary(), true))
        assertNull(syncBanner(summary(outcome = SyncOutcome.RETRY), false))
    }
}
