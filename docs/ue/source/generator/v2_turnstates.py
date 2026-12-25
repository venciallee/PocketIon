"""Spec board: one live indicator per conversation turn (strip vs. stream rows)."""
from v2common import *

th = 'dark'
t = T[th]
SEC, INK, MUT = t['sec'], t['ink'], t['muted']
AM, AMt = tone(th, 'amber'), tone(th, 'amber', True)
BL = tone(th, 'blue')
EMt = tone(th, 'emerald', True)
COt = tone(th, 'coral', True)


def spinner(s=14, c=None):
    return arc(th, s) if c is None else arc(th, s)


def strip(kind):
    """v3 Simple: no top strip in any state."""
    return ''


def nav():
    return (f'<div style="display: flex; align-items: center; gap: 8px; padding: 0 10px; height: 40px">'
            f'<span style="width: 34px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; {glass(th)}">{ic("sidebar", 16)}</span>'
            f'<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 13px; font-weight: 600">Workspace folder 504</span><span style="font-size: 11px; color: {SEC}">PocketIon · main ⌄</span></span>'
            f'<span style="width: 34px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; {glass(th)}">{ic("more", 16)}</span></div>')


def bubble(txt):
    return f'<div style="align-self: flex-end; max-width: 220px; border-radius: 16px 16px 5px 16px; background: {t["bubble"]}; padding: 8px 12px; font-size: 13px">{txt}</div>'


def card_row(lead, title, sub, trail='', mono=False):
    sb = f'<span style="font-size: 11px; color: {SEC}; {MONO if mono else ""}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    return (f'<div style="display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 7px 12px 7px 12px; border-radius: 14px; background: {t["card"]}; border: 1px solid {t["hair"]}; box-sizing: border-box">'
            f'<span style="width: 26px; display: flex; justify-content: center; flex: none">{lead}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 13px; font-weight: 600">{title}</span>{sb}</span>{trail}</div>')


def earlier(n):
    return f'<div style="display: flex; align-items: center; gap: 7px; font-size: 11px; color: {MUT}"><span style="width: 14px; display: flex; justify-content: center">{ic("history", 11, MUT)}</span>{n} earlier steps{ic("chev_r", 10, MUT, 2.4)}</div>'


def plan_card():
    import v2_process as PR
    rows = [('done', 'Read router and middleware'), ('done', 'Add token bucket'), ('done', 'Wire into /transfers'), ('done', 'Tests with -race'), ('run', 'Load test at 2000 rps'), ('todo', 'Open PR')]
    return PR.plan(th, rows, k=0.86)


def dock():
    """The v3 approval panel at spec-phone scale: question, subject, Deny · Allow. Nothing else."""
    return (f'<div style="margin: 0 10px; border-radius: 22px; padding: 12px; display: flex; flex-direction: column; gap: 9px; {glass(th, True)}">'
            f'<span style="font-size: 13.5px; font-weight: 600">Run this command?</span>'
            f'<code style="display: block; {MONO}; font-size: 10.5px; line-height: 1.5; color: {t["body"]}; background: {t["code"]}; border-radius: 10px; padding: 7px 9px; white-space: pre-wrap; word-break: normal">vegeta attack -rate=2000/s -duration=30s</code>'
            f'<div style="display: flex; gap: 6px"><span style="width: 76px; height: 36px; border-radius: 18px; display: flex; align-items: center; justify-content: center; font-size: 13px; font-weight: 600; {glass_in(th)}">Deny</span>'
            f'<span style="flex: 1; height: 36px; border-radius: 18px; display: flex; align-items: center; justify-content: center; font-size: 13px; font-weight: 600; {glass_prominent(th)}">Allow</span></div></div>')


def composer(running, placeholder=None):
    act = (f'<span style="width: 28px; height: 28px; border-radius: 14px; display: flex; align-items: center; justify-content: center; {glass_in(th)}"><span style="width: 10px; height: 10px; border-radius: 3px; background: {tone(th, "coral")}"></span></span>'
           if running else f'<span style="width: 28px; display: flex; justify-content: center; color: {INK}">{ic("mic", 19, sw=2)}</span>')
    return (f'<div style="margin: 0 10px; height: 40px; border-radius: 20px; display: flex; align-items: center; gap: 6px; padding: 0 5px; {glass(th)}">'
            f'<span style="width: 28px; display: flex; justify-content: center">{ic("plus", 19, sw=2)}</span><span style="flex: 1; font-size: 12.5px; color: {MUT}">{placeholder or ("Queue a message…" if running else "Ask anything…")}</span>{act}</div>')


def phone(label, sub, strip_kind, stream_items, bottom, running=True, bad=False, placeholder=None):
    stream_html = ''.join(stream_items)
    border = f'border: 2px solid {rgba(tone(th, "coral"), 0.8)};' if bad else f'border: 1px solid {t["hair2"]};'
    tag = (f'<span style="font-size: 12px; font-weight: 700; color: {COt}">✕ {label}</span>' if bad else f'<span style="font-size: 12px; font-weight: 700">{label}</span>')
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px">{tag}<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">{sub}</span>'
            f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; {border} padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">'
            f'{nav()}{strip(strip_kind)}<div style="flex: 1; display: flex; flex-direction: column; justify-content: flex-end; gap: 8px; padding: 0 12px; overflow: hidden">{stream_html}</div>{bottom}{composer(running, placeholder)}</div></div>')


IMG = f'<div style="align-self: flex-end; width: 150px; height: 84px; border-radius: 12px; background: #2A2C30; border: 1px solid {t["hair"]}; display: flex; align-items: center; justify-content: center; font-size: 10px; color: {SEC}">screenshot</div>'
user = [IMG, bubble('Workspace folder 504')]
import v2_process as PR
K = 0.86
current = PR.live(th, 'Searching the host folders for the 504', k=K, clock='11:29')
current_e = PR.live(th, 'Searching the host folders for the 504', earlier=18, k=K, clock='11:29')
current_plan = PR.live(th, 'Running the load test at 2000 rps', k=K, clock='11:29', under=plan_card())
done_row = PR.summary(th, 'done', 'Worked for 11m 29s', open_=False, k=K)
answer = f'<p style="margin: 0; font-size: 13px; line-height: 1.5; color: {t["body"]}">The 504 comes from SearchFiles timing out on large folders. I added a 10 s limit and a retry…</p>'
stopped = PR.summary(th, 'stopped', 'Stopped after 2m 10s', open_=False, k=K)

bad_row = card_row(arc(th, 14), 'Working…', '19 steps', f'<span style="{MONO}; font-size: 11px; color: {SEC}">11m 29s</span>{ic("chev_r", 13, SEC, 2.4)}')
bad_strip = (f'<div style="margin: 0 10px; border-radius: 18px; padding: 8px 12px; {glass(th)}"><div style="display: flex; align-items: center; gap: 8px; font-size: 12px">'
             f'<span style="width: 16px; display: flex; justify-content: center">{arc(th, 14)}</span><span style="flex: 1; color: {BL}; font-weight: 600">Working…</span><span style="{MONO}; font-size: 11px; color: {SEC}">1s</span></div></div>')
bad_phone = (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700; color: {COt}">✕ Now in the app</span>'
             f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">Two “Working…”, two clocks (1s vs 11m 29s). The strip clock restarts when you open the chat.</span>'
             f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; border: 2px solid {rgba(tone(th, "coral"), 0.8)}; padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">'
             f'{nav()}{bad_strip}<div style="flex: 1; display: flex; flex-direction: column; justify-content: flex-end; gap: 8px; padding: 0 12px">{"".join(user)}{bad_row}</div>{composer(True)}</div></div>')

panels = [
    bad_phone,
    phone('① Running', 'No top strip. The turn ends in one grey live line: spinner, what the agent is doing in its own words, and the turn clock — like Antigravity desktop.',
          'work', user + [current_e], '', True),
    phone('② Running with a plan', 'Tap the live line: the plan is the first thing under it, then the steps. Closed, only the line shows. No bar, no count elsewhere.',
          'plan', [bubble('Add a rate limiter, then load test.'), current_plan], '', True),
    phone('③ Needs approval', 'The panel above the composer is the only signal: question, command, Deny · Allow. No strip, no divider, no badge, no host line. Typing instead = deny and tell the agent.',
          'ask', [bubble('Add a rate limiter, then load test.'), earlier(6)], dock(), True, placeholder='Or tell the agent what to do instead…'),
    phone('④ Done', 'The live line becomes one grey summary line; the answer follows.',
          'none', user + [done_row, answer], '', False),
]

rules = [
    ('One focus per state', 'Running → the live line at the bottom of the turn. Needs you → the approval panel above the composer. Idle → the composer. Nothing at the top of the screen in any state (如无必要，勿增实体).'),
    ('Live line', 'Spinner + the agent’s own sentence (toolSummary / latest focus) + the turn clock, muted: “Searching the host folders for the 504  11:29”. 13/500 sec. No card, no “Working…” label, no second spinner.'),
    ('One clock', 'Elapsed = now − turn start from the host (trailing group <code>startedAt</code>), on the live line only. Opening a running chat shows 11:29, never 0:01.'),
    ('Plan (TODO)', 'Part of the steps, never a card beside them: a row per item, no box — ✓ done (grey), the current item in ink with a spinner, ○ to do. From the agent’s update_steps; no plan, nothing drawn. One per turn: the latest snapshot, first under the turn’s line once that is opened — the same place and look while the turn runs and after it. No bar or count elsewhere. Finished turns fold it into the summary line (“Worked for 5m 53s · Plan 7/7 ›”).'),
    ('Needs approval', 'v3 approval panel (v2-ios-chat): the question as title, a risk line only when risky, the command whole and wrapped at spaces, Deny · Allow; when the host can remember the answer, “Allow in this chat · Always allow” under them (see v2-ds-approve-scopes). The composer placeholder reads “Or tell the agent what to do instead…”.'),
    ('Done', 'One grey line: “Worked for 11m 29s” ›. No card, no glyph, no counts. Opening it shows one sentence per step (v2-ds-turn-expanded).'),
    ('Stopped / failed', '“Stopped after 2m 10s” (neutral). A failed run: “Failed after …” and the error message the agent wrote; no extra card.'),
    ('Leaving the chat', 'Live Activity / Dynamic Island (iOS) and the ongoing notification (Android) carry the state outside the chat; inside it, nothing is repeated.'),
    ('Motion', 'Live line → summary line: cross-fade 0.2 s, no height jump. Approval panel in/out: sheet spring 0.35 / 0.86 (iOS), defaultSpatial 0.9 / 700 (Android).'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {t["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Turn states</h1>
  <span style="font-size: 15px; color: {SEC}">One focus per state: the live line, the approval panel or the composer. Nothing at the top. iOS shown; Android follows the same rules with M3 components.</span></div>
  <div style="display: flex; gap: 28px; overflow: hidden">{''.join(panels)}</div>
  <div style="max-width: 1340px">{rule_html}</div>
</div>'''
page('v2-ds-turn-states', 'PocketIon v2 · Turn states', body, 1720, 1090, th, bg='#0B0C0E')
print('turn states ok')
