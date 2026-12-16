"""Spec board: queued messages (v3). A message typed while the agent runs is your own bubble at the end of the
chat, dimmed until it is sent. Several stay several: no stack, no "N waiting" pill to expand, no panel."""
import io, contextlib, os
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_screens_b as SB
import v2_process as PR

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
W, H = 390, 844
S = 0.6
Q = SB.QUEUE


def stream(items, bottom=96):
    return (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {bottom}px; display: flex; flex-direction: column; '
            f'justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>')


def screen(items, comp, bottom=96):
    return (f'<div style="width: {W}px; height: {H}px; position: relative; overflow: hidden; background: {t["canvas"]}; color: {INK}; '
            f'font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; line-height: 1.38">'
            + mist(th, 150) + I.nav_chat(th) + stream(items, bottom) + comp + '</div>')


P = lambda x: SB.P(x, 'ios')
live = lambda x, c: SB.toolrow(arc(th, 15), x, '', 'ios', clock=c)
dim = lambda x: SB.queued_bubble(x, 'ios')
cap = SB.queued_caption('ios')
run = [P('Allowed. Running the load test against staging.'), live('Load testing staging at 2000 rps…', '3:02')]

s1 = screen(run, SB.ios_composer(Q[0]), bottom=170)
s2 = screen(run + [dim(Q[0]), cap], I.composer_running(th))
s3 = screen(run + [dim(x) for x in Q] + [cap], I.composer_running(th))
s4 = screen([P('Allowed. Running the load test against staging.')] + [SB.bub(x, 'ios') for x in Q] + [live('Reading your 3 messages…', '3:09')], I.composer_running(th))
s5 = screen([PR.summary(th, 'done', 'Worked for 3m 10s', open_=False), P('Load test passed: p99 3.8 ms at 2000 rps.'),
             SB.bub(Q[0], 'ios'), SB.bub(Q[1], 'ios'), SB.bub(Q[2], 'ios'), live('Rerunning the load test at 1000 rps…', '0:04')], I.composer_running(th))


def board_body(name):
    src = open(os.path.join(os.environ.get('OUT', '.'), name + '.dc.html')).read()
    return src[src.index('</helmet>') + len('</helmet>'):src.rindex('</x-dc>')].strip()


# row 2: long-press · edit · unsend (the real boards)
reedit = screen(run + [dim(Q[0]), dim(Q[2]), cap], SB.ios_composer(Q[1]), bottom=170)
saved = screen(run + [dim(Q[0]), dim(SB.Q_EDITED), dim(Q[2]), cap], I.composer_running(th))


def phone(n, title, see, body):
    w, h = round(W * S), round(H * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 86px"><span style="font-size: 13px; font-weight: 700">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {t["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 28px; align-self: center; margin-top: 60px; color: {MUT}">'
         f'<svg width="28" height="16" viewBox="0 0 28 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h22M18 2l6 6-6 6"/></svg></div>')
steps = [('①', 'Type while it runs', 'The placeholder says what Send will do: “Queue for after this turn…”.', s1),
         ('②', 'Send = queue', 'Your bubble appears where it will stay — at the end, dimmed. “Sends after this turn · Send now”.', s2),
         ('③', 'Several', 'Each one is its own bubble, in order, readable. No stack, no “2 waiting” to expand, no counter.', s3),
         ('④', 'Send now (optional)', 'All of them go now and turn white in place; the agent reads them at its next step.', s4),
         ('⑤', 'Or: turn ends', 'They go out together, in order, turning white in place; the next turn starts under them.', s5)]
steps2 = [('⑥', 'Long-press (or tap) one', 'It lifts, the rest blurs. Two actions for an unsent message: Edit · Unsend.', board_body('v2-ios-queued-menu')),
          ('⑦', 'Edit — in place', 'The bubble keeps its slot (outlined). The composer holds its text: “Editing queued message ✕”. The queue waits.', board_body('v2-ios-queued-edit')),
          ('⑧', '✓ saves it', 'Back in the same slot, same order, dimmed again. ✕ = no change. Empty + ✓ = Unsend.', saved),
          ('⑨', 'Unsend', 'The bubble goes; its slot says “Unsent · Re-edit” until the turn ends. Nothing of it is sent.', board_body('v2-ios-queued-unsent')),
          ('⑩', 'Re-edit', 'The text comes back into the composer. Send = queue it again (at the end), or clear it.', reedit)]
row = ARROW.join(phone(*x) for x in steps)
row2 = ARROW.join(phone(*x) for x in steps2)

rules = [('Where', 'Where it will end up: your own bubble at the end of the chat, dimmed until it is sent. No panel, stack or counter.'),
         ('When', 'After this turn, all together, in order. “Send now” in the caption under the last bubble: they go now, the agent reads them at its next step; the current step is not cut.'),
         ('Long-press (or tap)', 'A queued bubble opens its menu: Edit · Unsend. Nothing else — a queue action (Send now) lives in the caption, not in every bubble.'),
         ('Edit', 'In place: the bubble keeps its slot and order. The composer shows “Editing queued message ✕”, Send becomes ✓. The queue waits until you save or cancel. Empty + ✓ = Unsend.'),
         ('Unsend', 'Removes it from the queue; its slot says “Unsent · Re-edit” until the turn ends (like 撤回 · 重新编辑). Re-edit puts the text back into the composer — added under a draft, never over it.'),
         ('Stop', 'Stops the turn and sends what is queued next — type, then Stop = “stop and do this instead”. Unsend one first to hold it back.'),
         ('Needs you · Offline', 'The approval panel keeps the bottom slot; queued bubbles wait above it. Offline: “Sends when MacBook Pro is back”.')]
compare = [('Same as Claude', 'A queued message is your own message in the chat, grey until it is read; it can be taken back to edit; after Stop it is sent next; “Send now”.'),
           ('Better than Claude', 'Claude’s iOS app stacks several into one bubble (“2 waiting · Waiting for Claude to read this”) that you open to read, and the terminal takes all of them back at once (↑). Here several stay several, and each one is edited in its own slot.')]
lst = lambda xs: ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in xs)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Queued messages</h1>
  <span style="font-size: 15px; color: {SEC}">A message typed while the agent runs is just your message, waiting in place. Nothing to manage.</span></div>
  <div style="display: flex; gap: 12px; align-items: flex-start">{row}</div>
  <div style="display: flex; gap: 12px; align-items: flex-start">{row2}</div>
  <div style="display: flex; gap: 48px; max-width: 1460px">
    <div style="flex: 1.2; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst(rules)}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Compared with Claude</div>{lst(compare)}</div>
  </div>
</div>'''
page('v2-ds-queue', 'PocketIon v3 · Queued messages', body, 1560, 1860, th, bg='#0B0C0E')
print('queue ok')
