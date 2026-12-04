/**
 * Пиксельный фиолетовый котик. Рисуется из карты пикселей (20×18), глаза — отдельным
 * слоем, чтобы котик моргал (анимации в styles.css).
 */
const MAP = [
  "..OO.......OO.......",
  ".OKPO.....OPKO......",
  ".OKKPOOOOOPKKO......",
  "OPPPPPPPPPPPPPO.....",
  "OPLLPPPPPPPLLPO.....",
  "OPPPPPPPPPPPPPO.....",
  "OPPPPPPPPPPPPPO.....",
  "OPPPPPPPPPPPPPO.....",
  "OKKPPPPNPPPPKKO.....",
  "OPPPPPOPOPPPPPO.....",
  ".OPPPPPOPPPPPO......",
  "..OOPPPPPPPOO.......",
  ".OPPWWWWWWWPPO....OO",
  ".OPPWWWWWWWPPO...OPO",
  ".OPPPWWWWWPPPO..OPO.",
  ".OPPPPPPPPPPPOOOPO..",
  ".OPDDPPPPPDDPPPPO...",
  "..OOOOOOOOOOOOOO....",
];

const COLORS: Record<string, string> = {
  O: "#4a3a8f", // контур (светлее фона меню, чтобы силуэт читался)
  P: "#8b6cff", // шерсть
  L: "#b3a0ff", // светлые пятна
  D: "#6c4fe6", // тень на лапках
  K: "#f6a5c0", // ушки и щёчки
  N: "#ff7aa2", // нос
  W: "#efe9ff", // грудка
};

// Открытые глаза 2×2 с бликом и закрытые — линией.
const EYES_OPEN: [number, number, string][] = [
  [3, 6, "#fff"],
  [4, 6, "#1a1430"],
  [3, 7, "#1a1430"],
  [4, 7, "#1a1430"],
  [10, 6, "#fff"],
  [11, 6, "#1a1430"],
  [10, 7, "#1a1430"],
  [11, 7, "#1a1430"],
];
const EYES_CLOSED: [number, number][] = [
  [3, 7],
  [4, 7],
  [10, 7],
  [11, 7],
];

export function Cat({ size = 72 }: { size?: number }) {
  return (
    <svg
      className="pixel-cat"
      width={size}
      height={(size * 18) / 20}
      viewBox="0 0 20 18"
      shapeRendering="crispEdges"
      aria-hidden
    >
      {MAP.flatMap((row, y) =>
        [...row].map((c, x) =>
          COLORS[c] ? <rect key={`${x}-${y}`} x={x} y={y} width={1} height={1} fill={COLORS[c]} /> : null,
        ),
      )}
      <g className="pixel-cat-eyes">
        {EYES_OPEN.map(([x, y, fill]) => (
          <rect key={`o${x}-${y}`} x={x} y={y} width={1} height={1} fill={fill} />
        ))}
      </g>
      <g className="pixel-cat-blink">
        {EYES_CLOSED.map(([x, y]) => (
          <rect key={`c${x}-${y}`} x={x} y={y} width={1} height={1} fill="#1a1430" />
        ))}
      </g>
    </svg>
  );
}
