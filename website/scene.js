import * as THREE from './vendor/three.module.min.js';

/* ---------- small helpers ---------- */
const $ = (s, r = document) => r.querySelector(s);
const clamp = (v, a = 0, b = 1) => Math.min(b, Math.max(a, v));
const lerp = (a, b, t) => a + (b - a) * t;
const span = (v, a, b) => clamp((v - a) / (b - a));
const smooth = t => t * t * (3 - 2 * t);
const inOut = t => t < .5 ? 4 * t ** 3 : 1 - (-2 * t + 2) ** 3 / 2;
const out = t => 1 - (1 - t) ** 3;
let seed = 7; const rnd = (a = 0, b = 1) => { seed = (seed * 16807) % 2147483647; return a + (b - a) * seed / 2147483647; };
const calm = matchMedia('(prefers-reduced-motion: reduce)');
const handheld = matchMedia($('#phone').media); // index.html decided: phone version or PC version
const root = document.documentElement;
/* The page is only touched when a value really changes: a write per frame makes scrolling stutter. */
const written = new Map();
const put = (key, value, write) => { if (written.get(key) !== value) { written.set(key, value); write(value); } };

const scenesEl = [...document.querySelectorAll('.scene')], more = $('#more'), faq = $('#questions');
scenesEl.forEach(s => s.style.setProperty('--own', s.dataset.bg));

/* On a phone nothing is pinned: every part has its own picture below its text, and the page scrolls like any other.
   One hidden stage paints them all, and only the one you are looking at moves. */
const views = scenesEl.map(s => { const c = document.createElement('canvas'); c.className = 'view'; c.setAttribute('aria-hidden', 'true'); s.append(c); return c; });

const flat = e => { if (e) console.error(e); root.className = 'flat'; };
let renderer;
try { renderer = new THREE.WebGLRenderer({ canvas: $('#stage'), antialias: true, alpha: false, powerPreference: 'high-performance' }); }
catch { flat(); }
if (renderer) {
  $('#stage').addEventListener('webglcontextlost', e => { e.preventDefault(); flat(); });
  start().catch(flat);
}

async function start() {
  const load = async src => { const i = new Image(); i.src = src; await i.decode(); return i; };
  const [home, timeUp, quiet, asked] = await Promise.all([
    ...['home', 'time-up', 'quiet', 'ask-limit'].map(n => load(`screens/${n}.webp`)),
    document.fonts.load('500 40px Figtree'), document.fonts.load('400 40px Figtree')]);
  const font = (w, px) => `${w} ${px}px Figtree, sans-serif`;

  renderer.toneMapping = THREE.NeutralToneMapping;
  const scene = new THREE.Scene();
  const camera = new THREE.PerspectiveCamera(26, 1, .1, 60);
  const DIST = 9.1; camera.position.z = DIST;

  /* ---------- studio: soft boxes for the metal and glass to reflect ---------- */
  {
    const room = new THREE.Scene();
    room.add(new THREE.Mesh(new THREE.SphereGeometry(20), new THREE.MeshBasicMaterial({ color: new THREE.Color(.34, .345, .36), side: THREE.BackSide })));
    const box = (w, h, x, y, z, i) => { const m = new THREE.Mesh(new THREE.PlaneGeometry(w, h), new THREE.MeshBasicMaterial({ color: new THREE.Color(i, i, i), side: THREE.DoubleSide })); m.position.set(x, y, z); m.lookAt(0, 0, 0); room.add(m); };
    box(5, 16, -11, 3, 5, 5); box(3, 14, 12, 2, 1, 4.5); box(14, 5, 0, 13, 3, 3.6); box(10, 2, 2, -12, 5, 1.2); box(6, 14, 7, 0, -12, .02); box(6, 14, -8, 0, -12, .8);
    const pm = new THREE.PMREMGenerator(renderer);
    scene.environment = pm.fromScene(room, .025).texture;
    pm.dispose();
    room.traverse(o => { if (o.geometry) o.geometry.dispose(); if (o.material) o.material.dispose(); });
  }
  const sun = new THREE.DirectionalLight(0xffffff, 1.5);
  sun.position.set(-2.6, 4.2, 10); scene.add(sun);

  /* ---------- geometry ---------- */
  const rounded = (w, h, r) => {
    const s = new THREE.Shape(), x = -w / 2, y = -h / 2;
    s.moveTo(x + r, y); s.lineTo(x + w - r, y); s.absarc(x + w - r, y + r, r, -Math.PI / 2, 0);
    s.lineTo(x + w, y + h - r); s.absarc(x + w - r, y + h - r, r, 0, Math.PI / 2);
    s.lineTo(x + r, y + h); s.absarc(x + r, y + h - r, r, Math.PI / 2, Math.PI);
    s.lineTo(x, y + r); s.absarc(x + r, y + r, r, Math.PI, Math.PI * 1.5); return s;
  };
  const face = (w, h, r) => {
    const g = new THREE.ShapeGeometry(rounded(w, h, r), 20), p = g.attributes.position, u = g.attributes.uv;
    for (let i = 0; i < p.count; i++) u.setXY(i, p.getX(i) / w + .5, p.getY(i) / h + .5);
    return g;
  };
  const slab = (w, h, r, d, b, seg = 5) => {
    const g = new THREE.ExtrudeGeometry(rounded(w - 2 * b, h - 2 * b, r - b), { depth: d - 2 * b, bevelSize: b, bevelThickness: b, bevelSegments: seg, curveSegments: 14 });
    g.translate(0, 0, -(d - 2 * b) / 2); return g;
  };
  const sheet = (w, h) => { const c = document.createElement('canvas'); c.width = w; c.height = h; return c; };
  const textures = [];
  const tex = c => { const t = new THREE.CanvasTexture(c); t.colorSpace = THREE.SRGBColorSpace; t.anisotropy = Math.min(8, renderer.capabilities.getMaxAnisotropy()); textures.push(t); return t; };
  const mesh = (g, m, x = 0, y = 0, z = 0) => { const o = new THREE.Mesh(g, m); o.position.set(x, y, z); return o; };
  const many = (g, m, n, parent, order = 0) => { const o = new THREE.InstancedMesh(g, m, n); o.frustumCulled = false; o.renderOrder = order; parent.add(o); return o; };
  /* many small pictures in one texture, so that a whole group is a single draw */
  const atlas = (n, cols, w, h, paint) => {
    const rows = Math.ceil(n / cols), c = sheet(cols * w, rows * h), g = c.getContext('2d');
    for (let i = 0; i < n; i++) { g.save(); g.translate((i % cols) * w, Math.floor(i / cols) * h); paint(g, i); g.restore(); }
    const m = new THREE.MeshBasicMaterial({ map: tex(c), transparent: true, depthWrite: false, toneMapped: false });
    m.onBeforeCompile = s => {
      s.vertexShader = s.vertexShader.replace('void main() {', 'attribute float cell;\nvoid main() {')
        .replace('#include <uv_vertex>', `#include <uv_vertex>\nvMapUv = (uv + vec2(mod(cell, ${cols}.), ${rows - 1}. - floor(cell / ${cols}.))) / vec2(${cols}., ${rows}.);`);
    };
    m.customProgramCacheKey = () => `atlas${cols}x${rows}`;
    return m;
  };
  const cells = (g, list) => { g = g.clone(); g.setAttribute('cell', new THREE.InstancedBufferAttribute(new Float32Array(list), 1)); return g; };

  /* ---------- shadows: soft pictures laid on the wall, not computed ones ---------- */
  const WALL = -2.1, lx = .26, ly = -.42; // how far a shadow slides for each unit of height
  const soft = (w, h, r, blur, a) => { // the shape alone fills w x h, the blur goes around it
    const k = 256 / Math.max(w, h), c = sheet((w + blur * 4) * k, (h + blur * 4) * k), g = c.getContext('2d');
    g.shadowColor = '#000'; g.shadowBlur = blur * k * 1.4; g.shadowOffsetX = 2000; g.beginPath(); g.roundRect(blur * 2 * k - 2000, blur * 2 * k, w * k, h * k, r * k); g.fill();
    const t = new THREE.CanvasTexture(c); textures.push(t);
    return [new THREE.PlaneGeometry(w + blur * 4, h + blur * 4), new THREE.MeshBasicMaterial({ map: t, color: 0, opacity: a, transparent: true, depthWrite: false, toneMapped: false, side: THREE.DoubleSide })];
  };
  const onWall = new THREE.Matrix4().set(1, 0, lx, -lx * WALL, 0, 1, ly, -ly * WALL, 0, 0, 0, WALL, 0, 0, 0, 1);
  const M = new THREE.Matrix4(), O = new THREE.Object3D(), NONE = new THREE.Matrix4().makeScale(0, 0, 0);

  /* ---------- the phone ---------- */
  const W = 1.5, H = 3.12, D = .15, SW = 1.425, SH = SW * 2340 / 1080;
  const rig = new THREE.Group(), phone = new THREE.Group(); rig.add(phone); scene.add(rig);
  const metal = new THREE.MeshStandardMaterial({ color: 0xc9ccd2, metalness: 1, roughness: .24 });
  phone.add(mesh(slab(W, H, .205, D, .034, 8), metal));
  phone.add(mesh(face(W - .03, H - .03, .19), new THREE.MeshStandardMaterial({ color: 0, roughness: .1, envMapIntensity: .5 }), 0, 0, D / 2 + .001));
  phone.add(mesh(new THREE.CircleGeometry(.03, 32), new THREE.MeshBasicMaterial({ color: 0x050507 }), 0, SH / 2 - .085, D / 2 + .005));
  for (const [y, h] of [[.72, .42], [.24, .24]]) phone.add(mesh(slab(.03, h, .015, .05, .008), metal, W / 2 + .006, y, 0));
  {
    const back = new THREE.Group(); back.rotation.y = Math.PI; back.position.z = -D / 2 - .001; phone.add(back);
    back.add(mesh(face(W - .05, H - .05, .18), new THREE.MeshStandardMaterial({ color: 0xbfc3c9, roughness: .4, metalness: .25 })));
    const ring = new THREE.CylinderGeometry(.158, .163, .055, 64).rotateX(Math.PI / 2), lens = new THREE.CircleGeometry(.139, 64), eye = new THREE.CircleGeometry(.06, 48);
    const glass = new THREE.MeshStandardMaterial({ color: 0x08090b, roughness: .12, envMapIntensity: .3 }), iris = new THREE.MeshStandardMaterial({ color: 0x14182a, roughness: .05, envMapIntensity: .5, metalness: .6 });
    for (const y of [1.2, .81, .42]) back.add(mesh(ring, metal, -.46, y, .02), mesh(lens, glass, -.46, y, .0485), mesh(eye, iris, -.46, y, .0495));
    back.add(mesh(new THREE.CircleGeometry(.04, 32), new THREE.MeshStandardMaterial({ color: 0xfff6e2, roughness: .5 }), -.2, 1.2, .002));
  }

  const phoneShadow = new THREE.Mesh(...soft(W, H, .2, .34, .3)); phoneShadow.matrixAutoUpdate = false; phoneShadow.renderOrder = -2; phoneShadow.frustumCulled = false; scene.add(phoneShadow);

  /* ---------- what the phone shows ----------
     Every screen is drawn once. The graphics chip mixes them, so scrolling uploads nothing. */
  const names = ['Calendar', 'WhatsApp', 'Slack', 'Uber', 'Spotify', 'Health', 'Files', 'Telegram'];
  const labels = ['Clips', 'Chat', 'Snap', 'Mail', 'Shop', 'Beat', 'News', 'Date', 'Play', 'Maps', 'Bids', 'Live', 'Feed', 'Food', 'Pics', 'Gems', 'Talk', 'Cash', 'Find', 'Deal'];
  const COL = i => 540 + (i - 1.5) * 246, ROW = r => 520 + r * 292;
  const small = handheld.matches ? .6 : .8;
  const text = (X, s, x, y, f, color, align = 'left') => { X.font = f; X.fillStyle = color; X.textAlign = align; X.fillText(s, x, y); };
  const page = draw => {
    const c = sheet(1080 * small, 2340 * small), X = c.getContext('2d'), t = tex(c);
    t.redraw = () => { X.setTransform(small, 0, 0, small, 0, 0); X.fillStyle = '#000'; X.fillRect(0, 0, 1080, 2340); draw(X); t.needsUpdate = true; };
    t.redraw(); return t;
  };
  const two = n => String(n).padStart(2, '0');
  const noisy = page(X => {
    const now = new Date(), l = X.createLinearGradient(0, 0, 700, 2340); l.addColorStop(0, '#3d5bff'); l.addColorStop(.55, '#1b2ff0'); l.addColorStop(1, '#4a16c9'); X.fillStyle = l; X.fillRect(0, 0, 1080, 2340);
    text(X, `${now.getHours()}:${two(now.getMinutes())}`, 540, 300, font(500, 170), '#fff', 'center');
    labels.forEach((n, i) => text(X, n, COL(i % 4), ROW(Math.floor(i / 4)) + 136, font(500, 33), '#fff', 'center'));
  });
  const wordy = page(X => {
    const now = new Date(); X.letterSpacing = '-4px';
    text(X, two(now.getHours()), 92, 310, font(500, 252), '#fff'); text(X, two(now.getMinutes()), 92, 528, font(400, 252), '#fff'); X.letterSpacing = '0px';
    X.fillStyle = '#4a4a4d'; X.fillRect(436, 142, 3, 378);
    text(X, now.toLocaleDateString('en', { weekday: 'long' }), 505, 240, font(400, 66), '#fff');
    text(X, `${now.getDate()} ${now.toLocaleDateString('en', { month: 'long' })}`, 505, 318, font(400, 54), '#8c8c90');
    X.drawImage(home, 490, 400, 520, 80, 490, 400, 520, 80);
    names.forEach((n, i) => text(X, n, 74, 788 + i * 171, font(400, 66), '#fff'));
    X.drawImage(home, 0, 2150, 1080, 190, 0, 2150, 1080, 190);
  });
  const waiting = page(X => {
    X.drawImage(asked, 0, 0); X.fillStyle = '#19191b'; X.beginPath(); X.roundRect(60, 702, 960, 937, 104); X.fill();
    text(X, 'Instagram', 540, 890, font(400, 96), '#fff', 'center');
    text(X, 'Opened 4 times today · 12 minutes left', 540, 975, font(400, 45), '#8c8c90', 'center');
    X.fillStyle = '#343437'; X.beginPath(); X.roundRect(132, 1190, 816, 16, 8); X.fill();
    X.beginPath(); X.roundRect(132, 1417, 816, 156, 78); X.fillStyle = '#fff'; X.fill();
    text(X, 'Not now', 540, 1512, font(500, 47), '#000', 'center');
  });
  const still = img => page(X => X.drawImage(img, 0, 0));
  const show = { tNoise: { value: noisy }, tWords: { value: wordy }, tUp: { value: still(timeUp) }, tQuiet: { value: still(quiet) }, tAsk: { value: still(asked) }, tWait: { value: waiting }, noise: { value: 1 }, words: { value: 0 }, up: { value: 0 }, quiet: { value: 0 }, ask: { value: 0 }, wait: { value: 0 } };
  const glass = new THREE.MeshStandardMaterial({ color: 0, roughness: .2, envMapIntensity: .12, toneMapped: false });
  glass.defines.USE_UV = '';
  glass.onBeforeCompile = s => {
    Object.assign(s.uniforms, show);
    s.fragmentShader = s.fragmentShader.replace('void main() {', `
      uniform sampler2D tNoise, tWords, tUp, tQuiet, tAsk, tWait; uniform float noise, words, up, quiet, ask, wait;
      float at(float v, float a, float b) { return clamp((v - a) / (b - a), 0., 1.); }
      vec3 screen(vec2 uv) {
        vec2 dx = dFdx(uv), dy = dFdy(uv), p = vec2(uv.x * 1080., (1. - uv.y) * 2340.);
        float i = floor((p.y - 678.) / 171.), t = i < 0. ? at(words, 0., .35) : i > 7. ? at(words, .7, 1.) : 1. - pow(1. - at(words, .12 + i * .07, .42 + i * .07), 3.);
        float slide = i < 0. || i > 7. ? 0. : (1. - t) * 60. / 1080.;
        vec3 c = textureGrad(tNoise, uv, dx, dy).rgb * noise;
        c = max(c, textureGrad(tWords, uv + vec2(slide, 0.), dx, dy).rgb * t);
        c = mix(c, textureGrad(tUp, uv, dx, dy).rgb, up);
        c = mix(c, textureGrad(tQuiet, uv, dx, dy).rgb, quiet);
        vec3 card = textureGrad(tWait, uv, dx, dy).rgb;
        float half_ = 408. * (1. - wait), d = length(vec2(max(abs(p.x - 540.) - half_ + 8., 0.), p.y - 1198.)) - 8.;
        float on = step(.01, 1. - wait); // the app's own bar: it closes in on its middle, and glows
        card += on * (vec3(.16) * exp(-max(d, 0.) / 16.)); card = mix(card, vec3(1.), on * (1. - smoothstep(-1.5, 1.5, d)));
        card = mix(card, textureGrad(tAsk, uv, dx, dy).rgb, smoothstep(.985, 1., wait));
        return mix(c, card, ask);
      }
      void main() {`).replace('#include <emissivemap_fragment>', 'totalEmissiveRadiance = screen(vUv);');
  };
  phone.add(mesh(face(SW, SH, .165), glass, 0, 0, D / 2 + .003));

  /* ---------- icons: the only things here made to be tapped ---------- */
  const glyphs = [
    g => { g.beginPath(); g.moveTo(-22, -32); g.lineTo(34, 0); g.lineTo(-22, 32); g.closePath(); g.fill(); g.stroke(); },
    g => { g.beginPath(); g.roundRect(-40, -34, 80, 56, 26); g.fill(); g.beginPath(); g.moveTo(-22, 14); g.lineTo(-28, 40); g.lineTo(4, 18); g.fill(); },
    g => { g.beginPath(); g.moveTo(-44, 32); g.lineTo(-14, -14); g.lineTo(8, 16); g.lineTo(20, 0); g.lineTo(44, 32); g.closePath(); g.fill(); g.stroke(); g.beginPath(); g.arc(22, -30, 10, 0, 7); g.fill(); },
    g => { g.beginPath(); g.roundRect(-42, -30, 84, 60, 10); g.stroke(); g.beginPath(); g.moveTo(-38, -24); g.lineTo(0, 8); g.lineTo(38, -24); g.stroke(); },
    g => { g.beginPath(); g.roundRect(-34, -16, 68, 54, 8); g.fill(); g.beginPath(); g.arc(0, -16, 18, Math.PI, 0); g.stroke(); },
    g => { g.beginPath(); g.moveTo(-14, 26); g.lineTo(-14, -34); g.lineTo(30, -42); g.lineTo(30, 18); g.stroke(); g.beginPath(); g.arc(-25, 27, 13, 0, 7); g.arc(19, 19, 13, 0, 7); g.fill(); },
    g => { for (const [y, w] of [[-26, 72], [0, 72], [26, 42]]) { g.beginPath(); g.moveTo(-36, y); g.lineTo(-36 + w, y); g.stroke(); } },
    g => { g.beginPath(); g.moveTo(0, 38); g.bezierCurveTo(-70, -6, -34, -56, 0, -20); g.bezierCurveTo(34, -56, 70, -6, 0, 38); g.fill(); },
    g => { g.beginPath(); g.moveTo(8, -46); g.lineTo(-26, 8); g.lineTo(-2, 8); g.lineTo(-8, 46); g.lineTo(28, -10); g.lineTo(4, -10); g.closePath(); g.fill(); },
    g => { g.beginPath(); g.arc(0, -10, 28, Math.PI * .85, Math.PI * .15); g.lineTo(0, 44); g.closePath(); g.fill(); g.globalCompositeOperation = 'destination-out'; g.beginPath(); g.arc(0, -10, 10, 0, 7); g.fill(); },
  ];
  const hues = [0xff2d2d, 0x12c95b, 0xf0329a, 0x00a9ff, 0xff7a00, 0x7b3dff, 0x14161c, 0xff3d6e, 0xffb800, 0x00b3a6];
  const PX = SW / 1080, tiles = [], cloud = new THREE.Group(); phone.add(cloud);
  const badge = new Map([[0, 3], [1, 12], [5, 1], [7, 27], [10, 5], [14, 9], [16, 2], [21, 48]]), badged = [...badge.keys()];
  for (let i = 0; i < 24; i++) {
    const k = (i * 7 + Math.floor(i / 4) * 3) % 10, r = Math.floor(i / 4), x = (COL(i % 4) - 540) * PX, y = (1170 - (r === 5 ? 2090 : ROW(r))) * PX;
    const loose = [0, 3, 7, 8, 12, 15, 18, 21].includes(i) ? rnd(.75, 1) : rnd(0, .1);
    tiles.push({ k, x, y, loose, dx: x < 0 ? -rnd(.2, .42) : rnd(.3, .8), dy: rnd(-.3, .2), dz: rnd(.6, 1.9), r: [rnd(-.7, .7), rnd(-.8, .8), rnd(-.5, .5)], s: [rnd(-5, 5), rnd(-5, 5), rnd(-4, 4)], wait: rnd(0, .38) + (5 - r) * .035, vx: rnd(-1.4, 1.4) });
  }
  const plastic = new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: .5, envMapIntensity: .75, toneMapped: false });
  const tileM = many(slab(.262, .262, .076, .06, .012), plastic, 24, cloud);
  tiles.forEach((t, i) => tileM.setColorAt(i, new THREE.Color(hues[t.k])));
  const glyphM = many(cells(new THREE.PlaneGeometry(.215, .215).translate(0, 0, .0315), tiles.map(t => t.k)), atlas(10, 5, 192, 192, (g, i) => { g.translate(96, 96); g.scale(1.12, 1.12); g.fillStyle = g.strokeStyle = '#fff'; g.lineWidth = 8; g.lineCap = g.lineJoin = 'round'; if (i === 9) { const c = sheet(192, 192), h = c.getContext('2d'); h.translate(96, 96); h.fillStyle = '#fff'; glyphs[9](h); g.drawImage(c, -96, -96); } else glyphs[i](g); }), 24, cloud, 2);
  const dotM = many(new THREE.CylinderGeometry(.047, .047, .03, 32).rotateX(Math.PI / 2).translate(.1, .1, .03), new THREE.MeshStandardMaterial({ color: 0xff1f2d, roughness: .5, envMapIntensity: .3, toneMapped: false }), 8, cloud);
  const numM = many(cells(new THREE.PlaneGeometry(.092, .092).translate(.1, .1, .0465), badged.map((_, i) => i)), atlas(8, 4, 96, 96, (g, i) => { const n = badge.get(badged[i]); g.fillStyle = '#fff'; g.font = font(700, n > 9 ? 52 : 62); g.textAlign = 'center'; g.fillText(n, 48, n > 9 ? 66 : 70); }), 8, cloud, 3);
  const tileS = many(...soft(.262, .262, .076, .13, .16), 24, scene, -1), tileP = many(...soft(.262, .262, .076, .035, .42), 24, cloud, 1);
  function setTiles(p, burst) {
    cloud.visible = tileS.visible = p < 1; if (p >= 1) return;
    tiles.forEach((u, i) => {
      const l = u.loose * burst, f = span(p, u.wait, u.wait + .56), h = .035 + u.dz * l + (.5 + u.dz * .6) * out(f);
      O.position.set(u.x + u.dx * l * (u.dx < 0 ? tight : 1) + u.vx * f, u.y + u.dy * l + 1.1 * f - 8.5 * f * f, D / 2 + h);
      O.rotation.set(u.r[0] * l + u.s[0] * f, u.r[1] * l + u.s[1] * f, u.r[2] * l + u.s[2] * f); O.updateMatrix();
      tileM.setMatrixAt(i, O.matrix); glyphM.setMatrixAt(i, O.matrix);
      const j = badged.indexOf(i); if (j >= 0) { dotM.setMatrixAt(j, O.matrix); numM.setMatrixAt(j, O.matrix); }
      tileS.setMatrixAt(i, M.multiplyMatrices(onWall, phone.matrixWorld).multiply(O.matrix));
      // and a tighter one on the glass, for those still close to it
      const near = 1 - span(h, .12, .6);
      if (near > 0) { O.position.set(O.position.x + h * .3, O.position.y - h * .5, D / 2 + .006); O.rotation.set(0, 0, O.rotation.z); O.scale.setScalar(near); O.updateMatrix(); O.scale.setScalar(1); tileP.setMatrixAt(i, O.matrix); } else tileP.setMatrixAt(i, NONE);
    });
    for (const m of [tileM, glyphM, dotM, numM, tileS, tileP]) m.instanceMatrix.needsUpdate = true;
  }

  /* ---------- the feed: one ribbon through the phone ---------- */
  const scenes = [
    (g) => { sky(g, '#ff8a3d', '#ff3f7f'); disc(g, 300, 480, 150, '#ffe08a'); g.fillStyle = '#7b1f6a'; g.fillRect(0, 640, 600, 660); for (let i = 0; i < 9; i++) { g.fillStyle = '#ffb36b'; g.globalAlpha = .8 - i * .07; g.beginPath(); g.roundRect(300 - 140 + i * 11 + (i % 2) * 22, 668 + i * 44, 280 - i * 24, 11, 6); g.fill(); } g.globalAlpha = 1; },
    (g) => { sky(g, '#c5f03a', '#7fd61c'); disc(g, 300, 600, 235, '#fff'); disc(g, 300, 600, 180, '#eef0ea'); disc(g, 250, 560, 78, '#ff5b2e'); disc(g, 360, 630, 88, '#ffc531'); disc(g, 360, 630, 38, '#ff9d1c'); disc(g, 270, 690, 50, '#1d9e4b'); disc(g, 330, 520, 34, '#ff2f55'); },
    (g) => { sky(g, '#1b1464', '#3a1fd1'); for (let i = 0; i < 8; i++) { const h = [420, 620, 350, 720, 520, 640, 380, 560][i]; g.fillStyle = i % 2 ? '#0d0b38' : '#150f52'; g.fillRect(i * 78, 1300 - h, 74, h); g.fillStyle = '#ffd84a'; for (let y = 0; y < h - 60; y += 46) for (let x = 0; x < 3; x++) if ((i * 5 + y + x * 7) % 3) g.fillRect(i * 78 + 12 + x * 20, 1330 - h + y, 10, 18); } disc(g, 440, 260, 70, '#fff3c9'); },
    (g) => { sky(g, '#ffb8d9', '#ff77b7'); g.fillStyle = '#26202b'; g.beginPath(); g.moveTo(130, 600); g.lineTo(150, 370); g.lineTo(265, 470); g.lineTo(335, 470); g.lineTo(450, 370); g.lineTo(470, 600); g.bezierCurveTo(490, 850, 110, 850, 130, 600); g.fill(); g.beginPath(); g.ellipse(300, 1200, 270, 460, 0, 0, 7); g.fill(); for (const x of [222, 378]) { disc(g, x, 610, 44, '#d7ff3e'); g.fillStyle = '#000'; g.beginPath(); g.ellipse(x, 610, 12, 36, 0, 0, 7); g.fill(); } g.fillStyle = '#ff77b7'; g.beginPath(); g.moveTo(280, 690); g.lineTo(320, 690); g.lineTo(300, 714); g.fill(); },
    (g) => { sky(g, '#38d6ff', '#0a86ff'); g.fillStyle = '#fff'; for (const [x, y] of [[120, 260], [400, 380]]) { g.beginPath(); g.roundRect(x - 90, y, 220, 60, 30); g.fill(); disc(g, x, y, 58, '#fff'); disc(g, x + 64, y + 6, 42, '#fff'); } g.fillStyle = '#0b3f9e'; g.beginPath(); g.moveTo(0, 1000); g.lineTo(230, 560); g.lineTo(380, 840); g.lineTo(460, 720); g.lineTo(600, 1000); g.lineTo(600, 1300); g.lineTo(0, 1300); g.fill(); g.fillStyle = '#fff'; g.beginPath(); g.moveTo(230, 560); g.lineTo(296, 684); g.lineTo(240, 660); g.lineTo(200, 700); g.lineTo(170, 676); g.fill(); g.fillStyle = '#0a2a6e'; g.fillRect(0, 1000, 600, 300); },
    (g) => { sky(g, '#ffe14a', '#ffb300'); for (let i = 0; i < 6; i++) { g.strokeStyle = ['#ff2d2d', '#ff7a1a', '#fff', '#19b7ff', '#6a32ff', '#1a1a1a'][i]; g.lineWidth = 46; g.beginPath(); g.arc(300, 860, 420 - i * 58, Math.PI, 0); g.stroke(); } g.fillStyle = '#1a1a1a'; g.fillRect(0, 860, 600, 440); },
  ];
  function sky(g, a, b) { const l = g.createLinearGradient(0, 0, 0, 1300); l.addColorStop(0, a); l.addColorStop(1, b); g.fillStyle = l; g.fillRect(0, 0, 600, 1300); }
  function disc(g, x, y, r, c) { g.fillStyle = c; g.beginPath(); g.arc(x, y, r, 0, 7); g.fill(); }
  const captions = [['@goldenhour', 'wait for it'], ['@quickbites', 'part 14 of 90'], ['@citylights', 'you won’t believe the end'], ['@catsdaily', 'one more, promise'], ['@peakviews', 'POV: you had plans today'], ['@loopz', 'watch until it loops']];
  const clips = scenes.map((fn, i) => {
    const c = sheet(600, 1300), g = c.getContext('2d'); g.beginPath(); g.roundRect(0, 0, 600, 1300, 68); g.clip(); fn(g);
    const l = g.createLinearGradient(0, 900, 0, 1300); l.addColorStop(0, '#0000'); l.addColorStop(1, '#0009'); g.fillStyle = l; g.fillRect(0, 900, 600, 400);
    g.fillStyle = '#fff'; g.font = font(600, 32); g.fillText(captions[i][0], 36, 1180); g.font = font(400, 30); g.fillText(captions[i][1], 36, 1226);
    g.save(); g.translate(540, 800); g.scale(.62, .62); g.beginPath(); g.moveTo(0, 38); g.bezierCurveTo(-70, -6, -34, -56, 0, -20); g.bezierCurveTo(34, -56, 70, -6, 0, 38); g.fill(); g.restore();
    g.beginPath(); g.roundRect(514, 884, 52, 40, 18); g.fill(); g.beginPath(); g.moveTo(518, 1010); g.lineTo(566, 988); g.lineTo(546, 1034); g.lineTo(538, 1016); g.fill();
    g.font = font(600, 22); g.textAlign = 'center';['1.2M', '48K', '91K'].forEach((s, j) => g.fillText(s, 540, 856 + j * 103)); 
    return tex(c);
  });
  const CH = SH + .07, SEG = 28, R = 3.1, FLAT = SH / 2 - .1, strip = new THREE.Group(); phone.add(strip);
  strip.position.z = D / 2 + .012;
  const cards = [-2, -1, 0, 1, 2].map(k => {
    const m = new THREE.Mesh(new THREE.PlaneGeometry(SW, SH, 1, SEG), new THREE.MeshBasicMaterial({ map: clips[0], transparent: true, side: THREE.DoubleSide, toneMapped: false }));
    m.userData.k = k; m.frustumCulled = false; m.renderOrder = 1; strip.add(m); return m;
  });
  const feedShadow = new THREE.Mesh(...soft(SW, SH * 2.1, .2, .3, .2)); feedShadow.matrixAutoUpdate = false; feedShadow.renderOrder = -1; feedShadow.frustumCulled = false; scene.add(feedShadow);
  function setFeed(enter, s) {
    const cut = inOut(span(s, .56, .82)); strip.visible = feedShadow.visible = enter > .02 && cut < 1; if (!strip.visible) return;
    const roll = 11 * out(span(s, -.12, .54)) - (1 - inOut(enter)) * 3.2, base = Math.round(roll), part = roll - base;
    for (const m of cards) {
      const k = m.userData.k, n = base - k, c = (k + part) * CH, p = m.geometry.attributes.position;
      const side = Math.sign(k), fly = side * cut * 5.5, lift = cut * .6 * Math.abs(side);
      for (let j = 0; j <= SEG; j++) {
        let y = c + SH / 2 - j / SEG * SH, z = 0, a = Math.abs(y) - FLAT;
        if (a > 0) { const th = Math.min(a / R, 2); y = Math.sign(y) * (FLAT + R * Math.sin(th)); z = -R * (1 - Math.cos(th)); }
        p.setY(j * 2, y + fly); p.setY(j * 2 + 1, y + fly); p.setZ(j * 2, z + lift); p.setZ(j * 2 + 1, z + lift);
      }
      p.needsUpdate = true;
      m.visible = n <= 13 && !(enter < 1 && n < -4);
      m.material.map = clips[((n % 6) + 6) % 6];
      m.material.opacity = k ? 1 : 1 - span(cut, 0, .35);
    }
    feedShadow.material.opacity = .2 * inOut(span(enter, .3, 1)) * (1 - span(cut, 0, .5));
    feedShadow.matrix.multiplyMatrices(onWall, phone.matrixWorld); feedShadow.matrixWorldNeedsUpdate = true;
  }

  /* ---------- notifications ---------- */
  const said = [['Shop', 'Your basket misses you', 4], ['Clips', 'New video: 9 facts about ducks', 0], ['Pics', 'luca_ and 14 others liked this', 2], ['Mail', '−20 % ends tonight', 3], ['Bids', 'Someone outbid you', 8], ['News', 'You won’t want to miss this', 6], ['Beat', 'Your weekly mix is ready', 5], ['Date', 'You have a new admirer', 7], ['Maps', 'Rate your visit to Car Park B', 9], ['Chat', 'Football group: 63 messages', 1], ['Clips', 'Trending near you', 0], ['Shop', 'Order again?', 4]];
  const NW = 1.24, NH = .27, noteG = slab(NW, NH, .085, .034, .01, 3), noteF = new THREE.PlaneGeometry(NW, NH).translate(0, 0, .0185);
  const css = c => '#' + c.toString(16).padStart(6, '0');
  const label = (g, a, b, dot, dark) => { g.fillStyle = css(dot); g.beginPath(); g.roundRect(40, 50, 116, 116, 34); g.fill(); g.fillStyle = dark ? '#fff' : '#0a0a0b'; g.font = font(600, 50); g.fillText(a, 192, 96); g.fillStyle = dark ? '#b9babf' : '#5c5e64'; g.font = font(400, 47); g.fillText(b, 192, 157); };
  const desk = new THREE.Group(); phone.add(desk);
  const spots = [[-1.3, 1.08, .8], [1.3, 1.3, .5], [-1.5, .42, .35], [1.45, .75, 1.2], [.15, .8, 1.5], [-1.35, -.3, 1.3], [1.5, -.1, .4], [.35, -.55, 1.5], [-1.3, -1.15, .5], [1.35, -.95, 1.1], [-.3, -1.75, .9], [1.1, -1.7, .35]];
  const notes = said.map((_, i) => { const [x, y, z] = spots[i]; return { x, y, z, i, at: rnd(0, .16), sx: x * 3.4 + rnd(-1, 1), sy: y * 2 + rnd(-1, 1), rx: rnd(-.25, .25), ry: rnd(-.3, .3), rz: rnd(-.16, .16) }; });
  // on a phone they rise from below and stay inside its sides
  const upright = notes.map(u => ({ ...u, x: u.x * .36, y: 1.05 - u.i * .24, z: .3 + u.z * .4, sx: u.x * .5, sy: -4 - u.i * .3, rz: u.rz * .6 }));
  const noteM = many(noteG, new THREE.MeshStandardMaterial({ color: 0xffffff, roughness: .45 }), 12, desk);
  const wordM = many(cells(noteF, said.map((_, i) => i)), atlas(12, 2, 992, 216, (g, i) => label(g, said[i][0], said[i][1], hues[said[i][2]])), 12, desk, 2);
  const noteS = many(...soft(NW, NH, .085, .16, .13), 13, scene, -1);
  const call = new THREE.Group(), callF = mesh(noteF, new THREE.MeshBasicMaterial({ map: (() => { const c = sheet(992, 216); label(c.getContext('2d'), 'Mum', 'Incoming call', 0x12c95b, true); return tex(c); })(), transparent: true, depthWrite: false, toneMapped: false }));
  callF.renderOrder = 2; call.add(mesh(noteG, new THREE.MeshStandardMaterial({ color: 0x0b0b0c, roughness: .3 })), callF); desk.add(call);
  const noteShade = new THREE.Matrix4();
  function setNotes(enter, s, leave) {
    desk.visible = noteS.visible = enter > .1 && leave < 1; if (!desk.visible) return;
    const e = narrow ? s * 1.3 : (enter - .1) / .9 * .5 + s * .9, shrink = Math.max(.001, 1 - inOut(leave)); // arrive while the phone turns
    M.multiplyMatrices(onWall, phone.matrixWorld);
    for (const u of narrow ? upright : notes) {
      const a = out(span(e, u.at, u.at + .42)), g = inOut(span(s, .46 + u.i * .012, .72 + u.i * .012)), j = 11 - u.i;
      O.position.set(lerp(lerp(u.sx, u.x, a), 0, g), lerp(lerp(u.sy, u.y, a), .53 - j * .006, g), lerp(lerp(5.5, u.z, a), D / 2 + .03 + (11 - j) * .044, g) + Math.sin(g * Math.PI) * .35);
      O.rotation.set(lerp(u.rx, 0, g), lerp(u.ry, 0, g), lerp(u.rz * (1 + 3 * (1 - a)), 0, g));
      O.scale.setScalar(shrink); O.updateMatrix();
      noteM.setMatrixAt(u.i, O.matrix); wordM.setMatrixAt(u.i, O.matrix); noteS.setMatrixAt(u.i, g < 1 ? noteShade.multiplyMatrices(M, O.matrix) : NONE);
    }
    const c = out(span(s, .16, .42));
    O.position.set(lerp(2.6, 0, c), lerp(narrow ? 1.32 : 2.2, 1.32, c), lerp(narrow ? 1 : 5, D / 2 + .05, c)); O.rotation.set(0, lerp(-.6, 0, c), lerp(.5, 0, c)); O.updateMatrix();
    call.position.copy(O.position); call.rotation.copy(O.rotation); call.scale.copy(O.scale); call.visible = c > 0;
    noteS.setMatrixAt(12, c > 0 && c < 1 ? noteShade.multiplyMatrices(M, O.matrix) : NONE); O.scale.setScalar(1);
    for (const m of [noteM, wordM, noteS]) m.instanceMatrix.needsUpdate = true;
  }

  /* ---------- where the phone stands: x and y in half screens ---------- */
  // the first scene, once its icons are gone: turned a little more to you, so that the words can be read
  const calmer = { wide: { x: .47, y: -.08, s: 1.12, rx: -.16, ry: -.4, rz: .06 }, tall: { x: 0, y: 0, s: 1.04, rx: -.18, ry: -.3, rz: .07 } };
  const wide = [
    { x: .47, y: -.1, s: 1.2, rx: -.32, ry: -.56, rz: .13 },
    { x: .47, y: -.02, s: 1.1, rx: 0, ry: -.3, rz: 0 },
    { x: .03, y: 0, s: .74, rx: .06, ry: .62, rz: -.05 },
    { x: -.47, y: -.02, s: .92, rx: -.2, ry: .5, rz: -.06 },
    { x: .5, y: -.06, s: 1.36, rx: 0, ry: -.2, rz: 0 },
    { x: .5, y: -.02, s: 1.02, rx: -.42, ry: Math.PI - .42, rz: -.3 },
  ];
  const tall = [ // each in the middle of its own picture
    { x: 0, y: 0, s: .98, rx: -.4, ry: -.42, rz: .16 },
    { x: 0, y: 0, s: 1.1, rx: 0, ry: -.22, rz: 0 },
    { x: 0, y: 0, s: .8, rx: .04, ry: .5, rz: -.04 },
    { x: 0, y: 0, s: 1.06, rx: -.1, ry: .24, rz: -.03 },
    { x: 0, y: 0, s: 1.1, rx: 0, ry: -.14, rz: 0 },
    { x: -.04, y: .04, s: 1, rx: -.42, ry: Math.PI - .4, rz: -.35 },
  ];
  let narrow = false;

  /* ---------- size ---------- */
  let tight = 1, fit = 1, halfW = 1, halfH = 1, VH = 1, marks = [], frames = [], moreAt = 0, endAt = 0, faqAt = 0;
  let ready = false, ratio = 1.75, cw = 0, ch = 0, cr = 0, dirty = true;
  const canvas = $('#stage'), track = $('#track'), endEl = $('#pricing');
  function size() {
    const was = narrow; VH = innerHeight; narrow = handheld.matches;
    const box = narrow ? views[0] : canvas, w = box.clientWidth, h = box.clientHeight; if (!w || !h) return;
    const redo = narrow && (w !== cw || h !== ch);
    // enough pixels to look sharp, never more than about two and a half million
    const r = Math.min(devicePixelRatio, ratio, Math.sqrt(2.5e6 / (w * h)));
    if (w !== cw || h !== ch || r !== cr) { cw = w; ch = h; cr = r; renderer.setPixelRatio(r); renderer.setSize(w, h, false); }
    camera.aspect = w / h; camera.updateProjectionMatrix();
    halfH = Math.tan(camera.fov * Math.PI / 360) * DIST; halfW = halfH * camera.aspect;
    fit = narrow ? 1 : clamp(camera.aspect / 1.6, .62, 1); tight = narrow ? 1 : clamp((innerWidth - 1500) / 700, 0, 1);
    const top = e => e.getBoundingClientRect().top + scrollY;
    marks = scenesEl.slice(0, 5).map(s => { const t = top(s); return { top: t, end: t + s.offsetHeight }; });
    if (narrow) frames = views.map(v => v.offsetHeight ? top(v) : 1e9); // the second text has no picture of its own
    moreAt = top(more); endAt = top(endEl); faqAt = top(faq); dirty = true;
    if (redo) { const k = Math.min(devicePixelRatio, 2); views.forEach((v, i) => { if (!v.offsetHeight) { v.width = v.height = 0; return; } v.width = w * k; v.height = h * k; if (ready) paint(i); }); }
    if (was && !narrow) { put('active', -1, () => {}); jump(now); }
    read();
  }

  /* ---------- keep it smooth on slow machines: fewer pixels, as long as that helps ---------- */
  let sum = 0, count = 0, before = 0, settled = false;
  function pace(dt) {
    if (settled || dt > .25) return;
    sum += dt; if (++count < 24) return;
    const mean = sum / count; sum = count = 0;
    if (mean < .0195) { before = 0; return; }
    if (cr <= .7 || (before && mean > before * .9)) { settled = true; return; }
    before = mean; ratio = Math.max(.7, cr * .75); size();
  }

  /* ---------- scrolling only chooses the scene ----------
     The page scrolls like any other. The phone then plays the scene on its own clock,
     so a wheel, a finger and a slow machine all see the same movement. */
  let tx = 0, ty = 0, active = 0, now = 0, atEnd = false, flipped = false, seen = true, lastY = scrollY;
  const pins = scenesEl.slice(0, 5).map(s => $('.pin', s));
  function read() {
    const y = scrollY, leap = Math.abs(y - lastY) > VH * 1.5;
    if (y < 80 || y < lastY - 4) put('away', false, v => root.classList.toggle('away', v));
    else if (y > lastY + 4) put('away', true, v => root.classList.toggle('away', v));
    lastY = y;
    if (narrow) {
      // the part under the top bar gives it its colour
      const under = y + 30, part = under >= moreAt && under < endAt ? 'more' : under >= endAt ? 5 : Math.max(0, marks.findLastIndex(m => m.top <= under));
      put('solid', y > 8, v => root.classList.toggle('solid', v));
      put('dark', part === 'more' || part === 4, v => root.classList.toggle('dark', v));
      put('bg', part, v => { document.body.style.backgroundColor = v === 'more' ? '#000' : scenesEl[v].dataset.bg; });
      // and the picture you see most of is the one that moves
      let best = -1, most = 0; frames.forEach((t, i) => { const part = (Math.min(t + ch, y + VH) - Math.max(t, y)) / Math.min(ch, VH); if (part > most && part > (i ? .45 : .12)) { most = part; best = i; } });
      active = best; if (active >= 0) wake(); return;
    }
    let next = 0; marks.forEach((m, i) => { if (m.top < y + VH * .78) next = i; });
    // the text leaves as soon as it starts to move away, and is there before the next one lands
    marks.forEach((m, i) => put('on' + i, (m.top - y) < VH * .7 && (y + VH - m.end) < VH * .24, v => pins[i].classList.toggle('on', v)));
    // behind the black section the phone changes places: it is never in both at once
    const end = y > (moreAt + endAt - VH) / 2;
    if (end !== atEnd) { atEnd = end; (end ? endEl : track).prepend(canvas); jump(4); flipped = false; if (end) { const e = place(5); for (const k in e) pose[k].x = e[k]; pose.ry.x -= 2.5; } }
    if (end && !flipped && endAt < y + VH * .6) { flipped = true; wake(); }
    seen = end ? endAt < y + VH && faqAt > y : moreAt > y;
    if (!end && next !== now) { now = next; if (leap) jump(now); wake(); }
    const flow = y + 70 > moreAt;
    put('solid', flow, v => root.classList.toggle('solid', v));
    put('dark', flow ? y + 40 < endAt : now === 4, v => root.classList.toggle('dark', v));
    put('bg', end ? 5 : now, v => { document.body.style.backgroundColor = scenesEl[v].dataset.bg; });
    if (dirty) wake();
  }

  /* ---------- the clocks ---------- */
  const spring = (o, to, w, dt) => {
    const d = o.x - to, e = Math.exp(-w * dt), t = (o.v + w * d) * dt;
    o.x = to + (d + t) * e; o.v = (o.v - w * t) * e;
    if (Math.abs(o.x - to) < 8e-4 && Math.abs(o.v) < 8e-3) { o.x = to; o.v = 0; return false; }
    return true;
  };
  const at = x => ({ x, v: 0 });
  let held = 0, cleared = false; // the icons stay for a moment, then leave by themselves, for good
  const NEAR = 1.36; // how much closer the phone comes when the feed's time is up
  const place = i => {
    return i === 0 && cleared ? calmer[narrow ? 'tall' : 'wide'] : (narrow ? tall : wide)[i];
  };
  const pose = Object.fromEntries(Object.entries(wide[0]).map(([k, v]) => [k, at(v)]));
  const turn = at(0), burst = at(0), tiltX = at(0), tiltY = at(0), LAST = [0, 0, 5, 4.6, 14.3]; // seconds; the pause really takes ten
  const played = [0, 0, 0, 0, 0]; let fall = 0;
  const grounds = scenesEl.map(s => new THREE.Color(s.dataset.bg)), ground = grounds[0].clone();
  function jump(i) { // no journey: be there
    now = i; turn.x = i; turn.v = 0; burst.x = 1; cleared = true; fall = 1; played.forEach((_, k) => { played[k] = +(k < i); });
    const p = place(i); for (const k in p) { pose[k].x = p[k]; pose[k].v = 0; }
    ground.copy(grounds[atEnd ? 5 : i]); dirty = true;
  }
  const toward = (v, to, step) => v < to ? Math.min(to, v + step) : Math.max(to, v - step);

  const leftEl = $('#left'), leftBar = $('#left-bar'), leftNote = $('#left-note'), days = [...$('#day').children];
  let last = 0, going = false, fresh = true, minute = new Date().getMinutes();
  function wake() { if (!document.hidden && !going && ready && (narrow ? active >= 0 : seen)) { going = fresh = true; requestAnimationFrame(frame); } }
  function frame(ms) {
    const gap = fresh ? 1 / 60 : (ms - last) / 1000, dt = Math.min(gap, .1); last = ms;
    if (narrow) return onPhone(dt, gap);
    if (!seen) { going = false; dirty = true; return; }
    if (!fresh) pace(gap); fresh = false; dirty = false;

    let busy = false; const run = v => { if (v) busy = true; };
    if (calm.matches) { if (atEnd) { const e = place(5); for (const k in e) pose[k].x = e[k]; } else { jump(now); played[now] = 1; dirty = false; } }
    else {
      if (!cleared) { held += dt; cleared = now > 0 || held > 1.6; busy = true; }
      const p = place(atEnd && flipped ? 5 : now);
      if (!atEnd || flipped) for (const k in p) run(spring(pose[k], p[k], atEnd ? 4.5 : 7, dt));
      run(spring(turn, now, 6.5, dt)); run(spring(burst, 1, 5, dt));
      run(spring(tiltX, tx, 8, dt)); run(spring(tiltY, ty, 8, dt));
      const f = toward(fall, +cleared, dt / (now ? 1.25 : 1.7)); run(f !== fall); fall = f;
      for (let i = 2; i < 5; i++) { // a scene you left early finishes, or rewinds, quickly
        const v = now === i ? (turn.x > i - .35 ? toward(played[i], 1, dt / LAST[i]) : played[i]) : toward(played[i], +(now > i), dt / .35);
        run(v !== played[i] || (now === i && v < 1)); played[i] = v;
      }
      const g = grounds[atEnd ? 5 : now]; ground.lerp(g, 1 - Math.exp(-dt * 11));
      if (Math.abs(ground.r - g.r) + Math.abs(ground.b - g.b) < .002) ground.copy(g); else busy = true;
    }
    draw(turn.x, played, fall, burst.x, pose, ground); tell();
    if (busy || dirty) requestAnimationFrame(frame); else going = false; // nothing moves: nothing is drawn
  }

  /* one picture: which scene, how far each has played, and where the phone stands */
  function draw(T, played, fall, burst, pose, ground) {
    const near = inOut(span(played[2], .6, .92)) * (1 - smooth(span(T, 2, 2.6)));
    rig.position.set(pose.x.x * halfW, pose.y.x * halfH, 0);
    rig.scale.setScalar(pose.s.x * fit * (1 + near * (NEAR - 1)));
    phone.rotation.set(pose.rx.x + tiltY.x * .16, pose.ry.x * (1 - near * .55) + tiltX.x * .26, pose.rz.x);
    rig.updateMatrixWorld();
    phoneShadow.matrix.multiplyMatrices(onWall, phone.matrixWorld); phoneShadow.matrixWorldNeedsUpdate = true;

    setTiles(fall, burst);
    setFeed(span(T, 1.05, 1.95), played[2]);
    setNotes(span(T, 2, 3), played[3], span(T, 3.05, 3.6));
    show.noise.value = 1 - smooth(span(fall, .2, .5)); show.words.value = span(fall, .35, 1);
    show.up.value = smooth(span(played[2], .3, .5)); show.quiet.value = smooth(span(T, 2.4, 2.8)); show.ask.value = smooth(span(T, 3.35, 3.75)); show.wait.value = span(played[4], 0, .7);

    renderer.setClearColor(ground, 1);
    renderer.render(scene, camera);
  }
  function tell() { // the small readings beside the phone
    const secs = Math.round(600 * (1 - span(played[2], 0, .56)));
    put('left', secs, s => { leftEl.textContent = `${Math.floor(s / 60)}:${two(s % 60)}`; leftBar.style.transform = `scaleX(${s / 600})`; });
    put('note', secs === 0, v => { leftNote.textContent = v ? 'Time’s up. Only the feed closes.' : 'left of 10 minutes of Reels today'; });
    put('day', played[3] > .82 ? 3 : played[3] > .6 ? 2 : played[3] > .3 ? 1 : 0, v => days.forEach((d, i) => d.classList.toggle('on', i < v)));
  }

  /* ---------- phones: each picture keeps its own place in its own scene ---------- */
  const poses = tall.map(p => Object.fromEntries(Object.entries(p).map(([k, v]) => [k, at(v)])));
  poses[5].ry.x -= 2.5; // the last one turns its back when you get there
  function paint(i) {
    const T = Math.min(i, 4), v = views[i];
    if (!v.width || !v.height) return;
    draw(T, played.map((p, k) => i === 5 || k < T ? 1 : k === T ? p : 0), i ? 1 : fall, i ? 1 : burst.x, poses[i], grounds[i]);
    v.getContext('2d', { alpha: false }).drawImage(renderer.domElement, 0, 0, v.width, v.height);
  }
  function onPhone(dt, gap) {
    const i = active; if (i < 0) { going = false; return; }
    if (!fresh) pace(gap); fresh = dirty = false;
    let busy = false; const run = v => { if (v) busy = true; };
    if (calm.matches) { cleared = true; fall = burst.x = 1; if (i > 1 && i < 5) played[i] = 1; const p = place(i); for (const k in p) poses[i][k].x = p[k]; }
    else {
      if (i === 0) {
        if (!cleared) { held += dt; cleared = held > 1.6; busy = true; }
        run(spring(burst, 1, 5, dt)); const f = toward(fall, +cleared, dt / 1.7); run(f !== fall); fall = f;
      }
      const p = place(i); for (const k in p) run(spring(poses[i][k], p[k], i === 5 ? 3 : 5, dt));
      if (i > 1 && i < 5 && played[i] < 1) { played[i] = Math.min(1, played[i] + dt / LAST[i]); busy = true; }
    }
    paint(i); tell();
    if (busy || dirty) requestAnimationFrame(frame); else going = false;
  }
  addEventListener('scroll', read, { passive: true });
  addEventListener('resize', size); new ResizeObserver(size).observe(document.body);
  if (matchMedia('(hover: hover)').matches) addEventListener('pointermove', e => { tx = e.clientX / innerWidth - .5; ty = e.clientY / innerHeight - .5; wake(); }, { passive: true });
  addEventListener('visibilitychange', () => { if (document.hidden) return; const m = new Date().getMinutes(); if (m !== minute) { minute = m; noisy.redraw(); wordy.redraw(); } dirty = true; wake(); });
  size(); if (now && !narrow && !atEnd) jump(now);

  // three.js only follows a material's own reflection strength when the material names its surroundings
  scene.traverse(o => { const m = o.material; if (m && m.envMapIntensity !== undefined && m.envMapIntensity !== 1) m.envMap = scene.environment; });

  /* Prepare every scene before the first one shows, so that none of them stops the scroll later. */
  textures.forEach(t => renderer.initTexture(t));
  await renderer.compileAsync(scene, camera);
  const culled = []; scene.traverse(o => { if (o.frustumCulled) { o.frustumCulled = false; culled.push(o); } });
  renderer.render(scene, camera);
  culled.forEach(o => { o.frustumCulled = true; });
  root.classList.replace('wait', 'live');
  ready = true; if (narrow) views.forEach((_, i) => paint(i)); wake();
}
