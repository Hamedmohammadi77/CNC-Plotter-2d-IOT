#pragma once

#include <atomic>
#include <cstddef>
#include <cstdint>
#include <plotter_protocol.h>

namespace plotter {

class AuthSession {
public:
    static constexpr uint32_t SESSION_TTL_SECONDS = 3600U;

    void initialize();
    PlotterAuthChallengePayload beginClientChallenge();
    PlotterAuthResultPayload verifyHandshake(const PlotterAuthHandshakePayload& handshake);
    void resetClientSession();

    static constexpr uint8_t MAX_FAILED_ATTEMPTS = 5U;

    bool isAuthRequired() const;
    bool isClientAuthorized();
    void refreshSessionLease();
    bool hasChallengeTimedOut(uint32_t timeoutMs) const;
    bool verifySecretHex(const char* candidateHex) const;

    void formatSecretHex(char outHex[33]) const;
    void formatPairingQrPayload(const char* ipAddress, uint16_t port, char* outBuf, size_t outSize) const;

private:
    void fillHardwareRandom(uint8_t* destination, size_t length) const;
    bool computeExpectedHmac(uint64_t challenge, uint32_t clientNonce, uint8_t outMac[32]) const;
    bool constantTimeCompare32(const uint8_t a[32], const uint8_t b[32]) const;

    uint8_t ephemeralSecret[16]{};
    uint64_t activeChallenge = 0ULL;
    uint32_t lastUsedNonce = 0U;
    bool hasUsedNonce = false;
    std::atomic<bool> challengeIssued{false};
    std::atomic<bool> sessionAuthenticated{false};
    uint8_t failedAttempts = 0U;
    std::atomic<int64_t> challengeIssuedAtUs{0};
    std::atomic<int64_t> sessionExpiresAtUs{0};
};

extern AuthSession gAuthSession;

}