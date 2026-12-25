import { useEffect, useRef } from "react";
import { SCENES } from "./scenes";
import { accentColor, themeDef, ThemeLook, useUiPrefs } from "./theme";

const colorsOf = (look: ThemeLook, accent: string) => look.sc ?? [look.accent ?? accentColor(accent)];

/** Живая сцена темы на главной и в примерке; питомец стоит на её земле. */
export function ThemeScene({ id, look, playing, rider }: { id: string; look: ThemeLook; playing: boolean; rider?: React.ReactNode }) {
  const ui = useUiPrefs();
  const live = ui.snow !== false;
  const ref = useRef<HTMLCanvasElement>(null);
  const pet = useRef<HTMLDivElement>(null);
  const state = useRef({ playing });
  state.current = { playing };
  const colors = colorsOf(look, ui.accent);
  const key = colors.join();

  useEffect(() => {
    const cv = ref.current!;
    const g = cv.getContext("2d")!;
    const scene = SCENES[themeDef(id).scene] ?? SCENES.none;
    const still = !live || window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    let raf = 0;
    let last = 0;
    let t = 2;
    let amp = state.current.playing && !still ? 1 : 0;

    const paint = () => {
      const w = cv.clientWidth;
      const h = cv.clientHeight;
      if (!w || !h) return;
      const d = Math.min(1.5, window.devicePixelRatio || 1);
      const W = Math.round(w * d);
      const H = Math.round(h * d);
      if (cv.width !== W || cv.height !== H) {
        cv.width = W;
        cv.height = H;
      }
      g.setTransform(d, 0, 0, d, 0, 0);
      g.clearRect(0, 0, w, h);
      scene.draw(g, w, h, t, amp, colors);
      if (pet.current) {
        const [x, y] = scene.pet(w, h, t, amp);
        pet.current.style.transform = `translate(${x - pet.current.offsetWidth / 2}px, ${y - pet.current.offsetHeight}px)`;
      }
    };
    const frame = (now: number) => {
      raf = requestAnimationFrame(frame);
      // 30 кадров при игре; на паузе сцена почти стоит — хватает 15.
      if (document.hidden || now - last < (state.current.playing || amp > 0.05 ? 32 : 65)) return;
      const dt = Math.min(0.08, (now - last) / 1000);
      last = now;
      amp += ((state.current.playing ? 1 : 0) - amp) * Math.min(1, dt * 3);
      t += dt * (0.06 + amp * 0.94);
      paint();
    };
    const ro = new ResizeObserver(paint);
    ro.observe(cv);
    if (pet.current) ro.observe(pet.current);
    paint();
    if (!still) raf = requestAnimationFrame(frame);
    return () => {
      cancelAnimationFrame(raf);
      ro.disconnect();
    };
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, key, live]);

  return (
    <>
      <canvas ref={ref} className="scene-cv" />
      {rider && (
        <div className="scene-pet" ref={pet}>
          {rider}
        </div>
      )}
    </>
  );
}

/** Неподвижная миниатюра темы: сцена рисуется крупнее и уменьшается, чтобы детали не слипались. */
export function SceneThumb({ id, look }: { id: string; look: ThemeLook }) {
  const ui = useUiPrefs();
  const ref = useRef<HTMLCanvasElement>(null);
  const colors = colorsOf(look, ui.accent);
  const key = colors.join();
  useEffect(() => {
    const cv = ref.current!;
    const g = cv.getContext("2d")!;
    const w = cv.clientWidth;
    const h = cv.clientHeight;
    const d = window.devicePixelRatio || 1;
    cv.width = Math.round(w * d);
    cv.height = Math.round(h * d);
    const z = 3;
    g.setTransform(d / z, 0, 0, d / z, 0, 0);
    (SCENES[themeDef(id).scene] ?? SCENES.none).draw(g, w * z, h * z, 4, 0.8, colors);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [id, key]);
  return <canvas ref={ref} />;
}
