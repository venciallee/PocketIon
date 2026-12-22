"""Apple Watch · a conversation.

The same conversation as on the iPhone, in the same order: what you said, what it did, what it answered. It opens on
the latest turn; scrolling up loads the earlier ones. Replies are laid out, not dumped: no #, no **, no paths.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

TURN = lambda: f'<span style="height: {SIB}px; flex: none"></span>'                    # 16 between turns: 8 + 8
BUL = '<span style="color: #9A9CA2">•</span> '
P_LAST = [f'The limiter is merged and {code_("main")} is up to date.', f'<b>What changed</b><br>{BUL}{code_("limiter.go")} has a bucket per client<br>{BUL}Bursts up to twice the rate', 'All 48 tests pass. The load test is next.']
P_LONG = P_LAST[:2] + ['<b>How it works</b><br>Each request takes one token. When empty, it answers 429 and says when to try again.', '<b>Left to do</b><br>1. Run the load test<br>2. Raise the limit on staging<br>3. Tell the mobile team about the new answer<br>4. Write the release note<br>5. Remove the old limiter']
P_MID = f'One thousand it is. {code_("config.yaml")} and its two tests are updated.'
P_OLD = 'I will add a token bucket for each client.'

TEST = ('run', 'Ran go test ./ratelimit')
last = lambda: worked('Worked 39s', TEST, '1 failed') + say(P_LAST)
long_ = lambda told=False: worked('Worked 39s', TEST, '1 failed') + say(P_LONG) + fold(told)
mid = lambda: bubble('Use one thousand per second') + worked('Worked 18s · 2 edits', ('edit', 'Edited config.yaml')) + say(P_MID)
old = lambda: bubble('Limit each client') + worked('Worked 1m 57s', ('read', 'Read limiter.go')) + say(P_OLD)
load = lambda: f'<span role="status" style="align-self: center; display: flex; align-items: center; gap: 6px; {F13}; {B}; color: {SOFT}">{ring(14, 1 / 3, INK, TRK, prompt=False)}Loading earlier…</span>'

NAME = 'Add rate limiter'
page_ = lambda body, act=None: frame(NAME, back(), act or REPLY(), body)
latest = lambda: page_(words(last()))
END = 176 - 14 - 318                      # scrolled to the end of the long reply; 318 is its height with work and the card
told = lambda: page_(scrolled(long_(True), END))
folded = lambda: page_(scrolled(long_(), END))
history = lambda: page_(scrolled(mid() + TURN() + last(), 14))
loading = lambda: page_(scrolled(load() + TURN() + mid() + TURN() + last(), 14))
working = lambda: page_(words(worked('Worked 39s', TEST, '1 failed') + say('Burst limits are in and the unit tests pass. Next is the load test.') + step('run', 'Running load test…', live=True)))
failed = lambda: page_(words(worked('Worked 12s', ('run', 'Ran go test ./ratelimit', True), '1 failed') + say('The burst test fails. I will look at how the bucket refills.')))
DOWN = lambda: svg('<path d="M12 5v14M6 13l6 6 6-6"/>', 12, INK, 2.8)
NEW = lambda: toast(f'2 new{DOWN()}')
newer = lambda: page_(scrolled(mid() + TURN() + last(), 14) + NEW())
missing = lambda: frame('Conversation', back(), '', shapes(card('Can’t show this one', 'Open PocketIon on iPhone, then try again.', button('Try again'))))


def today():
    """What the Watch shows today, at its own sizes: raw text, running under the clock and the button."""
    raw = 'The limiter is merged and `main` is up to date. ### What changed 1. **A bucket per client** - [limiter.go](file:///Users/alex/code/ledg'
    b = f'<span style="align-self: flex-end; border-radius: 16px; background: {PLAT}; padding: 6px 10px; font-size: 12.5px; line-height: 15px">Use one thousand per second</span>'
    return (f'<div style="position: absolute; left: 12px; right: 12px; top: 12px; display: flex; flex-direction: column; gap: 8px; font-size: 13.5px; line-height: 18.5px"><span style="overflow-wrap: anywhere">{raw}</span>{b}<span>Setting it to one thousand now.</span></div>'
            + band('').split('</span>', 1)[1] + f'<span style="position: absolute; right: 8px; bottom: 12px; width: 34px; height: 34px; border-radius: 17px; background: {WHITE}; display: flex; align-items: center; justify-content: center">{ic("mic", 14, ON_WHITE, 2.2)}</span>')


# ---------------------------------------------------------------- motion
def unrolled(inner, h, s=1.0):
    """The whole page at once, with the edge of the screen drawn on it."""
    body = page_(f'<div style="position: absolute; left: {WORD}px; right: {WORD}px; top: {BODY_Y - 2}px; display: flex; flex-direction: column; align-items: flex-start; gap: {SIB}px">{inner}</div>')
    edge = f'<span style="position: absolute; left: 0; right: 0; top: {WH}px; border-top: 1px dashed rgba(255,255,255,0.35)"></span>'
    return (f'<div style="width: {WW}px; height: {h}px; border-radius: 40px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: linear-gradient(180deg, #1A1F2C 0, #0B0D12 90px, #000 200px); color: {INK}; font-family: Inter, system-ui, sans-serif; font-size: 15px">{body}{edge}</div>')


def motion():
    """18 s loop: read down a long reply → its card says where the rest is → scroll up → earlier turns load without a jump → back."""
    Z = 18
    L = Loop('wc', Z)
    # column, top of the oldest turn = 0. Heights: bubble 36 / 53, work 35, text 19.5 a line, gaps 8 and 16.
    yB = 36 + 8 + 35 + 8 + 39 + 16                      # second turn
    yL = yB + 53 + 8 + 35 + 8 + 58.5 + 16               # latest turn
    P0, PE, P1, P2, P3 = 14 - yL, END - yL, 14 - yB, 14 - (yB - 32), 14
    RD, TP, UP, D2, LD, D3, BK = 1.8, 3.4, 6.8, 9.2, 11.2, 12.1, 15.0
    d = .7
    col = L.an('transform: translateY($px)', [(0, P0), (RD, P0), (RD + d, PE), (UP, PE), (UP + 1.0, P1), (D2, P1), (D2 + d, P2), (D3, P2), (D3 + d, P3), (BK, P3), (BK + 1.0, P0), (Z, P0)], f'transform: translateY({P0}px);', 'cubic-bezier(.25,.6,.3,1)')
    ld, ol = L.show((D2 + .2, LD), up=.15), L.show((LD + .1, Z - .8))
    L.css.append('.kspin{animation: wcs 1s linear infinite}@keyframes wcs{to{transform: rotate(360deg)}}')
    at = lambda y, x: f'<div style="position: absolute; left: 0; right: 0; top: {y}px; display: flex; flex-direction: column; align-items: flex-start; gap: {SIB}px">{x}</div>'
    spin = f'<span style="align-self: stretch; display: flex; align-items: center; justify-content: center; gap: 6px; {F13}; {B}; color: {SOFT}"><span class="kspin" style="display: flex">{ring(14, 1 / 3, INK, TRK, prompt=False)}</span>Loading earlier…</span>'
    f0, f1 = L.show((0, TP), (TP + 3, Z)), L.show((TP + .05, TP + 3))
    two = f'<div style="position: relative; height: 54px; align-self: stretch"><div class="{f0}" style="position: absolute; left: 0; right: 0; top: 0">{fold()}</div><div class="{f1}" style="position: absolute; left: 0; right: 0; top: 0">{fold(True)}</div></div>'
    inner = f'<div class="{ld}">{at(yB - 32, spin)}</div><div class="{ol}">{at(0, old())}</div>{at(yB, mid())}{at(yL, long_().replace(fold(), two))}'

    def drag(t, y0, y1):
        o = lambda op, y: f'opacity: {op}; transform: translateY({y}px)'
        k = L.an('$', [(0, o(0, y0)), (t - .15, o(0, y0)), (t, o(.45, y0)), (t + d * .7, o(.45, y1)), (t + d, o(0, y1)), (Z, o(0, y1))], 'opacity: 0;', 'ease-out')
        return f'<span class="{k}" aria-hidden="true" style="position: absolute; left: 150px; top: -17px; width: 34px; height: 34px; border-radius: 17px; background: #FFFFFF; z-index: 9"></span>'
    dots = drag(RD, 210, 60) + L.tap(110, 208, TP) + drag(UP, 100, 210) + drag(D2, 110, 180) + drag(D3, 110, 200) + drag(BK, 210, 100)
    return (page_('') + f'<div style="position: absolute; left: 0; right: 0; top: {ROW_Y + CTRL}px; bottom: 0; overflow: hidden; {FADE_TOP}"><div class="{col}" style="position: absolute; left: {WORD}px; right: {WORD}px; top: 0; height: 10px">{inner}</div></div>'
            + dots + L.style())


if __name__ == '__main__':
    wpage('v2-watch-chat', 'Watch v2 · Conversation · Working', working())
    wpage('v2-watch-chat-latest', 'Watch v2 · Conversation · Opens on the latest', latest())
    wpage('v2-watch-chat-told', 'Watch v2 · Conversation · End of a long reply, its card tapped', told())
    wpage('v2-watch-chat-history', 'Watch v2 · Conversation · Scrolled up', history())
    wpage('v2-watch-chat-loading', 'Watch v2 · Conversation · Loading earlier turns', loading())
    wpage('v2-watch-chat-new', 'Watch v2 · Conversation · Something new below', newer())
    wpage('v2-watch-chat-missing', 'Watch v2 · Conversation · Not on this Watch', missing())
    wpage('v2-watch-chat-motion', 'Watch v2 · Conversation · Read a long reply, scroll up, load earlier turns (18 s loop)', motion())
    row1 = line(mini('Today', 'Raw text, no way up', 'Markdown and paths as typed, cut at 180 characters, running under the clock. Four to eight messages, no steps.', today(), True),
                mini('1', 'Opens on the latest', 'What it did, then what it answered, from its first line. Scroll down to read on.', latest()),
                mini('2', 'Longer than 10 lines', 'Then a card stands for the rest. It doesn’t open here; a tap says where.', told()),
                mini('3', 'Scroll up', 'The turn before, in the iPhone’s order: you, its steps, its reply.', history()),
                mini('4', 'Keep going', 'Earlier turns load by themselves. What you are reading doesn’t move.', loading()),
                                mini('Live', 'All of it', 'Plays on the canvas: v2-watch-chat-motion.', motion()))
    row2 = line(mini('Working', 'The step it is on', 'At the end of the conversation, with the ring turning.', working()),
                mini('A failed step', 'In coral', 'How long, and the last thing it did, in the iPhone’s words. Nothing to tap.', failed()),
                mini('Reading earlier', 'Something new arrives', 'The page stays where you are. Tap to go down.', newer()),
                mini('Not on this Watch', 'Says so', 'Never another conversation, never sample text.', missing(), True),
                note('The same conversation, glanceable', [
                    'The Watch shows what the iPhone shows, in the same order. Only the amount differs.',
                    'A stretch of work is two short lines: the time, and its last step. The full list is on the iPhone.',
                    'Up to 10 lines, any message shows whole: one flick to its end. After that, a card says where to read on.',
                    'Turning the Crown or dragging does the same. There is no “Load more” button to find.']))
    shows = table(['', 'On the iPhone', 'On the Watch'], [
        ('You', 'Bubble', 'Bubble. Over 10 lines: a card with its first line and its size'),
        ('Its work', 'Worked for 39s · 4 commands · 1 failed ›', 'Worked 39s · 1 failed. The time, then failures if any, else the largest count. If that doesn’t fit, only the time'),
        ('A step', 'Rail with icon, sentence, output', 'Only the last one, under the time: icon and the iPhone’s own sentence, one line. It doesn’t open'),
        ('While it works', 'The live step', 'The same sentence with a turning ring: “Running load test…”'),
        ('Its reply', 'Everything', 'Whole up to 10 lines. Longer: the first 10, then the card “Full reply · 1,240 words”'),
        ('What it made', 'Cards', 'Cards with name and type, under the latest reply')])
    md = table(['In the reply', 'On the Watch', 'In the reply ', 'On the Watch '], [
        ('Line breaks, paragraphs', 'Kept. A blank line is a gap of 8', '<b>`code`</b>', 'Monospace, no backticks'),
        ('# Heading', 'Its own line, semibold', '<b>[limiter.go](file:///…)</b>', 'limiter.go, in monospace. With a line: limiter.go:42'),
        ('**bold**', 'Semibold', '<b>A bare path</b>', 'Its last part: limiter.go, ratelimit/'),
        ('- item, 1. item', '• or 1. on its own line', '<b>A web link</b>', 'Its words; a bare address becomes the host'),
        ('- [x] task', '✓ or ○ on its own line', '<b>Code block, table, image, diagram</b>', 'A row in its place: “Code block · Go, 24 lines”. The text goes on after it')])
    rl = rules([('Opens', 'On the latest turn, its work first. Not at the top of whatever arrived.'),
                ('Earlier', 'Ten items at a time, asked for when one screen is left above. The Watch keeps what it has read until you leave.'),
                ('Position', 'New turns are added above without moving the line you are on. Never jump, never animate the insert.'),
                ('The start', 'The first message ends it. No “beginning of conversation” line.'),
                ('Not reachable', 'What is there stays readable. In place of the ring: “Earlier ones need iPhone”. Failed: “Couldn’t load · Try again”.'),
                ('Something new', 'At the bottom: it settles in. Scrolled up: “2 new ↓”, gone once you are down there.'),
                ('Control row', 'Stays while you scroll, and text fades out before it. Nothing runs under the clock.'),
                ('Reply', 'Hold to reply works from anywhere in the scroll, then goes to the bottom, where your words are.'),
                ('Tap', 'Cards and “2 new ↓”. A card doesn’t open: its second line says “On iPhone or Mac” for 3 s, and the iPhone goes there. Steps are not buttons.'),
                ('Missing', 'If the conversation isn’t there yet, ask the iPhone for it with the ring. Still nothing: the card. No pill, so nothing can go to the wrong place.')])
    spec('v2-ds-watch-chat', 'PocketIon v4 · Watch conversation', 'Watch · a conversation', 'What you said, what it did, what it answered. Opens on the latest, scroll up for the rest.', 1970,
         row1, row2, sec('What shows', shows), sec('Text · every type is drawn in v2-ds-watch-render', md), sec('Rules', rl))
    print('watch chat ok')
