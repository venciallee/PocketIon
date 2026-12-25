"""Spec board: v3 flow — one task from the phone, start to finish. One focus per screen, one action per step.

Reuses the real boards (read from OUT, so run it after the other generators) and draws the done state here."""
import io, contextlib, os, re
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_screens_b as SB
import v2_process as PR
import v2_approval as AP

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
W, H = 390, 844
S = 0.6
OUT = os.environ.get('OUT', '.')


def board_body(name):
    """The phone body of an already generated board (the 390×844 root div inside <x-dc>)."""
    src = open(os.path.join(OUT, name + '.dc.html')).read()
    a = src.index('</helmet>') + len('</helmet>')
    b = src.rindex('</x-dc>')
    return src[a:b].strip()


def done_body():
    act = lambda g, lab: f'<span role="button" aria-label="{lab}" style="width: 32px; height: 32px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic(g, 16)}</span>'
    items = [f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px; line-height: 1.4">Add a token-bucket limiter to POST /transfers. Per tenant, p99 under 5 ms.</div>',
             PR.summary(th, 'done', 'Worked for 6m 12s', open_=False),
             f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {BODY}">Done. Each tenant gets its own bucket in Redis; p99 stays under 4.6 ms at 2000 rps. PR #42 is open.</p>',
             f'<div style="display: flex; gap: 4px; margin: -4px 0 0 -6px">{act("copy", "Copy")}{act("branch", "Fork")}{act("thumb_up", "Good")}{act("thumb_down", "Bad")}</div>']
    stream = (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 96px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>')
    comp = (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {MUT}">Reply…</span>'
            f'<span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic("mic", 21)}</span></div>')
    return (f'<div style="width: {W}px; height: {H}px; position: relative; overflow: hidden; background: {t["canvas"]}; color: {INK}; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; line-height: 1.38">'
            + mist(th, 150) + I.nav_chat(th) + stream + comp + '</div>')


def asks_body():
    """One question with one answer, inside the same task. Several questions with several answers: v2-ios-ask-question."""
    opts = [('Redis', 'Shared across pods; we already run it for sessions.', True), ('In-memory', 'Simplest, but limits drift when pods scale.', False),
            ('Postgres', 'Durable, but adds a write per request.', False)]
    items = [SB.bub('Add a token-bucket limiter to POST /transfers.', 'ios'), SB.P('The plan is approved. One decision before I write the store:', 'ios')]
    return (f'<div style="width: {W}px; height: {H}px; position: relative; overflow: hidden; background: {t["canvas"]}; color: {INK}; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; line-height: 1.38">'
            + mist(th, 150) + I.nav_chat(th) + SB.stream(items, 'ios', bottom=440) + AP.question_panel(th, 'ios', 'Where should per-tenant limits live?', opts)
            + I.composer_running(th, AP.QUESTION_PLACEHOLDER) + '</div>')


def phone(n, title, see, do, body):
    w, h = round(W * S), round(H * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 70px"><span style="font-size: 13px; font-weight: 700">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {t["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0">{body}</div></div>'
            f'<div style="align-self: flex-start; height: 30px; padding: 0 12px; border-radius: 15px; background: {rgba(INK, 0.1)}; display: flex; align-items: center; font-size: 12.5px; font-weight: 600">{do}</div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 28px; align-self: center; margin-top: 20px; color: {MUT}">'
         f'<svg width="28" height="16" viewBox="0 0 28 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h22M18 2l6 6-6 6"/></svg></div>')

steps = [
    ('①', 'Home', 'One row says what needs you. Nothing else competes.', 'Tap the row', board_body('v2-ios-home')),
    ('②', 'Needs you', 'The question, what it touches, Deny · Allow — right above the composer.', 'Allow  ·  or type what to do instead', board_body('v2-ios-chat')),
    ('③', 'Running', 'One live line with the clock; tapped, the plan and the steps are under it. Nothing to do.', 'Watch, or leave — it keeps going', board_body('v2-ios-steps-plan')),
    ('④', 'It asks', 'One question in the same place as the approval. Its pick is first.', 'Pick · Submit  ·  or type your own', asks_body()),
    ('⑤', 'Done', '“Worked for 6m ›” folds the work. The answer and its actions.', 'Read · reply', done_body()),
]
row = ARROW.join(phone(*s) for s in steps)

zones = [('Top · where you are', 'Title, host · branch, changes. Navigation only — never status.'),
         ('Middle · what happened', 'The answer in ink; the work as grey sentences; one live line while it runs.'),
         ('Bottom · what needs you', 'One panel above the composer, in thumb reach, one at a time (“1 of 3”). Then the composer.')]
rules = [('One question per screen', 'What is it doing? (live line) · Does it need me? (panel) · What can I say? (composer).'),
         ('One tap per decision', 'Allow, Submit, Approve all. No confirm sheet, Face ID, details step or toast.'),
         ('Typing always works', 'Waiting → it answers or redirects. Running → it queues. Idle → it starts the next turn.'),
         ('Leaving never cancels', 'The agent keeps going; Home, the notification and the Live Activity say when it needs you.')]
lst = lambda xs: ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 190px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in xs)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v3 · Flow</h1>
  <span style="font-size: 15px; color: {SEC}">One task from the phone, start to finish. Each screen has one focus and asks for at most one action — 交互动线、重点、简洁、易用、好理解.</span></div>
  <div style="display: flex; gap: 12px; align-items: flex-start">{row}</div>
  <div style="display: flex; gap: 48px; max-width: 1460px">
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Where things are (eyes top → bottom, thumb at the bottom)</div>{lst(zones)}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules of the flow</div>{lst(rules)}</div>
  </div>
</div>'''
page('v2-ds-flow', 'PocketIon v3 · Flow', body, 1560, 1060, th, bg='#0B0C0E')
print('flow ok')
