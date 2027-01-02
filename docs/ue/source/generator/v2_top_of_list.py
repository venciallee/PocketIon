"""The two ends of a conversation, and pull to refresh on Home. Above the oldest message only what is older, under the newest
only its computer: each has one place, 44 high, whether something is in it or not, so nothing moves the text. A ring says it
works, words come after 2 s, what can be done is a button. Synthetic text only."""
from v2common import *
from v2spec import UE
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_chat_type as CT
    import v2_ios as I
    import v2_android as A
    import v2_home_unread as HU

D = T['dark']
W, H = 1720, 5664
PC = 'MacBook Pro'


def pill(th, plat, inner, act=False, color=None):
    """30 high on iPhone, 34 on Android, in a place of 44 that is always there: nothing below it moves when the state changes."""
    t, h = T[th], 30 if plat == 'ios' else 34
    c = color or (t['ink'] if act else t['sec'])
    return (f'<{"button" if act else "span"} style="height: {h}px; padding: 0 12px; box-sizing: border-box; border-radius: {h // 2}px; display: inline-flex; align-items: center; gap: 6px; font-size: {13 if plat == "ios" else 14}px; line-height: 18px; font-weight: 500; color: {c}; '
            f'background: {rgba(t["ink"], 0.06 if th == "light" else 0.10)}; white-space: nowrap">{inner}</{"button" if act else "span"}>')


ring = lambda th: arc(th, 14, 1.8, T[th]['sec'])
STATES = [
    ('It works', 'From 300 ms on. A ring, no word.', lambda th, p: ring(th)),
    ('For more than 2 s', 'Now it says what it does.', lambda th, p: pill(th, p, ring(th) + 'Getting earlier messages')),
    ('For more than 10 s', 'It goes on, and says why it takes long.', lambda th, p: pill(th, p, ring(th) + 'Slow connection')),
    ('Stopped, there is more', 'A tap goes on. Scrolling up does it too.', lambda th, p: pill(th, p, ic('up', 13, T[th]['ink'], 2.2) + 'Earlier messages', True)),
    ('It failed', 'What it was, and Retry in one tap.', lambda th, p: pill(th, p, f'<span style="color: {tone(th, "coral", True)}">Couldn’t load earlier messages</span>· Retry', True)),
    ('Its computer can’t be reached', 'What the phone has stays. Nothing to tap, so no capsule.', lambda th, p: f'<span style="font-size: {13 if p == "ios" else 14}px; line-height: 18px; color: {T[th]["muted"]}">Earlier messages aren’t on this phone</span>'),
    ('The beginning', 'Two lines and a word. No capsule.', lambda th, p: f'<span style="flex: 1; height: 1px; background: {T[th]["hair"]}"></span><span style="font-size: {12}px; line-height: 16px; color: {T[th]["muted"]}">Beginning</span><span style="flex: 1; height: 1px; background: {T[th]["hair"]}"></span>'),
]


def crop(th, plat, html, h=300, w=228, y=0):
    pw, ph, fam, fs = (390, 844, 'Inter, system-ui, sans-serif', 15) if plat == 'ios' else (412, 915, 'Roboto, Inter, system-ui, sans-serif', 16)
    s = w / pw
    return (f'<div style="width: {w}px; height: {h}px; border-radius: 26px 26px 12px 12px; overflow: hidden; position: relative; background: {T[th]["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box">'
            f'<div style="position: absolute; left: 0; top: {-round(y * s)}px; width: {pw}px; height: {ph}px; transform: scale({s:.4f}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; line-height: 1.38; color: {T[th]["ink"]}">{html}</div></div>')


def cell(title, see, body):
    return (f'<div style="display: flex; flex-direction: column; gap: 10px; width: 228px"><div style="min-height: 58px"><div style="font-size: 13px; line-height: 18px; font-weight: 700">{title}</div>'
            f'<div style="font-size: 12px; line-height: 17px; color: {D["sec"]}">{see}</div></div>{body}</div>')


def history(th, plat, state):
    k = CT.Chat(th, plat)
    top_ = f'<div style="height: 44px; flex: none; display: flex; align-items: center; justify-content: center; gap: 8px">{state(th, plat)}</div>'
    inner = top_ + CT.prev(k, 'en') + CT.done_items(k, 'en')
    return CT.ios_screen(th, inner, top=112) if plat == 'ios' else CT.and_screen(inner, top=116)


# ---------------------------------------------------------------- the end
AGO = ' · last synced 1h ago'
off = lambda th, p='ios': dot(tone(th, 'coral'), 8 if p == 'and' else 7)
retry = lambda th, x='Retry': f'<button style="height: 44px; margin: 0 -8px; padding: 0 8px; font-size: inherit; font-weight: 600; color: {T[th]["ink"]}">{x}</button>'
ENDS = [
    ('Online', 'Nothing. That is normal.', lambda th, p: ''),
    ('Trying', 'The ring from 300 ms on, the words after 2 s.', lambda th, p: f'{ring(th)}<span>Reconnecting to {PC}{AGO}</span>'),
    ('It can’t be reached', 'It goes on trying by itself.', lambda th, p: f'{off(th, p)}<span>{PC} is offline{AGO}</span>'),
    ('It is back', 'The newest messages come in right above.', lambda th, p: f'{ring(th)}<span>Syncing</span>'),
    ('For more than 10 s', 'Why, and Retry in one tap.', lambda th, p: f'{ring(th)}<span>Slow connection</span>{retry(th)}'),
    ('The phone has no internet', 'Then it isn’t the computer.', lambda th, p: f'{off(th, p)}<span>No internet connection{AGO}</span>'),
    ('The sign-in has ended', 'What you can do about it.', lambda th, p: f'{off(th, p)}<span>Sign in needed</span>{retry(th, "Sign in to Google")}'),
]


def end(th, plat, state):
    """Under the newest message: what its computer is doing. One line, at the left like the text."""
    return (f'<div style="height: 44px; flex: none; display: flex; align-items: center; gap: 8px; font-size: {13 if plat == "ios" else 14}px; line-height: 18px; color: {T[th]["muted"]}; white-space: nowrap">{ENDS[state][2](th, plat) if state is not None else ""}</div>')


def screen(th, plat, inner, state=0, queue=False, top=None, title='Fix limiter race'):
    """A conversation with its two ends. state: what stands at the end."""
    ph = 'Queue a message for when it’s back' if queue else 'Reply…'
    inner += end(th, plat, state)
    if plat == 'ios':
        comp = I.composer_running(th, ph).replace(CT.LT.STOP(th), CT.MIC(th)).replace(f'>{ph}<', f'><span style="font-size: 15px; letter-spacing: -0.02em">{ph}</span><' if queue else f'>{ph}<')
        return CT.bars(mist(th, 150) + I.nav_chat(th, title) + f'<div style="position: absolute; left: 16px; right: 16px; {f"top: {top}px" if top else "top: 100px; justify-content: flex-end"}; bottom: 82px; display: flex; flex-direction: column; overflow: hidden">{inner}</div>' + comp)
    return (CT.LT.and_top().replace('Add rate limiter', title) + f'<div style="position: absolute; left: 16px; right: 16px; {f"top: {top}px" if top else "top: 112px; justify-content: flex-end"}; bottom: 84px; display: flex; flex-direction: column; overflow: hidden">{inner}</div>' + CT.bars(A.input_bar(ph, running=False)))


def later(k, bg=True, when='2m ago'):
    """A turn a background task started: no message of yours above it, a line of work and a short answer."""
    return k.work('Worked for 48s · 3 commands, 1 file read') + CT.flow(k.p(f'All {k.c("214")} tests pass. I am waiting for {k.c("ci/verify")} and will merge when it is green.')) + k.actions(when) + (k.bg() if bg else '')


def news(k):
    return CT.gap(CT.TURN) + k.work('Worked for 41m · 1 edit, 9 commands') + CT.flow(k.p(f'{k.c("ci/verify")} is green. Merged, and the branch is gone.')) + k.actions('now')


so_far = lambda k: CT.gap(CT.TURN) + k.work('Worked for 36m so far · 1 edit, 7 commands')
slot = lambda th, plat, state: f'<div style="height: 44px; flex: none; display: flex; align-items: center; justify-content: center; gap: 8px">{STATES[state][2](th, plat) if state is not None else ""}</div>'


def opened(th, plat, what):
    """A whole screen, right after it opened. The answer stands above the composer; what comes, comes in above it."""
    k = CT.Chat(th, plat)
    x = CT.text(k, 'en')
    before = k.bubble(x['ask']) + k.work(CT.SUM) + x['reply'] + CT.gap(CT.PARA) + k.changes(2, 61, 4) + k.actions('3h ago') + CT.gap(CT.TURN)
    inner, state, queue = {
        'full': lambda: (CT.prev(k, 'en') + before + later(k), 0, False),
        'all': lambda: (k.bubble(CT.PREV['en'][0]) + CT.gap(20) + k.p(CT.PREV['en'][1]) + k.actions(), 0, False),
        'opens': lambda: (slot(th, plat, None) + later(k, False, '2h ago') + so_far(k), None, False),
        'trying': lambda: (slot(th, plat, 5) + later(k, False, '2h ago') + so_far(k), 1, True),
        'off': lambda: (slot(th, plat, 5) + later(k, False, '2h ago') + so_far(k), 2, True),
        'back': lambda: (slot(th, plat, None) + later(k, False, '2h ago') + so_far(k), 3, False),
        'fills': lambda: (slot(th, plat, 0) + later(k, False, '2h ago') + news(k), 0, False),
        'filled': lambda: (before + later(k, False, '2h ago') + news(k), 0, False),
    }.get(what, lambda: (slot(th, plat, what) + later(k), 0, False))()
    return screen(th, plat, inner, state, queue)


OPENED = [
    ('It opens', 'The newest answer, and above it as much as fills the screen. What the phone has is there at once.', 'full'),
    ('The phone has too little', 'It gets more by itself until the screen is full. The ring stands on the oldest message.', 0),
    ('It stopped', 'After three pages, still not full. Only now there is a button, on the oldest message too.', 3),
    ('That is all of it', 'The whole conversation fits. Nothing above it, no “Beginning”.', 'all'),
]
BACK = [
    ('1 · It opens', 'What the phone has, at once. It doesn’t know yet how the computer is, so it says nothing.', 'opens'),
    ('2 · Trying', 'Said once, at the end. Your message waits in the queue.', 'trying'),
    ('3 · The computer is back', 'First what is new. One ring, where the new messages come in.', 'back'),
    ('4 · Then what is older', 'The screen still isn’t full, so it goes on. The newest answer stays where it is.', 'fills'),
    ('5 · Full', 'You did nothing.', 'filled'),
]


def refresh(plat, th, busy):
    """iPhone: the page goes down by 60 and the ring stands in the middle of that room, between the bar and the greeting.
    Android: Material's own ring, in a circle over the page, which stays where it is."""
    page_ = HU.ios_home(th) if plat == 'ios' else HU.and_home()
    if plat == 'ios':
        cut = page_.index('Welcome back') if 'Welcome back' in page_ else -1
        size, y = 40 if busy else 40, 112
        mark_ = (f'<span role="progressbar" aria-label="Refreshing" style="position: absolute; left: 50%; top: {y}px; width: 40px; height: 40px; margin-left: -20px; z-index: 6; border-radius: 20px; display: flex; align-items: center; justify-content: center">'
                 + (arc(th, 22, 2.2, T[th]['ink']) if busy else f'<svg width="22" height="22" viewBox="0 0 22 22" fill="none" stroke="{T[th]["ink"]}" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><path d="M11 2a9 9 0 1 1-7.8 4.5"/></svg>') + '</span>')
        body = re.sub(r'(position: absolute; left: 16px; right: 16px; top: )(\d+)px', lambda m: f'{m.group(1)}{int(m.group(2)) + (60 if int(m.group(2)) > 100 else 0)}px', page_)
        return body.replace('position: absolute; left: 16px; top: 116px; font-size', 'position: absolute; left: 16px; top: 176px; font-size') + mark_
    mark_ = (f'<span role="progressbar" aria-label="Refreshing" style="position: absolute; left: 50%; top: {150 if busy else 120}px; width: 40px; height: 40px; margin-left: -20px; border-radius: 20px; background: #2B2C2F; box-shadow: 0 2px 6px rgba(0,0,0,.4); z-index: 6; display: flex; align-items: center; justify-content: center">'
             + (arc(th, 24, 2.5, tone(th, 'blue')) if busy else f'<svg width="24" height="24" viewBox="0 0 24 24" fill="none" stroke="{tone(th, "blue")}" stroke-width="2.5" stroke-linecap="round" aria-hidden="true"><path d="M12 3a9 9 0 1 1-8 5"/></svg>') + '</span>')
    return page_ + mark_


def board():
    head = lambda a, b: f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">{a}</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">{b}</p></div>'
    row = lambda x: f'<div style="display: flex; gap: 4px; justify-content: space-between">{x}</div>'
    hist = row(''.join(cell(a, b, crop('light', 'ios', history('light', 'ios', s))) for a, b, s in STATES)) + row(''.join(cell('Android', '', crop('dark', 'and', history('dark', 'and', s))).replace('min-height: 58px', 'min-height: 18px') for a, b, s in STATES))
    rf = row(''.join((cell('iPhone, pulled', 'The page follows the finger. The arc closes.', crop('light', 'ios', refresh('ios', 'light', False), 330, 300)), cell('iPhone, refreshing', 'The page rests 60 lower, the ring is in the middle of that room.', crop('light', 'ios', refresh('ios', 'light', True), 330, 300)),
                      cell('iPhone, dark', '', crop('dark', 'ios', refresh('ios', 'dark', True), 330, 300)), cell('Android, pulled', 'Material’s own: a circle over the page.', crop('dark', 'and', refresh('and', 'dark', False), 330, 300)),
                      cell('Android, refreshing', 'The page stays where it is.', crop('dark', 'and', refresh('and', 'dark', True), 330, 300)))).replace('width: 228px"><div', 'width: 300px"><div'))
    wide = lambda xs, n, th='light', plat='ios', h=None, see=True: row(''.join(cell(a if see else 'Android', b if see else '', crop(th, plat, opened(th, plat, k), h or (round(n * 844 / 390) if plat == 'ios' else round(n * 915 / 412)), n)).replace('width: 228px"', f'width: {n}px"').replace('min-height: 58px', 'min-height: 58px' if see else 'min-height: 18px') for a, b, k in xs))
    op = wide(OPENED, 312) + wide(OPENED, 312, 'dark', 'and', see=False)
    bk = wide(BACK, 312) + wide(BACK, 312, 'dark', 'and', see=False)
    tail = lambda th, plat, n: screen(th, plat, later(CT.Chat(th, plat), False, '2h ago'), n, n in (1, 2, 5, 6))
    ends = (row(''.join(cell(a, b, crop('light', 'ios', tail('light', 'ios', n), 168, 228, 556)) for n, (a, b, _) in enumerate(ENDS)))
            + row(''.join(cell('Android', '', crop('dark', 'and', tail('dark', 'and', n), 176, 228, 596)).replace('min-height: 58px', 'min-height: 18px') for n, (a, b, _) in enumerate(ENDS))))
    rules = [('Two places', 'On top only what is older, at the end only the computer. Each is 44 high whether something is in it or not, so no state moves the text. There is no third one: no ring under the bar, no capsule over the messages.'),
             ('One ring at a time', 'First what is new, at the end. Then what is older, on top.'),
             ('Said once', 'The end says it. The bar keeps the project and the branch, without a dot and never in red: the project is fine, its computer isn’t there. If you have scrolled up, the composer still says that your message waits.'),
             ('One source', 'The states are those of the computer’s capsule on Home, from the same source and with the same waits, so the two never say different things. A loss that is over within 300 ms isn’t shown.'),
             ('A full screen', 'The screen counts, not the number of steps: twenty steps can be one line. It goes on until the page scrolls, for three pages at most.'),
             ('Only asked pages count', 'While the computer can’t be reached, filling waits. It isn’t finished, and your finger on the page doesn’t end it. When the computer is back it goes on by itself, also after an hour.'),
             ('The answer stays', 'Earlier messages come in above. The newest answer doesn’t move by a point.'),
             ('A turn that hadn’t ended', '“Worked for 36m so far”: it was running when the phone last heard of it, and nobody knows yet how it ended. “Worked for” is only for what is over.'),
             ('Pull', 'Asks the computer again. When it is done the page goes back up; nothing says “updated”. If it fails: one line in a toast, Couldn’t refresh, with Retry.'),
             ('Read aloud', 'The rings are “Getting earlier messages”, “Syncing” and “Refreshing”. Each state is said once, when it has stayed for 2 s.'),
             ('Large text, Reduce Motion', 'The line at the end wraps, its room grows with it. States cross-fade in 200 ms. The ring keeps turning: it says that something works.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 9px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 19px"><span style="width: 200px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px"><div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The two ends of a conversation</h1>'
            f'<span style="font-size: 15px; color: {D["sec"]}">Older messages on top, its computer at the end. And pulling down on Home.</span></div>{head("A conversation opens", "With a full screen, whenever there is enough to fill it.")}{op}{head("It opens while the computer is away", "Then it comes back, and the page is as it would have been.")}{bk}{head("On top", "Only what is older. One place, seven states.")}{hist}{head("At the end", "Only its computer. One place, seven states.")}{ends}{head("Pull to refresh", "Only on lists that come from the computer.")}{rf}<div>{lst}</div></div>')


import re
if __name__ == '__main__':
    page('v2-ios-chat-offline', 'PocketIon · The computer of a conversation is offline', opened('dark', 'ios', 'off'), 390, 844, 'dark')
    page('v2-and-chat-offline', 'PocketIon · Android · The computer of a conversation is offline', opened('dark', 'and', 'off'), 412, 915, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-ds-top-of-list', 'PocketIon · The two ends of a conversation', board(), W, H, 'dark', bg='#0B0C0E')
    print('top of list ok')
