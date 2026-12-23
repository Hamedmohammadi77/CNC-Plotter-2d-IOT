import { useCallback, useEffect, useRef, useState } from 'react';
import * as THREE from 'three';
import { OrbitControls } from 'three/addons/controls/OrbitControls.js';
import { RoomEnvironment } from 'three/addons/environments/RoomEnvironment.js';
import type { BacklashMarker, MonitorCommand, MonitorSnapshot, StrokeRecord } from '../../types';
import { createSt7735DisplayMesh, ST7735_PAGE_NAMES, type St7735DisplayHandle, type St7735PageId } from './display';
import {
  CAMERA_PRESETS,
  ELECTRONICS_CONFIG,
  KINEMATICS,
  computePenArmKinematics,
  type CameraPresetKey,
} from './geometryConfig';
import {
  createBaseAndPaper,
  createBreadboardWires,
  createEsp32Board,
  createJoystickHw504,
  createKeypad4x4,
  createRackRailGantry,
  createRotaryPenArm,
  createTactileButtons,
  createTwinOverlays,
  createUln2003Board,
  type BaseAndPaperHandle,
  type BreadboardWiresHandle,
  type Esp32BoardHandle,
  type JoystickHw504Handle,
  type Keypad4x4Handle,
  type RackRailGantryHandle,
  type RotaryPenArmHandle,
  type TactileAction,
  type TactileButtonsHandle,
  type TwinOverlaysHandle,
  type Uln2003BoardHandle,
} from './parts';
import './twin3d.css';

export interface Plotter3DCanvasProps {
  snap: MonitorSnapshot;
  strokes: StrokeRecord[];
  backlash: BacklashMarker[];
  isDark: boolean;
  onClear: () => void;
  onCommand?: (cmd: MonitorCommand) => void;
  onManualJog?: (axis: 'X' | 'Y' | 'Z', deltaMm: number) => void;
  onManualJogXY?: (dxMm: number, dyMm: number) => void;
  onPenToggle?: () => void;
  plannedStrokes?: StrokeRecord[];
  showWireLabels?: boolean;
  keypadPulse?: { key: string; seq: number } | null;
  tftPage: St7735PageId;
  onTftPageChange: (p: St7735PageId) => void;
  joyMode: 'JOG' | 'MENU';
  onJoyModeChange: (m: 'JOG' | 'MENU') => void;
  menuCursor: number;
  onMenuCursorChange: (c: number) => void;
  jogStepMm: number;
  onJogStepChange: (s: number) => void;
  pulseSeq: number;
  lastWireDir?: 'TX' | 'RX';
}

interface HoverInfo {
  title: string;
  detail: string;
}

function detectSoftwareGl(): boolean {
  try {
    const probe = document.createElement('canvas');
    const gl = probe.getContext('webgl2') || probe.getContext('webgl');
    if (!gl) return true;
    const ext = gl.getExtension('WEBGL_debug_renderer_info');
    const param = ext ? ext.UNMASKED_RENDERER_WEBGL : gl.RENDERER;
    const gpu = String(gl.getParameter(param) ?? '');
    gl.getExtension('WEBGL_lose_context')?.loseContext();
    return /SwiftShader|llvmpipe|softpipe|Software|Basic Render/i.test(gpu);
  } catch {
    return true;
  }
}

const _camTargetPos = new THREE.Vector3();
const _camTargetLook = new THREE.Vector3();
const _mouseNdc = new THREE.Vector2();
const _raycaster = new THREE.Raycaster();
const _dragPlane = new THREE.Plane(new THREE.Vector3(0, 1, 0), -18);
const _planeHit = new THREE.Vector3();
const EMPTY_STROKES: StrokeRecord[] = [];

export function Plotter3DCanvas({
  snap,
  strokes,
  backlash,
  isDark,
  onClear,
  onCommand,
  onManualJog,
  onManualJogXY,
  onPenToggle,
  plannedStrokes = EMPTY_STROKES,
  showWireLabels = false,
  keypadPulse = null,
  tftPage,
  onTftPageChange,
  joyMode,
  onJoyModeChange,
  menuCursor,
  onMenuCursorChange,
  jogStepMm,
  onJogStepChange,
  pulseSeq,
  lastWireDir,
}: Plotter3DCanvasProps) {
  const hostRef = useRef<HTMLDivElement | null>(null);
  const [showTravel, setShowTravel] = useState(true);
  const [showBacklash, setShowBacklash] = useState(true);
  const [showPlanned, setShowPlanned] = useState(true);
  const [showGrid, setShowGrid] = useState(true);
  const [showCalQr, setShowCalQr] = useState(true);
  const [showElecFlow, setShowElecFlow] = useState(false);
  const [showDataFlow, setShowDataFlow] = useState(false);
  const [showCallouts, setShowCallouts] = useState(showWireLabels);
  const [activePreset, setActivePreset] = useState<CameraPresetKey>('threeQuarter');
  const [hoverInfo, setHoverInfo] = useState<HoverInfo | null>(null);
  const [webglError, setWebglError] = useState<string | null>(null);
  const [controlsOpen, setControlsOpen] = useState(true);

  const stateRef = useRef({
    snap,
    strokes,
    backlash,
    isDark,
    plannedStrokes,
    showTravel,
    showBacklash,
    showPlanned,
    showGrid,
    showCalQr,
    showElecFlow,
    showDataFlow,
    showCallouts,
    tftPage,
    joyMode,
    menuCursor,
    jogStepMm,
    onClear,
    onCommand,
    onManualJog,
    onManualJogXY,
    onPenToggle,
    onTftPageChange,
    onJoyModeChange,
    onMenuCursorChange,
    onJogStepChange,
  });
  stateRef.current = {
    snap,
    strokes,
    backlash,
    isDark,
    plannedStrokes,
    showTravel,
    showBacklash,
    showPlanned,
    showGrid,
    showCalQr,
    showElecFlow,
    showDataFlow,
    showCallouts,
    tftPage,
    joyMode,
    menuCursor,
    jogStepMm,
    onClear,
    onCommand,
    onManualJog,
    onManualJogXY,
    onPenToggle,
    onTftPageChange,
    onJoyModeChange,
    onMenuCursorChange,
    onJogStepChange,
  };

  const requestRenderRef = useRef<(() => void) | null>(null);
  const jumpToPresetRef = useRef<((key: CameraPresetKey) => void) | null>(null);
  const pulseKeyRef = useRef<((label: string) => void) | null>(null);
  const dataOrbRef = useRef<((dir: 'TX' | 'RX') => void) | null>(null);

  const selectPreset = useCallback((key: CameraPresetKey) => {
    setActivePreset(key);
    jumpToPresetRef.current?.(key);
  }, []);

  useEffect(() => {
    const host = hostRef.current;
    if (!host) return;

    const isSoftwareGl = detectSoftwareGl();
    let renderer: THREE.WebGLRenderer;
    try {
      renderer = new THREE.WebGLRenderer({ antialias: !isSoftwareGl, powerPreference: 'high-performance' });
    } catch {
      setWebglError('WebGL is unavailable in this browser. Switch to 2D view above.');
      return;
    }

    renderer.outputColorSpace = THREE.SRGBColorSpace;
    renderer.toneMapping = THREE.ACESFilmicToneMapping;
    renderer.toneMappingExposure = 0.98;
    renderer.setPixelRatio(isSoftwareGl ? 1 : Math.min(window.devicePixelRatio || 1, 2));
    renderer.shadowMap.enabled = !isSoftwareGl;
    renderer.shadowMap.type = THREE.PCFShadowMap;
    renderer.domElement.setAttribute('data-testid', 'plotter-3d-canvas');
    renderer.domElement.setAttribute('aria-label', 'Interactive 3D CNC pen plotter twin');
    host.appendChild(renderer.domElement);

    const onContextLost = (e: Event) => { e.preventDefault(); setWebglError('WebGL rendering context was lost.'); };
    const onContextRestored = () => { setWebglError(null); requestRender(); };
    renderer.domElement.addEventListener('webglcontextlost', onContextLost);
    renderer.domElement.addEventListener('webglcontextrestored', onContextRestored);

    const maxAniso = isSoftwareGl ? 1 : renderer.capabilities.getMaxAnisotropy();

    const scene = new THREE.Scene();
    const initialBg = stateRef.current.isDark ? 0x0b0f14 : 0xe9e4db;
    scene.background = new THREE.Color(initialBg);
    scene.fog = new THREE.Fog(initialBg, 420, 980);

    const pmrem = new THREE.PMREMGenerator(renderer);
    const roomEnv = pmrem.fromScene(new RoomEnvironment(), 0.04).texture;
    scene.environment = roomEnv;
    pmrem.dispose();

    const camera = new THREE.PerspectiveCamera(36, Math.max(1, host.clientWidth) / Math.max(1, host.clientHeight), 1, 2200);
    const initialPreset = CAMERA_PRESETS.threeQuarter;
    camera.position.set(...initialPreset.position);

    const controls = new OrbitControls(camera, renderer.domElement);
    controls.enableDamping = !isSoftwareGl;
    controls.dampingFactor = 0.08;
    controls.minDistance = 48;
    controls.maxDistance = 620;
    controls.maxPolarAngle = Math.PI / 2 - 0.06;
    controls.target.set(...initialPreset.target);
    controls.update();

    const hemiLight = new THREE.HemisphereLight(0xdce8f8, 0x3b3026, stateRef.current.isDark ? 0.68 : 0.95);
    scene.add(hemiLight);

    const keyLight = new THREE.DirectionalLight(0xfff1dc, stateRef.current.isDark ? 1.75 : 1.55);
    keyLight.position.set(160, 290, 210);
    keyLight.castShadow = !isSoftwareGl;
    keyLight.shadow.mapSize.set(1024, 1024);
    keyLight.shadow.camera.near = 60;
    keyLight.shadow.camera.far = 700;
    keyLight.shadow.camera.left = -190;
    keyLight.shadow.camera.right = 210;
    keyLight.shadow.camera.top = 190;
    keyLight.shadow.camera.bottom = -190;
    keyLight.shadow.bias = -0.0005;
    keyLight.shadow.normalBias = 0.04;
    keyLight.target.position.set(74, 0, -10);
    scene.add(keyLight.target, keyLight);

    const rimLight = new THREE.DirectionalLight(0x9ac4df, stateRef.current.isDark ? 0.85 : 0.55);
    rimLight.position.set(-180, 140, -220);
    scene.add(rimLight);

    const deskGeo = new THREE.PlaneGeometry(1800, 1800);
    const deskMat = new THREE.MeshStandardMaterial({ color: stateRef.current.isDark ? 0x10151c : 0xdcd6cb, roughness: 0.92, metalness: 0.04 });
    const deskMesh = new THREE.Mesh(deskGeo, deskMat);
    deskMesh.rotation.x = -Math.PI / 2;
    deskMesh.position.set(74, -11.95, 0);
    deskMesh.receiveShadow = true;
    scene.add(deskMesh);

    const shadowCanvas = document.createElement('canvas');
    shadowCanvas.width = 256; shadowCanvas.height = 256;
    const sctx = shadowCanvas.getContext('2d')!;
    const sgrad = sctx.createRadialGradient(128, 128, 22, 128, 128, 124);
    sgrad.addColorStop(0, 'rgba(0,0,0,0.48)'); sgrad.addColorStop(0.68, 'rgba(0,0,0,0.18)'); sgrad.addColorStop(1, 'rgba(0,0,0,0.0)');
    sctx.fillStyle = sgrad; sctx.fillRect(0, 0, 256, 256);
    const shadowTex = new THREE.CanvasTexture(shadowCanvas);
    const contactShadow = new THREE.Mesh(
      new THREE.PlaneGeometry(340, 355),
      new THREE.MeshBasicMaterial({ map: shadowTex, transparent: true, opacity: 0.72, depthWrite: false })
    );
    contactShadow.rotation.x = -Math.PI / 2;
    contactShadow.position.set(82, -11.8, -6);
    scene.add(contactShadow);

    const baseAndPaper: BaseAndPaperHandle = createBaseAndPaper(maxAniso);
    scene.add(baseAndPaper.group);

    const gantry: RackRailGantryHandle = createRackRailGantry(maxAniso);
    scene.add(gantry.group);

    const penArm: RotaryPenArmHandle = createRotaryPenArm();
    gantry.xCarriageMount.add(penArm.group);

    const uCfg = ELECTRONICS_CONFIG.ulnBoards;
    const ulnZ: Uln2003BoardHandle = createUln2003Board({ axisLabel: 'Z', position: [uCfg.z.x, ELECTRONICS_CONFIG.deckTopY, uCfg.z.z], maxAnisotropy: maxAniso });
    const ulnY: Uln2003BoardHandle = createUln2003Board({ axisLabel: 'Y', position: [uCfg.y.x, ELECTRONICS_CONFIG.deckTopY, uCfg.y.z], maxAnisotropy: maxAniso });
    const ulnX: Uln2003BoardHandle = createUln2003Board({ axisLabel: 'X', position: [uCfg.x.x, ELECTRONICS_CONFIG.deckTopY, uCfg.x.z], maxAnisotropy: maxAniso });
    scene.add(ulnZ.group, ulnY.group, ulnX.group);

    const esp32: Esp32BoardHandle = createEsp32Board(maxAniso);
    scene.add(esp32.group);

    const breadboardWires: BreadboardWiresHandle = createBreadboardWires({
      maxAnisotropy: maxAniso,
      ulnSockets: {
        x: ulnX.socketLocal.clone().add(ulnX.group.position),
        y: ulnY.socketLocal.clone().add(ulnY.group.position),
        z: ulnZ.socketLocal.clone().add(ulnZ.group.position),
      },
      ulnHeaders: {
        x: ulnX.headerLocal.clone().add(ulnX.group.position),
        y: ulnY.headerLocal.clone().add(ulnY.group.position),
        z: ulnZ.headerLocal.clone().add(ulnZ.group.position),
      },
    });
    scene.add(breadboardWires.group);

    const joystick: JoystickHw504Handle = createJoystickHw504(maxAniso);
    scene.add(joystick.group);

    const keypad: Keypad4x4Handle = createKeypad4x4(maxAniso);
    scene.add(keypad.group);

    const tactileButtons: TactileButtonsHandle = createTactileButtons();
    scene.add(tactileButtons.group);

    const overlays: TwinOverlaysHandle = createTwinOverlays(isSoftwareGl);
    scene.add(overlays.group);

    const tftCfg = ELECTRONICS_CONFIG.tft;
    const tftDisplay: St7735DisplayHandle = createSt7735DisplayMesh({
      position: [tftCfg.centerX, tftCfg.baseY, tftCfg.centerZ],
      rotationY: tftCfg.rotY,
      tiltBackRad: tftCfg.tiltBackRad,
      maxAnisotropy: maxAniso,
    });
    scene.add(tftDisplay.group);

    const interactables: THREE.Object3D[] = [
      joystick.capHitTarget,
      ...keypad.keyMeshes,
      ...tactileButtons.hitMeshes,
      tftDisplay.raycastTarget,
    ];
    const hoverTargets: THREE.Object3D[] = [...interactables];
    scene.traverse((obj) => {
      if ((obj as THREE.Mesh).isMesh && obj.userData.partId && !hoverTargets.includes(obj)) {
        hoverTargets.push(obj);
      }
    });

    const describePart = (partId: string): HoverInfo => {
      const s = stateRef.current.snap;
      switch (partId) {
        case 'stepper_x':
          return { title: '28BYJ-48 X-Axis Stepper', detail: `Cmd:${s.xMm.toFixed(2)} Phys:${s.physicalXMm.toFixed(2)} mm · BL:${s.backlashCountX}` };
        case 'stepper_y':
          return { title: '28BYJ-48 Y-Axis Stepper', detail: `Cmd:${s.yMm.toFixed(2)} Phys:${s.physicalYMm.toFixed(2)} mm · BL:${s.backlashCountY}` };
        case 'stepper_z':
        case 'pen_arm': {
          const kin = computePenArmKinematics(s.physicalXMm, s.physicalYMm, s.zMm, s.bedMaxYMm);
          return { title: 'Rotary Pivot-Arm Z + SGP-102 (0.7 mm)', detail: `Z:${s.zMm.toFixed(2)} mm · Tilt:${((kin.tiltBelowHorizontalRad * 180) / Math.PI).toFixed(1)} deg · ${s.penDown ? 'PEN DOWN' : 'PEN UP'}` };
        }
        case 'uln2003_x':
          return { title: 'ULN2003 Driver (X)', detail: `Coil ${s.coilMask & 1 ? 'ENERGIZED' : 'IDLE'} · Phase 0x${(s.debugTelem.coilPhaseXy & 0x0f).toString(16).toUpperCase()}` };
        case 'uln2003_y':
          return { title: 'ULN2003 Driver (Y)', detail: `Coil ${s.coilMask & 2 ? 'ENERGIZED' : 'IDLE'} · Phase 0x${((s.debugTelem.coilPhaseXy >> 4) & 0x0f).toString(16).toUpperCase()}` };
        case 'uln2003_z':
          return { title: 'ULN2003 Driver (Z)', detail: `Coil ${s.coilMask & 4 ? 'ENERGIZED' : 'IDLE'} · Phase 0x${(s.debugTelem.coilPhaseZ & 0x0f).toString(16).toUpperCase()}` };
        case 'esp32_s3':
        case 'gpio38_led':
          return { title: 'ESP32-S3-N16R8 + GPIO38 RGB LED', detail: `${s.stateName} · ${s.paired ? 'TOFU Paired' : 'Unpaired'} · BUF ${32 - s.freeSlots}/32` };
        case 'st7735_display':
          return { title: 'ST7735 TFT (Simulated / Future HW Plan)', detail: `Page ${stateRef.current.tftPage + 1}/6 (${ST7735_PAGE_NAMES[stateRef.current.tftPage]}) · Click to cycle` };
        case 'joystick_hw504':
          return { title: 'HW-504 Joystick (Simulated / Future HW Plan)', detail: `Mode: ${stateRef.current.joyMode} · Drag to move, click SW (long-press >=600ms switches mode)` };
        case 'joy_mode_btn':
          return { title: 'MODE Toggle (Simulated / Future HW Plan)', detail: `Click to toggle JOG <-> MENU (now ${stateRef.current.joyMode})` };
        case 'tactile_buttons':
          return { title: '4 Tactile Buttons (Simulated / Future HW Plan)', detail: 'Red: E-STOP · Amber: Pause/Resume · Brass: Home · Teal: Pen' };
        case 'keypad_4x4':
          return { title: '4x4 Keypad (Simulated / Future HW Plan)', detail: 'A/B/C/D jog · 1/4 pen · 2 home · # E-STOP' };
        case 'cal_qr':
          return { title: 'Calibration Marker (CAL|120x120)', detail: 'Fixed outside [0..100, 0..100] drawable bed for phone CameraX' };
        case 'breadboard':
          return { title: '830-Tie-Point Breadboard', detail: 'Power rails & signal bus distribution' };
        default:
          return { title: 'CNC Plotter Bed', detail: `${s.bedMaxXMm}x${s.bedMaxYMm} mm drawable sheet` };
      }
    };

    const executeMenuAction = () => {
      const cur = stateRef.current;
      if (cur.tftPage === 1) {
        const idx = cur.menuCursor % 4;
        if (idx === 0) {
          const steps = [0.5, 1, 5];
          const next = steps[(steps.indexOf(cur.jogStepMm) + 1) % steps.length];
          cur.onJogStepChange(next);
        } else if (idx === 1) cur.onPenToggle?.();
        else if (idx === 2) cur.onCommand?.({ cmd: 'pressButton', btn: 'HOME' });
        else cur.onCommand?.({ cmd: 'keypad', key: '*' });
      } else if (cur.tftPage === 2) {
        const f = cur.snap.files[cur.menuCursor % Math.max(1, cur.snap.files.length)];
        if (f) cur.onCommand?.({ cmd: 'runFile', name: f.name });
      } else if (cur.tftPage === 4) {
        const now = performance.now();
        if (now - lastResetConfirmMs <= 3000) {
          lastResetConfirmMs = 0;
          cur.onCommand?.({ cmd: 'resetPairing' });
        } else {
          lastResetConfirmMs = now;
          setHoverInfo({ title: 'Confirm Reset Pairing', detail: 'Click joystick SW again within 3s to clear TOFU owner.' });
        }
      } else {
        cur.onTftPageChange(((cur.tftPage + 1) % 6) as St7735PageId);
      }
    };

    let cameraAnimating = false;
    let lastResetConfirmMs = 0;
    let lastBacklashX = stateRef.current.snap.backlashCountX;
    let lastBacklashY = stateRef.current.snap.backlashCountY;
    let blPulseX = 0;
    let blPulseY = 0;
    let animatedZMm = stateRef.current.snap.zMm;
    let prevThemeDark = stateRef.current.isDark;

    let joyDragging = false;
    let joyOrigin = new THREE.Vector3();
    let joyTiltX = 0;
    let joyTiltY = 0;
    let joyDownScreenX = 0;
    let joyDownScreenY = 0;
    let joyDownTimeMs = 0;
    let joyAccumMs = 0;
    let joyMenuStepCooldownMs = 0;
    let joyMovedDist = 0;

    let frameId = 0;
    let renderBusy = false;
    let renderDirty = false;
    let disposed = false;
    let wasIdle = true;
    let lastTickMs = performance.now();

    const _xMotorWorld = new THREE.Vector3();
    const _yMotorWorld = new THREE.Vector3();
    const _zMotorWorld = new THREE.Vector3();

    function applySceneState(dt: number, nowSec: number): boolean {
      const cur = stateRef.current;
      const s = cur.snap;

      if (cur.isDark !== prevThemeDark) {
        prevThemeDark = cur.isDark;
        const targetBgHex = cur.isDark ? 0x0b0f14 : 0xe9e4db;
        (scene.background as THREE.Color).setHex(targetBgHex);
        (scene.fog as THREE.Fog).color.setHex(targetBgHex);
        deskMat.color.setHex(cur.isDark ? 0x10151c : 0xdcd6cb);
        hemiLight.intensity = cur.isDark ? 0.68 : 0.95;
        keyLight.intensity = cur.isDark ? 1.75 : 1.55;
        rimLight.intensity = cur.isDark ? 0.85 : 0.55;
      }

      if (s.backlashCountX > lastBacklashX) { lastBacklashX = s.backlashCountX; blPulseX = 1.0; }
      else if (s.backlashCountX < lastBacklashX) lastBacklashX = s.backlashCountX;
      if (s.backlashCountY > lastBacklashY) { lastBacklashY = s.backlashCountY; blPulseY = 1.0; }
      else if (s.backlashCountY < lastBacklashY) lastBacklashY = s.backlashCountY;
      blPulseX = Math.max(0, blPulseX - dt * 2.5);
      blPulseY = Math.max(0, blPulseY - dt * 2.5);

      const zDiff = s.zMm - animatedZMm;
      const zMoving = Math.abs(zDiff) > 0.01;
      if (zMoving) {
        const zDt = Math.min(dt, 0.04);
        const maxStep = 13.5 * zDt;
        const eased = zDiff * (1 - Math.exp(-10 * zDt));
        const step = Math.abs(zDiff) > 0.8 ? Math.sign(zDiff) * Math.min(Math.abs(zDiff), Math.max(Math.abs(eased), maxStep * 0.65)) : eased;
        animatedZMm += step;
        if (Math.abs(s.zMm - animatedZMm) <= 0.01) animatedZMm = s.zMm;
      } else {
        animatedZMm = s.zMm;
      }

      const kin = computePenArmKinematics(s.physicalXMm, s.physicalYMm, animatedZMm, s.bedMaxYMm);
      gantry.updatePositions({
        pivotWorldX: kin.pivotWorldX,
        railCenterWorldZ: kin.railCenterWorldZ,
        xMm: s.physicalXMm,
        yMm: s.physicalYMm,
        backlashPulseX: blPulseX,
        backlashPulseY: blPulseY,
      });
      penArm.update({
        tiltBelowHorizontalRad: kin.tiltBelowHorizontalRad,
        pressure: kin.pressure,
        zMm: animatedZMm,
        penDown: animatedZMm <= 0.35,
      });

      gantry.group.updateMatrixWorld(true);
      breadboardWires.updateMotorRibbons({
        yExitWorld: gantry.yMotor.group.localToWorld(gantry.yMotor.wireExitLocal.clone()),
        xExitWorld: gantry.xMotor.group.localToWorld(gantry.xMotor.wireExitLocal.clone()),
        zExitWorld: penArm.zMotor.group.localToWorld(penArm.zMotor.wireExitLocal.clone()),
      });

      gantry.yMotor.group.getWorldPosition(_yMotorWorld);
      gantry.xMotor.group.getWorldPosition(_xMotorWorld);
      penArm.zMotor.group.getWorldPosition(_zMotorWorld);

      ulnX.updatePhaseLeds((s.coilMask & 1) !== 0, Math.round(s.xMm * KINEMATICS.stepsPerMm));
      ulnY.updatePhaseLeds((s.coilMask & 2) !== 0, Math.round(s.yMm * KINEMATICS.stepsPerMm));
      ulnZ.updatePhaseLeds((s.coilMask & 4) !== 0 || zMoving, Math.round(animatedZMm * KINEMATICS.stepsPerMm));

      esp32.updateStatusLed(s.stateCode, s.paired, s.authorized, s.authRequired, nowSec);
      tactileButtons.update(cur.joyMode, dt);
      baseAndPaper.setCalQrVisible(cur.showCalQr);

      const overlayAnim = overlays.update({
        showElec: cur.showElecFlow,
        showData: cur.showDataFlow,
        coilMask: s.coilMask,
        freeSlots: s.freeSlots,
        connected: s.connected,
        stateCode: s.stateCode,
        timeSec: nowSec,
        dt,
        yMotorPos: _yMotorWorld,
        xMotorPos: _xMotorWorld,
        zMotorPos: _zMotorWorld,
        isSoftwareGl,
      });

      tftDisplay.update({
        ip: s.ip,
        port: s.port,
        xMm: s.xMm,
        yMm: s.yMm,
        zMm: s.zMm,
        freeSlots: s.freeSlots,
        stateName: s.stateName,
        stateCode: s.stateCode,
        errorName: s.errorName,
        lastAckSeq: s.lastAckSeq,
        offlineActive: s.offlineActive,
        offlineQueued: s.offlineQueued,
        offlineTotal: s.offlineTotal,
        bootIdHex: s.bootIdHex,
        authRequired: s.authRequired,
        paired: s.paired,
        authorized: s.authorized,
        qrPayload: s.qrPayload,
        qrDataUrl: s.qrDataUrl,
        penDown: s.penDown,
        dryRun: s.dryRun,
        zeroed: s.zeroed,
        page: cur.tftPage,
        joyMode: cur.joyMode,
        menuCursor: cur.menuCursor,
        jogStepMm: cur.jogStepMm,
        files: s.files,
        debugTelem: s.debugTelem,
        calFaults: s.calFaults,
        coilMask: s.coilMask,
        bedMaxXMm: s.bedMaxXMm,
        bedMaxYMm: s.bedMaxYMm,
      });

      baseAndPaper.updateInk({
        strokes: cur.strokes,
        backlash: cur.backlash,
        plannedStrokes: cur.plannedStrokes,
        showTravel: cur.showTravel,
        showBacklash: cur.showBacklash,
        showPlanned: cur.showPlanned,
        showGrid: cur.showGrid,
        isDark: cur.isDark,
        bedMaxXMm: s.bedMaxXMm,
        bedMaxYMm: s.bedMaxYMm,
      });

      keypad.stepAnimations(dt);

      let keepAnimating = zMoving || blPulseX > 0.01 || blPulseY > 0.01 || overlayAnim || (s.authRequired && (!s.paired || !s.authorized));
      if (joyDragging) {
        joystick.setTilt(joyTiltX, joyTiltY, false);
        joyAccumMs += dt * 1000;
        joyMenuStepCooldownMs = Math.max(0, joyMenuStepCooldownMs - dt * 1000);
        if (cur.joyMode === 'JOG') {
          if (joyAccumMs >= 55 && (Math.abs(joyTiltX) > 0.12 || Math.abs(joyTiltY) > 0.12)) {
            joyAccumMs = 0;
            const dx = Math.abs(joyTiltX) > 0.12 ? joyTiltX * cur.jogStepMm * 1.1 : 0;
            const dy = Math.abs(joyTiltY) > 0.12 ? joyTiltY * cur.jogStepMm * 1.1 : 0;
            if (cur.onManualJogXY) cur.onManualJogXY(dx, dy);
            else {
              if (dx !== 0) cur.onManualJog?.('X', dx);
              if (dy !== 0) cur.onManualJog?.('Y', dy);
            }
          }
        } else if (joyMenuStepCooldownMs <= 0) {
          if (Math.abs(joyTiltX) > 0.45) {
            joyMenuStepCooldownMs = 240;
            const nextP = ((cur.tftPage + (joyTiltX > 0 ? 1 : 5)) % 6) as St7735PageId;
            cur.onTftPageChange(nextP);
          } else if (Math.abs(joyTiltY) > 0.45) {
            joyMenuStepCooldownMs = 240;
            const menuLen = cur.tftPage === 1 ? 4 : cur.tftPage === 2 ? Math.max(1, cur.snap.files.length) : 1;
            const delta = joyTiltY < 0 ? 1 : -1;
            cur.onMenuCursorChange((((cur.menuCursor + delta) % menuLen) + menuLen) % menuLen);
          }
        }
        keepAnimating = true;
      } else if (Math.abs(joyTiltX) > 0.01 || Math.abs(joyTiltY) > 0.01) {
        const decay = Math.exp(-12 * dt);
        joyTiltX *= decay; joyTiltY *= decay;
        if (Math.abs(joyTiltX) < 0.01) joyTiltX = 0;
        if (Math.abs(joyTiltY) < 0.01) joyTiltY = 0;
        joystick.setTilt(joyTiltX, joyTiltY, false);
        keepAnimating = true;
      }

      if (cameraAnimating) {
        if (isSoftwareGl) {
          camera.position.copy(_camTargetPos);
          controls.target.copy(_camTargetLook);
          cameraAnimating = false;
        } else {
          const alpha = 1 - Math.exp(-8 * dt);
          camera.position.lerp(_camTargetPos, alpha);
          controls.target.lerp(_camTargetLook, alpha);
          if (camera.position.distanceTo(_camTargetPos) < 0.45 && controls.target.distanceTo(_camTargetLook) < 0.45) {
            camera.position.copy(_camTargetPos);
            controls.target.copy(_camTargetLook);
            cameraAnimating = false;
          } else keepAnimating = true;
        }
      }

      controls.update();
      return keepAnimating;
    }

    function afterDraw(cb: () => void) {
      const gl = renderer.getContext() as WebGL2RenderingContext;
      if (!gl || !gl.fenceSync) { frameId = window.setTimeout(cb, 80); return; }
      const sync = gl.fenceSync(gl.SYNC_GPU_COMMANDS_COMPLETE, 0);
      gl.flush();
      const poll = () => {
        if (disposed) return;
        const st = sync ? gl.getSyncParameter(sync, gl.SYNC_STATUS) : gl.SIGNALED;
        if (st === gl.UNSIGNALED) frameId = window.setTimeout(poll, 5);
        else { if (sync) gl.deleteSync(sync); frameId = window.setTimeout(cb, 65); }
      };
      frameId = window.setTimeout(poll, 5);
    }

    function requestRender() {
      if (disposed) return;
      if (renderBusy) { renderDirty = true; return; }
      renderBusy = true;
      frameId = requestAnimationFrame(() => {
        if (disposed) return;
        const now = performance.now();
        const dt = wasIdle ? 1 / 60 : Math.min(0.05, Math.max(0.004, (now - lastTickMs) / 1000));
        wasIdle = false;
        lastTickMs = now;
        renderDirty = false;
        const keepAnimating = applySceneState(dt, now / 1000);
        renderer.render(scene, camera);
        const done = () => {
          renderBusy = false;
          if (!disposed && (renderDirty || keepAnimating)) requestRender();
          else wasIdle = true;
        };
        if (isSoftwareGl) afterDraw(done); else done();
      });
    }

    requestRenderRef.current = requestRender;
    jumpToPresetRef.current = (key: CameraPresetKey) => {
      const p = CAMERA_PRESETS[key];
      _camTargetPos.set(...p.position);
      _camTargetLook.set(...p.target);
      cameraAnimating = true;
      requestRender();
    };
    pulseKeyRef.current = (label: string) => { keypad.pulseKey(label); requestRender(); };
    dataOrbRef.current = (dir: 'TX' | 'RX') => { overlays.triggerDataPacket(dir); requestRender(); };

    controls.addEventListener('start', () => { cameraAnimating = false; });
    controls.addEventListener('change', () => { requestRender(); });

    const updateNdc = (ev: PointerEvent) => {
      const rect = renderer.domElement.getBoundingClientRect();
      _mouseNdc.x = ((ev.clientX - rect.left) / rect.width) * 2 - 1;
      _mouseNdc.y = -((ev.clientY - rect.top) / rect.height) * 2 + 1;
    };

    let lastHoverCheck = 0;
    const onPointerDown = (ev: PointerEvent) => {
      updateNdc(ev);
      _raycaster.setFromCamera(_mouseNdc, camera);
      const hits = _raycaster.intersectObjects(interactables, false);
      if (hits.length === 0) return;

      const hitObj = hits[0].object;
      if (hitObj.userData.interactive === 'joystick') {
        ev.stopPropagation();
        joyDragging = true;
        joyMovedDist = 0;
        joyDownScreenX = ev.clientX;
        joyDownScreenY = ev.clientY;
        joyDownTimeMs = performance.now();
        controls.enabled = false;
        joystick.group.getWorldPosition(joyOrigin);
        joyOrigin.y += 18;
        _dragPlane.setFromNormalAndCoplanarPoint(new THREE.Vector3(0, 1, 0), joyOrigin);
        renderer.domElement.setPointerCapture(ev.pointerId);
        requestRender();
        return;
      }

      if (hitObj.userData.interactive === 'tft_next') {
        ev.stopPropagation();
        stateRef.current.onTftPageChange(((stateRef.current.tftPage + 1) % 6) as St7735PageId);
        requestRender();
        return;
      }

      const tac = hitObj.userData.tactileAction as TactileAction | undefined;
      if (tac) {
        ev.stopPropagation();
        tactileButtons.pulse(tac);
        if (tac === 'JOY_MODE') {
          stateRef.current.onJoyModeChange(stateRef.current.joyMode === 'JOG' ? 'MENU' : 'JOG');
        } else {
          stateRef.current.onCommand?.({ cmd: 'pressButton', btn: tac });
        }
        requestRender();
        return;
      }

      const kpKey = hitObj.userData.keypadKey as string | undefined;
      if (kpKey) {
        ev.stopPropagation();
        keypad.pulseKey(kpKey);
        stateRef.current.onCommand?.({ cmd: 'keypad', key: kpKey });
        requestRender();
      }
    };

    const onPointerMove = (ev: PointerEvent) => {
      if (joyDragging) {
        joyMovedDist = Math.max(joyMovedDist, Math.hypot(ev.clientX - joyDownScreenX, ev.clientY - joyDownScreenY));
        updateNdc(ev);
        _raycaster.setFromCamera(_mouseNdc, camera);
        if (_raycaster.ray.intersectPlane(_dragPlane, _planeHit)) {
          joyTiltX = Math.max(-1, Math.min(1, (_planeHit.x - joyOrigin.x) / 18));
          joyTiltY = Math.max(-1, Math.min(1, -(_planeHit.z - joyOrigin.z) / 18));
        }
        requestRender();
        return;
      }

      const now = performance.now();
      if (now - lastHoverCheck < 55) return;
      lastHoverCheck = now;
      updateNdc(ev);
      _raycaster.setFromCamera(_mouseNdc, camera);
      const hits = _raycaster.intersectObjects(hoverTargets, false);
      if (hits.length > 0 && hits[0].object.userData.partId) {
        const pid = String(hits[0].object.userData.partId);
        renderer.domElement.style.cursor =
          pid === 'joystick_hw504' || pid === 'keypad_4x4' || pid === 'tactile_buttons' || pid === 'joy_mode_btn' || pid === 'st7735_display'
            ? 'pointer'
            : 'grab';
        setHoverInfo(describePart(pid));
      } else {
        renderer.domElement.style.cursor = 'grab';
        if (!stateRef.current.showCallouts) setHoverInfo(null);
      }
    };

    const onPointerUp = (ev: PointerEvent) => {
      if (!joyDragging) return;
      joyDragging = false;
      controls.enabled = true;
      try { renderer.domElement.releasePointerCapture(ev.pointerId); } catch {}
      const heldMs = performance.now() - joyDownTimeMs;
      if (joyMovedDist < 6) {
        joystick.setTilt(0, 0, true);
        if (heldMs >= 600) {
          stateRef.current.onJoyModeChange(stateRef.current.joyMode === 'JOG' ? 'MENU' : 'JOG');
        } else if (stateRef.current.joyMode === 'MENU') {
          executeMenuAction();
        } else {
          stateRef.current.onPenToggle?.();
        }
      }
      requestRender();
    };

    renderer.domElement.addEventListener('pointerdown', onPointerDown);
    window.addEventListener('pointermove', onPointerMove);
    window.addEventListener('pointerup', onPointerUp);
    window.addEventListener('pointercancel', onPointerUp);

    const resize = () => {
      if (disposed || !host) return;
      const w = Math.max(1, host.clientWidth);
      const h = Math.max(1, host.clientHeight);
      camera.aspect = w / h;
      camera.updateProjectionMatrix();
      renderer.setSize(w, h, false);
      requestRender();
    };
    const ro = new ResizeObserver(resize);
    ro.observe(host);
    resize();

    if (!isSoftwareGl) renderer.compile(scene, camera);
    requestRender();

    return () => {
      disposed = true;
      cancelAnimationFrame(frameId);
      clearTimeout(frameId);
      ro.disconnect();
      renderer.domElement.removeEventListener('webglcontextlost', onContextLost);
      renderer.domElement.removeEventListener('webglcontextrestored', onContextRestored);
      renderer.domElement.removeEventListener('pointerdown', onPointerDown);
      window.removeEventListener('pointermove', onPointerMove);
      window.removeEventListener('pointerup', onPointerUp);
      window.removeEventListener('pointercancel', onPointerUp);
      controls.dispose();
      baseAndPaper.dispose();
      gantry.dispose();
      penArm.dispose();
      ulnX.dispose();
      ulnY.dispose();
      ulnZ.dispose();
      esp32.dispose();
      breadboardWires.dispose();
      joystick.dispose();
      keypad.dispose();
      tactileButtons.dispose();
      overlays.dispose();
      tftDisplay.dispose();
      deskGeo.dispose();
      deskMat.dispose();
      shadowTex.dispose();
      contactShadow.geometry.dispose();
      (contactShadow.material as THREE.Material).dispose();
      roomEnv.dispose();
      renderer.dispose();
      if (renderer.domElement.parentNode === host) host.removeChild(renderer.domElement);
    };
  }, []);

  useEffect(() => {
    requestRenderRef.current?.();
  }, [snap, strokes, backlash, plannedStrokes, isDark, showTravel, showBacklash, showPlanned, showGrid, showCalQr, showElecFlow, showDataFlow, showCallouts, tftPage, joyMode, menuCursor, jogStepMm]);

  useEffect(() => {
    if (keypadPulse?.key) pulseKeyRef.current?.(keypadPulse.key);
  }, [keypadPulse]);

  useEffect(() => {
    if (pulseSeq > 0) dataOrbRef.current?.(lastWireDir ?? 'RX');
  }, [pulseSeq, lastWireDir]);

  const usedSlots = 32 - snap.freeSlots;

  return (
    <div className="twin-shell">
      <div className="twin-viewport">
        <div ref={hostRef} className="twin-canvas-host" />

        {webglError && (
          <div className="twin-webgl-fallback">
            <strong>3D Viewport Unavailable</strong>
            <span>{webglError}</span>
          </div>
        )}

        <div className="twin-hud-top">
          <div className="twin-hud-group" role="group" aria-label="Camera presets">
            {(Object.keys(CAMERA_PRESETS) as CameraPresetKey[]).map((key) => (
              <button key={key} type="button" className={`twin-chip${activePreset === key ? ' active' : ''}`} onClick={() => selectPreset(key)}>
                {CAMERA_PRESETS[key].label}
              </button>
            ))}
          </div>

          <div className="twin-hud-group" role="group" aria-label="Overlay toggles">
            <button type="button" className={`twin-chip${showElecFlow ? ' active' : ''}`} onClick={() => setShowElecFlow((v) => !v)}>Elec Flow</button>
            <button type="button" className={`twin-chip${showDataFlow ? ' active' : ''}`} onClick={() => setShowDataFlow((v) => !v)}>Data Flow</button>
            <button type="button" className={`twin-chip${showCalQr ? ' active' : ''}`} onClick={() => setShowCalQr((v) => !v)}>CAL QRs</button>
            <button type="button" className={`twin-chip${showTravel ? ' active' : ''}`} onClick={() => setShowTravel((v) => !v)}>Travel</button>
            <button type="button" className={`twin-chip${showBacklash ? ' active' : ''}`} onClick={() => setShowBacklash((v) => !v)}>Backlash</button>
            <button type="button" className={`twin-chip${showPlanned ? ' active' : ''}`} onClick={() => setShowPlanned((v) => !v)}>Planned</button>
            <button type="button" className={`twin-chip${showGrid ? ' active' : ''}`} onClick={() => setShowGrid((v) => !v)}>Grid</button>
            <button type="button" className={`twin-chip${showCallouts ? ' active' : ''}`} onClick={() => setShowCallouts((v) => !v)}>Callouts</button>
            <button type="button" className="twin-chip" onClick={onClear}>Clear Paper</button>
          </div>
        </div>

        {(hoverInfo || showCallouts) && (
          <div className="twin-hover-callout" role="status" aria-live="polite">
            <div className="callout-title">{hoverInfo ? hoverInfo.title : 'Live Hardware Summary'}</div>
            <div>
              {hoverInfo
                ? hoverInfo.detail
                : `Cmd (${snap.xMm.toFixed(1)}, ${snap.yMm.toFixed(1)}) Phys (${snap.physicalXMm.toFixed(1)}, ${snap.physicalYMm.toFixed(1)}) Z:${snap.zMm.toFixed(1)} · ${snap.stateName}`}
            </div>
          </div>
        )}
      </div>

      <div className="twin-bottom-dock">
        <div className="twin-status-row">
          <div className="twin-meta-inline">
            <span>X <strong>{snap.xMm.toFixed(2)}</strong></span>
            <span className="twin-meta-sep">·</span>
            <span>Y <strong>{snap.yMm.toFixed(2)}</strong></span>
            <span className="twin-meta-sep">·</span>
            <span>Z <strong>{snap.zMm.toFixed(2)}</strong> mm</span>
            <span className="twin-meta-sep">·</span>
            <span>Phys <strong>({snap.physicalXMm.toFixed(1)}, {snap.physicalYMm.toFixed(1)})</strong></span>
            <span className="twin-meta-sep">·</span>
            <span>State <strong>{snap.stateName}</strong></span>
            <span className="twin-meta-sep">·</span>
            <span>{snap.penDown ? 'PEN DOWN' : 'PEN UP'}{snap.dryRun ? ' (DRY)' : ''}</span>
            <span className="twin-meta-sep">·</span>
            <span>Coils X:{snap.coilMask & 1 ? 'ON' : 'OFF'} Y:{snap.coilMask & 2 ? 'ON' : 'OFF'} Z:{snap.coilMask & 4 ? 'ON' : 'OFF'}</span>
            <span className="twin-meta-sep">·</span>
            <span>BUF {usedSlots}/32</span>
          </div>

          <button type="button" className="btn" style={{ padding: '3px 8px', fontSize: 11 }} onClick={() => setControlsOpen((o) => !o)}>
            {controlsOpen ? 'Hide Hint' : 'Controls'}
          </button>
        </div>

        <div className="buf"><div style={{ width: `${(usedSlots / 32) * 100}%` }} /></div>

        {controlsOpen && (
          <div className="twin-dock-hint">
            Use <strong>CAL QRs</strong> view for handheld phone camera calibration · Toggle <strong>Elec Flow</strong> / <strong>Data Flow</strong> overlays · Future HW: Drag <strong>HW-504</strong> (long-press SW or click blue <strong>MODE</strong> pod for JOG/MENU), click <strong>ST7735</strong> to page, click 4 tactile buttons or 4x4 keypad.
          </div>
        )}
      </div>
    </div>
  );
}