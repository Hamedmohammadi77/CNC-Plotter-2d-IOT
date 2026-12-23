import * as THREE from 'three';
import { DEFAULT_ST7735_CONFIG, type St7735Config, type St7735DisplayState } from './displayTypes';
import { St7735Renderer } from './st7735Renderer';

export interface St7735DisplayHandle {
  group: THREE.Group;
  raycastTarget: THREE.Object3D;
  update(state: St7735DisplayState): boolean;
  dispose(): void;
}

function createTftPcbSilkscreenTexture(): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 620;
  const ctx = c.getContext('2d')!;
  ctx.fillStyle = '#12294a';
  ctx.fillRect(0, 0, c.width, c.height);
  ctx.strokeStyle = 'rgba(40, 82, 138, 0.45)';
  ctx.lineWidth = 3;
  for (let i = 0; i < 8; i++) {
    const px = 116 + i * 40;
    ctx.beginPath(); ctx.moveTo(px, 28); ctx.lineTo(px, 78); ctx.stroke();
  }
  ctx.strokeStyle = 'rgba(235, 240, 245, 0.5)';
  ctx.lineWidth = 2;
  ctx.strokeRect(18, 18, c.width - 36, c.height - 36);
  ctx.fillStyle = '#e5ebf2';
  ctx.font = 'bold 20px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';
  ctx.save(); ctx.translate(34, c.height * 0.5); ctx.rotate(-Math.PI / 2); ctx.fillText('1.8 SPI 128X160', 0, 0); ctx.restore();
  ctx.save(); ctx.translate(c.width - 34, c.height * 0.5); ctx.rotate(Math.PI / 2); ctx.fillText('1.8 TFT MODULE', 0, 0); ctx.restore();
  ctx.font = 'bold 12px ui-monospace, Menlo, monospace';
  ['VCC', 'GND', 'CS', 'RST', 'A0', 'SDA', 'SCK', 'LED'].forEach((lbl, i) => ctx.fillText(lbl, 116 + i * 40, 62));
  for (const [hx, hy] of [[32, 32], [c.width - 32, 32], [32, c.height - 32], [c.width - 32, c.height - 32]]) {
    ctx.fillStyle = '#c89b49'; ctx.beginPath(); ctx.arc(hx, hy, 18, 0, Math.PI * 2); ctx.fill();
    ctx.fillStyle = '#09111c'; ctx.beginPath(); ctx.arc(hx, hy, 10, 0, Math.PI * 2); ctx.fill();
  }
  const tex = new THREE.CanvasTexture(c);
  tex.colorSpace = THREE.SRGBColorSpace;
  return tex;
}

export function createSt7735DisplayMesh(options: {
  position: [number, number, number];
  rotationY?: number;
  tiltBackRad?: number;
  maxAnisotropy?: number;
  config?: St7735Config;
}): St7735DisplayHandle {
  const cfg = options.config ?? DEFAULT_ST7735_CONFIG;
  const renderer = new St7735Renderer(cfg);
  const group = new THREE.Group();
  group.name = 'st7735_display_module';
  group.position.set(options.position[0], options.position[1], options.position[2]);
  if (options.rotationY) group.rotation.y = options.rotationY;

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => { disposables.push(x); return x; };

  const standMat = track(new THREE.MeshStandardMaterial({ color: 0x1e2126, roughness: 0.78, metalness: 0.08 }));
  const foot = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.pcbWidthMm + 6, 3.2, 26)), standMat);
  foot.position.set(0, 1.6, 0); foot.castShadow = true; foot.receiveShadow = true;
  group.add(foot);

  const strutShape = new THREE.Shape();
  strutShape.moveTo(-11, 0); strutShape.lineTo(10, 0); strutShape.lineTo(-4, 24); strutShape.lineTo(-10, 24); strutShape.closePath();
  const strutGeo = track(new THREE.ExtrudeGeometry(strutShape, { depth: 3.2, bevelEnabled: true, bevelThickness: 0.4, bevelSize: 0.4, bevelSegments: 2 }));
  for (const side of [-1, 1]) {
    const strut = new THREE.Mesh(strutGeo, standMat);
    strut.rotation.y = -Math.PI / 2; strut.position.set(side * (cfg.pcbWidthMm * 0.42), 2.8, 0); strut.castShadow = true;
    group.add(strut);
  }

  const pcbPivot = new THREE.Group();
  pcbPivot.position.set(0, 27.5, -2.0);
  pcbPivot.rotation.x = -(options.tiltBackRad ?? 0.42);
  group.add(pcbPivot);

  const pcbTex = track(createTftPcbSilkscreenTexture());
  pcbTex.anisotropy = options.maxAnisotropy ?? 4;
  const pcbFaceMat = track(new THREE.MeshStandardMaterial({ map: pcbTex, color: 0xffffff, roughness: 0.48, metalness: 0.12 }));
  const pcbEdgeMat = track(new THREE.MeshStandardMaterial({ color: 0x0e203a, roughness: 0.65, metalness: 0.08 }));
  const pcbMesh = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.pcbWidthMm, cfg.pcbHeightMm, cfg.pcbThicknessMm)), [pcbEdgeMat, pcbEdgeMat, pcbEdgeMat, pcbEdgeMat, pcbFaceMat, pcbEdgeMat]);
  pcbMesh.castShadow = true; pcbMesh.receiveShadow = true; pcbMesh.userData.partId = 'st7735_display';
  pcbPivot.add(pcbMesh);

  const bezel = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.screenWidthMm + 3.2, cfg.screenHeightMm + 3.6, 2.8)), track(new THREE.MeshStandardMaterial({ color: 0x0d0f13, roughness: 0.58, metalness: 0.12 })));
  bezel.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 1.4); bezel.castShadow = true;
  pcbPivot.add(bezel);

  const screenTex = track(new THREE.CanvasTexture(renderer.canvas));
  screenTex.colorSpace = THREE.SRGBColorSpace;
  screenTex.anisotropy = options.maxAnisotropy ?? 4;
  screenTex.magFilter = THREE.LinearFilter;
  screenTex.minFilter = THREE.LinearMipmapLinearFilter;

  const screenGeo = track(new THREE.PlaneGeometry(cfg.screenWidthMm, cfg.screenHeightMm));
  const screenMesh = new THREE.Mesh(screenGeo, track(new THREE.MeshBasicMaterial({ map: screenTex, toneMapped: false })));
  screenMesh.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 2.95);
  pcbPivot.add(screenMesh);

  const glassMesh = new THREE.Mesh(screenGeo, track(new THREE.MeshPhysicalMaterial({ color: 0xdbeafe, roughness: 0.14, metalness: 0.0, transparent: true, opacity: 0.04, depthWrite: false, clearcoat: 0.35, clearcoatRoughness: 0.18 })));
  glassMesh.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 3.2); glassMesh.renderOrder = 2;
  pcbPivot.add(glassMesh);

  const goldMat = track(new THREE.MeshStandardMaterial({ color: 0xd9a84e, roughness: 0.22, metalness: 0.92 }));
  const plugMat = track(new THREE.MeshStandardMaterial({ color: 0x17191d, roughness: 0.72, metalness: 0.05 }));
  const pinGeo = track(new THREE.CylinderGeometry(0.45, 0.45, 9.0, 8));
  const plugGeo = track(new THREE.BoxGeometry(2.5, 2.5, 9.5));
  const spiColors = [0xe05252, 0xe88d38, 0xe5c840, 0x3db56d, 0x3596d4, 0x6f5ed1, 0xd8a85c, 0x8b95a5];

  for (let i = 0; i < 8; i++) {
    const px = -12.25 + i * 3.5;
    const py = cfg.pcbHeightMm / 2 - 2.6;
    const pin = new THREE.Mesh(pinGeo, goldMat);
    pin.rotation.x = Math.PI / 2; pin.position.set(px, py, 2.0); pcbPivot.add(pin);
    const plug = new THREE.Mesh(plugGeo, plugMat);
    plug.position.set(px, py + 0.5, -5.2); pcbPivot.add(plug);
    const wireMat = track(new THREE.MeshStandardMaterial({ color: spiColors[i], roughness: 0.55, metalness: 0.04 }));
    const curve = new THREE.CatmullRomCurve3([new THREE.Vector3(px, py + 0.5, -9.8), new THREE.Vector3(px * 0.9, py - 4.0, -20), new THREE.Vector3(px * 0.55 + 14, -14, -36), new THREE.Vector3(16 + i * 1.1, -24, -64)]);
    pcbPivot.add(new THREE.Mesh(track(new THREE.TubeGeometry(curve, 16, 0.58, 6, false)), wireMat));
  }

  const sdSlot = new THREE.Mesh(track(new THREE.BoxGeometry(24, 14, 2.4)), track(new THREE.MeshStandardMaterial({ color: 0xbfc6cf, roughness: 0.3, metalness: 0.85 })));
  sdSlot.position.set(0, -10, -cfg.pcbThicknessMm / 2 - 1.2); pcbPivot.add(sdSlot);

  const hitProxy = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.pcbWidthMm + 2, cfg.pcbHeightMm + 2, 12)), track(new THREE.MeshBasicMaterial({ visible: false })));
  hitProxy.position.set(0, 0, 2); hitProxy.userData.partId = 'st7735_display'; hitProxy.userData.interactive = 'tft_next'; hitProxy.layers.enable(1);
  pcbPivot.add(hitProxy);

  const update = (state: St7735DisplayState): boolean => {
    const changed = renderer.render(state);
    if (changed) screenTex.needsUpdate = true;
    return changed;
  };
  const dispose = () => { for (const d of disposables) d.dispose(); };
  return { group, raycastTarget: hitProxy, update, dispose };
}