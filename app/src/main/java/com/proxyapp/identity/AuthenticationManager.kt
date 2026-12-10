package com.proxyapp.identity

import android.util.Base64
import com.proxyapp.util.Logger
import java.security.KeyFactory
import java.security.PublicKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

data class ClientSession(
    val clientId: String,
    val sessionId: String = UUID.randomUUID().toString(),
    var ipAddress: String,
    val connectedAt: Long = System.currentTimeMillis(),
    var lastSeen: Long = System.currentTimeMillis(),
    var latency: Long = 0L
)

/**
 * Challenge-Response ECDSA Authentication Manager.
 * Verifies hardware-backed client signatures against registered public keys.
 */
object AuthenticationManager {

    private const val TAG = "AuthManager"
    private val secureRandom = SecureRandom()
    private val pendingChallenges = ConcurrentHashMap<String, ByteArray>()
    private val activeSessions = ConcurrentHashMap<String, ClientSession>() // sessionId -> ClientSession

    fun createChallenge(clientId: String): ByteArray {
        val challenge = ByteArray(32).also { secureRandom.nextBytes(it) }
        pendingChallenges[clientId] = challenge
        return challenge
    }

    fun getPendingChallenge(clientId: String): ByteArray? {
        return pendingChallenges[clientId]
    }

    fun verifySignature(publicKeyBase64: String, challenge: ByteArray, signatureBase64: String): Boolean {
        return try {
            val keyBytes = Base64.decode(publicKeyBase64, Base64.NO_WRAP)
            val keySpec = X509EncodedKeySpec(keyBytes)
            val keyFactory = KeyFactory.getInstance("EC")
            val publicKey: PublicKey = keyFactory.generatePublic(keySpec)

            val sigBytes = Base64.decode(signatureBase64, Base64.NO_WRAP)
            val signature = Signature.getInstance("SHA256withECDSA")
            signature.initVerify(publicKey)
            signature.update(challenge)
            signature.verify(sigBytes)
        } catch (e: Exception) {
            Logger.e(TAG, "ECDSA verification failed", e)
            false
        }
    }

    fun createSession(clientId: String, ipAddress: String): ClientSession {
        pendingChallenges.remove(clientId)
        val session = ClientSession(
            clientId = clientId,
            ipAddress = ipAddress,
            connectedAt = System.currentTimeMillis(),
            lastSeen = System.currentTimeMillis()
        )
        activeSessions[session.sessionId] = session
        return session
    }

    fun findSession(sessionId: String): ClientSession? {
        return activeSessions[sessionId]
    }

    fun removeSession(sessionId: String) {
        activeSessions.remove(sessionId)
    }

    fun clear() {
        pendingChallenges.clear()
        activeSessions.clear()
    }
}
