"""Settings in three sections, like Antigravity 2.42.0 ("Settings are now organized into Preferences, Agent, and System
sections"): Preferences = how the app looks and talks to you; Agent = how the agent works; System = what it runs on.
The PC ↔ phone version row lives in System and is the quiet home of the "PC newer than tested" note."""
from v2common import *
from v2_pages import settings, W, H                        # the page itself is drawn with the other key pages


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
        return f'<span style="font-size: 15px; color: {t["sec"]}; white-space: nowrap">Compatible</span>'
    if kind == 'pc_behind':
        return f'<span style="{base} color: {tone(th, "amber", True)}">{dot(tone(th, "amber"), 7)}Update</span>'
    if kind == 'pc_newer':
        return f'<span style="{base} color: {t["ink"]}">Update app</span>'
    return f'<span style="{base} color: {t["sec"]}">Check versions</span>'


VERSION_SUB = {'ok': 'Antigravity 2.42.0', 'pc_behind': 'Antigravity 2.36.2',
               'pc_newer': 'Antigravity 2.45.0', 'unknown': 'Antigravity version unknown'}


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
         ('(new) Versions', 'System › Versions'), ('Help & about › Feedback, Rate, About', 'Help & about')]
mt = ''.join(f'<div style="display: flex; gap: 12px; padding: 7px 0; border-top: 1px solid {D["hair"]}; font-size: 13px"><span style="flex: 1; color: {D["sec"]}">{a}</span><span style="flex: 1">{b}</span></div>' for a, b in moves)
rules = [('Three sections', 'Preferences (how the app looks and reaches you) · Agent (how the agent works) · System (what it runs on, versions). Same names and order as desktop 2.42.0. Help & about closes the page.'),
         ('Versions row', 'Antigravity’s version; the app’s own is in About. Trailing state: Compatible (grey, nothing to do) · Update (amber; which version it needs is in the How to update sheet) · Update app (store) · Check versions (Retry + Copy diagnostics). This is where “PC newer than tested, but working” is said — nowhere else.'),
         ('Rows', '52, with a second line 60. Badge 34 × 28, title 16 semibold, value 15 in the second colour. Section title 13 semibold, on the edge of its box. Corner 22, 20 between groups.'),
         ('Not added', 'No search field (desktop has one; ten rows don’t need it), no second Hosts entry, no Scan QR in the header (it lives in Hosts & Connection).')]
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
# A computer that needs an update, and the same page in Chinese
ZH = [('Settings', '设置'), ('Preferences', '偏好设置'), ('Appearance', '外观'), ('Dark', '深色'), ('Light', '浅色'), ('Language', '语言'), ('English', '简体中文'), ('Notifications &amp; live progress', '通知与实时进度'), ('On', '已开启'), ('Permissions', '权限'),
      ('Mid-turn messages', '运行中消息'), ('Queue', '排队等待'), ('System', '系统'), ('Hosts &amp; Connection', '电脑'), ('MacBook Pro · Online', 'MacBook Pro · 在线'), ('Versions', '版本'), ('Update', '更新'), ('Help &amp; about', '帮助与关于'), ('Feedback', '问题反馈'),
      ('Rate PocketIon', '去评分'), ('About PocketIon', '关于 PocketIon'), ('Independent client for Antigravity · not affiliated with Google', 'Antigravity 的独立第三方客户端 · 与 Google 无关联')]
for th in ('dark', 'light'):
    x, html = '' if th == 'dark' else '-light', settings(th, update=True)
    page('v2-ios-settings' + x, 'PocketIon v5 · Settings, an update is needed', html, W, H, th)
    for a, b in ZH:
        html = html.replace(f'>{a}<', f'>{b}<')
    page('v2-ios-settings-zh' + x, 'PocketIon v5 · Settings · 简体中文', html, W, H, th)
print('settings3 ok')
