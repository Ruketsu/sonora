/** Нарисованный котик в наушниках: моргает и шевелит ухом (анимации в styles.css). */
export function Cat({ size = 56 }: { size?: number }) {
  return (
    <svg className="cat" width={size} height={size} viewBox="0 0 64 64" aria-hidden>
      {/* хвост */}
      <path className="cat-tail" d="M46 52c8 0 12-6 10-12" fill="none" stroke="#f2a65a" strokeWidth="4" strokeLinecap="round" />
      {/* тело */}
      <ellipse cx="32" cy="50" rx="15" ry="10" fill="#f2a65a" />
      <ellipse cx="32" cy="53" rx="8" ry="5" fill="#fbd5a8" />
      {/* уши */}
      <path d="M17 24 L19 8 L29 18 Z" fill="#f2a65a" />
      <path d="M20 21 L21 12 L26 18 Z" fill="#f7b9c4" />
      <g className="cat-ear">
        <path d="M47 24 L45 8 L35 18 Z" fill="#f2a65a" />
        <path d="M44 21 L43 12 L38 18 Z" fill="#f7b9c4" />
      </g>
      {/* голова */}
      <ellipse cx="32" cy="29" rx="16" ry="14" fill="#f2a65a" />
      {/* полоски */}
      <path d="M32 15v5M27 16l1 4M37 16l-1 4" stroke="#d9873d" strokeWidth="2" strokeLinecap="round" />
      {/* глаза */}
      <g className="cat-eyes">
        <ellipse cx="25.5" cy="28" rx="2.6" ry="3.2" fill="#2a2333" />
        <ellipse cx="38.5" cy="28" rx="2.6" ry="3.2" fill="#2a2333" />
        <circle cx="26.4" cy="26.8" r="0.9" fill="#fff" />
        <circle cx="39.4" cy="26.8" r="0.9" fill="#fff" />
      </g>
      {/* щёчки, нос, рот */}
      <ellipse cx="21" cy="33" rx="2.5" ry="1.4" fill="#f7a1b0" opacity="0.7" />
      <ellipse cx="43" cy="33" rx="2.5" ry="1.4" fill="#f7a1b0" opacity="0.7" />
      <path d="M30.5 32.5h3l-1.5 1.8z" fill="#e0607a" />
      <path d="M32 34.3c-.6 1.6-2.6 1.9-3.6.8M32 34.3c.6 1.6 2.6 1.9 3.6.8" fill="none" stroke="#2a2333" strokeWidth="1" strokeLinecap="round" />
      {/* усы */}
      <path d="M22 34l-8-1M22 36l-8 2M42 34l8-1M42 36l8 2" stroke="#fff" strokeWidth="0.8" strokeLinecap="round" opacity="0.8" />
      {/* наушники */}
      <path d="M14 30a18 18 0 0 1 36 0" fill="none" stroke="#8b6cff" strokeWidth="3.5" strokeLinecap="round" />
      <rect x="10" y="26" width="7" height="11" rx="3" fill="#8b6cff" />
      <rect x="47" y="26" width="7" height="11" rx="3" fill="#8b6cff" />
      <rect x="11.5" y="28" width="2.5" height="7" rx="1.2" fill="#3fd0c9" />
      <rect x="50" y="28" width="2.5" height="7" rx="1.2" fill="#3fd0c9" />
      {/* нотки */}
      <g className="cat-notes" fill="#3fd0c9">
        <path d="M55 12v6.5a2 2 0 1 1-1.2-1.8V10l5-1.5v6a2 2 0 1 1-1.2-1.8V11z" />
      </g>
    </svg>
  );
}
