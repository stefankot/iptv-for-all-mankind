package pl.iptv.owntv.uinuvio.catchup

import android.util.Log
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import kotlinx.coroutines.delay
import pl.iptv.owntv.uinuvio.R
import pl.iptv.owntv.uinuvio.ds.NuvioColor
import pl.iptv.owntv.uinuvio.ds.NuvioIcon
import pl.iptv.owntv.uinuvio.ds.NuvioRadius
import pl.iptv.owntv.uinuvio.ds.NuvioSize
import pl.iptv.owntv.uinuvio.ds.NuvioSpacing
import pl.iptv.owntv.uinuvio.ds.NuvioSurface
import pl.iptv.owntv.uinuvio.ds.NuvioSurfaceKind
import pl.iptv.owntv.uinuvio.ds.NuvioTag
import pl.iptv.owntv.uinuvio.ds.NuvioTagKind
import pl.iptv.owntv.uinuvio.ds.NuvioText
import pl.iptv.owntv.uinuvio.ds.NuvioTextVariant
import pl.iptv.owntv.uinuvio.ds.NuvioTone
import pl.iptv.owntv.uinuvio.engine.NuvioChannel
import pl.iptv.owntv.uinuvio.engine.NuvioEngineRepository
import pl.iptv.owntv.uinuvio.engine.NuvioProgramme
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap

/**
 * Oferta omijania reklam (`ForgeArchiveOffer` + `NiuniaArchiveOfferCard`):
 * po 15 s na kanale na zywo szuka w tle wczesniejszej emisji tego samego odcinka w archiwum.
 * Gdy znajdzie odpowiadajacy strumien, wyswietla karte w prawym gornym rogu na 15 s (bez fokusu).
 */
class NuvioArchiveOffer(
    private val repo: NuvioEngineRepository,
    private val airingRace: NuvioAiringRace,
) {
    data class Offer(
        val liveChannelId: Long,
        val win: NuvioAiringRace.Win,
    )

    var currentOffer by mutableStateOf<Offer?>(null)
        private set

    private val askedKeys = Collections.newSetFromMap(ConcurrentHashMap<String, Boolean>())

    fun clear() {
        currentOffer = null
    }

    suspend fun watchChannel(channel: NuvioChannel, isArchivePlaying: Boolean) {
        currentOffer = null
        if (isArchivePlaying) return
        delay(SETTLE_MS)
        val now = System.currentTimeMillis()
        val progs = repo.loadGuideRow(channel, now - 60_000L, now + 60_000L, withDescription = true)
        val onAir = progs.firstOrNull { it.isLiveAt(now) } ?: return
        val key = "${channel.id}|${onAir.startMs}"
        if (!askedKeys.add(key)) return
        val win = runCatching { airingRace.findEarlierCompleted(channel, onAir) }
            .onFailure { Log.w(TAG, "findEarlier: ${it.javaClass.simpleName}: ${it.message}") }
            .getOrNull() ?: return
        currentOffer = Offer(channel.id, win)
        Log.i(TAG, "AdSkip offer: '${onAir.title}' dostepne w archiwum na ${win.channel.displayName}")
        delay(SHOW_MS)
        if (currentOffer?.win == win) currentOffer = null
    }

    companion object {
        private const val TAG = "ForkNuvioAdSkip"
        private const val SETTLE_MS = 15_000L
        private const val SHOW_MS = 15_000L
    }
}

@Composable
fun NuvioArchiveOfferCard(
    offer: NuvioArchiveOffer.Offer?,
    visible: Boolean,
) {
    if (offer == null || !visible) return
    val p = NuvioColor
    Box(
        Modifier
            .fillMaxSize()
            .padding(top = NuvioSpacing.Space40 * 2, end = NuvioSpacing.Space40),
        contentAlignment = Alignment.TopEnd,
    ) {
        NuvioSurface(
            kind = NuvioSurfaceKind.Panel,
            shape = RoundedCornerShape(NuvioRadius.Radius16),
        ) {
            Row(
                Modifier.padding(horizontal = NuvioSpacing.Space16, vertical = NuvioSpacing.Space12),
                horizontalArrangement = Arrangement.spacedBy(NuvioSpacing.Space12),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .clip(CircleShape)
                        .background(p.fill24)
                        .padding(NuvioSpacing.Space8),
                ) {
                    NuvioIcon("history", size = NuvioSize.Icon20, tint = p.text)
                }
                Column(verticalArrangement = Arrangement.spacedBy(NuvioSpacing.Space4)) {
                    NuvioText(stringResource(R.string.nuvio_adskip_title), variant = NuvioTextVariant.Label, lines = 1)
                    NuvioText(
                        stringResource(R.string.nuvio_adskip_sub, offer.win.channel.displayName),
                        variant = NuvioTextVariant.CaptionRegular,
                        tone = NuvioTone.Secondary,
                        lines = 1,
                    )
                }
                NuvioTag(stringResource(R.string.nuvio_adskip_ok), NuvioTagKind.BadgeStrong)
            }
        }
    }
}
