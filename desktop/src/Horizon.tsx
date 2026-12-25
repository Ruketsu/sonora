import { useEffect, useRef } from "react";

/** Цвет CSS (в т.ч. var(--x)) → [r,g,b]. */
function rgbOf(el: HTMLElement, c: string): [number, number, number] {
  el.style.color = c;
  const m = getComputedStyle(el).color.match(/[\d.]+/g) ?? ["124", "140", "255"];
  return [+m[0], +m[1], +m[2]];
}
const rgba = (c: [number, number, number], a: number) => `rgba(${c[0]},${c[1]},${c[2]},${a})`;

type RGB = [number, number, number];
function toHsl([r, g, b]: RGB): [number, number, number] {
  r /= 255; g /= 255; b /= 255;
  const mx = Math.max(r, g, b), mn = Math.min(r, g, b), l = (mx + mn) / 2;
  if (mx === mn) return [0, 0, l];
  const d = mx - mn;
  const s = l > 0.5 ? d / (2 - mx - mn) : d / (mx + mn);
  const h = mx === r ? (g - b) / d + (g < b ? 6 : 0) : mx === g ? (b - r) / d + 2 : (r - g) / d + 4;
  return [h * 60, s, l];
}
function fromHsl(h: number, s: number, l: number): RGB {
  h = ((h % 360) + 360) % 360; s = Math.min(1, Math.max(0, s)); l = Math.min(1, Math.max(0, l));
  const c = (1 - Math.abs(2 * l - 1)) * s, x = c * (1 - Math.abs(((h / 60) % 2) - 1)), m = l - c / 2;
  const [r, g, b] = h < 60 ? [c, x, 0] : h < 120 ? [x, c, 0] : h < 180 ? [0, c, x] : h < 240 ? [0, x, c] : h < 300 ? [x, 0, c] : [c, 0, x];
  return [Math.round((r + m) * 255), Math.round((g + m) * 255), Math.round((b + m) * 255)];
}
/**
 * Палитра из одного цвета: соседние оттенки, как в сумерках —
 * свечение светлое, дальняя волна светлая и дымчатая, ближняя глубокая.
 */
function palette(base: RGB): { glow: RGB; layers: RGB[]; edges: RGB[] } {
  const [h, s0] = toHsl(base);
  const s = Math.min(0.85, Math.max(0.5, s0));
  return {
    glow: fromHsl(h + 8, s, 0.66),
    layers: [fromHsl(h + 16, s * 0.6, 0.42), fromHsl(h + 4, s * 0.8, 0.34), fromHsl(h - 8, s * 0.85, 0.22)],
    edges: [fromHsl(h + 16, s * 0.7, 0.7), fromHsl(h + 4, s, 0.66), fromHsl(h - 8, s, 0.6)],
  };
}

/** Один цвет — его оттенки; два — дальняя волна от первого, ближняя от второго, средняя между ними. */
function blend(c: RGB[]) {
  if (c.length < 2) return palette(c[0]);
  const mid = c[0].map((v, i) => Math.round((v + c[1][i]) / 2)) as RGB;
  const p = [c[0], mid, c[1]].map(palette);
  return { glow: p[0].glow, layers: p.map((x, i) => x.layers[i]), edges: p.map((x, i) => x.edges[i]) };
}

/**
 * «Горизонт»: слои волн во всю ширину и свечение-«солнце» над ними.
 * На паузе волны почти спокойны, при игре — выше и быстрее.
 */
export function Horizon({ colors, playing, rider }: { colors: string[]; playing: boolean; rider?: React.ReactNode }) {
  const pet = useRef<HTMLDivElement>(null);
  const color = colors.join("|");
  const ref = useRef<HTMLCanvasElement>(null);
  const state = useRef({ playing, color });
  state.current = { playing, color };

  useEffect(() => {
    const cv = ref.current!;
    const g = cv.getContext("2d")!;
    const probe = document.createElement("i");
    probe.style.display = "none";
    cv.parentElement!.appendChild(probe);
    let raf = 0;
    let last = performance.now();
    let t = 0;
    let amp = 0;
    let key = "";
    let pal = palette([124, 140, 255]);
    const reduce = window.matchMedia("(prefers-reduced-motion: reduce)").matches;

    const fit = () => {
      const r = cv.getBoundingClientRect();
      const d = Math.min(2, window.devicePixelRatio || 1);
      cv.width = Math.max(1, Math.round(r.width * d));
      cv.height = Math.max(1, Math.round(r.height * d));
    };
    fit();
    const ro = new ResizeObserver(fit);
    ro.observe(cv);

    const frame = (now: number) => {
      const dt = Math.min(0.05, (now - last) / 1000);
      last = now;
      const { playing, color } = state.current;
      if (color !== key) {
        key = color;
        pal = blend(color.split("|").map((c) => rgbOf(probe, c)));
      }
      amp += ((playing ? 1 : 0) - amp) * 0.04;
      if (!reduce && !document.hidden) t += dt * (0.35 + amp * 0.9);

      const W = cv.width;
      const H = cv.height;
      const s = H / 400; // масштаб амплитуды под высоту
      g.clearRect(0, 0, W, H);

      // «солнце»
      const sun = g.createRadialGradient(W / 2, H * 0.33, 0, W / 2, H * 0.33, H * 0.33);
      sun.addColorStop(0, rgba(pal.glow, 0.42 + amp * 0.18));
      sun.addColorStop(0.5, rgba(pal.glow, 0.12 + amp * 0.06));
      sun.addColorStop(1, rgba(pal.glow, 0));
      g.fillStyle = sun;
      g.fillRect(0, 0, W, H);

      // три слоя волн: дальний → ближний
      const layers: [number, number, [number, number, number]][] = [
        [0.58, 0.9, pal.layers[0]],
        [0.7, 0.95, pal.layers[1]],
        [0.84, 1, pal.layers[2]],
      ];
      const step = Math.max(6, Math.round(W / 160));
      layers.forEach(([base, alpha, c], i) => {
        const a = (14 + amp * 16) * (1 + i * 0.25) * s;
        const fx = 6 / W; // ~ одна-две «горбины» на ширину
        const crest = new Path2D();
        g.beginPath();
        g.moveTo(0, H);
        for (let x = 0; x <= W + step; x += step) {
          const y = H * base + Math.sin(x * fx * 1.6 + t * (0.6 + i * 0.25) + i) * a + Math.sin(x * fx * 4.5 + t * 0.9 + i * 2) * a * 0.35;
          g.lineTo(x, y);
          if (x === 0) crest.moveTo(x, y);
          else crest.lineTo(x, y);
        }
        g.lineTo(W, H);
        g.closePath();
        const gr = g.createLinearGradient(0, H * base - a, 0, H);
        gr.addColorStop(0, rgba(c, alpha));
        gr.addColorStop(0.5, rgba(c, alpha * 0.75));
        gr.addColorStop(1, rgba(c, 0));
        g.fillStyle = gr;
        g.fill();
        g.strokeStyle = rgba(pal.edges[i], 0.55 + amp * 0.25);
        g.lineWidth = Math.max(1, 1.5 * (H / 400));
        g.stroke(crest);
      });

      // Питомец стоит на среднем гребне и качается вместе с ним.
      if (pet.current) {
        const x = (pet.current.offsetLeft + pet.current.offsetWidth / 2) * (W / Math.max(1, cv.clientWidth));
        const a = (14 + amp * 16) * 1.25 * s;
        const y = H * 0.7 + Math.sin(x * (6 / W) * 1.6 + t * 0.85 + 1) * a + Math.sin(x * (6 / W) * 4.5 + t * 0.9 + 2) * a * 0.35;
        pet.current.style.transform = `translateY(${(y * cv.clientHeight) / H - pet.current.offsetHeight + 3}px)`;
      }

      raf = requestAnimationFrame(frame);
    };
    raf = requestAnimationFrame(frame);
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
      probe.remove();
    };
  }, []);

  return (
    <>
      <canvas ref={ref} className="horizon-cv" />
      {rider && (
        <div className="wave-rider" ref={pet}>
          {rider}
        </div>
      )}
    </>
  );
}
