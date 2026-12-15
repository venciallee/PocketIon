"""Completeness pass A: onboarding, home surfaces, projects, automations, settings."""
from v2_dsl import *

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


EM, AM = tone(th, 'emerald'), tone(th, 'amber')

# ---------------------------------------------------------------- Onboarding (AntigravityWelcomeView / PairingAndSettingsScreens)
def welcome_core(plat, state='idle', dim=False):
    """state: idle | connecting | expired"""
    if state == 'connecting':
        action = f'<div style="display: flex; flex-direction: column; align-items: center; gap: 14px">{arc(th, 26)}<span style="font-size: 15px; color: {t["sec"]}">Connecting to Antigravity…</span>{btn("Cancel", "text", plat, h=40, fs=15)}</div>'
    elif state == 'expired':
        action = f'<div style="display: flex; flex-direction: column; align-items: center; gap: 12px"><span style="height: 32px; padding: 0 14px; border-radius: 16px; background: {rgba(AM, 0.14)}; color: {tone(th, "amber", True)}; display: flex; align-items: center; gap: 7px; font-size: 14px; font-weight: 600">{fi("info", 15)}Session expired</span></div>'
    else:
        action = btn('Get Started', 'mono', plat, h=52, fs=17, w=196)
    op = 'opacity: 0.35;' if dim else ''
    settings = (gbtn(th, ic('gear', 20) if 'gear' in S else fi('gear', 20), 'Settings') if plat == 'ios' else f'<button aria-label="Settings" style="width: 56px; height: 56px; border-radius: 16px; background: {A_HI}; display: flex; align-items: center; justify-content: center">{fi("gear", 22, t["ink"])}</button>')
    return f'''<div style="position: absolute; left: 24px; right: 24px; top: 200px; display: flex; flex-direction: column; align-items: center; text-align: center; gap: 20px; {op}">
      {app_icon(th, 88)}
      <div style="display: flex; flex-direction: column; gap: 10px"><span style="font-size: 32px; font-weight: 700; letter-spacing: -0.02em">PocketIon</span>
      <span style="font-size: 18px; line-height: 1.35; color: {t['ink']}; font-weight: 500; text-wrap: balance">Your Personal Dev Agent with Antigravity.</span>
      <span style="font-size: 15px; line-height: 1.45; color: {t['sec']}; text-wrap: balance">Connect to Antigravity on your Mac or PC to continue your sessions.</span></div>
      <div style="margin-top: 18px">{action}</div></div>
    <div style="position: absolute; left: 20px; bottom: 36px; {op}">{settings}</div>
'''


def connect_card(plat, expired=False):
    if expired:
        err = f'''<div style="border-radius: 16px; background: {rgba(tone(th, 'coral'), 0.12)}; padding: 10px 12px; display: flex; flex-direction: column; gap: 8px; text-align: left">
          <div style="display: flex; align-items: center; gap: 8px; color: {tone(th, 'coral', True)}; font-size: 13.5px; font-weight: 600">{fi('warn', 15)}<span style="flex: 1">Google sign-in for MacBook Pro expired</span>{ic('chev_u', 16, sw=2.2)}</div>
          <span style="{MONO}; font-size: 11.5px; color: {t['sec']}">relay 401 · token issued 14 days ago</span>
          <div style="display: flex">{btn('Retry Connection', 'tonal', plat, h=34, fs=13, icon='retry')}</div></div>'''
        title, desc = 'Connect to Remote Host', 'Sign in with Google again, or scan a new QR code.'
        btns = btn('Sign in with Google', 'mono', plat, h=52, fs=16) + btn('Pair via QR Code', 'tonal', plat, h=52, fs=16, icon='qr')
        btns = f'<div style="display: flex; flex-direction: column; gap: 10px">{btns}</div>'
    else:
        err = ''
        title, desc = 'Connect to Remote Host', 'Open Antigravity → Remote Control on your computer and scan its QR code.'
        btns = f'<div style="display: flex; flex-direction: column; gap: 6px">{btn("Pair via QR Code", "mono", plat, h=52, fs=16, icon="qr")}{btn("Try Offline Demo", "text", plat, h=44, fs=15)}</div>'
    inner = f'''<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t['muted']}; opacity: 0.55"></span>
      <h2 style="margin: 4px 0 0; font-size: 21px; font-weight: 700; text-align: center">{title}</h2>
      <p style="margin: -4px 8px 0; font-size: 14.5px; line-height: 1.45; color: {t['sec']}; text-align: center">{desc}</p>{err}{btns}'''
    if plat == 'ios':
        return f'<section aria-label="{title}" style="position: absolute; left: 10px; right: 10px; bottom: 10px; border-radius: 40px; padding: 10px 18px 18px; display: flex; flex-direction: column; gap: 14px; box-sizing: border-box; {glass(th, True)}">{inner}</section>'
    return f'<section aria-label="{title}" style="position: absolute; left: 0; right: 0; bottom: 0; border-radius: 28px 28px 0 0; background: #141517; padding: 12px 20px 32px; display: flex; flex-direction: column; gap: 14px; box-sizing: border-box">{inner}</section>'


def ios_status_glow():
    return f'<div aria-hidden="true" style="position: absolute; left: -80px; right: -80px; top: -120px; height: 520px; background: radial-gradient(50% 50% at 50% 50%, rgba(142,180,255,0.10), transparent 70%)"></div>'


B({'id': 'welcome', 'name': 'Get Started', 'custom': lambda plat: ios_status_glow() + welcome_core(plat)})
B({'id': 'welcome-connect', 'name': 'Connect to Remote Host', 'custom': lambda plat: ios_status_glow() + welcome_core(plat, dim=True) + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.35)"></div>' + connect_card(plat)})
B({'id': 'welcome-expired', 'name': 'Session expired', 'custom': lambda plat: welcome_core(plat, 'expired', dim=True) + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.35)"></div>' + connect_card(plat, True)})
B({'id': 'welcome-connecting', 'name': 'Connecting', 'custom': lambda plat: ios_status_glow() + welcome_core(plat, 'connecting')})


def viewfinder(plat):
    c = '#F4F5F6'
    return f'''<div style="position: relative; height: 330px; border-radius: 28px; background: radial-gradient(120% 90% at 50% 40%, #2A2C31, #0B0C0E); overflow: hidden; display: flex; align-items: center; justify-content: center">
      <div aria-hidden="true" style="position: relative; width: 200px; height: 200px">
        <span style="position: absolute; left: 0; top: 0; width: 38px; height: 38px; border-left: 4px solid {c}; border-top: 4px solid {c}; border-radius: 16px 0 0 0"></span>
        <span style="position: absolute; right: 0; top: 0; width: 38px; height: 38px; border-right: 4px solid {c}; border-top: 4px solid {c}; border-radius: 0 16px 0 0"></span>
        <span style="position: absolute; left: 0; bottom: 0; width: 38px; height: 38px; border-left: 4px solid {c}; border-bottom: 4px solid {c}; border-radius: 0 0 0 16px"></span>
        <span style="position: absolute; right: 0; bottom: 0; width: 38px; height: 38px; border-right: 4px solid {c}; border-bottom: 4px solid {c}; border-radius: 0 0 16px 0"></span>
        <span class="scanline" style="position: absolute; left: 26px; right: 26px; top: 99px; height: 2px; border-radius: 1px; background: {c}; box-shadow: 0 0 14px rgba(255,255,255,0.6)"></span>
      </div>
      <div style="position: absolute; left: 12px; right: 12px; bottom: 12px; display: flex; justify-content: space-between">{gbtn(th, ic('flash', 18), 'Torch', size=40)}{gbtn(th, fi('image', 18), 'Choose from Photos', size=40)}</div></div>'''

B({'id': 'qr-scan', 'name': 'Scan QR', 'kind': 'sheet', 'title_text': 'Pair via QR Code',
   'sheet': {'top': 64, 'right': 'close', 'and_top': 56},
   'blocks': [('html', viewfinder), ('para', 'On your computer, open Antigravity → <b>Remote Control</b> and point the camera at its QR code.', 14.5),
              ('group', [(('badge', 'neutral', 'link'), 'Paste link instead', 'antigravity.google/r/…', 'chev')])],
   'bottom': [('note', '<span style="display: block; text-align: center">Pairing creates a relay key for this device only. You can revoke it from Remote Control.</span>')]})


def webview(plat):
    """Google's real page is web content: we only draw a dashed wireframe so nobody mistakes it for our UI."""
    wf = lambda w, h=10: f'<span style="display: block; width: {w}; height: {h}px; border-radius: {h // 2}px; background: #DADDE2"></span>'
    field = lambda lbl, val, focus=False: f'<span style="display: flex; align-items: center; height: 44px; padding: 0 12px; border-radius: 8px; border: {2 if focus else 1}px solid {"#5B8DEF" if focus else "#C9CCD2"}; font-size: 14px; color: {"#2A2C31" if val else "#8B8D93"}; box-sizing: border-box">{val or lbl}{"<span style=" + chr(34) + "display: inline-block; width: 2px; height: 18px; background: #2A2C31; margin-left: 2px" + chr(34) + "></span>" if focus else ""}</span>'
    return f'''<div style="height: 300px; border-radius: {22 if plat == 'ios' else 16}px; background: #F7F8FA; overflow: hidden; display: flex; flex-direction: column">
      <div style="height: 36px; display: flex; align-items: center; justify-content: center; gap: 6px; background: #ECEEF1; font-size: 12.5px; color: #2A2C31; flex: none">{fi('lock', 12, '#198754')}<span style="{MONO}">accounts.google.com</span></div>
      <div style="flex: 1; position: relative; padding: 18px 20px; display: flex; flex-direction: column; gap: 12px; color: #2A2C31">
        <span aria-hidden="true" style="position: absolute; inset: 8px; border: 1.5px dashed #B8BCC4; border-radius: 14px"></span>
        <span style="font-size: 11px; font-weight: 700; letter-spacing: 0.06em; color: #8B8D93">GOOGLE’S OWN PAGE · NOT DRAWN BY US</span>
        {wf('45%', 12)}{wf('70%', 8)}
        {field('Password', '••••••••••', True)}
        <span style="display: flex; justify-content: flex-end"><span style="width: 76px; height: 36px; border-radius: 18px; background: #C9CCD2"></span></span>
        <span style="font-size: 12px; color: #55585F; line-height: 1.4">Email → password → 2-Step happen here, typed with the system keyboard. PocketIon only keeps the resulting relay key.</span></div></div>'''


def keyboard(plat):
    keys = lambda row: '<div style="display: flex; gap: 6px; justify-content: center">' + ''.join(f'<span style="flex: 1; max-width: 32px; height: 38px; border-radius: 6px; background: #5A5C62"></span>' for _ in range(row)) + '</div>'
    qt = (f'<div style="height: 40px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 14px; font-weight: 500; color: #F4F5F6">{fi("lock", 15, "#F4F5F6")}Passwords<span style="color: #A3A6AD; font-weight: 400">· alex@… (Keychain)</span></div>' if plat == 'ios'
          else f'<div style="height: 40px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 14px; color: #F4F5F6">{fi("lock", 15, "#F4F5F6")}Autofill with Google Password Manager</div>')
    return f'''<div aria-label="System keyboard with password AutoFill" style="margin: 0 -14px -18px; padding: 4px 6px 14px; background: #2B2C30; border-radius: 0 0 36px 36px; display: flex; flex-direction: column; gap: 8px">{qt}{keys(10)}{keys(9)}{keys(7)}</div>'''

B({'id': 'signin', 'name': 'Sign in with Google', 'kind': 'sheet', 'title_text': 'Sign in with Google',
   'sheet': {'top': 56, 'left': 'txt:Cancel', 'right': '', 'and_top': 44},
   'blocks': [('progress', 2, 3, 'blue'), ('note', 'Step 2 of 3 · Reconnect <b style="color: #D4D6DA">MacBook Pro</b> through Cloud Relay'), ('html', webview)],
   'bottom': [('html', keyboard)]})

# ---------------------------------------------------------------- Home surfaces
B({'id': 'display-options', 'name': 'Display options', 'kind': 'sheet', 'title_text': 'Display options',
   'sheet': {'top': 300, 'right': 'txt:Done', 'left': 'txt:Reset'},
   'blocks': [('eyebrow', 'Group by'), ('seg', ['Project', 'Status', 'Date'], 0),
              ('eyebrow', 'Sort by'), ('seg', ['Updated', 'Created', 'Title'], 0),
              ('group', [(('badge', 'neutral', 'cloud'), 'Cloud conversations', None, ('switch', True, 'do-cloud')),
                         (('badge', 'neutral', 'folder'), 'Archived', None, ('switch', False, 'do-arch'))])]})


def ctx_menu(plat):
    if plat == 'ios':
        rows = [('Pin', 'pin'), ('Rename', 'edit'), ('Mark as unread', 'dot'), ('Export summary', 'up'), ('Archive', 'folder')]
        items = ''.join(f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; justify-content: space-between; height: 46px; padding: 0 16px; border-bottom: 0.5px solid rgba(255,255,255,0.12); font-size: 16px; box-sizing: border-box">{n}{ic(g if g in S else "chev_r", 18, t["sec"]) if g not in ("pin", "dot") else (fi("bell", 16, t["sec"]) if g == "pin" else dot(t["sec"], 9))}</button>' for n, g in rows)
        items += f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; justify-content: space-between; height: 46px; padding: 0 16px; font-size: 16px; color: {tone(th, "coral", True)}; box-sizing: border-box">Delete{ic("close", 16, tone(th, "coral", True), 2.4)}</button>'
        return ios_backdrop('home') + '<div aria-hidden="true" style="position: absolute; inset: 0; backdrop-filter: blur(16px) saturate(140%); -webkit-backdrop-filter: blur(16px) saturate(140%); background: rgba(0,0,0,0.30)"></div>' + f'''
  <div style="position: absolute; left: 16px; right: 16px; top: 150px; border-radius: 24px; background: {t['card']}; border: 1px solid {t['hair2']}; padding: 16px; display: flex; flex-direction: column; gap: 10px; box-shadow: 0 16px 40px rgba(0,0,0,0.45); transform: scale(1.02)">
    <div style="display: flex; align-items: center; gap: 10px">{lead(('ring', 4/7, AM), 'ios')}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Add rate limiter to /transfers</span><span style="font-size: 13px; color: {t['sec']}">ledger-svc · needs approval · 3m</span></span></div>
    <p style="margin: 0; font-size: 14px; color: {t['body']}">Tests pass. Waiting for you to allow the load test (vegeta, 2000 rps).</p></div>
  <div role="menu" aria-label="Conversation actions" style="position: absolute; left: 16px; width: 250px; top: 330px; border-radius: 22px; overflow: hidden; {glass(th, True)}">{items}</div>'''
    return and_sheet({'title_text': 'Add rate limiter to /transfers', 'sheet': {'and_top': 360, 'right': None},
                      'blocks': [('group', [(('badge', 'neutral', 'bell'), 'Pin', None, None), (('icon', 'edit'), 'Rename', None, None), (('dot', 'blue'), 'Mark as unread', None, None),
                                            (('icon', 'up'), 'Export summary', None, None), (('badge', 'neutral', 'folder'), 'Archive', None, None), (('badge', 'coral', 'xmark'), '<span style="color: #F48A81">Delete</span>', None, None)])]})

B({'id': 'context-menu', 'name': 'Conversation menu', 'custom': ctx_menu})

B({'id': 'create-project', 'name': 'Create project', 'kind': 'sheet', 'title_text': 'New project',
   'sheet': {'top': 150, 'left': 'txt:Cancel', 'right': ''},
   'blocks': [('eyebrow', 'Runs on'), ('seg', ['MacBook Pro', 'Cloud'], 0),
              ('eyebrow', 'Source'),
              ('group', [(('badge', 'neutral', 'folder'), 'Folder on MacBook Pro', '~/code/ledger-svc', 'chev', True),
                         (('badge', 'neutral', 'pr'), 'Clone from GitHub', 'acme/ledger-svc', 'chev')]),
              ('field', 'Name', 'ledger-svc', False, True),
              ('group', [(('badge', 'neutral', 'pr'), 'New worktree', 'Keep changes off your checkout', ('switch', True, 'cp-wt'))])],
   'bottom': [('buttons', [('Create Project', 'mono')])]})


def crumbs(plat):
    parts = ['~', 'code', 'ledger-svc']
    out = []
    for i, p in enumerate(parts):
        last = i == len(parts) - 1
        out.append(f'<span style="height: 30px; padding: 0 12px; border-radius: {15 if plat == "ios" else 8}px; background: {t["cta_bg"] if last else t["well"]}; color: {t["cta_fg"] if last else t["ink"]}; display: flex; align-items: center; font-size: 13px; font-weight: 600; {MONO}">{p}</span>')
        if not last:
            out.append(ic('chev_r', 14, t['muted'], 2.2))
    return '<div style="display: flex; align-items: center; gap: 6px">' + ''.join(out) + '</div>'

B({'id': 'folder-picker', 'name': 'Remote folder picker', 'kind': 'sheet', 'title_text': 'Choose folder',
   'sheet': {'top': 120, 'left': 'back', 'right': 'close'},
   'blocks': [('html', crumbs),
              ('group', [(('badge', 'neutral', 'folder'), 'cmd', '2 folders', 'chev'), (('badge', 'neutral', 'folder'), 'internal', '6 folders', 'chev'),
                         (('badge', 'neutral', 'folder'), 'middleware', '4 files', 'chev'), (('badge', 'neutral', 'folder'), 'router', '3 files', 'chev'),
                         (('badge', 'neutral', 'folder'), 'config', '2 files', 'chev')]),
              ('group', [(None, 'Show hidden folders', None, ('switch', False, 'fp-hid'))])],
   'bottom': [('note', 'MacBook Pro · ~/code/ledger-svc'), ('buttons', [('Use this folder', 'mono')])]})

# ---------------------------------------------------------------- Automations
B({'id': 'automations', 'name': 'Automations', 'header': {'title': 'Automations', 'left': 'sidebar', 'actions': ['plus']},
   'blocks': [('chips', [('All', True), ('Scheduled', False), ('Paused', False)]),
              ('field', 'Create with Prompt', '<span style="color: #808288">Every weekday at 9, summarize…</span>'),
              ('eyebrow', 'Scheduled · 3', 'Running on MacBook Pro'),
              ('group', [(('badge', 'violet', 'clock'), 'Nightly dependency audit', 'Daily at 2:00 AM · next tonight', 'chev'),
                         (('badge', 'violet', 'clock'), 'Weekly flaky-test report', 'Mondays at 9:00 AM', 'chev'),
                         (('badge', 'violet', 'clock'), 'Standup summary', 'Weekdays at 9:30 AM · web-console', 'chev')]),
              ('eyebrow', 'Paused · 1'),
              ('group', [(('badge', 'neutral', 'clock'), 'Bundle size watch', 'Weekdays at 8:00 AM · web-console', ('btn', 'Resume', 'tonal'))])]})

def auto_actions(plat):
    sw = ios_switch(True, 'ad-on') if plat == 'ios' else m3_switch(th, True, 'ad-on')
    return f'<div style="display: flex; align-items: center; gap: 10px"><span style="display: flex; align-items: center; gap: 10px; flex: 1; font-size: 15px; font-weight: 600">{sw}Active</span>{btn("Run Now", "mono", plat, h=40, fs=14, icon="play")}</div>'


B({'id': 'automation-detail', 'name': 'Automation detail', 'header': {'title': 'Nightly dependency audit', 'actions': ['edit', 'more']}, 'gap': 12,
   'blocks': [('html', auto_actions),
              ('group', [(('badge', 'neutral', 'clock'), 'Daily at 2:00 AM', 'Schedule', 'chev'),
                         (('badge', 'neutral', 'sparkle'), 'Gemini 4 Neon · This computer', 'Agent', 'chev')]),
              ('note', 'Next run tonight around 2:00 AM GMT+8'),
              ('eyebrow', 'Instructions', 'Edit'),
              ('card', [('para', 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest.', 15)]),
              ('eyebrow', 'Runs · 9', 'All runs'),
              ('group', [(('glyph', 'check', EM), 'Yesterday · 2:00 AM', 'Bumped 2 patch versions · PR #491', 'chev'),
                         (('glyph', 'check', EM), 'Mon · 2:00 AM', 'No outdated modules', 'chev'),
                         (('glyph', 'close', tone(th, 'coral', True)), 'Sun · 2:00 AM', 'Google sign-in expired', 'chev')])]})


def sched_card(plat):
    pill = lambda txt: f'<span style="height: 36px; padding: 0 12px; border-radius: {18 if plat == "ios" else 8}px; background: {"rgba(255,255,255,0.08)" if plat == "ios" else "#2E3033"}; display: flex; align-items: center; gap: 6px; font-size: 15px; font-weight: 600">{txt}{ic("chev_d", 14, t["sec"], 2.4)}</span>'
    bg = SHEET_CARD if plat == 'ios' else A_HI
    return f'''<div style="border-radius: {22 if plat == 'ios' else 16}px; background: {bg}; {"border: 1px solid rgba(255,255,255,0.08);" if plat == 'ios' else ''} padding: 14px 16px; display: flex; flex-direction: column; gap: 12px">
      <span style="display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600">{ic('clock', 18, sw=2)}Scheduled</span>
      <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">{pill('Every day')}<span style="color: {t['sec']}">at</span>{pill('2:00 AM')}<span style="font-size: 13px; color: {t['sec']}">GMT+8</span></div></div>'''


B({'id': 'automation-edit', 'name': 'Edit automation', 'kind': 'sheet', 'title_text': 'Edit Automation',
   'sheet': {'top': 64, 'left': 'txt:Cancel', 'right': 'txt:Save', 'and_top': 48},
   'blocks': [('field', 'Name', 'Nightly dependency audit'),
              ('group', [(('badge', 'emerald', 'laptop'), 'This computer', None, ('textchev', 'MacBook Pro')),
                         (('badge', 'neutral', 'sparkle'), 'Model', None, ('textchev', 'Gemini 4 Neon (High)')),
                         (('badge', 'neutral', 'folder'), 'Project', None, ('textchev', 'ledger-svc'))]),
              ('note', 'Uses your local files and tools. Schedules only.'),
              ('eyebrow', 'Trigger'), ('html', sched_card),
              ('field', 'Instructions', 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only.', True, True),
              ('note', 'Each run opens a new conversation.')]})

# ---------------------------------------------------------------- Settings (direction 3 · liquid-glass capsules)
SET_EN = {'title': 'Settings', 'scan': 'Scan QR', 'g1': 'Connection', 'host': 'Hosts & Connection', 'g2': 'General', 'app': 'Appearance', 'appv': 'System', 'lang': 'Language', 'langv': 'English',
          'g3': 'Agent & alerts', 'perm': 'Permissions', 'notif': 'Notifications & live progress', 'on': 'On', 'mid': 'Mid-turn messages', 'midv': 'Queue',
          'g4': 'Help & about', 'lan': 'Online', 'legal': 'Independent client for Antigravity · not affiliated with Google', 'help': 'Help & support', 'fb': 'Feedback', 'priv': 'Privacy', 'about': 'About PocketIon'}
SET_ZH = {'title': '设置', 'scan': '扫码配对', 'g1': '连接与主机', 'host': '主机与连接', 'g2': '通用', 'app': '外观', 'appv': '跟随系统', 'lang': '语言', 'langv': '简体中文',
          'g3': '代理与提醒', 'perm': '权限策略', 'notif': '通知与实时进度', 'on': '已开启', 'mid': '运行中消息', 'midv': '排队等待',
          'g4': '帮助与关于', 'lan': '在线', 'legal': 'Antigravity 的独立第三方客户端 · 与 Google 无关联', 'help': '帮助与支持', 'fb': '问题反馈', 'priv': '隐私政策', 'about': '关于 PocketIon'}


def host_val(plat):
    return f'<span style="display: flex; align-items: center; gap: 6px; font-size: 14px; color: {t["sec"]}; white-space: nowrap">{dot(EM, 8)}MacBook Pro{trail("chev", plat)}</span>'


def settings_spec(L, sid, name):
    return {'id': sid, 'name': name, 'header': {'title': L['title'], 'left': 'back', 'inline': True, 'large': False, 'actions': [f"pill:qr:{L['scan']}"]}, 'gap': 10,
            'blocks': [('eyebrow', L['g1']),
                       ('group', [(('badge', 'emerald', 'laptop'), L['host'], f"<span style='display: inline-flex; align-items: center; gap: 6px'>{dot(EM, 7)}MacBook Pro · {L['lan']}</span>", 'chev')]),
                       ('eyebrow', L['g2']),
                       ('group', [(('badge', 'violet', 'contrast'), L['app'], None, ('textchev', L['appv'])), (('badge', 'cyan', 'globe'), L['lang'], None, ('textchev', L['langv']))]),
                       ('eyebrow', L['g3']),
                       ('group', [(('badge', 'blue', 'shield_check'), L['perm'], None, ('textchev', 'Auto')), (('badge', 'coral', 'bell'), L['notif'], None, ('textchev', L['on'])),
                                  (('badge', 'blue', 'history_f'), L['mid'], None, ('textchev', L['midv']))]),
                       ('eyebrow', L['g4']),
                       ('group', [(('badge', 'cyan', 'help'), L['help'], None, 'ext'), (('badge', 'amber', 'feedback'), L['fb'], None, 'ext'),
                                  (('badge', 'emerald', 'hand'), L['priv'], None, 'ext'), (('badge', 'neutral', 'brand'), L['about'], None, ('textchev', 'v0.1.0'))]),
                       ('html', lambda p, L=L: f'<p style="margin: 4px 0 0; text-align: center; font-size: 12px; line-height: 1.45; color: {t["muted"]}">{L["legal"]}</p>')]}

B(settings_spec(SET_ZH, 'settings-zh', 'Settings · 简体中文'))
B(settings_spec(SET_EN, 'settings', 'Settings'))

import v2_dsl as _D
def _with_theme(name, fn):
    g = _D.__dict__
    old = (g['th'], g['t'], g['SHEET_CARD'])
    g['th'], g['t'] = name, T[name]
    g['SHEET_CARD'] = '#FFFFFF' if name == 'light' else '#232427'
    try:
        return fn()
    finally:
        g['th'], g['t'], g['SHEET_CARD'] = old
_spec = settings_spec(SET_ZH, 'settings-zh-light', 'Settings · 简体中文 · 瓷白')
_spec['plats'] = ('ios',)
_orig_page = _D.page
_D.page = lambda name, title, body, w, h, theme='dark', **kw: _orig_page(name, title, body, w, h, 'light', **kw)
_with_theme('light', lambda: B(_spec))
_D.page = _orig_page

B({'id': 'settings-host', 'name': 'Hosts & Connection', 'header': {'title': 'Hosts & Connection', 'large': False}, 'gap': 12,
   'blocks': [('eyebrow', 'Hosts', 'Pull to refresh'),
              ('group', [(('badge', 'emerald', 'laptop'), 'MacBook Pro', 'This Computer · Connected', 'check', True),
                         (('badge', 'blue', 'cloud'), 'Antigravity Cloud', 'Remote · Online', None),
                         (('badge', 'neutral', 'laptop'), 'studio-pc', 'Paired Mac/PC offline · Connect to sync', ('tone', 'Offline', 'neutral'))]),
              ('group', [(('badge', 'neutral', 'qr'), 'Scan New QR', 'Pair another Mac or PC', 'chev'),
                         (('badge', 'neutral', 'info'), 'Connection Diagnostics', 'No recent connection events', 'chev')]),
              ('buttons', [('Sign Out & Disconnect', 'danger')])]})

B({'id': 'settings-appearance', 'name': 'Appearance', 'header': {'title': 'Appearance', 'large': False},
   'blocks': [('html', lambda plat: '<div style="display: flex; gap: 10px">' + ''.join(f'<div style="flex: 1; display: flex; flex-direction: column; align-items: center; gap: 8px"><span style="width: 100%; height: 150px; border-radius: 18px; border: 2px solid {t["ink"] if sel else t["hair"]}; background: {bg}; box-sizing: border-box; padding: 12px 10px; display: flex; flex-direction: column; gap: 6px"><span style="height: 10px; width: 60%; border-radius: 5px; background: {fg}"></span><span style="height: 30px; border-radius: 9px; background: {cd}"></span><span style="height: 30px; border-radius: 9px; background: {cd}"></span><span style="margin-top: auto; height: 22px; border-radius: 11px; background: {cd}"></span></span><span style="font-size: 14px; font-weight: 600">{n}</span>{ic("check", 18, t["ink"], 2.6) if sel else f"<span style=\"height: 18px\"></span>"}</div>' for n, bg, fg, cd, sel in [('System', 'linear-gradient(90deg, #F4F5F7 50%, #08090A 50%)', '#8B8D93', 'rgba(128,130,136,0.35)', True), ('Light', '#F4F5F7', '#0C0D10', '#FFFFFF', False), ('Dark', '#08090A', '#F4F5F6', '#18191B', False)]) + '</div>'),
              ('note', 'Follow iOS or lock Dark / Light mode. Obsidian (dark) and Ion Porcelain (light) share the same accent slots.'),
              ('eyebrow', 'Chat'),
              ('group', [(None, 'Text size', None, ('textchev', 'Default')), (None, 'Show thinking', 'Collapsed by default', ('switch', True, 'ap-think')), (None, 'Reduce motion', 'Follows system', ('switch', False, 'ap-rm'))])]})

B({'id': 'settings-notifications', 'name': 'Notifications & live progress', 'header': {'title': 'Notifications', 'large': False},
   'blocks': [('group', [(('badge', 'coral', 'bell'), 'Approvals & results', 'Needs you, finished, or failed', ('switch', True, 'nt-a')),
                         (('badge', 'neutral', 'bell'), 'Quiet on manual stop', 'Skip alert when you stop a run yourself', ('switch', True, 'nt-q'))]),
              ('eyebrow', 'Live progress'),
              ('group', [(('badge', 'neutral', 'brand'), 'Live Activities', 'Lock Screen & Dynamic Island', ('switch', True, 'nt-la')),
                         (('badge', 'neutral', 'brand'), 'Show commands', 'Dynamic Island only, never Lock Screen', ('switch', False, 'nt-cmd'))]),
              ('eyebrow', 'Mid-turn messages'), ('seg', ['Queue', 'Steer now'], 0),
              ('note', 'Default when you send while the agent is running. Long-press Send to pick the other one for a single message.')]})

def about_hero(plat):
    return f'<div style="display: flex; flex-direction: column; align-items: center; gap: 10px; padding: 8px 0 6px">{app_icon(th, 72)}<span style="font-size: 22px; font-weight: 700">PocketIon</span><span style="font-size: 14px; color: {t["sec"]}">Version 0.1.0 (42) · iOS 26 / Android 16</span></div>'

B({'id': 'about', 'name': 'About', 'header': {'title': 'About', 'large': False},
   'blocks': [('html', about_hero),
              ('group', [(('badge', 'neutral', 'doc'), 'Acknowledgements', 'Open-source licenses (Material Icon Theme · MIT, …)', 'chev'),
                         (('badge', 'neutral', 'lock'), 'Privacy policy', None, 'chev'), (('badge', 'neutral', 'pr'), 'Source on GitHub', 'venciallee/PocketIon', 'chev'),
                         (('badge', 'neutral', 'bell'), 'Send feedback', None, 'chev')]),
              ('note', '<span style="display: block; text-align: center">Independent third-party client for Antigravity. Not affiliated with or endorsed by Google LLC.</span>')]})


def token_bar(plat):
    return f'''<div style="border-radius: {18 if plat == "ios" else 20}px; background: {t['card'] if plat == 'ios' else A_CONT}; {f"border: 1px solid {t[chr(104)+chr(97)+chr(105)+chr(114)]};" if plat == "ios" else ""} padding: 12px 16px; display: flex; flex-direction: column; gap: 8px">
      <div style="display: flex; justify-content: space-between; font-size: 14px"><span>Loaded every turn</span><span style="color: {t['sec']}">6.2k tokens</span></div>
      <div role="img" aria-label="Rules 3.1k, skills 1.4k, plugins 1.7k tokens" style="height: 6px; border-radius: 3px; overflow: hidden; display: flex; gap: 2px"><span style="flex: 31; background: {tone(th, 'violet')}"></span><span style="flex: 14; background: {tone(th, 'cyan')}"></span><span style="flex: 17; background: {tone(th, 'blue')}"></span><span style="flex: 38; background: {t['track']}"></span></div>
      <div style="display: flex; gap: 14px; font-size: 12px; color: {t['sec']}"><span><span style="color: {tone(th, 'violet')}">●</span> Rules</span><span><span style="color: {tone(th, 'cyan')}">●</span> Skills</span><span><span style="color: {tone(th, 'blue')}">●</span> Plugins</span></div></div>'''

B({'id': 'rules-skills', 'name': 'Rules & skills', 'header': {'title': 'Rules & skills', 'sub': 'ledger-svc · view and switch only'},
   'blocks': [('html', token_bar), ('seg', ['Skills 5', 'Rules 4', 'Plugins 2', 'Agents 1'], 0),
              ('group', [(('badge', 'cyan', 'sparkle'), 'go-testing', 'Table-driven tests with -race', ('pill', 'Global')),
                         (('badge', 'cyan', 'sparkle'), 'pr-summary', 'Write PR descriptions from the diff', ('pill', 'Global')),
                         (('badge', 'cyan', 'sparkle'), 'api-review', '.agents/skills', None),
                         (('badge', 'cyan', 'puzzle'), 'firebase:deploy', 'From plugin Firebase', ('pill', 'Plugin'))]),
              ('eyebrow', 'Plugins in this project'),
              ('group', [(('badge', 'cyan', 'puzzle'), 'Firebase', '2 skills · 1 MCP server', ('switch', True, 'rs-fb')),
                         (('badge', 'coral', 'puzzle'), 'Metrics', 'MCP needs an API key — set up on desktop', ('switch', False, 'rs-dd'))]),
              ('note', 'Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for Face ID / fingerprint first.')]})

print('A', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_a.txt'), 'w').write('\n'.join(OUT_NAMES))
