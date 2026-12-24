"""The top of a list: earlier messages of a conversation, and pull to refresh on Home. The app has both since #798; this is how
they look by the standard: a ring says it works, words come after 2 s, and what can be done is a button. Synthetic text only."""
from v2common import *
from v2spec import UE
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_chat_type as CT
    import v2_ios as I
    import v2_android as A
    import v2_home_unread as HU

D = T['dark']
W, H = 1720, 1672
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
    ('The computer is offline', 'What the phone has stays. Nothing to tap.', lambda th, p: pill(th, p, f'{PC} is offline')),
    ('The beginning', 'Two lines and a word. No capsule.', lambda th, p: f'<span style="flex: 1; height: 1px; background: {T[th]["hair"]}"></span><span style="font-size: {12}px; line-height: 16px; color: {T[th]["muted"]}">Beginning</span><span style="flex: 1; height: 1px; background: {T[th]["hair"]}"></span>'),
]


def crop(th, plat, html, h=300, w=228):
    pw, ph, fam, fs = (390, 844, 'Inter, system-ui, sans-serif', 15) if plat == 'ios' else (412, 915, 'Roboto, Inter, system-ui, sans-serif', 16)
    s = w / pw
    return (f'<div style="width: {w}px; height: {h}px; border-radius: 26px 26px 12px 12px; overflow: hidden; position: relative; background: {T[th]["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box">'
            f'<div style="position: absolute; left: 0; top: 0; width: {pw}px; height: {ph}px; transform: scale({s:.4f}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; line-height: 1.38; color: {T[th]["ink"]}">{html}</div></div>')


def cell(title, see, body):
    return (f'<div style="display: flex; flex-direction: column; gap: 10px; width: 228px"><div style="min-height: 58px"><div style="font-size: 13px; line-height: 18px; font-weight: 700">{title}</div>'
            f'<div style="font-size: 12px; line-height: 17px; color: {D["sec"]}">{see}</div></div>{body}</div>')


def history(th, plat, state):
    k = CT.Chat(th, plat)
    slot = f'<div style="height: 44px; flex: none; display: flex; align-items: center; justify-content: center; gap: 8px">{state(th, plat)}</div>'
    inner = slot + CT.prev(k, 'en') + CT.done_items(k, 'en')
    return CT.ios_screen(th, inner, top=112) if plat == 'ios' else CT.and_screen(inner, top=116)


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
        return body + mark_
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
    rules = [('Place', 'The first thing above the oldest message on the phone. 44 high whether something is in it or not, so no state moves the text.'),
             ('Pull', 'Asks the computer again. When it is done the page goes back up; nothing says “updated”. If it fails: one line in a toast, Couldn’t refresh, with Retry.'),
             ('Read aloud', 'The ring is “Getting earlier messages” and “Refreshing”. Each state is said once.'),
             ('Large text, Reduce Motion', 'The capsule grows with its text, up to two lines. The ring keeps turning: it says that something works.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 9px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 19px"><span style="width: 200px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px"><div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The top of a list</h1>'
            f'<span style="font-size: 15px; color: {D["sec"]}">Earlier messages in a conversation, and pulling down on Home.</span></div>{head("Earlier messages", "One place, seven states.")}{hist}{head("Pull to refresh", "Only on lists that come from the computer.")}{rf}<div>{lst}</div></div>')


import re
if __name__ == '__main__':
    page('v2-ds-top-of-list', 'PocketIon v9 · The top of a list', board(), W, H, 'dark', bg='#0B0C0E')
    print('top of list ok')
