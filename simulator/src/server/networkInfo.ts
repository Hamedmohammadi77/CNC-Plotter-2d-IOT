import { networkInterfaces } from 'node:os';

export function listLanIpv4s(): string[] {
  const nets = networkInterfaces();
  const ips: string[] = [];
  for (const name of Object.keys(nets)) {
    for (const ni of nets[name] ?? []) {
      if (ni.family === 'IPv4' && !ni.internal && !ni.address.startsWith('169.254.')) {
        ips.push(ni.address);
      }
    }
  }
  const score = (ip: string) => {
    if (ip.startsWith('192.168.56.')) return 0;
    if (ip.startsWith('192.168.137.')) return 4;
    if (ip.startsWith('192.168.')) return 3;
    if (ip.startsWith('10.')) return 2;
    return 1;
  };
  return Array.from(new Set(ips)).sort((a, b) => score(b) - score(a));
}