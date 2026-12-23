"""iOS 26 floating Liquid Glass sheets: Model (re-tuned), Add Context, Search, Permissions."""
from v2common import *

W, H = 390, 844


def backdrop(th, host='MacBook Pro', offline=False):
    return ios_page_behind(th, 'home')


def _old_backdrop(th, host='MacBook Pro', offline=False):
    t = T[th]
    d = dot(tone(th, 'coral' if offline else 'emerald'), 8)
    label = host + (' · Offline' if offline else '')
    return f'''
  <div aria-hidden="true" style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between">
    <span style="width: 44px; height: 44px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('sidebar', 21)}</span>
    <span style="height: 40px; padding: 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; {glass(th)}">{d}{label}{ic('chev_d', 14, t['sec'], 2.4)}</span>
    <span style="width: 44px; height: 44px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('search', 20)}</span>
  </div>
  <div aria-hidden="true" style="position: absolute; left: 0; right: 0; top: 300px; text-align: center; font-size: 28px; font-weight: 700; letter-spacing: -0.02em; color: {t['muted']}">Welcome back, Alex.</div>
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {rgba('#000000', 0.45) if th == 'dark' else rgba('#0C0D10', 0.16)}"></div>'''


def sheet(th, top, inner, label):
    t = T[th]
    return (f'<section aria-label="{label}" style="position: absolute; left: 8px; right: 8px; top: {top}px; bottom: 8px; border-radius: 44px; {lg_sheet(th)}; padding: 8px 14px 18px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; overflow: hidden">'
            f'<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t["muted"]}; opacity: 0.55; flex: none"></span>{inner}</section>')


def header(th, title, left='', right=''):
    return f'''<div style="display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; min-height: 44px">
      <span style="justify-self: start">{left}</span><h2 style="margin: 0; font-size: 18px; font-weight: 700">{title}</h2><span style="justify-self: end">{right}</span></div>'''


def card(th, rows):
    t = T[th]
    return f'<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden">' + ''.join(rows) + '</div>'


def div(th, inset=62):
    return f'<div style="height: 1px; background: {T[th]["hair"]}; margin-left: {inset}px"></div>'


# --------------------------------------------------------------- Model (re-tuned: no navy, no blue text)
def model(th):
    t = T[th]
    sel_bg = '#2A2B2E' if th == 'dark' else '#FFFFFF'
    track = rgba('#000000', 0.32) if th == 'dark' else rgba('#0C0D10', 0.06)
    segs = ''.join(
        f'<button role="radio" aria-checked="{"true" if s == "Extra High" else "false"}" style="height: 32px; border-radius: 16px; font-size: 13px; font-weight: {600 if s == "Extra High" else 500}; text-align: center; '
        + (f'background: rgba(255,255,255,0.20); box-shadow: inset 0 1px 0 rgba(255,255,255,0.18), 0 1px 3px rgba(0,0,0,0.25); color: {t["ink"]}' if s == 'Extra High' else f'color: {t["sec"]}') + f'">{s}</button>'
        for s in ['Low', 'Medium', 'High', 'Extra High'])
    others = []
    for i, n in enumerate(['Gemini 4 Carbon', 'Gemini 4 Hydrogen', 'Claude Opus 5.5', 'Claude Sonnet 5.5']):
        if i:
            others.append(div(th, 16))
        others.append(f'<button role="radio" aria-checked="false" style="width: 100%; display: flex; align-items: center; min-height: 48px; padding: 0 16px; box-sizing: border-box; font-size: 16px">{n}</button>')
    others += [div(th, 16), f'<button aria-expanded="false" style="width: 100%; display: flex; align-items: center; min-height: 48px; padding: 0 16px; box-sizing: border-box; font-size: 15px; color: {t["sec"]}"><span style="flex: 1; text-align: left">More models</span>{ic("chev_d", 15, t["muted"], 2.4)}</button>']

    def quota(lbl, pct):
        return (f'<div style="flex: 1; border-radius: 18px; {lg_card(th)}; padding: 12px 14px; display: flex; flex-direction: column; gap: 10px">'
                f'<div style="display: flex; justify-content: space-between; font-size: 14px"><span style="color: {t["sec"]}">{lbl}</span><span style="font-weight: 600; font-variant-numeric: tabular-nums">{pct}%</span></div>'
                f'<div role="progressbar" aria-label="{lbl} remaining" aria-valuenow="{pct}" aria-valuemin="0" aria-valuemax="100" style="height: 5px; border-radius: 3px; background: {t["track"]}"><span style="display: block; width: {pct}%; height: 100%; border-radius: 3px; background: {t["ink"]}; opacity: 0.85"></span></div></div>')

    inner = header(th, 'Model', gbtn(th, ic('refresh', 18, sw=2.1), 'Refresh models', size=40), gpill(th, 'Done', h=40, pad='0 18px', fs=15, nested=True)) + f'''
    <a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 62px; padding: 0 14px; border-radius: 22px; background: {'#232427' if th == 'dark' else '#FFFFFF'}; border: 1px solid {t['hair']}; text-decoration: none">
      {badge(th, 'blue', 'sparkle')}
      <span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Orchestrator</span><span style="font-size: 13px; color: {t['sec']}">Neon plans · Hydrogen executes</span></span>
      {ic('chev_r', 16, t['muted'], 2.2)}
    </a>
    {eyebrow(th, 'Models')}
    <div style="border-radius: 22px; background: {sel_bg}; border: 1px solid {t['hair2']}; padding: 14px 14px 14px 16px; display: flex; flex-direction: column; gap: 12px">
      <div style="display: flex; align-items: center; gap: 8px"><span style="font-size: 17px; font-weight: 700">Gemini 4 Neon</span><span style="height: 20px; padding: 0 7px; border-radius: 10px; border: 1px solid {t['hair2']}; font-size: 11.5px; font-weight: 600; color: {t['sec']}; display: inline-flex; align-items: center">New</span><span style="flex: 1"></span>{ic('check', 20, t['ink'], 2.6)}</div>
      <div style="display: flex; justify-content: space-between; font-size: 13px; color: {t['sec']}"><span>Thinking</span><span>Uses more quota</span></div>
      <div role="radiogroup" aria-label="Thinking level" style="display: grid; grid-template-columns: 1fr 1.1fr 1fr 1.25fr; gap: 2px; padding: 3px; border-radius: 19px; background: {track}">{segs}</div>
    </div>
    {card(th, others)}
    <div style="display: flex; justify-content: space-between; align-items: baseline; padding: 0 4px"><span style="font-size: 13px; font-weight: 600; color: {t['sec']}">Google AI Ultra quota</span><a href="#" style="font-size: 13px; font-weight: 600; text-decoration: none; display: flex; align-items: center; gap: 2px">View usage{ic('chev_r', 13, t['sec'], 2.4)}</a></div>
    <div style="display: flex; gap: 10px">{quota('5h limit', 69)}{quota('Weekly', 79)}</div>'''
    page('v2-ios-sheet-model' + ('' if th == 'dark' else '-light'), 'PocketIon v2 · Model sheet', backdrop(th, offline=True) + sheet(th, 108, inner, 'Model'), W, H, th)


# --------------------------------------------------------------- Add Context
def context(th='dark'):
    t = T[th]

    def tile(tn, g, title, sub):
        return f'<button style="flex: 1; display: flex; align-items: center; gap: 10px; min-height: 64px; padding: 0 12px; border-radius: 22px; {lg_card(th)}; box-sizing: border-box">{badge(th, tn, g)}<span style="display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 15px; font-weight: 600">{title}</span><span style="font-size: 12.5px; color: {t["sec"]}">{sub}</span></span></button>'

    def row(tn, g, title, sub, trail=None):
        tr = trail or ic('chev_r', 16, t['muted'], 2.2)
        return f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 62px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{title}</span><span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{tr}</a>'

    def row(tn, g, title, sub, trail=None, href='#'):
        tr = trail or ic('chev_r', 16, t['muted'], 2.2)
        sb = f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
        return f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: {58 if sub else 52}px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{title}</span>{sb}</span>{tr}</a>'

    val = lambda v: f'<span style="display: flex; align-items: center; gap: 4px; font-size: 14px; color: {t["sec"]}; white-space: nowrap">{v}{ic("chev_r", 16, t["muted"], 2.2)}</span>'
    conv_rows = [row('blue', 'shield_check', 'Permission', '', val('Auto'), 'v2-ios-sheet-permissions.dc.html')]  # Model lives in the composer chip
    rows = [row('violet', 'doc', 'Files', 'Browse workspace files'), div(th),
            row('neutral', 'folder', 'Folder', 'Attach a workspace directory'), div(th),
            row('blue', 'at', 'Mentions', 'Rules, conversations & plugins'), div(th),
            row('cyan', 'slash', 'Actions', 'Commands, skills & workflows'), div(th),
            row('emerald', 'globe', 'Browser', 'Browser workflow agent', f'<span style="height: 30px; padding: 0 11px; border-radius: 15px; background: {t["well"]}; font-size: 13px; font-weight: 600; display: flex; align-items: center; {MONO}">/browser</span>'), div(th),
            row('violet', 'drive', 'Drive', 'Search Google Drive with @drive:')]
    inner = header(th, 'Add Context', '', gbtn(th, ic('close', 18, sw=2.4), 'Close', size=40, nested=True)) + f'''
    <div style="display: flex; gap: 10px">{tile('coral', 'photo', 'Photos', 'Photo Library')}{tile('cyan', 'clip', 'Device Files', 'PDF, doc, media')}</div>
    <div style="display: flex; justify-content: space-between; align-items: center; padding: 0 4px"><span style="font-size: 13px; font-weight: 600; color: {t['sec']}">Workspace &amp; tools</span><span style="height: 26px; padding: 0 10px; border-radius: 13px; border: 1px solid {t['hair2']}; display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: {t['sec']}">{dot(tone(th, 'emerald'), 7)}MacBook Pro</span></div>
    {card(th, rows)}
    <div style="padding: 0 4px; font-size: 13px; font-weight: 600; color: {t['sec']}">This conversation</div>
    {card(th, conv_rows)}'''
    page('v2-ios-sheet-context', 'PocketIon v2 · Add Context', backdrop(th) + sheet(th, 150, inner, 'Add Context'), W, H, th)


# --------------------------------------------------------------- Search
def search(th='dark'):
    t = T[th]
    items = [('run', 'Add rate limiter to /transfers', 'ledger-svc · Needs approval', 'now'),
             ('run', 'Dark mode for settings page', 'web-console · Cloud · 2 of 5 done', 'now'),
             ('new', 'Fix flaky TestSettlementBatch', 'ledger-svc · New reply', '1m'),
             ('idle', 'Upgrade to Go 1.25', 'ledger-svc · Idle', '27m'),
             ('idle', 'Bundle size regression', 'web-console · Idle', '28m'),
             ('idle', 'Migrate to Vite 7', 'web-console · Idle', '37m')]
    rows = []
    for i, (k, title, sub, tm) in enumerate(items):
        lead = arc(th, 15) if k == 'run' else (dot(tone(th, 'emerald'), 9, 'New reply') if k == 'new' else ic('chat_o', 17, t['muted']))
        if i:
            rows.append(div(th, 46))
        rows.append(f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 62px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 18px; display: flex; justify-content: center; flex: none">{lead}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 13px; color: {t["sec"]}">{sub}</span></span><span style="font-size: 13px; color: {t["sec"]}">{tm}</span></a>')
    inner = f'''<div style="display: flex; align-items: center; gap: 10px">
      <label style="flex: 1; min-width: 0; height: 48px; border-radius: 24px; display: flex; align-items: center; gap: 10px; padding: 0 16px; box-sizing: border-box; {glass_in(th)}">{ic('search', 19, t['sec'])}<input aria-label="Search conversations and projects" placeholder="Search chats &amp; projects" style="flex: 1; min-width: 0; background: none; border: 0; outline: none; font-size: 16px; color: {t['ink']}"></label>
      <button aria-label="Close search" style="width: 44px; height: 44px; border-radius: 22px; display: flex; align-items: center; justify-content: center; flex: none; box-sizing: border-box; {glass_in(th)}">{ic('close', 18, sw=2.4)}</button>
    </div>
    {eyebrow(th, 'Recent')}
    {card(th, rows)}'''
    page('v2-ios-sheet-search', 'PocketIon v2 · Search', backdrop(th) + sheet(th, 380, inner, 'Search'), W, H, th)


# --------------------------------------------------------------- Permissions (sheet, light — matches the accepted "方案 A")
def permissions_sheet(th='light'):
    t = T[th]

    def opt(tn, g, name, desc, tag='', tag_kind='neutral', sel=False):
        if tag:
            if tag_kind == 'amber':
                tg = f'<span style="height: 22px; padding: 0 8px; border-radius: 11px; background: {rgba(tone(th, "amber"), 0.14)}; color: {tone(th, "amber", True)}; font-size: 12px; font-weight: 700; display: inline-flex; align-items: center">{tag}</span>'
            else:
                tg = f'<span style="height: 22px; padding: 0 8px; border-radius: 11px; background: {t["well"]}; color: {t["sec"]}; font-size: 12px; font-weight: 600; display: inline-flex; align-items: center">{tag}</span>'
        else:
            tg = ''
        chk = (f'<span style="width: 26px; height: 26px; border-radius: 13px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center; flex: none">{ic("check", 15, sw=3)}</span>' if sel else '<span style="width: 26px"></span>')
        bg = f'background: {rgba("#0C0D10", 0.035) if th == "light" else rgba("#FFFFFF", 0.05)};' if sel else ''
        return f'<button role="radio" aria-checked="{"true" if sel else "false"}" style="width: 100%; display: flex; align-items: center; gap: 12px; min-height: 70px; padding: 0 14px 0 16px; box-sizing: border-box; {bg}">{badge(th, tn, g)}<span style="flex: 1; display: flex; flex-direction: column; gap: 2px"><span style="display: flex; align-items: center; gap: 8px; font-size: 16.5px; font-weight: 700">{name}{tg}</span><span style="font-size: 13.5px; color: {t["sec"]}">{desc}</span></span>{chk}</button>'

    rows = [opt('emerald', 'eye', 'Request Review', 'Every command requires approval.', 'Default'), div(th),
            opt('blue', 'shield_check', 'Auto', 'Sandboxed, agent decides the rest.', sel=True), div(th),
            opt('amber', 'bolt', 'Turbo', 'Run all commands without restrictions.', 'Unrestricted', 'amber')]
    inner = header(th, 'Permissions', '', gpill(th, 'Done', h=40, pad='0 18px', fs=15, nested=True)) + f'''
    {card(th, rows)}
    <div style="display: flex; gap: 8px; align-items: flex-start; padding: 0 6px; font-size: 13.5px; color: {t['sec']}">{fi('info', 16, t['muted'])}<span>Applies to this conversation without changing your Mac/PC Settings. Auto is local-only: Cloud conversations offer Request Review or Turbo.</span></div>'''
    page('v2-ios-sheet-permissions' + ('-light' if th == 'light' else ''), 'PocketIon v2 · Permissions sheet', backdrop(th) + sheet(th, 390, inner, 'Permissions'), W, H, th)


model('dark')
model('light')
context()
search()
permissions_sheet('light')
permissions_sheet('dark')
print('sheets ok')
