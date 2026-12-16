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
    if kind == 'none':
        return ''
    if kind == 'work':
        lead, title, detail, bar = spinner(), '<b style="font-weight: 600">Working…</b>', 'Searching host folders', ''
    elif kind == 'plan':
        lead, title, detail = spinner(), '<b style="font-weight: 600">Running</b>', '4 of 7 done · load test'
        bar = f'<div style="margin-top: 6px">{seg(th, 4, 7, "blue", h=3, gap=3)}</div>'
    else:
        lead, title, detail = dot(AM, 8), f'<b style="font-weight: 600; color: {AMt}">Needs approval</b>', '4 of 7 done'
        bar = f'<div style="margin-top: 6px">{seg(th, 4, 7, "amber", h=3, gap=3)}</div>'
    return (f'<div style="margin: 0 10px; border-radius: 18px; padding: 8px 12px; {glass(th)}">'
            f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12px"><span style="width: 16px; display: flex; justify-content: center">{lead}</span>'
            f'<span style="flex: 1; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}<span style="color: {SEC}"> · {detail}</span></span>'
            f'<span style="{MONO}; font-size: 11px; color: {SEC}">11:29</span></div>{bar}</div>')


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
    return f'<div style="display: flex; align-items: center; gap: 6px; padding: 0 4px; font-size: 12px; font-weight: 600; color: {SEC}">{ic("history", 13, SEC)}{n} earlier steps{ic("chev_r", 12, SEC, 2.4)}</div>'


def plan_card():
    rows = [('done', 'Read router and middleware'), ('done', 'Add token bucket'), ('done', 'Wire into /transfers'), ('done', 'Tests with -race'), ('run', 'Load test at 2000 rps'), ('todo', 'Open PR')]
    mk = {'done': ic('check', 12, tone(th, 'emerald'), 2.8), 'run': arc(th, 11), 'todo': f'<span style="width: 9px; height: 9px; border-radius: 5px; border: 1.5px solid {MUT}"></span>'}
    body = ''.join(f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12px; {"font-weight: 600;" if k == "run" else ""} color: {INK if k != "todo" else SEC}"><span style="width: 14px; display: flex; justify-content: center">{mk[k]}</span>{s}</div>' for k, s in rows)
    return f'<div style="border-radius: 14px; background: {t["card"]}; border: 1px solid {t["hair"]}; padding: 10px 12px; display: flex; flex-direction: column; gap: 5px"><div style="display: flex; justify-content: space-between; font-size: 12px"><b>Plan</b><span style="color: {SEC}">Open</span></div>{body}</div>'


def dock():
    return (f'<div style="margin: 0 10px; border-radius: 22px; padding: 10px; display: flex; flex-direction: column; gap: 8px; {glass(th, True)}">'
            f'<div style="display: flex; align-items: center; gap: 8px">{badge(th, "amber", "terminal", 28, 24, 13)}<span style="flex: 1; font-size: 12.5px; font-weight: 600">Run this command?</span><span style="font-size: 11px; color: {SEC}">Details</span></div>'
            f'<code style="display: block; {MONO}; font-size: 10.5px; color: {t["body"]}; background: {t["code"]}; border-radius: 8px; padding: 6px 8px">vegeta attack -rate=2000/s</code>'
            f'<div style="display: flex; gap: 6px"><span style="width: 70px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; font-size: 13px; font-weight: 600; {glass_in(th)}">Deny</span>'
            f'<span style="flex: 1; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; font-size: 13px; font-weight: 600; {glass_prominent(th)}">Allow</span></div></div>')


def composer(running):
    act = (f'<span style="width: 30px; height: 30px; border-radius: 15px; display: flex; align-items: center; justify-content: center; {glass_in(th)}"><span style="width: 10px; height: 10px; border-radius: 3px; background: {tone(th, "coral")}"></span></span>'
           if running else f'<span style="width: 30px; display: flex; justify-content: center; color: {SEC}">{ic("mic", 16)}</span>')
    return (f'<div style="margin: 0 10px; height: 40px; border-radius: 20px; display: flex; align-items: center; gap: 6px; padding: 0 5px 0 10px; {glass(th)}">'
            f'{ic("plus", 16)}<span style="flex: 1; font-size: 12.5px; color: {MUT}">{"Queue a message…" if running else "Ask anything…"}</span>{act}</div>')


def phone(label, sub, strip_kind, stream_items, bottom, running=True, bad=False):
    stream_html = ''.join(stream_items)
    border = f'border: 2px solid {rgba(tone(th, "coral"), 0.8)};' if bad else f'border: 1px solid {t["hair2"]};'
    tag = (f'<span style="font-size: 12px; font-weight: 700; color: {COt}">✕ {label}</span>' if bad else f'<span style="font-size: 12px; font-weight: 700">{label}</span>')
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px">{tag}<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">{sub}</span>'
            f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; {border} padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">'
            f'{nav()}{strip(strip_kind)}<div style="flex: 1; display: flex; flex-direction: column; justify-content: flex-end; gap: 8px; padding: 0 12px; overflow: hidden">{stream_html}</div>{bottom}{composer(running)}</div></div>')


IMG = f'<div style="align-self: flex-end; width: 150px; height: 84px; border-radius: 12px; background: #2A2C30; border: 1px solid {t["hair"]}; display: flex; align-items: center; justify-content: center; font-size: 10px; color: {SEC}">screenshot</div>'
user = [IMG, bubble('Workspace folder 504')]
current = card_row(arc(th, 14), 'Searching host folders', 'search_files · ~/workspace', '', True)
done_row = card_row(ic('check', 15, SEC, 2.6), 'Worked for 11m 29s', '19 steps · 3 files changed', ic('chev_r', 13, SEC, 2.4))
answer = f'<p style="margin: 0; font-size: 13px; line-height: 1.45; color: {t["body"]}">The 504 comes from SearchFiles timing out on large folders. I added a 10 s limit and a retry…</p>'
stopped = card_row(f'<span style="width: 10px; height: 10px; border-radius: 2px; background: {SEC}"></span>', 'Stopped after 2m 10s', '6 steps · stopped by you', ic('chev_r', 13, SEC, 2.4))

bad_row = card_row(arc(th, 14), 'Working…', '19 steps', f'<span style="{MONO}; font-size: 11px; color: {SEC}">11m 29s</span>{ic("chev_r", 13, SEC, 2.4)}')
bad_strip = (f'<div style="margin: 0 10px; border-radius: 18px; padding: 8px 12px; {glass(th)}"><div style="display: flex; align-items: center; gap: 8px; font-size: 12px">'
             f'<span style="width: 16px; display: flex; justify-content: center">{arc(th, 14)}</span><span style="flex: 1; color: {BL}; font-weight: 600">Working…</span><span style="{MONO}; font-size: 11px; color: {SEC}">1s</span></div></div>')
bad_phone = (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700; color: {COt}">✕ Now in the app</span>'
             f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">Two “Working…”, two clocks (1s vs 11m 29s). The strip clock restarts when you open the chat.</span>'
             f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; border: 2px solid {rgba(tone(th, "coral"), 0.8)}; padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">'
             f'{nav()}{bad_strip}<div style="flex: 1; display: flex; flex-direction: column; justify-content: flex-end; gap: 8px; padding: 0 12px">{"".join(user)}{bad_row}</div>{composer(True)}</div></div>')

panels = [
    bad_phone,
    phone('① Running, no plan', 'The strip is the only “Working…”: current activity + one clock from the turn start. The stream shows the step that is running now.',
          'work', user + [earlier(18), current], '', True),
    phone('② Running with a plan', 'Segments only in the strip. The plan card is the checklist, with no second bar or count.',
          'plan', [bubble('Add a rate limiter, then load test.'), plan_card(), current.replace('Searching host folders', 'Load test at 2000 rps').replace('search_files · ~/workspace', 'run_command · vegeta attack')], '', True),
    phone('③ Needs approval', 'Strip turns amber, the ask docks above the composer. Nothing else in the stream changes.',
          'ask', [bubble('Add a rate limiter, then load test.'), earlier(6)], dock(), True),
    phone('④ Done', 'Strip slides away. The turn collapses into one summary row; the answer follows.',
          'none', user + [done_row, answer], '', False),
]

rules = [
    ('One live indicator', 'Only the top strip says “Working…” / “Running” / “Needs approval”. Stream rows and the inline working indicator never repeat it.'),
    ('One clock', 'Elapsed = now − turn start from the host (trailing group <code>startedAt</code>). Opening a running chat shows 11:29, never 0:01. No clock inside the stream.'),
    ('Strip detail', 'Current activity from the host (<code>latestFocus</code>, e.g. “Searching host folders”). If the host gives none, show only the title and clock.'),
    ('Running stream', '“N earlier steps ›” (tap = expand every step) + the step that is running now, as a normal step row with a spinner. Same row style as finished steps.'),
    ('Done', 'One row: ✓ “Worked for 11m 29s” · “19 steps · 3 files changed” ›. No magnifying glass. Expanding shows the step rows (Thought, Explored, Edited, Terminal…).'),
    ('Stopped / failed', '“Stopped after 2m 10s” (neutral). A failed run keeps its error card with Retry; the summary row says “Failed after …”.'),
    ('Before the first step', 'Strip only (“Working…” + clock). No empty card, no inline indicator.'),
    ('Motion', 'Strip in/out: sheet spring 0.35 / 0.86 (iOS), defaultSpatial 0.9 / 700 (Android). Running row → summary row: cross-fade 0.2 s, no height jump.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {t["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Turn states</h1>
  <span style="font-size: 15px; color: {SEC}">One live indicator and one clock per conversation. iOS shown; Android follows the same rules with M3 components.</span></div>
  <div style="display: flex; gap: 28px; overflow: hidden">{''.join(panels)}</div>
  <div style="max-width: 1340px">{rule_html}</div>
</div>'''
page('v2-ds-turn-states', 'PocketIon v2 · Turn states', body, 1720, 1090, th, bg='#0B0C0E')
print('turn states ok')
