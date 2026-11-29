package com.plotter.simulator

import com.plotter.protocol.AuthChallengePayload
import com.plotter.protocol.AuthHandshakePayload
import com.plotter.protocol.AuthMode
import com.plotter.protocol.AuthResultPayload
import com.plotter.protocol.AuthStatus
import com.plotter.protocol.MsgType
import com.plotter.protocol.PlotterAuth
import com.plotter.protocol.ProtocolContract

data class AuthEvalResult(
    val result: AuthResultPayload,
    val shouldCloseSocket: Boolean
)

class VirtualAuthSession(
    private val challengeGenerator: () -> Long = defaultChallengeGenerator()
) {
    var isAuthorized: Boolean = true
        private set

    var activeChallenge: Long? = null
        private set

    private var challengeIssuedAtMs: Long = 0L
    private var sessionExpiresAtMs: Long = 0L
    private var failedAttempts: Int = 0
    private var lastUsedNonce: Long? = null

    fun onClientConnect(authRequired: Boolean, nowMs: Long): AuthChallengePayload? {
        failedAttempts = 0
        if (!authRequired) {
            isAuthorized = true
            activeChallenge = null
            sessionExpiresAtMs = Long.MAX_VALUE
            return null
        }
        val challenge = nextNonZeroChallenge()
        isAuthorized = false
        activeChallenge = challenge
        challengeIssuedAtMs = nowMs
        sessionExpiresAtMs = 0L
        return AuthChallengePayload(
            serverChallenge = challenge,
            sessionTtlS = SESSION_TTL_S,
            protocolVersion = ProtocolContract.PROTOCOL_VERSION,
            authMode = AuthMode.HMAC_SHA256,
            reserved = 0
        )
    }

    fun onClientDisconnect(authRequired: Boolean) {
        isAuthorized = !authRequired
        activeChallenge = null
        failedAttempts = 0
        sessionExpiresAtMs = 0L
    }

    fun isPreAuthAllowed(msgType: MsgType?): Boolean =
        msgType == MsgType.AUTH_HANDSHAKE ||
            msgType == MsgType.PING ||
            msgType == MsgType.CONFIG_GET

    fun refreshLeaseIfAuthorized(authRequired: Boolean, nowMs: Long) {
        if (authRequired && isAuthorized) {
            sessionExpiresAtMs = nowMs + SESSION_TTL_S * 1000L
        }
    }

    fun isTimedOut(authRequired: Boolean, clientConnected: Boolean, nowMs: Long): Boolean {
        if (!authRequired || !clientConnected) return false
        if (!isAuthorized) {
            return activeChallenge != null && (nowMs - challengeIssuedAtMs) >= HANDSHAKE_TIMEOUT_MS
        }
        return nowMs >= sessionExpiresAtMs
    }

    fun evaluateHandshake(
        payload: AuthHandshakePayload,
        secretBytes: ByteArray,
        nowMs: Long
    ): AuthEvalResult {
        val challenge = activeChallenge
        if (challenge == null || (nowMs - challengeIssuedAtMs) >= HANDSHAKE_TIMEOUT_MS) {
            activeChallenge = null
            return AuthEvalResult(
                result = AuthResultPayload(AuthStatus.EXPIRED, ProtocolContract.PROTOCOL_VERSION, 0, 0L),
                shouldCloseSocket = true
            )
        }
        if (lastUsedNonce != null && payload.clientNonce == lastUsedNonce) {
            return AuthEvalResult(
                result = AuthResultPayload(AuthStatus.REPLAYED_NONCE, ProtocolContract.PROTOCOL_VERSION, 0, 0L),
                shouldCloseSocket = false
            )
        }
        if (PlotterAuth.verifyHandshake(secretBytes, challenge, payload)) {
            isAuthorized = true
            lastUsedNonce = payload.clientNonce
            activeChallenge = null
            failedAttempts = 0
            sessionExpiresAtMs = nowMs + SESSION_TTL_S * 1000L
            return AuthEvalResult(
                result = AuthResultPayload(AuthStatus.OK, ProtocolContract.PROTOCOL_VERSION, 0, SESSION_TTL_S),
                shouldCloseSocket = false
            )
        }
        failedAttempts += 1
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
            activeChallenge = null
            return AuthEvalResult(
                result = AuthResultPayload(AuthStatus.EXPIRED, ProtocolContract.PROTOCOL_VERSION, 0, 0L),
                shouldCloseSocket = true
            )
        }
        return AuthEvalResult(
            result = AuthResultPayload(AuthStatus.INVALID_SIG, ProtocolContract.PROTOCOL_VERSION, 0, 0L),
            shouldCloseSocket = false
        )
    }

    private fun nextNonZeroChallenge(): Long {
        val v = challengeGenerator()
        return if (v == 0L) 1L else v
    }

    companion object {
        const val SESSION_TTL_S: Long = 3600L
        const val HANDSHAKE_TIMEOUT_MS: Long = 10_000L
        const val MAX_FAILED_ATTEMPTS: Int = 5

        private fun defaultChallengeGenerator(): () -> Long {
            var counter = 0x0102030405060708L
            return {
                counter += 0x9E3779B97F4A7C15UL.toLong()
                if (counter == 0L) 1L else counter
            }
        }
    }
}