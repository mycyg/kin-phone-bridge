package dev.kinbridge.ui.screens.almanac.pages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.OutingKind
import dev.kinbridge.ui.OutingNow
import dev.kinbridge.ui.PageKind
import dev.kinbridge.ui.Words
import dev.kinbridge.ui.glass.KinSign
import dev.kinbridge.ui.glass.LivingGlassButton
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.type
import kotlinx.coroutines.delay

/** How long it takes her to be home, or to put down what she holds. */
private const val OnTheWayMs = 20_000L

/** What of it one sees at which kind of things. */
internal fun OutingKind.isSeenAt(kind: PageKind?) = kind == null || kind == if (this == OutingKind.WANDER) PageKind.OUTING else PageKind.CREATION

/** Whom one has called just now. She is out no more for the phone, but not home yet either. */
internal class Called {
    val kinds = mutableStateMapOf<OutingKind, Unit>()
}

/** While she is out: one living line, and the way to call her back. */
@Composable
internal fun OutNow(out: List<OutingNow>, called: Called, stop: (OutingKind) -> Unit, modifier: Modifier = Modifier) {
    Column(modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp)) {
        OutingKind.entries.forEach { kind ->
            val trip = out.firstOrNull { it.kind == kind }
            if (kind in called.kinds) {
                LaunchedEffect(kind) { delay(OnTheWayMs); called.kinds -= kind }
                OutLine(if (kind == OutingKind.WANDER) "叫过她了，正往回走" else "跟她说了，这就停下")
            } else if (trip != null) OutLine(Words.outingSays(trip)) {
                LivingGlassButton(if (kind == OutingKind.WANDER) "叫她回来" else "让她停一停", { called.kinds[kind] = Unit; stop(kind) })
            }
        }
    }
}

@Composable
private fun OutLine(says: String, action: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(start = 4.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
        KinSign(size = 22.dp)
        Words(says, Modifier.weight(1f).padding(vertical = 13.dp).semantics { liveRegion = LiveRegionMode.Polite }, type.voiceM, lines = 3)
        action()
    }
}
