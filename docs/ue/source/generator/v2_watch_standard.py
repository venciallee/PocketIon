"""Apple Watch standard: the tokens, the parts and the moves every page is built from, and the flow between pages.

The Watch does four things: see where the work stands, answer an ask, speak, and hand over to the iPhone. It never
shows what's inside a file, never lets text run past five lines, and never offers Allow for something it can't show.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *
import v2_watch_hosts as H
import v2_watch_voice as V
import v2_watch_offline as WO

mark = lambda f, c: ring(14, f, c, TRK, prompt=False)
LONG_SAY = 'Burst limits are in and the unit tests pass. Next is the load test against staging, to see how the queue behaves at twice the usual traffic.'
running = lambda: chat('Add rate limiter', REPLY(), status(mark(4 / 7, INK), '4 of 7'), LONG_SAY, 5, more=True)
asks = lambda: chat('Add rate limiter', REVIEW(), status(dot(AMBER, 8), 'Needs approval · 3m', AMBER), 'Tests pass. The load test needs your OK.', 3)
FILES = lambda n=9: ''.join([product('doc', 'Walkthrough', 'Markdown', n == 0), product('web', 'coverage.html', 'HTML page', n == 1), product('files', '3 files changed', '+40 −6', n == 2)])
CAP = f'<span style="padding-left: 6px; {F13}; color: {SOFT}">View on iPhone or Mac</span>'
done = lambda n=9: chat('Fix flaky test', REPLY(), status(mark(1, EMERALD), 'Done · 12m', EMERALD), 'The clock race is gone. 200 runs pass.', 3, after=CAP + FILES(n))
plan = lambda: chat('Retry budget', REPLY(), status(dot(AMBER, 8), 'Plan to review', AMBER), 'A budget per client, then backoff.', 3, after=CAP + product('doc', 'Plan', 'Markdown'))
ask = lambda f=0.0: approve(hold(f))
WIDE_DENY = f'<button style="flex: 1; height: 40px; border-radius: 20px; display: flex; align-items: center; justify-content: center; color: {INK}; {glass("dark")}; {F15}; {B}">Deny</button>'
too_long = lambda: (frame('Upgrade Go', back(), pill('On iPhone', 'phone', True, '#'), words(f'<span style="{F17}; letter-spacing: -0.03em; {B}; white-space: nowrap">Run on Mac mini?</span>{well(LONG, 2)}{soft("6 more lines. Too long here.")}')) + dock(WIDE_DENY, deny=False))


def old_home():
    """Yesterday's home, for the comparison only, at its own sizes."""
    g = f'height: 32px; box-sizing: border-box; border-radius: 16px; display: flex; align-items: center; {glass("dark")};'
    r = lambda m, a, b: (f'<div style="display: flex; align-items: center; gap: 9px; height: 54px; padding: 0 10px; border-radius: 18px; background: {PLAT}">{m}<span style="line-height: 1.2"><span style="display: block; font-size: 14.5px; font-weight: 600">{a}</span><span style="font-size: 12.5px; color: {SOFT}">{b}</span></span></div>')
    return (band('PocketIon') + f'<div style="position: absolute; left: 14px; right: 14px; top: 34px; display: flex; gap: 8px"><span style="{g} width: 32px; padding-left: 7px">{host_icon("desktop")}</span><span style="{g} flex: 1; padding: 0 7px 0 13px; justify-content: space-between; font-size: 13px; font-weight: 600">Tap to speak{ic("mic", 16)}</span></div>'
            f'<div style="position: absolute; left: 8px; right: 8px; top: 72px; display: flex; flex-direction: column; gap: 6px">{r(SPIN(), "Upgrade Go", "1 of 3 done")}{r(DONE(), "Ledger metrics", "Done · 40m")}{r(SPIN(), "Dark mode", "Cloud · 2 of 5")}</div>')


PINK = '#FF5DA2'


def dims(body, marks, s=1.9):
    """Red lines over a page: (x, y, w, h, label, side)."""
    out = ''
    for x, y, w, h, t, side in marks:
        pos = {'r': f'left: {x + w + 3}px; top: {y + h / 2 - 5}px', 'l': f'right: {WW - x + 3}px; top: {y + h / 2 - 5}px', 'c': f'left: {x + w / 2 - 6}px; top: {y + h / 2 - 5}px', 'b': f'left: {x - 2}px; top: {y + h + 2}px'}[side]
        out += (f'<span style="position: absolute; left: {x}px; top: {y}px; width: {w}px; height: {h}px; background: rgba(255,93,162,0.30); box-shadow: inset 0 0 0 0.6px {PINK}"></span>'
                f'<span style="position: absolute; {pos}; font-size: 8px; line-height: 10px; font-weight: 700; color: {PINK}; white-space: nowrap">{t}</span>')
    return thumb(body + out, s)


def flow_motion():
    """12 s loop: home → open a conversation → hand a file to the iPhone → back. The control row never leaves."""
    N, A, P, R, Z = 12, 1.8, 5.0, 8.6, 12
    L = Loop('wf', N)
    m = .35
    hm, ch = L.show((0, A), (R + .1, N)), L.show((A + .08, R))
    left_ = L.an('transform: translateX($px)', [(0, 0), (A, 0), (A + m, -62), (R, -62), (R + m, 0), (N, 0)])
    right_ = L.an('transform: translateX($px)', [(0, 208), (A, 208), (A + m, 0), (R, 0), (R + m, 208), (N, 208)], 'transform: translateX(208px);')
    dim = L.an('opacity: $', [(0, 1), (A, 1), (A + m, 0), (R, 0), (R + m, 1), (N, 1)], '', 'linear')
    s0, s1 = L.show((0, P), (P + 3, N)), L.show((P + .05, P + 3))
    row2 = (f'<div style="position: relative; height: 54px"><div class="{s0}" style="position: absolute; inset: 0">{product("doc", "Walkthrough", "Markdown")}</div><div class="{s1}" style="position: absolute; inset: 0">{product("doc", "Walkthrough", "", True)}</div></div>')
    talk = words(status(mark(1, EMERALD), 'Done · 12m', EMERALD) + say('The clock race is gone. 200 runs pass.', 3)
                 + f'<div style="align-self: stretch; margin: {SIB}px -6px 0; display: flex; flex-direction: column; gap: {SIB}px">{CAP}{row2}{product("web", "coverage.html", "HTML page")}</div>')
    names = band('').replace('></span><span', f'><span class="{hm}" style="position: absolute; white-space: nowrap">PocketIon</span><span class="{ch}" style="white-space: nowrap">Fix flaky test</span></span><span', 1).replace('overflow: hidden; ', '', 1)
    row = (f'<div style="{SHELL} left: {EDGE}px; width: {CTRL}px">{lay(hm, host_icon("laptop"), "left: 6px; top: 6.5px")}{lay(ch, ic("back", 16, INK, 2.4), "left: 7px; top: 7px; display: flex")}</div>'
           f'<div style="{SHELL} right: {EDGE}px; width: {PILL_W}px">{lay(hm, "Hold to speak", TXT + "; left: 13px")}{lay(ch, "Hold to reply", TXT + "; left: 13px")}<span style="position: absolute; right: 7px; top: 7px; display: flex">{ic("mic", 16)}</span></div>')
    return (f'<div class="{dim}" style="position: absolute; inset: 0"><div class="{left_}" style="position: absolute; inset: 0">{shapes(H.MACBOOK)}</div></div><div class="{right_}" style="position: absolute; inset: 0">{talk}</div>'
            + names + row + L.tap(96, 171, A) + L.tap(96, 214, P) + L.tap(26, 50, R) + L.style())


wpage('v2-watch-chat', 'Watch v2 · Conversation · Working', running())
wpage('v2-watch-chat-ask', 'Watch v2 · Conversation · Needs approval', asks())
wpage('v2-watch-chat-done', 'Watch v2 · Conversation · Done, with files', done())
wpage('v2-watch-chat-plan', 'Watch v2 · Conversation · Plan to review', plan())
wpage('v2-watch-approve', 'Watch v2 · Approve', ask())
wpage('v2-watch-approve-hold', 'Watch v2 · Approve · holding', ask(0.58))
wpage('v2-watch-approve-long', 'Watch v2 · Approve · too long for the Watch', too_long())
wpage('v2-watch-flow-motion', 'Watch v2 · Open, hand over, back (12 s loop)', flow_motion())


# ---------------------------------------------------------------- 1 · tokens, parts, moves
def swatch(c, name, use):
    return (f'<div style="width: 190px; flex: none; display: flex; flex-direction: column; gap: 8px"><div style="height: 56px; border-radius: 14px; background: {c}; border: 1px solid {D["hair2"]}; box-sizing: border-box"></div>'
            f'<span style="font-size: 13px; font-weight: 600">{name}</span><span style="font-size: 12px; line-height: 1.4; color: {D["sec"]}">{use}</span></div>')


row_c = lambda *x: f'<div style="display: flex; gap: 16px">{"".join(x)}</div>'
colour = ('<div style="display: flex; flex-direction: column; gap: 18px">'
          + row_c(swatch(INK, 'Ink · #F4F5F6', 'Titles, replies, icons. Also the one white action.'), swatch(SOFT, 'Soft · #9A9CA2', 'Second lines, page names, captions.'),
                  swatch(PLAT, 'Platter · white 11%', 'Rows, cards, commands. Pressed: 16%.'), swatch('linear-gradient(180deg, rgba(255,255,255,0.10), rgba(255,255,255,0.04))', 'Glass · white 10 → 4%', 'The control row and Deny. Nothing else.'),
                  swatch('linear-gradient(180deg, #1E2433 0%, #0B0D12 60%, #000 100%)', 'Backdrop', 'One gradient, black from the middle down.'))
          + row_c(swatch(AMBER, 'Amber · #F2B866', 'It needs you. Only that.'), swatch(EMERALD, 'Emerald · #6FD8A6', 'Connected, done, allowed.'), swatch(CORAL, 'Coral · #F48A81', 'Broken, failed, not sent.'), swatch(BLUE_, 'Blue · #8EB4FF', 'Syncing.')) + '</div>')
smp = lambda st, t: f'<span style="font-family: Inter, system-ui, sans-serif; {st}; color: {INK}; white-space: nowrap">{t}</span>'
typ = table(['', 'Looks like', 'System style', '44 mm and up', '40–42 mm', 'For'], [
    ('Read', smp(F17 + '; ' + B, 'Run on MacBook Pro?') + '<br>' + smp(F17, 'The clock race is gone.'), 'Headline · Body', '17 / 19.5', '16 / 18.5', 'The question, card headings, what to do while you speak (semibold). The agent’s reply (regular).'),
    ('Act', smp(F15 + '; ' + B, 'Add rate limiter') + '<br>' + smp(F15, 'Open PocketIon on iPhone'), 'Caption 2', '15 / 17.5', '14 / 16.5', 'Row titles, buttons, the control row (semibold). Card text (regular).'),
    ('Glance', smp(F13 + '; ' + B, 'Needs approval · 3m') + '<br>' + smp(MONO13, 'vegeta attack'), 'Footnote 2', '13 / 15.5', '12 / 14.5', 'Second lines, page name, status, toast. Commands, in monospace.')])
space = table(['', 'Points', 'Between', 'Where'], [
    ('Pair', '4', 'Two halves of one thing', 'Heading and text in a card; icon and its word'),
    ('Sibling', '8', 'Things of the same kind', 'Row and row; circle and pill; status, reply and link'),
    ('Padding', '12', 'A shape and what’s in it', 'Cards; text and its button. Rows: 10 at the sides, 54 high'),
    ('Group', '16', 'Different things', 'Control row and content')])
fixed = table(['', 'Value', '', ' Value'], [
    ('Shapes start at', '10 from the edge: controls, rows, cards, buttons', '<b>Heights</b>', 'Control 32 · button 40 · row 54'),
    ('Words start at', '16 from the edge: page name, status, reply', '<b>Corners</b>', 'Rows and cards 18 · commands 12 · controls and buttons round')])
b4 = [(0, 84, 8, 30, '8', 'b'), (0, 40, 14, 20, '14', 'b'), (90, 66, 12, 6, '6', 'r'), (90, 126, 12, 6, '6', 'r')]
af = [(0, 40, 10, 20, '10', 'b'), (0, 92, 10, 34, '10', 'b'), (90, 66, 12, 16, '16', 'r'), (90, 136, 12, 8, '8', 'r'), (42, 44, 8, 12, '8', 'b')]
cap2 = lambda t, s, bad=False: f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 58px; padding-bottom: 12px"><span style="font-size: 13px; font-weight: 700; color: {CORAL if bad else D["ink"]}">{t}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}; max-width: 390px">{s}</span></div>'
compare = ('<div style="display: flex; gap: 40px; align-items: flex-start">'
           f'<div>{cap2("Before · too tight", "The same 6 pt under the controls and between the rows, so nothing groups. Two different left edges, 14 and 8.", True)}{dims(old_home(), b4)}</div>'
           f'<div>{cap2("Now", "16 pt under the controls, 8 between rows, one left edge. Text is a size larger. The third row shows its title, so you know there is more.")}{dims(frame("PocketIon", left_btn("desktop"), speak(), shapes(V.R_GO + V.R_MET + H.R_DARK("Cloud · 2 of 5"))), af)}</div>'
           + note('What the audit found in the Watch code', [
               '<b>Colour:</b> 61 names, 29 never used. Now 9.', '<b>Type:</b> 27 styles in ten sizes, 10.5 to 15, set as fixed points, so the wearer’s text size setting does nothing. Commands and toasts are 11.5: under the 12 pt watchOS minimum, whose default is 16. Now 3 system styles.',
               '<b>Space:</b> 14 different gaps and insets. Now 4, plus two edges.', '<b>Motion:</b> 35 timings and springs, 23 never used. Now 3 curves.', '<b>Parts:</b> 29 components, 4 never used, several pairs doing the same job. Now 8.',
               'All of it is in one file on this side, <b>v2_watch_kit.py</b>, and every Watch board is drawn from it.']) + '</div>')
parts = table(['', 'What it is', 'Used by', 'Takes over from (Watch/Theme, Watch/Views)'], [
    ('1 · Frame', 'Page name and clock, then one row that stays put while content scrolls under it: a circle (where you are, back, cancel) and a pill (the page’s main action)', 'Every page', 'WatchTopChromeBar, WatchNavigationHeader, WatchGlassCircleButton, WatchGlassPillButton, WatchCircleChromeButton, voiceReplyFab, replyByVoiceRow'),
    ('2 · Row', 'Mark or tile, title, one second line', 'Home, Devices, files', 'sessionRowCard, deviceCard, compactFileRow, artifactCard, diffSummaryPill, WatchCollapsibleSection, WatchFileChangeBadge, WatchDiffStatsLabel'),
    ('3 · Card', 'Heading, one or two lines, at most one button', 'First sync, sign in, empty, no iPhone', 'emptyStateCard, emptyDevicesCard, diagnosticCard, WatchAppIconTile'),
    ('4 · Words', 'Status, capped text, one quiet link', 'Conversation, voice', 'messageRow, headerRow, WatchStatusPill, bullets'),
    ('5 · Button', 'White, 40 pt. One per screen', 'Card', 'WatchPrimaryCTAButton, WatchSecondaryTextAction'),
    ('6 · Ask', 'The question, the whole command, Deny and Hold to allow', 'Approve, notification', 'WatchCodeWell, WatchHoldToConfirmButton, WatchLockedApprovalDock, WatchBottomActionDock'),
    ('7 · Mark', 'Ring with prompt (a conversation), dot (a state), tile (a kind of file or device)', 'Rows, status', 'WatchPocketIonMark, WatchProgressRing, WatchRunningArcView, WatchIconBadge, WatchSymbolGlyph, WatchAmberHaloDot, WatchBrandGlyphView'),
    ('8 · Toast', 'One line at the bottom, only when nothing on the page can say it', 'Host is offline, not sent', 'WatchToastBanner. Today 23 messages; most repeat what the page shows')])
moves = table(['', 'When', 'What moves', 'Curve'], [
    ('Swap', 'A control changes its job: name ↔ circle, Hold to speak → waveform → back, Hold to speak ↔ Review', 'Widths move, old words fade in 0.12 s, new ones in the last 0.2 s. Icons stay pinned to the edges', 'Move'),
    ('Push', 'One level deeper or back: a conversation, Devices', 'Content slides with the system push. The control row stays and swaps', 'System'),
    ('Rise', 'An ask opens, from Review or a notification. Nothing else comes from below', 'The page rises over the conversation; back or an answer sends it down', 'Move · Leave'),
    ('Settle', 'A row arrives, moves or leaves; sent words become a row; a card gives way to the list', 'Position and opacity, never size. Rows start 12 pt off', 'Move'),
    ('Hold', 'Hold to allow. The other hold, Hold to speak, is a Swap: it has no fill, because letting go is what counts', 'Emerald fills left to right in 0.85 s; let go early and it drains in 0.2 s', 'Linear')])
curves = table(['Curve', 'Value', 'Loops and presses', ' Value'], [
    ('Move', 'spring, response 0.35, damping 0.86', '<b>Ring</b>', '1 turn per second while work runs. Still when cached'),
    ('Leave', 'spring, response 0.24, damping 1', '<b>Waveform</b>', 'Real sound level, 30 fps. Flat until the microphone is live'),
    ('Fade', 'ease-out, 0.2 s. Also the whole Reduce Motion version: every move becomes a fade', '<b>Press</b>', 'Scale 0.965 while the finger is down')])
haptic = table(['Haptic', 'When', 'Not for'], [
    ('Notification', 'Something needs you', 'Opening Review (today)'),
    ('Start · Stop', 'Recording starts · stops', '—'),
    ('Click', 'Ticks while holding to allow; the finger leaving or re-entering Hold to speak', 'Ordinary taps. Today 38 places play it; Apple means it for progress in steps'),
    ('Success · Failure', 'Allowed, sent · not sent, can’t reach', 'Anything still on its way')])
spec('v2-ds-watch-standard', 'PocketIon v4 · Watch standard', 'Watch · the standard', 'One frame, nine colours, three text sizes, four gaps, eight parts, five moves. Every Watch page is built from these and nothing else.', 2740,
     compare, sec('Colour', colour), sec('Type', typ), sec('Space', space + '<div style="height: 14px"></div>' + fixed), sec('Parts', parts), sec('Moves', moves), sec('Curves and loops', curves), sec('Haptics', haptic))


# ---------------------------------------------------------------- 2 · flow, text, files, asks
def flow_map():
    s = .78
    w, h = round(WW * s), round(WH * s)
    X = [0, 262, 602, 942, 1282]
    Y = [0, 250, 500]
    cell = lambda x, y, t, body: f'<div style="position: absolute; left: {x}px; top: {y}px; width: {w}px"><div style="font-size: 13px; font-weight: 700; padding-bottom: 8px">{t}</div>{thumb(body, s)}</div>'
    box = lambda x, y, t, sub: (f'<div style="position: absolute; left: {x}px; top: {y}px; width: {w}px; height: 74px; box-sizing: border-box; border-radius: 16px; border: 1px dashed {D["hair2"]}; padding: 14px 16px"><div style="font-size: 13px; font-weight: 700">{t}</div><div style="font-size: 12px; color: {D["sec"]}; padding-top: 2px">{sub}</div></div>')
    mid = lambda r: Y[r] + 27 + h / 2
    lines, labs = '', ''

    def arrow(x1, y1, x2, y2, t, both=True, ly=None):
        nonlocal lines, labs
        mx = (x1 + x2) / 2
        d = f'M{x1} {y1} L{x2} {y2}' if y1 == y2 else f'M{x1} {y1} C{mx} {y1} {mx} {y2} {x2} {y2}'
        lines += f'<path d="{d}" fill="none" stroke="#5B5E66" stroke-width="1.6" marker-end="url(#wa)" {"marker-start=" + chr(34) + "url(#wb)" + chr(34) if both else ""}/>'
        labs += f'<span style="position: absolute; left: {mx - 70}px; top: {(ly if ly is not None else (y1 + y2) / 2) - 24}px; width: 140px; text-align: center; font-size: 12px; font-weight: 600; color: {D["sec"]}">{t}</span>'
    g = 10
    arrow(X[0] + w + g, mid(1), X[1] - g, mid(1), 'Open', False)
    arrow(X[1] + w + g, mid(1), X[2] - g, mid(1), 'Push')
    arrow(X[1] + w + g, mid(1) - 40, X[2] - g, mid(0), 'Push', ly=mid(0) + 40)
    arrow(X[1] + w + g, mid(1) + 40, X[2] - g, mid(2), 'Swap', ly=mid(2) - 34)
    arrow(X[2] + w + g, mid(1), X[3] - g, mid(1), 'Rise')
    arrow(X[2] + w + g, mid(1) + 40, X[3] - g, mid(2), 'Swap', ly=mid(2) - 34)
    arrow(X[2] + w + g, mid(1) - 40, X[3] - g, Y[0] + 100, 'Row says Ready', False, ly=Y[0] + 118)
    arrow(X[4] - g, mid(1), X[3] + w + g, mid(1), 'Rise', False)
    arrow(X[4] - g, mid(2), X[3] + w + g, mid(2), 'Open', False)
    svg_ = (f'<svg width="1624" height="730" style="position: absolute; left: 0; top: 0"><defs><marker id="wa" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="7" markerHeight="7" orient="auto"><path d="M1 1 7 4 1 7" fill="none" stroke="#8B8E96" stroke-width="1.4"/></marker>'
            f'<marker id="wb" viewBox="0 0 8 8" refX="1" refY="4" markerWidth="7" markerHeight="7" orient="auto"><path d="M7 1 1 4 7 7" fill="none" stroke="#8B8E96" stroke-width="1.4"/></marker></defs>{lines}</svg>')
    return (f'<div style="position: relative; height: 730px">{svg_}{labs}' + box(X[0], mid(1) - 37, 'Watch face', 'App, or complication')
            + cell(X[1], Y[1], 'Home', H.settled()) + cell(X[2], Y[0], 'Devices', H.devices()) + cell(X[2], Y[1], 'Conversation', asks()) + cell(X[2], Y[2], 'New task', V.holding())
            + box(X[3], Y[0] + 63, 'iPhone or Mac', 'Files, plans, changes, long replies') + cell(X[3], Y[1], 'Approve', ask()) + cell(X[3], Y[2], 'Reply', V.replying())
            + box(X[4], mid(1) - 37, 'Notification', 'It needs you') + box(X[4], mid(2) - 37, 'Shortcut', 'Speak complication, Siri')
            + '</div>')


r_text = line(mini('Working', 'Five lines, then stop', 'The latest reply only, cut at a word. “More on iPhone” when there is more.', running()),
              mini('Done', 'Files say what they are', 'Name and type, never the content. One line says where to read them.', done()),
              mini('Tap a file', 'The row answers', '“Ready on iPhone” in place for 3 s. No page, no toast.', done(0)),
              mini('Plan', 'To review', 'Same row. Read it elsewhere, then hold to reply from here.', plan()),
              note('Conversation is one screen, not a chat log', ['Where it stands, the last thing it said, what it made. Nothing else.', 'The pill is the one thing to do: Hold to reply, or Review in white when it waits for you.',
                                                                  '“Ready on iPhone” is what really happens: PocketIon there is on that page when you pick the phone up. The Watch can’t light the phone up, so it no longer says “Opened”.',
                                                                  'On the Mac there is nothing to send: the conversation is already there.']))
r_ask = line(mini('Ask', 'The whole command', 'Question, command, answer. The pill is On iPhone: a second tap on the same spot can’t allow or deny.', ask()),
             mini('Hold', 'Holding', 'Emerald fills. Let go early and nothing happens.', ask(0.58)),
             mini('Too long', 'Not on the Watch', 'If the whole command doesn’t fit above the buttons there is no Allow here, only Deny and On iPhone.', too_long(), True),
             mini('Live', 'Open, hand over, back', 'Plays on the canvas: v2-watch-flow-motion.', flow_motion()),
             note('Never allow what you can’t see', ['Today a command is cut to three lines with Hold to allow right under it; the rest is on a second page. The dangerous half can be the hidden half.',
                                                     'The same goes for Proceed on a plan and Accept all on changes: with the content on the iPhone, so are those two buttons.',
                                                     'Saying no is always safe, so Deny stays, also for long commands. After Deny the pill is Hold to reply: tell it what to do instead.']))
limits = table(['Text', 'Lines', 'When it’s longer'], [
    ('Page name, row title, second line, file name, toast', '1', '“…” at the end'),
    ('Agent’s reply', '5 — 3 when an ask or files follow', 'Cut at a word with “…”, then “More on iPhone”'),
    ('Card text', '2, at most 3', 'Rewrite it'),
    ('A command to approve', '4, whole — what fits above the buttons on 46 mm, without scrolling', 'No Allow on the Watch'),
    ('What you said', '2, once it is sent', '“…”. All of it is on the iPhone')])
kinds = table(['It made', 'Shown as', 'Tile', 'It made ', 'Shown as ', 'Tile '], [
    ('Plan, walkthrough, task list', 'Plan · Markdown', 'Page', '<b>Image · video</b>', 'login.png · Image', 'Picture'),
    ('HTML page', 'coverage.html · HTML page', 'Globe', '<b>PDF · notebook · link</b>', 'report.pdf · PDF', 'Page, globe for links'),
    ('Code file', 'batch.go · Go', '&lt; &gt;', '<b>Changed files</b>', '3 files changed · +40 −6', 'Two pages'),
    ('Code or a table inside a reply', 'Left out of the text; a row “Code · Go” or “Table”', '&lt; &gt;', '<b>Anything else</b>', 'data.parquet · PARQUET', 'Box')])
rl = rules([('Depth', 'Two levels: Home, then a conversation or Devices. Approve and voice sit on top and always return to where they came from.'),
            ('Circle · pill', 'The circle is where you are or the way out: host, back, cancel. The pill is the main action. With a mic you hold it: Hold to speak, Hold to reply. Without one you tap it: Review, On iPhone. White when it is waiting for you.'),
            ('Bottom', 'Only an ask has buttons at the bottom, away from the spot you just tapped.'),
            ('Gestures', 'Tap, scroll, swipe back, and two holds that both say so on the button: Hold to speak, Hold to allow. Double Tap does the pill, or Hold to allow on an ask. No hidden long press, no swipe actions.'),
            ('Files', 'At most three rows, newest first, then “2 more on iPhone”. No previews, no line counts except for changes.'),
            ('Clean text', 'The iPhone sends the first paragraph of the last reply as plain words: no #, **, tables or links. Up to 280 characters, with a flag when there is more. Today it sends the raw text cut at 180, even in the middle of a word.'),
            ('Off the Watch', 'Plan points and Proceed, changed-files pages and Accept all, command details, Always allow, Say yes / no. All of them stay on the iPhone.')])
spec('v2-ds-watch-flow', 'PocketIon v4 · Watch flow', 'Watch · flow, text and files', 'See where it stands, answer, speak, hand over. Two levels deep, five lines at most, and files open on the iPhone or the Mac.', 2600,
     sec('Flow', flow_map()), r_text, r_ask, sec('How much text', limits), sec('Files', kinds), sec('Rules', rl))
print('watch standard ok')
