import { randomBytes } from 'node:crypto';
import { verifyHandshake } from '../protocol/auth.ts';
import { AuthMode, AuthStatus, MsgType, PROTO } from '../protocol/constants.ts';
import type { AuthChallengePayload, AuthHandshakePayload, AuthResultPayload } from '../protocol/types.ts';

export class VirtualAuthSession {
  isAuthorized = true;
  activeChallenge: bigint | null = null;
  private issuedAtMs = 0;
  private expiresAtMs = 0;
  private failed = 0;
  private lastNonce: number | null = null;
  private challengeGen: () => bigint;

  static readonly SESSION_TTL_S = 3600;
  static readonly HANDSHAKE_TIMEOUT_MS = 10_000;
  static readonly MAX_FAILED = 5;

  constructor(challengeGen?: () => bigint) {
    this.challengeGen =
      challengeGen ??
      (() => {
        const v = randomBytes(8).readBigUInt64LE(0);
        return v === 0n ? 1n : v;
      });
  }

  onConnect(authRequired: boolean, nowMs: number): AuthChallengePayload | null {
    this.failed = 0;
    if (!authRequired) {
      this.isAuthorized = true;
      this.activeChallenge = null;
      this.expiresAtMs = Number.MAX_SAFE_INTEGER;
      return null;
    }
    const ch = this.challengeGen() || 1n;
    this.isAuthorized = false;
    this.activeChallenge = ch;
    this.issuedAtMs = nowMs;
    this.expiresAtMs = 0;
    return {
      serverChallenge: ch,
      sessionTtlS: VirtualAuthSession.SESSION_TTL_S,
      protocolVersion: PROTO.VERSION,
      authMode: AuthMode.HMAC_SHA256,
      reserved: 0
    };
  }

  onDisconnect(authRequired: boolean): void {
    this.isAuthorized = !authRequired;
    this.activeChallenge = null;
    this.failed = 0;
    this.expiresAtMs = 0;
  }

  isPreAuthAllowed(msgType: number): boolean {
    return msgType === MsgType.AUTH_HANDSHAKE || msgType === MsgType.PING || msgType === MsgType.CONFIG_GET;
  }

  refreshLease(authRequired: boolean, nowMs: number): void {
    if (authRequired && this.isAuthorized) {
      this.expiresAtMs = nowMs + VirtualAuthSession.SESSION_TTL_S * 1000;
    }
  }

  isTimedOut(authRequired: boolean, connected: boolean, nowMs: number): boolean {
    if (!authRequired || !connected) return false;
    if (!this.isAuthorized) {
      return this.activeChallenge !== null && nowMs - this.issuedAtMs >= VirtualAuthSession.HANDSHAKE_TIMEOUT_MS;
    }
    return nowMs >= this.expiresAtMs;
  }

  evaluate(payload: AuthHandshakePayload, secret: Uint8Array, nowMs: number): { result: AuthResultPayload; close: boolean } {
    const ch = this.activeChallenge;
    if (ch === null || nowMs - this.issuedAtMs >= VirtualAuthSession.HANDSHAKE_TIMEOUT_MS) {
      this.activeChallenge = null;
      return {
        result: { status: AuthStatus.EXPIRED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: true
      };
    }
    if (this.lastNonce !== null && payload.clientNonce === this.lastNonce) {
      return {
        result: { status: AuthStatus.REPLAYED_NONCE, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: false
      };
    }
    if (verifyHandshake(secret, ch, payload)) {
      this.isAuthorized = true;
      this.lastNonce = payload.clientNonce;
      this.activeChallenge = null;
      this.failed = 0;
      this.expiresAtMs = nowMs + VirtualAuthSession.SESSION_TTL_S * 1000;
      return {
        result: {
          status: AuthStatus.OK,
          protocolVersion: PROTO.VERSION,
          reserved: 0,
          sessionTtlS: VirtualAuthSession.SESSION_TTL_S
        },
        close: false
      };
    }
    this.failed++;
    if (this.failed >= VirtualAuthSession.MAX_FAILED) {
      this.activeChallenge = null;
      return {
        result: { status: AuthStatus.EXPIRED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: true
      };
    }
    return {
      result: { status: AuthStatus.INVALID_SIG, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
      close: false
    };
  }
}