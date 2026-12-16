"""PocketIon v2 · Motion boards: storyboard frames + live loop + timeline + spec table, iOS & Android."""
from v2common import *
from v2_la_watch import ring, SILVER, TRK

th = 'dark'
t = T[th]
EM, AM, CO, BL, VI = (tone(th, k) for k in ('emerald', 'amber', 'coral', 'blue', 'violet'))
INK, SEC, HAIR, CARD, WELL = t['ink'], t['sec'], t['hair'], t['card'], t['well']
GL = 'background: linear-gradient(180deg, rgba(255,255,255,0.13), rgba(255,255,255,0.05)); border: 1px solid rgba(255,255,255,0.14); box-sizing: border-box;'
NAMES = []


def R(x, y, w, h, r=8, bg=CARD, extra='', inner=''):
    return f'<span style="position: absolute; left: {x}px; top: {y}px; width: {w}px; height: {h}px; border-radius: {r}px; background: {bg}; {extra}">{inner}</span>'


def mphone(inner, w=150, h=300, label='', ms=''):
    cap = f'<div style="display: flex; justify-content: space-between; font-size: 12px; margin-top: 8px; width: {w}px"><span style="font-weight: 600">{label}</span><span style="{MONO}; color: {SEC}">{ms}</span></div>' if label or ms else ''
    return f'<div style="display: flex; flex-direction: column; align-items: flex-start"><div style="position: relative; width: {w}px; height: {h}px; border-radius: 24px; background: #08090A; border: 1px solid rgba(255,255,255,0.12); overflow: hidden">{inner}</div>{cap}</div>'


def chat_bg(w=150, dim=0):
    s = R(10, 14, 22, 22, 11, extra=GL) + R(38, 18, 70, 7, 4, '#2A2B2E') + R(38, 28, 46, 5, 3, '#1E1F22')
    s += R(w - 80, 60, 70, 26, 10, t['bubble']) + R(10, 96, w - 20, 6, 3, '#1E1F22') + R(10, 106, w - 46, 6, 3, '#1E1F22') + R(10, 120, w - 20, 30, 10, CARD)
    s += R(10, 156, w - 20, 30, 10, CARD)
    if dim:
        s += R(0, 0, w, 400, 0, f'rgba(0,0,0,{dim})')
    return s


def composer(w=150, y=262, h=26, inner=''):
    return R(8, y, w - 16, h, h // 2, extra=GL, inner=inner)


def track(rows, total):
    W = 640
    ticks = ''.join(f'<span style="position: absolute; left: {i / total * W:.0f}px; top: 0; bottom: 0; border-left: 1px dashed rgba(255,255,255,0.08)"><span style="position: absolute; top: -18px; left: -10px; {MONO}; font-size: 10.5px; color: {SEC}">{i}</span></span>' for i in range(0, total + 1, 100 if total <= 800 else 200))
    out = []
    for lbl, st, du, col, curve in rows:
        out.append(f'<div style="display: flex; align-items: center; height: 26px"><span style="width: 150px; flex: none; font-size: 12.5px; color: {t["body"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{lbl}</span><span style="position: relative; width: {W}px; height: 26px; flex: none">'
                   f'<span style="position: absolute; left: {st / total * W:.0f}px; width: {max(4, du / total * W):.0f}px; top: 7px; height: 12px; border-radius: 6px; background: {col}"></span>'
                   f'<span style="position: absolute; left: {(st + du) / total * W + 6:.0f}px; top: 5px; {MONO}; font-size: 10.5px; color: {SEC}; white-space: nowrap">{curve}</span></span></div>')
    return f'<div style="position: relative; padding-top: 22px"><div style="position: absolute; left: 150px; top: 22px; bottom: 0; width: {W}px">{ticks}</div>{"".join(out)}</div>'


def spec_table(rows):
    head = f'<div style="display: grid; grid-template-columns: 130px 1fr 150px; gap: 10px; font-size: 11.5px; font-weight: 700; letter-spacing: 0.05em; color: {SEC}; padding-bottom: 6px; border-bottom: 1px solid {HAIR}"><span>ELEMENT</span><span>CHANGE</span><span>TIMING</span></div>'
    body = ''.join(f'<div style="display: grid; grid-template-columns: 130px 1fr 150px; gap: 10px; padding: 7px 0; border-bottom: 1px solid rgba(255,255,255,0.05); font-size: 12.5px; line-height: 1.4"><span style="font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span><span style="{MONO}; font-size: 11.5px; color: {t["body"]}">{c}</span></div>' for a, b, c in rows)
    return head + body


def notes(items):
    return ''.join(f'<div style="display: flex; gap: 10px; padding: 6px 0; font-size: 12.5px; line-height: 1.45"><span style="width: 92px; flex: none; font-weight: 700; color: {c}">{k}</span><span style="color: {t["body"]}">{v}</span></div>' for k, c, v in items)


def board(bid, num, title, principle, live, frames, tl_rows, total, specs, note_items, css=''):
    body = f'''<style>{css}</style>
  <div style="position: absolute; inset: 0; padding: 40px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px">
    <div style="display: flex; align-items: flex-end; justify-content: space-between"><div><div style="font-size: 12.5px; font-weight: 700; letter-spacing: 0.08em; color: {SEC}">MOTION · {num}</div><h1 style="margin: 6px 0 0; font-size: 32px; font-weight: 700; letter-spacing: -0.02em">{title}</h1></div><span style="max-width: 560px; text-align: right; font-size: 14px; line-height: 1.45; color: {SEC}">{principle}</span></div>
    <div style="display: flex; gap: 36px">
      <div style="display: flex; flex-direction: column; gap: 8px; flex: none"><div style="position: relative; width: 220px; height: 450px; border-radius: 34px; background: #08090A; border: 1px solid rgba(255,255,255,0.14); overflow: hidden">{live}</div><span style="font-size: 12px; color: {SEC}">● Live loop</span></div>
      <div style="flex: 1; display: flex; flex-direction: column; gap: 22px; min-width: 0">
        <div style="display: flex; gap: 18px">{"".join(frames)}</div>
        <div style="display: flex; gap: 32px"><div style="flex: none">{track(tl_rows, total)}</div></div>
      </div>
    </div>
    <div style="display: grid; grid-template-columns: 1.25fr 1fr; gap: 40px">
      <div>{spec_table(specs)}</div><div>{notes(note_items)}</div></div>
  </div>'''
    page(bid, f'PocketIon v2 · Motion · {title}', body, 1440, 940, 'dark', bg='#0B0C0E')
    NAMES.append(bid)


IOS_C, AND_C, RM_C = '#D4D6DA', '#8EB4FF', '#B794F6'

# ================================================================= 01 Sheets & popovers
def sheet_frame(p, w=150):
    y = 300 - int(200 * p)
    return chat_bg(w, 0.35 * p) + R(4, y, w - 8, 210, 22, 'rgba(30,31,34,0.94)', 'border: 1px solid rgba(255,255,255,0.14);', R(w // 2 - 14, 6, 20, 3, 2, '#55575C') + R(12, 18, 60, 8, 4, '#3A3B3F') + R(12, 36, w - 32, 40, 12, '#232427') + R(12, 82, w - 32, 40, 12, '#232427'))

board('v2-motion-sheet', '01', 'Sheets & popovers',
      'Sheets rise on a spring from the control that opened them; the page behind dims, never blurs to black. Dismiss follows the finger, then settles with the release velocity.',
      chat_bg(220) + '<span class="m1-scrim" style="position: absolute; inset: 0; background: #000"></span>' + f'<span class="m1-sheet" style="position: absolute; left: 6px; right: 6px; top: 150px; height: 300px; border-radius: 30px; background: rgba(30,31,34,0.94); border: 1px solid rgba(255,255,255,0.14)">{R(96, 8, 26, 4, 2, "#55575C")}{R(18, 26, 90, 10, 5, "#3A3B3F")}{R(16, 52, 176, 54, 16, "#232427")}{R(16, 114, 176, 54, 16, "#232427")}{R(16, 176, 176, 54, 16, "#232427")}</span>' + composer(220, 412, 30),
      [mphone(sheet_frame(0), label='Tap +', ms='0'), mphone(sheet_frame(0.55), label='Rising', ms='120'), mphone(sheet_frame(1.04), label='Overshoot 4pt', ms='260'), mphone(sheet_frame(1), label='Settled', ms='380'), mphone(sheet_frame(0.5), label='Drag to dismiss', ms='—')],
      [('Scrim 0 → 35%', 0, 250, '#55575C', 'ease-out 250'), ('Sheet translateY', 0, 380, IOS_C, 'spring 0.38 / 0.86'), ('Rows fade + 8pt', 90, 200, IOS_C, 'ease-out 200, +30/row'), ('Android sheet', 0, 300, AND_C, 'emphasized-decel 300'), ('Android dismiss', 0, 200, AND_C, 'emphasized-accel 200')], 500,
      [('Floating sheet', 'translateY 100% → 0, 8pt inset, r44', 'spring response .38 damping .86'), ('Scrim', 'opacity 0 → .35 (dark) / .18 (light)', '250ms ease-out'), ('Content', 'rows rise 8pt + fade, stagger 30ms, max 5', '200ms ease-out'), ('Popover / menu', 'scale .92 → 1 from anchor, fade', 'spring .30 / .82'), ('Dismiss', 'follows finger; > 600pt/s or 40% → close', 'velocity-matched spring')],
      [('iOS 26', IOS_C, '.presentationDetents([.medium, .large]); glass sheet; the opening control morphs into the sheet when it is glass (matchedTransitionSource).'), ('Android 16', AND_C, 'ModalBottomSheet with predictive back: sheet scales to 0.9 and follows the back swipe. Motion tokens: emphasizedDecelerate 300ms in, emphasizedAccelerate 200ms out.'), ('Reduce motion', RM_C, 'Cross-fade 150ms, no translate, no overshoot. Scrim still fades.')],
      css='.m1-sheet{transform:translateY(0);animation: m1s 3.2s cubic-bezier(.2,.9,.25,1.04) infinite}.m1-scrim{opacity:.35;animation: m1d 3.2s ease-out infinite}@keyframes m1s{0%,8%{transform:translateY(320px)}30%,70%{transform:translateY(0)}88%,100%{transform:translateY(320px)}}@keyframes m1d{0%,8%{opacity:0}30%,70%{opacity:.35}88%,100%{opacity:0}}')

# ================================================================= 02 Loading
def arc_svg(size, cls=''):
    return f'<svg class="{cls}" width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{SILVER}" stroke-width="2.4" stroke-linecap="round"><path class="m2-dash" d="M12 3.8a8.2 8.2 0 1 1-8.2 8.2" /></svg>'

loading_live = f'''<div style="position: absolute; left: 0; right: 0; top: 40px; display: flex; justify-content: center">{arc_svg(44, 'm2-spin')}</div>
  <div style="position: absolute; left: 14px; right: 14px; top: 116px; display: flex; flex-direction: column; gap: 10px">{''.join(f'<span class="m2-sh" style="display: block; height: 40px; border-radius: 14px; background: {CARD}"></span>' for _ in range(3))}</div>
  <div style="position: absolute; left: 14px; right: 14px; top: 290px; display: grid; grid-template-columns: repeat(7, 1fr); gap: 3px">{''.join(f'<span style="height: 5px; border-radius: 3px; background: {BL if i < 4 else ("#2A2B2E")}" class="{"m2-cur" if i == 4 else ""}"></span>' for i in range(7))}</div>
  <div style="position: absolute; left: 14px; right: 14px; top: 316px; font-size: 13px; line-height: 1.45; color: {t['body']}">Running the load test against staging<span class="m2-caret" style="display: inline-block; width: 7px; height: 14px; margin-left: 2px; background: {INK}; vertical-align: -2px"></span></div>'''

def lf(kind):
    if kind == 'delay':
        return chat_bg() + R(60, 230, 30, 30, 15, 'transparent', f'border: 2px dashed {HAIR}')
    if kind == 'arc':
        return chat_bg() + f'<span style="position: absolute; left: 61px; top: 228px">{arc(th, 28)}</span>'
    if kind == 'skel':
        return R(10, 20, 130, 10, 5, WELL) + ''.join(R(10, 46 + i * 44, 130, 34, 10, CARD, inner=R(8, 9, 22, 16, 8, WELL) + R(38, 9, 70, 6, 3, WELL) + R(38, 20, 44, 5, 3, WELL)) for i in range(5))
    return chat_bg() + R(10, 200, 130, 4, 2, BL) + R(10, 212, 90, 6, 3, '#2A2B2E') + R(102, 210, 6, 10, 1, INK)

board('v2-motion-loading', '02', 'Loading & progress',
      'One spinner — the brand ring — and only after 300 ms. Lists load as skeletons, long runs show step segments, text streams with a caret. Never two loaders for the same thing.',
      loading_live,
      [mphone(lf('delay'), label='< 300 ms: nothing', ms='0–300'), mphone(lf('arc'), label='Ring spinner', ms='300+'), mphone(lf('skel'), label='List skeleton', ms='300+'), mphone(lf('stream'), label='Streaming text', ms='live')],
      [('Show delay', 0, 300, '#3A3B3F', 'no UI'), ('Ring rotate', 300, 1000, IOS_C, 'linear 1000 ∞'), ('Arc length breathe', 300, 1400, IOS_C, 'ease-in-out 1400 ∞'), ('Skeleton shimmer', 300, 1200, '#55575C', 'linear 1200 ∞'), ('Segment fill', 300, 450, BL, 'ease-out 450'), ('Caret blink', 300, 1000, INK, 'steps(2) 1000')], 1800,
      [('Ring spinner', 'open ring rotates; arc length 5 → 24 → 5 of 60', '1000 linear · 1400 ease-in-out'), ('Show delay', 'nothing for 300ms; then fade in 150ms; min visible 500ms', 'avoids flash'), ('Skeleton', 'band of +6% white sweeps left → right', '1200 linear, 24° band'), ('Step segment', 'current segment pulses 60% ↔ 100% opacity', '1600 ease-in-out ∞'), ('Done', 'ring closes into a check (stroke draw 220ms)', 'ease-out 220')],
      [('iOS 26', IOS_C, 'ProgressView replaced by the ring everywhere (chat status, sheets, Live Activity). Pull-to-refresh uses the same ring, scrubbed by the pull distance.'), ('Android 16', AND_C, 'M3 Expressive wavy LinearProgressIndicator for the run strip (amplitude 2dp, wavelength 20dp); the ring for indeterminate spots.'), ('Reduce motion', RM_C, 'Ring stops rotating and pulses opacity; shimmer becomes a static 4% tint; caret stays solid.')],
      css='.m2-spin{animation: ion-spin 1s linear infinite}.m2-dash{stroke-dasharray: 5 60; animation: ion-breathe 1.4s ease-in-out infinite}.m2-sh{background-image: linear-gradient(100deg, rgba(255,255,255,0) 30%, rgba(255,255,255,0.06) 50%, rgba(255,255,255,0) 70%) !important; background-color: #131416 !important; background-size: 200% 100% !important; animation: m2s 1.2s linear infinite}@keyframes m2s{from{background-position: 150% 0}to{background-position: -50% 0}}.m2-cur{background: #8EB4FF !important; animation: m2p 1.6s ease-in-out infinite}@keyframes m2p{50%{opacity:.45}}.m2-caret{animation: m2c 1s steps(2) infinite}@keyframes m2c{50%{opacity:0}}')

# ================================================================= 03 Page transitions
def push_frame(p, w=150):
    old = f'<span style="position: absolute; inset: 0; transform: translateX({-30 * p:.0f}%); opacity: {1 - 0.4 * p:.2f}">' + R(10, 16, 80, 10, 5, '#2A2B2E') + ''.join(R(10, 40 + i * 40, 130, 32, 10, CARD) for i in range(5)) + '</span>'
    new = f'<span style="position: absolute; inset: 0; background: #08090A; transform: translateX({(1 - p) * 100:.0f}%); box-shadow: -8px 0 24px rgba(0,0,0,0.5)">' + chat_bg(w) + '</span>'
    return old + new

board('v2-motion-navigation', '03', 'Page transitions',
      'Push follows the platform: iOS slides with an interactive edge swipe, Android uses shared-axis X and predictive back. Glass controls in the bar morph between pages instead of fading.',
      f'<span class="m3-old" style="position: absolute; inset: 0">{R(14, 24, 110, 12, 6, "#2A2B2E")}{"".join(R(14, 56 + i * 58, 192, 48, 14, CARD) for i in range(6))}</span><span class="m3-new" style="position: absolute; inset: 0; background: #08090A; box-shadow: -10px 0 30px rgba(0,0,0,.6)">{chat_bg(220)}{composer(220, 412, 30)}</span>',
      [mphone(push_frame(0), label='Tap row', ms='0'), mphone(push_frame(0.6), label='Slide in', ms='150'), mphone(push_frame(1), label='Settled', ms='350'), mphone(push_frame(0.4), label='Edge swipe back', ms='interactive')],
      [('New page translateX', 0, 350, IOS_C, 'spring .35 / 1.0'), ('Old page −30% + dim', 0, 350, IOS_C, 'same spring'), ('Bar glass morph', 0, 300, IOS_C, 'matched geometry'), ('Android shared axis X', 0, 300, AND_C, 'emphasized 300'), ('Predictive back scale', 0, 120, AND_C, 'follows gesture')], 500,
      [('Push (iOS)', 'new page 100% → 0; old −30%, 40% dim', 'spring .35 / 1.0 (UIKit default)'), ('Chat → Artifacts', 'zoom from the +128 −14 pill', 'navigationTransition(.zoom)'), ('Drawer', 'slides 0 → 324pt; page shifts with it and dims', 'spring .32 / .9'), ('Android push', 'shared axis X: 30dp slide + fade-through', '300 emphasized'), ('Predictive back', 'page scales to .9, r28, edge follows finger', 'live, commit on release')],
      [('iOS 26', IOS_C, 'NavigationStack defaults; never a custom fade for push. Toolbar glass items with the same id morph across pages (Liquid Glass glassEffectID).'), ('Android 16', AND_C, 'Navigation 3 + predictive back enabled; drawer is a modal drawer with scrim .32, opening 250ms emphasized-decel.'), ('Reduce motion', RM_C, 'Cross-fade 200ms for push and zoom; drawer still slides (it is spatial) but without the page dimming animation.')],
      css='.m3-new{transform:translateX(0);animation: m3n 3.4s cubic-bezier(.2,.9,.3,1) infinite}.m3-old{transform:translateX(-30%);opacity:.6;animation: m3o 3.4s cubic-bezier(.2,.9,.3,1) infinite}@keyframes m3n{0%,12%{transform:translateX(100%)}32%,68%{transform:translateX(0)}88%,100%{transform:translateX(100%)}}@keyframes m3o{0%,12%{transform:translateX(0);opacity:1}32%,68%{transform:translateX(-30%);opacity:.6}88%,100%{transform:translateX(0);opacity:1}}')

# ================================================================= 04 Dynamic Island / Live Updates
def island(w, h, r, inner=''):
    return f'<span style="position: absolute; left: 50%; top: 10px; transform: translateX(-50%); width: {w}px; height: {h}px; border-radius: {r}px; background: #000; border: 1px solid #1A1B1D; display: flex; align-items: center; justify-content: space-between; padding: 0 8px; box-sizing: border-box">{inner}</span>'

def di_frame(k):
    base = R(0, 0, 150, 300, 0, 'linear-gradient(180deg, #1A2033, #0B0C10)')
    if k == 'compact':
        return base + island(96, 22, 11, ring(14, 4 / 7, SILVER, TRK) + f'<span style="{MONO}; font-size: 9px; color: {SEC}">4/7</span>')
    if k == 'needs':
        return base + island(96, 22, 11, ring(14, 4 / 7, SILVER, TRK, dot_color=AM) + dot(AM, 6))
    if k == 'expanded':
        return base + island(138, 92, 26, f'<span style="display: flex; flex-direction: column; gap: 6px; width: 100%; padding: 4px 2px"><span style="display: flex; align-items: center; gap: 6px; font-size: 9px; font-weight: 600">{ring(14, 4 / 7, SILVER, TRK, dot_color=AM)}Run vegeta?</span><span style="{MONO}; font-size: 8px; color: {SEC}">-rate=2000/s</span><span style="display: flex; gap: 4px"><span style="flex: 1; height: 18px; border-radius: 9px; background: #2A2B2E"></span><span style="flex: 2; height: 18px; border-radius: 9px; background: #F4F5F6"></span></span></span>')
    return base + island(96, 22, 11, f'<span style="color: {EM}">{ic("check", 12, EM, 3)}</span><span style="font-size: 9px; color: {SEC}">Allowed</span>')

board('v2-motion-island', '04', 'Dynamic Island & Live Updates',
      'The Island shows the app-icon mark unchanged; progress is the step count beside it. “Needs you” adds one amber dot in the ring’s gap and expands once — never pulses forever.',
      f'<div style="position: absolute; inset: 0; background: linear-gradient(180deg, #1A2033, #0B0C10)"></div><span class="m4-isl" style="position: absolute; left: 50%; top: 12px; transform: translateX(-50%); background: #000; border: 1px solid #1A1B1D; overflow: hidden"><span class="m4-c" style="position: absolute; left: 10px; top: 6px">{ring(20, 4 / 7, SILVER, TRK, dot_color=AM)}</span><span class="m4-x" style="position: absolute; left: 14px; right: 14px; top: 40px; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 600">Run this command?</span><span style="{MONO}; font-size: 10px; color: {SEC}">vegeta attack -rate=2000/s</span><span style="display: flex; gap: 6px"><span style="flex: 1; height: 26px; border-radius: 13px; background: #2A2B2E"></span><span style="flex: 2; height: 26px; border-radius: 13px; background: #F4F5F6"></span></span></span></span>',
      [mphone(di_frame('compact'), label='Running', ms='—'), mphone(di_frame('needs'), label='Needs you', ms='0'), mphone(di_frame('expanded'), label='Expands once', ms='420'), mphone(di_frame('done'), label='Allowed → collapse', ms='+4 s')],
      [('Amber dot at gap', 0, 150, AM, 'fade + scale .6→1'), ('Island expand', 120, 420, IOS_C, 'spring .42 / .78'), ('Content fade-in', 300, 180, IOS_C, 'ease-out 180'), ('Haptic', 120, 20, AM, '.notification(.warning)'), ('Android chip pulse', 0, 600, AND_C, '1× scale 1→1.06→1')], 700,
      [('Progress', 'trailing step count 3/7 → 4/7 (numeric roll)', 'numericText 250'), ('Needs you', 'amber dot appears at the gap; island expands once', 'spring .42 / .78'), ('Allowed', 'dot fades, trailing shows a check, collapses after 4s', '150 fade · spring .35'), ('Done', 'mark turns emerald + check, compact 8s, then ends', 'end after 8s'), ('Failed', 'coral dot in the gap, no expansion', 'fade 150')],
      [('iOS 26', IOS_C, 'ActivityKit: compact leading = ring, trailing = step 4/7 or dot. Expanded only for approval; alertConfiguration once per request, never for progress.'), ('Android 16', AND_C, 'Live Updates (ProgressStyle notification): segments = steps, status-bar chip shows ring + 4/7; promoted ongoing notification, chip pulses once when it needs you.'), ('Reduce motion', RM_C, 'No expansion animation — Island swaps state with a 150ms cross-fade; ring fills without spring.')],
      css='.m4-isl{width:204px;height:140px;border-radius:40px;animation: m4 4s cubic-bezier(.3,1.2,.4,1) infinite}@keyframes m4{0%,20%{width:110px;height:32px;border-radius:16px}36%,76%{width:204px;height:140px;border-radius:40px}92%,100%{width:110px;height:32px;border-radius:16px}}.m4-x{animation: m4x 4s ease-out infinite}@keyframes m4x{0%,30%{opacity:0;transform:translateY(-6px)}40%,72%{opacity:1;transform:none}80%,100%{opacity:0}}')

# ================================================================= 05 Expand & collapse
def code_lines(n, w=128):
    return ''.join(R(8, 8 + i * 9, w - (i * 17 % 40), 4, 2, '#3A3B3F') for i in range(n))

def ex_frame(p):
    h = 40 + int(70 * p)
    fade = R(0, h - 22, 134, 22, 0, 'linear-gradient(180deg, rgba(11,12,14,0), #0B0C0E)') if p < 1 else ''
    return chat_bg() + R(8, 120, 134, h + 40, 16, 'rgba(40,41,44,0.95)', 'border: 1px solid rgba(255,255,255,0.12);', R(8, 8, 60, 6, 3, '#4A4B4F') + R(0, 22, 134, h, 0, '#0B0C0E', inner=code_lines(min(12, 4 + int(8 * p))) + fade) + R(47, h + 14, 40, 14, 7, '#2A2B2E'))

board('v2-motion-expand', '05', 'Expand & collapse',
      'Long commands, thinking, tool groups and diff files all expand the same way: the header stays put, height springs, content fades in a beat later. The risk tokens stay visible when collapsed.',
      chat_bg(220) + f'<span class="m5-card" style="position: absolute; left: 10px; right: 10px; bottom: 60px; border-radius: 22px; background: rgba(40,41,44,0.96); border: 1px solid rgba(255,255,255,0.12); overflow: hidden">{R(12, 12, 90, 8, 4, "#4A4B4F")}<span class="m5-code" style="position: absolute; left: 10px; right: 10px; top: 32px; border-radius: 12px; background: #0B0C0E; overflow: hidden">{code_lines(14, 170)}</span>{R(12, 0, 176, 30, 15, "#F4F5F6", "position: absolute; top: auto; bottom: 10px;")}</span>' + composer(220, 412, 30),
      [mphone(ex_frame(0), label='Collapsed · 3 lines', ms='0'), mphone(ex_frame(0.5), label='Height springs', ms='140'), mphone(ex_frame(1), label='Expanded', ms='320'), mphone(ex_frame(0.02), label='Collapse', ms='240')],
      [('Chevron rotate 180°', 0, 200, IOS_C, 'ease-in-out 200'), ('Height', 0, 320, IOS_C, 'spring .32 / .9'), ('Fade mask out', 0, 120, '#55575C', 'linear 120'), ('Revealed lines fade', 60, 180, IOS_C, 'ease-out 180'), ('Collapse height', 0, 240, AND_C, 'spring .24 / 1')], 400,
      [('Command (dock)', '3 lines + fade; “Show all 12 lines” pill on the fade; max 50% screen, then scroll inside', 'spring .32 / .9'), ('Risk tokens', 'rm -rf, sudo, --network host… shown above the code, always', 'no animation'), ('Thinking / tool group', 'single row → list; header anchored (scroll anchoring)', 'spring .30 / .9'), ('Diff file', 'collapsed header ↔ hunks; “64 unchanged lines” expands in place', 'spring .32 / .9'), ('Allow while collapsed', 'allowed; Details sheet shows the full command', '—')],
      [('iOS 26', IOS_C, 'withAnimation(.spring(response: 0.32, dampingFraction: 0.9)); DisclosureGroup for thinking; mask with LinearGradient. VoiceOver: “Show all 12 lines, button, collapsed”.'), ('Android 16', AND_C, 'AnimatedVisibility(expandVertically + fadeIn) with MotionScheme.expressive().defaultSpatialSpec(); chevron uses animateFloatAsState.'), ('Watch', SILVER, 'Long command shows 2 lines; Digital Crown scrolls the full command before “Hold to allow” enables.'), ('Reduce motion', RM_C, 'Height snaps, content cross-fades 120ms.')],
      css='.m5-code{height:200px;animation: m5 3.4s cubic-bezier(.3,1,.4,1) infinite}@keyframes m5{0%,15%{height:40px}40%,70%{height:200px}90%,100%{height:40px}}.m5-card{height:284px;animation: m5c 3.4s cubic-bezier(.3,1,.4,1) infinite}@keyframes m5c{0%,15%{height:124px}40%,70%{height:284px}90%,100%{height:124px}}')

# ================================================================= 06 Composer
def comp_frame(k):
    base = chat_bg()
    plus = R(6, 7, 12, 12, 6, 'transparent', inner=ic('plus', 12, INK, 2.4))
    if k == 'idle':
        return base + composer(150, 262, 26, plus + R(26, 10, 60, 6, 3, '#3A3B3F') + R(112, 6, 14, 14, 7, 'transparent', inner=ic('mic', 13, SEC)))
    if k == 'typing':
        return base + composer(150, 226, 62, plus.replace('top: 7px', 'top: 42px') + R(10, 10, 110, 6, 3, '#C9CBD0') + R(10, 22, 80, 6, 3, '#C9CBD0') + R(108, 38, 20, 20, 10, '#F4F5F6', inner=ic('up', 12, '#08090A', 2.8)))
    if k == 'chip':
        return base + composer(150, 206, 82, R(8, 8, 62, 16, 8, 'rgba(255,255,255,0.12)') + plus.replace('top: 7px', 'top: 62px') + R(10, 32, 110, 6, 3, '#C9CBD0') + R(108, 58, 20, 20, 10, '#F4F5F6', inner=ic('up', 12, '#08090A', 2.8)))
    return base + composer(150, 262, 26, plus + R(26, 10, 60, 6, 3, '#3A3B3F') + R(110, 4, 18, 18, 9, '#2A2B2E', inner=R(5, 5, 8, 8, 2, CO)))

board('v2-motion-composer', '06', 'Composer',
      'Three parts, always: + │ text │ one action. The action morphs — mic when empty, send when there is text, stop while the agent runs — so the bar never grows sideways.',
      chat_bg(220) + f'<span class="m6-bar" style="position: absolute; left: 10px; right: 10px; bottom: 16px; border-radius: 22px; {GL}"><span style="position: absolute; left: 10px; bottom: 9px">{ic("plus", 18, INK, 2.2)}</span><span class="m6-txt" style="position: absolute; left: 14px; right: 50px; top: 12px; font-size: 13px; line-height: 1.4; color: {INK}">Use 1000/s instead — staging is smaller than prod.</span><span class="m6-ph" style="position: absolute; left: 40px; bottom: 11px; font-size: 13px; color: {t["muted"]}">Reply…</span><span class="m6-mic" style="position: absolute; right: 10px; bottom: 7px; width: 26px; height: 26px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic("mic", 17)}</span><span class="m6-send" style="position: absolute; right: 6px; bottom: 5px; width: 30px; height: 30px; border-radius: 15px; background: #F4F5F6; display: flex; align-items: center; justify-content: center">{ic("up", 16, "#08090A", 2.6)}</span></span>',
      [mphone(comp_frame('idle'), label='Idle · mic', ms='0'), mphone(comp_frame('typing'), label='Typing · send', ms='120'), mphone(comp_frame('chip'), label='+ attachment chip', ms='240'), mphone(comp_frame('run'), label='Sent · stop', ms='420')],
      [('Height per line', 0, 220, IOS_C, 'spring .25 / 1'), ('mic → send', 0, 160, IOS_C, 'scale .7→1 + fill'), ('Chip in from +', 120, 260, IOS_C, 'spring .3 / .8'), ('Message flies up', 300, 320, IOS_C, 'spring .35 / .85'), ('send → stop', 300, 180, CO, 'shape morph 180'), ('Keyboard ride', 0, 250, '#55575C', 'keyboard curve 7')], 700,
      [('Action slot', 'mic (empty) → send (text) → stop (running, empty); one 38pt slot', 'scale .7→1, 160ms'), ('Height', '50pt pill → up to 6 lines, then scrolls; radius 25 → 29 with 10pt inner padding so the action stays concentric', 'spring .25 / 1'), ('Attachment chip', 'scales out of the + button into the chip row', 'spring .30 / .8'), ('Send', 'text lifts into a bubble at its final position (matched geometry)', 'spring .35 / .85'), ('Queue while running', 'bubble shrinks into the “Queued · 2” pill above the bar', 'spring .30 / .9')],
      [('Model chip', AM, 'Collapsed (empty, keyboard down): one row — +, text, mic or Stop. Focused or holding a draft: two rows — text, then + · model chip · mic/Send (Stop while running). Permission stays in the + sheet.'), ('iOS 26', IOS_C, 'GlassEffectContainer around the bar; send/stop share one glassEffectID so they morph. Long-press send → Queue / Steer now / Stop & send.'), ('Android 16', AND_C, 'Send ↔ stop as a 48dp rounded square that morphs corner radius (M3 Expressive shape morph). Press: radius 16 → 12dp.'), ('Reduce motion', RM_C, 'Icon cross-fades, no scale; height still changes (layout), without spring.')],
      css='.m6-bar{height:84px;animation: m6b 4s cubic-bezier(.3,1,.4,1) infinite}@keyframes m6b{0%,15%{height:44px}30%,80%{height:84px}95%,100%{height:44px}}.m6-txt{opacity:1;animation: m6t 4s ease infinite}@keyframes m6t{0%,18%{opacity:0}30%,80%{opacity:1}92%,100%{opacity:0}}.m6-ph{opacity:0;animation: m6p 4s ease infinite}@keyframes m6p{0%,15%{opacity:1}20%,90%{opacity:0}100%{opacity:1}}.m6-mic{opacity:0;animation: m6p 4s ease infinite}.m6-send{opacity:1;animation: m6s 4s cubic-bezier(.3,1.4,.5,1) infinite}@keyframes m6s{0%,16%{transform:scale(.6);opacity:0}26%,82%{transform:scale(1);opacity:1}92%,100%{transform:scale(.6);opacity:0}}')

# ================================================================= 07 Voice
def bars(n=18, h=22, color=INK, cls=''):
    import math
    return ''.join(f'<span class="{cls}" style="width: 3px; height: {max(3, abs(math.sin(i * .7)) * h):.0f}px; border-radius: 2px; background: {color}; animation-delay: {i * 70}ms"></span>' for i in range(n))

def v_frame(k):
    base = chat_bg()
    if k == 'tap':
        return base + composer(150, 262, 26, R(112, 4, 18, 18, 9, 'rgba(255,255,255,0.16)', inner=ic('mic', 12, INK)))
    if k == 'morph':
        return base + composer(150, 258, 30, R(8, 8, 14, 14, 7, '#2A2B2E') + f'<span style="position: absolute; left: 28px; right: 28px; top: 8px; height: 14px; display: flex; align-items: center; gap: 2px">{bars(14, 10)}</span>')
    if k == 'rec':
        return base + composer(150, 226, 62, R(10, 10, 112, 6, 3, '#C9CBD0') + R(10, 22, 60, 6, 3, '#6A6C72') + R(8, 40, 14, 14, 7, '#2A2B2E') + f'<span style="position: absolute; left: 28px; right: 30px; top: 40px; height: 14px; display: flex; align-items: center; gap: 2px">{bars(14, 12)}</span>' + R(112, 37, 20, 20, 10, '#F4F5F6', inner=R(6, 6, 8, 8, 2, '#08090A')))
    return base + composer(150, 226, 62, R(10, 10, 112, 6, 3, '#C9CBD0') + R(10, 22, 90, 6, 3, '#C9CBD0') + R(108, 38, 20, 20, 10, '#F4F5F6', inner=ic('up', 12, '#08090A', 2.8)))

board('v2-motion-voice', '07', 'Voice input',
      'The mic grows into the bar: no full-screen takeover. Words stream in, unconfirmed tail in grey. Stop keeps the text editable — voice never sends on its own.',
      chat_bg(220) + f'<span style="position: absolute; left: 10px; right: 10px; bottom: 16px; height: 96px; border-radius: 24px; {GL}"><span style="position: absolute; left: 14px; right: 14px; top: 12px; font-size: 13px; line-height: 1.4">Use one thousand per second <span style="color: {SEC}">instead</span></span><span style="position: absolute; left: 10px; bottom: 10px; width: 30px; height: 30px; border-radius: 15px; background: rgba(255,255,255,.1); display: flex; align-items: center; justify-content: center">{ic("close", 14, INK, 2.4)}</span><span style="position: absolute; left: 48px; right: 48px; bottom: 16px; height: 18px; display: flex; align-items: center; gap: 3px">{bars(26, 18, INK, "m7-b")}</span><span style="position: absolute; right: 8px; bottom: 8px; width: 34px; height: 34px; border-radius: 17px; background: #F4F5F6; display: flex; align-items: center; justify-content: center">{R(12, 12, 10, 10, 2, "#08090A")}</span></span>',
      [mphone(v_frame('tap'), label='Tap mic', ms='0'), mphone(v_frame('morph'), label='Mic → waveform', ms='260'), mphone(v_frame('rec'), label='Streaming words', ms='live'), mphone(v_frame('stop'), label='Stop → editable', ms='+200')],
      [('Haptic start', 0, 20, AM, '.impact(.light)'), ('Bar morph', 0, 260, IOS_C, 'spring .3 / .85'), ('Waveform', 260, 440, INK, 'RMS @ 30 fps'), ('Word fade-in', 260, 120, IOS_C, 'ease-out 120 / word'), ('Stop morph back', 560, 200, IOS_C, 'spring .25 / 1')], 800,
      [('Start', 'mic scales into a 38pt stop; bar grows to 2 rows', 'spring .30 / .85'), ('Waveform', 'bar heights from mic RMS, 3pt bars, 30fps, last 7 fade', 'live'), ('Transcript', 'confirmed words in ink, tentative tail in secondary', 'fade 120 per word'), ('Stop', 'back to typing state; send appears; text stays', 'spring .25 / 1'), ('Cancel', '× or swipe left; text fades out', '150 ease-in')],
      [('iOS 26', IOS_C, 'SpeechAnalyzer on device; start/stop haptics; works while the agent runs (dictation goes into Queue/Steer like typed text).'), ('Android 16', AND_C, 'SpeechRecognizer with EXTRA_PREFER_OFFLINE; waveform in primary (#8EB4FF) to match M3 focus colour.'), ('Watch', SILVER, 'Full-screen waveform is fine on the wrist; Send is the only filled button.'), ('Reduce motion', RM_C, 'Waveform becomes a single level meter; morphs cross-fade.')],
      css='.m7-b{animation: m7 .9s ease-in-out infinite alternate; transform-origin: center}@keyframes m7{from{transform:scaleY(.35)}to{transform:scaleY(1)}}')

# ================================================================= 08 Model switch
def model_rows(sel, w=150, tick=True, mid=False):
    out = ''
    names = ['Neon', 'Flash', 'Sonnet', 'GPT']
    y = 40
    for i, n in enumerate(names):
        if i == sel:
            hh = 64 if not mid else 50
            out += R(8, y, w - 16, hh, 14, '#232427', 'border: 1px solid rgba(255,255,255,0.18);', R(10, 10, 50, 7, 4, '#C9CBD0') + (R(w - 36, 8, 10, 10, 5, 'transparent', inner=ic('check', 10, INK, 3)) if tick else '') + (R(8, 32, w - 32, 18, 9, 'rgba(0,0,0,0.3)', inner=R(2 + (1 if sel == 0 else 0) * 0, 2, 30, 14, 7, '#F4F5F6', f'left: {2 + (64 if sel == 0 else 32)}px') ) if not mid else ''))
            y += hh + 6
        else:
            out += R(8, y, w - 16, 26, 10, '#18191B', inner=R(10, 10, 40, 6, 3, '#6A6C72'))
            y += 32
    return R(4, 20, w - 8, 280, 22, 'rgba(30,31,34,0.94)', 'border: 1px solid rgba(255,255,255,0.14);', R(12, 14, 40, 8, 4, '#3A3B3F') + out)

board('v2-motion-model', '08', 'Model switch',
      'The selected card is one object that moves: it leaves the old row, lands on the tapped one and grows its effort control there. Rows around it make room on the same spring.',
      f'<span style="position: absolute; left: 6px; right: 6px; top: 60px; bottom: 6px; border-radius: 30px; background: rgba(30,31,34,0.94); border: 1px solid rgba(255,255,255,0.14)">{R(18, 16, 70, 10, 5, "#3A3B3F")}{"".join(R(14, 46 + i * 62, 180, 52, 16, "#18191B", inner=R(14, 20, 70 + i * 6, 8, 4, "#6A6C72")) for i in range(4))}<span class="m8-sel" style="position: absolute; left: 14px; width: 180px; height: 52px; border-radius: 16px; background: #232427; border: 1px solid rgba(255,255,255,0.2)">{R(14, 14, 80, 9, 5, "#E8EAEE")}<span style="position: absolute; right: 12px; top: 12px">{ic("check", 14, INK, 3)}</span>{R(12, 30, 150, 14, 7, "rgba(0,0,0,0.35)", inner=R(54, 2, 44, 10, 5, "#F4F5F6"))}</span></span>',
      [mphone(model_rows(0), label='Neon selected', ms='0'), mphone(model_rows(0, mid=True, tick=False), label='Card lifts, check out', ms='0–90'), mphone(model_rows(1, mid=True, tick=False), label='Moves to Flash', ms='90–350'), mphone(model_rows(1), label='Effort grows · check', ms='350–520')],
      [('Press scale .98', 0, 90, IOS_C, 'ease-out 90'), ('Old check fade', 0, 90, '#55575C', 'ease-in 90'), ('Card frame move', 90, 260, IOS_C, 'spring .35 / .86'), ('Rows reflow', 90, 260, '#55575C', 'same spring'), ('Effort seg grow', 300, 180, IOS_C, 'spring .3 / .9'), ('Check draw', 350, 170, INK, 'stroke 170'), ('Haptic', 350, 20, AM, '.selection')], 600,
      [('Selected card', 'matchedGeometryEffect id “selected”; frame from old row to new row', 'spring .35 / .86'), ('Effort control', 'segmented Low · Medium · High · Extra High grows in; thumb on model default', 'spring .30 / .9'), ('Check', 'trim 0 → 1 on the new card', '170 ease-out'), ('Composer chip', '“Gemini 4 Neon · High” → “Claude Opus 5.5 · Medium”; chip width follows the label', 'numericText / 150 fade'), ('Quota tiles', 'bars animate to the new model’s quota', '300 ease-out')],
      [('iOS 26', IOS_C, 'One matchedGeometryEffect inside the sheet; contentTransition(.numericText()) for the row value; sensoryFeedback(.selection).'), ('Android 16', AND_C, 'SharedTransitionLayout + Modifier.sharedBounds for the card; segmented button thumb uses spring(stiffness = Medium).'), ('Reduce motion', RM_C, 'Selection highlight cross-fades in place (150ms); effort control appears without growing.')],
      css='.m8-sel{top:108px;height:52px;animation: m8 3.6s cubic-bezier(.3,1,.4,1) infinite}@keyframes m8{0%,20%{top:46px;height:52px}45%,75%{top:108px;height:52px}90%,100%{top:46px;height:52px}}')

print('motion', len(NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_m.txt'), 'w').write('\n'.join(NAMES))
