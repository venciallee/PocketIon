"""Settings in three sections, like Antigravity 2.42.0 ("Settings are now organized into Preferences, Agent, and System
sections"): Preferences = how the app looks and talks to you; Agent = how the agent works; System = what it runs on.
The PC ↔ phone version row lives in System and is the quiet home of the "PC newer than tested" note."""
from v2common import *

W, H = 390, 844


def row(th, tn, g, title, value='', sub='', trail=None):
    t = T[th]
    v = f'<span style="font-size: 15px; color: {t["sec"]}; white-space: nowrap">{value}</span>' if value else ''
    s = f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    tr = trail if trail is not None else ic('chev_r', 15, t['muted'], 2.2)
    return (f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: {58 if sub else 52}px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{title}</span>{s}</span>{v}{tr}</a>')


def group(th, title, rows):
    t = T[th]
    sep = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'
    return (f'<div style="display: flex; flex-direction: column; gap: 8px"><span style="padding: 0 4px; font-size: 13px; font-weight: 600; color: {t["sec"]}">{title}</span>'
            f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{sep.join(rows)}</div></div>')


def version_status(th, kind):
    """The System row's trailing state. ok / pc_behind / pc_newer / unknown."""
    t = T[th]
    base = 'display: inline-flex; align-items: center; gap: 5px; font-size: 13.5px; font-weight: 600; white-space: nowrap;'
    if kind == 'ok':
        return f'<span style="{base} color: {tone(th, "emerald", True)}">{ic("check", 14, tone(th, "emerald", True), 2.6)}Compatible</span>'
    if kind == 'pc_behind':
        return f'<span style="{base} color: {tone(th, "amber", True)}">{dot(tone(th, "amber"), 7)}Update PC</span>'
    if kind == 'pc_newer':
        return f'<span style="{base} color: {t["ink"]}">Update app</span>'
    return f'<span style="{base} color: {t["sec"]}">Check versions</span>'


VERSION_SUB = {'ok': 'Antigravity 2.42.0 · app 1.8.2', 'pc_behind': 'Antigravity 2.36.2 · needs 2.42.0',
               'pc_newer': 'Antigravity 2.45.0 · newer than tested', 'unknown': 'Antigravity version unknown'}


def settings(th, vkind='ok'):
    t = T[th]
    chev = ic('chev_r', 15, t['muted'], 2.2)
    pref = group(th, 'Preferences', [row(th, 'neutral', 'gear', 'Appearance', 'System'), row(th, 'cyan', 'globe', 'Language', 'English'),
                                     row(th, 'coral', 'bell', 'Notifications', 'On'), row(th, 'blue', 'mic', 'Voice', 'Dictation')])
    agent = group(th, 'Agent', [row(th, 'violet', 'sparkle', 'Model', 'Gemini 4 Neon', sub='For new conversations · High'),
                                row(th, 'blue', 'shield_check', 'Permissions', 'Auto'), row(th, 'neutral', 'queue', 'Mid-turn messages', 'Queue'),
                                row(th, 'violet', 'clock', 'Automations', '3 on')])
    ver = (f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, "neutral", "info")}'
           f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Versions</span>'
           f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-variant-numeric: tabular-nums">{VERSION_SUB[vkind]}</span></span>'
           f'{version_status(th, vkind)}{chev}</a>')
    system = group(th, 'System', [row(th, 'emerald', 'laptop', 'Hosts', sub='MacBook Pro · Online · LAN'), ver,
                                  row(th, 'amber', 'bolt', 'Usage', 'Google AI Ultra'), row(th, 'neutral', 'copy', 'Diagnostics', sub='Copy for a bug report'),
                                  row(th, 'neutral', 'help', 'Help & feedback', trail=ic('ext', 15, t['muted'], 2.2))])
    head = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 12px; z-index: 3">'
            f'{gbtn(th, ic("back", 20, sw=2.2), "Back")}<span style="font-size: 30px; font-weight: 700; letter-spacing: -0.01em">Settings</span></div>')
    foot = f'<span style="text-align: center; font-size: 12px; color: {t["muted"]}">Independent client for Antigravity · not affiliated with Google</span>'
    return (head + f'<div style="position: absolute; left: 16px; right: 16px; top: 116px; bottom: 0; display: flex; flex-direction: column; gap: 18px; overflow: hidden">'
            f'{pref}{agent}{system}{foot}</div>')


for th in ('dark', 'light'):
    page('v2-ios-settings-3' + ('' if th == 'dark' else '-light'), 'PocketIon v2 · Settings · Preferences / Agent / System', settings(th), W, H, th)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(title, see, body, th='dark', S=0.62):
    t = T[th]
    w, h = round(W * S), round(H * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 52px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {t["ink"]}">{body}</div></div></div>')


def vrows(th):
    t = T[th]
    out = ''
    for k, lab in (('ok', 'In range'), ('pc_behind', 'PC behind (A)'), ('pc_newer', 'PC newer, works (silent elsewhere)'), ('unknown', 'Can’t read (D)')):
        out += (f'<div style="display: flex; flex-direction: column; gap: 6px"><span style="font-size: 12px; font-weight: 600; color: {D["sec"]}">{lab}</span>'
                f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; color: {t["ink"]}">'
                f'<div style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px">{badge(th, "neutral", "info")}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Versions</span>'
                f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-variant-numeric: tabular-nums">{VERSION_SUB[k]}</span></span>'
                f'{version_status(th, k)}{ic("chev_r", 15, t["muted"], 2.2)}</div></div></div>')
    return out


moves = [('Connection › Hosts & Connection', 'System › Hosts'), ('General › Appearance, Language', 'Preferences'),
         ('Agent & alerts › Notifications & live progress', 'Preferences › Notifications'), ('Agent & alerts › Permissions, Mid-turn messages', 'Agent'),
         ('(new) Model for new conversations', 'Agent › Model'), ('(new) Automations', 'Agent › Automations'),
         ('(new) Versions', 'System › Versions'), ('Help & about › Help, Feedback, Privacy, About', 'System › Help & feedback (About inside)'),
         ('Model usage (in the Model sheet)', 'System › Usage (same page)')]
mt = ''.join(f'<div style="display: flex; gap: 12px; padding: 7px 0; border-top: 1px solid {D["hair"]}; font-size: 13px"><span style="flex: 1; color: {D["sec"]}">{a}</span><span style="flex: 1">{b}</span></div>' for a, b in moves)
rules = [('Three sections', 'Preferences (how the app looks and reaches you) · Agent (how the agent works) · System (what it runs on, versions, usage, diagnostics). Same names and order as desktop 2.42.0.'),
         ('Versions row', 'Both versions, tabular. Trailing state: Compatible (emerald) · Update PC (amber, opens the How to update sheet) · Update app (store) · Check versions (Retry + Copy diagnostics). This is where “PC newer than tested, but working” is said — nowhere else.'),
         ('Rows', '52 pt (58 with a subtitle), badge 34×28, title 16/600, value 15 sec. Section title 13/600 sec. Groups: 22 pt radius on the card surface; 18 pt between groups.'),
         ('Not added', 'No search field (desktop has one; 13 rows don’t need it), no second Hosts entry, no Scan QR in the header (it lives in Hosts › Add).')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Settings: Preferences · Agent · System</h1>
  <span style="font-size: 15px; color: {D["sec"]}">The same three sections as Antigravity 2.42.0. The PC ↔ phone version state has one quiet home: System › Versions.</span></div>
  <div style="display: flex; gap: 28px; align-items: flex-start">
    {mini("Dark", "", settings("dark"))}{mini("Light", "", settings("light"), "light")}
    <div style="width: 400px; flex: none; display: flex; flex-direction: column; gap: 12px"><span style="font-size: 13px; font-weight: 700">System › Versions</span>{vrows("dark")}</div>
    <div style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Where today’s rows go</span>{mt}</div>
  </div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-settings-3', 'PocketIon v3 · Settings in three sections', body, 1720, 1060, 'dark', bg='#0B0C0E')
print('settings3 ok')
