/**
 * 100% Procedural PBR CanvasTextures matching the 7 real-world prototype photos.
 * Zero external image/HDR URLs. Color maps use SRGBColorSpace; bump/data maps stay linear.
 */
import * as THREE from 'three';

/** Subtle 3D-printed FDM horizontal layer-line bump texture for black gantry plastic. */
export function createFdmBumpTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 256;
  const ctx = c.getContext('2d')!;
  for (let y = 0; y < c.height; y++) {
    const band = Math.sin((y / c.height) * Math.PI * 2 * 48) * 0.5 + 0.5;
    const shade = Math.round(112 + band * 34);
    ctx.fillStyle = `rgb(${shade},${shade},${shade})`;
    ctx.fillRect(0, y, c.width, 1);
  }
  const tex = new THREE.CanvasTexture(c);
  tex.wrapS = THREE.RepeatWrapping;
  tex.wrapT = THREE.RepeatWrapping;
  tex.repeat.set(3, 3);
  return tex;
}

/** Raw warm-tan MDF fiber texture matching the structural baseplate in photos 4-7. */
export function createMdfTextures(): { map: THREE.CanvasTexture; bump: THREE.CanvasTexture } {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 512;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#ad8c6b';
  ctx.fillRect(0, 0, c.width, c.height);

  // Deterministic pseudo-random MDF speckles & warm compressed fiber flecks
  let seed = 1337;
  const rand = () => {
    seed = (seed * 16807) % 2147483647;
    return (seed - 1) / 2147483646;
  };
  for (let i = 0; i < 6500; i++) {
    const x = rand() * c.width;
    const y = rand() * c.height;
    const w = 1 + rand() * 5;
    const h = 1 + rand() * 2;
    const delta = Math.round((rand() - 0.5) * 32);
    ctx.fillStyle = `rgb(${170 + delta},${136 + delta},${102 + delta})`;
    ctx.globalAlpha = 0.25 + rand() * 0.35;
    ctx.fillRect(x, y, w, h);
  }
  ctx.globalAlpha = 1;

  const map = new THREE.CanvasTexture(c);
  map.colorSpace = THREE.SRGBColorSpace;
  map.wrapS = THREE.RepeatWrapping;
  map.wrapT = THREE.RepeatWrapping;
  map.repeat.set(2, 2);

  const b = document.createElement('canvas');
  b.width = 256;
  b.height = 256;
  const bctx = b.getContext('2d')!;
  bctx.fillStyle = '#808080';
  bctx.fillRect(0, 0, 256, 256);
  for (let i = 0; i < 2400; i++) {
    const v = 105 + Math.round(rand() * 46);
    bctx.fillStyle = `rgb(${v},${v},${v})`;
    bctx.fillRect(rand() * 256, rand() * 256, 2, 1);
  }
  const bump = new THREE.CanvasTexture(b);
  bump.wrapS = THREE.RepeatWrapping;
  bump.wrapT = THREE.RepeatWrapping;
  bump.repeat.set(3, 3);
  return { map, bump };
}

/** Cream painted mounting board with faint pencil registration grid (photos 4, 5 & 7). */
export function createCreamBoardTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 1024;
  c.height = 1024;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#edeae2';
  ctx.fillRect(0, 0, c.width, c.height);

  // Subtle paper/paint micro-texture
  ctx.fillStyle = 'rgba(130, 120, 105, 0.03)';
  for (let i = 0; i < 4000; i++) {
    const x = (i * 197) % 1024;
    const y = (i * 353) % 1024;
    ctx.fillRect(x, y, 2, 2);
  }

  // Faint blue/pencil alignment marks seen on the prototype's white mounting board
  ctx.strokeStyle = 'rgba(84, 104, 134, 0.24)';
  ctx.lineWidth = 2;
  const marksX = [160, 420, 720, 860];
  const marksY = [140, 390, 620, 860];
  for (const mx of marksX) {
    ctx.beginPath();
    ctx.moveTo(mx, 0);
    ctx.lineTo(mx, 1024);
    ctx.stroke();
  }
  for (const my of marksY) {
    ctx.beginPath();
    ctx.moveTo(0, my);
    ctx.lineTo(1024, my);
    ctx.stroke();
  }

  // Faint screw mark dots
  ctx.fillStyle = 'rgba(62, 76, 128, 0.45)';
  const dots = [[770, 560], [770, 680], [835, 560], [835, 680], [760, 780]];
  for (const [dx, dy] of dots) {
    ctx.beginPath();
    ctx.arc(dx, dy, 4, 0, Math.PI * 2);
    ctx.fill();
  }

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** Authentic 28BYJ-48 stamped top label matching photos 4, 5 & 7. */
export function createStepperTopLabelTexture(serial: string): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 512;
  const ctx = c.getContext('2d')!;

  // Brushed aluminum radial sheen
  const grad = ctx.createRadialGradient(256, 256, 18, 256, 256, 256);
  grad.addColorStop(0, '#dcdfe4');
  grad.addColorStop(0.65, '#c6cbd2');
  grad.addColorStop(1, '#9fa6af');
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 512, 512);

  // Subtle concentric lathe rings
  ctx.strokeStyle = 'rgba(255,255,255,0.16)';
  ctx.lineWidth = 1;
  for (let r = 24; r < 252; r += 8) {
    ctx.beginPath();
    ctx.arc(256, 256, r, 0, Math.PI * 2);
    ctx.stroke();
  }

  // Inner stamped oval badge ("ROHS")
  ctx.strokeStyle = '#334155';
  ctx.lineWidth = 4;
  ctx.beginPath();
  ctx.ellipse(256, 148, 38, 18, 0, 0, Math.PI * 2);
  ctx.stroke();
  ctx.fillStyle = '#334155';
  ctx.font = 'bold 18px sans-serif';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText('ROHS', 256, 149);

  // Stamped motor specs
  ctx.fillStyle = '#475569';
  ctx.font = 'bold 34px sans-serif';
  ctx.fillText('STEP MOTOR', 256, 224);
  ctx.fillStyle = '#1e293b';
  ctx.font = 'bold 38px ui-monospace, Menlo, monospace';
  ctx.fillText('28BYJ-48', 256, 272);
  ctx.fillStyle = '#334155';
  ctx.font = 'bold 28px sans-serif';
  ctx.fillText('5V DC', 256, 318);
  ctx.fillStyle = '#a24c48';
  ctx.font = 'bold 26px ui-monospace, Menlo, monospace';
  ctx.fillText(serial, 256, 366);

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** Green ULN2003 Darlington driver PCB silkscreen matching photos 4, 6 & 7. */
export function createUln2003PcbTexture(axisLabel: string): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 480;
  const ctx = c.getContext('2d')!;

  ctx.fillStyle = '#1e6e3e';
  ctx.fillRect(0, 0, c.width, c.height);

  // Copper trace sheen
  ctx.strokeStyle = '#2c8a52';
  ctx.lineWidth = 6;
  for (let i = 0; i < 4; i++) {
    const x = 140 + i * 56;
    ctx.beginPath();
    ctx.moveTo(x, 60);
    ctx.lineTo(x, 380);
    ctx.stroke();
  }

  ctx.strokeStyle = 'rgba(240, 248, 240, 0.7)';
  ctx.lineWidth = 4;
  ctx.strokeRect(18, 18, c.width - 36, c.height - 36);

  // Axis tag & LED labels A B C D
  ctx.fillStyle = '#f8fafc';
  ctx.font = 'bold 28px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.fillText(`ULN2003 · ${axisLabel}`, 256, 48);

  const ledLabels = ['A', 'B', 'C', 'D'];
  ctx.font = 'bold 26px ui-monospace, Menlo, monospace';
  ledLabels.forEach((l, idx) => {
    ctx.fillText(l, 150 + idx * 70, 128);
  });

  // Bottom header labels IN1..IN4
  ctx.font = 'bold 22px ui-monospace, Menlo, monospace';
  ['IN1', 'IN2', 'IN3', 'IN4'].forEach((lbl, idx) => {
    ctx.fillText(lbl, 118 + idx * 54, 428);
  });
  ctx.fillText('5-12V', 402, 428);

  // Corner mounting holes
  for (const [hx, hy] of [[34, 34], [c.width - 34, 34], [34, c.height - 34], [c.width - 34, c.height - 34]]) {
    ctx.fillStyle = '#cbd5e1';
    ctx.beginPath();
    ctx.arc(hx, hy, 18, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = '#0f172a';
    ctx.beginPath();
    ctx.arc(hx, hy, 10, 0, Math.PI * 2);
    ctx.fill();
  }

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** White full-size 830-tie-point breadboard top surface matching photos 2, 4, 6 & 7. */
export function createBreadboardTopTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 1024;
  c.height = 384;
  const ctx = c.getContext('2d')!;

  ctx.fillStyle = '#f2f1ed';
  ctx.fillRect(0, 0, c.width, c.height);

  // Subtle top/bottom power rail stripes
  const drawRail = (yBase: number) => {
    ctx.fillStyle = '#dc4c41';
    ctx.fillRect(36, yBase, c.width - 72, 4);
    ctx.fillStyle = '#3371b8';
    ctx.fillRect(36, yBase + 46, c.width - 72, 4);
  };
  drawRail(16);
  drawRail(318);

  // Center DIP ravine groove shading
  const g = ctx.createLinearGradient(0, 174, 0, 210);
  g.addColorStop(0, '#dddcd7');
  g.addColorStop(0.5, '#cfcec8');
  g.addColorStop(1, '#e6e5e0');
  ctx.fillStyle = g;
  ctx.fillRect(0, 174, c.width, 36);

  // Tie-point square pin holes
  ctx.fillStyle = '#1f2328';
  for (let col = 0; col < 63; col++) {
    const x = 36 + col * 15.2;
    // Upper/lower 5-hole terminal strips
    for (let row = 0; row < 5; row++) {
      ctx.fillRect(x, 82 + row * 16.5, 6.5, 6.5);
      ctx.fillRect(x, 224 + row * 16.5, 6.5, 6.5);
    }
    // Power rail groups of 5 holes
    if (col % 6 !== 5 && col < 59) {
      ctx.fillRect(x + 2, 28, 6, 6);
      ctx.fillRect(x + 2, 45, 6, 6);
      ctx.fillRect(x + 2, 330, 6, 6);
      ctx.fillRect(x + 2, 347, 6, 6);
    }
  }

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** ESP32-S3-N16R8 matte black PCB top texture. */
export function createEsp32PcbTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 240;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#181a1e';
  ctx.fillRect(0, 0, c.width, c.height);

  // Gold header pad rows
  for (let i = 0; i < 22; i++) {
    const x = 30 + i * 21;
    ctx.fillStyle = '#d8a85c';
    ctx.beginPath(); ctx.arc(x, 16, 6, 0, Math.PI * 2); ctx.fill();
    ctx.beginPath(); ctx.arc(x, 224, 6, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#090b0e';
    ctx.beginPath(); ctx.arc(x, 16, 3, 0, Math.PI * 2); ctx.fill();
    ctx.beginPath(); ctx.arc(x, 224, 3, 0, Math.PI * 2); ctx.fill();
  }

  ctx.fillStyle = '#cbd5e1';
  ctx.font = 'bold 14px ui-monospace, Menlo, monospace';
  ctx.fillText('RST', 180, 198);
  ctx.fillText('BOOT', 180, 56);
  ctx.fillText('RGB', 110, 82);
  ctx.fillText('COM', 48, 178);
  ctx.fillText('USB', 48, 74);

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** Laser-etched silver RF shield for ESP32-S3-N16R8. */
export function createEsp32ShieldTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 256;
  c.height = 256;
  const ctx = c.getContext('2d')!;
  const grad = ctx.createLinearGradient(0, 0, 256, 256);
  grad.addColorStop(0, '#cfd4da');
  grad.addColorStop(0.5, '#b6bcc4');
  grad.addColorStop(1, '#9aa1aa');
  ctx.fillStyle = grad;
  ctx.fillRect(0, 0, 256, 256);

  ctx.fillStyle = '#3c4149';
  ctx.font = 'bold 20px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.fillText('ESP32-S3', 128, 74);
  ctx.font = 'bold 18px ui-monospace, Menlo, monospace';
  ctx.fillText('N16R8', 128, 102);
  ctx.font = 'bold 24px sans-serif';
  ctx.fillText('CE', 128, 152);

  // Tiny QR-style FCC mark on shield (matches photo 2!)
  ctx.fillStyle = '#2d3238';
  for (let r = 0; r < 6; r++) {
    for (let col = 0; col < 6; col++) {
      if ((r * 7 + col * 3) % 2 === 0) {
        ctx.fillRect(104 + col * 8, 172 + r * 8, 7, 7);
      }
    }
  }

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** HW-504 joystick black PCB silkscreen matching photo 1 & photo 7. */
export function createJoystickPcbTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 256;
  c.height = 200;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#181b20';
  ctx.fillRect(0, 0, c.width, c.height);

  ctx.fillStyle = '#e5e7eb';
  ctx.font = 'bold 16px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'left';
  ['GND', '+5V', 'VRx', 'VRy', 'SW'].forEach((lbl, i) => {
    ctx.fillText(lbl, 16, 40 + i * 32);
  });
  ctx.textAlign = 'right';
  ctx.font = 'bold 15px ui-monospace, Menlo, monospace';
  ctx.fillText('HW-504', 240, 182);

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

/** Tactile keycap texture for 4x4 matrix keypad. */
export function createKeycapTexture(label: string, isDanger: boolean): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 128;
  c.height = 128;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = isDanger ? '#a32828' : label >= 'A' && label <= 'D' ? '#2c3e4c' : '#252930';
  ctx.fillRect(0, 0, 128, 128);

  ctx.strokeStyle = isDanger ? '#f87171' : 'rgba(216, 168, 92, 0.35)';
  ctx.lineWidth = 6;
  ctx.strokeRect(10, 10, 108, 108);

  ctx.fillStyle = '#f8fafc';
  ctx.font = 'bold 62px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.fillText(label, 64, 66);

  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}
