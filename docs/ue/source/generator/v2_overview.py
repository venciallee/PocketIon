"""The newest design on one board: every area with its main states, iPhone and Android side by side. Made from the boards themselves,
so it is always as new as they are. Runs last."""
import os
from v2common import *
import v2_pages as P

OUT = os.environ.get('OUT', '.')
D = T['dark']
S = 0.5
ROWS = [
    ('Start', 'From the first launch to signed in.', [('welcome', 'First launch'), ('welcome-connect', 'Choose how'), ('qr-scan', 'Scan the code'), ('signin-opening', 'Opening Google'), ('signin-done', 'Signed in'), ('home', 'Home, one thing waiting')]),
    ('Home', 'What needs you, what is new, what runs.', [('home-unread', 'Three lists'), ('home-running', 'Many of each'), ('review-asks', 'Approving all'), ('home-unread-sheet', 'All of a list'), ('context-menu', 'Long-press a row'), ('drawer-pinned', 'Sidebar')]),
    ('Conversation', 'One line of work, then the answer.', [('chat-type-running', 'Running'), ('chat-type-done', 'Done'), ('chat-type-open', 'The work, opened'), ('steps-rail-running', 'Its steps'), ('chat-type-report-2', 'A long answer'), ('table-groups', 'A table')]),
    ('Composer and approvals', 'One row that never moves; one question at a time.', [('typing', 'Typing'), ('voice', 'Speaking'), ('composer-mention', '@'), ('slash', '/'), ('queued', 'Queued'), ('chat', 'Needs your OK')]),
    ('Popups', 'One frame for all of them.', [('sheet-search', 'Search'), ('branch-picker', 'Branch'), ('activity', 'Background tasks'), ('artifacts', 'Artifacts'), (('sheet-model', 'model'), 'Model'), ('alert', 'Confirm')]),
    ('Automations and settings', 'Lists, forms and one sentence.', [('automations', 'Automations'), ('automation-detail', 'One of them'), ('automation-prompt', 'In one sentence'), ('plugins', 'Plugins'), (('settings-3', 'settings'), 'Settings'), ('feedback-sheet', 'Feedback')]),
    ('Outside the app', 'Dynamic Island, Lock Screen, Live Updates.', [('live-needs', 'Needs you'), ('live-unread', 'Unread'), ('live-lock', 'Lock Screen')]),
]
WATCH = [('home', 'Home'), ('voice', 'Hold to speak'), ('chat', 'Working'), ('chat-latest', 'The newest turn'), ('approve', 'Hold to approve'), ('question', 'A question'), ('home-all-hosts', 'All computers'), ('home-no-iphone', 'No iPhone')]


def body(name):
    s = open(os.path.join(OUT, name + '.dc.html')).read()
    return s[s.index('</helmet>') + 9:s.rindex('</x-dc>')].strip()


cap = lambda x: f'<span style="font-size: 15px; font-weight: 600; color: {D["body"]}">{x}</span>'
head = lambda a, b: f'<div style="display: flex; align-items: baseline; gap: 14px"><h2 style="margin: 0; font-size: 26px; font-weight: 700">{a}</h2><span style="font-size: 16px; color: {D["sec"]}">{b}</span></div>'


def pair(state, title):
    i, a = state if isinstance(state, tuple) else (state, state)
    both = P.phone(body(f'v2-ios-{i}'), [], '', S, 'dark') + P.phone(body(f'v2-and-{a}'), [], '', S, 'dark', P.AW, P.AH, P.AF, 16)
    return f'<div style="display: flex; flex-direction: column; gap: 12px">{cap(title)}<div style="display: flex; gap: 10px; align-items: flex-start">{both}</div></div>'


rows = ''.join(f'<section style="display: flex; flex-direction: column; gap: 20px">{head(t, s)}<div style="display: flex; gap: 40px">{"".join(pair(*x) for x in st)}</div></section>' for t, s, st in ROWS)
wrist = ''.join(f'<div style="display: flex; flex-direction: column; gap: 12px">{cap(t)}<div style="position: relative; width: 208px; height: 248px; border-radius: 42px; overflow: hidden; border: 1px solid {D["hair2"]}">{body("v2-watch-" + n)}</div></div>' for n, t in WATCH)
page('v2-ds-overview', 'PocketIon · The newest design', f'''
<div style="position: absolute; inset: 0; padding: 56px; box-sizing: border-box; display: flex; flex-direction: column; gap: 64px; color: {D['ink']}">
  <header style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 40px; font-weight: 700; letter-spacing: -0.02em">PocketIon, the newest design</h1>
  <span style="font-size: 18px; color: {D['sec']}">iPhone on the left, Android on the right of each pair. Made from the boards themselves, so it is never behind them.</span></header>
  {rows}
  <section style="display: flex; flex-direction: column; gap: 20px">{head('Apple Watch', 'Look, speak, approve.')}<div style="display: flex; gap: 40px">{wrist}</div></section>
</div>''', 2864, 4880, 'dark', bg='#0B0C0E')
