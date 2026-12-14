package com.homeboundlabs.trace.ui.split

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.homeboundlabs.trace.clink.PeerTrust
import com.homeboundlabs.trace.ui.components.PrimaryButton
import com.homeboundlabs.trace.ui.components.SecondaryButton
import com.homeboundlabs.trace.ui.components.tap
import com.homeboundlabs.trace.ui.theme.TraceColors
import com.homeboundlabs.trace.ui.theme.ts

/** Colours for the checks: green for verified, purple for known, amber for "check". */
object TrustColors {
    val Verified get() = TraceColors.Positive
    val Known get() = Color(0xFF7C5CFF)
    val Check = Color(0xFFE08A00)
}

/** The short line under a chair: "✓ Known", "✓ Verified", "! Check" or "Checking…". */
fun trustLabel(status: PeerTrust.Status): Pair<String, Color?> = when (status) {
    PeerTrust.Status.Known -> "✓ Known" to TrustColors.Known
    PeerTrust.Status.Verified -> "✓ Verified" to TrustColors.Verified
    PeerTrust.Status.Check -> "! Check" to TrustColors.Check
    PeerTrust.Status.Checking -> "Checking…" to null
}

/** The connection's code as digit tiles; both phones show the same digits. */
@Composable
fun CodeDigits(code: String) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        code.forEach { d ->
            Box(Modifier.size(width = 38.dp, height = 46.dp).clip(RoundedCornerShape(12.dp)).background(TraceColors.Fill), contentAlignment = Alignment.Center) {
                Text(d.toString(), style = ts(22, 800))
            }
        }
    }
}

/** "🔒 Phones checked each other · Details", or an amber "Check" line when something's off. */
@Composable
fun TrustLine(status: PeerTrust.Status, onDetails: () -> Unit) {
    val (text, color) = when (status) {
        PeerTrust.Status.Check -> "! Check this phone" to TrustColors.Check
        PeerTrust.Status.Checking -> "🔒 Checking the phones…" to TraceColors.Muted
        else -> "🔒 Phones checked each other" to TraceColors.Muted
    }
    Row(Modifier.fillMaxWidth().tap(onClick = onDetails).padding(vertical = 6.dp), horizontalArrangement = Arrangement.Center) {
        Text(text, style = ts(13, 600, color))
        if (status != PeerTrust.Status.Checking) Text(" · Details", style = ts(13, 700, TraceColors.Ink))
    }
}

/** What the phones checked, on their own: tapped from "Details". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailsSheet(name: String, status: PeerTrust.Status, splits: Int, code: String?, onDone: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDone, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Text("Connected to $name's phone", style = ts(19, 800))
            Check(true, "Encrypted, phone to phone", "Nothing goes over the internet.")
            Check(true, "Both phones felt the same knock", "A phone across the room can't join.")
            when (status) {
                PeerTrust.Status.Known -> Check(true, "$name's phone, known", "You've split with this phone ${times(splits)}.")
                PeerTrust.Status.Verified -> Check(true, "$name's phone proved it's the one you clinked", "First split with this phone. Next time it shows as known.")
                PeerTrust.Status.Checking -> Check(null, "Checking $name's phone…", "This takes a moment after the phones connect.")
                PeerTrust.Status.Check -> Check(false, "$name's phone needs a check", "Compare the code below with $name's screen.")
            }
            if (code != null) {
                Text("Want to double-check? $name's phone shows the same code.", style = ts(13, 500, TraceColors.Muted))
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CodeDigits(code) }
            }
            PrimaryButton("Done", modifier = Modifier.fillMaxWidth().padding(top = 4.dp), onClick = onDone)
        }
    }
}

private fun times(n: Int) = when (n) { 1 -> "once"; 2 -> "twice"; else -> "$n times" }

@Composable
private fun Check(ok: Boolean?, title: String, body: String) {
    val tint = when (ok) { true -> TrustColors.Verified; false -> TrustColors.Check; null -> TraceColors.Muted }
    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        Box(Modifier.size(26.dp).clip(CircleShape).background(tint.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
            Text(when (ok) { true -> "✓"; false -> "!"; null -> "…" }, style = ts(13, 800, tint))
        }
        Column {
            Text(title, style = ts(15, 700))
            Text(body, style = ts(13, 500, TraceColors.Muted))
        }
    }
}

/** Only when something's off: "Is this Rahul's phone?" with the code to compare. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun CheckSheet(name: String, reason: PeerTrust.Reason?, code: String?, noLabel: String, onYes: () -> Unit, onNo: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true), containerColor = TraceColors.Sheet) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(start = 22.dp, end = 22.dp, bottom = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(Modifier.size(44.dp).clip(CircleShape).background(TrustColors.Check.copy(alpha = 0.16f)), contentAlignment = Alignment.Center) {
                Text("!", style = ts(20, 800, TrustColors.Check))
            }
            Text("Is this $name's phone?", style = ts(19, 800), textAlign = TextAlign.Center)
            Text(
                (reason?.words ?: "The phones couldn't check each other.") + " Ask $name to read the code on their screen.",
                style = ts(13, 500, TraceColors.Muted), textAlign = TextAlign.Center,
            )
            if (code != null) CodeDigits(code)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SecondaryButton(noLabel, Modifier.weight(1f), onClick = onNo)
                PrimaryButton("It matches", modifier = Modifier.weight(1.2f), enabled = code != null, onClick = onYes)
            }
        }
    }
}
