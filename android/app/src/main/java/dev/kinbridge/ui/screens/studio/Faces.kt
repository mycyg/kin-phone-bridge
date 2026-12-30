package dev.kinbridge.ui.screens.studio

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.kinbridge.ui.Helper
import dev.kinbridge.ui.art.Face
import dev.kinbridge.ui.art.HelperSign
import dev.kinbridge.ui.art.rememberSign
import dev.kinbridge.ui.everyone
import dev.kinbridge.ui.glass.GlassIcon
import dev.kinbridge.ui.glass.GlassIcons
import dev.kinbridge.ui.glass.KinSign
import dev.kinbridge.ui.kinHelper
import dev.kinbridge.ui.screens.glassColors

internal val Helper.isKin: Boolean get() = name == kinHelper.name

/** Whoever it is: Kin by her bead, a helper by its sign in glass, with the light on while it works, all of them by three points. The name stands beside it. */
@Composable
internal fun FaceOf(helper: Helper, modifier: Modifier = Modifier, size: Dp = 24.dp, left: Float? = null, isBusy: Boolean = false) {
    when {
        helper.isKin -> KinSign(modifier.clearAndSetSemantics { }, size)
        helper == everyone -> Box(modifier.size(size).clearAndSetSemantics { }, Alignment.Center) { GlassIcon(GlassIcons.Studio, glassColors.ink2, size * 0.68f) }
        else -> Face(signOf(helper), modifier, size, left, isBusy)
    }
}

/** Its maker's sign and its own two colours. */
@Composable
internal fun signOf(helper: Helper): HelperSign = rememberSign(helper.ref.raw, helper.letter)
