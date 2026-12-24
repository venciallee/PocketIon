"""Spec board: v3 Simple — one focus per state, nothing that repeats what is already on screen."""
import io, contextlib
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
import v2_approval as AP
import v2_process as PR

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
CO, COt, AM, AMt = tone(th, 'coral'), tone(th, 'coral', True), tone(th, 'amber'), tone(th, 'amber', True)
W, H = 390, 844
PATH = '/private/tmp/ue-launch/.agents/skills/brand-identity/SKILL.md'


def stream(items, bottom):
    return (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {bottom}px; display: flex; flex-direction: column; '
            f'justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>')


def bub(txt):
    return f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px">{txt}</div>'


def p(txt):
    return f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {BODY}">{txt}</p>'


# ---------------------------------------------------------------- ✕ what ships today (synthetic copy)
old_strip = (f'<div style="position: absolute; left: 16px; right: 16px; top: 110px; border-radius: 18px; padding: 9px 14px; display: flex; align-items: center; gap: 8px; font-size: 13px; z-index: 3; {glass(th)}">'
             f'{dot(AM, 8)}<span style="flex: 1; font-weight: 600; color: {AMt}">Needs approval</span><span style="{MONO}; font-size: 12px; color: {SEC}">11:01</span></div>')
old_card = (f'<div style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair2"]}">'
            f'<span style="width: 28px; display: flex; justify-content: center">{fi("warn", 17, CO)}</span><span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Failed after 10m 48s</span>'
            f'<span style="font-size: 12.5px; color: {SEC}">79 steps · 6 files changed · <span style="color: {COt}">1 failed</span></span></span>{ic("chev_r", 16, MUT, 2.2)}</div>')
old_div = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: {AMt}"><span style="flex: 1; height: 1px; background: {rgba(AM, 0.35)}"></span>'
           f'Waiting for your approval below<span style="flex: 1; height: 1px; background: {rgba(AM, 0.35)}"></span></div>')
old_dock = (f'<section style="position: absolute; left: 12px; right: 12px; bottom: 90px; border-radius: 26px; padding: 14px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; z-index: 3; {glass(th, True)}">'
            f'<div style="display: flex; align-items: center; gap: 10px">{badge(th, "neutral", "doc")}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Allow write access to this path?</span>'
            f'<span style="font-size: 12px; color: {SEC}">build-mac-01 · Auto mode</span></span><span style="font-size: 13px; font-weight: 600; color: {SEC}">Details</span></div>'
            f'<code style="display: block; {MONO}; font-size: 12px; line-height: 1.5; color: {BODY}; background: {t["code"]}; border-radius: 12px; padding: 10px 11px 30px; overflow-wrap: anywhere">{PATH}</code>'
            f'<div style="display: flex; gap: 8px"><span style="width: 96px; height: 50px; border-radius: 25px; display: flex; align-items: center; justify-content: center; font-size: 17px; font-weight: 600; {glass_in(th)}">Deny</span>'
            f'<span style="flex: 1; height: 50px; border-radius: 25px; display: flex; align-items: center; justify-content: center; font-size: 17px; font-weight: 600; {glass_prominent(th)}">Allow</span></div></section>')
now = (mist(th, 150) + I.nav_chat(th, 'Token refresh after sleep') + stream([p('CI passed: 7 checks, 0 failed.'), bub('Refresh the token on wake, then open the PR.'), old_card, old_div], 330)
       + old_dock + old_strip + I.composer_running(th, 'Ask anything…'))

# ---------------------------------------------------------------- ✓ waiting
wait = (mist(th, 150) + I.nav_chat(th, 'Token refresh after sleep')
        + stream([p('CI passed: 7 checks, 0 failed.'), bub('Refresh the token on wake, then open the PR.'), PR.summary(th, 'failed', 'Failed after 10m 48s', '', '1 failed', open_=False),
                  p('Launch and the model chip are done. I need to update the brand skill next.')], 316)
        + AP.panel(th, 'ios', 'Allow write access to this path?', [PATH], mono=True) + I.composer_running(th, AP.PLACEHOLDER))

# ---------------------------------------------------------------- ✓ running
plan = PR.plan(th, [('done', 'Inspect brand skill, launch and model chip'), ('done', 'Implement the v2 launch screen'), ('done', 'Implement the composer model chip'),
                    ('run', 'Run brand, unit and guardrail checks'), ('todo', 'Open PR, watch CI and merge')])
run = (mist(th, 150) + I.nav_chat(th, 'Token refresh after sleep')
       + stream([bub('Refresh the token on wake, then open the PR.'), PR.summary(th, 'done', 'Worked for 4m', open_=False), p('Applied the package to a clean worktree; local checks pass.'),
                 PR.live(th, 'Running the guardrail script for the launch assets', clock='7m 6s', under=plan)], 96)
       + I.composer_running(th))


def mini(body, label, sub, bad=False):
    s = 0.72
    tag = f'<span style="font-size: 12px; font-weight: 700; color: {COt if bad else INK}">{"✕ " if bad else ""}{label}</span>'
    border = f'2px solid {rgba(CO, 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {round(W * s)}px; flex: none; display: flex; flex-direction: column; gap: 8px">{tag}'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 64px">{sub}</span>'
            f'<div style="width: {round(W * s)}px; height: {round(H * s)}px; border-radius: 34px; overflow: hidden; border: {border}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({s}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


phones = (mini(now, 'Now in the app', 'Four things say “waiting”: the strip, the divider, the panel and the badge. A card, a host line, Details, a step count and a file count around one question.', True)
          + mini(wait, 'Needs you', 'One question, what it touches, two buttons. The turn above is grey text. Type in the composer instead to say no and tell the agent what to do.')
          + mini(run, 'Running', 'No strip. One live line with the turn clock; tap it for the plan and the steps under it.'))

removed = ['Top status strip (Working / Needs approval / segments / clock)', '“Waiting for your approval below” divider', 'Icon badges on asks and steps',
           'Host / mode line and Edit · Details on the approval', 'Face ID / fingerprint on Allow and Approve all', 'Approve-all sheet, checkboxes, toasts, “Approving…”',
           'Cards, borders, rails and icons around steps', 'Raw commands, “exit 0”, step and file counts', 'Shimmer, per-step clocks, a second spinner',
           'A “Show all 1 line” toggle', 'Action rows under every message', 'Wordmark and glow on the launch screen',
           'Several asks stacked at once (now one at a time, “1 of 3”)', 'Question sheet: badge, header, close, “Something else…” row',
           'Queue sheet and panel: numbers, “Next”, Steer chip, grips, reorder, Clear all', '“Send while running” menu (Send queues; long-press = send now)',
           'Offline banner and Retry (the live line says “Reconnecting…”)', 'Command-details sheet with host / reason cards and Deny · Allow',
           'Boards that draw several states on one screen', 'The +128 −14 pill in the nav (Artifacts +128 −14 is the first row in •••)']
rem_html = ''.join(f'<div style="display: flex; gap: 10px; padding: 6px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.4; color: {BODY}"><span style="color: {COt}">✕</span>{r}</div>' for r in removed)

rules = [
    ('One focus per state', 'Running → the live line. Needs you → the approval panel. Idle → the composer. Nothing at the top of the screen, nothing said twice.'),
    ('Ask', 'Question as title · risk line only if risky · the subject whole, wrapped at spaces (8 lines, then “Show all N lines”) · Deny · Allow, and when the host can remember it “Allow in this chat · Always allow” under them, one tap each (nothing behind a long-press). Typing = deny + tell the agent. Several asks: one at a time, “1 of 3”. A question from the agent uses the same panel: choices + Submit; typing = your own answer.'),
    ('Queue', 'A message sent while it runs is your own bubble at the end of the chat, dimmed, “Sends after this turn · Send now”. Several stay several. Tap one to take it back. Stop sends them next.'),
    ('Work', 'Each step is one grey sentence in the agent’s words. Finished turn = “Worked for 4m ›”. Opened command = whole command + last lines + Copy · Full screen.'),
    ('Plan', 'Latest update_steps of the turn, first under its line once that is opened — while it runs and after it. Never a card beside the steps.'),
    ('Messages', 'Copy · Fork · Good · Bad only under the latest reply; older replies and your own messages: long-press.'),
    ('Colour', 'Ink for the answer and the one primary button; grey for process; amber for “needs you”; coral and emerald for status tokens only.'),
    ('One way in', 'Every action has one entry: Artifacts in •••, model in the composer, Approve all on Home, steering in the composer.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 24px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v3 · Simple</h1>
  <span style="font-size: 15px; color: {SEC}">简洁、易用、流畅、清晰、易懂 — one focus per state, and nothing that repeats what is already on screen (如无必要，勿增实体).</span></div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="display: flex; gap: 28px">{phones}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Removed in the review</div>{rem_html}</div>
  </div>
  <div style="max-width: 1340px"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{rule_html}</div>
</div>'''
page('v2-ds-simple', 'PocketIon v3 · Simple', body, 1440, 1280, th, bg='#0B0C0E')
print('simple ok')
