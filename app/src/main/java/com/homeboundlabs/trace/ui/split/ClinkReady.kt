package com.homeboundlabs.trace.ui.split

import android.Manifest
import android.app.Activity
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.location.LocationManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.common.api.ResolvableApiException
import com.google.android.gms.location.LocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.LocationSettingsRequest
import com.google.android.gms.location.Priority

/**
 * Gets the phone ready to clink, one system pop-up at a time: nearby devices, precise location
 * (Google Nearby won't find phones without it), the Location switch, then Bluetooth. Trace never
 * reads where the phone is; these are only what Nearby needs to reach the other phone.
 */
class ClinkReady internal constructor() {
    /** Why the last attempt stopped, in plain words, or null. */
    var problem by mutableStateOf<String?>(null)
        internal set
    /** True when the Location switch is off and Google's pop-up couldn't turn it on (offer Settings). */
    var locationOff by mutableStateOf(false)
        internal set
    internal var pending: (() -> Unit)? = null
    internal var step: () -> Unit = {}

    /** Runs [start] once the phone is ready, asking for whatever is missing first. */
    fun whenReady(start: () -> Unit) {
        pending = start
        problem = null
        step()
    }
}

@Composable
fun rememberClinkReady(): ClinkReady {
    val context = LocalContext.current
    val ready = remember { ClinkReady() }
    val askNearby = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasNearby(context)) ready.step() else ready.problem = "Clinking needs Nearby devices allowed, to reach the other phone."
    }
    val askLocation = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) {
        if (hasLocation(context)) ready.step() else ready.problem = "Clinking needs precise location, because Google Nearby won't find phones without it. Trace never reads where you are."
    }
    val turnOnLocation = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        ready.locationOff = !locationOn(context)
        if (!ready.locationOff) ready.step()
    }
    val turnOnBluetooth = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (bluetoothOn(context)) ready.step() else ready.problem = "Clinking needs Bluetooth on to reach the other phone."
    }
    ready.step = {
        when {
            !hasNearby(context) -> askNearby.launch(nearbyPermissions())
            !hasLocation(context) -> askLocation.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
            !locationOn(context) -> {
                // Google's "Turn on location" pop-up; if it can't be shown, the screen links to Settings.
                val request = LocationSettingsRequest.Builder()
                    .addLocationRequest(LocationRequest.Builder(Priority.PRIORITY_BALANCED_POWER_ACCURACY, 10_000).build())
                    .build()
                LocationServices.getSettingsClient(context).checkLocationSettings(request)
                    .addOnSuccessListener { ready.locationOff = !locationOn(context); if (!ready.locationOff) ready.step() }
                    .addOnFailureListener { e ->
                        if (e is ResolvableApiException) turnOnLocation.launch(IntentSenderRequest.Builder(e.resolution).build())
                        else ready.locationOff = true
                    }
            }
            !bluetoothOn(context) -> turnOnBluetooth.launch(Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE))
            else -> {
                ready.problem = null; ready.locationOff = false
                ready.pending?.invoke()
                ready.pending = null
            }
        }
    }
    return ready
}

/** Knocking tilts the phone; turning the screen would restart it and lose the bill, so hold portrait. */
@Composable
fun HoldPortrait() {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context.findActivity()
        val before = activity?.requestedOrientation
        activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        onDispose { if (before != null) activity.requestedOrientation = before }
    }
}

/** What Google Nearby needs on this Android version. */
private fun nearbyPermissions(): Array<String> = buildList {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_ADVERTISE); add(Manifest.permission.BLUETOOTH_CONNECT)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) add(Manifest.permission.NEARBY_WIFI_DEVICES)
}.toTypedArray()

private fun granted(context: Context, p: String) = ContextCompat.checkSelfPermission(context, p) == PackageManager.PERMISSION_GRANTED

private fun hasNearby(context: Context) = nearbyPermissions().all { granted(context, it) }

/** Nearby's discovery insists on precise location (error 8036 without it). */
private fun hasLocation(context: Context) = granted(context, Manifest.permission.ACCESS_FINE_LOCATION)

/** The phone-wide Location switch (separate from Trace's permission). */
private fun locationOn(context: Context) =
    context.getSystemService(LocationManager::class.java)?.let(LocationManagerCompat::isLocationEnabled) ?: true

private fun bluetoothOn(context: Context) =
    context.getSystemService(BluetoothManager::class.java)?.adapter?.isEnabled ?: false

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
