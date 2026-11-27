#include "auth_session.h"
#include "board_config.h"
#include "machine_state.h"
#include <cstdio>
#include <cstring>
#include <esp_random.h>
#include <esp_system.h>
#include <esp_timer.h>
#include <mbedtls/md.h>

namespace plotter {

AuthSession gAuthSession;

void AuthSession::initialize() {
    fillHardwareRandom(ephemeralSecret, sizeof(ephemeralSecret));
    lastUsedNonce = 0U;
    hasUsedNonce = false;
    resetClientSession();
}

void AuthSession::fillHardwareRandom(uint8_t* destination, size_t length) const {
    size_t offset = 0U;
    while (offset < length) {
        const uint32_t word = esp_random();
        const size_t remaining = length - offset;
        const size_t chunk = (remaining < sizeof(word)) ? remaining : sizeof(word);
        std::memcpy(destination + offset, &word, chunk);
        offset += chunk;
    }
}

bool AuthSession::isAuthRequired() const {
    return PLOTTER_ENABLE_AUTH != 0;
}

bool AuthSession::isClientAuthorized() {
    if (!isAuthRequired()) {
        return true;
    }
    if (!sessionAuthenticated.load(std::memory_order_acquire)) {
        return false;
    }
    if (esp_timer_get_time() >= sessionExpiresAtUs.load(std::memory_order_acquire)) {
        sessionAuthenticated.store(false, std::memory_order_release);
        gMachine.isAuthenticated.store(false, std::memory_order_release);
        return false;
    }
    return true;
}

void AuthSession::refreshSessionLease() {
    if (isAuthRequired() && sessionAuthenticated.load(std::memory_order_acquire)) {
        const int64_t nextExpiry =
            esp_timer_get_time() + static_cast<int64_t>(SESSION_TTL_SECONDS) * 1000000LL;
        sessionExpiresAtUs.store(nextExpiry, std::memory_order_release);
    }
}

bool AuthSession::hasChallengeTimedOut(uint32_t timeoutMs) const {
    if (!isAuthRequired() || sessionAuthenticated.load(std::memory_order_acquire)) {
        return false;
    }
    if (!challengeIssued.load(std::memory_order_acquire)) {
        return true;
    }
    const int64_t elapsedUs = esp_timer_get_time() - challengeIssuedAtUs.load(std::memory_order_acquire);
    return elapsedUs >= (static_cast<int64_t>(timeoutMs) * 1000LL);
}

bool AuthSession::verifySecretHex(const char* candidateHex) const {
    if (candidateHex == nullptr || std::strlen(candidateHex) != 32U) {
        return false;
    }
    char expectedHex[33]{};
    formatSecretHex(expectedHex);
    uint8_t diff = 0U;
    for (size_t i = 0U; i < 32U; ++i) {
        char c = candidateHex[i];
        if (c >= 'a' && c <= 'f') c = static_cast<char>(c - ('a' - 'A'));
        diff |= static_cast<uint8_t>(c ^ expectedHex[i]);
    }
    return diff == 0U;
}

void AuthSession::resetClientSession() {
    activeChallenge = 0ULL;
    challengeIssued.store(false, std::memory_order_release);
    failedAttempts = 0U;
    challengeIssuedAtUs.store(0, std::memory_order_release);
    const bool openAuth = !isAuthRequired();
    sessionAuthenticated.store(openAuth, std::memory_order_release);
    sessionExpiresAtUs.store(0, std::memory_order_release);
    gMachine.isAuthenticated.store(openAuth, std::memory_order_release);
}

PlotterAuthChallengePayload AuthSession::beginClientChallenge() {
    resetClientSession();
    fillHardwareRandom(reinterpret_cast<uint8_t*>(&activeChallenge), sizeof(activeChallenge));
    challengeIssuedAtUs.store(esp_timer_get_time(), std::memory_order_release);
    challengeIssued.store(true, std::memory_order_release);

    PlotterAuthChallengePayload payload{};
    payload.server_challenge = activeChallenge;
    payload.session_ttl_s = SESSION_TTL_SECONDS;
    payload.protocol_version = PLOTTER_PROTOCOL_VERSION;
    payload.auth_mode = isAuthRequired() ? PLOTTER_AUTH_MODE_HMAC_SHA256 : PLOTTER_AUTH_MODE_NONE;
    payload.reserved = 0U;
    return payload;
}

bool AuthSession::computeExpectedHmac(uint64_t challenge, uint32_t clientNonce, uint8_t outMac[32]) const {
    uint8_t message[12]{};
    std::memcpy(message, &challenge, sizeof(challenge));
    std::memcpy(message + sizeof(challenge), &clientNonce, sizeof(clientNonce));

    mbedtls_md_context_t context;
    mbedtls_md_init(&context);
    const mbedtls_md_info_t* sha256Info = mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
    if (sha256Info == nullptr) {
        mbedtls_md_free(&context);
        return false;
    }

    const bool ok =
        (mbedtls_md_setup(&context, sha256Info, 1) == 0) &&
        (mbedtls_md_hmac_starts(&context, ephemeralSecret, sizeof(ephemeralSecret)) == 0) &&
        (mbedtls_md_hmac_update(&context, message, sizeof(message)) == 0) &&
        (mbedtls_md_hmac_finish(&context, outMac) == 0);

    mbedtls_md_free(&context);
    return ok;
}

bool AuthSession::constantTimeCompare32(const uint8_t a[32], const uint8_t b[32]) const {
    uint8_t diff = 0U;
    for (size_t i = 0U; i < 32U; ++i) {
        diff |= static_cast<uint8_t>(a[i] ^ b[i]);
    }
    return diff == 0U;
}

PlotterAuthResultPayload AuthSession::verifyHandshake(const PlotterAuthHandshakePayload& handshake) {
    PlotterAuthResultPayload result{};
    result.protocol_version = PLOTTER_PROTOCOL_VERSION;
    result.reserved = 0U;

    if (!isAuthRequired()) {
        sessionAuthenticated = true;
        gMachine.isAuthenticated.store(true, std::memory_order_release);
        result.status = PLOTTER_AUTH_OK;
        result.session_ttl_s = SESSION_TTL_SECONDS;
        return result;
    }

    if (!challengeIssued) {
        result.status = PLOTTER_AUTH_EXPIRED;
        result.session_ttl_s = 0U;
        return result;
    }

    if (hasUsedNonce && handshake.client_nonce == lastUsedNonce) {
        result.status = PLOTTER_AUTH_REPLAYED_NONCE;
        result.session_ttl_s = 0U;
        return result;
    }

    uint8_t expectedMac[32]{};
    if (!computeExpectedHmac(activeChallenge, handshake.client_nonce, expectedMac) ||
        !constantTimeCompare32(expectedMac, handshake.hmac_sha256)) {
        ++failedAttempts;
        if (failedAttempts >= MAX_FAILED_ATTEMPTS) {
            challengeIssued = false;
            result.status = PLOTTER_AUTH_EXPIRED;
        } else {
            result.status = PLOTTER_AUTH_INVALID_SIG;
        }
        result.session_ttl_s = 0U;
        return result;
    }

    lastUsedNonce = handshake.client_nonce;
    hasUsedNonce = true;
    challengeIssued = false;
    sessionAuthenticated = true;
    sessionExpiresAtUs = esp_timer_get_time() + static_cast<int64_t>(SESSION_TTL_SECONDS) * 1000000LL;
    gMachine.isAuthenticated.store(true, std::memory_order_release);

    result.status = PLOTTER_AUTH_OK;
    result.session_ttl_s = SESSION_TTL_SECONDS;
    return result;
}

void AuthSession::formatSecretHex(char outHex[33]) const {
    static constexpr char HEX_DIGITS[] = "0123456789ABCDEF";
    for (size_t i = 0U; i < 16U; ++i) {
        outHex[i * 2U] = HEX_DIGITS[(ephemeralSecret[i] >> 4U) & 0x0FU];
        outHex[i * 2U + 1U] = HEX_DIGITS[ephemeralSecret[i] & 0x0FU];
    }
    outHex[32] = '\0';
}

void AuthSession::formatPairingQrPayload(const char* ipAddress, uint16_t port, char* outBuf, size_t outSize) const {
    char secretHex[33]{};
    formatSecretHex(secretHex);
    std::snprintf(outBuf, outSize, "PLT1|%s|%u|%s", ipAddress, static_cast<unsigned>(port), secretHex);
}

}