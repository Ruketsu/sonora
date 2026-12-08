import { useEffect, useRef } from "react";
import { themeDef, useUiPrefs } from "./theme";

/** Снегопад поверх окна (не мешает кликам). Только в теме со снегом и без «уменьшения движения». */
export function Snow() {
  const ui = useUiPrefs();
  const on = !!themeDef(ui.theme).snow && ui.snow !== false;
  const ref = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const c = ref.current;
    if (!on || !c || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const ctx = c.getContext("2d")!;
    let w = 0;
    let h = 0;
    const resize = () => {
      w = c.width = window.innerWidth;
      h = c.height = window.innerHeight;
    };
    resize();
    window.addEventListener("resize", resize);
    const flakes = Array.from({ length: 90 }, () => ({
      x: Math.random() * w,
      y: Math.random() * h,
      r: 0.8 + Math.random() * 2.2,
      v: 0.3 + Math.random() * 0.9,
      phase: Math.random() * Math.PI * 2,
    }));
    let raf = 0;
    let last = performance.now();
    const tick = (now: number) => {
      const dt = Math.min(50, now - last) / 16;
      last = now;
      ctx.clearRect(0, 0, w, h);
      ctx.fillStyle = "rgba(255,255,255,0.85)";
      for (const f of flakes) {
        f.y += f.v * dt;
        f.phase += 0.01 * dt;
        f.x += Math.sin(f.phase) * 0.4 * dt;
        if (f.y > h + 5) {
          f.y = -5;
          f.x = Math.random() * w;
        }
        ctx.globalAlpha = 0.35 + f.r / 5;
        ctx.beginPath();
        ctx.arc(f.x, f.y, f.r, 0, Math.PI * 2);
        ctx.fill();
      }
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => {
      cancelAnimationFrame(raf);
      window.removeEventListener("resize", resize);
      ctx.clearRect(0, 0, w, h);
    };
  }, [on]);

  return on ? <canvas ref={ref} className="snow" aria-hidden /> : null;
}

/** Гирлянда из мигающих лампочек вверху меню. */
export function Garland() {
  const ui = useUiPrefs();
  if (!themeDef(ui.theme).snow) return null;
  const colors = ["#e63946", "#f2c14e", "#3fd0c9", "#36c26b", "#8b6cff"];
  return (
    <div className="garland" aria-hidden>
      {Array.from({ length: 11 }, (_, i) => (
        <span key={i} style={{ background: colors[i % colors.length], color: colors[i % colors.length], animationDelay: `${(i % 3) * 0.6}s` }} />
      ))}
    </div>
  );
}
