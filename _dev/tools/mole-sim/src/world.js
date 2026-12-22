import * as THREE from '../vendor/three.module.js';
import { clamp, lerp, smoothstep, mulberry32, fbm2, vnoise2, mixColor } from './util.js';
import { makeGroundTextures, makeSkyTexture } from './textures.js';
import { pathPoint } from './sim.js';

function distToPath(x, z) {
  let best = 1e9;
  for (let s = -30; s <= 90; s += 1.5) {
    const p = pathPoint(s);
    const d = Math.hypot(p.x - x, p.z - z);
    if (d < best) best = d;
  }
  return best;
}

export function createWorld(renderer) {
  const scene = new THREE.Scene();
  scene.background = new THREE.Color(0x9aa595);
  scene.fog = new THREE.FogExp2(0x9aa595, 0.018);

  const skyTex = makeSkyTexture();
  skyTex.colorSpace = THREE.SRGBColorSpace;
  const sky = new THREE.Mesh(
    new THREE.SphereGeometry(140, 32, 20),
    new THREE.MeshBasicMaterial({ map: skyTex, side: THREE.BackSide, fog: false, depthWrite: false })
  );
  sky.renderOrder = -10;
  scene.add(sky);

  const hemi = new THREE.HemisphereLight(0xd3dbd4, 0x544d3c, 1.9);
  scene.add(hemi);

  const sun = new THREE.DirectionalLight(0xe9ecd8, 2.7);
  sun.position.set(-18, 26, 14);
  sun.castShadow = true;
  sun.shadow.mapSize.set(2048, 2048);
  const sc = sun.shadow.camera;
  sc.left = -26; sc.right = 26; sc.top = 26; sc.bottom = -26; sc.near = 1; sc.far = 90;
  sun.shadow.bias = -0.0006;
  sun.shadow.normalBias = 0.03;
  scene.add(sun);
  scene.add(sun.target);

  // земля
  const tex = makeGroundTextures(renderer.capabilities.getMaxAnisotropy ? Math.min(8, renderer.capabilities.getMaxAnisotropy()) : 4);
  tex.map.wrapS = tex.map.wrapT = THREE.RepeatWrapping;
  tex.map.repeat.set(14, 14);
  tex.bump.wrapS = tex.bump.wrapT = THREE.RepeatWrapping;
  tex.bump.repeat.set(14, 14);
  const groundGeo = new THREE.PlaneGeometry(180, 180, 140, 140);
  groundGeo.rotateX(-Math.PI / 2);
  const gp = groundGeo.attributes.position;
  for (let i = 0; i < gp.count; i++) {
    const x = gp.getX(i), z = gp.getZ(i);
    const d = distToPath(x, z);
    const near = smoothstep(0.7, 4.0, d);
    const h = (fbm2(x * 0.05 + 3.1, z * 0.05 - 1.7, 4, 0.5, 11) - 0.5) * 0.55 + (vnoise2(x * 0.35, z * 0.35, 5) - 0.5) * 0.06;
    gp.setY(i, h * near);
  }
  groundGeo.computeVertexNormals();
  const ground = new THREE.Mesh(groundGeo, new THREE.MeshStandardMaterial({
    map: tex.map, bumpMap: tex.bump, bumpScale: 0.6, roughness: 1.0, metalness: 0, color: 0xcec8b4,
  }));
  ground.receiveShadow = true;
  scene.add(ground);

  // трава
  const rng = mulberry32(20261216);
  const bladeGeo = new THREE.ConeGeometry(0.016, 0.34, 3, 1);
  bladeGeo.translate(0, 0.17, 0);
  const grassMat = new THREE.MeshStandardMaterial({ roughness: 0.95, metalness: 0, side: THREE.DoubleSide });
  const blades = [];
  let tries = 0;
  while (blades.length < 15000 && tries < 90000) {
    tries++;
    const x = (rng() - 0.5) * 70, z = (rng() - 0.5) * 70;
    const d = distToPath(x, z);
    if (d < 1.15) continue;
    if (rng() > 0.35 + fbm2(x * 0.12 + 5, z * 0.12 - 2, 3, 0.5, 3) * 1.15) continue;
    const gy = (fbm2(x * 0.05 + 3.1, z * 0.05 - 1.7, 4, 0.5, 11) - 0.5) * 0.55 * smoothstep(0.7, 4.0, d);
    blades.push({ x, y: gy, z, h: 0.6 + rng() * 1.2, lean: (rng() - 0.5) * 0.5, rot: rng() * Math.PI, tone: rng() });
  }
  const grass = new THREE.InstancedMesh(bladeGeo, grassMat, blades.length);
  const dm = new THREE.Object3D();
  const col = new THREE.Color();
  for (let i = 0; i < blades.length; i++) {
    const b = blades[i];
    dm.position.set(b.x, b.y, b.z);
    dm.rotation.set(b.lean * 0.35, b.rot, b.lean * 0.5);
    dm.scale.set(0.8 + b.tone * 0.7, b.h, 0.8 + b.tone * 0.7);
    dm.updateMatrix();
    grass.setMatrixAt(i, dm.matrix);
    col.setRGB(lerp(0.20, 0.36, b.tone), lerp(0.27, 0.38, b.tone), lerp(0.11, 0.17, b.tone));
    grass.setColorAt(i, col);
  }
  grass.receiveShadow = true;
  scene.add(grass);

  // сухие стебли / мелкие кусты
  const stemMat = new THREE.MeshStandardMaterial({ color: 0x8a7a48, roughness: 1 });
  const stemGeo = new THREE.CylinderGeometry(0.008, 0.014, 0.55, 4);
  stemGeo.translate(0, 0.275, 0);
  const stems = new THREE.InstancedMesh(stemGeo, stemMat, 420);
  for (let i = 0; i < 420; i++) {
    let x, z, d, ok = false;
    for (let k = 0; k < 8; k++) {
      x = (rng() - 0.5) * 62; z = (rng() - 0.5) * 62;
      if (distToPath(x, z) > 2.0) { ok = true; break; }
    }
    dm.position.set(x, 0, z);
    dm.rotation.set((rng() - 0.5) * 0.35, rng() * 6.28, (rng() - 0.5) * 0.35);
    dm.scale.set(1, 0.6 + rng() * 1.0, 1);
    dm.updateMatrix();
    stems.setMatrixAt(i, dm.matrix);
  }
  scene.add(stems);

  // ели
  const trunkMat = new THREE.MeshStandardMaterial({ color: 0x3b2d22, roughness: 1 });
  const firMats = [
    new THREE.MeshStandardMaterial({ color: 0x24382a, roughness: 1 }),
    new THREE.MeshStandardMaterial({ color: 0x1e3126, roughness: 1 }),
    new THREE.MeshStandardMaterial({ color: 0x2a4030, roughness: 1 }),
  ];
  const trees = new THREE.Group();
  for (let i = 0; i < 34; i++) {
    let x, z;
    for (let k = 0; k < 30; k++) {
      const ang = rng() * Math.PI * 2, rad = 9 + rng() * 38;
      const p0 = pathPoint(18 + rng() * 30);
      x = p0.x + Math.cos(ang) * rad; z = p0.z + Math.sin(ang) * rad;
      if (distToPath(x, z) > 7.0) break;
    }
    const h = 6 + rng() * 6;
    const t = new THREE.Group();
    const trunk = new THREE.Mesh(new THREE.CylinderGeometry(0.11, 0.22, h * 0.55, 6), trunkMat);
    trunk.position.y = h * 0.275; trunk.castShadow = true;
    t.add(trunk);
    const tiers = 5;
    for (let k = 0; k < tiers; k++) {
      const f = k / (tiers - 1);
      const cone = new THREE.Mesh(new THREE.ConeGeometry(lerp(1.9, 0.45, f), lerp(2.3, 1.3, f), 7), firMats[(i + k) % 3]);
      cone.position.y = h * 0.3 + f * h * 0.62;
      cone.rotation.y = rng() * 6.28;
      cone.castShadow = true;
      t.add(cone);
    }
    t.position.set(x, 0, z);
    trees.add(t);
  }
  scene.add(trees);

  // камни
  const rockMat = new THREE.MeshStandardMaterial({ color: 0x5d5e58, roughness: 0.95 });
  const rockGeo = new THREE.DodecahedronGeometry(1, 0);
  for (let i = 0; i < 46; i++) {
    const p0 = pathPoint(-20 + rng() * 110);
    const side = rng() < 0.5 ? -1 : 1;
    const lat = side * (2.2 + rng() * 14);
    const x = p0.x + lat, z = p0.z + (rng() - 0.5) * 3;
    if (distToPath(x, z) < 1.6) continue;
    const r = 0.08 + rng() * 0.28;
    const rock = new THREE.Mesh(rockGeo, rockMat);
    rock.position.set(x, r * 0.35, z);
    rock.scale.set(r * (0.8 + rng() * 0.6), r * 0.55, r * (0.8 + rng() * 0.5));
    rock.rotation.set(rng() * 3, rng() * 3, rng() * 3);
    rock.castShadow = true; rock.receiveShadow = true;
    scene.add(rock);
  }

  return { scene, sun, hemi, ground, sky };
}
