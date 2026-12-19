import { constantTimeHexSecretEquals } from '../protocol/auth.ts';
import { SystemState } from '../protocol/constants.ts';
import { decodePlt, decodePltHeader, isValidPltFilename } from '../protocol/pltCodec.ts';
import type { PltFile } from '../protocol/types.ts';
import type { HttpResponse } from './types.ts';

export interface StoredPltEntry {
  name: string;
  size: number;
  packets: number;
  bounds_x: number;
  bounds_y: number;
}

interface StoredFile {
  name: string;
  bytes: Uint8Array;
  file: PltFile | null;
}

export class VirtualStorage {
  private files = new Map<string, StoredFile>();
  private capacityBytes: number;

  constructor(capacityBytes = 1_048_576) {
    this.capacityBytes = capacityBytes;
  }

  get usedBytes(): number {
    let sum = 0;
    for (const f of this.files.values()) sum += f.bytes.length;
    return sum;
  }

  get freeBytes(): number {
    return Math.max(0, this.capacityBytes - this.usedBytes);
  }

  entries(): StoredPltEntry[] {
    return Array.from(this.files.values()).map((f) => {
      const h = f.file?.header ?? decodePltHeader(f.bytes)!;
      return {
        name: f.name,
        size: f.bytes.length,
        packets: h.packetCount,
        bounds_x: h.boundsX,
        bounds_y: h.boundsY
      };
    });
  }

  seedFile(name: string, bytes: Uint8Array): void {
    const dec = decodePlt(bytes);
    if (dec.ok && isValidPltFilename(name)) {
      this.files.set(name, { name, bytes: bytes.slice(), file: dec.file });
    }
  }

  isAuthorized(authReq: boolean, header: string | undefined, secret: Uint8Array): boolean {
    if (!authReq) return true;
    return constantTimeHexSecretEquals(header, secret);
  }

  listFiles(authReq: boolean, header: string | undefined, secret: Uint8Array): HttpResponse {
    if (!this.isAuthorized(authReq, header, secret)) return { status: 401, body: '{"error":"unauthorized"}' };
    return { status: 200, body: JSON.stringify(this.entries()) };
  }

  uploadFile(
    name: string | null,
    body: Uint8Array,
    state: number,
    authReq: boolean,
    header: string | undefined,
    secret: Uint8Array,
    strict: boolean
  ): { res: HttpResponse; saved?: Uint8Array } {
    if (!this.isAuthorized(authReq, header, secret)) return { res: { status: 401, body: '{"error":"unauthorized"}' } };
    if (state !== SystemState.IDLE || !name || !isValidPltFilename(name) || body.length < 16) {
      return { res: { status: 400, body: '{"error":"invalid_upload"}' } };
    }
    const existing = this.files.get(name)?.bytes.length ?? 0;
    if (body.length > this.freeBytes + existing) {
      return { res: { status: 400, body: '{"error":"invalid_upload"}' } };
    }
    if (strict) {
      const dec = decodePlt(body);
      if (!dec.ok) return { res: { status: 400, body: '{"error":"invalid_upload"}' } };
      this.files.set(name, { name, bytes: body.slice(), file: dec.file });
    } else {
      const h = decodePltHeader(body);
      if (!h) return { res: { status: 400, body: '{"error":"invalid_upload"}' } };
      const dec = decodePlt(body);
      this.files.set(name, { name, bytes: body.slice(), file: dec.ok ? dec.file : null });
    }
    return { res: { status: 200, body: '{"ok":true}' }, saved: body };
  }

  deleteFile(
    name: string | null,
    state: number,
    authReq: boolean,
    header: string | undefined,
    secret: Uint8Array
  ): { res: HttpResponse; deleted: boolean } {
    if (!this.isAuthorized(authReq, header, secret)) {
      return { res: { status: 401, body: '{"error":"unauthorized"}' }, deleted: false };
    }
    if (!name) return { res: { status: 400, body: '{"error":"missing_name"}' }, deleted: false };
    if (state !== SystemState.IDLE || !isValidPltFilename(name) || !this.files.delete(name)) {
      return { res: { status: 409, body: '{"error":"delete_failed"}' }, deleted: false };
    }
    return { res: { status: 200, body: '{"ok":true}' }, deleted: true };
  }

  loadForRun(
    name: string | null,
    state: number,
    maxX: number,
    maxY: number,
    authReq: boolean,
    header: string | undefined,
    secret: Uint8Array
  ): { ok: true; file: PltFile; res: HttpResponse } | { ok: false; softLimit?: true; res: HttpResponse } {
    if (!this.isAuthorized(authReq, header, secret)) {
      return { ok: false, res: { status: 401, body: '{"error":"unauthorized"}' } };
    }
    if (state !== SystemState.IDLE || !name || !isValidPltFilename(name)) {
      return { ok: false, res: { status: 409, body: '{"error":"start_failed"}' } };
    }
    const stored = this.files.get(name);
    if (!stored) return { ok: false, res: { status: 409, body: '{"error":"start_failed"}' } };
    const dec = stored.file ? { ok: true as const, file: stored.file } : decodePlt(stored.bytes);
    if (!dec.ok) return { ok: false, res: { status: 409, body: '{"error":"start_failed"}' } };
    if (dec.file.header.boundsX > maxX || dec.file.header.boundsY > maxY) {
      return { ok: false, softLimit: true, res: { status: 409, body: '{"error":"start_failed"}' } };
    }
    return { ok: true, file: dec.file, res: { status: 200, body: '{"ok":true}' } };
  }
}