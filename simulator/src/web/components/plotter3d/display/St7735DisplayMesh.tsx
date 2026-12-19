/**
 * Isolated 3D 1.8" ST7735 128x160 SPI TFT Display Module Mesh.
 * Includes blue PCB with white silkscreen, 8 gold header pins, DuPont plugs,
 * dark bezel, live CanvasTexture screen, glossy glass cover, angled 3D-printed stand,
 * and rainbow SPI ribbon wire routing back toward the ESP32-S3.
 */
import * as THREE from 'three';
import { DEFAULT_ST7735_CONFIG, type St7735Config, type St7735DisplayState } from './displayTypes';
import { St7735Renderer } from './st7735Renderer';

export interface St7735DisplayHandle {
  group: THREE.Group;
  raycastTarget: THREE.Object3D;
  update(state: St7735DisplayState): boolean;
  dispose(): void;
}

function createTftPcbSilkscreenTexture(cfg: St7735Config): THREE.CanvasTexture {
  const c = document.createElement('canvas');
  c.width = 512;
  c.height = 620;
  const ctx = c.getContext('2d')!;

  // Classic dark blue ST7735 solder mask matching photos 2, 3 & 7
  ctx.fillStyle = '#12294a';
  ctx.fillRect(0, 0, c.width, c.height);

  // Subtle copper trace relief sheen
  ctx.strokeStyle = 'rgba(40, 82, 138, 0.45)';
  ctx.lineWidth = 3;
  for (let i = 0; i < 8; i++) {
    const px = 116 + i * 40;
    ctx.beginPath();
    ctx.moveTo(px, 28);
    ctx.lineTo(px, 78);
    ctx.stroke();
  }

  // White silkscreen border
  ctx.strokeStyle = 'rgba(235, 240, 245, 0.5)';
  ctx.lineWidth = 2;
  ctx.strokeRect(18, 18, c.width - 36, c.height - 36);

  // Side silkscreen legends (exact labels visible in photo 3!)
  ctx.fillStyle = '#e5ebf2';
  ctx.font = 'bold 20px ui-monospace, Menlo, monospace';
  ctx.textAlign = 'center';
  ctx.textBaseline = 'middle';

  ctx.save();
  ctx.translate(34, c.height * 0.5);
  ctx.rotate(-Math.PI / 2);
  ctx.fillText('1.8 SPI 128X160', 0, 0);
  ctx.restore();

  ctx.save();
  ctx.translate(c.width - 34, c.height * 0.5);
  ctx.rotate(Math.PI / 2);
  ctx.fillText('1.8 TFT MODULE', 0, 0);
  ctx.restore();

  // Top pin header labels
  const labels = ['VCC', 'GND', 'CS', 'RST', 'A0', 'SDA', 'SCK', 'LED'];
  ctx.font = 'bold 12px ui-monospace, Menlo, monospace';
  labels.forEach((lbl, i) => {
    ctx.fillText(lbl, 116 + i * 40, 62);
  });

  // Corner mounting hole copper rings
  const holes = [
    [32, 32],
    [c.width - 32, 32],
    [32, c.height - 32],
    [c.width - 32, c.height - 32],
  ];
  for (const [hx, hy] of holes) {
    ctx.fillStyle = '#c89b49';
    ctx.beginPath();
    ctx.arc(hx, hy, 18, 0, Math.PI * 2);
    ctx.fill();
    ctx.fillStyle = '#09111c';
    ctx.beginPath();
    ctx.arc(hx, hy, 10, 0, Math.PI * 2);
    ctx.fill();
  }

  // Keep cfg referenced for aspect verification
  void cfg;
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
  ribbonTargetWorld?: THREE.Vector3;
}): St7735DisplayHandle {
  const cfg = options.config ?? DEFAULT_ST7735_CONFIG;
  const renderer = new St7735Renderer(cfg);
  const group = new THREE.Group();
  group.name = 'st7735_display_module';
  group.position.set(options.position[0], options.position[1], options.position[2]);
  if (options.rotationY) group.rotation.y = options.rotationY;

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => {
    disposables.push(x);
    return x;
  };

  // --- Stand base (grounded flush at local Y = 0) ---
  const standMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x1e2126,
      roughness: 0.78,
      metalness: 0.08,
    })
  );
  const footGeo = track(new THREE.BoxGeometry(cfg.pcbWidthMm + 6, 3.2, 26));
  const foot = new THREE.Mesh(footGeo, standMat);
  foot.position.set(0, 1.6, 0);
  foot.castShadow = true;
  foot.receiveShadow = true;
  group.add(foot);

  // Side cradle struts holding the tilted blue PCB
  const strutShape = new THREE.Shape();
  strutShape.moveTo(-11, 0);
  strutShape.lineTo(10, 0);
  strutShape.lineTo(-4, 24);
  strutShape.lineTo(-10, 24);
  strutShape.closePath();
  const strutGeo = track(
    new THREE.ExtrudeGeometry(strutShape, { depth: 3.2, bevelEnabled: true, bevelThickness: 0.4, bevelSize: 0.4, bevelSegments: 2 })
  );
  for (const side of [-1, 1]) {
    const strut = new THREE.Mesh(strutGeo, standMat);
    strut.rotation.y = -Math.PI / 2;
    strut.position.set(side * (cfg.pcbWidthMm * 0.42), 2.8, 0);
    strut.castShadow = true;
    group.add(strut);
  }

  // Tilted PCB assembly pivot
  const pcbPivot = new THREE.Group();
  pcbPivot.position.set(0, 27.5, -2.0);
  pcbPivot.rotation.x = -(options.tiltBackRad ?? 0.42);
  group.add(pcbPivot);

  // Blue PCB substrate with silkscreen texture
  const pcbTex = track(createTftPcbSilkscreenTexture(cfg));
  pcbTex.anisotropy = options.maxAnisotropy ?? 4;
  const pcbFaceMat = track(
    new THREE.MeshStandardMaterial({
      map: pcbTex,
      color: 0xffffff,
      roughness: 0.48,
      metalness: 0.12,
    })
  );
  const pcbEdgeMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x0e203a,
      roughness: 0.65,
      metalness: 0.08,
    })
  );
  const pcbGeo = track(new THREE.BoxGeometry(cfg.pcbWidthMm, cfg.pcbHeightMm, cfg.pcbThicknessMm));
  const pcbMesh = new THREE.Mesh(pcbGeo, [
    pcbEdgeMat, pcbEdgeMat, pcbEdgeMat, pcbEdgeMat, pcbFaceMat, pcbEdgeMat,
  ]);
  pcbMesh.castShadow = true;
  pcbMesh.receiveShadow = true;
  pcbMesh.userData.partId = 'st7735_display';
  pcbPivot.add(pcbMesh);

  // Dark matte screen bezel housing
  const bezelMat = track(
    new THREE.MeshStandardMaterial({
      color: 0x0d0f13,
      roughness: 0.58,
      metalness: 0.12,
    })
  );
  const bezelGeo = track(new THREE.BoxGeometry(cfg.screenWidthMm + 3.2, cfg.screenHeightMm + 3.6, 2.8));
  const bezel = new THREE.Mesh(bezelGeo, bezelMat);
  bezel.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 1.4);
  bezel.castShadow = true;
  pcbPivot.add(bezel);

  // Live 128x160 CanvasTexture backlit LCD screen plane (unlit so black stays true black with zero studio glare)
  const screenTex = track(new THREE.CanvasTexture(renderer.canvas));
  screenTex.colorSpace = THREE.SRGBColorSpace;
  screenTex.anisotropy = options.maxAnisotropy ?? 4;
  screenTex.magFilter = THREE.LinearFilter;
  screenTex.minFilter = THREE.LinearMipmapLinearFilter;

  const screenMat = track(
    new THREE.MeshBasicMaterial({
      map: screenTex,
      toneMapped: false,
    })
  );
  const screenGeo = track(new THREE.PlaneGeometry(cfg.screenWidthMm, cfg.screenHeightMm));
  const screenMesh = new THREE.Mesh(screenGeo, screenMat);
  screenMesh.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 2.95);
  pcbPivot.add(screenMesh);

  // Subtle low-glare protective glass cover over the screen
  const glassMat = track(
    new THREE.MeshPhysicalMaterial({
      color: 0xdbeafe,
      roughness: 0.14,
      metalness: 0.0,
      transparent: true,
      opacity: 0.04,
      depthWrite: false,
      clearcoat: 0.35,
      clearcoatRoughness: 0.18,
    })
  );
  const glassMesh = new THREE.Mesh(screenGeo, glassMat);
  glassMesh.position.set(0, -1.8, cfg.pcbThicknessMm / 2 + 3.2);
  glassMesh.renderOrder = 2;
  pcbPivot.add(glassMesh);

  // 8 gold header pins + black DuPont plug housings along top edge (matching photos 2 & 3)
  const goldMat = track(new THREE.MeshStandardMaterial({ color: 0xd9a84e, roughness: 0.22, metalness: 0.92 }));
  const plugMat = track(new THREE.MeshStandardMaterial({ color: 0x17191d, roughness: 0.72, metalness: 0.05 }));
  const pinGeo = track(new THREE.CylinderGeometry(0.45, 0.45, 9.0, 8));
  const plugGeo = track(new THREE.BoxGeometry(2.5, 2.5, 9.5));

  const spiColors = [0xe05252, 0xe88d38, 0xe5c840, 0x3db56d, 0x3596d4, 0x6f5ed1, 0xd8a85c, 0x8b95a5];

  for (let i = 0; i < 8; i++) {
    const px = -12.25 + i * 3.5;
    const py = cfg.pcbHeightMm / 2 - 2.6;
    const pin = new THREE.Mesh(pinGeo, goldMat);
    pin.rotation.x = Math.PI / 2;
    pin.position.set(px, py, 2.0);
    pcbPivot.add(pin);

    const plug = new THREE.Mesh(plugGeo, plugMat);
    plug.position.set(px, py + 0.5, -5.2);
    pcbPivot.add(plug);

    // Rainbow SPI ribbon wires sweeping cleanly backward into rear deck beside keypad
    const wireMat = track(new THREE.MeshStandardMaterial({ color: spiColors[i], roughness: 0.55, metalness: 0.04 }));
    const localStart = new THREE.Vector3(px, py + 0.5, -9.8);
    const curve = new THREE.CatmullRomCurve3([
      localStart,
      new THREE.Vector3(px * 0.9, py - 4.0, -20),
      new THREE.Vector3(px * 0.55 + 14, -14, -36),
      new THREE.Vector3(16 + i * 1.1, -24, -64),
    ]);
    const tubeGeo = track(new THREE.TubeGeometry(curve, 16, 0.58, 6, false));
    const wire = new THREE.Mesh(tubeGeo, wireMat);
    pcbPivot.add(wire);
  }

  // Lower brass SD-card slot edge detail (authentic ST7735 module rear hint)
  const sdSlotGeo = track(new THREE.BoxGeometry(24, 14, 2.4));
  const sdSlotMat = track(new THREE.MeshStandardMaterial({ color: 0xbfc6cf, roughness: 0.3, metalness: 0.85 }));
  const sdSlot = new THREE.Mesh(sdSlotGeo, sdSlotMat);
  sdSlot.position.set(0, -10, -cfg.pcbThicknessMm / 2 - 1.2);
  pcbPivot.add(sdSlot);

  // Invisible raycast proxy covering the front TFT module for hover inspection
  const hitProxy = new THREE.Mesh(
    track(new THREE.BoxGeometry(cfg.pcbWidthMm + 2, cfg.pcbHeightMm + 2, 12)),
    track(new THREE.MeshBasicMaterial({ visible: false }))
  );
  hitProxy.position.set(0, 0, 2);
  hitProxy.userData.partId = 'st7735_display';
  hitProxy.layers.enable(1);
  pcbPivot.add(hitProxy);

  const update = (state: St7735DisplayState): boolean => {
    const changed = renderer.render(state);
    if (changed) {
      screenTex.needsUpdate = true;
    }
    return changed;
  };

  const dispose = () => {
    for (const d of disposables) d.dispose();
  };

  return { group, raycastTarget: hitProxy, update, dispose };
}
