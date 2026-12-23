#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <freertos/FreeRTOS.h>
#include <freertos/portmacro.h>
#include <plotter_protocol.h>

namespace plotter {

class AuthSession {
public:
    static constexpr uint32_t SESSION_TTL_SECONDS = 3600U;
    static constexpr uint32_t CHALLENGE_TIMEOUT_MS = 10000U;

    void initialize();
    PlotterAuthChallengePayload beginClientChallenge();
    PlotterPairResultPayload performTofuPairing(const PlotterPairRequestPayload& request);
    PlotterAuthResultPayload verifyHandshake(const PlotterAuthHandshakePayload& handshake);
    bool resetPairing();
    void resetClientSession();

    bool isAuthRequired() const;
    bool isPaired() const;
    bool isClientAuthorized();
    void refreshSessionLease();
    bool hasChallengeTimedOut(uint32_t timeoutMs) const;
    bool verifySecretHex(const char* candidateHex);

    void formatSecretHex(char outHex[33]) const;
    void formatPairingQrPayload(const char* ipAddress, uint16_t port, char* outBuf, size_t outSize) const;

private:
    void fillHardwareRandom(uint8_t* destination, size_t length) const;
    bool computeExpectedHmac(
        const uint8_t secret[PLOTTER_AUTH_SECRET_SIZE],
        uint64_t challenge,
        uint32_t clientNonce,
        uint8_t outMac[32]
    ) const;
    bool constantTimeCompare32(const uint8_t a[32], const uint8_t b[32]) const;
    bool isNonceSeenLocked(uint32_t nonce) const;
    void recordNonceLocked(uint32_t nonce);
    void recordFailedAttemptLocked();

    mutable portMUX_TYPE authMutex = portMUX_INITIALIZER_UNLOCKED;
    uint8_t ownerSecret[PLOTTER_AUTH_SECRET_SIZE]{};
    std::atomic<bool> paired{false};
    uint64_t activeChallenge = 0ULL;
    uint32_t seenNonces[PLOTTER_AUTH_NONCE_WINDOW]{};
    size_t nonceCount = 0U;
    size_t nonceHead = 0U;
    std::atomic<bool> challengeIssued{false};
    std::atomic<bool> sessionAuthenticated{false};
    uint8_t failedAttempts = 0U;
    int64_t backoffUntilUs = 0;
    std::atomic<int64_t> challengeIssuedAtUs{0};
    std::atomic<int64_t> sessionExpiresAtUs{0};
};

extern AuthSession gAuthSession;

}
