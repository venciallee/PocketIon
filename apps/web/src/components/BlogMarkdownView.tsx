import React, { useState } from 'react';
import { Play, X } from 'lucide-react';

interface BlogMarkdownViewProps {
  content: string;
  resolveAsset: (src: string) => string;
}

interface MediaItem {
  rawAlt: string;
  resolvedSrc: string;
}

const VIDEO_EXT_RE = /\.(mp4|webm|mov)(\?.*)?$/i;
const MEDIA_LINE_RE = /^!\[([^\]]*)\]\(([^)]+)\)$/;

const STUDIO_STAGE_BG =
  'radial-gradient(ellipse 75% 55% at 50% 0%, rgba(255, 255, 255, 0.065) 0%, transparent 72%), linear-gradient(180deg, #101319 0%, #090B0F 100%)';

function parseFigureAlt(rawAlt: string): { figHeader: string; figCaption: string } {
  const dashSplit = rawAlt.split(/\s+—\s+/);
  return {
    figHeader: dashSplit.length > 1 ? dashSplit[0] : '',
    figCaption: dashSplit.length > 1 ? dashSplit.slice(1).join(' — ') : rawAlt,
  };
}

function SingleImageFigure({
  item,
  onOpen,
}: {
  item: MediaItem;
  onOpen: (item: { src: string; alt: string }) => void;
}) {
  const [isPortrait, setIsPortrait] = useState(false);
  const { figHeader, figCaption } = parseFigureAlt(item.rawAlt);

  return (
    <figure className="brand-card-shadow my-8 overflow-hidden rounded-2xl border border-brand-border bg-brand-card">
      {figHeader && (
        <div className="border-b border-brand-border px-5 py-3 font-mono text-[12px] font-semibold tracking-wide text-brand-ink">
          {figHeader}
        </div>
      )}
      <button
        type="button"
        onClick={() => onOpen({ src: item.resolvedSrc, alt: item.rawAlt })}
        className={
          isPortrait
            ? 'group flex w-full cursor-zoom-in items-center justify-center px-6 py-8 transition-opacity hover:opacity-95'
            : 'block w-full cursor-zoom-in bg-[#0B0D11] transition-opacity hover:opacity-95'
        }
        style={isPortrait ? { background: STUDIO_STAGE_BG } : undefined}
        aria-label={item.rawAlt || 'Zoom image'}
      >
        <img
          src={item.resolvedSrc}
          alt={item.rawAlt}
          decoding="async"
          onLoad={(e) => {
            const img = e.currentTarget;
            if (img.naturalWidth > 0 && img.naturalHeight > img.naturalWidth * 1.15) {
              setIsPortrait(true);
            }
          }}
          className={
            isPortrait
              ? 'block max-h-[540px] w-auto max-w-full rounded-[26px] border border-white/[0.1] shadow-[0_24px_60px_rgba(0,0,0,0.65)] transition-transform duration-200 group-hover:scale-[1.015]'
              : 'block h-auto w-full'
          }
        />
      </button>
      {figCaption && (
        <figcaption className="border-t border-brand-border px-5 py-3 text-[13px] leading-relaxed text-brand-inkSec">
          {figCaption}
        </figcaption>
      )}
    </figure>
  );
}

function ImageGalleryGrid({
  items,
  onOpen,
}: {
  items: MediaItem[];
  onOpen: (item: { src: string; alt: string }) => void;
}) {
  const gridCols =
    items.length >= 3
      ? 'grid-cols-1 gap-4 sm:grid-cols-3'
      : 'grid-cols-1 gap-4 sm:grid-cols-2';

  return (
    <div className={`my-8 grid ${gridCols}`}>
      {items.map((item, idx) => {
        const { figHeader, figCaption } = parseFigureAlt(item.rawAlt);
        return (
          <figure
            key={`${item.resolvedSrc}-${idx}`}
            className="brand-card-shadow group flex flex-col overflow-hidden rounded-2xl border border-brand-border bg-brand-card transition-all duration-200 hover:-translate-y-0.5 hover:border-brand-borderStrong"
          >
            <button
              type="button"
              onClick={() => onOpen({ src: item.resolvedSrc, alt: item.rawAlt })}
              className="block w-full cursor-zoom-in overflow-hidden bg-[#F7F8FA]"
              aria-label={item.rawAlt || 'Zoom image'}
            >
              <img
                src={item.resolvedSrc}
                alt={item.rawAlt}
                decoding="async"
                className="block h-auto w-full transition-transform duration-300 group-hover:scale-[1.015]"
              />
            </button>
            {(figHeader || figCaption) && (
              <figcaption className="flex flex-1 flex-col justify-start gap-1 border-t border-brand-border px-3.5 py-3">
                {figHeader && (
                  <span className="font-mono text-[10.5px] font-semibold uppercase tracking-wider text-brand-ink">
                    {figHeader}
                  </span>
                )}
                {figCaption && (
                  <span className="text-[12px] leading-relaxed text-brand-inkSec">
                    {figCaption}
                  </span>
                )}
              </figcaption>
            )}
          </figure>
        );
      })}
    </div>
  );
}

function renderInline(text: string): React.ReactNode[] {
  const normalized = text.replace(/<br\s*\/?>/gi, '\n');
  const lines = normalized.split('\n');

  return lines.map((line, lineIdx) => {
    const tokens: React.ReactNode[] = [];
    const pattern =
      /(\[([^\]]+)\]\(((?:https?:\/\/|\/)[^\s)]+)\)|\*\*([^*]+)\*\*|\*([^*\n]+)\*|`([^`]+)`|(https?:\/\/[^\s<>()]+))/g;
    let lastIndex = 0;
    let match: RegExpExecArray | null;

    while ((match = pattern.exec(line)) !== null) {
      if (match.index > lastIndex) {
        tokens.push(line.slice(lastIndex, match.index));
      }
      if (match[2] && match[3]) {
        const isInternal = match[3].startsWith('/');
        tokens.push(
          <a
            key={`${lineIdx}-${match.index}`}
            href={match[3]}
            target={isInternal ? undefined : '_blank'}
            rel={isInternal ? undefined : 'noreferrer'}
            className="text-brand-ink underline decoration-brand-borderStrong underline-offset-4 transition-colors hover:opacity-80"
          >
            {match[2]}
          </a>,
        );
      } else if (match[4]) {
        tokens.push(
          <strong key={`${lineIdx}-${match.index}`} className="font-semibold text-brand-ink">
            {match[4]}
          </strong>,
        );
      } else if (match[5]) {
        tokens.push(
          <em key={`${lineIdx}-${match.index}`} className="italic text-brand-inkSec">
            {match[5]}
          </em>,
        );
      } else if (match[6]) {
        tokens.push(
          <code
            key={`${lineIdx}-${match.index}`}
            className="rounded-md border border-brand-border bg-brand-elevated px-1.5 py-0.5 font-mono text-[13px] text-brand-ink"
          >
            {match[6]}
          </code>,
        );
      } else if (match[7]) {
        tokens.push(
          <a
            key={`${lineIdx}-${match.index}`}
            href={match[7]}
            target="_blank"
            rel="noreferrer"
            className="break-all text-brand-ink underline decoration-brand-borderStrong underline-offset-4 transition-colors hover:opacity-80"
          >
            {match[7]}
          </a>,
        );
      }
      lastIndex = match.index + match[0].length;
    }

    if (lastIndex < line.length) {
      tokens.push(line.slice(lastIndex));
    }

    return (
      <React.Fragment key={lineIdx}>
        {lineIdx > 0 && <br />}
        {tokens}
      </React.Fragment>
    );
  });
}

function splitTableRow(row: string): string[] {
  return row
    .trim()
    .replace(/^\|/, '')
    .replace(/\|$/, '')
    .split('|')
    .map((cell) => cell.trim());
}

export function BlogMarkdownView({ content, resolveAsset }: BlogMarkdownViewProps) {
  const [lightbox, setLightbox] = useState<{ src: string; alt: string } | null>(null);
  const lines = content.replace(/\r\n/g, '\n').split('\n');
  const blocks: React.ReactNode[] = [];
  let i = 0;

  while (i < lines.length) {
    const trimmed = lines[i].trim();

    if (!trimmed || /^---+$/.test(trimmed)) {
      i += 1;
      continue;
    }

    // Fenced code blocks
    if (trimmed.startsWith('```')) {
      const lang = trimmed.slice(3).trim();
      const codeLines: string[] = [];
      i += 1;
      while (i < lines.length && !lines[i].trim().startsWith('```')) {
        codeLines.push(lines[i]);
        i += 1;
      }
      i += 1;
      blocks.push(
        <div
          key={`code-${i}`}
          className="brand-card-shadow my-6 overflow-hidden rounded-xl border border-brand-border bg-brand-card"
        >
          {lang && (
            <div className="border-b border-brand-border px-4 py-2 font-mono text-[11px] uppercase tracking-wider text-brand-inkMuted">
              {lang}
            </div>
          )}
          <pre className="overflow-x-auto p-4 font-mono text-[13px] leading-relaxed text-brand-ink">
            <code>{codeLines.join('\n')}</code>
          </pre>
        </div>,
      );
      continue;
    }

    // Media placeholder directive: ::media-placeholder[Title | Subtitle | Slot 1 | Slot 2 | Slot 3]
    const placeholderMatch = /^::media-placeholder\[(.+)\]$/.exec(trimmed);
    if (placeholderMatch) {
      const parts = placeholderMatch[1].split('|').map((s) => s.trim());
      const title = parts[0] || 'Demo Video';
      const subtitle = parts[1] || '';
      const slots = parts.slice(2);
      blocks.push(
        <div
          key={`placeholder-${i}`}
          className="brand-card-shadow my-8 rounded-2xl border border-brand-border bg-brand-card p-3.5"
        >
          <div
            className="flex aspect-video max-h-[360px] w-full flex-col items-center justify-center gap-3.5 rounded-xl border border-white/[0.08] px-6 text-center"
            style={{
              background:
                'radial-gradient(ellipse 65% 50% at 50% 0%, rgba(255, 255, 255, 0.085) 0%, transparent 70%), radial-gradient(circle at 50% 55%, rgba(142, 180, 255, 0.075) 0%, transparent 55%), linear-gradient(180deg, #13161D 0%, #0A0C10 100%)',
            }}
          >
            <div className="flex h-14 w-14 items-center justify-center rounded-full bg-[#F7F8F8] text-[#08090A] shadow-[0_10px_32px_rgba(0,0,0,0.55)]">
              <Play className="ml-0.5 h-5 w-5 fill-current" />
            </div>
            <p className="text-[15.5px] font-semibold tracking-tight text-[#F7F8F8]">{title}</p>
            {subtitle && (
              <p className="max-w-md text-[13px] leading-relaxed text-[#8A91A0]">{subtitle}</p>
            )}
          </div>
          {slots.length > 0 && (
            <div className="mt-2.5 grid gap-2.5 sm:grid-cols-3">
              {slots.map((slot, idx) => (
                <div
                  key={idx}
                  className="rounded-xl border border-brand-border bg-brand-subtle px-3 py-3.5 text-center font-mono text-[11.5px] text-brand-inkSec"
                >
                  {slot}
                </div>
              ))}
            </div>
          )}
        </div>,
      );
      i += 1;
      continue;
    }

    // Standalone image or video: ![caption](src)
    const mediaMatch = MEDIA_LINE_RE.exec(trimmed);
    if (mediaMatch) {
      const rawAlt = mediaMatch[1].trim();
      const resolvedSrc = resolveAsset(mediaMatch[2]);
      const isVideo = VIDEO_EXT_RE.test(resolvedSrc) || VIDEO_EXT_RE.test(mediaMatch[2]);

      if (isVideo) {
        const { figHeader, figCaption } = parseFigureAlt(rawAlt);
        blocks.push(
          <figure
            key={`video-${i}`}
            className="brand-card-shadow my-8 overflow-hidden rounded-2xl border border-brand-border bg-brand-card"
          >
            {figHeader && (
              <div className="border-b border-brand-border px-5 py-3 font-mono text-[12px] font-semibold tracking-wide text-brand-ink">
                {figHeader}
              </div>
            )}
            <div
              className="flex items-center justify-center px-5 py-7"
              style={{ background: STUDIO_STAGE_BG }}
            >
              <video
                src={resolvedSrc}
                controls
                playsInline
                preload="metadata"
                className="block max-h-[560px] w-auto max-w-full rounded-[24px] border border-white/[0.12] bg-[#090A0D] shadow-[0_24px_60px_rgba(0,0,0,0.65)]"
              />
            </div>
            {figCaption && (
              <figcaption className="border-t border-brand-border px-5 py-3 text-[13px] leading-relaxed text-brand-inkSec">
                {figCaption}
              </figcaption>
            )}
          </figure>,
        );
        i += 1;
        continue;
      }

      // Group consecutive non-video images (separated only by blank lines) into a side-by-side gallery
      const startIndex = i;
      const gallery: MediaItem[] = [{ rawAlt, resolvedSrc }];
      i += 1;
      while (i < lines.length) {
        let lookahead = i;
        while (lookahead < lines.length && !lines[lookahead].trim()) {
          lookahead += 1;
        }
        if (lookahead >= lines.length) break;
        const nextMatch = MEDIA_LINE_RE.exec(lines[lookahead].trim());
        if (!nextMatch) break;
        const nextResolved = resolveAsset(nextMatch[2]);
        const nextIsVideo = VIDEO_EXT_RE.test(nextResolved) || VIDEO_EXT_RE.test(nextMatch[2]);
        if (nextIsVideo) break;
        gallery.push({ rawAlt: nextMatch[1].trim(), resolvedSrc: nextResolved });
        i = lookahead + 1;
      }

      if (gallery.length === 1) {
        blocks.push(
          <SingleImageFigure
            key={`img-${startIndex}`}
            item={gallery[0]}
            onOpen={setLightbox}
          />,
        );
      } else {
        blocks.push(
          <ImageGalleryGrid
            key={`gallery-${startIndex}`}
            items={gallery}
            onOpen={setLightbox}
          />,
        );
      }
      continue;
    }

    // Headings
    const headingMatch = /^(#{1,3})\s+(.+)$/.exec(trimmed);
    if (headingMatch) {
      const level = headingMatch[1].length;
      const text = headingMatch[2];
      if (level === 1 || level === 2) {
        blocks.push(
          <h2
            key={`h2-${i}`}
            className="mb-4 mt-12 text-[22px] font-bold tracking-[-0.02em] text-brand-ink first:mt-0"
          >
            {renderInline(text)}
          </h2>,
        );
      } else {
        blocks.push(
          <h3
            key={`h3-${i}`}
            className="mb-2.5 mt-7 text-[17px] font-semibold tracking-[-0.01em] text-brand-ink"
          >
            {renderInline(text)}
          </h3>,
        );
      }
      i += 1;
      continue;
    }

    // Blockquotes
    if (trimmed.startsWith('>')) {
      const quoteLines: string[] = [];
      while (i < lines.length && lines[i].trim().startsWith('>')) {
        quoteLines.push(lines[i].trim().replace(/^>\s?/, ''));
        i += 1;
      }
      blocks.push(
        <blockquote
          key={`bq-${i}`}
          className="my-6 border-l-2 border-brand-borderStrong pl-5 text-[15.5px] leading-[1.85] text-brand-inkSec"
        >
          {renderInline(quoteLines.join('\n'))}
        </blockquote>,
      );
      continue;
    }

    // GFM Tables
    if (
      trimmed.startsWith('|') &&
      i + 1 < lines.length &&
      /^\|[\s:|-]+\|$/.test(lines[i + 1].trim())
    ) {
      const headers = splitTableRow(trimmed);
      i += 2;
      const rows: string[][] = [];
      while (i < lines.length && lines[i].trim().startsWith('|')) {
        rows.push(splitTableRow(lines[i]));
        i += 1;
      }
      blocks.push(
        <div
          key={`table-${i}`}
          className="brand-card-shadow my-6 overflow-x-auto rounded-xl border border-brand-border bg-brand-card"
        >
          <table className="w-full border-collapse text-left text-sm">
            <thead>
              <tr className="border-b border-brand-border bg-brand-elevated text-brand-ink">
                {headers.map((h, idx) => (
                  <th key={idx} className="px-4 py-3 font-semibold">
                    {renderInline(h)}
                  </th>
                ))}
              </tr>
            </thead>
            <tbody className="divide-y divide-brand-border text-brand-inkSec">
              {rows.map((row, rIdx) => (
                <tr key={rIdx}>
                  {row.map((cell, cIdx) => (
                    <td key={cIdx} className="px-4 py-3 align-top leading-relaxed">
                      {renderInline(cell)}
                    </td>
                  ))}
                </tr>
              ))}
            </tbody>
          </table>
        </div>,
      );
      continue;
    }

    // Unordered list
    if (/^[-*]\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^[-*]\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^[-*]\s+/, ''));
        i += 1;
      }
      blocks.push(
        <ul key={`ul-${i}`} className="my-4 space-y-2.5 text-[16px] leading-[1.82] text-brand-inkSec">
          {items.map((item, idx) => (
            <li key={idx} className="flex gap-3">
              <span className="mt-2.5 h-1.5 w-1.5 shrink-0 rounded-full bg-brand-inkMuted" />
              <span>{renderInline(item)}</span>
            </li>
          ))}
        </ul>,
      );
      continue;
    }

    // Ordered list
    if (/^\d+\.\s+/.test(trimmed)) {
      const items: string[] = [];
      while (i < lines.length && /^\d+\.\s+/.test(lines[i].trim())) {
        items.push(lines[i].trim().replace(/^\d+\.\s+/, ''));
        i += 1;
      }
      blocks.push(
        <ol key={`ol-${i}`} className="my-4 space-y-2.5 text-[16px] leading-[1.82] text-brand-inkSec">
          {items.map((item, idx) => (
            <li key={idx} className="flex gap-3">
              <span className="font-mono text-xs font-semibold text-brand-inkMuted">{idx + 1}.</span>
              <span>{renderInline(item)}</span>
            </li>
          ))}
        </ol>,
      );
      continue;
    }

    // Standalone inline-code signature line (e.g., `Powered by Gemini Neon`)
    const signatureMatch = /^`([^`]+)`$/.exec(trimmed);
    if (signatureMatch) {
      blocks.push(
        <p key={`sig-${i}`} className="mt-8 font-mono text-[13px] text-brand-inkMuted">
          {signatureMatch[1]}
        </p>,
      );
      i += 1;
      continue;
    }

    // Paragraph
    const paraLines: string[] = [];
    while (
      i < lines.length &&
      lines[i].trim() &&
      !/^#{1,3}\s+/.test(lines[i].trim()) &&
      !/^[-*]\s+/.test(lines[i].trim()) &&
      !/^\d+\.\s+/.test(lines[i].trim()) &&
      !/^---+$/.test(lines[i].trim()) &&
      !/^```/.test(lines[i].trim()) &&
      !/^>/.test(lines[i].trim()) &&
      !MEDIA_LINE_RE.test(lines[i].trim()) &&
      !/^::media-placeholder\[.+\]$/.test(lines[i].trim()) &&
      !/^`[^`]+`$/.test(lines[i].trim()) &&
      !lines[i].trim().startsWith('|')
    ) {
      paraLines.push(lines[i].trim());
      i += 1;
    }

    blocks.push(
      <p key={`p-${i}`} className="mb-5 text-[16px] leading-[1.86] text-brand-inkSec">
        {renderInline(paraLines.join('\n'))}
      </p>,
    );
  }

  return (
    <>
      <div>{blocks}</div>
      {lightbox && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/85 p-4 backdrop-blur-sm"
          onClick={() => setLightbox(null)}
        >
          <button
            type="button"
            onClick={() => setLightbox(null)}
            aria-label="Close preview"
            className="absolute right-5 top-5 rounded-full border border-white/15 bg-black/60 p-2 text-white/80 transition-colors hover:text-white"
          >
            <X className="h-5 w-5" />
          </button>
          <img
            src={lightbox.src}
            alt={lightbox.alt}
            onClick={(e) => e.stopPropagation()}
            className="max-h-[90vh] max-w-[92vw] rounded-xl border border-white/10 shadow-2xl"
          />
        </div>
      )}
    </>
  );
}
