"""Behaviour and words: from a tap to its result, and what the app says.
Every word on this board is in specs/ue/ue-spec.json; docs/ue/STANDARD.md says the same as text."""
import contextlib
import io
from v2common import *
from v2spec import UE
with contextlib.redirect_stdout(io.StringIO()):
    import v2_standard as ST
    import v2_parts as PT
import v2_pages as P
from v2_pages import D

SEC, INK, BODY, HAIR, LINE = D['sec'], D['ink'], D['body'], D['hair'], D['hair2']
h2, t, split, col, row_ = ST.h2, T['dark'], PT.split, PT.col, PT.row_
half = lambda title, note, body: f'<div style="width: 786px">{h2(title, note)}{body}</div>'
tonal = lambda x, st='': f'<span style="height: 36px; padding: 0 16px; border-radius: 18px; background: {rgba(INK, 0.12)}; font-size: 15px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 8px; box-sizing: border-box; {st}">{x}</span>'


def timeline():
    w = UE['wait']
    ms = lambda n: f'{n} ms' if n < 1000 else f'{n // 1000} s'
    ring = arc('dark', 16)
    say = f'<span style="font-size: 13px; color: {SEC}">Connecting to MacBook Pro</span>'
    pics = {'press': tonal('Retry', f'width: 92px; transform: scale({UE["press"]["button"][1]}); opacity: {UE["press"]["button"][2]}'), 'show': tonal(ring, 'width: 92px'), 'say': col(tonal(ring, 'width: 92px') + say, 12, 'align-items: center'),
            'wayOut': col(row_(ring + say, 8) + tonal('Cancel', 'width: 92px'), 12, 'align-items: center')}
    cells = [('0', 'The tap', 'It counts at once. What can be done on the phone is done now.', tonal('Retry', 'width: 92px'))] + [(ms(w[k][0]), w[k][2], w[k][3], pics[k]) for k in ('press', 'show', 'say', 'wayOut')]
    return ('<div style="display: grid; grid-template-columns: repeat(5, 1fr); gap: 20px">' + ''.join(
        f'<div style="display: flex; flex-direction: column; gap: 14px"><div style="height: 132px; border-radius: 22px; background: {t["card"]}; border: 1px solid {HAIR}; box-sizing: border-box; display: flex; align-items: center; justify-content: center">{p}</div>'
        f'<div style="display: flex; align-items: center; gap: 10px"><span style="{MONO}; font-size: 15px; font-weight: 600; color: {tone("dark", "blue")}">{a}</span><span style="flex: 1; height: 1px; background: {LINE}"></span></div>'
        f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 15px; font-weight: 700">{b}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{c}</span></div></div>' for a, b, c, p in cells)
        + f'</div><div style="padding-top: 20px; font-size: 13px; color: {SEC}">{w["hold"][2]}: {w["hold"][0]} ms. {w["hold"][3]} A toast stays {UE["toast"]["plain"] // 1000} s, with a button {UE["toast"]["withAction"] // 1000} s.</div>')


def nothing():
    c = lambda b, a, s, btn: f'<div style="flex: 1; border-radius: 22px; background: {t["card"]}; border: 1px solid {HAIR}; box-sizing: border-box; padding: 24px 20px; display: flex; flex-direction: column; align-items: center; gap: 6px; text-align: center">{b}<span style="font-size: 16px; font-weight: 600; padding-top: 4px">{a}</span><span style="font-size: 13px; line-height: 19px; color: {SEC}">{s}</span><span style="padding-top: 6px">{tonal(btn)}</span></div>'
    return row_(c(badge('dark', 'neutral', 'bolt'), 'No automations yet', 'A prompt that runs on a schedule shows up here', 'New automation') + c(badge('dark', 'neutral', 'folder'), 'No matches for “limiter”', 'Only titles are searched', 'Clear search')
                + c(badge('dark', 'coral', 'cloud'), 'Couldn’t load artifacts', 'MacBook Pro is offline', 'Retry'), 20, 'align-items: stretch')


def board():
    r, w, tm = UE['result'], UE['words'], UE['time']
    things = P.table(['Say', '说', 'It is', 'Not'], [(x['en'], f'<span style="font-size: 14px; font-weight: 600; color: {INK}">{x["zh"]}</span>', x['is'], f'<span style="color: {SEC}">{x["not"]}</span>') for x in w['things']], ['18%', '16%', '34%', '32%'])
    fixed = P.table(['Button, state', '', 'When', 'Not'], [(a, f'<span style="font-size: 14px; font-weight: 600; color: {INK}">{b}</span>', c, f'<span style="color: {SEC}">{d}</span>') for a, b, c, d in list(w['fixed'].values())[:18]], ['26%', '20%', '33%', '21%'])
    every = len(w['fixed']) + len(w['patterns']) + len(w['counts'])
    time = P.table(['Where', 'English', '中文'], [(a, f'<span style="color: {INK}">{b}</span>', f'<span style="color: {INK if c != "the same" else SEC}">{c}</span>') for a, b, c in tm['rules']], ['22%', '39%', '39%'])
    two = lambda rows, a='28%', b='72%': P.table(['', ''], [tuple(x) for x in rows], [a, b])
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 56px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Behaviour and words</h1>
  <span style="font-size: 15px; color: {SEC}">Every tap goes the same way: it answers, it waits quietly, it says how it went. The same words for the same things.</span></div>
  <div>{h2("From a tap to its result")}{timeline()}</div>
  {split(half("How it went", "The place itself says it first. A toast only if it can’t.", P.table(r["columns"], r["rows"], ["32%", "50%", "18%"])), half("Ask first, or undo", "Asking is the exception.", P.table(["When", "What", "For example"], UE["ask"], ["30%", "38%", "32%"])))}
  {split(half("Under the finger", UE["touch"]["note"], P.table(UE["touch"]["columns"], UE["touch"]["rows"], ["34%", "18%", "30%", "18%"])), half("Gestures", "The platform’s own, with their usual meaning.", two(UE["gesture"])))}
  <div>{h2("Nothing here, or it failed", "One line that says it, one that says what to do, one button.")}{nothing()}</div>
  <div>{h2("Words", "One word for one thing. The first list is Antigravity’s own vocabulary, the second the words used most. All " + str(every) + " are in STANDARD.md, under Words.")}{split(f'<div style="width: 786px">{things}<div style="height: 28px"></div>{two(w["rules"], "18%", "82%")}</div>', f'<div style="width: 786px">{fixed}</div>')}</div>
  {split(half("Time and numbers", tm["note"], time), half("For everyone", "Part of every design, not a step after it.", two(UE["access"], "20%", "80%")))}
</div>"""


if __name__ == '__main__':
    page('v2-ds-interaction', 'PocketIon v8 · Behaviour and words', board(), 1720, 3236, 'dark', bg='#0B0C0E')
    print('interaction ok')
