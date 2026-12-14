package com.homeboundlabs.trace.clink

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.MessageDigest
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import java.security.spec.X509EncodedKeySpec

/**
 * How two clinked phones check each other without anyone reading codes aloud.
 *
 * Every Trace install has its own key pair. When two phones connect, Nearby gives both ends the same
 * secret token for that connection (the digits of the match code come from it). Each phone signs the
 * token with its key and sends the signature with its public key ([ClinkMessage.Proof]):
 *
 * - If the signature checks out against this phone's own copy of the token, the other phone is really
 *   on the other end of this connection: a phone relaying between the two would have a different
 *   token on each side, so its forwarded signature fails.
 * - The public key is the phone's lasting identity. A friend whose key this phone has seen in an
 *   earlier split is "known"; one who looks like a known friend but has a new key gets a check.
 *
 * Pure checks live here so they can be tested on the JVM; [Identity.forDevice] keeps the private key
 * in the Android Keystore, where it can't be read out.
 */
object PeerTrust {
    /** What a phone signs: a label and version, then the connection's token. */
    fun signed(token: ByteArray): ByteArray = "trace-clink-v1".toByteArray() + token

    /** True if [sig] is [publicKey]'s signature over this connection's [token]. */
    fun verify(publicKey: ByteArray, token: ByteArray, sig: ByteArray): Boolean = runCatching {
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(publicKey))
        Signature.getInstance(SIG_ALG).run {
            initVerify(key)
            update(signed(token))
            verify(sig)
        }
    }.getOrDefault(false)

    /** A short, stable id for a public key. */
    fun fingerprint(publicKey: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(publicKey).take(10).joinToString("") { "%02x".format(it) }

    const val SIG_ALG = "SHA256withECDSA"

    /** This phone's key pair. */
    interface Identity {
        /** X.509-encoded public key (about 91 bytes for P-256). */
        val publicKey: ByteArray
        fun sign(token: ByteArray): ByteArray

        companion object {
            private const val ALIAS = "trace_clink_identity"

            /** The install's key, made once and kept in the Android Keystore. */
            fun forDevice(): Identity {
                val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                if (!ks.containsAlias(ALIAS)) {
                    KeyPairGenerator.getInstance(KeyProperties.KEY_ALGORITHM_EC, "AndroidKeyStore").apply {
                        initialize(
                            KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_SIGN)
                                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                                .setDigests(KeyProperties.DIGEST_SHA256)
                                .build(),
                        )
                    }.generateKeyPair()
                }
                val private = ks.getKey(ALIAS, null) as PrivateKey
                val public = ks.getCertificate(ALIAS).publicKey.encoded
                return object : Identity {
                    override val publicKey = public
                    override fun sign(token: ByteArray): ByteArray = Signature.getInstance(SIG_ALG).run {
                        initSign(private); update(signed(token)); sign()
                    }
                }
            }
        }
    }

    /** What this phone can say about the phone on one connection. */
    enum class Status {
        /** Its proof hasn't arrived yet. */
        Checking,
        /** Really on the other end of this connection; first time together. */
        Verified,
        /** Verified, and a phone this one has split with before. */
        Known,
        /** Couldn't be checked: no proof, a bad one, two phones answering one clink, or a known
         *  friend's name on a new phone. People compare the match code before going on. */
        Check,
    }

    /** Why a phone needs a check, in plain words for the sheet. */
    enum class Reason(val words: String) {
        NoProof("Their phone couldn't prove it's the one you clinked. It may need the latest Trace."),
        NewPhone("It isn't the phone they used last time."),
        TwoAnswers("Two phones answered the same clink."),
    }
}

/** Phones this one has split with, by key fingerprint, kept on the phone only. */
class KnownPhones(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("clink_known_phones", Context.MODE_PRIVATE)

    data class Entry(val name: String, val avatar: Int, val splits: Int)

    fun get(fingerprint: String): Entry? = prefs.getString(fingerprint, null)?.let(::parse)

    /** A known phone with this name and avatar but a different key: someone may be posing as a friend. */
    fun lookalike(fingerprint: String, name: String, avatar: Int): Boolean =
        prefs.all.any { (fp, v) ->
            fp != fingerprint && (v as? String)?.let(::parse)?.let { it.name.equals(name.trim(), ignoreCase = true) && it.avatar == avatar } == true
        }

    fun remember(fingerprint: String, name: String, avatar: Int) {
        val n = (get(fingerprint)?.splits ?: 0) + 1
        prefs.edit().putString(fingerprint, "$n|$avatar|${name.trim()}").apply()
    }

    private fun parse(v: String): Entry? {
        val p = v.split("|", limit = 3)
        if (p.size < 3) return null
        return Entry(p[2], p[1].toIntOrNull() ?: 0, p[0].toIntOrNull() ?: 0)
    }
}
