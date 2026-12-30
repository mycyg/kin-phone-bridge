package dev.kinbridge.ui.screens.settings

import android.content.Context
import android.content.pm.ApplicationInfo
import androidx.compose.foundation.Image
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import dev.kinbridge.ui.glass.*
import dev.kinbridge.ui.screens.Sheet
import dev.kinbridge.ui.screens.Words
import dev.kinbridge.ui.screens.glassColors
import kotlinx.collections.immutable.ImmutableSet
import kotlinx.coroutines.Dispatchers

/** An app on this phone, by the name it has on the screen. */
@Immutable
internal data class PhoneApp(val id: String, val name: String)

/** Everything one has installed oneself, by name. */
private fun appsOn(context: Context): List<PhoneApp> {
    val packages = context.packageManager
    return packages.getInstalledApplications(0)
        .filter { it.flags and ApplicationInfo.FLAG_SYSTEM == 0 && it.packageName != context.packageName }
        .map { PhoneApp(it.packageName, packages.getApplicationLabel(it).toString()) }
        .sortedBy { it.name.lowercase() }
}

/** The apps on this phone, or null for the moment it takes to ask. */
@Composable
internal fun rememberPhoneApps(): List<PhoneApp>? {
    val context = LocalContext.current
    return rememberWorkedOut(null, on = Dispatchers.IO) { appsOn(context) }
}

/** Which apps never count: those that are switched on here are left out of what she is told, already on the phone. */
@Composable
internal fun AppPicker(apps: List<PhoneApp>?, left: ImmutableSet<String>, leaveOut: (String, Boolean) -> Unit, close: () -> Unit) {
    Sheet("不算进去的应用", close, scroll = false) {
        if (apps == null) Waiting(lines = 8) else AppList(apps, left, leaveOut)
    }
}

@Composable
private fun ColumnScope.AppList(apps: List<PhoneApp>, left: ImmutableSet<String>, leaveOut: (String, Boolean) -> Unit) {
    var asked by remember { mutableStateOf("") }
    // Those that are left out stand first, as they were when one came: nothing jumps away under the finger.
    val ordered = remember(apps) { apps.sortedByDescending { it.id in left } }
    val found = remember(ordered, asked) { ordered.filter { it.name.contains(asked.trim(), ignoreCase = true) } }
    val list = rememberLazyListState()
    Note("打开的，手机上就先剔掉，她连名字都看不到。")
    SearchField(asked, "找一个应用", { asked = it })
    if (found.isEmpty()) return Empty("手机上没有叫这个名字的。")
    LazyColumn(Modifier.weight(1f).fadesAtItsEnds(list), list, PaddingValues(bottom = 18.dp)) {
        items(found, key = { it.id }) { app -> AppLine(app, app.id in left, Modifier.animateItem()) { leaveOut(app.id, it) } }
    }
}

@Composable
private fun AppLine(app: PhoneApp, isLeftOut: Boolean, modifier: Modifier, onChange: (Boolean) -> Unit) {
    val light = glassColors.lum
    val haptics = rememberLivingGlassHaptics()
    val change = { out: Boolean ->
        haptics.tick()
        onChange(out)
    }
    Row(
        modifier
            .fillMaxWidth()
            .toggleable(isLeftOut, remember { MutableInteractionSource() }, remember(light) { GlassIndication(light, 16.dp) }, role = Role.Switch, onValueChange = change)
            .heightIn(min = 60.dp),
        Arrangement.spacedBy(14.dp), Alignment.CenterVertically,
    ) {
        AppIcon(app.id)
        Words(app.name, Modifier.weight(1f), lineName, lines = 2)
        LivingGlassSwitch(isLeftOut, change, Modifier.clearAndSetSemantics { })
    }
}

@Composable
private fun AppIcon(id: String) {
    val packages = LocalContext.current.packageManager
    val icon = rememberWorkedOut<ImageBitmap?>(null, id, on = Dispatchers.IO) { runCatching { packages.getApplicationIcon(id).toBitmap(108, 108).asImageBitmap() }.getOrNull() }
    Box(Modifier.size(38.dp).clip(RoundedCornerShape(10.dp))) { icon?.let { Image(it, null, Modifier.size(38.dp)) } }
}
