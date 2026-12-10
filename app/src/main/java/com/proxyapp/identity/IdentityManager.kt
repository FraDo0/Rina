package com.proxyapp.identity

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.proxyapp.util.Prefs
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Signature
import java.security.spec.ECGenParameterSpec

/**
 * Manages permanent Client Identity (UUID) and Android Keystore ECDSA P-256 Keypair.
 * Private key stays securely inside hardware-backed Android Keystore.
 */
object IdentityManager {

    private const val KEY_ALIAS = "proxy_client_key"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"

    fun getOrCreateClientId(context: Context): String {
        return Prefs.loadClientId(context)
    }

    fun getOrCreateKeyPair(): java.security.KeyPair {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        if (!keyStore.containsAlias(KEY_ALIAS)) {
            val keyPairGenerator = KeyPairGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_EC,
                KEYSTORE_PROVIDER
            )
            val spec = KeyGenParameterSpec.Builder(
                KEY_ALIAS,
                KeyProperties.PURPOSE_SIGN or KeyProperties.PURPOSE_VERIFY
            )
                .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
                .setDigests(KeyProperties.DIGEST_SHA256)
                .build()

            keyPairGenerator.initialize(spec)
            keyPairGenerator.generateKeyPair()
        }

        val privateKey = keyStore.getKey(KEY_ALIAS, null) as PrivateKey
        val publicKey = keyStore.getCertificate(KEY_ALIAS).publicKey
        return java.security.KeyPair(publicKey, privateKey)
    }

    fun getPublicKeyBase64(): String {
        val keyPair = getOrCreateKeyPair()
        return Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)
    }

    fun signChallenge(challenge: ByteArray): String {
        val keyPair = getOrCreateKeyPair()
        val signature = Signature.getInstance("SHA256withECDSA")
        signature.initSign(keyPair.private)
        signature.update(challenge)
        return Base64.encodeToString(signature.sign(), Base64.NO_WRAP)
    }
}
