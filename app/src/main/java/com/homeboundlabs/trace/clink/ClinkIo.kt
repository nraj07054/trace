package com.homeboundlabs.trace.clink

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.media.AudioAttributes
import android.media.SoundPool
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.google.android.gms.nearby.Nearby
import com.google.android.gms.nearby.connection.AdvertisingOptions
import com.google.android.gms.nearby.connection.ConnectionInfo
import com.google.android.gms.nearby.connection.ConnectionLifecycleCallback
import com.google.android.gms.nearby.connection.ConnectionResolution
import com.google.android.gms.nearby.connection.DiscoveredEndpointInfo
import com.google.android.gms.nearby.connection.DiscoveryOptions
import com.google.android.gms.nearby.connection.EndpointDiscoveryCallback
import com.google.android.gms.nearby.connection.Payload
import com.google.android.gms.nearby.connection.PayloadCallback
import com.google.android.gms.nearby.connection.PayloadTransferUpdate
import com.google.android.gms.nearby.connection.Strategy
import com.homeboundlabs.trace.R
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlin.random.Random

/**
 * The phone side of a clink.
 *
 * - **Knock:** the accelerometer spots two phones knocking ([bumps]).
 * - **Sound:** a soft felt-piano note ([chime]) plays when a clink actually connects two Trace apps,
 *   on both phones. It is only for feel; it carries no data.
 * - **Data:** messages travel over Google Nearby Connections (Bluetooth and Wi-Fi between the phones,
 *   no internet). Nearby encrypts every connection, so other phones can't read the bill.
 *
 * The payer's phone advertises and friends' phones discover it and connect straight away, so a message
 * arrives the moment a knock happens. Who actually joins is still decided by the knock: the payer only
 * seats a friend whose request lands within moments of its own phone feeling the clink.
 *
 * Phones advertise a random id, never the user's name; names travel only inside encrypted messages.
 * Each connection has a short code ([codeFor]) and a secret token ([tokenFor]) that both ends share.
 * Phones sign the token to check each other on their own ([PeerTrust]); the code is there for people.
 *
 * Callbacks arrive on the main thread.
 */
class ClinkIo(context: Context) {
    private val app = context.applicationContext
    private val client = Nearby.getConnectionsClient(app)
    private val main = Handler(Looper.getMainLooper())
    /** What this phone advertises: random per session, so nearby scanners never see a name. */
    private val myId = "t" + Random.nextLong().toULong().toString(16).take(8)
    private val codes = HashMap<String, String>()
    private val tokens = HashMap<String, ByteArray>()
    private val connected = LinkedHashSet<String>()
    /** Payers' phones in range (friend side), connections being set up, and ones already warned about. */
    private val found = HashSet<String>()
    private val requesting = HashSet<String>()
    private val warned = HashSet<String>()
    /** Friend side: looking for a payer's phone (true from [startGuest] until [stop]). */
    private var discovering = false
    /** Whether the radio is actually scanning right now. Scanning stops while connected, see [pauseScan]. */
    private var scanning = false

    /** A message from another phone, with the connection it came from (reply with [send]). */
    var onMessage: ((endpoint: String, msg: ClinkMessage) -> Unit)? = null
    /** Number of connected phones changed. */
    var onPeers: ((Int) -> Unit)? = null
    /** Something went wrong, in words for the lab's log. */
    var onProblem: ((String) -> Unit)? = null
    /** Every Nearby event, in a few words, for the preview build's connection log. */
    var onTrace: ((String) -> Unit)? = null
    private fun trace(s: String) { onTrace?.invoke(s) }
    private fun short(ep: String) = ep.takeLast(4)
    /** A phone connected (say hello to it) or went away. */
    var onConnected: ((endpoint: String) -> Unit)? = null
    var onGone: ((endpoint: String) -> Unit)? = null

    val peerCount: Int get() = connected.size
    /** The phones connected right now. */
    val endpoints: List<String> get() = connected.toList()
    fun isConnected(endpoint: String) = endpoint in connected

    private val payloads = object : PayloadCallback() {
        override fun onPayloadReceived(endpointId: String, payload: Payload) {
            val bytes = payload.asBytes()
            val msg = bytes?.let(Frame::unwrap)?.let(ClinkMessage::decode)
            if (msg == null) { trace("got ${bytes?.size ?: "no"} bytes from ${short(endpointId)} it can't read"); return }
            trace("got ${msg::class.simpleName} from ${short(endpointId)}")
            onMessage?.invoke(endpointId, msg)
        }
        override fun onPayloadTransferUpdate(endpointId: String, update: PayloadTransferUpdate) {
            // Nearby reports a send that didn't make it (for example the Bluetooth link hiccuped mid-write).
            // Say so, instead of letting the clink look like it went through.
            if (update.status == PayloadTransferUpdate.Status.FAILURE && sent.remove(update.payloadId)) {
                trace("send to ${short(endpointId)} failed")
                onSendFailed?.invoke()
            }
            if (update.status == PayloadTransferUpdate.Status.SUCCESS) sent.remove(update.payloadId)
        }
    }

    /** Ids of payloads this phone sent that haven't been confirmed yet. */
    private val sent = HashSet<Long>()
    var onSendFailed: (() -> Unit)? = null

    private val connections = object : ConnectionLifecycleCallback() {
        override fun onConnectionInitiated(endpointId: String, info: ConnectionInfo) {
            codes[endpointId] = info.authenticationDigits
            tokens[endpointId] = info.rawAuthenticationToken
            trace("${short(endpointId)} wants to connect (${if (info.isIncomingConnection) "in" else "out"}), accepting")
            client.acceptConnection(endpointId, payloads).addOnFailureListener { trace("accept ${short(endpointId)} failed: ${it.message}") }
        }
        override fun onConnectionResult(endpointId: String, result: ConnectionResolution) {
            requesting.remove(endpointId)
            trace("${short(endpointId)} connection: ${if (result.status.isSuccess) "ok" else "failed ${result.status.statusCode}"}")
            if (result.status.isSuccess) {
                connected += endpointId
                warned.remove(endpointId)
                pauseScan()
                onPeers?.invoke(connected.size)
                onConnected?.invoke(endpointId)
            } else {
                if (connected.isEmpty()) startScan()
                retryLater(endpointId)
            }
        }
        override fun onDisconnected(endpointId: String) {
            trace("${short(endpointId)} disconnected")
            connected.remove(endpointId)
            codes.remove(endpointId) // a dropped link has no code; a reconnect brings a new one
            tokens.remove(endpointId)
            onPeers?.invoke(connected.size)
            onGone?.invoke(endpointId)
            if (connected.isEmpty()) startScan()
            retryLater(endpointId)
        }
    }

    private val discovery = object : EndpointDiscoveryCallback() {
        override fun onEndpointFound(endpointId: String, info: DiscoveredEndpointInfo) {
            if (info.serviceId != SERVICE_ID) return
            trace("found ${short(endpointId)}")
            found += endpointId
            connectTo(endpointId)
        }
        override fun onEndpointLost(endpointId: String) {
            trace("lost ${short(endpointId)}")
            found.remove(endpointId)
        }
    }

    /** Friend side: connect to a payer's phone that is in range, unless already connected or connecting. */
    private fun connectTo(endpointId: String) {
        if (!discovering || endpointId !in found || endpointId in connected || endpointId in requesting) return
        requesting += endpointId
        trace("asking ${short(endpointId)} to connect")
        client.requestConnection(myId, endpointId, connections).addOnFailureListener {
            trace("ask ${short(endpointId)} failed: ${it.message}")
            requesting.remove(endpointId)
            // Nearby no longer knows this phone (it left, or came back under a new id): stop asking it,
            // and look again if nothing is connected. Asking a gone phone over and over ties up the radio.
            if ((it as? com.google.android.gms.common.api.ApiException)?.statusCode == STATUS_ENDPOINT_UNKNOWN) {
                found.remove(endpointId)
                if (connected.isEmpty()) startScan()
                return@addOnFailureListener
            }
            if (warned.add(endpointId)) onProblem?.invoke("Still reaching for the payer's phone. Keep the two phones close.")
            retryLater(endpointId)
        }
    }

    /** A failed or dropped connection is tried again while the payer's phone is still in range. */
    private fun retryLater(endpointId: String) {
        if (discovering) main.postDelayed({ connectTo(endpointId) }, RETRY_MS)
    }

    /** The short code Nearby gives this connection; both phones show the same one. */
    fun codeFor(endpoint: String): String? = codes[endpoint]

    /** The secret token both ends of this connection share; phones sign it to prove who they are. */
    fun tokenFor(endpoint: String): ByteArray? = tokens[endpoint]

    /** The payer's phone: let friends' phones find and connect to it. */
    fun startHost() {
        trace("advertising as payer")
        client.startAdvertising(myId, SERVICE_ID, connections, AdvertisingOptions.Builder().setStrategy(STRATEGY).build())
            .addOnFailureListener { onProblem?.invoke(startProblem(it)) }
    }

    /** A friend's phone: look for payers nearby and connect to them. */
    fun startGuest() {
        discovering = true
        startScan()
    }

    /** Friend side: start the radio scanning for payers' phones, unless it already is. */
    private fun startScan() {
        if (!discovering || scanning) return
        scanning = true
        trace("looking for payers")
        client.startDiscovery(SERVICE_ID, discovery, DiscoveryOptions.Builder().setStrategy(STRATEGY).build())
            .addOnFailureListener { scanning = false; onProblem?.invoke(startProblem(it)) }
    }

    /**
     * Friend side, once connected to a payer: stop scanning. Scanning while connected shares the
     * Bluetooth radio with the connection, and messages over it stall or the link drops; Google
     * advises against it. Scanning starts again if every connection goes ([startScan]) or if a
     * clink gets no answer ([lookAgain]).
     */
    private fun pauseScan() {
        main.removeCallbacks(pauseLater)
        if (!scanning || connected.isEmpty()) return
        scanning = false
        client.stopDiscovery()
        trace("connected, stopped looking")
    }
    private val pauseLater = Runnable { pauseScan() }

    /** Friend side: a clink got no answer, maybe because the right payer isn't connected. Look again for a while. */
    fun lookAgain() {
        if (!discovering) return
        startScan()
        main.removeCallbacks(pauseLater)
        main.postDelayed(pauseLater, LOOK_AGAIN_MS)
    }

    /** Says plainly why Nearby refused to start, with its code for debugging. */
    private fun startProblem(e: Exception): String {
        val code = (e as? com.google.android.gms.common.api.ApiException)?.statusCode
        val why = when (code) {
            8034, 8036 -> "it needs precise location allowed for Trace"
            8032 -> "Bluetooth is off"
            8033 -> "Bluetooth isn't allowed for Trace"
            8038 -> "Nearby devices isn't allowed for Trace"
            8001 -> "it is already running; tap Start over"
            else -> "the phone's Location or Bluetooth may be off"
        }
        return "Nearby didn't start: $why (code ${code ?: "?"}: ${e.message})"
    }

    fun send(endpoint: String, msg: ClinkMessage) {
        trace("send ${msg::class.simpleName} to ${short(endpoint)}${if (endpoint in connected) "" else " (not connected!)"}")
        val p = Payload.fromBytes(msg.encode())
        sent += p.id
        client.sendPayload(endpoint, p)
    }

    /** Sends to every connected phone; returns how many that was. */
    fun sendAll(msg: ClinkMessage): Int {
        val to = connected.toList()
        if (to.isNotEmpty()) {
            val p = Payload.fromBytes(msg.encode())
            sent += p.id
            client.sendPayload(to, p)
        }
        return to.size
    }

    fun stop() {
        discovering = false
        scanning = false
        main.removeCallbacksAndMessages(null)
        client.stopAdvertising()
        client.stopDiscovery()
        client.stopAllEndpoints()
        connected.clear()
        found.clear()
        requesting.clear()
        warned.clear()
        codes.clear()
        tokens.clear()
        sent.clear()
    }

    // ---- sound: the soft felt-piano note, for feel only ----

    private val pool = SoundPool.Builder().setMaxStreams(2).setAudioAttributes(
        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build(),
    ).build()
    private var pianoLoaded = false
    private var chimeWaiting = false
    private val piano: Int

    init {
        // Loading is asynchronous; a chime asked for before it finishes plays as soon as it's ready.
        pool.setOnLoadCompleteListener { _, _, status ->
            pianoLoaded = status == 0
            if (pianoLoaded && chimeWaiting) { chimeWaiting = false; play() }
        }
        piano = pool.load(app, R.raw.clink_piano, 1)
    }

    /** Plays the felt piano quietly. */
    fun chime() {
        if (pianoLoaded) play() else chimeWaiting = true
    }

    private fun play() {
        pool.play(piano, CHIME_VOLUME, CHIME_VOLUME, 1, 0, 1f)
    }

    fun release() {
        stop()
        pool.release()
    }

    // ---- knock ----

    /** The strongest jolt this phone felt lately, and when (ms since boot). */
    private var peakJolt = 0f
    private var peakAt = 0L
    /** How hard the last counted clink was, for the connection log. */
    var lastHitJolt = 0f
        private set

    /** The strongest jolt felt in the last [withinMs], or 0. */
    fun recentJolt(withinMs: Long): Float = if (SystemClock.elapsedRealtime() - peakAt <= withinMs) peakJolt else 0f

    /** Emits the time (ms since boot) of each knock the accelerometer feels. */
    fun bumps(detector: BumpDetector): Flow<Long> = callbackFlow {
        val sm = app.getSystemService(SensorManager::class.java)
        val accel = sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || accel == null) {
            // No motion sensor: no knocks to report, but the screen keeps working.
            close()
            awaitClose()
            return@callbackFlow
        }
        val listener = object : SensorEventListener {
            override fun onSensorChanged(e: SensorEvent) {
                val ms = e.timestamp / 1_000_000
                val hit = detector.feed(ms, e.values[0], e.values[1], e.values[2])
                val now = SystemClock.elapsedRealtime()
                // Keep the strongest recent jolt, so a payer's clink can be matched with a lighter tap here.
                if (detector.lastJolt >= peakJolt || now - peakAt > PEAK_KEEP_MS) { peakJolt = detector.lastJolt; peakAt = now }
                if (hit) { lastHitJolt = detector.lastJolt; trySend(now) }
            }
            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }
        detector.reset()
        // 200 Hz: fast enough to catch a knock, and the most Android 12+ allows without an extra permission.
        sm.registerListener(listener, accel, 5_000)
        awaitClose { sm.unregisterListener(listener) }
    }

    companion object {
        const val SERVICE_ID = "com.homeboundlabs.trace.clink"
        /** Many-to-many, so a friend near two payers can reach both; the knock picks the right one. */
        private val STRATEGY = Strategy.P2P_CLUSTER
        const val CHIME_VOLUME = 0.35f
        private const val RETRY_MS = 2_000L
        private const val PEAK_KEEP_MS = 2_000L
        /** Nearby's ConnectionsStatusCodes.STATUS_ENDPOINT_UNKNOWN. */
        private const val STATUS_ENDPOINT_UNKNOWN = 8011
        /** How long a friend's phone scans again after a clink got no answer. */
        private const val LOOK_AGAIN_MS = 8_000L
    }
}
