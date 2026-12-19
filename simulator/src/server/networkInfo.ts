import { networkInterfaces } from 'node:os';

export function listLanIpv4s(): string[] {
  const nets = networkInterfaces();
  const ips: string[] = [];
  for (const name of Object.keys(nets)) {
    for (const ni of nets[name] ?? []) {
      if (ni.family === 'IPv4' && !ni.internal) {
        ips.push(ni.address);
      }
    }
  }
  const score = (ip: string) => (ip.startsWith('192.168.') ? 3 : ip.startsWith('10.') ? 2 : 1);
  return ips.sort((a, b) => score(b) - score(a));
}