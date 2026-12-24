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
small_pill = lambda txt: f'<span style="height: 24px; padding: 0 9px; border-radius: 12px; background: {t["well"]}; color: {t["ink"]}; font-size: 12px; font-weight: 600; display: inline-flex; align-items: center">{txt}</span>'

B({'id': 'display-options', 'name': 'Display options', 'kind': 'sheet', 'title_text': 'Display options', 'plats': ('ios',),
   'sheet': {'top': 216, 'right': 'txt:Done', 'left': 'txt:Reset'},
   'blocks': [('eyebrow', 'Group by'), ('seg', ['Project', 'Host', 'None'], 0),
              ('eyebrow', 'Sort by', small_pill('↓ Newest')), ('seg', ['Updated', 'Created', 'Title'], 0),
              ('eyebrow', 'Options'),
              ('group', [(('badge', 'neutral', 'pushpin'), 'Auto pin', 'Pin when you send a message', ('switch', True, 'do-pin')),
                         (('badge', 'neutral', 'archive'), 'Archived only', 'Show archived conversations', ('switch', False, 'do-arch')),
                         (('ln', 'list'), 'Sort projects', None, ('textchev', 'Custom Order')),
                         (('ln', 'filter'), 'Filter', None, ('textchev', 'All'))]),
              ('group', [(('badge', 'emerald', 'check'), 'Mark all as read', None, ('text', '3 unread'))])]})


def read_line(plat):
    return f'<div style="display: flex; align-items: center; padding: 0 4px 0 16px"><span style="flex: 1; font-size: 14px; color: {t["sec"]}">3 unread</span>{btn("Mark all as read", "tonal", plat, h=40, fs=14)}</div>'


B({'id': 'display-options', 'name': 'Display options', 'kind': 'sheet', 'title_text': 'Display options', 'plats': ('and',),
   'sheet': {'and_top': 436, 'right': 'txt:Done'},
   'blocks': [('eyebrow', 'Group by'), ('seg', ['Project', 'Host', 'None'], 0),
              ('eyebrow', 'Sort by'), ('seg', ['Updated', 'Created', 'Title'], 0),
              ('group', [(None, 'Auto pin', 'Pin a conversation when you message it', ('switch', True, 'do-pin')),
                         (None, 'Show archived', None, ('switch', False, 'do-arch'))]),
              ('html', read_line)]})


# One list of actions with their glyphs: v2_menus. iOS lifts the row and opens the menu under it; the Android sheet
# below holds the longer list with Copy (name, ID, project).
CTX_IOS = [[('stop_o', 'Stop')], [('pushpin', 'Pin'), ('unread', 'Mark as unread')], [('edit', 'Rename')], [('copy', 'Copy ID')],
           [('archive', 'Archive'), ('trash', 'Delete')]]


def ctx_menu(plat):
    red = tone(th, 'coral', True)
    if plat == 'ios':
        item = lambda g, n: (f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 14px; height: 46px; padding: 0 18px; font-size: 16px; box-sizing: border-box; color: {red if g == "trash" else t["ink"]}">'
                             f'{ic(g, 20, red if g == "trash" else t["ink"], 1.8)}{n}</button>')
        items = '<div style="height: 1px; background: rgba(255,255,255,0.12); margin: 4px 18px"></div>'.join(''.join(item(*x) for x in g) for g in CTX_IOS)
        return ios_backdrop('home') + '<div aria-hidden="true" style="position: absolute; inset: 0; backdrop-filter: blur(16px) saturate(140%); -webkit-backdrop-filter: blur(16px) saturate(140%); background: rgba(0,0,0,0.30)"></div>' + f'''
  <div style="position: absolute; left: 16px; right: 16px; top: 150px; border-radius: 24px; background: {t['card']}; border: 1px solid {t['hair2']}; padding: 16px; display: flex; flex-direction: column; gap: 10px; box-shadow: 0 16px 40px rgba(0,0,0,0.45); transform: scale(1.02)">
    <div style="display: flex; align-items: center; gap: 10px">{lead(('ring', 4/7, AM), 'ios')}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Add rate limiter to /transfers</span><span style="font-size: 13px; color: {t['sec']}">ledger-svc · needs approval · 3m</span></span></div>
    <p style="margin: 0; font-size: 14px; color: {t['body']}">Tests pass. Waiting for you to allow the load test (vegeta, 2000 rps).</p></div>
  <div role="menu" aria-label="Conversation actions" style="position: absolute; left: 16px; width: 250px; top: 312px; border-radius: 22px; padding: 6px 0; box-sizing: border-box; overflow: hidden; {glass(th, True)}">{items}</div>'''
    return and_sheet({'title_text': 'Fix flaky TestSettlementBatch', 'sheet': {'and_top': 340, 'right': None},
                      'blocks': [('group', [(('ln', 'pushpin'), 'Pin This Conversation', None, None), (('ln', 'pushpin'), 'Pin Project', None, None), (('ln', 'edit'), 'Rename', None, None),
                                            (('dot', 'blue'), 'Mark as read', None, None), (('ln', 'copy'), 'Copy', None, ('html', ic('chev_d', 20, t['sec'], 2.2))),
                                            (('ln', 'stop_o', 'amber'), 'Stop', None, None), (('ln', 'archive'), 'Archive', None, None),
                                            (('ln', 'trash', 'coral'), f'<span style="color: {red}">Delete</span>', None, None)])]})

B({'id': 'context-menu', 'name': 'Conversation menu', 'custom': ctx_menu})

B({'id': 'create-project', 'name': 'Create project', 'kind': 'sheet', 'title_text': 'New project', 'plats': ('ios',),
   'sheet': {'top': 150, 'left': 'txt:Cancel', 'right': ''},
   'blocks': [('eyebrow', 'Runs on'), ('seg', ['MacBook Pro', 'Cloud'], 0),
              ('eyebrow', 'Source'),
              ('group', [(('badge', 'neutral', 'folder'), 'ledger-svc', f'<span style="{MONO}; font-size: 12.5px">~/code/ledger-svc</span>', 'chev'),
                         (None, f'<span style="{MONO}; font-size: 14px; font-weight: 400">~/code/ledger-svc</span>', None, ('html', fi('xmark', 17, t['muted'])))]),
              ('field', 'Name', 'ledger-svc', False, True)],
   'bottom': [('buttons', [('Create Project', 'mono')])]})
B({'id': 'create-project', 'name': 'Create project', 'kind': 'sheet', 'title_text': 'New project', 'plats': ('and',),
   'sheet': {'and_top': 356, 'right': 'close'},
   'blocks': [('eyebrow', 'Runs on'), ('seg', ['MacBook Pro', 'Cloud'], 0),
              ('eyebrow', 'Source'),
              ('group', [(('badge', 'neutral', 'folder'), 'Folder on MacBook Pro', 'Browse directories', 'chev')]),
              ('spacer', 0), ('field', 'Folder path (optional)', f'<span style="color: {t["muted"]}">/path/to/folder on MacBook Pro</span>'),
              ('spacer', 0), ('field', 'Name', 'ledger-svc', False, True)],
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
auto_chips = lambda on: [('All', True), ('Scheduled', False), (on, False), ('Paused', False)]


def prompt_field(plat):
    """Describe it in one line and tap Create."""
    ph = f'<span style="flex: 1; min-width: 0; color: {t["muted"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; font-size: 16px">Every weekday at 9, summarize…</span>'
    if plat == 'ios':
        return (f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; padding: 10px 14px; display: flex; flex-direction: column; gap: 4px"><span style="font-size: 12.5px; color: {t["sec"]}">Create with Prompt</span>'
                f'<span style="display: flex; align-items: center; gap: 8px">{ph}{btn("Create", "mono", plat, h=34, fs=13)}</span></div>')
    return (f'<div style="display: flex; align-items: center; gap: 8px; margin-top: 4px"><span style="flex: 1; min-width: 0">{field("Create with Prompt", ph, plat)}</span>{btn("Create", "mono", plat, h=40, fs=14)}</div>')


def run_trail(sw, sid, play=True):
    """Android row: run now, more, on / off. iOS keeps a chevron: the same actions are in the long-press menu."""
    b = lambda g, n, on=True: f'<button aria-label="{n}" style="width: 36px; height: 48px; display: flex; align-items: center; justify-content: center; color: {t["sec"]};{"" if on else " opacity: 0.4"}">{ic("play_o", 20) if g == "play" else ic(g, 20)}</button>'
    return ('html', f'<span style="display: flex; align-items: center; margin: 0 -4px 0 -12px">{b("play", "Run now", sw) if play else ""}{b("more_v", "More")}<span style="margin-left: 4px">{m3_switch(th, sw, sid)}</span></span>')


B({'id': 'automations', 'name': 'Automations', 'header': {'title': 'Automations', 'left': 'sidebar', 'actions': ['plus']}, 'plats': ('ios',),
   'blocks': [('chips', auto_chips('Always On')), ('html', prompt_field),
              ('eyebrow', 'Scheduled · 2', 'Running on MacBook Pro'),
              ('group', [(('badge', 'violet', 'clock'), 'Nightly dependency audit', 'Daily at 2:00 AM · ledger-svc', 'chev'),
                         (('badge', 'violet', 'clock'), 'Weekly flaky-test report', 'Mondays at 9:00 AM · ledger-svc', 'chev')]),
              ('eyebrow', 'Always on · 1'),
              ('group', [(('badge', 'emerald', 'bolt'), 'Triage new pull requests', 'On PR opened · web-console', 'chev')]),
              ('eyebrow', 'Paused · 1'),
              ('group', [(('badge', 'neutral', 'clock'), 'Bundle size watch', 'Weekdays at 8:00 AM · web-console', ('btn', 'Resume', 'tonal'))])]})
B({'id': 'automations', 'name': 'Automations', 'header': {'title': 'Automations', 'left': 'sidebar', 'actions': ['plus']}, 'plats': ('and',),
   'blocks': [('chips', auto_chips('Always on')), ('html', prompt_field),
              ('eyebrow', 'Scheduled · 2', 'All hosts · 1 online'),
              ('group', [(('badge', 'violet', 'clock'), 'Nightly dependency audit', 'Daily at 2:00 AM · ledger-svc', run_trail(True, 'au-1')),
                         (('badge', 'violet', 'clock'), 'Weekly flaky-test report', f'<span style="color: {tone(th, "amber", True)}">Mondays at 9:00 AM · ledger-svc</span>', run_trail(True, 'au-2'))]),
              ('eyebrow', 'Always on · 1'),
              ('group', [(('badge', 'emerald', 'clock'), 'Triage new pull requests', 'On PR opened · web-console', run_trail(True, 'au-3', play=False))]),
              ('eyebrow', 'Paused · 1'),
              ('group', [(('badge', 'neutral', 'clock'), f'<span style="color: {t["sec"]}">Bundle size watch</span>', 'Weekdays at 8:00 AM · web-console', run_trail(False, 'au-4'))])]})

def auto_actions(plat):
    sw = ios_switch(True, 'ad-on') if plat == 'ios' else m3_switch(th, True, 'ad-on')
    return f'<div style="display: flex; align-items: center; gap: 10px"><span style="display: flex; align-items: center; gap: 10px; flex: 1; font-size: 15px; font-weight: 600">{sw}Active</span>{btn("Run Now", "mono", plat, h=40, fs=14, icon="play")}</div>'


AUTO_TEXT = 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest.'
blue_txt = lambda s: f'<span style="font-size: 14px; font-weight: 500; color: {tone(th, "blue", True)}">{s}</span>'

B({'id': 'automation-detail', 'name': 'Automation detail', 'header': {'title': 'Nightly dependency audit', 'actions': ['edit', 'more']}, 'gap': 12, 'plats': ('ios',),
   'blocks': [('html', auto_actions),
              ('group', [(('badge', 'neutral', 'clock'), 'Daily at 2:00 AM', 'Schedule', 'chev'),
                         (('badge', 'neutral', 'sparkle'), 'Gemini 4 Neon · ledger-svc', 'Agent', 'chev')]),
              ('note', 'Next run tonight, 2:00 AM GMT+8'),
              ('eyebrow', 'Instructions', 'Edit'),
              ('card', [('para', AUTO_TEXT, 15)]),
              ('eyebrow', 'Runs · 9', 'All runs'),
              ('group', [(('tint', 'emerald', 'check'), 'Yesterday · 2:00 AM', 'Bumped 2 patch versions · PR #491', 'chev'),
                         (('dot', 'amber'), 'Mon · 2:00 AM', 'PR for golang.org/x/net waiting', 'chev'),
                         (('tint', 'coral', 'close'), 'Sun · 2:00 AM', 'Google sign-in expired', ('btn', 'Retry', 'tonal'))])]})
B({'id': 'automation-detail', 'name': 'Automation detail', 'header': {'title': '<span style="font-size: 28px; white-space: nowrap">Nightly dependency audit</span>', 'actions': ['edit', 'more']}, 'gap': 12, 'plats': ('and',),
   'blocks': [('html', auto_actions),
              ('group', [(('badge', 'neutral', 'clock'), 'Every day · 2:00 AM', 'Schedule', 'chev'),
                         (('badge', 'neutral', 'sparkle'), 'Gemini 4 Neon · MacBook Pro', 'Agent · ledger-svc', 'chev')]),
              ('note', '<span style="padding: 0 12px">Next run · Tonight, 2:00 AM (GMT+8:00)</span>'),
              ('eyebrow', 'Instructions', blue_txt('Edit')),
              ('card', [('para', AUTO_TEXT, 15)]),
              ('eyebrow', 'Runs · 3'),
              ('group', [(('tint', 'emerald', 'check'), 'Succeeded · 22h ago', 'No vulnerable modules · 2 patch bumps', 'chev'),
                         (('tint', 'amber', 'dot'), 'Needs review · 2d ago', 'PR for golang.org/x/net waiting', 'chev'),
                         (('tint', 'coral', 'close'), 'Failed · 3d ago', 'Google sign-in expired', ('btn', 'Retry', 'tonal'))])]})


def sched_card(plat):
    pill = lambda txt: f'<span style="height: 36px; padding: 0 12px; border-radius: {18 if plat == "ios" else 8}px; background: {"rgba(255,255,255,0.08)" if plat == "ios" else "#2E3033"}; display: flex; align-items: center; gap: 6px; font-size: 15px; font-weight: 600">{txt}{ic("chev_d", 14, t["sec"], 2.4)}</span>'
    bg = SHEET_CARD if plat == 'ios' else A_HI
    tz = f'<span style="font-size: 13px; color: {t["sec"]}">{"GMT+8" if plat == "ios" else "GMT+8:00"}</span>'
    return f'''<div style="border-radius: {22 if plat == 'ios' else 16}px; background: {bg}; {"border: 1px solid rgba(255,255,255,0.08);" if plat == 'ios' else ''} padding: 14px 16px; display: flex; flex-direction: column; gap: 12px">
      <span style="display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600">{ic('clock', 18, sw=2)}<span style="flex: 1">Scheduled</span>{tz if plat == 'and' else ''}</span>
      <div style="display: flex; align-items: center; gap: 8px; flex-wrap: wrap">{pill('Every day')}<span style="color: {t['sec']}">at</span>{pill('2:00 AM')}{tz if plat == 'ios' else ''}</div></div>'''


def del_auto(plat):
    return f'<div style="display: flex; justify-content: center">{btn("Delete Automation" if plat == "ios" else "Delete automation", "danger" if plat == "ios" else "text", plat, h=44 if plat == "ios" else 40, fs=15).replace("color: " + t["ink"] + ";", "color: " + tone(th, "coral", True) + ";")}</div>'


B({'id': 'automation-edit', 'name': 'Edit automation', 'kind': 'sheet', 'title_text': 'Edit Automation', 'plats': ('ios',),
   'sheet': {'top': 64, 'left': 'txt:Cancel', 'right': 'txt:Save'},
   'blocks': [('field', 'Name', 'Nightly dependency audit'),
              ('group', [(('badge', 'emerald', 'laptop'), 'This computer', None, ('text', 'MacBook Pro')),
                         (('badge', 'neutral', 'sparkle'), 'Model', None, ('textchev', 'Gemini 4 Neon (Default)')),
                         (('badge', 'neutral', 'folder'), 'Project', None, ('textchev', 'ledger-svc'))]),
              ('note', 'Uses your local files and tools. Schedules only.'),
              ('eyebrow', 'Trigger'), ('html', sched_card),
              ('field', 'Instructions', AUTO_TEXT, True, True),
              ('note', 'Each run opens a new conversation.'), ('html', del_auto)]})
B({'id': 'automation-edit', 'name': 'Edit automation', 'kind': 'sheet', 'title_text': 'Edit Automation', 'plats': ('and',),
   'sheet': {'and_top': 48, 'and_right': f'<button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500; color: {tone(th, "blue", True)}">Save</button>' + and_x()},
   'blocks': [('spacer', 0), ('field', 'Name', 'Nightly dependency audit'),
              ('group', [(('badge', 'emerald', 'laptop'), 'This computer', None, ('text', 'MacBook Pro')),
                         (('badge', 'neutral', 'sparkle'), 'Model', None, ('textchev', 'Gemini 4 Neon (Default)')),
                         (('badge', 'neutral', 'folder'), 'Project', None, ('textchev', 'ledger-svc'))]),
              ('note', 'Uses your local files and tools on MacBook Pro. Schedules only.'),
              ('eyebrow', 'Trigger'), ('html', sched_card), ('spacer', 0),
              ('field', 'Instructions', AUTO_TEXT, True, True),
              ('note', 'Each run opens a new conversation. Unattended runs deny approval gates automatically and mark the run as Needs review.'), ('html', del_auto)]})

# ---------------------------------------------------------------- Settings (direction 3 · liquid-glass capsules)
import v2_dsl as _D

# Three sections like v2_settings3 (Preferences, Agent, System), then Help & about.
SET_EN = {'title': 'Settings', 'scan': 'Scan QR', 'g1': 'Preferences', 'app': 'Appearance', 'appv': 'System', 'lang': 'Language', 'langv': 'English', 'notif': 'Notifications & live progress', 'on': 'On',
          'g2': 'Agent', 'perm': 'Permissions', 'permv': 'Auto', 'mid': 'Mid-turn messages', 'midv': 'Queue',
          'g3': 'System', 'host': 'Hosts & Connection', 'online': 'Online', 'ver': 'Versions', 'verv': 'Antigravity 2.36.2 · recommended 2.42.0', 'upd': 'Update PC',
          'g4': 'Help & about', 'fb': 'Feedback', 'rate': 'Rate PocketIon', 'about': 'About PocketIon', 'legal': 'Independent client for Antigravity · not affiliated with Google'}
SET_ZH = {'title': '设置', 'scan': '扫码配对', 'g1': '偏好设置', 'app': '外观', 'appv': '跟随系统', 'lang': '语言', 'langv': '简体中文', 'notif': '通知与实时进度', 'on': '已开启',
          'g2': '代理', 'perm': '权限策略', 'permv': 'Auto', 'mid': '运行中消息', 'midv': '排队等待',
          'g3': '系统', 'host': '主机与连接', 'online': '在线', 'ver': '版本兼容', 'verv': 'Antigravity 2.36.2 · 建议 2.42.0', 'upd': '升级电脑端',
          'g4': '帮助与关于', 'fb': '问题反馈', 'rate': '去评分', 'about': '关于 PocketIon', 'legal': 'Antigravity 的独立第三方客户端 · 与 Google 无关联'}


def settings_spec(L, sid, name):
    # colours and glyph sizes are read when a board is drawn: the light board shares this spec
    upd = lambda: ('html', f'<span style="display: flex; align-items: center; gap: 4px; font-size: 13.5px; font-weight: 600; color: {tone(_D.th, "amber", True)}; white-space: nowrap">{L["upd"]}{ic("chev_r", 16, _D.t["muted"], 2.2)}</span>')
    return {'id': sid, 'name': name, 'header': {'title': L['title'], 'left': 'back', 'inline': True, 'large': False, 'actions': [f"pill:qr:{L['scan']}"]}, 'gap': 10,
            'blocks': [('eyebrow', L['g1']),
                       ('group', [(('badge', 'violet', 'contrast'), L['app'], None, ('textchev', L['appv'])), (('badge', 'cyan', 'globe'), L['lang'], None, ('textchev', L['langv'])),
                                  (('badge', 'coral', 'bell'), L['notif'], None, ('textchev', L['on']))]),
                       ('eyebrow', L['g2']),
                       ('group', [(('badge', 'blue', 'shield_check'), L['perm'], None, ('textchev', L['permv'])), (('badge', 'blue', 'history_f'), L['mid'], None, ('textchev', L['midv']))]),
                       ('eyebrow', L['g3']),
                       ('group', [(('badge', 'emerald', 'laptop'), L['host'], f"<span style='display: inline-flex; align-items: center; gap: 6px'>{dot(EM, 7)}MacBook Pro · {L['online']}</span>", 'chev'),
                                  (('badge', 'neutral', 'info'), L['ver'], L['verv'], upd())]),
                       ('eyebrow', L['g4']),
                       ('group', [(('badge', 'cyan', 'feedback'), L['fb'], None, ('textchev', '/feedback')), (('badge', 'amber', 'star'), L['rate'], None, 'chev'),
                                  (('badge', 'neutral', 'brand'), L['about'], None, ('textchev', 'v0.1.0'))]),
                       ('html', lambda p, L=L: f'<p style="margin: 4px 0 0; text-align: center; font-size: 12px; line-height: 1.45; color: {t["muted"]}">{L["legal"]}</p>')]}

B(settings_spec(SET_ZH, 'settings-zh', 'Settings · 简体中文'))
B(settings_spec(SET_EN, 'settings', 'Settings'))

def _with_theme(name, fn):
    g = _D.__dict__
    old = (g['th'], g['t'], g['SHEET_CARD'])
    g['th'], g['t'] = name, T[name]
    g['SHEET_CARD'] = '#FFFFFF' if name == 'light' else '#232427'
    try:
        return fn()
    finally:
        g['th'], g['t'], g['SHEET_CARD'] = old
_spec = _with_theme('light', lambda: settings_spec(SET_ZH, 'settings-zh-light', 'Settings · 简体中文 · 瓷白'))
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

RULES_NOTE = {'ios': 'Turning a plugin off is instant. Turning one on gives the agent new tools, so it asks for confirmation first.',
              'and': 'Turning a plugin off is instant. Turning one on grants the agent its tools. Marketplace installs, editing rules / SKILL.md and API keys stay in Antigravity Desktop.'}

B({'id': 'rules-skills', 'name': 'Rules & skills', 'header': {'title': 'Rules & skills', 'sub': 'ledger-svc · view and switch only'},
   'blocks': [('html', token_bar), ('seg', ['Skills 4', 'Rules 4', 'Plugins 2', 'Agents 1'], 0),
              ('group', [(('badge', 'cyan', 'sparkle'), 'go-testing', 'Table-driven tests with -race', ('pill', 'Global')),
                         (('badge', 'cyan', 'sparkle'), 'pr-summary', 'Write PR descriptions from the diff', ('pill', 'Global')),
                         (('badge', 'cyan', 'sparkle'), 'api-review', 'Check handlers against API rules · .agents/skills', None),
                         (('badge', 'cyan', 'sparkle'), 'add-endpoint', 'Scaffold handler + test + route · .agents/skills', None)]),
              ('eyebrow', 'Plugins in this project'),
              ('group', [(('badge', 'cyan', 'puzzle'), 'Firebase', '2 skills · 1 MCP server', ('switch', True, 'rs-fb')),
                         (('badge', 'coral', 'puzzle'), 'Metrics', 'MCP needs an API key', ('switch', False, 'rs-dd'))]),
              ('html', lambda p: _D.block(('note', RULES_NOTE[p]), p, False))]})

print('A', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_a.txt'), 'w').write('\n'.join(OUT_NAMES))
