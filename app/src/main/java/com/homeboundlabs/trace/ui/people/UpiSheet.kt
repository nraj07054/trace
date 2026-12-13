@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)

package com.homeboundlabs.trace.ui.people

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.homeboundlabs.trace.data.Money
import com.homeboundlabs.trace.data.Upi
import com.homeboundlabs.trace.share.QrArt
import com.homeboundlabs.trace.traceApp
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.TIcon
import com.homeboundlabs.trace.ui.components.TextInput
import com.homeboundlabs.trace.ui.components.TraceIcons
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.goals.CardBorder
import com.homeboundlabs.trace.ui.split.InkAvatar
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Used in the example QR until a real UPI ID is typed. */
private const val SAMPLE_ID = "yourname@upi"

/** Trace's own QR art for a UPI link, on white. Drawn off the main thread. */
@Composable
internal fun rememberUpiQr(upiId: String, name: String, amountMinor: Long, px: Int = 600): Bitmap? {
    val context = LocalContext.current
    var qr by remember { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(upiId, name, amountMinor) {
        qr = withContext(Dispatchers.Default) {
            Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888).also { b ->
                val c = android.graphics.Canvas(b)
                c.drawColor(android.graphics.Color.WHITE)
                QrArt.draw(context, c, Upi.payLink(upiId, name, amountMinor.takeIf { it > 0 }, ""), 0f, 0f, px.toFloat())
            }
        }
    }
    return qr
}

/**
 * Asks for the user's UPI ID with an example of what friends will scan: a pay card with Trace's QR
 * that fills in as they type. Short on words; the card explains itself.
 */
@Composable
internal fun UpiSheet(amountMinor: Long, currency: String, onSave: (String) -> Unit, onDismiss: () -> Unit) {
    val prefs = LocalContext.current.traceApp.prefs
    val myName by prefs.name.collectAsStateWithLifecycle()
    val avatar by prefs.avatar.collectAsStateWithLifecycle()
    val saved by prefs.upiId.collectAsStateWithLifecycle()
    var id by rememberSaveable { mutableStateOf(saved) }
    val valid = Upi.isValidId(id)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().verticalScroll(rememberScrollState()).padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            PayCard(myName, avatar, id.takeIf { it.isNotBlank() }, valid, amountMinor, currency)
            Text("Your UPI ID", style = ts(18, 800), modifier = Modifier.fillMaxWidth().padding(top = 4.dp), textAlign = TextAlign.Center)
            TextInput(
                id, { id = it.trim().take(60) }, "yourname@okaxis",
                capitalization = KeyboardCapitalization.None, keyboardType = KeyboardType.Email,
                error = id.isNotEmpty() && !valid && id.contains('@') && !id.endsWith("@"),
            )
            Row(horizontalArrangement = Arrangement.spacedBy(7.dp), verticalAlignment = Alignment.CenterVertically) {
                TIcon(TraceIcons.Bulb, TraceColors.Muted, 14.dp)
                Text("Find it in GPay, PhonePe or Paytm", style = ts(12, 500, TraceColors.Muted))
            }
            PrimaryButton("Save", enabled = valid) { onSave(id) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                TIcon(TraceIcons.Check, TraceColors.Faint, 13.dp)
                Text("Stays on this phone", style = ts(12, 500, TraceColors.Faint))
            }
        }
    }
}

/** The example: what a friend sees when you ask them to pay you back. */
@Composable
private fun PayCard(name: String, avatar: Int, typed: String?, valid: Boolean, amountMinor: Long, currency: String) {
    val qr = rememberUpiQr(if (valid) typed!! else SAMPLE_ID, name.ifBlank { "Me" }, amountMinor)
    val shape = RoundedCornerShape(24.dp)
    val dark = TraceColors.isDark
    Column(
        Modifier.fillMaxWidth().clip(shape)
            .background(Brush.linearGradient(listOf(Color(if (dark) 0xFF2A2140 else 0xFFF1ECFF), TraceColors.Surface), end = Offset(600f, 900f)))
            .background(Brush.radialGradient(listOf(Color(0xFFFFD28A).copy(alpha = if (dark) 0.25f else 0.45f), Color.Transparent), Offset(60f, 60f), 420f))
            .border(1.5.dp, CardBorder, shape).padding(16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            InkAvatar(if (avatar < 0) 0 else avatar, 42.dp)
            Column(Modifier.weight(1f)) {
                Text("Pay ${name.ifBlank { "me" }}", style = ts(15, 800), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(typed ?: SAMPLE_ID, style = ts(12, 500, if (typed == null) TraceColors.Ghost else TraceColors.Muted), maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (amountMinor > 0) Text(Money.compact(amountMinor, currency), style = ts(20, 800, letterSpacing = -0.5f))
        }
        QrTile(qr, 150.dp, Modifier.alpha(if (valid) 1f else 0.45f))
    }
}

@Composable
internal fun QrTile(qr: Bitmap?, size: Dp, modifier: Modifier = Modifier) {
    Box(modifier.size(size).clip(RoundedCornerShape(size * 0.11f)).background(Color.White).padding(size * 0.05f)) {
        qr?.let { Image(it.asImageBitmap(), contentDescription = null, modifier = Modifier.size(size)) }
    }
}

/**
 * The gentle question in Lend & borrow, shown until the user adds a UPI ID or says "Maybe later"
 * (after which it never comes back). An offer, not a nag.
 */
@Composable
internal fun UpiAskCard(onAdd: () -> Unit, onLater: () -> Unit) {
    val shape = RoundedCornerShape(20.dp)
    val qr = rememberUpiQr(SAMPLE_ID, "Trace", 0, px = 240)
    Column(
        Modifier.fillMaxWidth().clip(shape).background(TraceColors.Surface)
            .background(Brush.radialGradient(listOf(TraceColors.Accent.copy(alpha = if (TraceColors.isDark) 0.22f else 0.14f), Color.Transparent), Offset(900f, 0f), 520f))
            .border(1.5.dp, TraceColors.Accent.copy(alpha = 0.35f), shape).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalAlignment = Alignment.CenterVertically) {
            QrTile(qr, 54.dp, Modifier.rotate(-5f))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Get paid back in one tap?", style = ts(15, 800))
                Text("Add your UPI ID", style = ts(13, 500, TraceColors.Muted))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(TraceColors.Ink).tap(label = "Add UPI ID", onClick = onAdd)
                    .padding(horizontal = 18.dp, vertical = 10.dp),
            ) { Text("Add UPI ID", style = ts(14, 700, TraceColors.OnInk)) }
            Text("Maybe later", style = ts(14, 600, TraceColors.Muted), modifier = Modifier.clip(RoundedCornerShape(8.dp)).tap(label = "Maybe later", onClick = onLater).padding(6.dp))
        }
    }
}
