import * as THREE from '../vendor/three.module.js';
import { clamp, lerp, smoothstep } from './util.js';

export function createPlayer() {
  const root = new THREE.Group();
  const body = new THREE.Group();
  root.add(body);

  const jacket = new THREE.MeshStandardMaterial({ color: 0x2f3b45, roughness: 0.85 });
  const pants = new THREE.MeshStandardMaterial({ color: 0x27272b, roughness: 0.9 });
  const skin = new THREE.MeshStandardMaterial({ color: 0xb98a6a, roughness: 0.8 });
  const boot = new THREE.MeshStandardMaterial({ color: 0x1b1815, roughness: 0.7 });
  const pack = new THREE.MeshStandardMaterial({ color: 0x4a4436, roughness: 0.95 });
  const hat = new THREE.MeshStandardMaterial({ color: 0x3d3a30, roughness: 0.9 });

  function box(w, h, d, mat, x, y, z) {
    const m = new THREE.Mesh(new THREE.BoxGeometry(w, h, d), mat);
    m.position.set(x, y, z);
    m.castShadow = true;
    return m;
  }

  const hips = new THREE.Group(); hips.position.y = 0.94; body.add(hips);
  const torso = new THREE.Group(); hips.add(torso);
  torso.add(box(0.46, 0.56, 0.26, jacket, 0, 0.30, 0));
  torso.add(box(0.34, 0.42, 0.16, pack, 0, 0.32, -0.20));
  torso.add(box(0.18, 0.18, 0.18, skin, 0, 0.70, 0));
  const cap = box(0.24, 0.10, 0.24, hat, 0, 0.82, 0); torso.add(cap);
  torso.add(box(0.26, 0.04, 0.34, hat, 0, 0.79, 0.06));

  const armL = new THREE.Group(), armR = new THREE.Group();
  armL.position.set(-0.31, 0.52, 0); armR.position.set(0.31, 0.52, 0);
  torso.add(armL, armR);
  armL.add(box(0.14, 0.36, 0.15, jacket, 0, -0.18, 0));
  armL.add(box(0.12, 0.32, 0.13, jacket, 0, -0.48, 0));
  armL.add(box(0.11, 0.13, 0.12, skin, 0, -0.70, 0));
  armR.add(box(0.14, 0.36, 0.15, jacket, 0, -0.18, 0));
  armR.add(box(0.12, 0.32, 0.13, jacket, 0, -0.48, 0));
  armR.add(box(0.11, 0.13, 0.12, skin, 0, -0.70, 0));

  const legL = new THREE.Group(), legR = new THREE.Group();
  legL.position.set(-0.12, 0, 0); legR.position.set(0.12, 0, 0);
  hips.add(legL, legR);
  legL.add(box(0.18, 0.48, 0.20, pants, 0, -0.24, 0));
  legL.add(box(0.16, 0.44, 0.18, pants, 0, -0.68, 0));
  legL.add(box(0.18, 0.16, 0.30, boot, 0, -0.86, 0.05));
  legR.add(box(0.18, 0.48, 0.20, pants, 0, -0.24, 0));
  legR.add(box(0.16, 0.44, 0.18, pants, 0, -0.68, 0));
  legR.add(box(0.18, 0.16, 0.30, boot, 0, -0.86, 0.05));

  let phase = 0;
  return {
    root, body,
    update(sample, dt, time) {
      const p = sample.player;
      root.position.set(p.x, p.y, p.z);
      root.rotation.set(0, p.heading, 0);

      const mode = p.mode;
      const moving = mode === 'walk' || mode === 'sprint' || mode === 'sneak';
      const speed = mode === 'walk' ? 4.3 : mode === 'sprint' ? 5.6 : mode === 'sneak' ? 1.3 : 0;
      phase += dt * (moving ? speed * 1.55 : 0);

      // базовая поза
      body.position.set(0, 0, 0);
      body.rotation.set(0, 0, 0);
      hips.position.y = 0.94;
      hips.rotation.set(0, 0, 0);
      torso.rotation.set(0, 0, 0);
      armL.rotation.set(0, 0, 0); armR.rotation.set(0, 0, 0);
      legL.rotation.set(0, 0, 0); legR.rotation.set(0, 0, 0);

      if (mode === 'idle') {
        const b = Math.sin(time * 1.7);
        torso.rotation.x = 0.03 + b * 0.015;
        armL.rotation.x = 0.05 + b * 0.03; armR.rotation.x = -0.05 - b * 0.03;
        legL.rotation.x = 0.02; legR.rotation.x = -0.02;
        hips.position.y = 0.94 + b * 0.008;
      } else if (mode === 'walk') {
        const sw = Math.sin(phase), cw = Math.cos(phase);
        const amp = 0.55;
        legL.rotation.x = sw * amp; legR.rotation.x = -sw * amp;
        legL.rotation.x += Math.max(0, -sw) * 0 ? 0 : 0;
        armL.rotation.x = -sw * amp * 0.8; armR.rotation.x = sw * amp * 0.8;
        torso.rotation.x = 0.07;
        torso.rotation.y = sw * 0.09;
        hips.position.y = 0.94 + Math.abs(cw) * 0.035;
        body.rotation.z = sw * 0.02;
      } else if (mode === 'sprint') {
        const sw = Math.sin(phase), cw = Math.cos(phase);
        const amp = 0.92;
        legL.rotation.x = sw * amp - 0.12; legR.rotation.x = -sw * amp - 0.12;
        armL.rotation.x = -sw * amp * 0.95; armR.rotation.x = sw * amp * 0.95;
        armL.rotation.z = 0.08; armR.rotation.z = -0.08;
        torso.rotation.x = 0.24;
        torso.rotation.y = sw * 0.13;
        hips.position.y = 0.92 + Math.abs(cw) * 0.055;
        body.rotation.x = 0.05;
      } else if (mode === 'sneak') {
        const sw = Math.sin(phase * 0.9), cw = Math.cos(phase * 0.9);
        hips.position.y = 0.66 + Math.abs(cw) * 0.015;
        torso.rotation.x = 0.42;
        torso.rotation.y = sw * 0.08;
        legL.rotation.x = sw * 0.42; legR.rotation.x = -sw * 0.42;
        armL.rotation.x = -0.5 - sw * 0.12; armR.rotation.x = -0.5 + sw * 0.12;
        armL.rotation.z = -0.18; legL.rotation.z = 0.06; legR.rotation.z = -0.06;
      } else if (mode === 'air') {
        const a = clamp(p.airT / 0.85, 0, 1);
        body.rotation.x = -a * Math.PI * 2 * 0.78;
        body.rotation.z = Math.sin(a * 9) * 0.25;
        armL.rotation.x = -1.4 - Math.sin(a * 13) * 0.7;
        armR.rotation.x = -1.2 + Math.sin(a * 11) * 0.9;
        armL.rotation.z = -0.9; armR.rotation.z = 0.9;
        legL.rotation.x = 0.45 + Math.sin(a * 15) * 0.6;
        legR.rotation.x = -0.3 - Math.sin(a * 12) * 0.7;
        hips.position.y = 1.02;
        torso.rotation.x = 0.12;
      } else if (mode === 'down') {
        const k = smoothstep(0, 0.16, p.downT);
        const rise = smoothstep(0.4, 0.5, p.downT);
        body.rotation.x = -Math.PI / 2 * k * (1 - rise);
        body.position.y = 0.16 * k * (1 - rise);
        body.position.z = 0.15 * k * (1 - rise);
        armL.rotation.z = -0.6; armR.rotation.z = 0.6;
        armL.rotation.x = -0.4; armR.rotation.x = -0.2;
        legL.rotation.x = 0.1; legR.rotation.x = -0.12;
        hips.position.y = 0.94;
      }
    }
  };
}
