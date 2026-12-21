"""PC ↔ phone version compatibility (DesktopCompatibilityAction). One rule: block only when the conversation can't
work, and then say exactly which side to update — with both version numbers — and keep a way out.

  A  desktopBehind     PC works but a feature needs a newer PC: a slim banner (× hides it for this PC version) and the
                       feature's entry shows "Needs PC update" in place. Chat and approvals never stop.
  B  desktopTooOld     PC older than the minimum: centred card "Update Antigravity on your computer", PC vs minimum,
                       the steps, Check again · Switch host · Browse offline.
  C  appTooOld         PC newer than this app was tested with AND a core call fails to decode: centred card
                       "Update PocketIon" → App Store / TestFlight / Google Play, technical details, the same ways out.
                       PC newer but everything decodes: silent (Settings › System says it).
  D  verifyBoth        Can't read the PC's version (handshake decode error): neutral card, both sides, the error code,
                       Retry · Copy diagnostics. Never guess a version, never blame one side.
  Offline is a connection state (red dot on the host pill, "Reconnecting…" live line) — never one of these cards."""
from v2common import *
import io, contextlib, os
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A

OUT = os.environ.get('OUT', '.')
W, H = 390, 844
PC_OLD, PC_A, PC_MIN, PC_REC, PC_NEW, APP, APP_CEIL = '2.31.4', '2.36.2', '2.34.0', '2.42.0', '2.45.0', '1.8.2', '2.42.0'


def tnum(s, color=None, w=600, fs=None):
    c = f' color: {color};' if color else ''
    f = f' font-size: {fs}px;' if fs else ''
    return f'<span style="font-variant-numeric: tabular-nums; font-weight: {w};{c}{f}">{s}</span>'


# ---------------------------------------------------------------- backgrounds (iOS, both themes)
def host_pill(th, state='online'):
    t = T[th]
    if state == 'offline':
        inner = f'{dot(tone(th, "coral"), 8)}MacBook Pro<span style="color: {t["sec"]}; font-weight: 500">· Offline</span>'
    else:
        inner = f'{dot(tone(th, "emerald"), 8)}MacBook Pro'
    return gpill(th, inner + ic('chev_d', 14, t['sec'], 2.4), 'Host: MacBook Pro', h=40, fs=15)


def ios_top(th, state='online'):
    return (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">'
            f'{gbtn(th, ic("sidebar", 21), "Open sidebar")}{host_pill(th, state)}{gbtn(th, ic("search", 20), "Search")}</div>')


def ios_composer(th, placeholder='Ask anything…'):
    t = T[th]
    return (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span>'
            f'<span style="flex: 1; font-size: 16px; color: {t["muted"]}">{placeholder}</span>'
            f'<span style="width: 40px; display: flex; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>')


def ios_home(th, state='online'):
    t = T[th]
    return (mist(th, 150) + ios_top(th, state)
            + f'<div style="position: absolute; left: 28px; right: 28px; top: 250px; display: flex; flex-direction: column; align-items: center; gap: 14px; text-align: center">'
            f'{app_icon(th, 52)}<span style="font-size: 15px; color: {t["sec"]}">Welcome back, Alex</span>'
            f'<span style="font-size: 28px; line-height: 1.22; font-weight: 700; letter-spacing: -0.02em">I’m PocketIon, your Personal Dev Agent.</span></div>'
            + ios_composer(th))


def bubble(th, txt):
    t = T[th]
    return (f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px; line-height: 1.4">{txt}</div>')


def para(th, txt):
    return f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {T[th]["body"]}">{txt}</p>'


def ios_chat(th, extra_top='', items=None):
    items = items or [bubble(th, 'Add a retry budget per tenant to the limiter.'),
                      para(th, 'Done. Each tenant gets 3 retries per minute; the tests cover the budget running out.')]
    return (mist(th, 150) + I.nav_chat(th) + extra_top
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 96px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
            + ios_composer(th, 'Reply…'))


# ---------------------------------------------------------------- A · PC behind (non-blocking)
def banner(th, top=108):
    """Slim card under the nav: what is missing and why, How to update, × (hides it for this PC version)."""
    t = T[th]
    chip = (f'<span style="height: 22px; padding: 0 8px; border-radius: 11px; background: {t["well"]}; font-size: 12px; font-weight: 600; '
            f'display: inline-flex; align-items: center; color: {t["ink"]}">Automations</span>')
    return (f'<div role="status" style="position: absolute; left: 12px; right: 12px; top: {top}px; z-index: 4; box-sizing: border-box; border-radius: 16px; padding: 10px 6px 10px 14px; '
            f'display: flex; align-items: flex-start; gap: 10px; {glass(th, strong=True)}">'
            f'<span style="margin-top: 6px">{dot(tone(th, "amber"), 8)}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 6px">'
            f'<span style="font-size: 14px; font-weight: 600; line-height: 1.3">MacBook Pro has Antigravity {tnum(PC_A)}</span>'
            f'<span style="display: flex; align-items: center; gap: 6px; flex-wrap: wrap; font-size: 13px; color: {t["sec"]}">{chip}needs {tnum(PC_REC, w=500)} or later</span>'
            f'<a href="v2-ios-compat-steps.dc.html" style="align-self: flex-start; font-size: 14px; font-weight: 600; color: {t["ink"]}; text-decoration: none; display: flex; align-items: center; gap: 2px; margin-top: 2px">How to update{ic("chev_r", 13, t["sec"], 2.4)}</a></span>'
            f'<button aria-label="Hide until MacBook Pro’s Antigravity version changes" style="width: 36px; height: 36px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}; flex: none">{ic("close", 16, sw=2.2)}</button></div>')


def state_a(th):
    return ios_chat(th, banner(th))


def steps_list(th, numbered=True):
    t = T[th]
    steps = ['On MacBook Pro, open Antigravity.', 'Antigravity menu › Check for Updates…', 'Restart Antigravity when it asks. PocketIon reconnects by itself.']
    return ''.join(f'<div style="display: flex; gap: 10px; font-size: 14px; line-height: 1.4"><span style="width: 20px; height: 20px; border-radius: 10px; background: {t["well"]}; '
                   f'font-size: 12px; font-weight: 600; display: flex; align-items: center; justify-content: center; flex: none; font-variant-numeric: tabular-nums">{i + 1}</span><span>{s}</span></div>'
                   for i, s in enumerate(steps))


def versions_box(th, rows):
    """rows: [(label, value_html)] — a small two-column table, numbers tabular."""
    t = T[th]
    body = ''.join(f'<div style="display: flex; justify-content: space-between; align-items: baseline; padding: 8px 0; {"border-top: 1px solid " + t["hair"] + ";" if i else ""} font-size: 14px">'
                   f'<span style="color: {t["sec"]}">{a}</span>{b}</div>' for i, (a, b) in enumerate(rows))
    return f'<div style="border-radius: 14px; background: {t["well"]}; padding: 2px 14px">{body}</div>'


def steps_sheet(th):
    """A's "How to update": compact sheet — versions, three steps, what it unlocks."""
    t = T[th]
    feats = ''.join(f'<span style="height: 26px; padding: 0 10px; border-radius: 13px; border: 1px solid {t["hair2"]}; font-size: 13px; display: inline-flex; align-items: center">{f}</span>'
                    for f in ('Automations', 'Fork conversation', 'Branches'))
    inner = (f'<div style="display: flex; align-items: center; justify-content: space-between"><span style="font-size: 17px; font-weight: 700">Update Antigravity on MacBook Pro</span>'
             f'{gbtn(th, ic("close", 16, sw=2.4), "Close", size=36, nested=True)}</div>'
             + versions_box(th, [('MacBook Pro now', tnum(PC_A, tone(th, 'amber', True))), ('Recommended', tnum(PC_REC))])
             + f'<div style="display: flex; flex-direction: column; gap: 10px">{steps_list(th)}</div>'
             + f'<div style="display: flex; flex-direction: column; gap: 8px"><span style="font-size: 13px; font-weight: 600; color: {t["sec"]}">Turns on</span><div style="display: flex; gap: 6px; flex-wrap: wrap">{feats}</div></div>'
             + f'<div style="display: flex; gap: 8px">{cta(th, "Copy steps", "tonal", icon="copy", h=46, fs=15, extra="flex: 1")}{cta(th, "Done", "mono", h=46, fs=15, extra="flex: 1")}</div>')
    sheet = (f'<section aria-label="Update Antigravity on MacBook Pro" style="position: absolute; left: 8px; right: 8px; bottom: 8px; z-index: 5; border-radius: 34px; padding: 10px 20px 24px; box-sizing: border-box; '
             f'display: flex; flex-direction: column; gap: 16px; {lg_sheet(th)}"><div style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t["hair2"]}"></div>{inner}</section>')
    return state_a(th) + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 4"></div>' + sheet


def feature_entry(th):
    """A, in place: the feature's own entry is greyed with "Needs PC update"; tap → the same steps sheet."""
    t = T[th]
    row = lambda g, tn, title, sub, trail, dim=False: (
        f'<div style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; {"opacity: 1" if not dim else ""}">'
        f'<span style="{"opacity: 0.45;" if dim else ""}">{badge(th, tn, g)}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; {"opacity: 0.5;" if dim else ""}">'
        f'<span style="font-size: 16px; font-weight: 600">{title}</span><span style="font-size: 13px; color: {t["sec"]}">{sub}</span></span>{trail}</div>')
    need = (f'<a href="v2-ios-compat-steps.dc.html" style="height: 28px; padding: 0 10px; border-radius: 14px; background: {rgba(tone(th, "amber"), 0.14)}; color: {tone(th, "amber", True)}; '
            f'font-size: 12.5px; font-weight: 600; display: flex; align-items: center; text-decoration: none; white-space: nowrap">Needs PC update</a>')
    chev = ic('chev_r', 16, t['muted'], 2.2)
    card_ = (f'<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden">'
             + row('folder', 'neutral', 'Folder', 'Attach a workspace directory', chev)
             + f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'
             + row('clock', 'violet', 'Automations', 'Needs Antigravity 2.42.0', need, True)
             + f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'
             + row('branch', 'neutral', 'Fork conversation', 'Needs Antigravity 2.38.0', need, True) + '</div>')
    return card_


# ---------------------------------------------------------------- centred cards B / C / D
def center_card(th, icon_html, title, body, inner, buttons, label):
    t = T[th]
    surf = f'background: {t["card"]}; border: 1px solid {t["hair2"]}; box-shadow: 0 24px 60px rgba(0,0,0,{0.5 if th == "dark" else 0.16})'
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 4"></div>'
            f'<section role="alertdialog" aria-label="{label}" style="position: absolute; left: 20px; right: 20px; top: 50%; transform: translateY(-50%); z-index: 5; border-radius: 28px; padding: 22px 20px 18px; box-sizing: border-box; '
            f'display: flex; flex-direction: column; gap: 14px; {surf}">'
            f'<div style="display: flex; align-items: center; gap: 10px">{icon_html}<span style="font-size: 19px; font-weight: 700; line-height: 1.25; letter-spacing: -0.01em">{title}</span></div>'
            f'<p style="margin: 0; font-size: 14.5px; line-height: 1.45; color: {t["body"]}">{body}</p>{inner}'
            f'<div style="display: flex; flex-direction: column; gap: 8px; margin-top: 2px">{buttons}</div></section>')


def glyph(th, name, tn):
    return f'<span style="width: 32px; height: 32px; border-radius: 10px; background: {rgba(tone(th, tn), 0.16)}; display: flex; align-items: center; justify-content: center; flex: none">{fi(name, 18, tone(th, tn))}</span>'


def ways_out(th):
    return (cta(th, 'Switch host', 'tonal', h=46, fs=15, full=True)
            + cta(th, 'Browse offline', 'text', h=40, fs=15, full=True, extra=f'color: {T[th]["sec"]};'))


def state_b(th):
    t = T[th]
    steps = (f'<div style="display: flex; flex-direction: column; gap: 10px">{steps_list(th)}</div>'
             f'<button style="align-self: flex-start; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600; color: {t["ink"]}">{ic("copy", 15, sw=2.1)}Copy steps</button>')
    inner = versions_box(th, [('MacBook Pro', tnum(PC_OLD, tone(th, 'coral', True))), ('PocketIon needs at least', tnum(PC_MIN))]) + steps
    buttons = cta(th, 'Check again', 'mono', h=48, fs=16, full=True) + ways_out(th)
    return ios_home(th) + center_card(th, glyph(th, 'laptop', 'coral'), 'Update Antigravity on your computer',
                                      'MacBook Pro’s Antigravity is too old for PocketIon to open conversations. Update it on the computer, then check again.',
                                      inner, buttons, 'Update Antigravity on your computer')


def state_c(th, open_details=True):
    t = T[th]
    det = (f'<div style="display: flex; flex-direction: column; gap: 6px"><button style="align-self: flex-start; display: flex; align-items: center; gap: 4px; font-size: 13.5px; font-weight: 600; color: {t["sec"]}">'
           f'Technical details{ic("chev_u" if open_details else "chev_d", 13, t["sec"], 2.4)}</button>'
           + (f'<div style="border-radius: 12px; background: {t["code"]}; padding: 9px 11px; {MONO}; font-size: 11.5px; line-height: 1.55; color: {t["sec"]}; overflow-wrap: anywhere">'
              f'PI-DECODE-STEPS · GetCascadeTrajectorySteps<br>unknown field 34 in CortexStep (wire type 2)</div>' if open_details else '') + '</div>')
    inner = versions_box(th, [('MacBook Pro', tnum(PC_NEW)), ('PocketIon reads up to', tnum(APP_CEIL, tone(th, 'coral', True)))]) + det
    buttons = cta(th, 'Update PocketIon', 'mono', h=48, fs=16, full=True, icon='ext') + ways_out(th)
    return ios_home(th) + center_card(th, glyph(th, 'iphone', 'coral'), 'Update PocketIon',
                                      'MacBook Pro has a newer Antigravity than this app can read, so conversations can’t load. Update PocketIon on this phone.',
                                      inner, buttons, 'Update PocketIon')


def state_d(th):
    t = T[th]
    ok = f'<span style="display: flex; align-items: center; gap: 6px">{dot(tone(th, "emerald"), 7)}{tnum("PocketIon " + APP)}</span>'
    unk = f'<span style="color: {t["sec"]}">Couldn’t read</span>'
    code = (f'<div style="display: flex; align-items: center; justify-content: space-between; border-radius: 12px; background: {t["code"]}; padding: 8px 6px 8px 12px">'
            f'<span style="{MONO}; font-size: 12px; color: {t["sec"]}">PI-HS-DECODE · 7F3A-21</span>'
            f'<button aria-label="Copy diagnostics" style="height: 30px; padding: 0 10px; display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; color: {t["ink"]}">{ic("copy", 14, sw=2.1)}Copy</button></div>')
    inner = versions_box(th, [('This phone', ok), ('MacBook Pro', unk)]) + code
    buttons = cta(th, 'Retry', 'mono', h=48, fs=16, full=True, icon='refresh') + cta(th, 'Copy diagnostics', 'tonal', h=46, fs=15, full=True) + \
        cta(th, 'Switch host', 'text', h=40, fs=15, full=True, extra=f'color: {t["sec"]};')
    return ios_home(th) + center_card(th, glyph(th, 'info', 'neutral'), 'Can’t confirm versions',
                                      'PocketIon reached MacBook Pro but couldn’t read which Antigravity it runs. Check that both Antigravity and PocketIon are up to date, then retry.',
                                      inner, buttons, 'Can’t confirm versions')


def state_offline(th):
    t = T[th]
    live = (f'<div style="display: flex; flex-direction: column; gap: 2px"><div style="display: flex; align-items: center; gap: 8px">{arc(th, 12, 1.8, t["sec"])}'
            f'<span style="font-size: 13px; font-weight: 500; color: {t["sec"]}">Reconnecting to MacBook Pro…</span></div>'
            f'<span style="padding-left: 20px; font-size: 12px; color: {t["muted"]}">Last update 2 min ago · the agent keeps running there</span></div>')
    items = [bubble(th, 'Add a retry budget per tenant to the limiter.'), para(th, 'Adding the budget and a test for it.'), live]
    body = (mist(th, 150) + I.nav_chat(th, dot_tone='coral')
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 96px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
            + ios_composer(th, 'Queue for when it’s back'))
    return body


def state_cache(th):
    """Browse offline (B/C way out): cached conversations, read-only, one quiet line says why."""
    t = T[th]
    rows = [('Add rate limiter', '2h ago'), ('Fix flaky TestSettlementBatch', 'Yesterday'), ('Upgrade to Go 1.25', 'Mon')]
    lst = ''.join(f'<div style="display: flex; align-items: center; gap: 12px; min-height: 54px; padding: 0 14px 0 16px; {"border-top: 1px solid " + t["hair"] + ";" if i else ""}">'
                  f'<span style="flex: 1; font-size: 15.5px; font-weight: 600">{a}</span><span style="font-size: 13px; color: {t["muted"]}">{b}</span>{ic("chev_r", 15, t["muted"], 2.2)}</div>' for i, (a, b) in enumerate(rows))
    strip = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 13px; color: {t["sec"]}">{fi("info", 14, t["sec"])}Read-only · saved on this phone · '
             f'<a href="#" style="color: {t["ink"]}; font-weight: 600; text-decoration: none">Update Antigravity</a></div>')
    return (mist(th, 150) + ios_top(th)
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 120px; display: flex; flex-direction: column; gap: 12px">'
            f'<span style="font-size: 28px; font-weight: 700">Recent</span>{strip}<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden">{lst}</div></div>')


# ---------------------------------------------------------------- Android (dark): A banner, B dialog, D dialog
def and_base(extra=''):
    t = T['dark']
    items = [f'<div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: #222326; padding: 12px 16px; font-size: 16px">Add a retry budget per tenant to the limiter.</div>',
             f'<p style="margin: 0; font-size: 16px; line-height: 1.45; color: {t["body"]}">Done. Each tenant gets 3 retries per minute; the tests cover the budget running out.</p>']
    hdr = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">'
           f'{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<div style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 22px">Add rate limiter</span>'
           f'<span style="font-size: 14px; color: {t["sec"]}">ledger-svc · main</span></div>{A.icon_btn(ic("more_v", 22), "More options")}</div>')
    return hdr + extra + (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 100px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px">{"".join(items)}</div>'
                          + A.input_bar('Reply…', running=False))


def and_banner():
    t = T['dark']
    return (f'<div role="status" style="position: absolute; left: 12px; right: 12px; top: 112px; z-index: 4; border-radius: 16px; background: #2B2C2F; padding: 14px 16px 8px; display: flex; flex-direction: column; gap: 6px">'
            f'<div style="display: flex; gap: 12px">{fi("info", 22, tone("dark", "amber"))}<span style="display: flex; flex-direction: column; gap: 2px">'
            f'<span style="font-size: 15px; font-weight: 500">MacBook Pro has Antigravity {tnum(PC_A, w=500)}</span><span style="font-size: 14px; color: {t["sec"]}">Automations needs {tnum(PC_REC, w=400)} or later</span></span></div>'
            f'<div style="display: flex; justify-content: flex-end; gap: 4px"><button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500; color: {t["sec"]}">Hide for this version</button>'
            f'<button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500; color: {t["ink"]}">How to update</button></div></div>')


def and_dialog(icon_name, tn, title, body, inner, actions):
    t = T['dark']
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.55); z-index: 4"></div>'
            f'<section role="alertdialog" aria-label="{title}" style="position: absolute; left: 24px; right: 24px; top: 50%; transform: translateY(-50%); z-index: 5; border-radius: 28px; background: #2B2C2F; '
            f'padding: 24px; display: flex; flex-direction: column; gap: 16px">'
            f'<div style="display: flex; justify-content: center">{fi(icon_name, 24, tone("dark", tn))}</div>'
            f'<span style="font-size: 24px; line-height: 1.3; text-align: center">{title}</span>'
            f'<p style="margin: 0; font-size: 14px; line-height: 1.45; color: {t["sec"]}">{body}</p>{inner}'
            f'<div style="display: flex; flex-direction: column; align-items: stretch; gap: 4px">{actions}</div></section>')


def and_btn(label, kind='text'):
    t = T['dark']
    if kind == 'filled':
        return f'<button style="height: 40px; border-radius: 20px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 14px; font-weight: 500; text-align: center">{label}</button>'
    return f'<button style="height: 40px; border-radius: 20px; font-size: 14px; font-weight: 500; color: {t["ink"]}; text-align: center">{label}</button>'


def and_b():
    inner = versions_box('dark', [('MacBook Pro', tnum(PC_OLD, tone('dark', 'coral', True))), ('PocketIon needs at least', tnum(PC_MIN))])
    acts = and_btn('Check again', 'filled') + and_btn('Copy update steps') + and_btn('Switch host') + and_btn('Browse offline')
    return and_base() + and_dialog('laptop', 'coral', 'Update Antigravity on your computer',
                                   'MacBook Pro’s Antigravity is too old for PocketIon to open conversations. Update it on the computer, then check again.', inner, acts)


def and_d():
    t = T['dark']
    inner = versions_box('dark', [('This phone', tnum('PocketIon ' + APP)), ('MacBook Pro', f'<span style="color: {t["sec"]}">Couldn’t read</span>')]) + \
        f'<div style="border-radius: 12px; background: {t["code"]}; padding: 8px 12px; {MONO}; font-size: 12px; color: {t["sec"]}">PI-HS-DECODE · 7F3A-21</div>'
    acts = and_btn('Retry', 'filled') + and_btn('Copy diagnostics') + and_btn('Switch host')
    return and_base() + and_dialog('info', 'neutral', 'Can’t confirm versions',
                                   'PocketIon reached MacBook Pro but couldn’t read which Antigravity it runs. Check that both are up to date, then retry.', inner, acts)


AND = dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
for th in ('dark', 'light'):
    sx = '' if th == 'dark' else '-light'
    page(f'v2-ios-compat-banner{sx}', 'PocketIon v2 · PC behind · banner', state_a(th), W, H, th)
    page(f'v2-ios-compat-pc-old{sx}', 'PocketIon v2 · PC too old · blocking', state_b(th), W, H, th)
    page(f'v2-ios-compat-verify{sx}', 'PocketIon v2 · Can’t confirm versions', state_d(th), W, H, th)
page('v2-ios-compat-steps', 'PocketIon v2 · PC behind · how to update', steps_sheet('dark'), W, H, 'dark')
page('v2-ios-compat-app-old', 'PocketIon v2 · PocketIon too old · blocking', state_c('dark'), W, H, 'dark')
page('v2-ios-compat-offline-cache', 'PocketIon v2 · Browse offline (read-only)', state_cache('dark'), W, H, 'dark')
page('v2-and-compat-banner', 'PocketIon v2 · Android · PC behind · banner', and_base(and_banner()), 412, 915, 'dark', **AND)
page('v2-and-compat-pc-old', 'PocketIon v2 · Android · PC too old', and_b(), 412, 915, 'dark', **AND)
page('v2-and-compat-verify', 'PocketIon v2 · Android · Can’t confirm versions', and_d(), 412, 915, 'dark', **AND)


# ---------------------------------------------------------------- spec board
def mini(n, title, see, body, th='dark', S=0.6, bad=False):
    t = T[th]
    w, h = round(W * S), round(H * S)
    col = tone('dark', 'coral', True) if bad else T['dark']['ink']
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 88px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {T["dark"]["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {T["dark"]["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {t["ink"]}">{body}</div></div></div>')


D = T['dark']
table_rows = [('Host unreachable', '—', '—', 'Offline', 'Red dot on the host pill, “Reconnecting…” live line. Never a version card.'),
              ('Reachable', 'can’t read it', 'handshake decode fails', 'D · Verify both', 'Neutral card: both sides, error code, Retry · Copy diagnostics.'),
              ('Reachable', f'&lt; minimum ({PC_MIN})', '—', 'B · PC too old', 'Blocking card: Update Antigravity on your computer.'),
              ('Reachable', '≥ minimum, &lt; a feature’s version', 'works', 'A · PC behind', 'Banner (× hides it for this PC version) + “Needs PC update” on that feature.'),
              ('Reachable', f'&gt; tested ceiling ({APP_CEIL})', 'works', 'Silent', 'Nothing on screen. Settings › System: “Newer than this app was tested with · Update”.'),
              ('Reachable', f'&gt; tested ceiling', 'core call fails to decode', 'C · PocketIon too old', 'Blocking card: Update PocketIon (App Store / TestFlight / Google Play).'),
              ('Reachable', 'in range', 'core call fails to decode', 'D · Verify both', 'Don’t blame either side: the same neutral card.')]
th_ = lambda s: f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
td_ = lambda s, b=False: f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600;" if b else "color: " + D["body"] + ";"}">{s}</td>'
table = (f'<table style="border-collapse: collapse; width: 100%"><tr>{th_("Connection")}{th_("PC version")}{th_("Core calls")}{th_("Action")}{th_("What the user sees")}</tr>'
         + ''.join(f'<tr>{td_(a)}{td_(b)}{td_(c)}{td_(d, True)}{td_(e)}</tr>' for a, b, c, d, e in table_rows) + '</table>')

ARROW = (f'<div aria-hidden="true" style="flex: none; width: 24px; align-self: center; margin-top: 60px; color: {D["muted"]}">'
         f'<svg width="24" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
gap = '<div style="width: 26px; flex: none"></div>'
row1 = (mini('A', 'PC behind', 'Chat and approvals keep working. A slim banner says what’s missing; × hides it until the PC’s version changes.', state_a('dark'))
        + ARROW + mini('A', 'How to update', 'Compact sheet: now vs recommended, three steps, what it turns on. Copy steps.', steps_sheet('dark'))
        + gap + mini('A', 'In place', 'The feature’s own entry is greyed with “Needs PC update”; tap → the same sheet.',
                     ios_home('dark') + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {D["scrim"]}; z-index: 4"></div>'
                     f'<section style="position: absolute; left: 8px; right: 8px; bottom: 8px; z-index: 5; border-radius: 34px; padding: 18px 16px 24px; display: flex; flex-direction: column; gap: 12px; {lg_sheet("dark")}">'
                     f'<span style="font-size: 17px; font-weight: 700; padding: 0 4px">Add Context</span>{feature_entry("dark")}</section>')
        + gap + mini('B', 'PC too old', 'Blocking, centred. Both numbers, the steps, Check again. Ways out: Switch host · Browse offline.', state_b('dark'), bad=True)
        + gap + mini('C', 'PocketIon too old', 'Only when a core call fails to decode. Update PocketIon; technical details open in place.', state_c('dark'), bad=True))
row2 = (mini('D', 'Can’t confirm versions', 'Neutral: this phone’s version, “Couldn’t read” for the PC, the code. Retry · Copy diagnostics.', state_d('dark'))
        + gap + mini('Offline', 'Not a version problem', 'Red dot on the host pill and “Reconnecting…”. No card, no upgrade words.', state_offline('dark'))
        + gap + mini('B · C', 'Browse offline', 'Read-only list from this phone, one line says why and links back to the fix.', state_cache('dark'))
        + gap + mini('A', 'Light', 'Same components on Ion light.', state_a('light'), 'light')
        + gap + mini('B', 'Light', '', state_b('light'), 'light')
        + gap + mini('D', 'Light', '', state_d('light'), 'light'))
rules = [('Decision', 'DesktopCompatibilityAction = none · desktopBehind(feature) · desktopTooOld · appTooOld · verifyBoth, from: reachability, the PC’s parsed version (or none), the minimum and the tested ceiling, and whether a core call failed to decode. Offline is decided first and is never one of these.'),
         ('Never guess', 'No version read → verifyBoth. Today the Android handshake starts from a guessed “v2.33.0”; unknown must stay unknown.'),
         ('Block only when broken', 'B and C block because nothing can load. A never blocks sending, approving or reading. PC newer but working is silent.'),
         ('Say which side', 'Titles name the side to update: “Update Antigravity on your computer” / “Update PocketIon”. Both numbers, tabular, the outdated one in coral (amber in A).'),
         ('Ways out', 'Every blocking card keeps Switch host and Browse offline (read-only cache). Check again / Retry re-runs the handshake.'),
         ('Dismiss', 'A’s × hides the banner until the PC’s version changes (stored per host + version). B, C, D can’t be dismissed while they apply; Browse offline is the exit.'),
         ('Diagnostics', 'Copy diagnostics: app version + build, platform, host kind (LAN / Cloud Relay), PC version or “unknown”, error code, failing method, time. No paths, prompts or account data.'),
         ('Sizes', 'iOS card: 20 pt side margins, 28 pt radius, 22/20 pt padding, title 19/700, body 14.5, buttons 48 / 46 / 40 pt. Banner: 16 pt radius, 14/600 + 13 pt. Android: M3 dialog (28 dp, 24 dp padding, headline 24 sp) and M3 banner.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 160px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PC ↔ phone versions</h1>
  <span style="font-size: 15px; color: {D["sec"]}">Block only when nothing can work — then name the side to update, show both numbers, keep a way out. Offline is never a version problem.</span></div>
  <div>{table}</div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row2}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-compat', 'PocketIon v3 · PC ↔ phone versions', body, 1720, 2070, 'dark', bg='#0B0C0E')
print('compat ok')
