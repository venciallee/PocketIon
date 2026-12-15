import math
from v2common import *

GAP_START, SWEEP = -25.0, 305.0   # ring opens between ~1 and 2 o'clock


def _pt(cx, cy, r, deg):
    a = math.radians(deg)
    return cx + r * math.cos(a), cy + r * math.sin(a)


def ring(size, frac, color, track, sw=2.2, prompt=True, prompt_color=None, dot_color=None, knock='#000'):
    """The app-icon mark, unchanged, wherever a conversation needs an icon (lists, Island, widgets, Watch).
    It is never redrawn as a partial progress gauge: progress lives in the step count / segments next to it.
    `frac` is kept for call-site compatibility and only used for the accessible label.
    State: colour (silver = running/idle, emerald = done) + an amber dot in the gap = needs you."""
    cx = cy = 12
    r = 8.2
    x0, y0 = _pt(cx, cy, r, GAP_START)
    x1, y1 = _pt(cx, cy, r, GAP_START + SWEEP)
    parts = [f'<path d="M{x0:.2f} {y0:.2f}A{r} {r} 0 1 1 {x1:.2f} {y1:.2f}" stroke="{color}"/>']
    if prompt:
        pc = prompt_color or color
        parts.append(f'<path d="M8.7 9.5 11.2 12l-2.5 2.5" stroke="{pc}"/><path d="M12.6 14.7h3" stroke="{pc}"/>')
    if dot_color:
        xd, yd = _pt(cx, cy, r, GAP_START - 27)
        ko = f' stroke="{knock}" stroke-width="1.2"' if size <= 26 and knock else ' stroke="none"'
        parts.append(f'<circle cx="{xd:.2f}" cy="{yd:.2f}" r="{1.9 if size <= 26 else 2.1}" fill="{dot_color}"{ko}/>')
    lbl = 'Needs you' if dot_color else ('Done' if frac >= 1 else f'Step progress {round(frac * 100)} percent')
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke-width="{sw}" stroke-linecap="round" '
            f'stroke-linejoin="round" role="img" aria-label="{lbl}" style="flex: none">{"".join(parts)}</svg>')


SILVER = '#F0F1F4'
TRK = 'rgba(240,241,244,0.22)'
AMB = '#F2B866'
EMR = '#6FD8A6'
BLUE = '#8EB4FF'


# =============================================================== Live Activity spec board
def live_activity():
    """Sized from Apple HIG › Live Activities › Specifications (points):
    393x852: compact 52.33x36.67 per side · minimal 36.67–45x36.67 · expanded 371x84–160 · Lock Screen 371x84–160
    430x932: compact 62.33x36.67 per side · minimal 36.67–45x36.67 · expanded 408x84–160 · Lock Screen 408x84–160
    limited width: 28x28 · Lock Screen margin 14 · corners = ContainerRelativeShape. Design to the 393 column."""
    th = 'dark'
    t = T[th]
    DASH = 'rgba(142,180,255,0.55)'

    def label(txt, sub=''):
        s = f'<span style="font-size: 12.5px; color: {t["sec"]}">{sub}</span>' if sub else ''
        return f'<div style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 13.5px; font-weight: 600">{txt}</span>{s}</div>'

    def dim(txt):
        return f'<span style="{MONO}; font-size: 10.5px; color: {DASH}">{txt}</span>'

    def compact(side, lead, trail, cut=118):
        h = 36.67
        region = lambda inner, align: f'<span style="position: relative; width: {side}px; height: {h}px; display: flex; align-items: center; justify-content: {align}; outline: 1px dashed {DASH}; outline-offset: -1px; box-sizing: border-box; padding: 0 {"0 0 8px" if align == "flex-end" else "0 8px 0 0"}">{inner}</span>'
        pill = (f'<div style="display: flex; align-items: center; height: {h}px; border-radius: {h / 2}px; background: #000; border: 1px solid rgba(255,255,255,0.07); overflow: hidden; width: fit-content">'
                f'{region(lead, "flex-end")}<span aria-hidden="true" style="width: {cut}px; height: {h}px; background: radial-gradient(circle at 82% 50%, #1B1D22 0 6px, transparent 7px), #050506"></span>{region(trail, "flex-start")}</div>')
        return f'<div style="display: flex; flex-direction: column; gap: 4px">{pill}<div style="display: flex; justify-content: space-between; width: {side * 2 + cut}px">{dim(f"{side}×36.67")}{dim("TrueDepth")}{dim(f"{side}×36.67")}</div></div>'

    run_t = f'<span style="{MONO}; font-size: 14px; font-weight: 600">4/7</span>'
    wait_t = f'<span aria-label="Needs approval" style="width: 24px; height: 24px; border-radius: 12px; background: rgba(242,184,102,0.18); color: {AMB}; display: flex; align-items: center; justify-content: center">{fi("terminal", 14, AMB)}</span>'
    done_t = f'<span style="color: {EMR}; display: flex">{ic("check", 18, EMR, 3)}</span>'

    def minimal(d, r=22, lbl=''):
        return f'<div style="display: flex; flex-direction: column; gap: 4px; align-items: flex-start"><div style="width: {d}px; height: {d}px; border-radius: {d / 2}px; background: #000; border: 1px solid rgba(255,255,255,0.07); outline: 1px dashed {DASH}; display: flex; align-items: center; justify-content: center; box-sizing: border-box">{ring(r, 4 / 7, SILVER, TRK, dot_color=AMB)}</div>{dim(lbl)}</div>'

    def timeline(done, total=7, cur='blue'):
        segs = []
        for i in range(total):
            c = BLUE if i < done else (AMB if (i == done and cur == 'amber') else (SILVER if i == done else 'rgba(255,255,255,0.16)'))
            segs.append(f'<span style="height: 4px; border-radius: 2px; background: {c}"></span>')
        return f'<div aria-hidden="true" style="display: grid; grid-template-columns: repeat({total}, minmax(0, 1fr)); gap: 3px">' + ''.join(segs) + '</div>'

    def guard(w, inner, radius=44, bg='#000'):
        """Max-height guide: content must stay inside the 160pt box."""
        return f'''<div style="position: relative; width: {w}px; height: 160px">
          <span aria-hidden="true" style="position: absolute; inset: 0; border: 1px dashed {DASH}; border-radius: {radius}px"></span>
          <span style="position: absolute; right: 8px; top: -18px">{dim(f"{w} × 84–160")}</span>
          <div style="position: absolute; left: 0; right: 0; top: 0; border-radius: {radius}px; background: {bg}; border: 1px solid rgba(255,255,255,0.08); box-sizing: border-box">{inner}</div></div>'''

    def head(sz=28, waiting=False):
        return f'''<div style="display: flex; align-items: center; gap: 10px">{ring(sz, 4 / 7, SILVER, TRK, dot_color=AMB if waiting else None)}
          <span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Add rate limiter</span><span style="font-size: 12px; color: {t['sec']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">ledger-svc · MacBook Pro</span></span>
          <span style="{MONO}; font-size: 13px; color: {t['sec']}">2:41</span></div>'''

    def expanded_wait(w):
        return guard(w, f'''<div style="padding: 14px 16px 14px; display: flex; flex-direction: column; gap: 9px">{head(28, True)}
          <code style="{MONO}; font-size: 12px; color: {t['body']}; background: #111214; border-radius: 10px; padding: 6px 10px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">vegeta attack -rate=2000/s -duration=30s</code>
          <div style="display: flex; gap: 8px"><button style="width: 84px; height: 36px; border-radius: 18px; background: #232427; font-size: 14px; font-weight: 600; display: flex; align-items: center; justify-content: center">Deny</button><button aria-label="Allow, confirms with Face ID" style="flex: 1; height: 36px; border-radius: 18px; background: #F4F5F6; color: #08090A; display: flex; align-items: center; justify-content: center; gap: 7px; font-size: 14px; font-weight: 600">{ic("faceid", 15, sw=2.1)}Allow</button></div></div>''')

    def expanded_run(w):
        return guard(w, f'''<div style="padding: 14px 16px 14px; display: flex; flex-direction: column; gap: 10px">{head(28)}
          <span style="display: flex; align-items: center; gap: 8px; font-size: 12.5px">{arc(th, 12)}<span style="{MONO}; color: {t['body']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">go test ./internal/...</span><span style="margin-left: auto; color: {t['sec']}; white-space: nowrap">5 of 7</span></span>
          {timeline(4)}</div>''')

    LS = 'background: rgba(24,25,27,0.78); backdrop-filter: blur(24px); -webkit-backdrop-filter: blur(24px); box-shadow: inset 0 1px 0 rgba(255,255,255,0.14);'

    def lock_single(w):
        return guard(w, f'''<div style="padding: 14px; display: flex; flex-direction: column; gap: 10px">{head(32, True)}{timeline(4, cur='amber')}
          <div style="display: flex; align-items: center; gap: 8px"><span style="flex: 1; min-width: 0; font-size: 12px; color: {t['sec']}; line-height: 1.3">Run a command?<br>Unlock to see it</span>
          <button style="height: 34px; padding: 0 14px; border-radius: 17px; background: #232427; font-size: 13px; font-weight: 600">Deny</button><button aria-label="Allow, confirms with Face ID" style="height: 34px; padding: 0 14px; border-radius: 17px; background: #F4F5F6; color: #08090A; display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600">{ic("faceid", 14, sw=2.2)}Allow</button></div></div>''', 24, 'rgba(24,25,27,0.92)')

    def lock_multi(w):
        def row(lead, title, sub, trail=''):
            return f'<div style="display: flex; align-items: center; gap: 10px; min-height: 40px">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 14px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 12px; color: {t["sec"]}">{sub}</span></span>{trail}</div>'
        return guard(w, f'''<div style="padding: 12px 14px; display: flex; flex-direction: column; gap: 2px">
          <div style="display: flex; align-items: center; gap: 8px; font-size: 12px; color: {t['sec']}">{mark(15, SILVER, 2.4)}<span>PocketIon · 2 running · 1 needs you</span></div>
          {row(ring(26, 4/7, SILVER, TRK, dot_color=AMB), 'Add rate limiter', '4 of 7 done · needs approval', '<button style="height: 32px; padding: 0 12px; border-radius: 16px; background: #F4F5F6; color: #08090A; font-size: 13px; font-weight: 600">Review</button>')}
          <div style="height: 1px; background: rgba(255,255,255,0.08); margin-left: 36px"></div>
          {row(ring(26, 1/5, SILVER, TRK), 'Dark mode for settings', 'Cloud · 2 of 5 done', f'<span style="{MONO}; font-size: 12px; color: {t["sec"]}">12:04</span>')}</div>''', 24, 'rgba(24,25,27,0.92)')

    def col(title, sub, side, w):
        return f'''<section style="display: flex; flex-direction: column; gap: 26px; width: {w + 20}px">
        <div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 10px; border-bottom: 1px solid rgba(255,255,255,0.08)"><span style="font-size: 17px; font-weight: 700">{title}</span><span style="font-size: 12.5px; color: {t['sec']}">{sub}</span></div>
        {label('Compact · running / needs you / done', 'Leading = ring only, snug to the camera · trailing ≤ 3 glyphs')}
        <div style="display: flex; flex-direction: column; gap: 12px">{compact(side, ring(22, 4/7, SILVER, TRK), run_t)}{compact(side, ring(22, 4/7, SILVER, TRK, dot_color=AMB), wait_t)}{compact(side, ring(22, 1, EMR, TRK, prompt_color=SILVER), done_t)}</div>
        {label('Minimal & limited width', 'Two activities share the island · 28pt circle when width is limited')}
        <div style="display: flex; gap: 24px; align-items: flex-start">{minimal(36.67, 22, '36.67')}{minimal(45, 22, '45 × 36.67')}{minimal(28, 18, '28 limited')}</div>
        {label('Expanded · needs you', 'Long-press or alert · ≤ 160 tall')}{expanded_wait(w)}
        {label('Lock Screen · one agent', '14pt margins · same 160 cap')}{lock_single(w)}
        </section>'''

    rules = [('Design to 393', 'Every string is laid out for 371pt expanded and 52.33pt compact first; 430-class screens get the same content with more air, never more content.'),
             ('Compact', 'Leading: ring 22pt, right-aligned to the camera. Trailing: “4/7”, amber terminal glyph or check — never words like “Approve” (52pt is ~6 characters).'),
             ('Expanded & Lock', 'Header 1 line + 1 line of code + one button row = 132pt. The step line moved into the ring’s amber dot so the card stays under 160.'),
             ('Privacy', 'The Lock Screen never shows the command text (unlock to see it); the Island shows it only when “Show commands” is on. Allow always asks for Face ID.'),
             ('Truncation', 'Title and device line truncate at the tail. Numbers use tabular figures.'),
             ('Not on the HIG table', '402×874, 420×912, 440×956 screens are not listed: use ContainerRelativeShape and read the real size from the activity context rather than hard-coding widths.'),
             ('No island', 'Devices without the Dynamic Island show the Lock Screen layout as a banner — same 160 cap.'),
             ('Timing', 'Alert animation ≤ 2 s (HIG max). The activity leaves the island when it ends; Lock Screen keeps it up to 4 h — we end it 8 s after Done.')]
    rule_html = ''.join(f'<div style="display: flex; flex-direction: column; gap: 3px; padding: 10px 0; border-top: 1px solid rgba(255,255,255,0.08)"><span style="font-size: 13.5px; font-weight: 700">{a}</span><span style="font-size: 12.5px; line-height: 1.5; color: {t["body"]}">{b}</span></div>' for a, b in rules)

    body = f'''
  <div style="position: absolute; inset: 0; padding: 40px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px">
    <div style="display: flex; align-items: flex-end; justify-content: space-between">
      <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 28px; font-weight: 700; letter-spacing: -0.02em">Live Activity · Dynamic Island · sized per device</h1><span style="font-size: 14px; color: {t['sec']}">Dashed blue = the size iOS gives us (HIG › Live Activities › Specifications, points). Content never leaves the dashed box.</span></div>
      <div style="display: flex; gap: 16px; font-size: 13px; color: {t['sec']}"><span style="display: flex; align-items: center; gap: 6px">{ring(16, 4/7, SILVER, TRK, prompt=False)}Running</span><span style="display: flex; align-items: center; gap: 6px"><span style="width: 7px; height: 7px; border-radius: 4px; background: {AMB}"></span>Needs you</span><span style="display: flex; align-items: center; gap: 6px"><span style="width: 7px; height: 7px; border-radius: 4px; background: {EMR}"></span>Done</span></div>
    </div>
    <div style="display: flex; gap: 40px; align-items: flex-start">
      {col('393 × 852 class · design here first', 'compact 52.33 · expanded 371 · Lock Screen 371', 52.33, 371)}
      {col('430 × 932 class', 'compact 62.33 · expanded 408 · Lock Screen 408', 62.33, 408)}
      <section style="flex: 1; display: flex; flex-direction: column; gap: 22px">
        <div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 10px; border-bottom: 1px solid rgba(255,255,255,0.08)"><span style="font-size: 17px; font-weight: 700">More states · 371 wide</span><span style="font-size: 12.5px; color: {t['sec']}">Running expanded and several agents on the Lock Screen</span></div>
        {label('Expanded · running', 'Stop lives in the app, not on the island')}{expanded_run(371)}
        {label('Lock Screen · several agents', 'Grouped; only the one that needs you gets a button')}{lock_multi(371)}
        <div>{rule_html}</div>
      </section>
    </div>
  </div>'''
    page("v2-live-activity", "PocketIon v2 · Live Activity", body, 1440, 1300, th, bg='#050506')


# =============================================================== Apple Watch (46 mm, 208×248)
WW, WH = 208, 248
WBG = 'radial-gradient(120% 70% at 50% 0%, #1E2433 0%, #0B0D12 55%, #000 100%)'
PLAT = 'rgba(255,255,255,0.11)'      # watch platter (translucent over the tinted background)
WSEC = '#9A9CA2'      # watch secondary (≥4.5:1 on platter)


def wpage(name, title, body):
    page(name, title, body, WW, WH, 'dark', bg=WBG, font_size=15)


def wtop(left, right=''):
    return f'<div style="position: absolute; left: 14px; right: 14px; top: 10px; height: 32px; display: flex; align-items: center; justify-content: space-between; z-index: 2">{left}{right}</div>'


def wglass_btn(inner, label, href=None, size=32):
    return gbtn('dark', inner, label, href, size=size)


def wchip(inner, href=None):
    return gpill('dark', inner, None, href, h=30, pad='0 10px', fs=13)


WGLASS = ('background: linear-gradient(180deg, rgba(255,255,255,0.17), rgba(255,255,255,0.07)); border: 1px solid rgba(255,255,255,0.16); '
          'box-shadow: inset 0 1px 0 rgba(255,255,255,0.22); box-sizing: border-box;')


def wbtn(label, h=36, icon='', href=None, extra=''):
    """watchOS primary button: white capsule, one per screen; everything else is a text button."""
    st = f'height: {h}px; border-radius: {h // 2}px; background: #F4F5F6; color: #08090A; display: flex; align-items: center; justify-content: center; gap: 6px; font-size: 14px; font-weight: 600; text-decoration: none; {extra}'
    return f'<a href="{href}" style="{st}">{icon}{label}</a>' if href else f'<button style="{st}">{icon}{label}</button>'


def wbottom(inner):
    """Primary action docks to the bottom safe area: 14pt side insets keep the capsule clear of the display corners."""
    return f'<div style="position: absolute; left: 14px; right: 14px; bottom: 12px; display: flex; flex-direction: column; gap: 6px">{inner}</div>'


def hold_btn(frac=0.0, h=38):
    """Hold to allow: white capsule; while held, emerald fills left→right (0.8 s, haptic ticks), label never changes.
    Released early → fill drains back in 200 ms. Full → capsule turns emerald with a check, then the screen dismisses."""
    fill = f'<span aria-hidden="true" style="position: absolute; left: 0; top: 0; bottom: 0; width: {frac * 100:.0f}%; background: #6FD8A6"></span>' if frac else ''
    val = f' role="progressbar" aria-valuenow="{round(frac * 100)}" aria-valuemin="0" aria-valuemax="100"' if frac else ''
    return (f'<button aria-label="Hold to allow"{val} style="position: relative; overflow: hidden; height: {h}px; border-radius: {h // 2}px; background: #F4F5F6; color: #08090A; '
            f'display: flex; align-items: center; justify-content: center; font-size: 14px; font-weight: 600">{fill}'
            f'<span style="position: relative; display: flex; align-items: center; gap: 7px">{ic("check", 15, "#08090A", 2.6)}Hold to allow</span></button>')


def watch_all():
    # 1 · Agents
    def row(lead, title, sub, sub_c=WSEC, href='v2-watch-chat.dc.html'):
        return f'<a href="{href}" style="display: flex; align-items: center; gap: 9px; min-height: 54px; padding: 0 10px; border-radius: 18px; background: {PLAT}; text-decoration: none; box-sizing: border-box">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.2"><span style="font-size: 14.5px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 12.5px; color: {sub_c}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span></a>'
    home = wtop(wchip(dot(EMR, 7) + 'MacBook', 'v2-watch-devices.dc.html'), wglass_btn(ic('mic', 16), 'New request by voice', 'v2-watch-voice.dc.html')) + f'''
  <div style="position: absolute; left: 8px; right: 8px; top: 48px; display: flex; flex-direction: column; gap: 6px">
    {row(ring(24, 4/7, SILVER, TRK, dot_color=AMB), 'Add rate limiter', 'Needs approval · 3m', AMB, 'v2-watch-approve.dc.html')}
    {row(ring(24, 1/5, SILVER, TRK), 'Dark mode settings', 'Cloud · 2 of 5 done')}
    {row(ring(24, 1, EMR, TRK, prompt_color=SILVER), 'Fix flaky test', 'Done · 12m', WSEC, 'v2-watch-files.dc.html')}
  </div>'''
    wpage('v2-watch-home', 'Watch v2 · Agents', home)

    # 2 · Devices
    def dev(glyph, name, sub, sub_c, sel=False):
        chk = f'<span style="color: {SILVER}">{ic("check", 16, SILVER, 2.6)}</span>' if sel else ''
        return f'<button style="width: 100%; display: flex; align-items: center; gap: 9px; min-height: 52px; padding: 0 12px 0 8px; border-radius: 18px; background: {PLAT}; box-sizing: border-box">{glyph}<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.2"><span style="font-size: 14.5px; font-weight: 600">{name}</span><span style="font-size: 12.5px; color: {sub_c}">{sub}</span></span>{chk}</button>'
    devices = wtop(wglass_btn(ic('back', 16, sw=2.4), 'Back', 'v2-watch-home.dc.html'), f'<span style="font-size: 15px; font-weight: 600; margin-right: auto; margin-left: 10px">Devices</span>') + f'''
  <div style="position: absolute; left: 8px; right: 8px; top: 48px; display: flex; flex-direction: column; gap: 6px">
    {dev(badge('dark', 'emerald', 'laptop', 30, 26, 14), 'MacBook Pro', 'Online', EMR, True)}
    {dev(badge('dark', 'neutral', 'cloud', 30, 26, 14), 'Cloud', 'Always on', WSEC)}
    {dev(badge('dark', 'coral', 'laptop', 30, 26, 14), 'Office iMac', 'Offline · 2d', '#F48A81')}
  </div>'''
    wpage('v2-watch-devices', 'Watch v2 · Devices', devices)

    # 3 · Conversation (simplified stream + approval)
    chat = wtop(wglass_btn(ic('back', 16, sw=2.4), 'Back', 'v2-watch-home.dc.html'), f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; color: {WSEC}">{ring(18, 4/7, SILVER, TRK, prompt=False)}4/7</span>') + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 50px; display: flex; flex-direction: column; gap: 8px">
    <span style="font-size: 15px; font-weight: 700; line-height: 1.2">Add rate limiter</span>
    <p style="margin: 0; font-size: 13.5px; line-height: 1.3; color: #D4D6DA">Tests pass. Load test needs your OK.</p>
    <div style="border-radius: 16px; background: {PLAT}; padding: 10px 12px; display: flex; flex-direction: column; gap: 6px">
      <span style="display: flex; align-items: center; gap: 7px; font-size: 13px; font-weight: 600">{badge('dark', 'amber', 'terminal', 26, 22, 12)}Run command?</span>
      <span style="{MONO}; font-size: 11.5px; color: {WSEC}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">vegeta attack -rate=2000/s</span>
    </div>
  </div>''' + wbottom(wbtn('Review', 40, href='v2-watch-approve.dc.html'))
    wpage('v2-watch-chat', 'Watch v2 · Conversation', chat)

    # 4 · Approval (notification long look / hold to allow) — rest + holding
    def approve_page(frac):
        return f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 12px; display: flex; flex-direction: column; gap: 8px">
    <div style="display: flex; align-items: center; gap: 7px; font-size: 12.5px; color: {WSEC}">{app_icon('dark', 20, 6)}<span style="flex: 1">PocketIon</span><span>now</span></div>
    <span style="font-size: 15px; font-weight: 700; line-height: 1.2">Allow load test?</span>
    <span style="{MONO}; font-size: 11.5px; line-height: 1.35; color: #D4D6DA; background: rgba(255,255,255,0.08); border-radius: 10px; padding: 6px 8px; white-space: pre">vegeta attack\n  -rate=2000/s</span>
  </div>''' + wbottom(f'''<div style="display: flex; justify-content: center; gap: 22px; font-size: 13px; font-weight: 600; color: {WSEC}"><button style="height: 28px; padding: 0 6px">Deny</button><button style="height: 28px; padding: 0 6px; display: flex; align-items: center; gap: 4px">{ic('iphone', 13, WSEC)}On iPhone</button></div>{hold_btn(frac, 40)}''')
    wpage('v2-watch-approve', 'Watch v2 · Approve', approve_page(0))
    wpage('v2-watch-approve-hold', 'Watch v2 · Approve · holding', approve_page(0.58))

    # 5 · Artifact summary
    art = wtop(wglass_btn(ic('back', 16, sw=2.4), 'Back', 'v2-watch-chat.dc.html'), '') + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 50px; display: flex; flex-direction: column; gap: 10px">
    <span style="display: flex; align-items: center; gap: 8px">{badge('dark', 'violet', 'doc', 30, 26, 14)}<span style="display: flex; flex-direction: column; line-height: 1.15"><span style="font-size: 14.5px; font-weight: 700">Plan v2</span><span style="font-size: 12px; color: {WSEC}">Fix flaky test</span></span></span>
    <ul style="margin: 0; padding-left: 16px; font-size: 13px; line-height: 1.3; color: #D4D6DA; display: flex; flex-direction: column; gap: 3px">
      <li>One fake clock per test</li><li>Inject clock in batch.go</li><li>200× race run to verify</li>
    </ul>
  </div>''' + wbottom(wbtn('Proceed', 40))
    wpage('v2-watch-artifact', 'Watch v2 · Plan summary', art)

    # 6 · Changed files (few)
    def frow(tag, tag_c, name, delta):
        return f'<div style="display: flex; align-items: center; gap: 8px; min-height: 30px"><span style="width: 18px; height: 18px; border-radius: 9px; background: {rgba(tag_c,0.18)}; color: {tag_c}; font-size: 10.5px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">{tag}</span><span style="flex: 1; min-width: 0; {MONO}; font-size: 12px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span><span style="{MONO}; font-size: 11px; color: {WSEC}">{delta}</span></div>'
    files = wtop(wglass_btn(ic('back', 16, sw=2.4), 'Back', 'v2-watch-home.dc.html'), f'<span style="{MONO}; font-size: 12.5px"><span style="color: {EMR}">+40</span> <span style="color: #F48A81">−6</span></span>') + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 50px; display: flex; flex-direction: column; gap: 8px">
    <span style="font-size: 15px; font-weight: 700">3 files changed</span>
    <div style="border-radius: 16px; background: {PLAT}; padding: 4px 10px">
      {frow('M', BLUE, 'batch.go', '+12')}{frow('M', BLUE, 'batch_test.go', '+22')}{frow('A', EMR, 'clock.go', '+6')}
    </div>
  </div>''' + wbottom(wbtn('Accept all', 40))
    wpage('v2-watch-files', 'Watch v2 · Changed files', files)

    # 7 · Changed files (many) — no accept on the wrist
    def grp(name, n):
        return f'<div style="display: flex; align-items: center; gap: 8px; min-height: 30px; font-size: 13px"><span style="flex: 1">{name}</span><span style="color: {WSEC}">{n}</span>{ic("chev_r", 13, WSEC, 2.4)}</div>'
    many = wtop(wglass_btn(ic('back', 16, sw=2.4), 'Back', 'v2-watch-home.dc.html'), f'<span style="{MONO}; font-size: 12.5px"><span style="color: {EMR}">+812</span> <span style="color: #F48A81">−160</span></span>') + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 50px; display: flex; flex-direction: column; gap: 8px">
    <span style="font-size: 15px; font-weight: 700">23 files changed</span>
    <div style="border-radius: 16px; background: {PLAT}; padding: 4px 10px">
      <div style="display: flex; align-items: center; gap: 7px; min-height: 30px; font-size: 13px; font-weight: 600"><span style="width: 6px; height: 6px; border-radius: 3px; background: {AMB}"></span><span style="flex: 1">Worth a look</span><span style="color: {WSEC}; font-weight: 500">3</span>{ic("chev_r", 13, WSEC, 2.4)}</div>
      {grp('Tests', 9)}{grp('Generated', 11)}
    </div>
  </div>''' + wbottom(wbtn('Review on iPhone', 40, icon=ic('iphone', 14, '#08090A', 2.1)))
    wpage('v2-watch-files-many', 'Watch v2 · Many changed files', many)

    # 8 · Voice
    bars = ''.join(f'<span style="width: 4px; height: {h}px; border-radius: 2px; background: {SILVER}; opacity: {o}"></span>' for h, o in [(8,.5),(16,.7),(26,1),(34,1),(22,.9),(30,1),(14,.7),(24,.9),(10,.6),(18,.8),(6,.5)])
    voice = f'''
  <div style="position: absolute; left: 0; right: 0; top: 14px; display: flex; flex-direction: column; align-items: center; gap: 1px; text-align: center">
    <span style="font-size: 11.5px; color: {WSEC}">Reply to</span>
    <span style="display: flex; align-items: center; gap: 3px; font-size: 13.5px; font-weight: 600">Add rate limiter{ic('chev_d', 12, WSEC, 2.6)}</span></div>''' + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 70px; display: flex; flex-direction: column; align-items: center; gap: 12px">
    <div aria-hidden="true" style="height: 40px; display: flex; align-items: center; gap: 4px">{bars}</div>
    <p style="margin: 0; text-align: center; font-size: 14px; line-height: 1.3; color: #D4D6DA">“Use one thousand per second instead”</p>
  </div>
  <div style="position: absolute; left: 0; right: 0; bottom: 14px; display: flex; justify-content: center; gap: 18px">
    <button aria-label="Cancel" style="width: 42px; height: 42px; border-radius: 21px; background: {PLAT}; display: flex; align-items: center; justify-content: center">{ic('close', 17, SILVER, 2.4)}</button>
    <button aria-label="Send" style="width: 42px; height: 42px; border-radius: 21px; background: #F4F5F6; color: #08090A; display: flex; align-items: center; justify-content: center">{ic('up', 19, '#08090A', 2.6)}</button>
  </div>'''
    wpage('v2-watch-voice', 'Watch v2 · Voice', voice)


live_activity()
watch_all()
print('la + watch ok')
