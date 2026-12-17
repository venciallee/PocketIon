import { useState } from 'react';
import { ArrowUpRight, Download, ExternalLink, Smartphone, X } from 'lucide-react';
import { IconBadge, PocketIonMark } from '../components/BrandMark';
import type { BadgeTone, GlyphName } from '../components/BrandMark';
import { InteractiveDeviceShowcase } from '../components/InteractiveDeviceShowcase';
import { SITE_FLAGS, SITE_LINKS } from '../config/links';
import { useI18n } from '../i18n';

export function HomePage() {
  const { t } = useI18n();
  const [downloadModal, setDownloadModal] = useState<'ios' | 'android' | null>(null);

  // v2 icon badges: one accent slot per item, filled glyphs (no grey bordered squares)
  const stepBadges: Array<{ tone: BadgeTone; glyph: GlyphName }> = [
    { tone: 'blue', glyph: 'qr' },
    { tone: 'cyan', glyph: 'cloud' },
    { tone: 'emerald', glyph: 'check' },
  ];
  const featureBadges: Array<{ tone: BadgeTone; glyph: GlyphName }> = [
    { tone: 'blue', glyph: 'phone' },
    { tone: 'emerald', glyph: 'shield' },
    { tone: 'violet', glyph: 'branch' },
  ];

  return (
    <div>
      {/* Linear-Inspired Editorial Hero */}
      <section className="mx-auto max-w-5xl px-4 pb-10 pt-14 text-center sm:px-6 sm:pt-20">
        <div className="inline-flex items-center gap-2 rounded-full border border-brand-border bg-brand-card/80 py-1 pl-2.5 pr-3 text-xs font-medium text-brand-inkSec backdrop-blur-sm">
          <PocketIonMark className="h-3.5 w-3.5 text-brand-ink" />
          <span>{t.home.eyebrow}</span>
        </div>

        <h1 className="linear-headline mx-auto mt-6 max-w-3xl text-4xl font-semibold tracking-[-0.03em] sm:text-5xl md:text-[56px] md:leading-[1.08]">
          {t.home.headline}
        </h1>

        <p className="mx-auto mt-5 max-w-2xl text-base leading-relaxed text-brand-inkSec sm:text-[17px]">
          {t.home.subtitle}
        </p>

        {/* Primary CTA: App Store download once iOS is live, plus GitHub source link. */}
        <div className="mt-8 flex flex-wrap items-center justify-center gap-3">
          {SITE_FLAGS.iosReleased ? (
            <>
              <a
                href={SITE_LINKS.iosDownload}
                target="_blank"
                rel="noreferrer"
                className="linear-cta inline-flex h-11 items-center gap-2 rounded-full pl-5 pr-4 text-[15px] font-semibold transition-all"
              >
                <Download className="h-4 w-4" />
                <span>{t.home.downloadIos}</span>
                <ArrowUpRight className="h-4 w-4" />
              </a>
              <a
                href={SITE_LINKS.githubRepo}
                target="_blank"
                rel="noreferrer"
                className="glass-btn inline-flex h-11 items-center gap-2 rounded-full pl-5 pr-4 text-[15px] font-semibold transition-colors"
              >
                <span>{t.home.viewOnGithub}</span>
                <ArrowUpRight className="h-4 w-4" />
              </a>
            </>
          ) : SITE_FLAGS.appsComingSoon ? (
            <a
              href={SITE_LINKS.githubRepo}
              target="_blank"
              rel="noreferrer"
              className="linear-cta inline-flex h-11 items-center gap-2 rounded-full pl-5 pr-4 text-[15px] font-semibold transition-all"
            >
              <span>{t.home.viewOnGithub}</span>
              <ArrowUpRight className="h-4 w-4" />
            </a>
          ) : (
            <>
              <button
                type="button"
                onClick={() => setDownloadModal('ios')}
                className="linear-cta inline-flex h-11 items-center gap-2 rounded-full px-5 text-[15px] font-semibold transition-all"
              >
                <Download className="h-4 w-4" />
                <span>{t.home.downloadIos}</span>
              </button>
              <button
                type="button"
                onClick={() => setDownloadModal('android')}
                className="glass-btn inline-flex h-11 items-center gap-2 rounded-full px-5 text-[15px] font-semibold transition-colors"
              >
                <Smartphone className="h-4 w-4" />
                <span>{t.home.downloadAndroid}</span>
              </button>
            </>
          )}
        </div>

        {SITE_FLAGS.iosReleased ? (
          <div className="mt-4 flex flex-wrap items-center justify-center gap-x-4 gap-y-1.5 text-[13px] font-medium text-brand-inkSec">
            <span className="inline-flex items-center gap-2">
              <span className="h-1.5 w-1.5 rounded-full" style={{ background: 'var(--tone-emerald-text)' }} />
              {t.home.iosLiveStatus}
            </span>
            <span className="inline-flex items-center gap-2">
              <span className="h-1.5 w-1.5 rounded-full" style={{ background: 'var(--tone-amber-text)' }} />
              {t.home.otherPlatformsComingSoon}
            </span>
          </div>
        ) : (
          SITE_FLAGS.appsComingSoon && (
            <p className="mt-4 inline-flex items-center gap-2 text-[13px] font-medium text-brand-inkSec">
              <span className="h-1.5 w-1.5 rounded-full" style={{ background: 'var(--tone-amber-text)' }} />
              {t.home.platformsComingSoon}
            </p>
          )
        )}

        <p className="mt-1.5 text-xs text-brand-inkMuted">{t.home.unofficialCaption}</p>
      </section>

      {/* Interactive 3-Device Real UE Showcase */}
      <InteractiveDeviceShowcase />

      {/* 3-Step How It Works Strip */}
      <section className="mx-auto max-w-5xl px-4 pb-8 sm:px-6">
        <div className="brand-card-shadow rounded-[20px] border border-brand-border bg-brand-card p-6 sm:p-7">
          <div className="mb-5 flex items-center gap-2">
            <p className="text-[13px] font-semibold text-brand-inkSec">
              {t.home.stepsTitle}
            </p>
          </div>
          <div className="grid gap-6 md:grid-cols-3">
            {t.home.steps.map((step, idx) => {
              const badge = stepBadges[idx] ?? stepBadges[0];
              return (
                <div key={step.number} className="flex items-start gap-3.5">
                  <IconBadge tone={badge.tone} glyph={badge.glyph} />
                  <div>
                    <h3 className="text-[15px] font-semibold text-brand-ink">
                      <span className="mr-1.5 tabular-nums text-brand-inkMuted">{step.number}</span>
                      {step.title}
                    </h3>
                    <p className="mt-1 text-[13px] leading-relaxed text-brand-inkSec">
                      {step.description}
                    </p>
                  </div>
                </div>
              );
            })}
          </div>
        </div>
      </section>

      {/* 3 Core Feature Cards */}
      <section className="mx-auto max-w-5xl px-4 pb-8 sm:px-6">
        <div className="grid gap-4 md:grid-cols-3">
          {t.home.features.map((feature, idx) => {
            const badge = featureBadges[idx] ?? featureBadges[0];
            return (
              <div
                key={feature.title}
                className="brand-card-shadow rounded-[20px] border border-brand-border bg-brand-card p-6 transition-colors hover:border-brand-borderStrong"
              >
                <IconBadge tone={badge.tone} glyph={badge.glyph} />
                <h3 className="mt-4 text-[15px] font-semibold tracking-tight text-brand-ink">
                  {feature.title}
                </h3>
                <p className="mt-1.5 text-[13px] leading-relaxed text-brand-inkSec">
                  {feature.description}
                </p>
              </div>
            );
          })}
        </div>
      </section>

      {/* Download Modal */}
      {downloadModal && (
        <div
          className="fixed inset-0 z-50 flex items-center justify-center bg-black/65 px-4 backdrop-blur-sm"
          onClick={() => setDownloadModal(null)}
        >
          <div
            className="brand-card-shadow w-full max-w-md rounded-[28px] border border-brand-border bg-brand-card p-6"
            onClick={(e) => e.stopPropagation()}
          >
            <div className="flex items-start justify-between gap-4">
              <h2 className="text-lg font-semibold text-brand-ink">
                {downloadModal === 'ios'
                  ? t.home.downloadModal.iosTitle
                  : t.home.downloadModal.androidTitle}
              </h2>
              <button
                type="button"
                onClick={() => setDownloadModal(null)}
                className="glass-btn inline-flex h-8 w-8 items-center justify-center rounded-full text-brand-inkSec hover:text-brand-ink"
                aria-label={t.home.downloadModal.close}
              >
                <X className="h-4 w-4" />
              </button>
            </div>

            <p className="mt-3 text-sm leading-relaxed text-brand-inkSec">
              {downloadModal === 'ios'
                ? t.home.downloadModal.iosDesc
                : t.home.downloadModal.androidDesc}
            </p>

            <div className="mt-6 flex flex-col gap-2.5">
              <a
                href={
                  downloadModal === 'ios'
                    ? SITE_LINKS.iosDownload
                    : SITE_LINKS.androidDownload
                }
                target="_blank"
                rel="noreferrer"
                className="linear-cta inline-flex h-11 items-center justify-center gap-2 rounded-full px-5 text-[15px] font-semibold transition-all"
              >
                <span>{t.home.downloadModal.openReleases}</span>
                <ExternalLink className="h-4 w-4" />
              </a>
              <a
                href={SITE_LINKS.githubRepo}
                target="_blank"
                rel="noreferrer"
                className="glass-btn inline-flex h-11 items-center justify-center gap-2 rounded-full px-5 text-[15px] font-semibold transition-colors"
              >
                <span>{t.home.downloadModal.buildFromSource}</span>
                <ExternalLink className="h-4 w-4" />
              </a>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
