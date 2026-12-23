import { randomBytes } from 'node:crypto';
import { constantTimeHexSecretEquals, verifyHandshake } from '../protocol/auth.ts';
import { AuthMode, AuthStatus, MsgType, PROTO, PairStatus, SystemAction } from '../protocol/constants.ts';
import type {
  AuthChallengePayload,
  AuthHandshakePayload,
  AuthResultPayload,
  PairRequestPayload,
  PairResultPayload
} from '../protocol/types.ts';

export class VirtualAuthSession {
  isAuthorized = false;
  paired = false;
  ownerSecret = new Uint8Array(PROTO.AUTH_SECRET_SIZE);
  activeChallenge: bigint | null = null;
  private issuedAtMs = 0;
  private expiresAtMs = 0;
  private failed = 0;
  private backoffUntilMs = 0;
  private seenNonces: number[] = [];
  private challengeGen: () => bigint;
  private secretGen: () => Uint8Array;

  static readonly SESSION_TTL_S = 3600;
  static readonly HANDSHAKE_TIMEOUT_MS = 10_000;
  static readonly MAX_FAILED = PROTO.AUTH_MAX_FAIL_STREAK;

  constructor(challengeGen?: () => bigint, secretGen?: () => Uint8Array) {
    this.challengeGen =
      challengeGen ??
      (() => {
        const v = randomBytes(8).readBigUInt64LE(0);
        return v === 0n ? 1n : v;
      });
    this.secretGen = secretGen ?? (() => new Uint8Array(randomBytes(PROTO.AUTH_SECRET_SIZE)));
  }

  seedPairedSecret(secret: Uint8Array): void {
    this.ownerSecret = secret.slice(0, PROTO.AUTH_SECRET_SIZE);
    this.paired = true;
  }

  resetPairing(authRequired: boolean): void {
    this.ownerSecret.fill(0);
    this.paired = false;
    this.seenNonces = [];
    this.failed = 0;
    this.backoffUntilMs = 0;
    this.onDisconnect(authRequired);
  }

  onConnect(authRequired: boolean, nowMs: number): AuthChallengePayload {
    if (!authRequired) {
      this.isAuthorized = true;
      this.activeChallenge = null;
      this.expiresAtMs = Number.MAX_SAFE_INTEGER;
      return {
        serverChallenge: 0n,
        sessionTtlS: VirtualAuthSession.SESSION_TTL_S,
        protocolVersion: PROTO.VERSION,
        authMode: AuthMode.NONE,
        reserved: 0
      };
    }
    if (!this.paired) {
      this.isAuthorized = false;
      this.activeChallenge = null;
      this.expiresAtMs = 0;
      return {
        serverChallenge: 0n,
        sessionTtlS: VirtualAuthSession.SESSION_TTL_S,
        protocolVersion: PROTO.VERSION,
        authMode: AuthMode.TOFU_UNPAIRED,
        reserved: 0
      };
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
    this.expiresAtMs = 0;
  }

  isPreAuthAllowed(msgType: number, payload?: Uint8Array): boolean {
    if (msgType === MsgType.AUTH_HANDSHAKE || msgType === MsgType.PAIR_REQUEST || msgType === MsgType.PING) {
      return true;
    }
    if (msgType === MsgType.SYSTEM && payload && payload.length === 2 && payload[0] === SystemAction.EMERGENCY_STOP) {
      return true;
    }
    return false;
  }

  refreshLease(authRequired: boolean, nowMs: number): void {
    if (authRequired && this.isAuthorized) {
      this.expiresAtMs = nowMs + VirtualAuthSession.SESSION_TTL_S * 1000;
    }
  }

  verifyHttpSecret(provided: string | undefined, authRequired: boolean, nowMs: number): boolean {
    if (!authRequired) return true;
    if (!this.paired || nowMs < this.backoffUntilMs) return false;
    if (!provided || !constantTimeHexSecretEquals(provided, this.ownerSecret)) {
      this.recordFailure(nowMs);
      return false;
    }
    this.failed = 0;
    this.backoffUntilMs = 0;
    return true;
  }

  isTimedOut(authRequired: boolean, connected: boolean, nowMs: number): boolean {
    if (!authRequired || !connected) return false;
    if (!this.paired) return false;
    if (!this.isAuthorized) {
      return this.activeChallenge !== null && nowMs - this.issuedAtMs >= VirtualAuthSession.HANDSHAKE_TIMEOUT_MS;
    }
    return nowMs >= this.expiresAtMs;
  }

  performTofuPairing(req: PairRequestPayload, authRequired: boolean, nowMs: number): PairResultPayload {
    const empty = new Uint8Array(PROTO.AUTH_SECRET_SIZE);
    if (!authRequired) {
      return { status: PairStatus.DISABLED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0, ownerSecret: empty };
    }
    if (req.protocolVersion !== PROTO.VERSION) {
      return { status: PairStatus.VERSION_MISMATCH, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0, ownerSecret: empty };
    }
    if (nowMs < this.backoffUntilMs) {
      return { status: PairStatus.RATE_LIMITED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0, ownerSecret: empty };
    }
    if (this.paired) {
      return { status: PairStatus.ALREADY_PAIRED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0, ownerSecret: empty };
    }
    const secret = this.secretGen();
    this.ownerSecret = secret.slice(0, PROTO.AUTH_SECRET_SIZE);
    this.paired = true;
    this.isAuthorized = true;
    this.failed = 0;
    this.backoffUntilMs = 0;
    this.expiresAtMs = nowMs + VirtualAuthSession.SESSION_TTL_S * 1000;
    return {
      status: PairStatus.OK,
      protocolVersion: PROTO.VERSION,
      reserved: 0,
      sessionTtlS: VirtualAuthSession.SESSION_TTL_S,
      ownerSecret: this.ownerSecret.slice()
    };
  }

  evaluate(payload: AuthHandshakePayload, authRequired: boolean, nowMs: number): { result: AuthResultPayload; close: boolean } {
    if (!authRequired) {
      this.isAuthorized = true;
      return {
        result: { status: AuthStatus.OK, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: VirtualAuthSession.SESSION_TTL_S },
        close: false
      };
    }
    if (!this.paired) {
      return {
        result: { status: AuthStatus.UNPAIRED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: false
      };
    }
    if (nowMs < this.backoffUntilMs) {
      return {
        result: { status: AuthStatus.RATE_LIMITED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: false
      };
    }
    const ch = this.activeChallenge;
    if (ch === null || nowMs - this.issuedAtMs >= VirtualAuthSession.HANDSHAKE_TIMEOUT_MS) {
      this.activeChallenge = null;
      return {
        result: { status: AuthStatus.EXPIRED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: true
      };
    }
    if (this.seenNonces.includes(payload.clientNonce)) {
      this.recordFailure(nowMs);
      const status = this.failed >= VirtualAuthSession.MAX_FAILED ? AuthStatus.RATE_LIMITED : AuthStatus.REPLAYED_NONCE;
      return {
        result: { status, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: false
      };
    }
    if (verifyHandshake(this.ownerSecret, ch, payload)) {
      this.seenNonces.push(payload.clientNonce);
      if (this.seenNonces.length > PROTO.AUTH_NONCE_WINDOW) this.seenNonces.shift();
      this.isAuthorized = true;
      this.activeChallenge = null;
      this.failed = 0;
      this.backoffUntilMs = 0;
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
    this.recordFailure(nowMs);
    if (this.failed >= VirtualAuthSession.MAX_FAILED) {
      this.activeChallenge = null;
      return {
        result: { status: AuthStatus.RATE_LIMITED, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
        close: false
      };
    }
    return {
      result: { status: AuthStatus.INVALID_SIG, protocolVersion: PROTO.VERSION, reserved: 0, sessionTtlS: 0 },
      close: false
    };
  }

  private recordFailure(nowMs: number): void {
    if (this.failed < 255) this.failed++;
    if (this.failed >= VirtualAuthSession.MAX_FAILED) {
      const shift = Math.min(5, this.failed - VirtualAuthSession.MAX_FAILED);
      this.backoffUntilMs = nowMs + (1 << shift) * 1000;
    }
  }
}