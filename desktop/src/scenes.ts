/**
 * Сцены тем для главной и превью. Краски приходят из shared/themes.json (поле sc),
 * те же сцены нарисованы для Android в ui/Scenes.kt — меняем вместе.
 * t — время, a — 0…1: насколько «играет» музыка.
 */
export interface Scene {
  draw(g: CanvasRenderingContext2D, w: number, h: number, t: number, a: number, c: string[]): void;
  /** Где стоит питомец: середина по x и уровень ног. */
  pet(w: number, h: number, t: number, a: number): [number, number];
}

const { sin, cos, PI, floor, abs, max, min, round } = Math;
const rnd = (n: number) => {
  const x = sin(n * 127.1 + 3.7) * 43758.5453;
  return x - floor(x);
};
type G = CanvasRenderingContext2D;
const fill = (g: G, c: string, x: number, y: number, w: number, h: number) => {
  g.fillStyle = c;
  g.fillRect(x, y, w, h);
};
const disc = (g: G, c: string, x: number, y: number, r: number) => {
  g.fillStyle = c;
  g.beginPath();
  g.arc(x, y, max(0, r), 0, 7);
  g.fill();
};
/** Солнце или луна: на широкой сцене справа, на узкой — в углу, чтобы не заходить на текст. */
const sun = (g: G, c: string, w: number, h: number) =>
  w < h * 1.9 ? disc(g, c, w * 0.9, h * 0.1, min(w * 0.08, h * 0.07)) : disc(g, c, w * 0.88, h * 0.29, h * 0.11);
/** Звёзды не попадают за название и кнопку посередине. */
const clear = (x: number, y: number) => abs(x - 0.5) > 0.22 || y > 0.46;
const hill = (g: G, w: number, h: number, f: (x: number) => number, c: string) => {
  g.fillStyle = c;
  g.beginPath();
  g.moveTo(0, h);
  for (let x = 0; x <= w + 5; x += 5) g.lineTo(x, f(x));
  g.lineTo(w, h);
  g.fill();
};

// ---------- Гравюра ----------
const ukR = (w: number, h: number) => max(24, min(w / 11, h / 11));
const ukY = (h: number, R: number, r: number, i: number, t: number, a: number) => h * 0.7 + r * R * 0.62 + sin(i * 0.55 + t * 1.3 + r * 0.8) * R * 0.42 * a;
const ukiyo: Scene = {
  draw(g, w, h, t, a, c) {
    sun(g, c[0], w, h);
    const R = ukR(w, h);
    const rings: [string, number][] = [[c[1], 1.02], [c[2], 0.86], [c[3], 0.8], [c[2], 0.5], [c[4], 0.44]];
    for (let r = 0; h * 0.7 + r * R * 0.62 - R < h; r++)
      for (let i = -1; i < w / R / 2 + 2; i++) {
        const x = i * R * 2 + (r % 2 ? R : 0);
        const y = ukY(h, R, r, i, t, a) + R * 0.5;
        for (const [k, z] of rings) disc(g, k, x, y, R * z);
      }
  },
  pet(w, h, t, a) {
    const R = ukR(w, h);
    const i = round((w * 0.82) / (2 * R));
    return [i * 2 * R, ukY(h, R, 0, i, t, a) - R * 0.48];
  },
};

// ---------- Каньон ----------
const paperY = (i: number, x: number, w: number, h: number, t: number, a: number) =>
  h * (0.6 + i * 0.082) + sin((x / w) * (5 + i * 1.7) + i * 2 + t * 0.35 * (i % 2 ? 1 : -1)) * h * 0.045 + sin((x / w) * 13 + i) * h * 0.012 + sin(t * 2.4 + i * 0.9) * h * 0.012 * a;
const paper: Scene = {
  draw(g, w, h, t, a, c) {
    sun(g, c[0], w, h);
    g.save();
    g.shadowColor = c[1] + "77";
    g.shadowBlur = 16;
    g.shadowOffsetY = -4;
    for (let i = 0; i < 5; i++) hill(g, w, h + 20, (x) => paperY(i, x, w, h, t, a), c[2 + i]);
    g.restore();
  },
  pet: (w, h, t, a) => [w * 0.82, paperY(2, w * 0.82, w, h, t, a) + 2],
};

// ---------- Кассета ----------
const casBox = (w: number, h: number) => {
  const W = min(w * 0.84, h * 0.76);
  const H = W * 0.56;
  return { W, H, x: w / 2 - W / 2, y: h - H - h * 0.05 };
};
const cassette: Scene = {
  draw(g, w, h, t, _a, c) {
    const { W, H, x, y } = casBox(w, h);
    for (let i = 0; i < 3; i++) fill(g, c[i], 0, y + H * (0.36 + i * 0.13), w, H * 0.13 + 1);
    const R = (k: string, X: number, Y: number, A: number, B: number, r: number) => {
      g.fillStyle = k;
      g.beginPath();
      g.roundRect(X, Y, A, B, r);
      g.fill();
    };
    R(c[3], x, y, W, H, W * 0.035);
    R(c[4], x + W * 0.06, y + H * 0.1, W * 0.88, H * 0.66, W * 0.02);
    fill(g, c[0], x + W * 0.06, y + H * 0.22, W * 0.88, H * 0.09);
    R(c[3], x + W * 0.2, y + H * 0.38, W * 0.6, H * 0.28, H * 0.14);
    R(c[5], x + W * 0.24, y + H * 0.86, W * 0.52, H * 0.14, 3);
    for (const [p, s] of [[0.31, 1], [0.69, 0.7]]) {
      const X = x + W * p;
      const Y = y + H * 0.52;
      const r = H * 0.12;
      disc(g, c[5], X, Y, r * (1.05 * s + 0.12));
      disc(g, c[4], X, Y, r * 0.72);
      g.strokeStyle = c[3];
      g.lineWidth = max(1.5, r * 0.16);
      for (let k = 0; k < 6; k++) {
        const q = (k * PI) / 3 + t * 1.8;
        g.beginPath();
        g.moveTo(X + cos(q) * r * 0.36, Y + sin(q) * r * 0.36);
        g.lineTo(X + cos(q) * r * 0.7, Y + sin(q) * r * 0.7);
        g.stroke();
      }
    }
  },
  pet(w, h) {
    const b = casBox(w, h);
    // Есть место — сидит рядом с кассетой, иначе на ней: так он не заходит на название.
    return b.x > 100 ? [b.x + b.W + min(90, b.x * 0.5), b.y + b.H] : [b.x + b.W * 0.84, b.y + 1];
  },
};

// ---------- Манга ----------
const mangaY = (i: number, x: number, w: number, h: number, t: number, a: number) =>
  h * (0.7 + i * 0.12) - abs(sin((x / w) * (7 + i * 2) + t * 0.5 + i)) * h * 0.09 * (1 + 0.55 * a * sin(t * 4 + i));
const manga: Scene = {
  draw(g, w, h, t, a, c) {
    const X = w / 2;
    const Y = h * 0.3;
    const r = max(w * 0.46, h * 0.4);
    const L = w * 1.2;
    g.fillStyle = c[0];
    for (let i = 0; i < 64; i++) {
      const q = (i / 64) * PI * 2 + rnd(i) * 0.06;
      const d = 0.004 + rnd(i + 5) * 0.011;
      const z = r * (0.84 + rnd(i + (a > 0.1 ? floor(t * 5) * 3 : 0)) * 0.2);
      g.beginPath();
      g.moveTo(X + cos(q) * z, Y + sin(q) * z);
      g.lineTo(X + cos(q - d) * L, Y + sin(q - d) * L);
      g.lineTo(X + cos(q + d) * L, Y + sin(q + d) * L);
      g.fill();
    }
    const layer = (i: number, k: string) => {
      hill(g, w, h, (x) => mangaY(i, x, w, h, t, a), k);
      g.strokeStyle = c[0];
      g.lineWidth = 3;
      g.beginPath();
      for (let x = 0; x <= w + 5; x += 5) g.lineTo(x, mangaY(i, x, w, h, t, a));
      g.stroke();
    };
    layer(0, c[1]);
    // Растр: точки крупнее к низу. Рисуем одним путём на ряд — так дешевле.
    g.fillStyle = c[0];
    for (let n = 0, y = h * 0.6; y < h * 0.86; y += 9, n++) {
      const s = min(3.4, ((y - h * 0.57) / h) * 11);
      g.beginPath();
      for (let x = (n % 2) * 4.5; x < w; x += 9)
        if (y > mangaY(0, x, w, h, t, a) + 7) {
          g.moveTo(x + s, y);
          g.arc(x, y, s, 0, 7);
        }
      g.fill();
    }
    layer(1, c[2]);
    layer(2, c[3]);
  },
  pet: (w, h, t, a) => [w * 0.82, mangaY(1, w * 0.82, w, h, t, a) + 1],
};

// ---------- Акварель ----------
const waterL: [number, number, number][] = [[0.62, 0.1, 6], [0.71, 0.085, 8], [0.8, 0.05, 5], [0.89, 0.03, 9]];
const waterY = (i: number, j: number, x: number, w: number, h: number, t: number, a: number) => {
  const [y, m, k] = waterL[i];
  return h * y + j * h * 0.007 * sin((x / w) * 30 + j * 2 + i) - abs(sin((x / w) * k * 0.6 + i * 1.7)) * h * m + sin((x / w) * k * 2.3 + j) * h * 0.012 + sin(t * 1.4 + (x / w) * 4 + i) * h * 0.013 * a;
};
const water: Scene = {
  draw(g, w, h, t, a, c) {
    const blot = (k: string, x: number, y: number, r: number) => {
      const q = g.createRadialGradient(x, y, 0, x, y, r);
      q.addColorStop(0, k + "66");
      q.addColorStop(0.75, k + "44");
      q.addColorStop(1, k + "00");
      g.fillStyle = q;
      g.fillRect(x - r, y - r, r * 2, r * 2);
    };
    blot(c[0], w * 0.84, h * 0.42, h * 0.24);
    blot(c[1], w * 0.77, h * 0.5, h * 0.2);
    blot(c[2], w * 0.12, h * 0.3, h * 0.3);
    for (let i = 0; i < 4; i++) for (let j = 0; j < 4; j++) hill(g, w, h, (x) => waterY(i, j, x, w, h, t, a), c[3 + i] + "48");
    g.strokeStyle = c[7];
    g.lineWidth = 1.6;
    for (let i = 0; i < 5; i++) {
      const x = (w * (0.1 + i * 0.05) + t * 7) % w;
      const y = h * (0.5 - rnd(i) * 0.09);
      const f = 3 + sin(t * 6 + i) * 2 * a;
      g.beginPath();
      g.moveTo(x - 7, y - f);
      g.quadraticCurveTo(x - 3, y - f, x, y);
      g.quadraticCurveTo(x + 3, y - f, x + 7, y - f);
      g.stroke();
    }
  },
  pet: (w, h, t, a) => [w * 0.82, waterY(3, 0, w * 0.82, w, h, t, a) + 3],
};

// ---------- Северное сияние ----------
const aurora: Scene = {
  draw(g, w, h, t, a, c) {
    for (let i = 0; i < 70; i++) if (clear(rnd(i), rnd(i + 70) * 0.7)) fill(g, rnd(i + 3) > 0.5 ? "#ffffff99" : "#ffffff44", rnd(i) * w, rnd(i + 70) * h * 0.7, 1.4, 1.4);
    g.save();
    g.globalCompositeOperation = "lighter";
    const s = max(4, w / 170);
    for (const [k, f, y0] of [["95,240,176", 0, 0.6], ["70,190,230", 2.1, 0.54], ["150,100,240", 4.2, 0.5]] as [string, number, number][])
      for (let x = 0; x < w; x += s) {
        const b = h * y0 + sin((x / w) * 5 + f + t * 0.5) * h * 0.07 + sin((x / w) * 11 + t * 0.3 + f) * h * 0.03;
        const H = h * (0.2 + 0.09 * sin((x / w) * 9 + f * 2 + t * 0.8)) * (0.75 + 0.5 * a * abs(sin(t * 1.8 + (x / w) * 7)));
        const q = g.createLinearGradient(0, b - H, 0, b + h * 0.05);
        q.addColorStop(0, `rgba(${k},0)`);
        q.addColorStop(0.8, `rgba(${k},.3)`);
        q.addColorStop(1, `rgba(${k},0)`);
        g.fillStyle = q;
        g.fillRect(x, b - H, s, H + h * 0.05);
      }
    g.restore();
    hill(g, w, h, (x) => h * 0.83 + sin((x / w) * 6) * h * 0.03, c[0]);
    g.fillStyle = c[1];
    const d = max(9, h / 38);
    for (let i = 0; i < w / d; i++) {
      const x = i * d + rnd(i) * 8;
      const H = h * (0.07 + rnd(i + 20) * 0.12);
      const y = h * 0.96;
      const z = d / 11;
      g.beginPath();
      for (let k = 0; k < 3; k++) {
        g.moveTo(x, y - H + k * H * 0.22);
        g.lineTo(x - (5 + k * 2.6) * z, y - H * 0.5 + k * H * 0.25);
        g.lineTo(x + (5 + k * 2.6) * z, y - H * 0.5 + k * H * 0.25);
      }
      g.fill();
    }
    fill(g, c[1], 0, h * 0.95, w, h);
  },
  pet: (w, h) => [w * 0.82, h * 0.98],
};

// ---------- Пиксель ----------
const pxP = (w: number, h: number) => max(4, round(max(w / 150, h / 75)));
const pxL: [number, number, number][] = [[0.66, 9, 0.1], [0.78, 6, 0.06], [0.89, 11, 0.04]];
const pxY = (i: number, x: number, w: number, h: number, t: number) => {
  const p = pxP(w, h);
  const [y, k, m] = pxL[i];
  return floor((h * y + sin((x / w) * k + i * 2 + floor(t * 4) * 0.08 * (i + 1)) * h * m) / p) * p;
};
const pixel: Scene = {
  draw(g, w, h, t, a, c) {
    const p = pxP(w, h);
    const q = (v: number) => floor(v / p) * p;
    for (let i = 0; i < 40; i++) if (rnd(i + floor(t * 1.5)) > 0.25 && clear(rnd(i), rnd(i + 50) * 0.55)) fill(g, c[1], q(rnd(i) * w), q(rnd(i + 50) * h * 0.55), p * 0.6, p * 0.6);
    const mx = q(w * 0.84);
    const my = q(h * 0.32);
    for (const [x, y, A, B] of [[2, 0, 4, 8], [1, 1, 6, 6], [0, 2, 8, 4]]) fill(g, c[0], mx + x * p, my + y * p, A * p, B * p);
    for (let i = 0; i < 3; i++)
      for (let x = 0; x < w; x += p * 2) {
        const y = pxY(i, x, w, h, t);
        // Лишний пиксель ширины: при дробном масштабе экрана между столбиками видны щели.
        fill(g, c[2 + i], x, y, p * 2 + 1, h - y);
        fill(g, c[5 + i], x, y, p * 2 + 1, p);
      }
    for (let i = 0; i < 4; i++) {
      const x = q(w * 0.07 + i * p * 5);
      const y = q(h * 0.6 - abs(sin(t * 3 + i * 0.7)) * h * 0.07 * a);
      fill(g, c[8], x, y, p * 2, p * 3);
      fill(g, c[9], x, y, p, p * 2);
    }
  },
  pet: (w, h, t) => [w * 0.82, pxY(1, floor((w * 0.82) / (pxP(w, h) * 2)) * pxP(w, h) * 2, w, h, t) + 1],
};

// ---------- Винил ----------
const vinBox = (w: number, h: number) => (w < h * 1.5 ? { R: min(w * 0.6, h * 0.42), Y: h * 0.98 } : { R: h * 0.58, Y: h * 1.1 });
const vinyl: Scene = {
  draw(g, w, h, t, a, c) {
    const lamp = g.createRadialGradient(w * 0.85, 0, 0, w * 0.85, 0, h * 1.1);
    lamp.addColorStop(0, c[0] + "88");
    lamp.addColorStop(1, c[0] + "00");
    g.fillStyle = lamp;
    g.fillRect(0, 0, w, h);
    const { R, Y } = vinBox(w, h);
    const X = w / 2;
    disc(g, "#00000088", X + 5, Y + 3, R * 1.03);
    disc(g, c[1], X, Y, R);
    g.lineWidth = 1;
    for (let i = 0; i < 22; i++) {
      g.strokeStyle = i % 5 ? c[2] : c[3];
      g.beginPath();
      g.arc(X, Y, R * (0.38 + i * 0.027), 0, 7);
      g.stroke();
    }
    g.fillStyle = c[5] + "12";
    for (let k = 0; k < 4; k++) {
      const q = (k * PI) / 2 + 0.5 + sin(t * 0.6) * 0.05;
      g.beginPath();
      g.moveTo(X, Y);
      g.arc(X, Y, R * 0.98, q - 0.16, q + 0.16);
      g.fill();
    }
    disc(g, c[4], X, Y, R * 0.34);
    g.strokeStyle = c[5];
    g.lineWidth = max(1.5, R * 0.012);
    for (let k = 0; k < 5; k++) {
      g.beginPath();
      g.arc(X, Y, R * 0.26, k * 1.257 + t * 1.7, k * 1.257 + t * 1.7 + 0.7);
      g.stroke();
    }
    const px = min(w - 22, X + R * 0.98);
    const py = Y - R * 0.98;
    const ex = X + cos(-0.95) * R * 0.72;
    const ey = Y + sin(-0.95) * R * 0.72;
    g.strokeStyle = c[6];
    g.lineWidth = max(2, R * 0.013);
    g.beginPath();
    g.moveTo(px, py);
    g.lineTo(ex + R * 0.05, ey - R * 0.04);
    g.lineTo(ex, ey + sin(t * 8) * 0.8 * a);
    g.stroke();
    disc(g, c[7], px, py, R * 0.045);
    disc(g, c[6], px, py, R * 0.02);
  },
  pet(w, h) {
    const { R, Y } = vinBox(w, h);
    if (w / 2 - R > 100) return [w / 2 + R + min(90, (w / 2 - R) * 0.5), h - 6];
    const d = R * 0.4;
    return [w / 2 - d, Y - Math.sqrt(R * R - d * d) + 3];
  },
};

const none: Scene = { draw() {}, pet: (w, h) => [w * 0.82, h * 0.92] };

/** Волны «Простой» для превью: на самой главной их рисует Horizon. */
const waves: Scene = {
  draw(g, w, h, t, a, c) {
    [0.45, 0.65, 0.9].forEach((o, i) => {
      g.globalAlpha = o;
      hill(g, w, h, (x) => h * (0.62 + i * 0.12) + sin((x / w) * (5 + i) + t * 0.7 + i * 2) * h * 0.05 * (0.7 + 0.3 * a), c[0]);
    });
    g.globalAlpha = 1;
  },
  pet: (w, h) => [w * 0.82, h * 0.7],
};

export const SCENES: Record<string, Scene> = { none, waves, ukiyo, paper, cassette, manga, water, aurora, pixel, vinyl };
