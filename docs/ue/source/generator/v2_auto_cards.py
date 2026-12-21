"""Automations in chat (Antigravity 2.42.0: "Scheduled automations referenced in chat now appear as interactive cards",
with an inline Enable for disabled local automations). One card per automation the agent created or mentioned, in the
answer, where it was mentioned. It is one of the few cards in the chat: it is an object you act on, not a step.

  Off (just created)   Turn on · Edit
  On                   Next run … · Run now · On/Off switch (= pause)
  Starting / Running   spinner · what it is doing · Open run · Cancel
  Failed               the reason in one line · Retry · Open run
Actions map to ManageSidecar: ENABLE / DISABLE / RUN_NOW; Edit opens the existing automation editor; Cancel stops the
run's conversation; Open run opens it."""
from v2common import *
import io, contextlib, os
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I

W, H = 390, 844
NAME, SCHED, PROMPT = 'Nightly dependency audit', 'Every day · 02:00 · ledger-svc', 'Check go.mod for new advisories; open a PR with the fixes.'


def pill(th, state):
    t = T[th]
    base = 'height: 24px; padding: 0 9px; border-radius: 12px; display: inline-flex; align-items: center; gap: 5px; font-size: 12.5px; font-weight: 600; flex: none;'
    if state == 'off':
        return f'<span style="{base} background: {t["well"]}; color: {t["sec"]}">Off</span>'
    if state == 'on':
        return f'<span style="{base} background: {rgba(tone(th, "emerald"), 0.14)}; color: {tone(th, "emerald", True)}">{dot(tone(th, "emerald"), 6)}On</span>'
    if state in ('running', 'starting'):
        return f'<span style="{base} background: {t["well"]}; color: {t["ink"]}">{arc(th, 11, 1.8)}{"Starting" if state == "starting" else "Running"}</span>'
    return f'<span style="{base} background: {rgba(tone(th, "coral"), 0.14)}; color: {tone(th, "coral", True)}">Failed</span>'


def btn(th, label, kind='tonal', icon=None):
    t = T[th]
    icn = ic(icon, 15, sw=2.2) if icon else ''
    if kind == 'mono':
        st = glass_prominent(th) + ';'
    elif kind == 'tonal':
        st = glass_btn(th) + f'; color: {t["ink"]};'
    elif kind == 'danger':
        st = f'color: {tone(th, "coral", True)};'
    else:
        st = f'color: {t["ink"]};'
    return (f'<button style="height: 36px; padding: 0 14px; border-radius: 18px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600; '
            f'box-sizing: border-box; white-space: nowrap; {st}">{icn}{label}</button>')


def switch(th, on=True):
    t = T[th]
    bg = tone(th, 'emerald') if on else t['well2']
    knob = 'right: 2px' if on else 'left: 2px'
    return (f'<span role="switch" aria-checked="{str(on).lower()}" aria-label="Automation on" style="position: relative; width: 46px; height: 28px; border-radius: 14px; background: {bg}; flex: none">'
            f'<span style="position: absolute; top: 2px; {knob}; width: 24px; height: 24px; border-radius: 12px; background: #FFFFFF; box-shadow: 0 1px 3px rgba(0,0,0,0.25)"></span></span>')


def card(th, state):
    t = T[th]
    status = {
        'off': f'<span style="color: {t["sec"]}">Created by the agent · not scheduled yet</span>',
        'on': f'<span style="color: {t["sec"]}">Next run tonight at {"<span style=\"font-variant-numeric: tabular-nums\">02:00</span>"}</span>',
        'starting': f'<span style="color: {t["sec"]}">Starting on MacBook Pro…</span>',
        'running': f'<span style="color: {t["sec"]}">Checking 214 modules for advisories… <span style="font-variant-numeric: tabular-nums; color: {t["muted"]}">2m 14s</span></span>',
        'failed': f'<span style="color: {tone(th, "coral", True)}">Couldn’t start: MacBook Pro was asleep · 3h ago</span>',
    }[state]
    acts = {
        'off': btn(th, 'Turn on', 'mono') + btn(th, 'Edit'),
        'on': btn(th, 'Run now', icon='play') + '<span style="flex: 1"></span>' + switch(th, True),
        'starting': btn(th, 'Open run', 'text') + '<span style="flex: 1"></span>' + btn(th, 'Cancel', 'danger'),
        'running': btn(th, 'Open run', 'text') + '<span style="flex: 1"></span>' + btn(th, 'Cancel', 'danger'),
        'failed': btn(th, 'Retry', icon='refresh') + btn(th, 'Edit', 'text'),
    }[state]
    surf = f'background: {t["card"]}; border: 1px solid {t["hair"]}'
    return (f'<article aria-label="Automation: {NAME}, {state}" style="border-radius: 18px; {surf}; padding: 14px 14px 12px 14px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box">'
            f'<div style="display: flex; align-items: flex-start; gap: 12px">{badge(th, "violet", "clock")}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 15.5px; font-weight: 600; line-height: 1.3; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{NAME}</span>'
            f'<span style="font-size: 13px; color: {t["sec"]}; font-variant-numeric: tabular-nums; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{SCHED}</span></span>{pill(th, state)}</div>'
            f'<div style="font-size: 13.5px; line-height: 1.45; color: {t["body"]}; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden">{PROMPT}</div>'
            f'<div style="font-size: 13px; line-height: 1.4">{status}</div>'
            f'<div style="display: flex; align-items: center; gap: 8px; padding-top: 2px">{acts}</div></article>')


def chat(th, state):
    t = T[th]
    items = [f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px; line-height: 1.4">Check our dependencies every night and fix what you can.</div>',
             f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {t["body"]}">I set up a nightly audit. It runs on MacBook Pro at 02:00 and opens a PR when it finds something.</p>',
             card(th, state),
             f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {t["body"]}">It’s off until you turn it on.</p>' if state == 'off' else '']
    comp = (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span>'
            f'<span style="flex: 1; font-size: 16px; color: {t["muted"]}">Reply…</span><span style="width: 40px; display: flex; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>')
    return (mist(th, 150) + I.nav_chat(th, 'Nightly dependency checks')
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 96px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>' + comp)


for th in ('dark', 'light'):
    sx = '' if th == 'dark' else '-light'
    page(f'v2-ios-auto-card{sx}', 'PocketIon v2 · Automation card in chat (off)', chat(th, 'off'), W, H, th)
page('v2-ios-auto-card-running', 'PocketIon v2 · Automation card in chat (running)', chat('dark', 'running'), W, H, 'dark')


# ---------------------------------------------------------------- spec board
D = T['dark']


def col(th, label):
    t = T[th]
    cards = ''.join(f'<div style="display: flex; flex-direction: column; gap: 6px"><span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">{n}</span>{card(th, s)}</div>'
                    for n, s in (('Off · just created', 'off'), ('On', 'on'), ('Running', 'running'), ('Failed', 'failed')))
    return (f'<div style="width: 380px; flex: none; border-radius: 28px; background: {t["canvas"]}; color: {t["ink"]}; padding: 18px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; border: 1px solid {D["hair2"]}">'
            f'<span style="font-size: 13px; font-weight: 700; color: {t["ink"]}">{label}</span>{cards}</div>')


def mini(title, see, body, th='dark', S=0.6):
    t = T[th]
    w, h = round(W * S), round(H * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 70px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {t["ink"]}">{body}</div></div></div>')


rules = [('Where', 'In the answer, where the agent mentions the automation it created or changed — one card per automation, never repeated further down. Only for hosts that send it (Antigravity 2.42.0+); older hosts keep today’s text.'),
         ('Anatomy', 'Badge · name (15.5/600) · schedule (13, tabular) · state pill on the right. Then its prompt (2 lines max), one status line, one row of actions. Card: 18 pt radius, 14 pt padding, card surface + hairline.'),
         ('Off', 'Created by the agent but not scheduled: Turn on (ManageSidecar ENABLE) and Edit (the existing automation editor). Same as desktop’s inline Enable.'),
         ('On', 'Next run, Run now (RUN_NOW), and the switch: off = pause (DISABLE). The switch is the only pause control.'),
         ('Running', 'Run now shows “Starting” at once (as desktop 2.39), then “Running” with the run’s live line and clock. Open run opens its conversation; Cancel stops that run (the existing Stop on that conversation).'),
         ('Failed', 'The reason in one coral line (“Couldn’t start: MacBook Pro was asleep”), Retry (RUN_NOW) and Edit. No error dump in the chat; Open run when a run exists.'),
         ('Live', 'State comes from the automation itself (GetSidecars / GetSidecarEvents), not the old message: an old card shows the automation as it is now.'),
         ('Verify first', 'Which field of a 2.42.0 step references the automation is not in the app yet — read it from a real 2.42 trajectory before building.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 120px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Automations in chat</h1>
  <span style="font-size: 15px; color: {D["sec"]}">When the agent creates or mentions an automation, it shows up as a card you can act on — like Antigravity 2.42.0.</span></div>
  <div style="display: flex; gap: 20px; align-items: flex-start">{col("dark", "Dark")}{col("light", "Light")}
    <div style="display: flex; gap: 16px">{mini("In the chat", "The card sits in the answer that mentions it.", chat("dark", "off"))}{mini("Light", "", chat("light", "off"), "light")}{mini("Running", "Live line and clock; Cancel stops that run.", chat("dark", "running"))}</div></div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-auto-cards', 'PocketIon v3 · Automations in chat', body, 1720, 1530, 'dark', bg='#0B0C0E')
print('auto cards ok')
