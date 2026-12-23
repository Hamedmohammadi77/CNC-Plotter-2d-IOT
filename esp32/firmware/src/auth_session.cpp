#include "auth_session.h"
#include "board_config.h"
#include "machine_state.h"
#include "storage_nvs.h"
#include <Arduino.h>
#include <cstdio>
#include <cstring>
#include <esp_random.h>
#include <esp_timer.h>
#include <freertos/task.h>
#include <mbedtls/md.h>

namespace plotter {

namespace {

void secureZero(void* ptr, size_t len) {
    auto* p = static_cast<volatile uint8_t*>(ptr);
    for (size_t i = 0U; i < len; ++i) {
        p[i] = 0U;
    }
}

void formatHexFromBytes(const uint8_t secret[PLOTTER_AUTH_SECRET_SIZE], char outHex[33]) {
    static constexpr char HEX_DIGITS[] = "0123456789ABCDEF";
    for (size_t i = 0U; i < PLOTTER_AUTH_SECRET_SIZE; ++i) {
        outHex[i * 2U] = HEX_DIGITS[(secret[i] >> 4U) & 0x0FU];
        outHex[i * 2U + 1U] = HEX_DIGITS[secret[i] & 0x0FU];
    }
    outHex[32] = '\0';
}

}

AuthSession gAuthSession;

void AuthSession::initialize() {
    uint8_t loadedSecret[PLOTTER_AUTH_SECRET_SIZE]{};
    bool storedPaired = false;
    const bool loadedOk = gStorageNvs.loadPairing(loadedSecret, storedPaired);
    if (!loadedOk) {
        Serial.println("WARN: NVS pairing load failed; booting unpaired (fail-closed).");
        storedPaired = false;
        secureZero(loadedSecret, sizeof(loadedSecret));
    }
    taskENTER_CRITICAL(&authMutex);
    std::memcpy(ownerSecret, loadedSecret, PLOTTER_AUTH_SECRET_SIZE);
    std::memset(seenNonces, 0, sizeof(seenNonces));
    nonceCount = 0U;
    nonceHead = 0U;
    failedAttempts = 0U;
    backoffUntilUs = 0;
    paired.store(storedPaired, std::memory_order_release);
    taskEXIT_CRITICAL(&authMutex);
    secureZero(loadedSecret, sizeof(loadedSecret));
    gMachine.isPaired.store(storedPaired, std::memory_order_release);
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

bool AuthSession::isPaired() const {
    return paired.load(std::memory_order_acquire);
}

bool AuthSession::isClientAuthorized() {
    if (!isAuthRequired()) {
        return true;
    }
    if (!isPaired() || !sessionAuthenticated.load(std::memory_order_acquire)) {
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
    if (!isAuthRequired() || !isPaired() || sessionAuthenticated.load(std::memory_order_acquire)) {
        return false;
    }
    if (!challengeIssued.load(std::memory_order_acquire)) {
        return true;
    }
    const int64_t elapsedUs = esp_timer_get_time() - challengeIssuedAtUs.load(std::memory_order_acquire);
    return elapsedUs >= (static_cast<int64_t>(timeoutMs) * 1000LL);
}

bool AuthSession::verifySecretHex(const char* candidateHex) {
    uint8_t secretCopy[PLOTTER_AUTH_SECRET_SIZE]{};
    const int64_t nowUs = esp_timer_get_time();

    taskENTER_CRITICAL(&authMutex);
    const bool currentlyPaired = paired.load(std::memory_order_relaxed);
    const bool rateLimited = (nowUs < backoffUntilUs);
    if (currentlyPaired && !rateLimited) {
        std::memcpy(secretCopy, ownerSecret, PLOTTER_AUTH_SECRET_SIZE);
    }
    taskEXIT_CRITICAL(&authMutex);

    if (!currentlyPaired || rateLimited) {
        return false;
    }

    if (candidateHex == nullptr || std::strlen(candidateHex) != 32U) {
        secureZero(secretCopy, sizeof(secretCopy));
        taskENTER_CRITICAL(&authMutex);
        recordFailedAttemptLocked();
        taskEXIT_CRITICAL(&authMutex);
        return false;
    }

    char expectedHex[33]{};
    formatHexFromBytes(secretCopy, expectedHex);
    secureZero(secretCopy, sizeof(secretCopy));

    uint8_t diff = 0U;
    for (size_t i = 0U; i < 32U; ++i) {
        char c = candidateHex[i];
        if (c >= 'a' && c <= 'f') c = static_cast<char>(c - ('a' - 'A'));
        diff |= static_cast<uint8_t>(c ^ expectedHex[i]);
    }
    secureZero(expectedHex, sizeof(expectedHex));

    taskENTER_CRITICAL(&authMutex);
    if (!paired.load(std::memory_order_relaxed)) {
        taskEXIT_CRITICAL(&authMutex);
        return false;
    }
    if (diff == 0U) {
        failedAttempts = 0U;
        backoffUntilUs = 0;
        taskEXIT_CRITICAL(&authMutex);
        return true;
    }
    recordFailedAttemptLocked();
    taskEXIT_CRITICAL(&authMutex);
    return false;
}

void AuthSession::resetClientSession() {
    taskENTER_CRITICAL(&authMutex);
    activeChallenge = 0ULL;
    challengeIssued.store(false, std::memory_order_release);
    challengeIssuedAtUs.store(0, std::memory_order_release);
    taskEXIT_CRITICAL(&authMutex);
    const bool openAuth = !isAuthRequired();
    sessionAuthenticated.store(openAuth, std::memory_order_release);
    sessionExpiresAtUs.store(0, std::memory_order_release);
    gMachine.isAuthenticated.store(openAuth, std::memory_order_release);
}

PlotterAuthChallengePayload AuthSession::beginClientChallenge() {
    resetClientSession();
    PlotterAuthChallengePayload payload{};
    payload.session_ttl_s = SESSION_TTL_SECONDS;
    payload.protocol_version = PLOTTER_PROTOCOL_VERSION;
    payload.reserved = 0U;

    if (!isAuthRequired()) {
        payload.server_challenge = 0ULL;
        payload.auth_mode = PLOTTER_AUTH_MODE_NONE;
        return payload;
    }
    if (!isPaired()) {
        payload.server_challenge = 0ULL;
        payload.auth_mode = PLOTTER_AUTH_MODE_TOFU_UNPAIRED;
        return payload;
    }

    uint64_t nextChallenge = 0ULL;
    fillHardwareRandom(reinterpret_cast<uint8_t*>(&nextChallenge), sizeof(nextChallenge));
    if (nextChallenge == 0ULL) nextChallenge = 1ULL;

    taskENTER_CRITICAL(&authMutex);
    activeChallenge = nextChallenge;
    challengeIssuedAtUs.store(esp_timer_get_time(), std::memory_order_release);
    challengeIssued.store(true, std::memory_order_release);
    taskEXIT_CRITICAL(&authMutex);

    payload.server_challenge = nextChallenge;
    payload.auth_mode = PLOTTER_AUTH_MODE_HMAC_SHA256;
    return payload;
}

PlotterPairResultPayload AuthSession::performTofuPairing(const PlotterPairRequestPayload& request) {
    PlotterPairResultPayload result{};
    result.protocol_version = PLOTTER_PROTOCOL_VERSION;
    result.reserved = 0U;
    result.session_ttl_s = 0U;

    if (!isAuthRequired()) {
        result.status = PLOTTER_PAIR_DISABLED;
        return result;
    }
    if (request.protocol_version != PLOTTER_PROTOCOL_VERSION) {
        result.status = PLOTTER_PAIR_VERSION_MISMATCH;
        return result;
    }

    const int64_t nowUs = esp_timer_get_time();
    taskENTER_CRITICAL(&authMutex);
    const bool rateLimited = (nowUs < backoffUntilUs);
    const bool alreadyPaired = paired.load(std::memory_order_relaxed);
    taskEXIT_CRITICAL(&authMutex);
    if (rateLimited) {
        result.status = PLOTTER_PAIR_RATE_LIMITED;
        return result;
    }
    if (alreadyPaired) {
        result.status = PLOTTER_PAIR_ALREADY_PAIRED;
        return result;
    }

    uint8_t newSecret[PLOTTER_AUTH_SECRET_SIZE]{};
    fillHardwareRandom(newSecret, sizeof(newSecret));
    if (!gStorageNvs.savePairing(newSecret, true)) {
        secureZero(newSecret, sizeof(newSecret));
        result.status = PLOTTER_PAIR_DISABLED;
        return result;
    }

    taskENTER_CRITICAL(&authMutex);
    if (paired.load(std::memory_order_relaxed)) {
        taskEXIT_CRITICAL(&authMutex);
        secureZero(newSecret, sizeof(newSecret));
        result.status = PLOTTER_PAIR_ALREADY_PAIRED;
        return result;
    }
    std::memcpy(ownerSecret, newSecret, PLOTTER_AUTH_SECRET_SIZE);
    paired.store(true, std::memory_order_release);
    failedAttempts = 0U;
    backoffUntilUs = 0;
    taskEXIT_CRITICAL(&authMutex);

    std::memcpy(result.owner_secret, newSecret, PLOTTER_AUTH_SECRET_SIZE);
    secureZero(newSecret, sizeof(newSecret));

    gMachine.isPaired.store(true, std::memory_order_release);
    sessionAuthenticated.store(true, std::memory_order_release);
    sessionExpiresAtUs.store(
        esp_timer_get_time() + static_cast<int64_t>(SESSION_TTL_SECONDS) * 1000000LL,
        std::memory_order_release
    );
    gMachine.isAuthenticated.store(true, std::memory_order_release);

    result.status = PLOTTER_PAIR_OK;
    result.session_ttl_s = SESSION_TTL_SECONDS;
    return result;
}

bool AuthSession::resetPairing() {
    taskENTER_CRITICAL(&authMutex);
    secureZero(ownerSecret, sizeof(ownerSecret));
    paired.store(false, std::memory_order_release);
    std::memset(seenNonces, 0, sizeof(seenNonces));
    nonceCount = 0U;
    nonceHead = 0U;
    failedAttempts = 0U;
    backoffUntilUs = 0;
    activeChallenge = 0ULL;
    challengeIssued.store(false, std::memory_order_release);
    challengeIssuedAtUs.store(0, std::memory_order_release);
    taskEXIT_CRITICAL(&authMutex);

    gMachine.isPaired.store(false, std::memory_order_release);
    const bool openAuth = !isAuthRequired();
    sessionAuthenticated.store(openAuth, std::memory_order_release);
    sessionExpiresAtUs.store(0, std::memory_order_release);
    gMachine.isAuthenticated.store(openAuth, std::memory_order_release);
    return gStorageNvs.clearPairing();
}

bool AuthSession::isNonceSeenLocked(uint32_t nonce) const {
    for (size_t i = 0U; i < nonceCount; ++i) {
        if (seenNonces[i] == nonce) {
            return true;
        }
    }
    return false;
}

void AuthSession::recordNonceLocked(uint32_t nonce) {
    seenNonces[nonceHead] = nonce;
    nonceHead = (nonceHead + 1U) % PLOTTER_AUTH_NONCE_WINDOW;
    if (nonceCount < PLOTTER_AUTH_NONCE_WINDOW) {
        ++nonceCount;
    }
}

void AuthSession::recordFailedAttemptLocked() {
    if (failedAttempts < 255U) {
        ++failedAttempts;
    }
    if (failedAttempts >= PLOTTER_AUTH_MAX_FAIL_STREAK) {
        const uint8_t shift = (failedAttempts - PLOTTER_AUTH_MAX_FAIL_STREAK > 5U)
            ? 5U
            : static_cast<uint8_t>(failedAttempts - PLOTTER_AUTH_MAX_FAIL_STREAK);
        const int64_t penaltyUs = static_cast<int64_t>(1U << shift) * 1000000LL;
        backoffUntilUs = esp_timer_get_time() + penaltyUs;
    }
}

bool AuthSession::computeExpectedHmac(
    const uint8_t secret[PLOTTER_AUTH_SECRET_SIZE],
    uint64_t challenge,
    uint32_t clientNonce,
    uint8_t outMac[32]
) const {
    uint8_t message[12]{};
    std::memcpy(message, &challenge, sizeof(challenge));
    std::memcpy(message + sizeof(challenge), &clientNonce, sizeof(clientNonce));

    uint8_t ipad[64]{};
    uint8_t opad[64]{};
    for (size_t i = 0U; i < 64U; ++i) {
        const uint8_t kb = (i < PLOTTER_AUTH_SECRET_SIZE) ? secret[i] : 0U;
        ipad[i] = static_cast<uint8_t>(kb ^ 0x36U);
        opad[i] = static_cast<uint8_t>(kb ^ 0x5CU);
    }

    mbedtls_md_context_t context;
    mbedtls_md_init(&context);
    const mbedtls_md_info_t* sha256Info = mbedtls_md_info_from_type(MBEDTLS_MD_SHA256);
    if (sha256Info == nullptr) {
        secureZero(ipad, sizeof(ipad));
        secureZero(opad, sizeof(opad));
        mbedtls_md_free(&context);
        return false;
    }

    uint8_t innerDigest[32]{};
    const bool ok =
        (mbedtls_md_setup(&context, sha256Info, 0) == 0) &&
        (mbedtls_md_starts(&context) == 0) &&
        (mbedtls_md_update(&context, ipad, sizeof(ipad)) == 0) &&
        (mbedtls_md_update(&context, message, sizeof(message)) == 0) &&
        (mbedtls_md_finish(&context, innerDigest) == 0) &&
        (mbedtls_md_starts(&context) == 0) &&
        (mbedtls_md_update(&context, opad, sizeof(opad)) == 0) &&
        (mbedtls_md_update(&context, innerDigest, sizeof(innerDigest)) == 0) &&
        (mbedtls_md_finish(&context, outMac) == 0);

    secureZero(ipad, sizeof(ipad));
    secureZero(opad, sizeof(opad));
    secureZero(innerDigest, sizeof(innerDigest));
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
    result.session_ttl_s = 0U;

    if (!isAuthRequired()) {
        sessionAuthenticated.store(true, std::memory_order_release);
        gMachine.isAuthenticated.store(true, std::memory_order_release);
        result.status = PLOTTER_AUTH_OK;
        result.session_ttl_s = SESSION_TTL_SECONDS;
        return result;
    }

    uint8_t secretCopy[PLOTTER_AUTH_SECRET_SIZE]{};
    uint64_t challengeCopy = 0ULL;
    const int64_t nowUs = esp_timer_get_time();

    taskENTER_CRITICAL(&authMutex);
    const bool currentlyPaired = paired.load(std::memory_order_relaxed);
    const bool rateLimited = (nowUs < backoffUntilUs);
    const bool hasChallenge = challengeIssued.load(std::memory_order_relaxed);
    const int64_t elapsedUs = nowUs - challengeIssuedAtUs.load(std::memory_order_relaxed);
    const bool expired = !hasChallenge || (elapsedUs >= static_cast<int64_t>(CHALLENGE_TIMEOUT_MS) * 1000LL);
    if (!currentlyPaired) {
        taskEXIT_CRITICAL(&authMutex);
        result.status = PLOTTER_AUTH_UNPAIRED;
        return result;
    }
    if (rateLimited) {
        taskEXIT_CRITICAL(&authMutex);
        result.status = PLOTTER_AUTH_RATE_LIMITED;
        return result;
    }
    if (expired) {
        challengeIssued.store(false, std::memory_order_release);
        taskEXIT_CRITICAL(&authMutex);
        result.status = PLOTTER_AUTH_EXPIRED;
        return result;
    }
    if (isNonceSeenLocked(handshake.client_nonce)) {
        recordFailedAttemptLocked();
        const bool nowLimited = (failedAttempts >= PLOTTER_AUTH_MAX_FAIL_STREAK);
        if (nowLimited) challengeIssued.store(false, std::memory_order_release);
        taskEXIT_CRITICAL(&authMutex);
        result.status = nowLimited ? PLOTTER_AUTH_RATE_LIMITED : PLOTTER_AUTH_REPLAYED_NONCE;
        return result;
    }
    challengeCopy = activeChallenge;
    std::memcpy(secretCopy, ownerSecret, PLOTTER_AUTH_SECRET_SIZE);
    taskEXIT_CRITICAL(&authMutex);

    uint8_t expectedMac[32]{};
    const bool hmacOk = computeExpectedHmac(secretCopy, challengeCopy, handshake.client_nonce, expectedMac);
    secureZero(secretCopy, sizeof(secretCopy));
    const bool sigMatch = hmacOk && constantTimeCompare32(expectedMac, handshake.hmac_sha256);
    secureZero(expectedMac, sizeof(expectedMac));

    taskENTER_CRITICAL(&authMutex);
    if (!paired.load(std::memory_order_relaxed)) {
        taskEXIT_CRITICAL(&authMutex);
        result.status = PLOTTER_AUTH_UNPAIRED;
        return result;
    }
    if (!challengeIssued.load(std::memory_order_relaxed) || activeChallenge != challengeCopy) {
        taskEXIT_CRITICAL(&authMutex);
        result.status = PLOTTER_AUTH_EXPIRED;
        return result;
    }
    if (isNonceSeenLocked(handshake.client_nonce)) {
        recordFailedAttemptLocked();
        const bool nowLimited = (failedAttempts >= PLOTTER_AUTH_MAX_FAIL_STREAK);
        taskEXIT_CRITICAL(&authMutex);
        result.status = nowLimited ? PLOTTER_AUTH_RATE_LIMITED : PLOTTER_AUTH_REPLAYED_NONCE;
        return result;
    }
    if (!sigMatch) {
        recordFailedAttemptLocked();
        const bool nowLimited = (failedAttempts >= PLOTTER_AUTH_MAX_FAIL_STREAK);
        if (nowLimited) {
            challengeIssued.store(false, std::memory_order_release);
        }
        taskEXIT_CRITICAL(&authMutex);
        result.status = nowLimited ? PLOTTER_AUTH_RATE_LIMITED : PLOTTER_AUTH_INVALID_SIG;
        return result;
    }

    recordNonceLocked(handshake.client_nonce);
    failedAttempts = 0U;
    backoffUntilUs = 0;
    challengeIssued.store(false, std::memory_order_release);
    taskEXIT_CRITICAL(&authMutex);

    sessionAuthenticated.store(true, std::memory_order_release);
    sessionExpiresAtUs.store(
        esp_timer_get_time() + static_cast<int64_t>(SESSION_TTL_SECONDS) * 1000000LL,
        std::memory_order_release
    );
    gMachine.isAuthenticated.store(true, std::memory_order_release);

    result.status = PLOTTER_AUTH_OK;
    result.session_ttl_s = SESSION_TTL_SECONDS;
    return result;
}

void AuthSession::formatSecretHex(char outHex[33]) const {
    uint8_t secretCopy[PLOTTER_AUTH_SECRET_SIZE]{};
    taskENTER_CRITICAL(&authMutex);
    std::memcpy(secretCopy, ownerSecret, PLOTTER_AUTH_SECRET_SIZE);
    taskEXIT_CRITICAL(&authMutex);
    formatHexFromBytes(secretCopy, outHex);
    secureZero(secretCopy, sizeof(secretCopy));
}

void AuthSession::formatPairingQrPayload(const char* ipAddress, uint16_t port, char* outBuf, size_t outSize) const {
    char secretHex[33]{};
    formatSecretHex(secretHex);
    std::snprintf(outBuf, outSize, "PLT1|%s|%u|%s", ipAddress, static_cast<unsigned>(port), secretHex);
    secureZero(secretHex, sizeof(secretHex));
}

}
