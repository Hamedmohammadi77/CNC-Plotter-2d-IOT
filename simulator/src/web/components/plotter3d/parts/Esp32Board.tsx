import * as THREE from 'three';
import { SystemState } from '../../../../protocol/constants';
import { ELECTRONICS_CONFIG } from '../geometryConfig';
import { createEsp32PcbTexture, createEsp32ShieldTexture } from './textures';

export interface Esp32BoardHandle {
  group: THREE.Group;
  updateStatusLed(stateCode: number, paired: boolean, authorized: boolean, authRequired: boolean, timeSec: number): void;
  dispose(): void;
}

export function createEsp32Board(maxAnisotropy = 4): Esp32BoardHandle {
  const cfg = ELECTRONICS_CONFIG.esp32;
  const group = new THREE.Group();
  group.name = 'esp32_s3_n16r8';
  group.position.set(cfg.centerX, cfg.baseY + 2.5, cfg.centerZ);

  const disposables: { dispose(): void }[] = [];
  const track = <T extends { dispose(): void }>(x: T): T => { disposables.push(x); return x; };

  const pcbTex = track(createEsp32PcbTexture());
  pcbTex.anisotropy = maxAnisotropy;
  const topMat = track(new THREE.MeshStandardMaterial({ map: pcbTex, color: 0xffffff, roughness: 0.45, metalness: 0.1 }));
  const edgeMat = track(new THREE.MeshStandardMaterial({ color: 0x101215, roughness: 0.6, metalness: 0.08 }));
  const pcb = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.widthMm, cfg.pcbThicknessMm, cfg.depthMm)), [edgeMat, edgeMat, topMat, edgeMat, edgeMat, edgeMat]);
  pcb.position.y = cfg.pcbThicknessMm / 2; pcb.castShadow = true; pcb.receiveShadow = true; pcb.userData.partId = 'esp32_s3';
  group.add(pcb);

  const pinMat = track(new THREE.MeshStandardMaterial({ color: 0xd8a85c, roughness: 0.25, metalness: 0.9 }));
  const pinBarGeo = track(new THREE.BoxGeometry(cfg.widthMm - 8, 3.0, 2.2));
  for (const side of [-1, 1]) {
    const row = new THREE.Mesh(pinBarGeo, track(new THREE.MeshStandardMaterial({ color: 0x1a1c20, roughness: 0.7 })));
    row.position.set(0, -1.2, side * (cfg.depthMm / 2 - 2.0)); group.add(row);
    const pins = new THREE.Mesh(track(new THREE.BoxGeometry(cfg.widthMm - 10, 1.5, 0.9)), pinMat);
    pins.position.set(0, -2.1, side * (cfg.depthMm / 2 - 2.0)); group.add(pins);
  }

  const shieldTex = track(createEsp32ShieldTexture());
  shieldTex.anisotropy = maxAnisotropy;
  const shieldTop = track(new THREE.MeshStandardMaterial({ map: shieldTex, color: 0xffffff, roughness: 0.26, metalness: 0.88 }));
  const shieldSide = track(new THREE.MeshStandardMaterial({ color: 0xb0b7c0, roughness: 0.28, metalness: 0.9 }));
  const shield = new THREE.Mesh(track(new THREE.BoxGeometry(19.5, 3.2, 18.0)), [shieldSide, shieldSide, shieldTop, shieldSide, shieldSide, shieldSide]);
  shield.position.set(16.5, cfg.pcbThicknessMm + 1.6, 0); shield.castShadow = true; shield.userData.partId = 'esp32_s3';
  group.add(shield);

  const ant = new THREE.Mesh(track(new THREE.BoxGeometry(6.5, 1.4, 17.5)), edgeMat);
  ant.position.set(29.0, cfg.pcbThicknessMm - 0.1, 0); group.add(ant);

  const usbGeo = track(new THREE.BoxGeometry(7.2, 3.3, 8.8));
  const usbMat = track(new THREE.MeshStandardMaterial({ color: 0xd0d6de, roughness: 0.22, metalness: 0.92 }));
  for (const zOff of [-6.8, 6.8]) {
    const port = new THREE.Mesh(usbGeo, usbMat);
    port.position.set(-cfg.widthMm / 2 + 1.6, cfg.pcbThicknessMm + 1.65, zOff); port.castShadow = true;
    group.add(port);
  }

  const btnBodyMat = track(new THREE.MeshStandardMaterial({ color: 0xc2c8d0, roughness: 0.35, metalness: 0.75 }));
  const btnCapMat = track(new THREE.MeshStandardMaterial({ color: 0x202328, roughness: 0.6 }));
  for (const zOff of [-8.0, 8.0]) {
    const base = new THREE.Mesh(track(new THREE.BoxGeometry(3.8, 1.6, 3.0)), btnBodyMat);
    base.position.set(-5.5, cfg.pcbThicknessMm + 0.8, zOff); group.add(base);
    const cap = new THREE.Mesh(track(new THREE.CylinderGeometry(1.1, 1.1, 1.0, 10)), btnCapMat);
    cap.position.set(-5.5, cfg.pcbThicknessMm + 2.0, zOff); group.add(cap);
  }

  const rgbMat = track(new THREE.MeshStandardMaterial({ color: 0xffffff, emissive: 0x3b82f6, emissiveIntensity: 2.0, roughness: 0.2, metalness: 0.05 }));
  const rgbLed = new THREE.Mesh(track(new THREE.BoxGeometry(3.6, 1.5, 3.6)), rgbMat);
  rgbLed.position.set(-14.5, cfg.pcbThicknessMm + 0.75, -5.0);
  rgbLed.userData.partId = 'gpio38_led';
  group.add(rgbLed);

  const pwrLed = new THREE.Mesh(track(new THREE.BoxGeometry(1.8, 1.0, 1.2)), track(new THREE.MeshStandardMaterial({ color: 0xff4444, emissive: 0xe45850, emissiveIntensity: 1.3 })));
  pwrLed.position.set(-18.5, cfg.pcbThicknessMm + 0.5, 4.5);
  group.add(pwrLed);

  const updateStatusLed = (stateCode: number, paired: boolean, authorized: boolean, authRequired: boolean, timeSec: number) => {
    if (stateCode === SystemState.ESTOP_LATCH || stateCode === SystemState.ERROR) {
      rgbMat.emissive.setHex(0xef4444);
      rgbMat.emissiveIntensity = 2.6;
    } else if (stateCode === SystemState.STREAMING) {
      rgbMat.emissive.setHex(0x4fbfa7);
      rgbMat.emissiveIntensity = 2.2;
    } else if (stateCode === SystemState.HOLD_PAUSED || stateCode === SystemState.CALIBRATING || stateCode === SystemState.HOMING) {
      rgbMat.emissive.setHex(0xf59e0b);
      rgbMat.emissiveIntensity = 2.0;
    } else if (authRequired && (!paired || !authorized)) {
      const blinkOn = Math.floor(timeSec * 2) % 2 === 0;
      rgbMat.emissive.setHex(0x3b82f6);
      rgbMat.emissiveIntensity = blinkOn ? 2.4 : 0.12;
    } else {
      rgbMat.emissive.setHex(0x22c55e);
      rgbMat.emissiveIntensity = 1.9;
    }
  };

  const dispose = () => { for (const d of disposables) d.dispose(); };
  return { group, updateStatusLed, dispose };
}