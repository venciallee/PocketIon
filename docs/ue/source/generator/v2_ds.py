from v2common import *
from v2_la_watch import ring, SILVER, TRK

D, L = T['dark'], T['light']


def h(txt, sub=''):
    s = f'<span style="font-size: 15px; color: #8B8D93">{sub}</span>' if sub else ''
    return f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">{txt}</h1>{s}</div>'


def sw(hexc, label=None, w=44):
    return f'<span style="display: flex; align-items: center; gap: 8px"><span aria-hidden="true" style="width: {w}px; height: 26px; border-radius: 8px; background: {hexc}; border: 1px solid rgba(255,255,255,0.14); flex: none"></span><span style="{MONO}; font-size: 12.5px; color: #D4D6DA">{label or hexc}</span></span>'


# =============================================================== components
def components():
    def panel(th):
        t = T[th]
        lbl = lambda s: f'<span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">{s}</span>'
        badges = ''.join(badge(th, k, g) for k, g in [('emerald', 'laptop'), ('blue', 'sparkle'), ('violet', 'doc'), ('cyan', 'puzzle'), ('amber', 'terminal'), ('coral', 'bell'), ('neutral', 'gear')])
        chip = lambda inner, tr: f'<span style="height: 32px; padding: 0 6px 0 8px; border-radius: 16px; background: {"rgba(255,255,255,0.10)" if th == "dark" else "rgba(12,13,16,0.06)"}; box-sizing: border-box; display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600">{inner}<span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic(tr, 11, sw=2.6)}</span></span>'
        comp_idle = f'<div style="height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 8px; padding: 0 6px; box-sizing: border-box; {glass(th)}"><span style="width: 36px; display: flex; justify-content: center">{ic("plus", 24, sw=2)}</span><span style="flex: 1; color: {t["muted"]}">Ask anything…</span><span style="width: 36px; display: flex; justify-content: center">{ic("mic", 24, sw=2)}</span></div>' + composer_idle(th, text='Add a retry budget')
        comp_run = f'<div style="height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 8px; padding: 0 6px; box-sizing: border-box; {glass(th)}"><span style="width: 36px; display: flex; justify-content: center">{ic("plus", 24, sw=2)}</span><span style="flex: 1; color: {t["muted"]}">Queue a message…</span><span style="width: 40px; height: 40px; border-radius: 20px; background: {t["well"]}; display: flex; align-items: center; justify-content: center"><span style="width: 12px; height: 12px; border-radius: 3px; background: {tone(th,"coral")}"></span></span></div>'
        row = f'''<div style="border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; overflow: hidden">
            <div style="display: flex; align-items: center; gap: 12px; height: 54px; padding: 0 14px 0 16px">{badge(th, 'violet', 'clock')}<span style="flex: 1; font-weight: 600">Automations</span><span style="color: {t['sec']}; font-size: 13px">3</span>{ic('chev_r', 15, t['muted'], 2.2)}</div>
            <div style="height: 1px; background: {t['hair']}; margin-left: 62px"></div>
            <div style="display: flex; align-items: center; gap: 12px; height: 54px; padding: 0 14px 0 16px">{badge(th, 'cyan', 'puzzle')}<span style="flex: 1; font-weight: 600">Plugins</span>{ios_switch(True, 'cmp-sw-' + th)}</div></div>'''
        return f'''<section aria-label="{th} components" style="flex: 1; border-radius: 28px; background: {t['canvas']}; color: {t['ink']}; border: 1px solid {t['hair']}; padding: 28px; display: flex; flex-direction: column; gap: 18px">
          <span style="font-size: 15px; font-weight: 700">{'Obsidian · dark' if th == 'dark' else 'Porcelain · light'}</span>
          {lbl('GLASS CONTROLS (floating layer only)')}
          <div style="display: flex; align-items: center; gap: 10px">{gbtn(th, ic('sidebar', 21), 'Sidebar')}{gpill(th, dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), h=44, pad='0 16px', fs=15, extra='gap: 8px;')}{gpill(th, 'Done', h=38, fs=15)}{gbtn(th, ic('more', 20), 'More')}</div>
          {lbl('34×28 ICON BADGES · 7 SLOTS')}
          <div style="display: flex; gap: 10px">{badges}</div>
          {lbl('BUTTONS')}
          <div style="display: flex; gap: 8px; align-items: center">{cta(th, 'Create', 'mono', h=44, fs=15)}{cta(th, 'Cancel', 'tonal', h=44, fs=15)}{cta(th, 'Delete', 'danger', h=44, fs=15)}</div>
          <div style="display: flex; gap: 8px; width: 380px"><button style="width: 96px; height: 50px; border-radius: 25px; {glass_btn(th)}; font-size: 17px; font-weight: 600; text-align: center">Deny</button><button style="flex: 1; height: 50px; border-radius: 25px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 17px; font-weight: 600">{ic('faceid', 18, sw=2.1)}Allow</button></div>
          {lbl('WHAT YOU ADD · 32 · grey fill, no border')}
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
    page('v2-ds-components', 'PocketIon v2 · Components', body, 1440, 1200, 'dark', bg='#0B0C0E')


# =============================================================== brand icon
from v2common import brand as brand_mark


def brand():
    def cap(t, s):
        return f'<span style="display: flex; flex-direction: column; align-items: center; gap: 2px; font-size: 13px; font-weight: 600">{t}<span style="font-weight: 400; color: #8B8D93; font-size: 12px; text-align: center">{s}</span></span>'

    def tile(inner, lbl, sub):
        return f'<div style="display: flex; flex-direction: column; align-items: center; gap: 12px; width: 120px">{inner}{cap(lbl, sub)}</div>'

    tinted = f'<span style="width: 96px; height: 96px; border-radius: 22px; background: linear-gradient(180deg, #2A2B2E, #161719); display: flex; align-items: center; justify-content: center; color: #C9B8F5">{mark(72, "#C9B8F5", 2.2)}</span>'
    clear = f'<span style="width: 96px; height: 96px; border-radius: 22px; background: linear-gradient(180deg, rgba(255,255,255,0.22), rgba(255,255,255,0.06)); border: 1px solid rgba(255,255,255,0.28); box-shadow: inset 0 1px 0 rgba(255,255,255,0.35); display: flex; align-items: center; justify-content: center">{mark(72, "#FFFFFF", 2.2)}</span>'
    adaptive = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #131416; border: 1px solid rgba(255,255,255,0.10); display: flex; align-items: center; justify-content: center">{brand_mark(72, "dark")}</span>'
    themed = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #2B3A2F; display: flex; align-items: center; justify-content: center">{mark(72, "#BFE6C9", 2.2)}</span>'
    watch = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #FFFFFF; border: 1px solid rgba(12,13,16,0.06); box-sizing: border-box; display: flex; align-items: center; justify-content: center">{brand_mark(72, "light", 2.3)}</span>'
    from v2_la_watch import ring as _ring
    compl = f'<span style="width: 96px; height: 96px; border-radius: 48px; background: #000; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px">{_ring(46, 1, "#F0F1F4", "", 2.3, dot_color="#F2B866")}<span style="font-family: JetBrains Mono, monospace; font-size: 13px; font-weight: 600; color: #F4F5F6">4/7</span></span>'
    sizes = ''.join(f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px">{app_icon("dark", s)}<span style="{MONO}; font-size: 11.5px; color: #8B8D93">{s}</span></div>' for s in (14, 20, 29, 40, 60))
    sizes_l = ''.join(f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px">{app_icon("light", s)}<span style="{MONO}; font-size: 11.5px; color: #55585F">{s}</span></div>' for s in (14, 20, 29, 40, 60))
    INK, BODY, SEC, LINE = '#F4F5F6', '#D3D5DA', '#8B8D93', 'rgba(255,255,255,0.10)'
    h2 = lambda x, sub='': f'<div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 12px"><span style="font-size: 18px; font-weight: 700">{x}</span>' + (f'<span style="font-size: 13px; color: {SEC}">{sub}</span>' if sub else '') + '</div>'
    row = lambda a, b, w=196: f'<div style="display: flex; gap: 16px; padding: 10px 0; border-top: 1px solid {LINE}; font-size: 13px; line-height: 19px"><span style="width: {w}px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>'

    def big(th):
        t = T[th]
        chips = ''.join(f'<span style="display: flex; align-items: center; gap: 8px; font-size: 12px; {MONO}"><span style="width: 20px; height: 20px; border-radius: 10px; background: {c}; flex: none"></span>{c}<span style="color: {t["sec"]}">{o:g}</span></span>' for o, c in zip(RING_AT, RING[th]))
        return (f'<div style="width: 420px; height: 236px; border-radius: 24px; background: {t["canvas"]}; color: {t["ink"]}; border: 1px solid {LINE}; box-sizing: border-box; display: flex; align-items: center; gap: 24px; padding: 0 28px"><span style="flex: none; display: flex">{brand_mark(188, th)}</span>'
                f'<span style="display: flex; flex-direction: column; gap: 10px">{chips}</span></div>')
    def states(th):
        t, g = T[th], '#808288'
        grey = lambda s: f'<svg width="{s}" height="{s}" viewBox="0 0 24 24" fill="none" stroke="{t["sec"]}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" style="flex: none"><path d="M19.43 8.53A8.2 8.2 0 1 1 13.42 3.92"/><path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/></svg>'
        one = lambda k, c: f'<span style="display: flex; flex-direction: column; align-items: center; gap: 12px; font-size: 12px; font-weight: 600"><span style="display: flex; align-items: flex-end; gap: 10px">{brand_mark(48, th, dot_c=c) if c != "grey" else grey(48)}{brand_mark(22, th, dot_c=c) if c != "grey" else grey(22)}</span>{k}</span>'
        cell = ''.join(one(k, c if c in (None, 'grey') else tone(th, c)) for k, c in (('Running', None), ('Needs you', 'amber'), ('Unread', 'emerald'), ('Failed', 'coral'), ('Read', None), ('Offline', 'grey')))
        return f'<div style="width: 662px; height: 128px; border-radius: 24px; background: {t["canvas"]}; color: {t["ink"]}; border: 1px solid {LINE}; box-sizing: border-box; display: flex; align-items: center; justify-content: space-between; padding: 0 24px">{cell}</div>'
    body = f'''
  <div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 36px; color: {INK}">
    {h('PocketIon · App icon', 'A ring with a gap, and a prompt. The ring is the orbit: blue, and gold at both sides of the gap, where the ion leaves. On a 24 grid that fills 75% of the tile.')}
    <div style="display: flex; justify-content: space-between; align-items: flex-start">
      {tile(app_icon('light', 96, 22), 'iOS Light', 'white tile')}
      {tile(app_icon('dark', 96, 22), 'iOS Dark', '1px top rim')}
      {tile(tinted, 'iOS Tinted', 'one colour, the system’s')}
      {tile(clear, 'iOS Clear', 'one colour')}
      {tile(adaptive, 'Android', 'adaptive')}
      {tile(themed, 'Android themed', 'one colour')}
      {tile(watch, 'watchOS', 'white tile, line 2.3')}
      {tile(compl, 'Complication', 'in its colours on a face with colour')}
    </div>
    <div>{h2('What is going on', 'The ring stays. One dot in the gap says it.')}<div style="display: flex; gap: 20px">{states('light')}{states('dark')}</div></div>
    <div style="display: flex; justify-content: space-between; align-items: flex-start">
      <div>{h2('The ring', 'One straight gradient, from bottom left to top right. It turns with the ring.')}<div style="display: flex; gap: 20px">{big('light')}{big('dark')}</div></div>
      <div style="width: 440px">{h2('Small', 'It holds at 14, the smallest we use.')}
        <div style="border-radius: 24px; border: 1px solid {LINE}; overflow: hidden"><div style="height: 117px; display: flex; gap: 22px; align-items: center; justify-content: center">{sizes}</div>
        <div style="height: 117px; background: #F4F5F7; display: flex; gap: 22px; align-items: center; justify-content: center">{sizes_l}</div></div></div>
    </div>
    <div style="display: flex; justify-content: space-between; align-items: flex-start">
      <div style="width: 652px">{h2('Everywhere the same')}{row('In its colours', 'App icon, launch, Home, Welcome, About, sidebar, Settings, Share, Swarm, Dynamic Island, Live Activity, Home Screen widgets, Apple Watch, the website and its tab.')}{row('One colour', 'Only where the system gives it: tinted, clear, themed, Android’s status bar and notifications, Lock Screen widgets, watch faces with one colour.')}{row('Grey', 'Not connected, or not live any more.')}{row('Not the mark', 'A ring without the prompt is progress. It stays plain.')}{row('It turns', 'Launch, sign-in, connecting. The gradient turns with it.')}</div>
      <div style="width: 652px">{h2('Rules')}{row('The dot speaks, the ring doesn’t', 'Never a green, a white or a pale ring for a state. One dot in the gap: 3.8 of 24 wide, with air on both sides. The ring is the same with it and without it.')}{row('Gold isn’t amber', 'Amber says needs you. The gold is yellower and only ever in the ring: no text, no button, no dot.')}{row('The prompt stays ink', '#0C0D10 on light, #F4F5F6 on dark.')}{row('No dot in the app icon', 'A dot means something. The ion comes at launch.')}{row('The name', 'PocketIon as a logo has bars on its I, so nobody reads Pocketlon.')}{row('Not on it', 'No glow, no second ring, no more colours.')}</div>
    </div>
  </div>'''
    page('v2-brand-icon', 'PocketIon · App icon', body, 1440, 1260, 'dark', bg='#0B0C0E')



components()
brand()
print('ds ok')
