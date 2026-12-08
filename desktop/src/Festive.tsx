import { useEffect, useRef } from "react";
import { themeDef, useUiPrefs } from "./theme";

type Fx = "snow" | "petals" | "leaves" | "fireflies" | "rain";

const LEAF_COLORS = ["#e0782f", "#d9a441", "#c2452d", "#a8612a"];

interface P {
  x: number;
  y: number;
  r: number;
  v: number;
  phase: number;
  rot: number;
  spin: number;
  color: string;
}

/** Анимация сезонной темы поверх окна (не мешает кликам): снег, лепестки, листья, светлячки. */
export function Snow() {
  const ui = useUiPrefs();
  const fx = themeDef(ui.theme).fx as Fx | undefined;
  const on = !!fx && ui.snow !== false;
  const ref = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    const c = ref.current;
    if (!on || !fx || !c || window.matchMedia("(prefers-reduced-motion: reduce)").matches) return;
    const ctx = c.getContext("2d")!;
    let w = 0;
    let h = 0;
    const resize = () => {
      w = c.width = window.innerWidth;
      h = c.height = window.innerHeight;
    };
    resize();
    window.addEventListener("resize", resize);
    const count = fx === "fireflies" ? 28 : fx === "snow" ? 90 : fx === "rain" ? 110 : 40;
    const make = (fresh: boolean): P => ({
      x: Math.random() * w,
      y: fresh ? -10 : Math.random() * h,
      r: fx === "snow" ? 0.8 + Math.random() * 2.2 : fx === "fireflies" ? 1.2 + Math.random() * 1.6 : 4 + Math.random() * 4,
      v: fx === "rain" ? 7 + Math.random() * 5 : fx === "fireflies" ? 0.1 + Math.random() * 0.2 : fx === "snow" ? 0.3 + Math.random() * 0.9 : 0.4 + Math.random() * 0.7,
      phase: Math.random() * Math.PI * 2,
      rot: Math.random() * Math.PI * 2,
      spin: (Math.random() - 0.5) * 0.04,
      color: fx === "leaves" ? LEAF_COLORS[Math.floor(Math.random() * LEAF_COLORS.length)] : fx === "petals" ? (Math.random() < 0.5 ? "#f7a8c4" : "#fbc9da") : "#fff",
    });
    const ps = Array.from({ length: count }, () => make(false));
    let raf = 0;
    let last = performance.now();
    const tick = (now: number) => {
      const dt = Math.min(50, now - last) / 16;
      last = now;
      ctx.clearRect(0, 0, w, h);
      for (let i = 0; i < ps.length; i++) {
        const p = ps[i];
        p.phase += 0.01 * dt;
        p.rot += p.spin * dt;
        if (fx === "fireflies") {
          // светлячки плавают и мерцают
          p.x += Math.sin(p.phase * 1.3) * 0.5 * dt;
          p.y -= p.v * dt;
          if (p.y < -10) ps[i] = { ...make(false), y: h + 5 };
          const glow = 0.35 + 0.65 * Math.abs(Math.sin(p.phase * 2));
          ctx.globalAlpha = glow;
          ctx.fillStyle = "#ffd76a";
          ctx.shadowColor = "#ffcc4d";
          ctx.shadowBlur = 12;
          ctx.beginPath();
          ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
          ctx.fill();
          ctx.shadowBlur = 0;
          continue;
        }
        if (fx === "rain") {
          // капли идут косо; длина штриха зависит от скорости
          p.y += p.v * dt;
          p.x -= p.v * 0.18 * dt;
          if (p.y > h + 20) ps[i] = { ...make(true), x: Math.random() * (w + 200) };
          ctx.globalAlpha = 0.22 + (p.v - 7) / 25;
          ctx.strokeStyle = "#a9c7dd";
          ctx.lineWidth = 1.1;
          ctx.beginPath();
          ctx.moveTo(p.x, p.y);
          ctx.lineTo(p.x + p.v * 0.18 * 2.2, p.y - p.v * 2.2);
          ctx.stroke();
          continue;
        }
        p.y += p.v * dt;
        p.x += Math.sin(p.phase) * (fx === "snow" ? 0.4 : 0.9) * dt;
        if (p.y > h + 10) ps[i] = make(true);
        ctx.globalAlpha = fx === "snow" ? 0.35 + p.r / 5 : 0.85;
        ctx.fillStyle = p.color;
        if (fx === "snow") {
          ctx.beginPath();
          ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2);
          ctx.fill();
        } else {
          ctx.save();
          ctx.translate(p.x, p.y);
          ctx.rotate(p.rot);
          ctx.beginPath();
          if (fx === "petals") ctx.ellipse(0, 0, p.r, p.r * 0.55, 0, 0, Math.PI * 2);
          else {
            // лист — ромбик с черешком
            ctx.moveTo(0, -p.r);
            ctx.quadraticCurveTo(p.r * 0.8, 0, 0, p.r);
            ctx.quadraticCurveTo(-p.r * 0.8, 0, 0, -p.r);
          }
          ctx.fill();
          ctx.restore();
        }
      }
      raf = requestAnimationFrame(tick);
    };
    raf = requestAnimationFrame(tick);
    return () => {
      cancelAnimationFrame(raf);
      window.removeEventListener("resize", resize);
      ctx.clearRect(0, 0, w, h);
    };
  }, [on, fx]);

  return on ? <canvas ref={ref} className="snow" aria-hidden /> : null;
}

/** Гирлянда из мигающих лампочек вверху меню — только в новогодней теме. */
export function Garland() {
  const ui = useUiPrefs();
  if (themeDef(ui.theme).id !== "newyear") return null;
  const colors = ["#e63946", "#f2c14e", "#3fd0c9", "#36c26b", "#8b6cff"];
  return (
    <div className="garland" aria-hidden>
      {Array.from({ length: 11 }, (_, i) => (
        <span key={i} style={{ background: colors[i % colors.length], color: colors[i % colors.length], animationDelay: `${(i % 3) * 0.6}s` }} />
      ))}
    </div>
  );
}
