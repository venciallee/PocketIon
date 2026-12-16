from v2common import *
from v2_la_watch import ring, SILVER, TRK

D, L = T['dark'], T['light']


def h(txt, sub=''):
    s = f'<span style="font-size: 15px; color: #8B8D93">{sub}</span>' if sub else ''
    return f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">{txt}</h1>{s}</div>'


def sw(hexc, label=None, w=44):
    return f'<span style="display: flex; align-items: center; gap: 8px"><span aria-hidden="true" style="width: {w}px; height: 26px; border-radius: 8px; background: {hexc}; border: 1px solid rgba(255,255,255,0.14); flex: none"></span><span style="{MONO}; font-size: 12.5px; color: #D4D6DA">{label or hexc}</span></span>'


# =============================================================== tokens
def tokens():
    neutrals = [
        ('Canvas', '#08090A', '#F4F5F7', 'page root'),
        ('Drawer / sheet', '#0E0F11', '#F9FAFB', 'side bar, sheet base'),
        ('Card', '#131416', '#FFFFFF', 'grouped content'),
        ('Bubble', '#18191B', '#ECEEF1', 'user message, selected row'),
        ('Well', '#1D1E20', '#EEF0F3', 'chips, Deny, stop well'),
        ('Code', '#0B0C0E', '#F6F7F9', 'command & inline code'),
        ('Ink', '#F4F5F6', '#0C0D10', '18:1 / 18:1'),
        ('Body', '#D4D6DA', '#2A2C31', 'long text'),
        ('Secondary', '#8B8D93', '#55585F', '5.6:1 / 6.5:1'),
        ('Muted (fixed)', '#808288', '#686B72', 'was #62646B / #7C8496 → failed 4.5:1'),
    ]
    rows = ''.join(f'<div style="display: grid; grid-template-columns: 128px 150px 150px 1fr; align-items: center; min-height: 40px; border-bottom: 1px solid rgba(255,255,255,0.07); font-size: 14px"><span style="font-weight: 600">{n}</span>{sw(d)}{sw(l)}<span style="font-size: 13px; color: #8B8D93">{note}</span></div>' for n, d, l, note in neutrals)
    acc = [
        ('Emerald', 'emerald', 'Online · success · switches · Request Review'),
        ('Ion Blue', 'blue', 'Running agent · progress · Auto · @mentions'),
        ('Violet', 'violet', 'Plans · rules · merged (was Indigo: ΔE 6.5 to Ion Blue)'),
        ('Cyan', 'cyan', 'Plugins · skills · MCP (was Teal: too close to Emerald)'),
        ('Amber', 'amber', 'Needs you · Turbo — signal, never a button fill'),
        ('Coral', 'coral', 'Stop · errors · deletions'),
        ('Neutral', 'neutral', 'Settings · folders · brand mark'),
    ]
    arow = ''.join(
        f'<div style="display: grid; grid-template-columns: 92px 46px 124px 124px 1fr; align-items: center; gap: 8px; min-height: 44px; border-bottom: 1px solid rgba(255,255,255,0.07); font-size: 14px">'
        f'<span style="font-weight: 600">{n}</span>{badge("dark", k, "sparkle")}{sw(tone("dark", k), w=26)}'
        f'<span style="display: flex; align-items: center; gap: 8px"><span aria-hidden="true" style="width: 26px; height: 26px; border-radius: 8px; background: #FFFFFF; display: flex; align-items: center; justify-content: center; color: {tone("light", k, True)}; font-weight: 700; font-size: 13px">Aa</span><span style="{MONO}; font-size: 12.5px; color: #D4D6DA">{tone("light", k, True)}</span></span>'
        f'<span style="font-size: 13px; color: #8B8D93">{role}</span></div>' for n, k, role in acc)
    ramp_items = [('emerald', 'eye', 'Request Review'), ('blue', 'shield_check', 'Auto'), ('amber', 'bolt', 'Turbo')]
    ramp = ''.join(f'<div style="flex: 1; display: flex; flex-direction: column; align-items: center; gap: 8px; font-size: 13px; font-weight: 600">{badge("dark", k, g)}{n}</div>' for k, g, n in ramp_items)
    types = [('Title', 28, 700, 'Pick up?'), ('Headline', 17, 600, 'Run this command?'), ('Body', 15, 400, 'Plan approved with your 2 comments.'),
             ('Secondary', 13, 400, 'ledger-svc · main · MacBook Pro'), ('Eyebrow', 13, 600, 'Documents'), ('Mono', 12.5, 400, 'vegeta attack -rate=2000/s')]
    trow = ''.join(f'<div style="display: grid; grid-template-columns: 110px 70px 1fr; align-items: baseline; min-height: 40px; border-bottom: 1px solid rgba(255,255,255,0.07)"><span style="font-size: 13px; color: #8B8D93">{n}</span><span style="{MONO}; font-size: 12px; color: #8B8D93">{s}/{wgt}</span><span style="font-size: {s}px; font-weight: {wgt}; {MONO if n=="Mono" else ""}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ex}</span></div>' for n, s, wgt, ex in types)
    radii = [('Capsule', 'controls, chips, CTAs', 'full'), ('Card', 'grouped lists', '18 iOS · 20 Android'), ('Composer', 'expanded input', '22'),
             ('Sheet', 'floating sheet', '40 iOS · 28 Android'), ('Chip', 'composer chips', '15 iOS · 8 Android'), ('Row', 'list rows', '54–56 high · divider inset 62')]
    rrow = ''.join(f'<div style="display: grid; grid-template-columns: 96px 1fr 230px; align-items: center; min-height: 36px; border-bottom: 1px solid rgba(255,255,255,0.07); font-size: 13.5px"><span style="font-weight: 600">{n}</span><span style="color: #8B8D93">{u}</span><span style="{MONO}; font-size: 12.5px; text-align: right">{v}</span></div>' for n, u, v in radii)
    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 30px">
    {h('PocketIon v2 · Tokens', 'Obsidian dark × Porcelain light · 85 / 8 / 7 · every text colour passes 4.5:1 on its surface')}
    <div style="display: grid; grid-template-columns: 0.92fr 1.08fr; gap: 44px">
      <section aria-label="Neutrals"><div style="display: grid; grid-template-columns: 128px 150px 150px 1fr; font-size: 12px; font-weight: 600; color: #8B8D93; padding-bottom: 8px"><span>NEUTRALS</span><span>DARK</span><span>LIGHT</span><span>NOTE</span></div>{rows}</section>
      <section aria-label="Accent slots"><div style="display: grid; grid-template-columns: 92px 46px 124px 124px 1fr; gap: 8px; font-size: 12px; font-weight: 600; color: #8B8D93; padding-bottom: 8px"><span>7 SLOTS</span><span>BADGE</span><span>DARK</span><span>LIGHT TEXT</span><span>ROLE</span></div>{arow}</section>
    </div>
    <div style="display: grid; grid-template-columns: 1fr 1fr 1fr; gap: 48px">
      <section aria-label="Permission ramp" style="display: flex; flex-direction: column; gap: 14px"><span style="font-size: 12px; font-weight: 600; color: #8B8D93">PERMISSION RISK RAMP</span>
        <div style="display: grid; grid-template-columns: repeat(3, 1fr); gap: 3px"><span style="height: 5px; border-radius: 3px; background: {tone('dark','emerald')}"></span><span style="height: 5px; border-radius: 3px; background: {tone('dark','blue')}"></span><span style="height: 5px; border-radius: 3px; background: {tone('dark','amber')}"></span></div>
        <div style="display: flex">{ramp}</div>
        <span style="font-size: 13px; color: #8B8D93; line-height: 1.5">Matches AgentPermissionPreset since Antigravity v2.39: Default folded into Request Review. Local: Request Review (default) · Auto · Turbo. Cloud: Request Review · Turbo (default) — Auto is local-only.</span></section>
      <section aria-label="Type" style="display: flex; flex-direction: column"><span style="font-size: 12px; font-weight: 600; color: #8B8D93; padding-bottom: 8px">TYPE (SF Pro / Roboto Flex in app · Inter here)</span>{trow}</section>
      <section aria-label="Shape" style="display: flex; flex-direction: column"><span style="font-size: 12px; font-weight: 600; color: #8B8D93; padding-bottom: 8px">SHAPE &amp; RHYTHM</span>{rrow}</section>
    </div>
  </div>'''
    page('v2-ds-tokens', 'PocketIon v2 · Tokens', body, 1440, 940, 'dark', bg='#0B0C0E')


# =============================================================== components
def components():
    def panel(th):
        t = T[th]
        lbl = lambda s: f'<span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">{s}</span>'
        badges = ''.join(badge(th, k, g) for k, g in [('emerald', 'laptop'), ('blue', 'sparkle'), ('violet', 'doc'), ('cyan', 'puzzle'), ('amber', 'terminal'), ('coral', 'bell'), ('neutral', 'gear')])
        chip = lambda inner, tr: f'<span style="height: 30px; padding: 0 6px 0 8px; border-radius: 15px; background: {"rgba(255,255,255,0.10)" if th == "dark" else "rgba(12,13,16,0.06)"}; border: 1px solid {"rgba(255,255,255,0.14)" if th == "dark" else "rgba(12,13,16,0.10)"}; box-sizing: border-box; display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600">{inner}<span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic(tr, 11, sw=2.6)}</span></span>'
        comp_idle = f'<div style="height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}"><span style="width: 42px; display: flex; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; color: {t["muted"]}">Ask anything…</span><span style="width: 40px; display: flex; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>' + composer_idle(th, text='Add a retry budget')
        comp_run = f'<div style="height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}"><span style="width: 42px; display: flex; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; color: {t["muted"]}">Queue a message…</span><span style="width: 40px; height: 40px; border-radius: 20px; background: {t["well"]}; display: flex; align-items: center; justify-content: center"><span style="width: 12px; height: 12px; border-radius: 3px; background: {tone(th,"coral")}"></span></span></div>'
        row = f'''<div style="border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; overflow: hidden">
            <div style="display: flex; align-items: center; gap: 12px; height: 54px; padding: 0 14px 0 16px">{badge(th, 'violet', 'clock')}<span style="flex: 1; font-weight: 600">Automations</span><span style="color: {t['sec']}; font-size: 13px">3</span>{ic('chev_r', 15, t['muted'], 2.2)}</div>
            <div style="height: 1px; background: {t['hair']}; margin-left: 62px"></div>
            <div style="display: flex; align-items: center; gap: 12px; height: 54px; padding: 0 14px 0 16px">{badge(th, 'cyan', 'puzzle')}<span style="flex: 1; font-weight: 600">Plugins</span>{ios_switch(True, 'cmp-sw-' + th)}</div></div>'''
        return f'''<section aria-label="{th} components" style="flex: 1; border-radius: 28px; background: {t['canvas']}; color: {t['ink']}; border: 1px solid {t['hair']}; padding: 28px; display: flex; flex-direction: column; gap: 18px">
          <span style="font-size: 15px; font-weight: 700">{'Obsidian · dark' if th == 'dark' else 'Porcelain · light'}</span>
          {lbl('GLASS CONTROLS (floating layer only)')}
          <div style="display: flex; align-items: center; gap: 10px">{gbtn(th, ic('sidebar', 21), 'Sidebar')}{gpill(th, dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), h=40, fs=14)}{gpill(th, f'<span style="color: {tone(th,"emerald",True)}">+128</span><span style="color: {tone(th,"coral",True)}">−14</span>', h=36, extra=MONO + '; font-size: 13px')}{gpill(th, 'Done', h=38, fs=15)}{gbtn(th, ic('more', 20), 'More')}</div>
          {lbl('34×28 ICON BADGES · 7 SLOTS')}
          <div style="display: flex; gap: 10px">{badges}</div>
          {lbl('BUTTONS')}
          <div style="display: flex; gap: 8px; align-items: center">{cta(th, 'Create', 'mono', h=44, fs=15)}{cta(th, 'Cancel', 'tonal', h=44, fs=15)}{cta(th, 'Delete', 'danger', h=44, fs=15)}</div>
          <div style="display: flex; gap: 8px; width: 380px"><button style="width: 96px; height: 50px; border-radius: 25px; {glass_btn(th)}; font-size: 17px; font-weight: 600; text-align: center">Deny</button><button style="flex: 1; height: 50px; border-radius: 25px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 17px; font-weight: 600">{ic('faceid', 18, sw=2.1)}Allow</button></div>
          {lbl('ATTACHMENT CHIP · 30pt · glass-on-glass fill')}
          <div style="display: flex; gap: 6px">{chip(lang('go', 14, th) + f'<span style="{MONO}; font-size: 12.5px">ratelimit.go</span>', 'close')}</div>
          {lbl('COMPOSER · three parts: + │ text │ one action (mic → send → stop)')}
          <div style="display: flex; flex-direction: column; gap: 10px; width: 380px">{comp_idle}{comp_run}</div>
          {lbl('LIST ROW · 54pt · divider inset 62')}
          <div style="width: 380px">{row}</div>
          {lbl('PROGRESS')}
          <div style="display: flex; align-items: center; gap: 18px">{arc(th, 15)}{ring(30, 4/7, '#F0F1F4' if th == 'dark' else '#0C0D10', TRK if th == 'dark' else 'rgba(12,13,16,0.16)')}<div style="width: 200px">{seg(th, 4, 7, 'amber', h=4)}</div></div>
        </section>'''

    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 24px">
    {h('PocketIon v2 · Components', 'Glass is for the floating control layer; content stays on solid cards')}
    <div style="display: flex; gap: 32px">{panel('dark')}{panel('light')}</div>
  </div>'''
    page('v2-ds-components', 'PocketIon v2 · Components', body, 1440, 1060, 'dark', bg='#0B0C0E')


# =============================================================== brand icon
def brand():
    def cap(t, s):
        return f'<span style="display: flex; flex-direction: column; align-items: center; gap: 2px; font-size: 13px; font-weight: 600">{t}<span style="font-weight: 400; color: #8B8D93; font-size: 12px">{s}</span></span>'

    def tile(inner, lbl, sub):
        return f'<div style="display: flex; flex-direction: column; align-items: center; gap: 12px; width: 120px">{inner}{cap(lbl, sub)}</div>'

    tinted = f'<span style="width: 96px; height: 96px; border-radius: 22px; background: linear-gradient(180deg, #2A2B2E, #161719); display: flex; align-items: center; justify-content: center; color: #C9B8F5">{mark(72, "#C9B8F5", 2.2)}</span>'
    clear = f'<span style="width: 96px; height: 96px; border-radius: 22px; background: linear-gradient(180deg, rgba(255,255,255,0.22), rgba(255,255,255,0.06)); border: 1px solid rgba(255,255,255,0.28); box-shadow: inset 0 1px 0 rgba(255,255,255,0.35); display: flex; align-items: center; justify-content: center">{mark(72, "#FFFFFF", 2.2)}</span>'
    adaptive = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #131416; border: 1px solid rgba(255,255,255,0.10); display: flex; align-items: center; justify-content: center">{mark(72, "#F4F5F6", 2.2)}</span>'
    themed = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #2B3A2F; display: flex; align-items: center; justify-content: center">{mark(72, "#BFE6C9", 2.2)}</span>'
    watch = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: radial-gradient(80% 80% at 50% 30%, #1E1F22, #0A0A0B); border: 1px solid rgba(255,255,255,0.12); box-shadow: inset 0 1px 0 rgba(255,255,255,0.16); display: flex; align-items: center; justify-content: center">{mark(72, "#F4F5F6", 2.3)}</span>'
    from v2_la_watch import ring as _ring
    compl = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #000; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px">{_ring(46, 1, "#F0F1F4", "", 2.3, dot_color="#F2B866")}<span style="font-family: JetBrains Mono, monospace; font-size: 13px; font-weight: 600; color: #F4F5F6">4/7</span></span>'
    sizes = ''.join(f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px">{app_icon("dark", s)}<span style="{MONO}; font-size: 11.5px; color: #8B8D93">{s}</span></div>' for s in (16, 20, 29, 40, 60))
    sizes_l = ''.join(f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px">{app_icon("light", s)}<span style="{MONO}; font-size: 11.5px; color: #55585F">{s}</span></div>' for s in (16, 20, 29, 40, 60))
    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 30px">
    {h('PocketIon · App icon', 'Open ring + prompt, drawn on a 24 grid that fills 75% of the tile (the ring is ≈ 58% wide). The same mark is the icon of every conversation — lists, Dynamic Island, widgets, Watch — never redrawn as a progress gauge.')}
    <div style="display: flex; gap: 20px; align-items: flex-start">
      {tile(app_icon('light', 96, 22), 'iOS Light', 'default')}
      {tile(app_icon('dark', 96, 22), 'iOS Dark', '1px top rim')}
      {tile(tinted, 'iOS Tinted', 'glyph only, system tint')}
      {tile(clear, 'iOS Clear', 'Liquid Glass')}
      {tile(adaptive, 'Android adaptive', 'circle mask')}
      {tile(themed, 'Android themed', 'monochrome layer')}
      {tile(watch, 'watchOS', 'same mark, 75% · round mask')}
      {tile(compl, 'Complication', 'mark + step count · amber dot = needs you')}
    </div>
    <div style="display: flex; gap: 48px; align-items: flex-end">
      <div style="display: flex; flex-direction: column; gap: 12px"><span style="font-size: 12px; font-weight: 600; color: #8B8D93">SMALL-SIZE CHECK · DARK</span><div style="display: flex; gap: 22px; align-items: flex-end">{sizes}</div></div>
      <div style="border-radius: 20px; background: #F4F5F7; padding: 18px 22px; display: flex; flex-direction: column; gap: 12px"><span style="font-size: 12px; font-weight: 600; color: #55585F">SMALL-SIZE CHECK · LIGHT</span><div style="display: flex; gap: 22px; align-items: flex-end">{sizes_l}</div></div>
    </div>
  </div>'''
    page('v2-brand-icon', 'PocketIon · App icon', body, 1440, 560, 'dark', bg='#0B0C0E')



# =============================================================== row spacing spec
def row_spec():
    t = D
    CO, BL = '#F07167', '#8EB4FF'
    SEC = t['sec']
    A_CONT, A_HI = '#1B1C1E', '#222326'

    def ruler(parts):
        # parts: (width or None for flex, label, kind) ; kind: inset | slot | gap | text | trail
        cols = {'inset': (CO, 0.22), 'gap': (BL, 0.22), 'slot': ('#FFFFFF', 0.06), 'text': ('#FFFFFF', 0.0), 'trail': ('#FFFFFF', 0.06)}
        out = ''
        for w, lab, k in parts:
            c, a = cols[k]
            st = f'width: {w}px; flex: none;' if w else 'flex: 1;'
            out += (f'<span style="{st} display: flex; flex-direction: column; align-items: center; gap: 4px">'
                    f'<span style="{MONO}; font-size: 11px; color: {c if k in ("inset", "gap") else SEC}">{lab}</span>'
                    f'<span style="width: 100%; height: 6px; border-radius: 2px; background: {rgba(c, max(a, 0.12)) if k != "text" else "transparent"}; border-left: 1px solid {rgba(c, 0.6) if k != "text" else "transparent"}; border-right: 1px solid {rgba(c, 0.6) if k != "text" else "transparent"}; box-sizing: border-box"></span></span>')
        return f'<div style="display: flex; align-items: flex-end">{out}</div>'

    def ios_row(lead_html, title, sub, trail_html, card=True):
        bg = f'background: {t["card"]}; border: 1px solid {t["hair"]}; border-radius: 18px;' if card else ''
        return (f'<div style="position: relative; display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; box-sizing: border-box; {bg}">'
                f'<span style="width: 34px; display: flex; justify-content: center; flex: none">{lead_html}</span>'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 15px; font-weight: 600">{title}</span><span style="font-size: 12.5px; color: {SEC}">{sub}</span></span>'
                f'<span style="width: 40px; display: flex; justify-content: flex-end; flex: none">{trail_html}</span></div>')

    def and_row(lead_html, title, sub, trail_html):
        return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 0 16px; box-sizing: border-box; background: {A_CONT}; border-radius: 16px">'
                f'<span style="width: 40px; display: flex; justify-content: center; flex: none">{lead_html}</span>'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.35; font-family: Roboto, Inter, sans-serif"><span style="font-size: 16px">{title}</span><span style="font-size: 13.5px; color: {SEC}">{sub}</span></span>'
                f'<span style="width: 40px; display: flex; justify-content: flex-end; flex: none">{trail_html}</span></div>')

    abox = lambda inner, tn=None: f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {rgba(tone("dark", tn), 0.16) if tn else A_HI}; display: flex; align-items: center; justify-content: center; color: {tone("dark", tn, True) if tn else SEC}">{inner}</span>'
    done = f'<span style="font-size: 13px; font-weight: 600; color: {tone("dark", "emerald", True)}">Done</span>'
    chevr = ic('chev_r', 16, t['muted'], 2.2)

    def guide(x):
        return f'<span aria-hidden="true" style="position: absolute; left: {x - 2}px; top: -6px; bottom: -6px; border-left: 1px dashed {rgba(BL, 0.7)}; pointer-events: none"></span>'

    ios_stack = (f'<div style="position: relative; display: flex; flex-direction: column; gap: 8px">'
                 + ios_row(ic('sparkle', 16, SEC), 'Thought for 12s', 'glyph 16 · centred in the slot', chevr)
                 + ios_row(badge('dark', 'cyan', 'puzzle'), 'metrics · query_metrics', 'badge 34×28', done)
                 + ios_row(f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box; display: flex; align-items: center; justify-content: center">{lang("go", 16)}</span>', 'Edited ratelimit.go', 'file icon in a 34×28 capsule', chevr)
                 + guide(62) + '</div>')
    and_stack = (f'<div style="position: relative; display: flex; flex-direction: column; gap: 2px">'
                 + and_row(abox(ic('sparkle', 20)), 'Thought for 12s', 'glyph 20 in a 40 box', chevr)
                 + and_row(abox(fi('puzzle', 20), 'cyan'), 'metrics · query_metrics', 'tinted 40×40 · r12', done)
                 + and_row(abox(lang('go', 20)), 'Edited ratelimit.go', 'file icon 20 in a 40 box', chevr)
                 + guide(72) + '</div>')

    ios_r = ruler([(16, '16', 'inset'), (34, '34', 'slot'), (12, '12', 'gap'), (None, 'text  x = 62', 'text'), (12, '12', 'gap'), (40, 'trail', 'trail'), (14, '14', 'inset')])
    and_r = ruler([(16, '16', 'inset'), (40, '40', 'slot'), (16, '16', 'gap'), (None, 'text  x = 72', 'text'), (16, '16', 'gap'), (40, 'trail', 'trail'), (16, '16', 'inset')])

    def table(rows):
        tr = ''.join(f'<div style="display: flex; gap: 12px; padding: 8px 0; border-top: 1px solid {t["hair"]}; font-size: 13px"><span style="width: 150px; color: {SEC}; flex: none">{a}</span><span style="flex: 1; color: {t["body"]}">{b}</span></div>' for a, b in rows)
        return f'<div style="display: flex; flex-direction: column">{tr}</div>'

    ios_t = table([('Leading inset', '<b>16</b> — icon never touches the card edge'), ('Lead slot', '<b>34</b> wide, always — badge 34×28 · bare glyph 16–18 · file icon 16 in a 34×28 capsule'),
                   ('Lead → text', '<b>12</b> (never less)'), ('Text → trailing', '<b>12</b>'), ('Trailing inset', '<b>14</b> (16 when the card ends in full-width buttons)'),
                   ('Height', 'list 54 / 60 with subtitle · stream card ≥ 52, 10 vertical padding'), ('Divider', 'inset <b>62</b> = 16 + 34 + 12')])
    and_t = table([('Leading inset', '<b>16</b>'), ('Lead slot', '<b>40</b> wide — 40×40 box r12 · glyph 20 · file icon 20'), ('Lead → text', '<b>16</b> (M3 list spec)'),
                   ('Text → trailing', '<b>16</b>'), ('Trailing inset', '<b>16</b>'), ('Height', '56 one line / 72 two lines'), ('Divider', 'none — segmented items, 2dp gaps')])

    bad = (f'<div style="display: flex; align-items: center; gap: 4px; min-height: 56px; padding: 0 8px; border-radius: 18px; background: {t["card"]}; border: 1px solid {rgba(CO, 0.5)}; width: 380px; box-sizing: border-box">'
           f'<span style="width: 22px; display: flex; justify-content: center; flex: none">{badge("dark", "cyan", "puzzle")}</span><span style="display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 15px; font-weight: 600">metrics · query_metrics</span><span style="font-size: 12.5px; color: {SEC}">p99 latency · last 1h</span></span></div>')

    col = lambda name, r, stack, tbl: (f'<section style="flex: 1; border-radius: 28px; background: {t["canvas"]}; border: 1px solid {t["hair"]}; padding: 28px; display: flex; flex-direction: column; gap: 18px">'
                                       f'<span style="font-size: 15px; font-weight: 700">{name}</span><div style="width: 420px; display: flex; flex-direction: column; gap: 10px">{r}{stack}</div>{tbl}</section>')
    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 24px; color: {t['ink']}">
    {h('PocketIon v2 · Row spacing', 'One lead slot per platform, so text edges line up down a stack (dashed line) and no icon touches a card edge.')}
    <div style="display: flex; gap: 32px">{col('iOS 26 · pt', ios_r, ios_stack, ios_t)}{col('Android 16 · dp', and_r, and_stack, and_t)}</div>
    <div style="display: flex; align-items: center; gap: 20px"><span style="font-size: 13px; font-weight: 700; color: {CO}">✕ Don’t</span>{bad}<span style="font-size: 13px; color: {SEC}; max-width: 520px">A 34-wide badge squeezed into a 22 slot spills into the 8 inset and sits 4 from the text. Mixing slot widths in one stack also breaks the text edge.</span></div>
  </div>'''
    page('v2-ds-row-spec', 'PocketIon v2 · Row spacing', body, 1440, 900, 'dark', bg='#0B0C0E')



# =============================================================== the standard (type · buttons · capsules · icons · spacing · radius · motion)
def standard():
    from v2spec import IOS_TYPE, AND_TYPE, MOTION, SPACE
    t = D
    SEC = t['sec']
    A_CONT = '#1B1C1E'

    def card(title, inner, w=None):
        ws = f'width: {w}px; flex: none;' if w else 'flex: 1;'
        return (f'<section style="{ws} border-radius: 24px; background: {t["canvas"]}; border: 1px solid {t["hair"]}; padding: 22px 24px; display: flex; flex-direction: column; gap: 12px; box-sizing: border-box">'
                f'<span style="font-size: 12px; font-weight: 700; letter-spacing: 0.04em; color: {SEC}">{title}</span>{inner}</section>')

    def type_rows(scale, fam, keys):
        out = ''
        for k in keys:
            sz, lh, wt = scale[k]
            out += (f'<div style="display: flex; align-items: baseline; gap: 12px; border-top: 1px solid {t["hair"]}; padding: 5px 0">'
                    f'<span style="width: 108px; flex: none; {MONO}; font-size: 11px; color: {SEC}">{k}</span>'
                    f'<span style="width: 74px; flex: none; {MONO}; font-size: 11px; color: {SEC}">{sz}/{lh} · {wt}</span>'
                    f'<span style="font-family: {fam}; font-size: {min(sz, 28)}px; line-height: {min(lh, 34)}px; font-weight: {wt}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Run this command?</span></div>')
        return out

    ios_type = type_rows(IOS_TYPE, 'Inter, -apple-system, sans-serif', ['largeTitle', 'title1', 'title2', 'title3', 'headline', 'body', 'callout', 'subhead', 'footnote', 'caption1', 'caption2'])
    and_type = type_rows(AND_TYPE, 'Roboto, Inter, sans-serif', ['headlineMedium', 'headlineSmall', 'titleLarge', 'titleMedium', 'titleSmall', 'bodyLarge', 'bodyMedium', 'bodySmall', 'labelLarge', 'labelMedium', 'labelSmall'])
    use_ios = f'<span style="font-size: 12.5px; color: {SEC}; line-height: 1.5">Screen titles: largeTitle (pages) / headline (sheets, nav). Rows: callout semibold + footnote. Chat prose: subhead. Code: SF Mono 12–13. Never below 11.</span>'
    use_and = f'<span style="font-size: 12.5px; color: {SEC}; line-height: 1.5">Top app bar: titleLarge. Rows: bodyLarge + bodyMedium. Buttons: labelLarge. Chat prose: bodyLarge. Code: Roboto Mono 12–14.</span>'

    def ibtn(label, recipe, h, w=None, color=None):
        wd = f'width: {w}px;' if w else 'padding: 0 20px;'
        c = f'color: {color};' if color else ''
        return f'<span style="height: {h}px; {wd} border-radius: {h // 2}px; display: inline-flex; align-items: center; justify-content: center; font-size: {15 if h <= 36 else 17}px; font-weight: 600; box-sizing: border-box; {recipe}; {c}">{label}</span>'
    lab = lambda x: f'<span style="{MONO}; font-size: 11px; color: {SEC}">{x}</span>'
    ios_btns = (f'<div style="position: relative; border-radius: 18px; padding: 16px; background: linear-gradient(135deg, #1C2A4A, #0E1220 55%, #2A1C3A); display: flex; flex-direction: column; gap: 12px">'
                f'<div style="display: flex; gap: 10px; align-items: center">{ibtn("Allow", glass_prominent("dark"), 50, 150)}{ibtn("Deny", glass_btn("dark"), 50, 96, t["ink"])}{lab(".glassProminent · .glass · 50 large")}</div>'
                f'<div style="display: flex; gap: 10px; align-items: center">{ibtn("Run Now", glass_prominent("dark"), 44)}{ibtn("Cancel", glass_btn("dark"), 44, None, t["ink"])}{ibtn("Delete", glass_btn("dark"), 44, None, tone("dark", "coral", True))}{lab("44 regular")}</div>'
                f'<div style="display: flex; gap: 10px; align-items: center">{ibtn("Steer", glass_btn("dark"), 36, None, t["ink"])}{ibtn("Retry", glass_btn("dark"), 36, None, t["ink"])}{lab("36 compact · only inside cards")}</div></div>')
    abtn = lambda label, bg, fg, h, w=None: f'<span style="height: {h}px; {f"width: {w}px;" if w else "padding: 0 " + ("16" if h == 40 else "24") + "px;"} border-radius: {h // 2}px; display: inline-flex; align-items: center; justify-content: center; font-family: Roboto, Inter, sans-serif; font-size: {14 if h == 40 else 16}px; font-weight: 500; background: {bg}; color: {fg}; box-sizing: border-box">{label}</span>'
    and_btns = (f'<div style="border-radius: 18px; padding: 16px; background: {A_CONT}; display: flex; flex-direction: column; gap: 12px">'
                f'<div style="display: flex; gap: 10px; align-items: center">{abtn("Deny", "#2B2C2F", t["ink"], 56, 120)}{abtn("Allow", t["cta_bg"], t["cta_fg"], 56, 160)}{lab("M 56 · tonal + filled")}</div>'
                f'<div style="display: flex; gap: 10px; align-items: center">{abtn("Cancel", "transparent", t["ink"], 40)}{abtn("Retry", "#2B2C2F", t["ink"], 40)}{abtn("Run now", t["cta_bg"], t["cta_fg"], 40)}{lab("S 40 · text / tonal / filled")}</div></div>')

    caps = (f'<div style="display: flex; flex-wrap: wrap; gap: 12px; align-items: center">'
            f'{badge("dark", "emerald", "laptop")}{lab("badge 34×28")}'
            f'<span style="height: 30px; padding: 0 10px; border-radius: 15px; background: rgba(255,255,255,0.10); border: 1px solid rgba(255,255,255,0.14); display: inline-flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; box-sizing: border-box">{lang("go", 14)}<span style="{MONO}; font-size: 12px">ratelimit.go</span>{ic("close", 11, SEC, 2.6)}</span>{lab("chip 30")}'
            f'<span style="height: 32px; padding: 0 13px; border-radius: 16px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: inline-flex; align-items: center; font-size: 13px; font-weight: 600">All 8</span><span style="height: 32px; padding: 0 13px; border-radius: 16px; background: {t["well"]}; display: inline-flex; align-items: center; font-size: 13px; font-weight: 600">Docs 3</span>{lab("filter 32")}'
            f'{gpill("dark", dot(tone("dark", "emerald"), 8) + "MacBook Pro", h=36, fs=14)}{lab("toolbar pill 36 · glass")}'
            f'<span style="width: 40px; height: 40px; border-radius: 12px; background: rgba(95,212,232,0.16); color: {tone("dark", "cyan", True)}; display: inline-flex; align-items: center; justify-content: center">{fi("puzzle", 20)}</span>{lab("Android box 40 · r12")}</div>')

    icons = (f'<div style="display: flex; flex-wrap: wrap; gap: 14px; align-items: flex-end">'
             + ''.join(f'<span style="display: inline-flex; flex-direction: column; align-items: center; gap: 6px">{ic(g, sz, t["ink"], 2.0)}{lab(f"{sz} {k}")}</span>' for g, sz, k in [('branch', 13, 'inline'), ('copy', 15, 'badge'), ('folder', 18, 'row'), ('sidebar', 20, 'toolbar'), ('plus', 22, 'composer'), ('search', 24, 'Android bar')])
             + f'</div><span style="font-size: 12.5px; color: {SEC}; line-height: 1.5">One stroke set on a 24 grid, 2.0 stroke (2.2–2.6 only below 15). Filled glyphs only inside badges. File types: Material Icon Theme in a neutral capsule. Brand mark unchanged everywhere.</span>')

    spacing = (f'<div style="display: flex; gap: 10px; align-items: flex-end; flex-wrap: wrap">'
               + ''.join(f'<span style="display: inline-flex; flex-direction: column; align-items: center; gap: 6px"><span style="width: {v}px; height: {v}px; background: rgba(142,180,255,0.35); border: 1px solid rgba(142,180,255,0.7); box-sizing: border-box"></span>{lab(v)}</span>' for v in SPACE)
               + f'</div><span style="font-size: 12.5px; color: {SEC}; line-height: 1.5">Radius — iOS: badge 14 · card 18 · group in sheet 22 · popover 22 · menu 24 · dock 26 · sheet 44 · controls capsule (concentric with their container). Android (M3 shape scale): 4 · 8 · 12 · 16 · 20 · 28 · 32 · full.</span>')

    mi, ma = MOTION['ios'], MOTION['and']
    mrow = lambda k, v: f'<div style="display: flex; justify-content: space-between; border-top: 1px solid {t["hair"]}; padding: 5px 0; font-size: 12.5px"><span style="color: {t["body"]}">{k}</span><span style="{MONO}; font-size: 11.5px; color: {SEC}">{v}</span></div>'
    motion_ios = ''.join(mrow(k.replace('_', ' '), f'spring {v[0]} s · damping {v[1]}') for k, v in mi.items() if k != 'max_duration_s') + mrow('Reduce Motion', 'cross-fade 0.2 s, no scale or slide')
    motion_and = ''.join(mrow(k, f'damping {v[0]} · stiffness {v[1]}') for k, v in ma.items()) + mrow('Remove animations', 'instant state change')

    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 20px; color: {t['ink']}">
    {h('PocketIon v2 · Standard', 'iOS 26 follows Apple HIG + Liquid Glass; Android 16 follows Material 3 Expressive. Every board is generated on these scales.')}
    <div style="display: flex; gap: 20px">{card('TYPE · iOS (HIG, Large default)', ios_type + use_ios)}{card('TYPE · ANDROID (M3 type scale)', and_type + use_and)}</div>
    <div style="display: flex; gap: 20px">{card('BUTTONS · iOS 26 LIQUID GLASS — capsule, one prominent per view', ios_btns)}{card('BUTTONS · ANDROID M3 EXPRESSIVE — round, S 40 / M 56', and_btns)}</div>
    <div style="display: flex; gap: 20px">{card('CAPSULES & CONTAINERS', caps)}{card('ICONS', icons)}</div>
    <div style="display: flex; gap: 20px">{card('SPACING (pt / dp) & RADIUS', spacing)}{card('MOTION · iOS springs', motion_ios)}{card('MOTION · ANDROID springs', motion_and)}</div>
  </div>'''
    page('v2-ds-standard', 'PocketIon v2 · Standard', body, 1440, 1600, 'dark', bg='#0B0C0E')


tokens()
components()
brand()
row_spec()
standard()
print('ds ok')
