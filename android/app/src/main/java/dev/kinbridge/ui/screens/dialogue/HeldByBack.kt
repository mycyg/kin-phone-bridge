package dev.kinbridge.ui.screens.dialogue

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import dev.kinbridge.ui.glass.LivingMotion
import kotlin.coroutines.cancellation.CancellationException
import kotlinx.coroutines.launch

/** The back gesture takes hold of something that lies on top: how far, 0..1. Let go of early, it stays. */
@Composable
internal fun heldByBack(isOn: Boolean, onBack: () -> Unit): () -> Float {
    val scope = rememberCoroutineScope()
    val held = remember { Animatable(0f) }
    LaunchedEffect(isOn) { if (isOn) held.snapTo(0f) }
    PredictiveBackHandler(isOn) { steps ->
        try {
            steps.collect { held.snapTo(it.progress) }
            onBack()
        } catch (stays: CancellationException) {
            scope.launch { held.animateTo(0f, LivingMotion.Release) }
            throw stays
        }
    }
    return remember(held) { { held.value } }
}
