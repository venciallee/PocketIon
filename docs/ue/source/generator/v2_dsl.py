"""Tiny screen DSL: one spec -> iOS 26 (Liquid Glass) board + Android 16 (M3 Expressive) board."""
from v2common import *
from v2_la_watch import ring, SILVER, TRK

th = 'dark'
t = T[th]
SHEET_CARD = 'rgba(255,255,255,0.07)'
A_CONT, A_HI, A_OUT = '#1B1C1E', '#222326', 'rgba(255,255,255,0.12)'


# ------------------------------------------------------------------ leads & trails
def lead(spec, plat):
    k = spec[0]
    if k == 'badge':
        if plat == 'ios':
            return badge(th, spec[1], spec[2])
        return f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {rgba(tone(th, spec[1]), 0.16) if spec[1] != "neutral" else A_HI}; display: flex; align-items: center; justify-content: center; flex: none; color: {tone(th, spec[1], True)}">{fi(spec[2], 20)}</span>'
    box = (lambda inner: f'<span style="width: {34 if plat == "ios" else 40}px; height: {28 if plat == "ios" else 40}px; {"" if plat == "ios" else f"border-radius: 12px; background: {A_HI};"} display: flex; align-items: center; justify-content: center; flex: none">{inner}</span>')
    if k == 'arc':
        return box(arc(th, 16))
    if k == 'dot':
        return box(dot(tone(th, spec[1]), 9))
    if k == 'lang':
        if plat == 'ios':
            return f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex: none">{lang(spec[1], 16, th)}</span>'
        return box(lang(spec[1], 20, th))
    if k == 'icon':
        return box(ic(spec[1], 20, t['sec']))
    if k == 'glyph':  # bare stroke glyph in a fixed slot, e.g. run status ✓ / ✕
        return box(ic(spec[1], 17, spec[2] if len(spec) > 2 else t['sec'], 2.6))
    if k == 'ln':  # line icon in the same slot, optionally toned: ('ln', name[, slot])
        return box(ic(spec[1], 20, tone(th, spec[2], True) if len(spec) > 2 else t['sec']))
    if k == 'tint':  # run result: a toned box with a line icon on Android, the bare symbol on iOS
        c = tone(th, spec[1], True)
        if plat == 'ios':
            return box(ic(spec[2], 17, c, 2.6))
        return f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {rgba(tone(th, spec[1]), 0.16)}; display: flex; align-items: center; justify-content: center; flex: none">{ic(spec[2], 18, c, 2.6) if spec[2] in S else dot(c, 9)}</span>'
    if k == 'ring':
        return box(ring(22, spec[1], SILVER, TRK, dot_color=spec[2] if len(spec) > 2 else None))
    if k == 'avatar':
        c = tone(th, spec[2])
        return f'<span style="width: {34 if plat == "ios" else 40}px; height: {28 if plat == "ios" else 40}px; border-radius: {14 if plat == "ios" else 20}px; background: {rgba(c, 0.18)}; color: {tone(th, spec[2], True)}; font-size: 12px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">{spec[1]}</span>'
    return ''


def trail(spec, plat):
    if spec is None:
        return ''
    if spec == 'chev':
        return ic('chev_r', 16 if plat == 'ios' else 20, t['muted'] if plat == 'ios' else t['sec'], 2.2)
    if spec == 'check':
        return ic('check', 18, t['ink'], 2.6)
    if spec == 'ext':
        return ic('ext', 18 if plat == 'ios' else 20, t['muted'] if plat == 'ios' else t['sec'], 2.2)
    k = spec[0]
    if k == 'text':
        return f'<span style="font-size: {13 if plat == "ios" else 14}px; color: {t["sec"]}; white-space: nowrap">{spec[1]}</span>'
    if k == 'textchev':
        return f'<span style="display: flex; align-items: center; gap: 4px; font-size: {14 if plat == "ios" else 14}px; color: {t["sec"]}; white-space: nowrap">{spec[1]}{trail("chev", plat)}</span>'
    if k == 'switch':
        return ios_switch(spec[1], spec[2]) if plat == 'ios' else m3_switch(th, spec[1], spec[2])
    if k == 'pill':
        return f'<span style="height: 24px; padding: 0 9px; border-radius: {12 if plat == "ios" else 6}px; background: {t["well"]}; color: {t["sec"]}; font-size: 12px; font-weight: 600; display: inline-flex; align-items: center; white-space: nowrap">{spec[1]}</span>'
    if k == 'tone':
        return f'<span style="height: 24px; padding: 0 9px; border-radius: {12 if plat == "ios" else 6}px; background: {rgba(tone(th, spec[2]), 0.15)}; color: {tone(th, spec[2], True)}; font-size: 12px; font-weight: 700; display: inline-flex; align-items: center; white-space: nowrap">{spec[1]}</span>'
    if k == 'delta':
        return f'<span style="{MONO}; font-size: 12.5px; white-space: nowrap"><span style="color: {tone(th, "emerald", True)}">+{spec[1]}</span> <span style="color: {tone(th, "coral", True)}">−{spec[2]}</span></span>'
    if k == 'btn':
        return btn(spec[1], spec[2], plat, h=34, fs=13)
    if k == 'html':
        return spec[1]
    return ''


def btn(label, kind, plat, h=48, fs=15, icon=None, grow=False, w=None, href=None):
    """Buttons on the v2 standard.
    iOS 26: capsule, heights 36 (compact, inside cards) / 44 / 50; secondary = `.glass`, primary = `.glassProminent` (monochrome).
    Android 16 (M3 Expressive): round, heights 40 (S) / 56 (M); filled = ink, tonal = surfaceContainerHighest, text, outlined."""
    if plat == 'ios':
        h = 36 if h <= 38 else (44 if h <= 46 else 50)
        fs = 15 if h <= 36 else 17 if h == 50 else 16
        if kind == 'mono':
            col = glass_prominent(th) + ';'
        elif kind == 'amber':
            col = f'background: {AMBER_CTA[th][0]}; color: {AMBER_CTA[th][1]}; box-shadow: inset 0 1px 0 rgba(255,255,255,0.35);'
        elif kind == 'danger':
            col = glass_btn(th) + f'; color: {tone(th, "coral", True)};'
        elif kind == 'outline':
            col = f'border: 1px solid {t["hair2"]}; color: {t["ink"]};'
        elif kind == 'text':
            col = f'color: {t["ink"]};'
        else:
            col = glass_btn(th) + f'; color: {t["ink"]};'
        pad = 16 if h <= 36 else 20
    else:
        h = 40 if h <= 46 else 56
        fs = 14 if h == 40 else 16
        if kind == 'mono':
            col = f'background: {t["cta_bg"]}; color: {t["cta_fg"]};'
        elif kind == 'amber':
            col = f'background: {AMBER_CTA[th][0]}; color: {AMBER_CTA[th][1]};'
        elif kind == 'danger':
            col = f'background: {rgba(tone(th, "coral"), 0.16)}; color: {tone(th, "coral", True)};'
        elif kind == 'outline':
            col = f'border: 1px solid {A_OUT}; color: {t["ink"]};'
        elif kind == 'text':
            col = f'color: {t["ink"]};'
        else:
            col = f'background: #2B2C2F; color: {t["ink"]};'
        pad = 16 if h == 40 else 24
    ic_html = ic(icon, 18 if plat == 'ios' else 20, sw=2.2) if icon else ''
    g = 'flex: 1;' if grow else ''
    wd = f'width: {w}px; flex: none;' if w else ''
    st = f'{g}{wd} height: {h}px; padding: 0 {pad}px; border-radius: {h // 2}px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: {fs}px; font-weight: {600 if plat == "ios" else 500}; white-space: nowrap; box-sizing: border-box; text-decoration: none; {col}'
    return f'<a href="{href}" style="{st}">{ic_html}{label}</a>' if href else f'<button style="{st}">{ic_html}{label}</button>'


# ------------------------------------------------------------------ rows / groups
def row(r, plat, idx, n, in_sheet):
    ld, title, sub, tr = r[0], r[1], r[2], r[3] if len(r) > 3 else 'chev'
    sel = len(r) > 4 and r[4]
    ttl = f'<span style="font-size: 16px; font-weight: {600 if plat == "ios" else 500}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>'
    sb = f'<span style="font-size: {13 if plat == "ios" else 14}px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    body = f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3">{ttl}{sb}</span>'
    l = lead(ld, plat) if ld else ''
    if plat == 'ios':
        h = 60 if sub else 52
        bg = f'background: {rgba("#FFFFFF", 0.05)};' if sel else ''
        d = f'<div style="height: 1px; background: {t["hair"]}; margin-left: {62 if l else 16}px"></div>' if idx < n - 1 else ''
        return f'<div style="display: flex; align-items: center; gap: 12px; min-height: {h}px; padding: 0 14px 0 16px; {bg}">{l}{body}{trail(tr, plat)}</div>{d}'
    pos = 'only' if n == 1 else ('first' if idx == 0 else ('last' if idx == n - 1 else 'mid'))
    rad = {'first': '20px 20px 4px 4px', 'mid': '4px', 'last': '4px 4px 20px 20px', 'only': '20px'}[pos]
    h = 72 if sub else 56
    bg = '#2A2C30' if sel else (A_HI if in_sheet else A_CONT)
    return f'<div style="display: flex; align-items: center; gap: 16px; min-height: {h}px; padding: 0 16px; border-radius: {rad}; background: {bg}; box-sizing: border-box">{l}{body}{trail(tr, plat)}</div>'


def group(rows, plat, in_sheet=False):
    inner = ''.join(row(r, plat, i, len(rows), in_sheet) for i, r in enumerate(rows))
    if plat == 'ios':
        if in_sheet:
            return f'<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden">{inner}</div>'
        return f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{inner}</div>'
    return f'<div style="display: flex; flex-direction: column; gap: 2px">{inner}</div>'


def seg_ctl(opts, sel, plat):
    # iOS segmented control: raised translucent thumb, ink label (UISegmentedControl look), never a white fill
    SEG_THUMB = f"background: rgba(255,255,255,0.20); box-shadow: inset 0 1px 0 rgba(255,255,255,0.18), 0 1px 3px rgba(0,0,0,0.25); color: {t['ink']};"
    SEG_OFF = f"color: {t['sec']};"
    if plat == 'ios':
        cells = ''.join(f'<button role="radio" aria-checked="{"true" if i == sel else "false"}" style="height: 32px; border-radius: 16px; font-size: 13px; font-weight: {600 if i == sel else 500}; text-align: center; {SEG_THUMB if i == sel else SEG_OFF}">{o}</button>' for i, o in enumerate(opts))
        return f'<div role="radiogroup" style="display: grid; grid-template-columns: repeat({len(opts)}, minmax(0, 1fr)); gap: 2px; padding: 3px; border-radius: 19px; background: {rgba("#000000", 0.32)}">{cells}</div>'
    cells = ''.join(f'<button role="radio" aria-checked="{"true" if i == sel else "false"}" style="display: flex; align-items: center; justify-content: center; gap: 6px; font-size: 14px; font-weight: {600 if i == sel else 500}; {"background: #2E3545; color: #D6E3FF;" if i == sel else ""} {f"border-right: 1px solid {A_OUT};" if i < len(opts) - 1 else ""}">{ic("check", 16, sw=2.4) if i == sel else ""}{o}</button>' for i, o in enumerate(opts))
    return f'<div role="radiogroup" style="display: grid; grid-template-columns: repeat({len(opts)}, minmax(0, 1fr)); height: 40px; border: 1px solid {A_OUT}; border-radius: 20px; overflow: hidden">{cells}</div>'


def chips(items, plat):
    out = []
    for lbl, sel in items:
        if plat == 'ios':
            st = f'background: {t["cta_bg"]}; color: {t["cta_fg"]};' if sel else f'background: {t["well"]}; color: {t["ink"]};'
            out.append(f'<button style="height: 32px; padding: 0 13px; border-radius: 16px; font-size: 13.5px; font-weight: 600; white-space: nowrap; {st}">{lbl}</button>')
        else:
            st = f'background: #2E3033; border: 1px solid transparent;' if sel else f'border: 1px solid {A_OUT};'
            out.append(f'<button style="height: 32px; padding: 0 12px 0 {8 if sel else 12}px; border-radius: 8px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; white-space: nowrap; box-sizing: border-box; {st}">{ic("check", 17, sw=2.4) if sel else ""}{lbl}</button>')
    return '<div style="display: flex; gap: 8px; overflow: hidden">' + ''.join(out) + '</div>'


def field(label, value, plat, multi=False, focus=False, mono=False):
    fs = f'{MONO}; font-size: 13.5px;' if mono else 'font-size: 16px;'
    if plat == 'ios':
        return f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {rgba("#FFFFFF", 0.22) if focus else t["hair"]}; padding: 10px 14px; display: flex; flex-direction: column; gap: 4px"><span style="font-size: 12.5px; color: {t["sec"]}">{label}</span><span style="{fs} line-height: 1.4; color: {t["ink"]}">{value}</span></div>'
    bc = '#8EB4FF' if focus else '#5A5C62'
    return f'<div style="position: relative; border: {2 if focus else 1}px solid {bc}; border-radius: 6px; padding: {14 if multi else 0}px 15px; min-height: 56px; display: flex; align-items: center; box-sizing: border-box"><span style="position: absolute; left: 11px; top: -9px; padding: 0 4px; background: {"#141517"}; font-size: 12px; color: {bc if focus else t["sec"]}">{label}</span><span style="{fs} line-height: 1.45">{value}</span></div>'


def eyebrow_p(text, plat, right=''):
    r = f'<span style="font-size: 13px; color: {t["sec"]}">{right}</span>' if right else ''
    pad = '0 4px' if plat == 'ios' else '0 16px'
    return f'<div style="display: flex; justify-content: space-between; align-items: baseline; padding: {pad}"><span style="font-size: {13 if plat == "ios" else 14}px; font-weight: 600; color: {t["sec"]}">{text}</span>{r}</div>'


def block(b, plat, in_sheet):
    k = b[0]
    if k == 'eyebrow':
        return eyebrow_p(b[1], plat, b[2] if len(b) > 2 else '')
    if k == 'group':
        return group(b[1], plat, in_sheet)
    if k == 'seg':
        return seg_ctl(b[1], b[2], plat)
    if k == 'chips':
        return chips(b[1], plat)
    if k == 'para':
        return f'<p style="margin: 0; padding: 0 {4 if plat == "ios" else 4}px; font-size: {b[2] if len(b) > 2 else 15}px; line-height: 1.5; color: {t["body"]}">{b[1]}</p>'
    if k == 'note':
        return f'<p style="margin: 0; padding: 0 4px; font-size: 13px; line-height: 1.45; color: {t["sec"]}">{b[1]}</p>'
    if k == 'code':
        return f'<code style="display: block; {MONO}; font-size: 12.5px; line-height: 1.55; color: {t["body"]}; background: {t["code"]}; border: 1px solid {t["hair"]}; border-radius: 12px; padding: 10px 12px; white-space: pre-wrap">{b[1]}</code>'
    if k == 'buttons':
        items = ''.join(btn(x[0], x[1], plat, icon=x[2] if len(x) > 2 else None, grow=(x[3] if len(x) > 3 else True), w=(x[4] if len(x) > 4 else None)) for x in b[1])
        return f'<div style="display: flex; gap: 8px">{items}</div>'
    if k == 'field':
        return field(b[1], b[2], plat, *(b[3:] if len(b) > 3 else []))
    if k == 'tiles':
        cells = []
        for tn, g, ttl, sub in b[1]:
            bg = (SHEET_CARD if in_sheet else t['card']) if plat == 'ios' else (A_HI if in_sheet else A_CONT)
            cells.append(f'<div style="flex: 1; display: flex; align-items: center; gap: 10px; min-height: 64px; padding: 0 12px; border-radius: {22 if plat == "ios" else 20}px; background: {bg}; {f"border: 1px solid {t[chr(104)+chr(97)+chr(105)+chr(114)]};" if plat == "ios" else ""} box-sizing: border-box">{lead(("badge", tn, g), plat)}<span style="display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 15px; font-weight: 600">{ttl}</span><span style="font-size: 12.5px; color: {t["sec"]}">{sub}</span></span></div>')
        return '<div style="display: flex; gap: 10px">' + ''.join(cells) + '</div>'
    if k == 'html':
        return b[1](plat) if callable(b[1]) else b[1]

    if k == 'card':
        bg = (SHEET_CARD if in_sheet else t['card']) if plat == 'ios' else (A_HI if in_sheet else A_CONT)
        bd = f"border: 1px solid {t['hair']};" if plat == 'ios' else ''
        return f'<div style="border-radius: {20 if plat == "ios" else 20}px; background: {bg}; {bd} padding: 14px 16px; display: flex; flex-direction: column; gap: 8px">' + ''.join(block(x, plat, in_sheet) for x in b[1]) + '</div>'
    if k == 'banner':
        c = tone(th, b[2]) if len(b) > 2 else t['sec']
        return f'<div style="border-radius: 14px; background: {rgba(c, 0.12) if len(b) > 2 else t["well"]}; color: {tone(th, b[2], True) if len(b) > 2 else t["body"]}; padding: 10px 14px; font-size: 13.5px; line-height: 1.45; display: flex; gap: 10px; align-items: center">{fi(b[3], 16) if len(b) > 3 else ""}<span>{b[1]}</span></div>'
    if k == 'bubble':
        bg = t['bubble'] if plat == 'ios' else A_HI
        return f'<div style="align-self: flex-end; max-width: 290px; border-radius: 20px 20px 6px 20px; background: {bg}; padding: 10px 14px; font-size: 15px; line-height: 1.4">{b[1]}</div>'
    if k == 'diff':
        lines = []
        for kind, no, txt in b[1]:
            bgc = {'+': '#11241B', '-': '#2A1416', ' ': 'transparent', '@': '#161B26'}[kind]
            fg = {'+': '#C8F2DC', '-': '#F5CACA', ' ': t['body'], '@': '#8EB4FF'}[kind]
            sg = {'+': '+', '-': '−', ' ': '', '@': ''}[kind]
            lines.append(f'<div style="display: flex; min-height: 22px; align-items: center; background: {bgc}; color: {fg}; {MONO}; font-size: 12px; white-space: pre"><span style="width: 30px; flex: none; text-align: right; padding-right: 8px; color: {t["muted"]}; font-size: 11px">{no}</span><span style="width: 12px; flex: none">{sg}</span><span style="overflow: hidden; text-overflow: ellipsis">{txt}</span></div>')
        return f'<div style="border-radius: 16px; background: {t["code"]}; border: 1px solid {t["hair"]}; overflow: hidden; padding: 4px 0">' + ''.join(lines) + '</div>'
    if k == 'progress':
        return seg(th, b[1], b[2], b[3] if len(b) > 3 else 'blue', h=4)
    if k == 'spacer':
        return f'<div style="height: {b[1]}px"></div>'
    return ''


def blocks(bs, plat, in_sheet=False, gap=14):
    return f'<div style="display: flex; flex-direction: column; gap: {gap}px">' + ''.join(block(b, plat, in_sheet) for b in bs) + '</div>'


# ------------------------------------------------------------------ backdrops
def ios_backdrop(kind='home'):
    return ios_page_behind(th, kind)


def _old_ios_backdrop(kind='home'):
    if kind == 'chat':
        return f'''<div aria-hidden="true" style="position: absolute; inset: 0; padding: 56px 16px 0; display: flex; flex-direction: column; gap: 14px">
      <div style="height: 44px; display: flex; align-items: center; gap: 10px"><span style="width: 44px; height: 44px; border-radius: 22px; background: {t['well']}"></span><span style="font-weight: 600">Add rate limiter</span></div>
      <div style="align-self: flex-end; width: 250px; height: 60px; border-radius: 20px; background: {t['bubble']}"></div><div style="height: 14px; width: 300px; border-radius: 7px; background: {t['card']}"></div><div style="height: 56px; border-radius: 18px; background: {t['card']}"></div></div>
      <div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.45)"></div>'''
    return f'''<div aria-hidden="true" style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between">
      <span style="width: 44px; height: 44px; display: flex; align-items: center; justify-content: center">{ic('sidebar', 21)}</span>
      <span style="height: 40px; padding: 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; {glass(th)}">{dot(tone(th, 'emerald'), 8)}MacBook Pro</span>
      <span style="width: 44px; height: 44px; display: flex; align-items: center; justify-content: center">{ic('search', 20)}</span></div>
      <div aria-hidden="true" style="position: absolute; left: 0; right: 0; top: 300px; text-align: center; font-size: 28px; font-weight: 700; color: {t['muted']}">Welcome back, Alex.</div>
      <div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.45)"></div>'''


def and_backdrop(kind='home'):
    title = 'Add rate limiter' if kind == 'chat' else 'PocketIon'
    return f'''<div aria-hidden="true" style="position: absolute; inset: 0; padding: 40px 16px 0; display: flex; flex-direction: column; gap: 14px"><div style="height: 64px; display: flex; align-items: center; font-size: 20px; gap: 16px">{ic('menu', 24, sw=2)}{title}</div><div style="align-self: flex-end; width: 260px; height: 64px; border-radius: 20px; background: {A_HI}"></div><div style="height: 72px; border-radius: 20px; background: {A_CONT}"></div></div>
      <div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.6)"></div>'''


# ------------------------------------------------------------------ frames
def ios_page(spec):
    if spec.get('header', {}) is None:
        return mist(th, 60) + f'<div style="position: absolute; left: 16px; right: 16px; top: {spec.get("top", 96)}px; display: flex; flex-direction: column; gap: 16px">{blocks(spec["blocks"], "ios")}</div>' + (f'<div style="position: absolute; left: 16px; right: 16px; bottom: 28px">{blocks(spec["bottom"], "ios", gap=10)}</div>' if spec.get('bottom') else '')
    hd = spec.get('header', {})
    left = gbtn(th, ic(hd.get('left', 'back'), 20 if hd.get('left', 'back') != 'sidebar' else 21, sw=2.4 if hd.get('left', 'back') == 'back' else 1.9), 'Back' if hd.get('left', 'back') == 'back' else 'Open sidebar')
    def _act(a):
        if a.startswith('txt:'):
            return gpill(th, a[4:], h=40, pad='0 16px', fs=15)
        if a.startswith('pill:'):
            _, g, lbl = a.split(':', 2)
            bl = tone(th, 'blue', True)
            return gpill(th, f'<span style="display: flex; align-items: center; gap: 7px; color: {bl}">{ic(g, 17, bl, 2.1)}{lbl}</span>', h=40, pad='0 14px', fs=15, extra=f'background: {rgba(tone(th, "blue"), 0.16)};')
        return gbtn(th, ic(a, 19), a.title())
    acts = ''.join(_act(a) for a in hd.get('actions', []))
    if hd.get('inline'):
        hd = dict(hd, large=False)
    big = f'<h1 style="margin: 0 4px; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">{hd.get("title", "")}</h1>' if hd.get('large', True) else ''
    center = '' if hd.get('large', True) else (f'<span style="font-size: 26px; font-weight: 700; letter-spacing: -0.01em; padding-left: 4px">{hd.get("title", "")}</span>' if spec.get('header', {}).get('inline') else f'<span style="font-size: 17px; font-weight: 700">{hd.get("title", "")}</span>')
    sub = f'<span style="margin: -8px 4px 0; font-size: 14px; color: {t["sec"]}">{hd["sub"]}</span>' if hd.get('sub') else ''
    bottom = ''
    if spec.get('bottom'):
        bottom = f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; z-index: 3; border-radius: 28px; padding: 10px; box-sizing: border-box; {glass(th)}">{blocks(spec["bottom"], "ios", gap=10)}</div>'
    top = 112
    body = (spec.get('ios_extra_back', '') + mist(th, 110) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{left}<span style="flex: 1; text-align: {'left' if spec.get('header', {}).get('inline') else 'center'}">{center}</span>{acts}</div>
  <div style="position: absolute; left: 16px; right: 16px; top: {top}px; display: flex; flex-direction: column; gap: {spec.get('gap', 16)}px">{big}{sub}{blocks(spec['blocks'], 'ios', gap=spec.get('gap', 14))}</div>{bottom}''')
    return body


def ios_sheet(spec):
    sh = spec.get('sheet', {})
    top = sh.get('top', 120)
    left = sh.get('left', '')
    right = sh.get('right', 'close')
    lh = gbtn(th, ic(left, 18, sw=2.2), left.title(), size=40, nested=True) if left and not left.startswith('txt:') else (gpill(th, left[4:], h=40, pad='0 16px', fs=15, nested=True) if left else '')
    rh = gbtn(th, ic(right, 18, sw=2.4), right.title(), size=40, nested=True) if right and not right.startswith('txt:') else (gpill(th, right[4:], h=40, pad='0 16px', fs=15, nested=True) if right else '')
    title = spec.get('title_text', '')
    head = f'<div style="display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; min-height: 44px"><span style="justify-self: start">{lh}</span><h2 style="margin: 0; font-size: 18px; font-weight: 700">{title}</h2><span style="justify-self: end">{rh}</span></div>'
    bottom = f'<div style="margin-top: auto">{blocks(spec["bottom"], "ios", True, 10)}</div>' if spec.get('bottom') else ''
    return (ios_backdrop(sh.get('backdrop', 'home')) + f'''
  <section aria-label="{title}" style="position: absolute; left: 8px; right: 8px; top: {top}px; bottom: 8px; border-radius: 44px; {lg_sheet(th)}; padding: 8px 14px 18px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; overflow: hidden">
    <span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t['muted']}; opacity: 0.55; flex: none"></span>{head}{blocks(spec['blocks'], 'ios', True)}{bottom}
  </section>''')


def and_page(spec):
    if spec.get('header', {}) is None:
        return f'<div style="position: absolute; left: 16px; right: 16px; top: {spec.get("top", 96) + 8}px; display: flex; flex-direction: column; gap: 16px">{blocks(spec["blocks"], "and")}</div>' + (f'<div style="position: absolute; left: 16px; right: 16px; bottom: 28px">{blocks(spec["bottom"], "and", gap=10)}</div>' if spec.get('bottom') else '')
    hd = spec.get('header', {})
    nav = {'back': 'arrow_back', 'sidebar': 'menu', 'close': 'close'}[hd.get('left', 'back')]
    def _aact(a):
        if a.startswith('txt:'):
            return btn(a[4:], 'tonal', 'and', h=40, fs=14)
        if a.startswith('pill:'):
            _, g, lbl = a.split(':', 2)
            return btn(lbl, 'tonal', 'and', h=40, fs=14, icon=g)
        return f'<button aria-label="{a}" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic(a if a != "more" else "more_v", 22)}</button>'
    acts = ''.join(_aact(a) for a in hd.get('actions', []))
    large = hd.get('large', True)
    ttl_small = '' if large else f'<span style="font-size: 22px">{hd.get("title", "")}</span>'
    big = f'<h1 style="margin: 0; padding: 0 16px; font-size: 32px; font-weight: 400; line-height: 40px">{hd.get("title", "")}</h1>' if large else ''
    sub = f'<span style="padding: 0 16px; margin-top: -10px; font-size: 14px; color: {t["sec"]}">{hd["sub"]}</span>' if hd.get('sub') else ''
    bottom = ''
    if spec.get('bottom'):
        bottom = f'<div style="position: absolute; left: 0; right: 0; bottom: 0; padding: 12px 16px 28px; background: {A_CONT}">{blocks(spec["bottom"], "and", gap=10)}</div>'
    fab = spec.get('fab', '')
    return f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px"><button aria-label="Navigate" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic(nav, 24, sw=2)}</button><span style="flex: 1">{ttl_small}</span>{acts}</div>
  <div style="position: absolute; left: 12px; right: 12px; top: {108 if large else 112}px; display: flex; flex-direction: column; gap: {spec.get('gap', 16)}px">{big}{sub}{blocks(spec['blocks'], 'and', gap=spec.get('gap', 14))}</div>{bottom}{fab}'''


def and_sheet(spec):
    sh = spec.get('sheet', {})
    top = sh.get('and_top', sh.get('top', 120) - 20)
    right = sh.get('right', 'close')
    rh = f'<button aria-label="Close" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("close", 22, sw=2)}</button>' if right == 'close' else (btn(right[4:], 'text', 'and', h=40, fs=14) if right and right.startswith('txt:') else '')
    if sh.get('and_right'):  # raw html: icon buttons or several actions
        rh = sh['and_right']
    bottom = f'<div style="margin-top: auto; padding: 0 4px">{blocks(spec["bottom"], "and", True, 10)}</div>' if spec.get('bottom') else ''
    return (and_backdrop(sh.get('backdrop', 'home')) + f'''
  <section aria-label="{spec.get('title_text', '')}" style="position: absolute; left: 0; right: 0; top: {top}px; bottom: 0; border-radius: 28px 28px 0 0; background: #141517; padding: 0 12px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; overflow: hidden">
    <span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: #6E7076; margin: 16px 0 0; flex: none"></span>
    <div style="display: flex; align-items: center; padding: 0 0 0 12px"><h2 style="flex: 1; margin: 0; font-size: 24px; font-weight: 400">{spec.get('title_text', '')}</h2>{rh}</div>
    {blocks(spec['blocks'], 'and', True)}{bottom}
  </section>''')


def and_x():
    """The close button of an Android sheet, to stand beside another action."""
    return f'<button aria-label="Close" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("close", 22, sw=2)}</button>'


def build(spec):
    """Write v2-ios-<id> and v2-and-<id> boards from one spec."""
    plats = spec.get('plats', ('ios', 'and'))
    for plat in plats:
        kind = spec.get('kind', 'page')
        if 'custom' in spec:
            body = spec['custom'](plat)
        elif kind == 'sheet':
            body = ios_sheet(spec) if plat == 'ios' else and_sheet(spec)
        else:
            body = ios_page(spec) if plat == 'ios' else and_page(spec)
        if plat == 'ios':
            page(f'v2-ios-{spec["id"]}', f'PocketIon v2 · {spec["name"]}', body, 390, 844, th)
        else:
            page(f'v2-and-{spec["id"]}', f'PocketIon v2 · Android {spec["name"]}', body, 412, 915, th, family="Roboto, Inter, system-ui, sans-serif", font_size=16)
    return [f'v2-{p}-{spec["id"]}' for p in plats]
