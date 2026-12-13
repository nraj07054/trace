@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.homeboundlabs.trace.ui.settings

import android.Manifest
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homeboundlabs.trace.data.CURRENCIES
import com.homeboundlabs.trace.data.Categories
import com.homeboundlabs.trace.data.ThemeMode
import com.homeboundlabs.trace.quickadd.QuickAdd
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.CircleButton
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.TextInput
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.people.UpiSheet
import com.homeboundlabs.trace.ui.split.InkAvatar
import com.homeboundlabs.trace.ui.split.SplitBackdrop
import com.homeboundlabs.trace.ui.theme.ThemeOrigin
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.themeOrigin
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.launch

private val TileShape = RoundedCornerShape(22.dp)

/** A bento tile: see-through surface over the soft background, a visible border, and a faint colour glow in one corner. */
@Composable
private fun Modifier.tile(glow: Color): Modifier {
    val dark = TraceColors.isDark
    return this.clip(TileShape)
        .background(TraceColors.Surface.copy(alpha = if (dark) 0.72f else 0.8f))
        .background(Brush.radialGradient(listOf(glow.copy(alpha = if (dark) 0.26f else 0.2f), Color.Transparent), Offset(Float.POSITIVE_INFINITY, 0f), 380f))
        .border(1.5.dp, CardBorder, TileShape)
}

@Composable
fun SettingsScreen(onBack: () -> Unit, onCategories: () -> Unit, onAvatar: () -> Unit = {}) {
    val context = LocalContext.current
    val app = context.traceApp
    val scope = rememberCoroutineScope()
    val currency by app.prefs.currency.collectAsStateWithLifecycle()
    val quickAdd by app.prefs.quickAddEnabled.collectAsStateWithLifecycle()
    val name by app.prefs.name.collectAsStateWithLifecycle()
    val avatar by app.prefs.avatar.collectAsStateWithLifecycle()
    val upi by app.prefs.upiId.collectAsStateWithLifecycle()
    var denied by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    var verified by remember { mutableStateOf(app.prefs.lockScreenVerified) }
    LifecycleResumeEffect(Unit) {
        verified = app.prefs.lockScreenVerified
        onPauseOrDispose { }
    }

    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        app.prefs.setQuickAddEnabled(granted)
        scope.launch { QuickAdd.refresh(context) }
    }

    fun setQuickAdd(on: Boolean) {
        if (on && !QuickAdd.canPost(context) && Build.VERSION.SDK_INT >= 33) {
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
            return
        }
        app.prefs.setQuickAddEnabled(on)
        scope.launch { QuickAdd.refresh(context) }
    }

    Box(Modifier.fillMaxSize().background(TraceColors.Surface)) {
        SplitBackdrop()
        Column(
            Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 22.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(18.dp),
        ) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                CircleButton(TraceIcons.Back, "Back", onBack)
                Text("Settings", style = ts(16, 700), modifier = Modifier.weight(1f).padding(end = 44.dp), textAlign = TextAlign.Center)
            }

            ProfileCard(name, avatar, upi.takeIf { currency == "₹" }, onEdit = { editing = true })

            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Look", style = ts(13, 600, TraceColors.Muted))
                ThemePicker()
            }

            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                CurrencyTile(currency, Modifier.weight(1f)) { c ->
                    app.prefs.setCurrency(c)
                    scope.launch { QuickAdd.refresh(context) }
                }
                CategoriesTile(Modifier.weight(1f), onCategories)
            }

            QuickAddTile(quickAdd, verified) { setQuickAdd(!quickAdd) }
            if (denied) {
                Text(
                    "Notifications are blocked. Open system settings to allow them.",
                    style = ts(13, 600, TraceColors.Negative),
                    modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap {
                        context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName))
                    }.padding(4.dp),
                )
            }
            // The phone-specific help, only while quick-add is on and hasn't worked yet.
            if (quickAdd && !verified) LockScreenExtras(showStatus = false)

            AboutSection()
            Spacer(Modifier.navigationBarsPadding().height(120.dp)) // room for the tab bar
        }
    }

    if (editing) ProfileSheet(name, avatar, upi, currency == "₹", onAvatar = { editing = false; onAvatar() }, onDismiss = { editing = false })
}

@Composable
private fun ProfileCard(name: String, avatar: Int, upi: String?, onEdit: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tile(Color(0xFFFFB347)).tap(label = "Edit profile", onClick = onEdit).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        InkAvatar(if (avatar < 0) 0 else avatar, 62.dp)
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(name.ifBlank { "Your name" }, style = ts(19, 800), maxLines = 1, overflow = TextOverflow.Ellipsis)
            when {
                upi == null -> Text("Friends see this when you split", style = ts(12, 500, TraceColors.Muted))
                upi.isBlank() -> Text("Add your UPI ID", style = ts(13, 600, TraceColors.Accent))
                else -> Text(upi, style = ts(13, 500, TraceColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Box(Modifier.size(38.dp).clip(CircleShape).border(1.5.dp, CardBorder, CircleShape), contentAlignment = Alignment.Center) {
            TIcon(TraceIcons.Pencil, TraceColors.Muted, 16.dp)
        }
    }
}

/** Name, avatar and UPI ID in one place. */
@Composable
private fun ProfileSheet(name: String, avatar: Int, upi: String, showUpi: Boolean, onAvatar: () -> Unit, onDismiss: () -> Unit) {
    val prefs = LocalContext.current.traceApp.prefs
    var draft by remember { mutableStateOf(name) }
    var upiSheet by remember { mutableStateOf(false) }
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Box(Modifier.clip(CircleShape).tap(label = "Change avatar", onClick = onAvatar)) {
                InkAvatar(if (avatar < 0) 0 else avatar, 84.dp)
            }
            Text("Change avatar", style = ts(13, 700, TraceColors.Accent), modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(onClick = onAvatar).padding(4.dp))
            TextInput(draft, { draft = it.take(30) }, "Your first name", capitalization = KeyboardCapitalization.Words)
            if (showUpi) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(16.dp)).background(TraceColors.Field)
                        .border(1.5.dp, CardBorder, RoundedCornerShape(16.dp)).tap(label = "UPI ID") { upiSheet = true }.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("UPI ID", style = ts(12, 600, TraceColors.Muted))
                        Text(
                            upi.ifBlank { "Add, so friends can pay you back" },
                            style = ts(15, 600, if (upi.isBlank()) TraceColors.Ghost else TraceColors.Ink), maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text("›", style = ts(20, 700, TraceColors.Muted))
                }
            }
            PrimaryButton("Done", enabled = draft.isNotBlank()) { prefs.setName(draft.trim()); onDismiss() }
        }
    }
    if (upiSheet) UpiSheet(0, "₹", onSave = { prefs.setUpiId(it); upiSheet = false }, onDismiss = { upiSheet = false })
}

/** Light, Dark and Auto as tiny pictures of Trace's home screen. */
@Composable
private fun ThemePicker() {
    val prefs = LocalContext.current.traceApp.prefs
    val mode by prefs.themeMode.collectAsStateWithLifecycle()
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        listOf(ThemeMode.Light to "Light", ThemeMode.Dark to "Dark", ThemeMode.System to "Auto").forEach { (m, label) ->
            val on = m == mode
            val center = remember { arrayOf(Offset.Unspecified) }
            val shape = RoundedCornerShape(16.dp)
            Column(
                Modifier.weight(1f).clip(RoundedCornerShape(18.dp)).tap(role = Role.RadioButton, label = label) {
                    ThemeOrigin.set(center[0]); prefs.setThemeMode(m)
                },
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    Modifier.fillMaxWidth().height(92.dp).themeOrigin { center[0] = it }
                        .border(4.dp, if (on) TraceColors.Accent.copy(alpha = 0.18f) else Color.Transparent, RoundedCornerShape(19.dp)).padding(3.dp)
                        .clip(shape).border(if (on) 2.dp else 1.5.dp, if (on) TraceColors.Accent else CardBorder, shape),
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        when (m) {
                            ThemeMode.Light -> miniHome(false)
                            ThemeMode.Dark -> miniHome(true)
                            ThemeMode.System -> {
                                clipRect(right = size.width / 2) { miniHome(false) }
                                clipRect(left = size.width / 2) { miniHome(true) }
                            }
                        }
                    }
                }
                Text(label, style = ts(13, 700, if (on) TraceColors.Ink else TraceColors.Muted))
            }
        }
    }
}

/** A tiny Trace home: title, a spending card with its orange curve, and two small tiles. */
private fun DrawScope.miniHome(dark: Boolean) {
    val card = Color(if (dark) 0xFF1A1C21 else 0xFFFFFFFF)
    val line = Color(if (dark) 0xFF2A2D34 else 0xFFE6E8EC)
    val ink = Color(if (dark) 0xFFF4F5F7 else 0xFF0E0F12)
    val u = size.width / 100f
    drawRect(Color(if (dark) 0xFF0B0C0E else 0xFFFDFCFB))
    drawRoundRect(ink, Offset(8 * u, 9 * u), Size(24 * u, 5 * u), CornerRadius(3 * u))
    fun box(x: Float, y: Float, w: Float, h: Float) {
        drawRoundRect(card, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(7 * u))
        drawRoundRect(line, Offset(x * u, y * u), Size(w * u, h * u), CornerRadius(7 * u), style = Stroke(1.2f * u))
    }
    box(7f, 21f, 86f, 34f)
    val curve = Path().apply {
        moveTo(14 * u, 48 * u)
        cubicTo(30 * u, 28 * u, 44 * u, 32 * u, 56 * u, 40 * u)
        cubicTo(68 * u, 48 * u, 78 * u, 40 * u, 86 * u, 29 * u)
    }
    drawPath(curve, Color(0xFFFF7A45), style = Stroke(2.4f * u))
    box(7f, 61f, 41f, 20f)
    box(52f, 61f, 41f, 20f)
}

@Composable
private fun CurrencyTile(currency: String, modifier: Modifier, onPick: (String) -> Unit) {
    Column(modifier.height(170.dp).tile(Color(0xFFFF7A45)).padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
        Text("Currency", style = ts(13, 700))
        Column {
            Text(currency, style = ts(40, 700, letterSpacing = -1f))
            Text(currencyName(currency), style = ts(12, 500, TraceColors.Muted), maxLines = 1)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            CURRENCIES.forEach { c ->
                val on = c == currency
                Box(
                    Modifier.weight(1f).height(32.dp).clip(RoundedCornerShape(9.dp)).background(if (on) TraceColors.Ink else TraceColors.Fill)
                        .tap(role = Role.RadioButton, label = currencyName(c)) { onPick(c) },
                    contentAlignment = Alignment.Center,
                ) { Text(c, style = ts(13, 800, if (on) TraceColors.OnInk else TraceColors.Muted)) }
            }
        }
    }
}

private fun currencyName(c: String) = when (c) {
    "₹" -> "Indian rupee"
    "$" -> "US dollar"
    "€" -> "Euro"
    "£" -> "British pound"
    else -> c
}

@Composable
private fun CategoriesTile(modifier: Modifier, onClick: () -> Unit) {
    val cats by Categories.all.collectAsStateWithLifecycle()
    Column(
        modifier.height(170.dp).tile(Color(0xFF2F7BFF)).tap(label = "Edit categories", onClick = onClick).padding(16.dp),
        verticalArrangement = Arrangement.SpaceBetween,
    ) {
        Text("Categories", style = ts(13, 700))
        // The first few, as the coloured icons they show as everywhere else.
        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
            cats.take(6).chunked(3).forEach { row ->
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    row.forEach { c ->
                        Box(Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)).background(c.color.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                            TIcon(TraceIcons.category(c), c.color, 15.dp)
                        }
                    }
                }
            }
        }
        Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("${cats.size}", style = ts(24, 700, letterSpacing = -0.5f))
            Text("Edit ›", style = ts(12, 600, TraceColors.Muted), modifier = Modifier.padding(bottom = 4.dp))
        }
    }
}

@Composable
private fun QuickAddTile(on: Boolean, verified: Boolean, onToggle: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().tile(Color(0xFF22A06B)).tap(role = Role.Switch, label = "Quick-add from the lock screen", onClick = onToggle).padding(16.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        LockPreview()
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text("Quick-add", style = ts(15, 700))
            Text("From your lock screen", style = ts(12, 500, TraceColors.Muted))
            if (on) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Box(Modifier.size(7.dp).clip(CircleShape).background(if (verified) TraceColors.Positive else TraceColors.Ghost))
                Text(if (verified) "Works on this phone" else "Not tested yet", style = ts(12, 600, if (verified) TraceColors.Positive else TraceColors.Muted))
            }
            Switch(
                checked = on, onCheckedChange = null, modifier = Modifier.padding(top = 2.dp),
                colors = SwitchDefaults.colors(
                    checkedTrackColor = TraceColors.SwitchOn, checkedThumbColor = TraceColors.SwitchThumb,
                    uncheckedTrackColor = TraceColors.Fill, uncheckedBorderColor = TraceColors.Border, uncheckedThumbColor = TraceColors.Faint,
                ),
            )
        }
    }
}

/** A little lock screen with Trace's "Add an expense" line on it. */
@Composable
private fun LockPreview() {
    Column(
        Modifier.width(112.dp).height(96.dp).clip(RoundedCornerShape(14.dp))
            .background(Brush.linearGradient(listOf(Color(0xFF3B3F8F), Color(0xFF1B1D3A)))).padding(8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text("9:41", style = ts(19, 700, Color.White.copy(alpha = 0.92f)))
        Spacer(Modifier.height(8.dp))
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(Color.White.copy(alpha = 0.18f)).padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(Modifier.size(15.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFFFF7A45)), contentAlignment = Alignment.Center) {
                Text("+", style = ts(11, 800, Color.White))
            }
            Column {
                Text("Trace", style = ts(8, 800, Color.White))
                Text("Add an expense", style = ts(8, 500, Color.White), maxLines = 1)
            }
        }
    }
}
