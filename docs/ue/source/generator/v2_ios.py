from v2common import *

W, H = 390, 844


def chip(th, inner, trail_icon, label, href=None):
    """One composer chip for files, model and preset: 30pt, r15, 13pt, same fill, trailing x or chevron."""
    t = T[th]
    tr = f'<span style="width: 20px; height: 20px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic(trail_icon, 11 if trail_icon == "close" else 12, sw=2.6)}</span>'
    cbg = 'rgba(255,255,255,0.10)' if th == 'dark' else 'rgba(12,13,16,0.06)'
    cbd = 'rgba(255,255,255,0.14)' if th == 'dark' else 'rgba(12,13,16,0.10)'
    st = f'height: 30px; padding: 0 6px 0 8px; border-radius: 15px; background: {cbg}; border: 1px solid {cbd}; display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; color: {t["ink"]}; text-decoration: none; flex: none; box-sizing: border-box'
    if href:
        return f'<a href="{href}" aria-label="{label}" style="{st}">{inner}{tr}</a>'
    return f'<span style="{st}">{inner}<button aria-label="{label}" style="display: flex">{tr}</button></span>'


def preset_btn(th, open_=False, preset='review'):
    """Permission preset lives on the right of the composer, next to mic/send. Glyph + tint = current preset."""
    t = T[th]
    tn, g, name = {'review': ('emerald', 'eye', 'Request Review'), 'auto': ('blue', 'shield_check', 'Auto'), 'turbo': ('amber', 'bolt', 'Turbo')}[preset]
    ring_ = f'box-shadow: 0 0 0 2px {rgba(t["ink"], 0.35)};' if open_ else ''
    return f'<a href="v2-ios-permissions.dc.html" aria-label="Permissions: {name}" style="width: 38px; height: 38px; border-radius: 19px; display: flex; align-items: center; justify-content: center; color: {tone(th, tn)}; flex: none; {ring_}">{fi(g, 18)}</a>'


def nav_chat(th, title='Add rate limiter', sub=None, dot_tone=None, pressed=False):
    t = T[th]
    br = f'<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round" aria-hidden="true" style="flex: none">{S["branch"]}</svg>'
    pre = dot(tone(th, dot_tone), 7) if dot_tone else ''
    sub = sub or f'{pre}<span>ledger-svc</span><span style="opacity: 0.6">·</span>{br}<span>main</span>'
    return f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar', 'v2-ios-drawer.dc.html')}
    <div style="flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: flex-start; padding-left: 4px">
      <span role="heading" aria-level="1" style="max-width: 100%; font-size: 16px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>
      <a href="v2-ios-chat-info.dc.html" aria-label="Where this runs: MacBook Pro, ledger-svc, branch main" aria-expanded="{str(pressed).lower()}" style="display: flex; align-items: center; gap: 4px; margin: 0 -6px; padding: 1px 6px; border-radius: 8px; font-size: 12px; color: {t['ink'] if pressed else t['sec']}; white-space: nowrap; overflow: hidden; text-decoration: none; {('background: ' + rgba(t['ink'], 0.12) + ';') if pressed else ''}">{sub}{ic('chev_d', 11, t['sec'], 2.6)}</a>
    </div>
    {gpill(th, f'<span style="color: {tone(th,"emerald",True)}">+128</span><span style="color: {tone(th,"coral",True)}">−14</span>', 'Artifacts: 128 lines added, 14 removed', 'v2-ios-artifacts.dc.html', h=36, pad='0 12px', extra=MONO + '; font-size: 13px')}
    {gbtn(th, ic('more', 20), 'Conversation options', 'v2-ios-chat-menu.dc.html')}
  </div>'''


def status_strip(th, kind='waiting'):
    """Segments only when the agent reports a task boundary (completedCount / totalCount).
    'noplan': no task boundary yet -> indeterminate ring + current activity + elapsed, no bar."""
    t = T[th]
    bar = True
    if kind == 'waiting':
        lead = dot(tone(th, 'amber'), 8)
        txt = f'<span style="font-weight: 600; color: {tone(th,"amber",True)}">Needs approval</span><span style="color: {t["sec"]}"> · 4 of 7 done</span>'
        cur = 'amber'
    elif kind == 'noplan':
        lead = arc(th, 13)
        txt = f'<span style="font-weight: 600">Working…</span><span style="color: {t["sec"]}"> · running go test</span>'
        cur, bar = 'blue', False
    else:
        lead = arc(th, 13)
        txt = f'<span style="font-weight: 600">Running</span><span style="color: {t["sec"]}"> · 4 of 7 done · load test</span>'
        cur = 'blue'
    segs = seg(th, 4, 7, cur, h=3) if bar else ''
    return f'''
  <div role="status" style="position: absolute; left: 16px; right: 16px; top: 110px; border-radius: 18px; padding: 9px 14px {10 if bar else 9}px; display: flex; flex-direction: column; gap: 7px; z-index: 3; box-sizing: border-box; {glass(th)}">
    <div style="display: flex; align-items: center; gap: 8px; font-size: 13px">{lead}<span style="flex: 1">{txt}</span><span style="{MONO}; font-size: 12px; color: {t['sec']}">2:41</span></div>
    {segs}
  </div>'''


def artifact_row(th, tname, glyph, title, meta, href='v2-ios-artifacts.dc.html', trail=''):
    t = T[th]
    return f'''<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; text-decoration: none; box-sizing: border-box">
        {badge(th, tname, glyph)}
        <span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">{title}</span><span style="font-size: 12.5px; color: {t['sec']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{meta}</span></span>
        {trail}{ic('chev_r', 16, t['muted'], 2.2)}
      </a>'''


def composer_running(th, placeholder='Reply to steer, or queue a message…'):
    t = T[th]
    stop_bg = t['well']
    return f'''
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">
    <a href="v2-ios-sheet-context.dc.html" aria-label="Add context and permissions" style="width: 42px; height: 42px; border-radius: 21px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('plus', 22, sw=2)}</a>
    <span style="flex: 1; min-width: 0; font-size: 15.5px; color: {t['muted']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{placeholder}</span>
    <button aria-label="Stop agent" style="width: 40px; height: 40px; border-radius: 20px; background: {stop_bg}; display: flex; align-items: center; justify-content: center"><span style="width: 12px; height: 12px; border-radius: 3px; background: {tone(th,'coral')}"></span></button>
  </div>'''


# ------------------------------------------------------------------ Home
def home(th):
    t = T[th]
    body = mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar', 'v2-ios-drawer.dc.html')}
    {gpill(th, dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host: MacBook Pro, online. Switch host', h=40, pad='0 12px 0 14px', fs=14)}
    {gbtn(th, ic('search', 20), 'Search conversations')}
  </div>

  <div style="position: absolute; left: 28px; right: 28px; top: 236px; display: flex; flex-direction: column; align-items: center; gap: 14px; text-align: center">
    {app_icon(th, 52)}
    <div style="display: flex; flex-direction: column; gap: 6px">
      <span style="font-size: 15px; color: {t['sec']}">Welcome back, Alex</span>
      <h1 style="margin: 0; font-size: 27px; line-height: 1.22; font-weight: 700; letter-spacing: -0.02em; text-wrap: balance">I’m PocketIon, your Personal Dev Agent.</h1>
    </div>
  </div>

  <div style="position: absolute; left: 16px; right: 16px; bottom: 156px; display: flex; flex-direction: column; gap: 8px">
    {eyebrow(th, 'Needs you')}
    <div style="border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; overflow: hidden">
      <a href="v2-ios-chat.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">
        {badge(th, 'amber', 'terminal')}
        <span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Add rate limiter to /transfers</span><span style="font-size: 12.5px; color: {tone(th,'amber',True)}">Approve a command · 3m</span></span>
        {ic('chev_r', 16, t['muted'], 2.2)}
      </a>
      <div style="height: 1px; background: {t['hair']}; margin-left: 60px"></div>
      <a href="v2-ios-typing.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">
        <span style="width: 34px; height: 28px; display: flex; align-items: center; justify-content: center; flex: none">{arc(th, 16)}</span>
        <span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Dark mode for settings page</span><span style="font-size: 12.5px; color: {t['sec']}">Cloud · 2 of 5 done</span></span>
        {ic('chev_r', 16, t['muted'], 2.2)}
      </a>
    </div>
  </div>

  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project: ledger-svc', h=32, pad='0 10px', fs=13)}
    {gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch: main', h=32, pad='0 10px', fs=13)}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <a href="v2-ios-sheet-context.dc.html" aria-label="Add context and permissions" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('plus', 22, sw=2)}</a>
    <span style="flex: 1; min-width: 0; font-size: 15.5px; color: {t['muted']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Ask anything, @ files, / actions</span>
    <button aria-label="Dictate" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</button>
  </div>'''
    page('v2-ios-home' + ('' if th == 'dark' else '-light'), 'PocketIon v2 · Home', body, W, H, th)


# ------------------------------------------------------------------ Chat: approval docked in the control layer
def chat(th):
    t = T[th]
    abg, afg = AMBER_CTA[th]
    stream = f'''
  <div style="position: absolute; left: 16px; right: 16px; top: 120px; bottom: 296px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">
    <div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t['bubble']}; padding: 10px 14px; font-size: 15px">Add a token-bucket limiter to POST /transfers. Per tenant, configurable, p99 under 5 ms.</div>
    <p style="margin: 0; font-size: 15px; color: {t['body']}">Plan approved with your 2 comments. Tests pass — next is a load test, which needs your OK.</p>
    {artifact_row(th, 'violet', 'doc', 'Implementation Plan', 'v2 · Approved · 2 comments addressed')}
    <a href="v2-ios-artifacts.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 52px; padding: 0 14px 0 16px; border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; text-decoration: none">
      <span style="width: 34px; height: 28px; display: flex; align-items: center; justify-content: center; flex: none; color: {tone(th,'emerald')}">{fi('check', 18)}</span>
      <span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 14.5px; font-weight: 600">4 of 7 steps done</span><span style="font-size: 12px; color: {t['sec']}; {MONO}">go test ./internal/... · 42 passed</span></span>
      {ic('chev_d', 16, t['muted'], 2.2)}
    </a>
    <div style="display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: {tone(th,'amber',True)}; padding: 2px 4px 0"><span style="flex: 1; height: 1px; background: {rgba(tone(th,'amber'),0.35)}"></span>Waiting for your approval below<span style="flex: 1; height: 1px; background: {rgba(tone(th,'amber'),0.35)}"></span></div>
  </div>'''
    dock = f'''
  <section aria-label="Approval: Run this command?" style="position: absolute; left: 12px; right: 12px; bottom: 90px; border-radius: 26px; padding: 14px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; z-index: 3; {glass(th, strong=True)}">
    <div style="display: flex; align-items: center; gap: 10px">
      {badge(th, 'amber', 'terminal')}
      <span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Run this command?</span><span style="font-size: 12px; color: {t['sec']}">MacBook Pro · Request Review</span></span>
      <button style="height: 32px; padding: 0 10px; font-size: 13px; font-weight: 600; color: {t['sec']}">Edit</button>
    </div>
    <code style="display: block; {MONO}; font-size: 12px; line-height: 1.5; color: {t['body']}; background: {t['code']}; border: 1px solid {t['hair']}; border-radius: 12px; padding: 9px 11px; white-space: pre-wrap">vegeta attack -rate=2000/s -duration=30s
  | vegeta report</code>
    <div style="display: flex; gap: 8px; padding-top: 2px">
      <button style="width: 96px; height: 50px; border-radius: 25px; {glass_in(th)}; color: {t['ink']}; font-size: 17px; font-weight: 600; text-align: center; flex: none">Deny</button>
      <button aria-label="Allow, confirms with Face ID" style="flex: 1; height: 50px; border-radius: 25px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 17px; font-weight: 600">{ic('faceid', 18, sw=2.1)}Allow</button>
    </div>
  </section>'''
    body = mist(th, 150) + nav_chat(th) + stream + dock + composer_running(th)
    # nav + status strip sit above mist
    body = body.replace('top: 120px; bottom: 296px;', 'top: 172px; bottom: 318px;', 1)
    body += status_strip(th, 'waiting')
    page('v2-ios-chat' + ('' if th == 'dark' else '-light'), 'PocketIon v2 · Chat — approval docked', body, W, H, th)


# ------------------------------------------------------------------ Chat: typing while running + send menu
def typing(th='dark'):
    t = T[th]
    body = mist(th, 150) + nav_chat(th) + status_strip(th, 'running') + f'''
  <div style="position: absolute; left: 16px; right: 16px; top: 172px; bottom: 300px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">
    <p style="margin: 0; font-size: 15px; color: {t['body']}">Allowed. Running the load test against staging.</p>
    <div style="display: flex; align-items: center; gap: 10px; min-height: 48px; padding: 0 14px; border-radius: 16px; background: {t['card']}; border: 1px solid {t['hair']}">
      {arc(th, 15)}<span style="flex: 1; {MONO}; font-size: 12.5px; color: {t['body']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">vegeta attack -rate=2000/s</span><span style="{MONO}; font-size: 12px; color: {t['sec']}">0:12</span>
    </div>
  </div>

  <div role="menu" aria-label="Send while running" style="position: absolute; right: 12px; bottom: 218px; width: 252px; border-radius: 22px; padding: 6px; z-index: 4; box-sizing: border-box; {glass(th, strong=True)}">
    <span style="display: block; padding: 6px 10px 4px; font-size: 12px; color: {t['sec']}">Send while running</span>
    <button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 46px; padding: 0 10px; border-radius: 14px; background: {rgba('#FFFFFF',0.07) if th=='dark' else rgba('#0C0D10',0.05)}">{ic('queue', 19)}<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.2"><span style="font-weight: 600">Queue</span><span style="font-size: 12px; color: {t['sec']}">Send after this step</span></span>{ic('check', 16, t['ink'], 2.4)}</button>
    <button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 46px; padding: 0 10px; border-radius: 14px">{ic('steer', 19)}<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.2"><span style="font-weight: 600">Steer now</span><span style="font-size: 12px; color: {t['sec']}">Agent reads it mid-step</span></span></button>
    <button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 46px; padding: 0 10px; border-radius: 14px; color: {tone(th,'coral',True)}">{ic('stop_send', 19)}<span style="flex: 1; font-weight: 600">Stop &amp; send now</span></button>
  </div>

  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; border-radius: 29px; padding: 12px 10px 10px; display: flex; flex-direction: column; gap: 8px; box-sizing: border-box; z-index: 3; {glass(th)}; border-color: {rgba('#FFFFFF',0.22) if th=='dark' else rgba('#0C0D10',0.18)}">
    <div style="display: flex; gap: 6px; padding: 0 6px">
      {chip(th, f'{lang("go", 15, th)}<span style="{MONO}; font-size: 12.5px">ratelimit.go</span>', 'close', 'Remove ratelimit.go')}
    </div>
    <textarea aria-label="Message" rows="2" style="background: none; border: 0; outline: none; resize: none; padding: 0 8px; font-size: 16px; line-height: 1.4; color: {t['ink']}">Use 1000/s instead — staging is smaller than prod.</textarea>
    <div style="display: flex; align-items: center; gap: 6px">
      <a href="v2-ios-sheet-context.dc.html" aria-label="Add context and permissions" style="width: 38px; height: 38px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('plus', 21, sw=2)}</a>
      {model_chip(th, h=36, fs=14, href='v2-ios-sheet-model.dc.html')}
      <span style="flex: 1"></span>
      <button aria-label="Send — long press for options" style="width: 38px; height: 38px; border-radius: 19px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center; box-shadow: 0 0 0 4px {rgba(t['cta_bg'],0.18)}">{ic('up', 19, sw=2.5)}</button>
    </div>
  </div>'''
    page('v2-ios-typing', 'PocketIon v2 · Composer while running', body, W, H, th)


# ------------------------------------------------------------------ Drawer
def drawer(th='dark'):
    t = T[th]

    def nav_row(tn, g, label, count, href):
        return f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; height: 50px; padding: 0 12px; border-radius: 16px; text-decoration: none">{badge(th, tn, g)}<span style="flex: 1; font-size: 16px; font-weight: 500">{label}</span><span style="font-size: 13px; color: {t["sec"]}">{count}</span></a>'

    def conv(title, trail, active=False, href='v2-ios-chat.dc.html'):
        bg = f'background: {t["bubble"]};' if active else ''
        return f'<a href="{href}" style="display: flex; align-items: center; gap: 10px; height: 44px; padding: 0 12px 0 46px; border-radius: 14px; text-decoration: none; {bg}"><span style="flex: 1; min-width: 0; font-size: 15px; {"font-weight: 600;" if active else f"color: {t[chr(98)+chr(111)+chr(100)+chr(121)]};"} white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{trail}</a>'

    body = f'''
  <div aria-hidden="true" style="position: absolute; left: 300px; top: 0; bottom: 0; width: 390px; background: {t['canvas']}; opacity: 0.5"></div>
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {t['scrim']}"></div>
  <nav aria-label="Sidebar" style="position: absolute; left: 0; top: 0; bottom: 0; width: 324px; background: {t['drawer']}; border-right: 1px solid {t['hair']}; padding: 56px 10px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 6px">
    <div style="display: flex; align-items: center; gap: 10px; height: 44px; padding: 0 4px 0 6px">
      {app_icon(th, 30, 8)}<span style="flex: 1; font-size: 18px; font-weight: 700; letter-spacing: -0.01em">PocketIon</span>
      {gbtn(th, ic('search', 18), 'Search', size=40)}
    </div>
    <a href="v2-ios-home.dc.html" style="display: flex; align-items: center; gap: 12px; height: 50px; padding: 0 12px; margin-top: 6px; border-radius: 16px; text-decoration: none"><span aria-hidden="true" style="width: 34px; height: 28px; border-radius: 14px; background: {t['well']}; border: 1px solid {t['hair']}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; color: {t['ink']}; flex: none">{ic('plus', 16, sw=2.4)}</span><span style="flex: 1; font-size: 16px; font-weight: 600">New Conversation</span></a>
    {nav_row('violet', 'clock', 'Automations', '3', '#')}
    {nav_row('cyan', 'puzzle', 'Plugins', '2', '#')}
    <div style="padding: 14px 12px 4px; font-size: 13px; font-weight: 600; color: {t['sec']}">Pinned</div>
    {conv('Release checklist v2.3', f'<span style="font-size: 12.5px; color: {t["sec"]}">1h</span>').replace('padding: 0 12px 0 46px', 'padding: 0 12px')}
    <div style="display: flex; align-items: center; padding: 14px 4px 4px 12px; font-size: 13px; font-weight: 600; color: {t['sec']}"><span style="flex: 1">Projects</span>
      <button aria-label="Display options" style="width: 36px; height: 32px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('list', 17)}</button>
      <button aria-label="New project" style="width: 36px; height: 32px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('plus', 18)}</button>
    </div>
    <a href="#" style="display: flex; align-items: center; gap: 12px; height: 40px; padding: 0 12px; text-decoration: none; font-size: 15px; font-weight: 600">{ic('folder', 20, t['sec'])}ledger-svc</a>
    {conv('Add rate limiter to /transfers', dot(tone(th,'amber'), 8, 'Needs approval'), active=True)}
    {conv('Fix flaky TestSettlementBatch', dot(tone(th,'blue'), 8, 'Unread'))}
    {conv('Upgrade to Go 1.25', f'<span style="font-size: 12.5px; color: {t["sec"]}">4h</span>')}
    <a href="#" style="display: flex; align-items: center; gap: 12px; height: 40px; padding: 0 12px; margin-top: 4px; text-decoration: none; font-size: 15px; font-weight: 600">{ic('folder', 20, t['sec'])}web-console</a>
    {conv('Dark mode for settings page', arc(th, 14), href='v2-ios-typing.dc.html')}
    <div style="margin-top: auto; display: flex; flex-direction: column; gap: 2px; border-top: 1px solid {t['hair']}; padding-top: 8px">
      <a href="#" style="display: flex; align-items: center; gap: 12px; height: 50px; padding: 0 12px; border-radius: 16px; text-decoration: none">{badge(th, 'neutral', 'gear')}<span style="flex: 1; font-size: 16px; font-weight: 500">Settings</span><span style="display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: {t['sec']}">{dot(tone(th,'emerald'), 7)}MacBook Pro</span></a>
    </div>
  </nav>'''
    page('v2-ios-drawer', 'PocketIon v2 · Sidebar', body, W, H, th)


# ------------------------------------------------------------------ Artifacts sheet (renamed from Conversation Overview)
def artifacts(th):
    t = T[th]
    sheet_bg = 'rgba(26,27,29,0.86)' if th == 'dark' else 'rgba(249,250,251,0.92)'

    def doc_row(tn, g, title, meta, trail='', last=False):
        div = '' if last else f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'
        return f'''<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">{title}</span><span style="font-size: 12.5px; color: {t['sec']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{meta}</span></span>{trail}{ic('chev_r', 15, t['muted'], 2.2)}</a>{div}'''

    def file_row(ext, name, folder, add, rem, tag='', last=False):
        div = '' if last else f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'
        tg = f'<span style="height: 18px; padding: 0 6px; border-radius: 9px; background: {t["well"]}; font-size: 11px; font-weight: 600; color: {t["sec"]}; display: inline-flex; align-items: center">{tag}</span>' if tag else ''
        return f'''<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 52px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 34px; height: 28px; border-radius: 14px; background: {t['well']}; border: 1px solid {t['hair']}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex: none">{lang(ext, 16, th)}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25"><span style="display: flex; align-items: center; gap: 6px"><span style="{MONO}; font-size: 13.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span>{tg}</span><span style="{MONO}; font-size: 11.5px; color: {t['muted']}">{folder}</span></span><span style="{MONO}; font-size: 12.5px"><span style="color: {tone(th,'emerald',True)}">+{add}</span> <span style="color: {tone(th,'coral',True)}">−{rem}</span></span>{ic('chev_r', 15, t['muted'], 2.2)}</a>{div}'''

    seg_ctl = f'''<div role="tablist" aria-label="Filter artifacts" style="display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 2px; padding: 3px; border-radius: 18px; background: {rgba('#000000',0.28) if th=='dark' else rgba('#0C0D10',0.06)}">
      <button role="tab" aria-selected="true" style="height: 30px; border-radius: 15px; background: rgba(255,255,255,0.20); box-shadow: inset 0 1px 0 rgba(255,255,255,0.18), 0 1px 3px rgba(0,0,0,0.25); color: {t['ink']}; font-size: 13px; font-weight: 600; text-align: center">All 8</button>
      <button role="tab" aria-selected="false" style="height: 30px; border-radius: 15px; font-size: 13px; font-weight: 500; color: {t['sec']}; text-align: center">Docs 3</button>
      <button role="tab" aria-selected="false" style="height: 30px; border-radius: 15px; font-size: 13px; font-weight: 500; color: {t['sec']}; text-align: center">Code 4</button>
      <button role="tab" aria-selected="false" style="height: 30px; border-radius: 15px; font-size: 13px; font-weight: 500; color: {t['sec']}; text-align: center">Media 1</button>
    </div>'''
    total = 128 + 14
    diffbar = f'<div aria-hidden="true" style="display: flex; height: 4px; border-radius: 2px; overflow: hidden; gap: 2px; margin: 0 16px 6px"><span style="flex: 128; background: {tone(th,"emerald")}"></span><span style="flex: 14; background: {tone(th,"coral")}"></span></div>'
    review_chip = f'<span style="height: 22px; padding: 0 8px; border-radius: 11px; background: {rgba(tone(th,"amber"),0.16)}; color: {tone(th,"amber",True)}; font-size: 11.5px; font-weight: 700; display: inline-flex; align-items: center; margin-right: 2px">Review</span>'
    card = f'border-radius: 20px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden'

    body = f'''
  <div aria-hidden="true" style="position: absolute; inset: 0; padding: 56px 16px 0; display: flex; flex-direction: column; gap: 14px">
    <div style="height: 44px; display: flex; align-items: center; gap: 10px"><span style="width: 44px; height: 44px; border-radius: 22px; background: {t['well']}"></span><span style="font-weight: 600">Add rate limiter</span></div>
    <div style="align-self: flex-end; width: 240px; height: 58px; border-radius: 20px; background: {t['bubble']}"></div>
    <div style="height: 14px; width: 300px; border-radius: 7px; background: {t['card']}"></div>
  </div>
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {t['scrim']}"></div>

  <section aria-label="Artifacts" style="position: absolute; left: 8px; right: 8px; top: 84px; bottom: 8px; border-radius: 40px; background: {sheet_bg}; backdrop-filter: blur(30px) saturate(180%); -webkit-backdrop-filter: blur(30px) saturate(180%); border: 1px solid {t['hair2']}; box-shadow: inset 0 1px 0 {rgba('#FFFFFF',0.12) if th=='dark' else rgba('#FFFFFF',0.9)}; padding: 8px 12px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; overflow: hidden">
    <span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t['muted']}; opacity: 0.6"></span>
    <div style="display: flex; align-items: center; gap: 10px; padding: 0 4px">
      <span style="flex: 1; display: flex; flex-direction: column"><h2 style="margin: 0; font-size: 22px; font-weight: 700; letter-spacing: -0.01em">Artifacts</h2><span style="font-size: 13px; color: {t['sec']}">Add rate limiter · 8 items</span></span>
      {gpill(th, 'Done', None, 'v2-ios-chat.dc.html', h=38, pad='0 16px', fs=15)}
    </div>
    {seg_ctl}

    <div style="display: flex; flex-direction: column; gap: 6px">
      {eyebrow(th, 'Documents')}
      <div style="{card}">
        {doc_row('amber', 'doc', 'Rate Limiter Design', 'Draft · 1 diagram · updated 2m', review_chip)}
        {doc_row('violet', 'doc', 'Implementation Plan', 'v2 · Approved · 2 comments')}
        {doc_row('emerald', 'doc', 'Walkthrough', 'Ready · 1 recording', last=True)}
      </div>
    </div>

    <div style="display: flex; flex-direction: column; gap: 6px">
      {eyebrow(th, 'Code changes · 4 files', f'<span style="{MONO}"><span style="color: {tone(th,"emerald",True)}">+128</span> <span style="color: {tone(th,"coral",True)}">−14</span></span>')}
      <div style="{card}; padding-top: 10px">
        {diffbar}
        {file_row('go', 'ratelimit.go', 'middleware/', 96, 4)}
        {file_row('go', 'transfers.go', 'router/', 18, 6)}
        {file_row('go', 'ratelimit_test.go', 'middleware/', 10, 2, 'test')}
        {file_row('yaml', 'limits.yaml', 'config/', 4, 2, last=True)}
        <a href="#" style="display: flex; align-items: center; justify-content: center; gap: 6px; height: 46px; border-top: 1px solid {t['hair']}; font-size: 14.5px; font-weight: 600; text-decoration: none">Review all changes{ic('chev_r', 15, t['sec'], 2.2)}</a>
      </div>
    </div>

    <div style="{card}">
      <a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">
        <span aria-hidden="true" style="width: 52px; height: 36px; border-radius: 9px; background: linear-gradient(135deg, {t['well2']}, {t['well']}); border: 1px solid {t['hair']}; display: flex; align-items: center; justify-content: center; color: {t['ink']}; flex: none"><svg width="14" height="14" viewBox="0 0 24 24" fill="currentColor"><path d="M8 5.5v13l10-6.5z"/></svg></span>
        <span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Browser recording</span><span style="font-size: 12.5px; color: {t['sec']}">Load test dashboard · 0:42</span></span>
        {ic('chev_r', 15, t['muted'], 2.2)}
      </a>
    </div>
  </section>'''
    page('v2-ios-artifacts' + ('' if th == 'dark' else '-light'), 'PocketIon v2 · Artifacts', body, W, H, th)


# ------------------------------------------------------------------ Permission preset popover (risk ramp)
def permissions(th='dark'):
    t = T[th]

    def opt(tn, g, name, desc, sel=False, tag=''):
        bg = f'background: {rgba("#FFFFFF",0.08) if th=="dark" else rgba("#0C0D10",0.05)};' if sel else ''
        chk = ic('check', 18, t['ink'], 2.6) if sel else '<span style="width: 18px"></span>'
        tg = f'<span style="height: 20px; padding: 0 7px; border-radius: 10px; background: {rgba(tone(th,"amber"),0.16)}; color: {tone(th,"amber",True)}; font-size: 11px; font-weight: 700; display: inline-flex; align-items: center">{tag}</span>' if tag else ''
        return f'<button role="menuitemradio" aria-checked="{"true" if sel else "false"}" style="width: 100%; display: flex; align-items: center; gap: 12px; min-height: 60px; padding: 0 12px; border-radius: 16px; box-sizing: border-box; {bg}">{badge(th, tn, g)}<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.25"><span style="display: flex; align-items: center; gap: 8px; font-size: 15.5px; font-weight: 600">{name}{tg}</span><span style="font-size: 12.5px; color: {t["sec"]}">{desc}</span></span>{chk}</button>'

    ramp = f'''<div style="display: flex; flex-direction: column; gap: 5px; padding: 4px 12px 8px">
      <div aria-hidden="true" style="display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 3px"><span style="height: 4px; border-radius: 2px; background: {tone(th,'emerald')}"></span><span style="height: 4px; border-radius: 2px; background: {tone(th,'blue')}"></span><span style="height: 4px; border-radius: 2px; background: {tone(th,'amber')}"></span></div>
      <div style="display: flex; justify-content: space-between; font-size: 11.5px; color: {t['sec']}"><span>You approve more</span><span>Agent decides more</span></div>
    </div>'''
    body = mist(th, 150) + nav_chat(th) + status_strip(th, 'running') + f'''
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {rgba('#000000',0.30) if th=='dark' else rgba('#0C0D10',0.10)}; z-index: 3"></div>
  <div role="menu" aria-label="Permissions for this conversation" style="position: absolute; left: 12px; right: 12px; bottom: 150px; border-radius: 28px; padding: 10px 6px 8px; z-index: 4; box-sizing: border-box; {glass(th, strong=True)}">
    <div style="padding: 4px 12px 8px; display: flex; justify-content: space-between; align-items: baseline"><span style="font-size: 15px; font-weight: 700">Permissions</span><span style="font-size: 12.5px; color: {t['sec']}">This conversation</span></div>
    {ramp}
    {opt('emerald', 'eye', 'Request Review', 'Every command waits for you', sel=True)}
    {opt('blue', 'shield_check', 'Auto', 'Sandboxed; agent decides when it’s safe')}
    {opt('amber', 'bolt', 'Turbo', 'Runs everything without asking', tag='High risk')}
    <div style="margin: 6px 12px 2px; padding-top: 10px; border-top: 1px solid {t['hair']}; font-size: 12.5px; line-height: 1.45; color: {t['sec']}">This conversation only. Auto is local-only — Cloud conversations offer Request Review or Turbo. Turbo asks for Face ID once.</div>
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; border-radius: 22px; padding: 12px 6px 6px; display: flex; flex-direction: column; gap: 8px; box-sizing: border-box; z-index: 3; {glass(th)}">
    <span style="padding: 0 8px; font-size: 16px; color: {t['ink']}">Use 1000/s instead — staging is smaller than prod.</span>
    <div style="display: flex; align-items: center; gap: 4px">
      <span style="width: 38px; height: 38px; display: flex; align-items: center; justify-content: center">{ic('plus', 21, sw=2)}</span>
      {chip(th, f'Gemini 4 Neon<span style="color: {t["sec"]}; font-weight: 500">High</span>', 'chev_d', 'Model: Gemini 4 Neon, High', '#')}
      <span style="flex: 1"></span>
      {preset_btn(th, True)}
      <span style="width: 38px; height: 38px; border-radius: 19px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center">{ic('up', 19, sw=2.5)}</span>
    </div>
  </div>'''
    page('v2-ios-permissions', 'PocketIon v2 · Permission presets', body, W, H, th)


def home_many(th='dark'):
    """5 things need you: show the 3 oldest, then '2 more' → Activity (Needs you). Never an 'Approve all'."""
    t = T[th]
    def r(g, tn, ttl, sub, href='v2-ios-chat.dc.html'):
        return (f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span><span style="font-size: 12.5px; color: {tone(th, "amber", True)}">{sub}</span></span>{ic("chev_r", 16, t["muted"], 2.2)}</a>')
    div_ = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 60px"></div>'
    body = mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar', 'v2-ios-drawer.dc.html')}
    {gpill(th, dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host', h=40, pad='0 12px 0 14px', fs=14)}
    {gbtn(th, ic('search', 20), 'Search conversations')}
  </div>
  <div style="position: absolute; left: 20px; right: 20px; top: 124px; display: flex; align-items: center; gap: 12px">
    {app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {t['sec']}">Welcome back, Alex</span><span style="font-size: 20px; font-weight: 700; letter-spacing: -0.01em">5 things need you</span></span></div>
  <div style="position: absolute; left: 16px; right: 16px; top: 196px; display: flex; flex-direction: column; gap: 8px">
    <div style="display: flex; align-items: center; justify-content: space-between; padding: 0 4px; font-size: 13px; font-weight: 600; color: {t['sec']}"><span>Needs you · 5 · oldest first</span><a href="v2-ios-review-asks.dc.html" style="display: flex; align-items: center; gap: 4px; height: 28px; padding: 0 8px 0 12px; border-radius: 14px; font-size: 13px; font-weight: 600; color: {t['ink']}; text-decoration: none; {glass_btn(th)}">Approve all{ic('chev_r', 12, t['sec'], 2.4)}</a></div>
    <div style="border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; overflow: hidden">
      {r('terminal', 'amber', 'Add rate limiter to /transfers', 'Approve a command · 12m')}{div_}
      {r('globe', 'amber', 'Checkout flow e2e', 'Allow browser action · 8m')}{div_}
      {r('chat', 'amber', 'Migrate to Vite 7', 'Answer a question · 3m')}{div_}
      <a href="v2-ios-activity.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 50px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 34px; display: flex; justify-content: center; flex: none">{dot(tone(th, 'amber'), 8)}</span><span style="flex: 1; font-size: 15px; font-weight: 600">2 more waiting</span><span style="font-size: 13px; color: {t['sec']}">See all</span>{ic('chev_r', 16, t['muted'], 2.2)}</a>
    </div>
    <span style="padding: 0 4px; font-size: 12.5px; color: {t['sec']}; line-height: 1.45">Approve all lists every command first. Risky ones stay off until you turn them on.</span>
    <div style="padding: 10px 4px 0; font-size: 13px; font-weight: 600; color: {t['sec']}">Running · 2</div>
    <div style="border-radius: 18px; background: {t['card']}; border: 1px solid {t['hair']}; overflow: hidden">
      <a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 54px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 34px; display: flex; justify-content: center; flex: none">{arc(th, 16)}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Dark mode for settings page</span><span style="font-size: 12.5px; color: {t['sec']}">Cloud · 2 of 5 done</span></span>{ic('chev_r', 16, t['muted'], 2.2)}</a>
    </div>
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project: ledger-svc', h=32, pad='0 10px', fs=13)}
    {gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch: main', h=32, pad='0 10px', fs=13)}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <a href="v2-ios-sheet-context.dc.html" aria-label="Add" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('plus', 22, sw=2)}</a>
    <span style="flex: 1; font-size: 15.5px; color: {t['muted']}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</span></div>'''
    page('v2-ios-home-many', 'PocketIon v2 · Home · many approvals', body, W, H, th)


home_many()
for th in ('dark', 'light'):
    home(th)
    chat(th)
    artifacts(th)
typing()
drawer()
print('ios v2 ok')
