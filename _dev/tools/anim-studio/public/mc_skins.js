/**
 * Procedural Authentic Minecraft 64×64 Skin Atlas Generator (1.8+ / 1.20.1 standard layout).
 *
 * Generates crisp pixel-art skins for Project Y characters & classic Steve,
 * complete with both base skin layer and outer overlay layer (hat, jacket, sleeves, pants).
 * Any user-uploaded 64×64 Minecraft .png skin uses the exact same UV layout!
 */

function fillRect(ctx, x, y, w, h, color) {
  ctx.fillStyle = color;
  ctx.fillRect(x, y, w, h);
}

function noiseShade(ctx, x, y, w, h, seed, amount = 14) {
  const img = ctx.getImageData(x, y, w, h);
  const d = img.data;
  let s = seed >>> 0;
  const rand = () => {
    s = (s * 1664525 + 1013904223) >>> 0;
    return (s & 0xffff) / 0xffff;
  };
  for (let i = 0; i < d.length; i += 4) {
    if (d[i + 3] === 0) continue;
    const delta = Math.round((rand() - 0.5) * 2 * amount);
    d[i] = Math.max(0, Math.min(255, d[i] + delta));
    d[i + 1] = Math.max(0, Math.min(255, d[i + 1] + delta));
    d[i + 2] = Math.max(0, Math.min(255, d[i + 2] + delta));
  }
  ctx.putImageData(img, x, y);
}

/** Paint all 6 faces of a Minecraft box UV block (origin u, v; dims w, h, d). */
function paintBoxUV(ctx, u, v, w, h, d, color) {
  fillRect(ctx, u + d, v, w, d, color);                 // top
  fillRect(ctx, u + d + w, v, w, d, color);             // bottom
  fillRect(ctx, u, v + d, d, h, color);                 // right
  fillRect(ctx, u + d, v + d, w, h, color);             // front
  fillRect(ctx, u + d + w, v + d, d, h, color);         // left
  fillRect(ctx, u + d + w + d, v + d, w, h, color);     // back
}

/**
 * Build a 64×64 HTMLCanvasElement with a full Minecraft 1.20.1 skin layout.
 * Profiles: 'stalker' | 'heavy' | 'wounded' | 'cautious' | 'steve'
 */
export function generateMinecraftSkinCanvas(styleId = "stalker") {
  const canvas = document.createElement("canvas");
  canvas.width = 64;
  canvas.height = 64;
  const ctx = canvas.getContext("2d", { willReadFrequently: true });
  ctx.clearRect(0, 0, 64, 64);

  if (styleId === "mc_test") {
    // High-contrast test skin (dark tactical hoodie + bright hands/cuffs + green mask + light belt/boots)
    // so shoulder seams, hand height vs chin, and 1P Bodycam sleeves/boots are crystal clear!
    paintBoxUV(ctx, 0, 0, 8, 8, 8, "#d4b448");         // Yellow-gold head back/sides
    fillRect(ctx, 8, 8, 8, 8, "#3fb848");              // Bright green front mask
    fillRect(ctx, 9, 10, 2, 2, "#141816");             // Left eye
    fillRect(ctx, 13, 10, 2, 2, "#141816");            // Right eye
    fillRect(ctx, 11, 12, 2, 2, "#141816");            // Mouth
    fillRect(ctx, 8, 14, 8, 2, "#24282a");             // Lower jaw stripes
    fillRect(ctx, 9, 14, 1, 2, "#c8cfd0");
    fillRect(ctx, 12, 14, 1, 2, "#c8cfd0");
    fillRect(ctx, 15, 14, 1, 2, "#c8cfd0");

    // Dark mottled tactical jacket + visible waist belt
    paintBoxUV(ctx, 16, 16, 8, 12, 4, "#262a28");
    fillRect(ctx, 16, 30, 24, 2, "#4e534a");           // Waist belt highlight
    noiseShade(ctx, 16, 16, 24, 16, 71, 14);

    // Dark sleeves with bright white cuff trim & bright yellow hands (instant arm/chin visibility!)
    for (const [ax, ay] of [[40, 16], [32, 48]]) {
      paintBoxUV(ctx, ax, ay, 4, 12, 4, "#232724");
      fillRect(ctx, ax, ay + 12, 16, 1, "#d8dde0");    // White cuff band
      fillRect(ctx, ax, ay + 13, 16, 3, "#d8b44c");    // Bright yellow hand
      fillRect(ctx, ax + 8, ay, 4, 4, "#c8a23c");      // Hand bottom
      noiseShade(ctx, ax, ay, 16, 12, 82 + ax, 12);
    }

    // Dark charcoal pants with subtle knee pads & dark grey boots
    for (const [lx, ly] of [[0, 16], [16, 48]]) {
      paintBoxUV(ctx, lx, ly, 4, 12, 4, "#202426");
      fillRect(ctx, lx + 4, ly + 8, 4, 2, "#393e3c");  // Knee pad
      fillRect(ctx, lx, ly + 13, 16, 3, "#363638");    // Boot
      fillRect(ctx, lx + 8, ly, 4, 4, "#1e1e20");      // Sole
      noiseShade(ctx, lx, ly, 16, 16, 93 + lx, 10);
    }
    return canvas;
  }

  if (styleId === "steve") {
    // Classic iconic Minecraft Steve (instant visual reference for realistic animations!)
    paintBoxUV(ctx, 0, 0, 8, 8, 8, "#c89b74");         // Head skin
    // Hair (top, back, sides, bangs)
    fillRect(ctx, 8, 0, 8, 8, "#3b2618");              // top
    fillRect(ctx, 24, 8, 8, 8, "#3b2618");             // back
    fillRect(ctx, 0, 8, 8, 3, "#3b2618");              // right side hair
    fillRect(ctx, 16, 8, 8, 3, "#3b2618");             // left side hair
    fillRect(ctx, 8, 8, 8, 2, "#3b2618");              // bangs
    fillRect(ctx, 8, 10, 1, 1, "#3b2618");
    fillRect(ctx, 15, 10, 1, 1, "#3b2618");
    // Eyes (front face at x=8..15, y=8..15)
    fillRect(ctx, 9, 12, 1, 1, "#ffffff");
    fillRect(ctx, 10, 12, 1, 1, "#4c43a8");
    fillRect(ctx, 13, 12, 1, 1, "#4c43a8");
    fillRect(ctx, 14, 12, 1, 1, "#ffffff");
    // Nose & beard/mouth
    fillRect(ctx, 11, 13, 2, 1, "#a97754");
    fillRect(ctx, 10, 14, 4, 2, "#593b25");
    fillRect(ctx, 11, 14, 2, 1, "#9a6648");

    // Torso (cyan shirt)
    paintBoxUV(ctx, 16, 16, 8, 12, 4, "#1fa3a8");
    fillRect(ctx, 22, 20, 4, 1, "#c89b74");            // collar skin V
    fillRect(ctx, 23, 21, 2, 1, "#c89b74");
    noiseShade(ctx, 16, 16, 24, 16, 11, 10);

    // Arms (right at 40,16; left at 32,48) — sleeves top 4px, skin lower 8px
    for (const [ax, ay] of [[40, 16], [32, 48]]) {
      paintBoxUV(ctx, ax, ay, 4, 12, 4, "#c89b74");
      fillRect(ctx, ax + 4, ay, 4, 4, "#1fa3a8");
      fillRect(ctx, ax, ay + 4, 16, 4, "#1fa3a8");
      noiseShade(ctx, ax, ay, 16, 16, 22 + ax, 9);
    }

    // Legs (right at 0,16; left at 16,48) — blue jeans + grey shoes
    for (const [lx, ly] of [[0, 16], [16, 48]]) {
      paintBoxUV(ctx, lx, ly, 4, 12, 4, "#3b488c");
      fillRect(ctx, lx, ly + 14, 16, 2, "#5e5e60");    // shoes
      fillRect(ctx, lx + 8, ly, 4, 4, "#404044");      // shoe sole
      noiseShade(ctx, lx, ly, 16, 16, 33 + lx, 10);
    }
    return canvas;
  }

  // Tactical Stalker / Project Y palettes
  const palettes = {
    stalker: {
      hood: "#485244",
      hoodDark: "#323930",
      mask: "#25292a",
      visor: "#6ea4b2",
      visorRim: "#3b4448",
      suit: "#545f4f",
      suitShade: "#3f473c",
      vest: "#756a4f",
      vestDark: "#534b39",
      accent: "#c99642",
      pants: "#434b42",
      boot: "#242220",
      glove: "#292b2c",
      bandage: null,
    },
    heavy: {
      hood: "#363b40",
      hoodDark: "#24282c",
      mask: "#1c2023",
      visor: "#e0a53c",
      visorRim: "#4f575e",
      suit: "#3b4147",
      suitShade: "#2a2f34",
      vest: "#4e565e",
      vestDark: "#32383e",
      accent: "#d68c32",
      pants: "#32373c",
      boot: "#1e2022",
      glove: "#222528",
      bandage: null,
    },
    wounded: {
      hood: "#6b614e",
      hoodDark: "#4e4638",
      mask: "#c49c78", // open weathered face!
      visor: "#3d4c54",
      visorRim: "#4e4638",
      suit: "#736853",
      suitShade: "#595040",
      vest: "#544c3d",
      vestDark: "#3e382d",
      accent: "#b56a48",
      pants: "#4d4b44",
      boot: "#2b2622",
      glove: "#38332d",
      bandage: "#d9d2c5",
    },
    cautious: {
      hood: "#2f3834",
      hoodDark: "#202724",
      mask: "#1b201f",
      visor: "#58b08a",
      visorRim: "#36423d",
      suit: "#36403b",
      suitShade: "#28302c",
      vest: "#464d46",
      vestDark: "#313631",
      accent: "#a6986d",
      pants: "#2d3431",
      boot: "#1b1d1d",
      glove: "#202423",
      bandage: null,
    },
  };
  const p = palettes[styleId] || palettes.stalker;

  // 1. HEAD (base at 0,0) + HAT/HOOD/HELMET OVERLAY (at 32,0)
  paintBoxUV(ctx, 0, 0, 8, 8, 8, p.hoodDark);
  // Front face (x=8..15, y=8..15)
  fillRect(ctx, 8, 8, 8, 8, p.mask);
  if (styleId === "wounded") {
    // Open face with eyes, eyebrows, bandage across forehead
    fillRect(ctx, 8, 8, 8, 2, p.hood);
    fillRect(ctx, 9, 9, 6, 1, p.bandage);
    fillRect(ctx, 9, 11, 1, 1, "#f2efe9");
    fillRect(ctx, 10, 11, 1, 1, "#3d5159");
    fillRect(ctx, 13, 11, 1, 1, "#3d5159");
    fillRect(ctx, 14, 11, 1, 1, "#f2efe9");
    fillRect(ctx, 11, 12, 2, 1, "#a67d5d");
    fillRect(ctx, 10, 14, 4, 1, "#6e4e3c");
  } else {
    // Tactical goggles + respirator
    fillRect(ctx, 8, 10, 8, 3, p.visorRim);
    fillRect(ctx, 9, 11, 2, 2, p.visor);
    fillRect(ctx, 13, 11, 2, 2, p.visor);
    fillRect(ctx, 11, 11, 2, 1, p.visorRim);
    // Respirator filter snout
    fillRect(ctx, 10, 13, 4, 3, "#1a1d1e");
    fillRect(ctx, 11, 14, 2, 2, p.visorRim);
    fillRect(ctx, 9, 14, 1, 2, p.accent);
  }
  noiseShade(ctx, 0, 0, 32, 16, 101, 10);

  // Outer HAT layer (32,0): hood / helmet dome + rim + goggle strap
  paintBoxUV(ctx, 32, 0, 8, 8, 8, p.hood);
  // Cut out face opening on front of hat (x=40..47, y=8..15)
  ctx.clearRect(41, 10, 6, 5);
  fillRect(ctx, 40, 8, 8, 2, p.hood);
  fillRect(ctx, 42, 9, 4, 1, p.visorRim); // helmet NVG bracket
  fillRect(ctx, 32, 11, 8, 1, "#1e2122"); // goggle strap right
  fillRect(ctx, 48, 11, 8, 1, "#1e2122"); // goggle strap left
  fillRect(ctx, 56, 11, 8, 1, "#1e2122"); // goggle strap back
  noiseShade(ctx, 32, 0, 32, 16, 202, 11);

  // 2. TORSO (base at 16,16) + JACKET/VEST OVERLAY (at 16,32)
  paintBoxUV(ctx, 16, 16, 8, 12, 4, p.suit);
  // Belt along bottom 2px of torso (y=30..31 in 16,16 -> offset +4+10 = 30)
  fillRect(ctx, 16, 30, 24, 2, p.boot);
  fillRect(ctx, 23, 30, 2, 2, p.accent); // belt buckle on front (20..27)
  noiseShade(ctx, 16, 16, 24, 16, 303, 11);

  // Outer JACKET layer (16,32): tactical plate carrier + mag pouches + radio PTT!
  // Front (x=20..27, y=36..47), Back (x=32..39, y=36..47), Sides (16..19 and 28..31)
  fillRect(ctx, 21, 37, 6, 8, p.vest);     // chest plate front
  fillRect(ctx, 21, 36, 2, 1, p.vestDark); // shoulder strap R
  fillRect(ctx, 25, 36, 2, 1, p.vestDark); // shoulder strap L
  fillRect(ctx, 26, 37, 1, 2, p.accent);   // radio PTT on left chest
  // 3 mag pouches across lower chest
  fillRect(ctx, 21, 42, 2, 3, p.vestDark);
  fillRect(ctx, 23, 42, 2, 3, p.suitShade);
  fillRect(ctx, 25, 42, 2, 3, p.vestDark);
  fillRect(ctx, 21, 41, 6, 1, p.accent);   // pouch straps
  // Back plate
  fillRect(ctx, 33, 37, 6, 8, p.vest);
  fillRect(ctx, 33, 36, 2, 1, p.vestDark);
  fillRect(ctx, 37, 36, 2, 1, p.vestDark);
  // Side cummerbund straps
  fillRect(ctx, 16, 41, 4, 4, p.vestDark);
  fillRect(ctx, 28, 41, 4, 4, p.vestDark);
  noiseShade(ctx, 16, 32, 24, 16, 404, 10);

  // 3. ARMS (Right base 40,16 + overlay 40,32; Left base 32,48 + overlay 48,48)
  const arms = [
    { bx: 40, by: 16, ox: 40, oy: 32, isLeft: false },
    { bx: 32, by: 48, ox: 48, oy: 48, isLeft: true },
  ];
  for (const a of arms) {
    paintBoxUV(ctx, a.bx, a.by, 4, 12, 4, p.suit);
    // Tactical gloves on bottom 3px (y = by + 4 + 9 = by + 13..15)
    fillRect(ctx, a.bx, a.by + 13, 16, 3, p.glove);
    fillRect(ctx, a.bx + 8, a.by, 4, 4, p.glove); // bottom of hand
    // Elbow pad hint
    fillRect(ctx, a.bx + 12, a.by + 9, 4, 2, p.boot);
    noiseShade(ctx, a.bx, a.by, 16, 16, 505 + a.bx, 10);

    // Outer sleeve overlay: shoulder pad + cuff + wristwatch on left arm!
    fillRect(ctx, a.ox + 4, a.oy, 4, 4, p.vest);       // shoulder top
    fillRect(ctx, a.ox, a.oy + 4, 16, 3, p.vest);      // shoulder armor band
    fillRect(ctx, a.ox, a.oy + 12, 16, 1, p.vestDark); // wrist cuff
    if (a.isLeft) {
      // Tactical wristwatch on left wrist!
      fillRect(ctx, a.ox + 4, a.oy + 11, 4, 2, "#1c1f20");
      fillRect(ctx, a.ox + 5, a.oy + 11, 2, 2, p.accent);
    }
    noiseShade(ctx, a.ox, a.oy, 16, 16, 606 + a.ox, 8);
  }

  // 4. LEGS (Right base 0,16 + overlay 0,32; Left base 16,48 + overlay 0,48)
  const legs = [
    { bx: 0, by: 16, ox: 0, oy: 32, isRight: true },
    { bx: 16, by: 48, ox: 0, oy: 48, isRight: false },
  ];
  for (const l of legs) {
    paintBoxUV(ctx, l.bx, l.by, 4, 12, 4, p.pants);
    // Knee pad on front (bx + 4..7, by + 9..10)
    fillRect(ctx, l.bx + 4, l.by + 9, 4, 2, p.boot);
    // Combat boots on bottom 3px (by + 13..15)
    fillRect(ctx, l.bx, l.by + 13, 16, 3, p.boot);
    fillRect(ctx, l.bx + 8, l.by, 4, 4, "#141414");    // sole bottom
    // Boot laces on front
    fillRect(ctx, l.bx + 5, l.by + 13, 2, 2, "#3a3836");
    if (p.bandage && l.isRight) {
      // White field bandage wrapped around wounded right knee!
      fillRect(ctx, l.bx, l.by + 8, 16, 3, p.bandage);
      fillRect(ctx, l.bx + 5, l.by + 9, 2, 1, "#9c3e38");
    }
    noiseShade(ctx, l.bx, l.by, 16, 16, 707 + l.bx, 10);

    // Outer pants overlay: cargo pocket / holster + knee guard + boot cuff
    fillRect(ctx, l.ox, l.oy + 6, 4, 3, l.isRight ? p.boot : p.vest);
    fillRect(ctx, l.ox + 8, l.oy + 6, 4, 3, p.vestDark);
    fillRect(ctx, l.ox + 4, l.oy + 9, 4, 2, p.bandage && l.isRight ? p.bandage : p.vestDark);
    fillRect(ctx, l.ox, l.oy + 13, 16, 2, p.boot);
    noiseShade(ctx, l.ox, l.oy, 16, 16, 808 + l.ox, 8);
  }

  return canvas;
}
