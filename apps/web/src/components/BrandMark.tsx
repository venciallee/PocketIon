import { useId } from 'react';
import type { CSSProperties, ReactNode } from 'react';

/**
 * PocketIon brand mark geometry, copied from `assets/brand/icon-spec.json` (24-unit grid).
 * The app icon draws this grid at 75% of the tile, so the viewBox below adds 4 units of
 * margin on every side (24 / 32 = 75%).
 */
const MARK_RING = 'M19.43 8.53A8.2 8.2 0 1 1 13.42 3.92';
const MARK_CHEVRON = 'M8.7 9.5 11.2 12l-2.5 2.5';
const MARK_PROMPT = 'M12.6 14.7h3';
/** Offsets of the ring's gradient; its colours are the `--ring-*` tokens in index.css, so they follow the theme. */
const RING_OFFSETS = [0, 0.35, 0.66, 0.76, 1];

/** The ring in blue, and gold on both sides of its gap; the prompt in the current text colour. */
function MarkPaths({ strokeWidth = 2.2 }: { strokeWidth?: number }) {
  const ringId = useId();
  return (
    <g
      fill="none"
      stroke="currentColor"
      strokeWidth={strokeWidth}
      strokeLinecap="round"
      strokeLinejoin="round"
    >
      <defs>
        <linearGradient id={ringId} gradientUnits="userSpaceOnUse" x1="6.2" y1="17.8" x2="17.8" y2="6.2">
          {RING_OFFSETS.map((offset, index) => (
            <stop key={offset} offset={offset} style={{ stopColor: `var(--ring-${index})` }} />
          ))}
        </linearGradient>
      </defs>
      <path d={MARK_RING} stroke={`url(#${ringId})`} />
      <path d={MARK_CHEVRON} />
      <path d={MARK_PROMPT} />
    </g>
  );
}

/**
 * The bare mark (no tile), its ring in the brand's colours. Use it inline at 12–20px,
 * where a full app-icon tile would be too small to read.
 */
export function PocketIonMark({ className = 'h-4 w-4' }: { className?: string }) {
  return (
    <svg viewBox="0 0 24 24" className={className} aria-hidden="true">
      <MarkPaths />
    </svg>
  );
}

/**
 * The app icon exactly as it looks on a phone: white tile + ink mark in light mode,
 * obsidian tile + white mark in dark mode (iOS Light / Dark appearances).
 * Colours come from `--icon-*` tokens in index.css so the tile follows the site theme.
 */
export function PocketIonBrandBadge({
  className = 'h-7 w-7',
  style,
}: {
  className?: string;
  style?: CSSProperties;
}) {
  return (
    <span
      className={`relative inline-flex shrink-0 items-center justify-center overflow-hidden rounded-[22.37%] ${className}`}
      style={{
        background: 'var(--icon-tile)',
        color: 'var(--icon-ink)',
        boxShadow: 'var(--icon-edge)',
        ...style,
      }}
      aria-hidden="true"
    >
      <svg viewBox="-4 -4 32 32" className="h-full w-full">
        <MarkPaths />
      </svg>
    </span>
  );
}

/**
 * Canonical PocketIon wordmark with explicit top-and-bottom horizontal crossbars on uppercase `I`
 * so `PocketIon` always reads unmistakably as `Pocket` + `Ion` (never `Pocketlon`).
 */
export function PocketIonWordmark({
  className = 'text-[16.5px]',
}: {
  className?: string;
}) {
  return (
    <span
      className={`inline-flex items-baseline font-sans font-semibold tracking-[-0.02em] text-brand-ink select-none ${className}`}
      aria-label="PocketIon"
    >
      <span>Pocket</span>
      <svg
        viewBox="0 0 11 16"
        className="mx-[0.04em] inline-block h-[0.735em] w-[0.505em] translate-y-[0.01em] fill-current"
        aria-hidden="true"
      >
        <rect x="0.8" y="0" width="9.4" height="2.25" rx="0.65" />
        <rect x="4.15" y="0" width="2.7" height="16" />
        <rect x="0.8" y="13.75" width="9.4" height="2.25" rx="0.65" />
      </svg>
      <span>on</span>
    </span>
  );
}

/* ------------------------------------------------------------------ v2 icon badges */

/** The 7 closed accent slots of the PocketIon v2 design system. */
export type BadgeTone = 'emerald' | 'blue' | 'violet' | 'cyan' | 'amber' | 'coral' | 'neutral';

/** Filled glyphs on a 24 grid, the same shapes the apps use inside badges. */
const GLYPHS: Record<string, ReactNode> = {
  qr: (
    <path
      fillRule="evenodd"
      d="M3 3h8v8H3zm2 2v4h4V5zm8-2h8v8h-8zm2 2v4h4V5zM3 13h8v8H3zm2 2v4h4v-4zm8-2h3v3h-3zm5 0h3v3h-3zm-5 5h3v3h-3zm5 0h3v3h-3zM6 6h2v2H6zm10 0h2v2h-2zM6 16h2v2H6z"
    />
  ),
  cloud: <path d="M7 19.5h10.5a4.5 4.5 0 0 0 .7-8.9 6 6 0 0 0-11.6-1.5A5.3 5.3 0 0 0 7 19.5z" />,
  check: <path d="M9.6 16.6 4.9 12l-1.4 1.4 6.1 6.1L20.6 8.5l-1.4-1.4z" />,
  phone: (
    <path
      fillRule="evenodd"
      d="M8 2h8a2.5 2.5 0 0 1 2.5 2.5v15A2.5 2.5 0 0 1 16 22H8a2.5 2.5 0 0 1-2.5-2.5v-15A2.5 2.5 0 0 1 8 2zm2 16.2v1.6h4v-1.6z"
    />
  ),
  shield: (
    <path
      fillRule="evenodd"
      d="M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2zm3.6 6.6-4.6 4.6-2.4-2.4-1.3 1.3 3.7 3.7 5.9-5.9z"
    />
  ),
  branch: (
    <path
      fillRule="evenodd"
      d="M6.5 3a3 3 0 0 1 1 5.8v6.4a3 3 0 1 1-2 0V8.8a3 3 0 0 1 1-5.8zm11 9.2V9a2 2 0 0 0-2-2H13v2.2L9.5 6 13 2.8V5h2.5a4 4 0 0 1 4 4v3.2a3 3 0 1 1-2 0z"
    />
  ),
  clock: (
    <path
      fillRule="evenodd"
      d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm-.9 4.6h1.8v4.6l3.4 2-.9 1.5-4.3-2.6z"
    />
  ),
  chat: (
    <path d="M4 4h16a1.5 1.5 0 0 1 1.5 1.5v10A1.5 1.5 0 0 1 20 17h-9.5L5 21v-4H4a1.5 1.5 0 0 1-1.5-1.5v-10A1.5 1.5 0 0 1 4 4z" />
  ),
  doc: (
    <path
      fillRule="evenodd"
      d="M6.5 2.5h7.8l5.2 5.2v13.8h-13zM13.5 3.6v4.9h4.9zM9 12.5v1.6h6v-1.6zm0 3.3v1.6h4.5v-1.6z"
    />
  ),
};

export type GlyphName = keyof typeof GLYPHS;

/**
 * v2 icon badge: a tinted capsule (tone at 16% with a 30% edge) holding a filled glyph in
 * the tone's text-safe colour. One badge per row/card, never a bordered grey square.
 */
export function IconBadge({
  tone,
  glyph,
  size = 'md',
}: {
  tone: BadgeTone;
  glyph: GlyphName;
  size?: 'sm' | 'md' | 'lg';
}) {
  const dims = {
    sm: 'h-7 w-[34px] [&>svg]:h-[15px] [&>svg]:w-[15px]',
    md: 'h-8 w-10 [&>svg]:h-4 [&>svg]:w-4',
    lg: 'h-11 w-14 [&>svg]:h-[22px] [&>svg]:w-[22px]',
  }[size];
  return (
    <span
      className={`inline-flex shrink-0 items-center justify-center rounded-full ${dims}`}
      style={{
        background: `var(--tone-${tone}-soft)`,
        boxShadow: `inset 0 0 0 1px var(--tone-${tone}-edge)`,
        color: `var(--tone-${tone}-text)`,
      }}
      aria-hidden="true"
    >
      <svg viewBox="0 0 24 24" fill="currentColor">
        {GLYPHS[glyph]}
      </svg>
    </span>
  );
}
