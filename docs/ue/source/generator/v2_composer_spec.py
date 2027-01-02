"""Spec board: the composer. One row that never moves, a line of text above it when there is more to say."""
import io, contextlib
from v2common import *
from v2spec import UE
with contextlib.redirect_stdout(io.StringIO()):
    import v2_turnstates as TS
    import v2_longtext as LT
    import v2_composer_budget as CB
    import v2_approve_offline as AO
    import v2_home_unread as HU
    import v2_attached as AT
    import v2_pages as P

th = 'dark'
t = T[th]
SEC, INK, MUT = t['sec'], t['ink'], t['muted']


def frame(label, sub, stream, comp, top_extra=''):
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700">{label}</span>'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 64px">{sub}</span>'
            f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; border: 1px solid {t["hair2"]}; padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden; position: relative">'
            f'{TS.nav()}{top_extra}<div style="flex: 1; display: flex; flex-direction: column; justify-content: flex-end; gap: 8px; padding: 0 12px; overflow: hidden">{stream}</div>{comp}</div></div>')


answer = f'<p style="margin: 0; font-size: 13px; line-height: 1.45; color: {t["body"]}">The 504 comes from SearchFiles timing out on large folders. I added a 10 s limit and a retry…</p>'
done = TS.done_row
idle = f'<div style="margin: 0 10px">{composer_idle(th, placeholder="Ask anything…", scale=0.78)}</div>'
typing = f'<div style="margin: 0 10px">{composer_idle(th, text="Now add a retry budget per tenant", scale=0.78)}</div>'
pressed = f'<div style="margin: 0 10px">{composer_idle(th, placeholder="Ask anything…", scale=0.78, pressed=True)}</div>'
kbd = f'<div style="height: 150px; margin: 0 -1px -14px; background: #2A2B2E; border-radius: 0 0 38px 38px; display: flex; align-items: center; justify-content: center; font-size: 11px; color: {SEC}; flex: none">keyboard</div>'


def mini_model_sheet():
    seg_ = ''.join(f'<span style="flex: 1; height: 22px; border-radius: 11px; display: flex; align-items: center; justify-content: center; font-size: 10px; {("font-weight: 600; background: rgba(255,255,255,0.16)" if x == "High" else "color: " + SEC)}">{x}</span>' for x in ('Low', 'Medium', 'High', 'Extra High'))
    others = ''.join(f'<div style="display: flex; align-items: center; height: 32px; padding: 0 12px; font-size: 12px; border-top: {"none" if i == 0 else "1px solid " + t["hair"]}">{n}</div>' for i, n in enumerate(('Quill 4 Flash', 'Marble 5 Large', 'Marble 5 Mid')))
    card = lambda inner, extra='': f'<div style="border-radius: 14px; background: rgba(255,255,255,0.05); border: 1px solid {t["hair"]}; {extra}">{inner}</div>'
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.4); z-index: 3"></div>'
            f'<section style="position: absolute; left: 5px; right: 5px; bottom: 5px; top: 150px; z-index: 4; border-radius: 32px; padding: 6px 12px 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; {lg_sheet(th)}">'
            f'<span style="align-self: center; width: 30px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.28)"></span>'
            f'<div style="display: flex; align-items: center"><span style="width: 44px"></span><span style="flex: 1; text-align: center; font-size: 13px; font-weight: 600">Model</span><span style="width: 44px; height: 26px; border-radius: 13px; font-size: 11px; font-weight: 600; display: flex; align-items: center; justify-content: center; {glass_in(th)}">Done</span></div>'
            + card(f'<div style="display: flex; align-items: center; gap: 8px; height: 38px; padding: 0 10px"><span style="width: 24px; height: 24px; border-radius: 12px; display: flex; align-items: center; justify-content: center; background: rgba(142,180,255,0.16); color: #8EB4FF">{fi("sparkle", 12, "#8EB4FF")}</span><span style="flex: 1; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 12px; font-weight: 600">Orchestrator</span><span style="font-size: 10px; color: {SEC}">Pro plans · Lite executes</span></span>{ic("chev_r", 11, SEC, 2.4)}</div>')
            + card(f'<div style="padding: 9px 10px; display: flex; flex-direction: column; gap: 7px"><div style="display: flex; align-items: center; font-size: 13px; font-weight: 600"><span style="flex: 1">Quill 4 Pro</span>{ic("check", 13, INK, 2.6)}</div>'
                   f'<div style="display: flex; justify-content: space-between; font-size: 10px; color: {SEC}"><span>Thinking</span><span>Uses more quota</span></div>'
                   f'<div style="display: flex; gap: 2px; padding: 2px; border-radius: 13px; background: rgba(255,255,255,0.06)">{seg_}</div></div>', 'border-color: rgba(255,255,255,0.16)')
            + card(others)
            + f'<span style="font-size: 10.5px; color: {SEC}; padding: 0 4px">Applies from your next message, in this conversation.</span></section>')


collapsed = TS.composer(False)
run_typing = f'<div style="margin: 0 10px">{composer_idle(th, text="Use 1000/s on staging", scale=0.78)}</div>'
p1 = frame('① Collapsed', 'Empty and keyboard down: one row (+ · text · mic), so the conversation keeps the room. Tap anywhere on it to expand.', TS.bubble('Workspace folder 504') + done + answer, collapsed)
p2 = frame('② Expanded', 'Focused, or holding a draft: the text goes up a line, the model’s capsule takes its place. + and the button stay where they were.', answer, typing + kbd)
p3 = frame('③ Tap the model', 'Opens the same Model sheet as before (Orchestrator, model + thinking level). Done or a swipe returns to the draft; the composer shows the new choice.', TS.bubble('Workspace folder 504') + done + answer, pressed + mini_model_sheet())
p4 = frame('④ Running', 'Collapsed: one row with Stop. Expanded: the model stays (it applies to what you queue or steer); Send keeps its long-press menu.', TS.earlier(18) + TS.current, run_typing + kbd, TS.strip('work'))

C = {k: v[1] for k, v in UE['size']['composer'].items()}
A_ = {k: v[2] for k, v in UE['size']['composer'].items()}
BLUE = tone(th, 'blue')


def measured(plat, sc=2.0):
    """The two states over each other with the lines everything sits on. What is on a line in one is on it in the other."""
    ios = plat == 'ios'
    M = C if ios else A_
    w, c, x_ = 370 if ios else 380, M['inset'] + M['button'] / 2, M['inset'] + M['button'] + 8
    one = (f'<div style="height: {M["height"]}px; border-radius: {M["corner"]}px; display: flex; align-items: center; gap: 8px; padding: 0 {M["inset"] - 1}px; box-sizing: border-box; {glass(th)}"><span style="width: {M["button"]}px; display: flex; justify-content: center">{ic("plus", 24, sw=2)}</span>'
           f'<span style="flex: 1; font-size: 16px; color: {MUT}">Ask anything…</span><span style="width: {M["button"]}px; display: flex; justify-content: center">{ic("mic", 24, sw=2)}</span></div>')
    if ios:
        two = composer_idle(th, text='Now add a retry budget per tenant')
    else:
        chip = (f'<span style="height: 32px; padding: 0 8px 0 12px; border-radius: 8px; border: 1px solid {t["hair2"]}; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; box-sizing: border-box">{MODEL_NAME}<span style="color: {SEC}">· {MODEL_EFFORT}</span>{ic("chev_d", 18, SEC, 2.2)}</span>')
        two = (f'<div style="border-radius: 28px; padding: 14px 3px 3px; box-sizing: border-box; {glass(th)}"><div style="padding: 0 12px 4px; font-size: 16px">Now add a retry budget per tenant</div><div style="display: flex; align-items: center; gap: 8px"><span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("plus", 24, sw=2)}</span>'
               f'{chip}<span style="flex: 1"></span><span style="width: 48px; display: flex; justify-content: center"><span style="width: 40px; height: 40px; border-radius: 20px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center">{ic("up", 22, sw=2.4)}</span></span></div></div>')
    lines = [(16, '16'), (c, f'{c:g}'), (x_, f'{x_:g}'), (w - c, f'{c:g}')]
    g = ''.join(f'<span style="position: absolute; left: {x * sc:.1f}px; top: 26px; bottom: 0; width: 1px; background: {rgba(BLUE, 0.55)}"></span><span style="position: absolute; left: {x * sc - 20:.1f}px; top: {0 if i % 2 == 0 else 0}px; width: 40px; text-align: center; font-size: 13px; font-weight: 600; color: {BLUE}">{n}</span>' for i, (x, n) in enumerate(lines))
    h = 220
    return (f'<div style="width: {w * sc:.0f}px; flex: none; display: flex; flex-direction: column; gap: 14px"><span style="font-size: 16px; font-weight: 700">{"iPhone" if ios else "Android"}</span><div style="position: relative; height: {h * sc:.0f}px; overflow: hidden"><div style="position: absolute; left: 0; top: 40px; width: {w}px; transform: scale({sc}); transform-origin: 0 0; display: flex; flex-direction: column; gap: 22px">{one}{two}</div>{g}</div></div>')


rules = [
    ('One row that never moves', f'+ on the left and one button on the right, {C["button"]} each, {C["inset"]} from the sides and the bottom (Android {A_["button"]} and {A_["inset"]}). With text, the text goes up a line and the model’s capsule takes its place. Nothing else changes place, so the eye and the thumb find them again.'),
    ('One corner', f'{C["corner"]} in both states (Android {A_["corner"]}). It is the button and its distance: {C["button"]} / 2 + {C["inset"]}.'),
    ('One left edge', 'The text starts 16 from the edge, and so does the + under it.'),
    ('One button', 'Send, stop and speak are one button, always inside the box. It is solid when there is something to send, a grey circle with a square to stop, a bare microphone when empty. On Android it was outside: the box got 56 narrower with the first letter, and the button was in another place than the microphone. Now both phones do the same.'),
    ('A pair', 'The + and the microphone are as big, as heavy and as dark: Icon.bar, medium, ink.'),
    ('What you name', 'A command, a skill, a plugin, a file, a rule, a conversation is a word of the sentence, where the cursor was. A capsule 20 high (Android corner 6), 6 inside, ink 7 % in light and 12 % in dark; its glyph 15, 3 to the name; the text’s own size, medium, ink. The line stays as high as the others. No border, no blue, no ✕. The glyph keeps the colour it has elsewhere: Automations violet, skills and plugins cyan, Browser green, a file its own icon, any other command the terminal in ink.'),
    ('One letter', 'The cursor is never inside a name, and a name is never broken over two lines; a long one is shortened in the middle. One Backspace takes it, Undo brings it back, a tap selects it. Cut and Copy take its text, /plan or @bucket.go.'),
    ('By hand', 'A name typed to its end, then a space, is the same as one that was picked. One that nobody knows stays text.'),
    ('One order', 'What you see is what is sent: words and names in the order they stand in. In the message, in the queue, in a draft that comes back.'),
    ('What you hand over', 'A picture, a video, sound, pasted text, a quote, a file from this phone: it lies above the text. It has something to look at, and no place in a sentence.'),
    ('One row of them', 'It scrolls sideways, to both edges of the box. So the box is 64 higher with one as with seven, the text and the button stay where they are, and no list scrolls inside another in the same direction. What is cut at the edge says that there is more.'),
    ('Two shapes', 'A picture or a video: 56 × 56. All else: 120 × 56, as wide as two pictures and the gap. Its beginning in two lines, then what it is and how long: Text · 403 lines, Quote · 3 lines, PDF · 2.4 MB. 8 between them, corner 12.'),
    ('The newest', 'Joins at the end and comes into view, 250 ms. Until it is there its room has a ring. Taking one away leaves the row where it is. A draft that comes back shows its beginning.'),
    ('Its ✕', '20, 4 inside the corner, so no edge can cut it. Room to touch: 36 on iPhone, 40 on Android, up and into the gap, never over the next one. Remove is on the page that a tap opens, too, in full size.'),
    ('A tap on it', 'A picture: full screen, you swipe to the others. A card: the whole text. ✕ brings you back to the same place in the row.'),
    ('The model', f'The capsule stays as it is: “{MODEL_NAME} · {MODEL_EFFORT} ⌄”, {C["button"]} high like the button at the other end, Subhead semibold in ink, the level in secondary. Android: Material’s assist chip, 32. Only when the row runs out of room does the name shorten, in the middle, keeping the version; the level never does. Tap → the Model sheet.'),
    ('Two states', 'One row: empty and not focused. Two: focused, holding a draft or a file. Keyboard down with text in it: stays, so the draft and Send stay in sight.'),
    ('Speaking', 'The same row again: ✕ where the + was, ■ where the button was, the wave between them.'),
    ('Motion', 'Height: composer spring 0.25 / 1.0 (iOS), fastSpatial 0.9 / 1400 (Android). The model fades in after 120 ms. Its label: numericText / 150 ms; width 0.30 / 0.82.'),
    ('Read aloud', f'“Model: {MODEL_NAME}, thinking {MODEL_EFFORT}. Change model”. At the largest text sizes the model goes under the +, the level isn’t cut.'),
]
def what_you_add():
    x = 'light'
    tt = T[x]
    blue = lambda w: f'<span style="color: {tone(x, "blue", True)}">{w}</span>'
    n = lambda *a, **k: named(x, *a, **k)
    go, store = ('file', 'bucket.go'), ('file', 'store.go')
    box = lambda text, cards=None, h=112: f'<div style="position: relative; height: {h}px; margin: 0 -12px">{LT.ios_composer(x, 0, text, cards or [])}</div>'
    menu = (f'<div style="position: absolute; left: 62px; top: -46px; height: 40px; border-radius: 20px; padding: 0 6px; display: flex; align-items: center; z-index: 6; {glass(x)}">'
            + '<span style="width: 1px; height: 18px; background: rgba(12,13,16,.12)"></span>'.join(f'<span style="padding: 0 14px; font-size: 15px">{w}</span>' for w in ('Cut', 'Copy')) + '</div>')
    bubble = (f'<div style="display: flex; justify-content: flex-end; height: 112px; align-items: flex-end"><span style="background: {tt["bubble"]}; padding: 10px 14px; border-radius: 20px 20px 6px 20px; font-size: 16px; line-height: 22.4px; max-width: 320px; box-sizing: border-box">'
              f'{said(x, "plan")} {said(x, "skill", "api-review")} Compare {said(x, *go)} with {said(x, *store)}, then fix the slower one</span></div>')
    cells = [('You type it', 'Blue while it is typed, and only then. The list is over the box.', box(f'Compare {blue("@buck")}')),
             ('You pick it', 'It becomes one word, where you typed it. The cursor is behind it.', box(f'Compare {n(*go)} ')),
             ('As many as you need', 'They run on with the text, in your order, and wrap with it.', box(LT.compare(x), h=136)),
             ('It is one letter', 'One Backspace takes it. A tap selects all of it, with the system’s menu.', f'<div style="position: relative">{menu}{box(f"Compare {n(*go, on=True)} with {n(*store)}").replace(CB.caret(x), "")}</div>'),
             ('You send it', 'The same words in the same order, without the grey.', bubble),
             ('What you hand over', 'Pictures, pasted text, quotes, files from this phone lie above the text, each with its ✕.', box('Turn this into a plan', [AT.pic(x, 1), LT.in_composer(x)], h=170))]
    card = lambda a, b, c: (f'<div style="border-radius: 22px; background: {tt["canvas"]}; border: 1px solid {t["hair2"]}; padding: 18px 24px 22px; box-sizing: border-box; color: {tt["ink"]}; display: flex; flex-direction: column; justify-content: space-between; gap: 22px; width: 406px; height: 268px">'
                            f'<div><div style="font-size: 14px; font-weight: 700">{a}</div><div style="font-size: 12.5px; line-height: 1.4; color: {tt["sec"]}">{b}</div></div>{c}</div>')
    head_ = f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 16px; font-weight: 700">What you add to a message</span><span style="font-size: 13px; color: {SEC}">What you name is a word of the sentence: a command, a skill, a plugin, a file, a rule, a conversation. What you hand over lies above it.</span></div>'
    rows = ''.join(f'<div style="display: flex; gap: 24px">{"".join(card(*c) for c in cells[k:k + 3])}</div>' for k in (0, 3))
    return f'<div style="display: flex; flex-direction: column; gap: 18px">{head_}{rows}</div>'


RUNS = [('Dark mode for settings page', 'Updating the settings screens…', '12m'), ('Fix flaky TestSettlementBatch', 'Running the flaky test 200 times…', '4m'), ('Upgrade to Go 1.25', 'Fixing the deprecated crypto calls…', '31m'), ('Nightly dependency audit', 'Checking 214 modules…', '2m')]


def things(x, out=False):
    """Two pictures, a long text, four more pictures, in the order they were pasted."""
    return [AT.pic(x, 0, out=out), AT.pic(x, 1, out=out), AT.card(x, 'goroutine 218 [select]: ledger/ratelimit', 'Text', '403 lines')] + [AT.pic(x, n, out=out) for n in (4, 3, 6, 5)]


def home_with(x, plat, box, high):
    """Home with one list, and a composer that holds something."""
    body = list_head(x, f'Running · {len(RUNS)}', plat=plat) + (HU.card(x, [HU.r_run(x, n) for n in RUNS]) if plat == 'ios' else runs_and(x))
    pg = AO.home(x, plat, AO.capsule(x, plat), body)
    cut, low, now = ('bottom: 28px; height: 50px', 28, 'bottom: 90px') if plat == 'ios' else ('bottom: 24px; height: 56px', 24, 'bottom: 96px')
    i = pg.rindex('<div', 0, pg.index(cut))
    return pg[:i].replace(now, f'bottom: {low + high + 12}px') + box


def runs_and(x):
    tt = T[x]
    pos = lambda i: '20px 20px 4px 4px' if not i else '4px 4px 20px 20px' if i == len(RUNS) - 1 else '4px'
    return '<div style="display: flex; flex-direction: column; gap: 4px">' + ''.join(
        f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 0 16px; border-radius: {pos(i)}; background: {P.ANDROID[x]["A_CARD"]}; box-sizing: border-box"><span style="width: 40px; display: flex; justify-content: center">{arc(x, 18)}</span>'
        f'<span style="flex: 1; min-width: 0"><span style="display: block; font-size: 16px; font-weight: 500">{a}</span><span style="display: block; font-size: 14px; color: {tt["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{b}</span></span>{ic("chev_r", 20, tt["sec"], 2)}</div>' for i, (a, b, _) in enumerate(RUNS)) + '</div>'


def was(x):
    """As it was: lines that wrap, a limit made for chips 32 high, a scroll in the other lists' direction."""
    tt = T[x]
    old = (f'<span style="display: flex; align-items: center; gap: 8px; position: relative; width: 204px; height: 56px; padding: 0 12px; border-radius: 12px; background: {rgba(tt["ink"], .06)}; border: 1px solid {tt["hair"]}; box-sizing: border-box">{LT.ctile(x, 36, 9)}'
           f'<span><span style="display: block; font-size: 14.5px; font-weight: 600; white-space: nowrap; width: 128px; overflow: hidden; text-overflow: ellipsis">goroutine 218 [select]:</span><span style="font-size: 12.5px; color: {tt["sec"]}">Text · 403 lines</span></span>{AT.cross("text", True)}</span>')
    ln = lambda *c: f'<div style="display: flex; gap: 12px; height: 60px; padding-top: 4px; box-sizing: border-box; flex: none">{"".join(c)}</div>'
    g = lambda n: AT.pic(x, n, out=True)
    rows = ln(g(0), g(1)) + ln(old, g(4)) + ln(g(3), g(6), g(5))
    bar = f'<span aria-hidden="true" style="position: absolute; right: 10px; top: 14px; width: 3px; height: 96px; border-radius: 2px; background: {rgba(tt["ink"], .35)}"></span>'
    b = LT.ios_composer(x, 28, f'<span style="color: {tt["muted"]}">Ask anything, @ files, / actions</span>', [AT.pic(x, 0)])
    i = b.index('<div style="position: relative; overflow: hidden; margin: -14px'); j = b.index('<div style="padding: 0 8px; min-height: 26px', i)
    return b[:i] + f'<div style="height: 140px; margin: -4px 0 -6px; padding: 0 8px; overflow: hidden; display: flex; flex-direction: column; gap: 8px">{rows}</div>{bar}' + b[j:].replace(CB.caret(x), '')


def handed_over():
    ph = lambda x: f'<span style="color: {T[x]["muted"]}">Ask anything, @ files, / actions</span>'
    plain = lambda h, x: h.replace(CB.caret(x), '')
    L, K = 'light', 'dark'
    newest = lambda x, w=358, side=18: AT.end(things(x), w, side)
    now = plain(LT.ios_composer(L, 28, ph(L), things(L), left=newest(L)), L)
    andr = plain(LT.and_composer(24, ph(K), cards=things(K), left=newest(K, 380, 16)), K)
    typed = (mist(K, 150) + LT.I.nav_chat(K) + LT.ios_stream(K, LT.mine(LT.bub(K, 'Run the load test on staging')) + LT.para(K, 'Done. p99 stays under 5 ms up to 1,000 requests a second.'), CB.KB + 8 + 182 + 16)
             + LT.ios_composer(K, CB.KB + 8, 'The second one is from before the fix. What changed between', things(K)) + CB.keyboard(K))
    big = [AT.pic(L, 0).replace('width: 56px; height: 56px', 'width: 103px; height: 103px', 1), AT.card(L, 'goroutine 218 [select]: ledger/ratelimit', 'Text', '403 lines', big=True)]
    large = mist(L, 150) + LT.I.nav_chat(L) + plain(LT.ios_composer(L, 28, '<span style="font-size: 30px; line-height: 38px">What changed here?</span>', big), L)
    ph_ = lambda a, b, x, body, plat='ios', bad=False: LT.mini(f'<span style="color: #F48A81">{a}</span>' if bad else a, b, margins(body) if plat == 'ios' else body, x, .74 if plat == 'ios' else .70, *((390, 844, 'ios') if plat == 'ios' else (412, 915, 'and')))
    phones = ''.join((ph_('Before', 'Three rows in a window for two: of the last one you saw the ✕. It scrolled like the list behind it.', L, home_with(L, 'ios', was(L), 232), bad=True),
                      ph_('Now', 'One row. As high with one as with seven. The newest is in view.', L, home_with(L, 'ios', now, 160)),
                      ph_('While you type', 'From the beginning. The row stays, the text grows under it.', K, typed),
                      ph_('Android', '', K, home_with(K, 'and', andr, 158), 'and'),
                      ph_('Text at 200 %', 'The card gets wider and as high as its lines, the picture with it.', L, large)))
    tt = T[L]
    frame = lambda a, b, c: (f'<div style="border-radius: 22px; background: {tt["canvas"]}; border: 1px solid {t["hair2"]}; padding: 18px 24px 22px; box-sizing: border-box; color: {tt["ink"]}; display: flex; flex-direction: column; justify-content: space-between; gap: 18px; width: 512px; height: 296px">'
                             f'<div><div style="font-size: 14px; font-weight: 700">{a}</div><div style="font-size: 12.5px; line-height: 1.4; color: {tt["sec"]}; max-width: 430px">{b}</div></div>{c}</div>')
    shapes = [AT.pic(L, 2), AT.pic(L, 4, video='0:12'), AT.card(L, 'Two things to fix first: the limit isn’t in the docs', 'Quote', '3 lines'), AT.card(L, 'load-test-results.pdf', 'PDF', '2.4 MB')]
    box = lambda cards, text, left=0: f'<div style="position: relative; height: 172px; margin: 0 -12px">{LT.ios_composer(L, 0, text, cards, left=left).replace("left: 12px; right: 12px", "left: 12px; width: 358px")}</div>'
    joining = [AT.pic(L, n) for n in (0, 1, 2, 3, 4)] + [AT.busy(L)]
    z = lambda l, tp, w, h, c: f'<span style="position: absolute; left: {l}px; top: {tp}px; width: {w}px; height: {h}px; border-radius: 9px; border: 1.5px solid {c}; background: {rgba(c, .14)}; box-sizing: border-box"></span>'
    S_ = 2.1
    touch = (f'<div style="position: relative; height: 172px"><div style="position: absolute; left: 0; top: 30px; width: 200px; transform: scale({S_}); transform-origin: 0 0; display: flex; gap: 8px">{AT.pic(L, 1)}{AT.pic(L, 0)}{AT.pic(L, 3)}{z(28, -8, 36, 36, "#3E7BFA")}{z(92, -8, 36, 36, "#3E7BFA")}{z(156, -8, 36, 36, "#3E7BFA")}</div></div>')
    cells = ''.join((frame('Two shapes', 'A picture or a video is a square. What has words is a card, as wide as two squares: how it begins, what it is, how long.', box(shapes, 'Is this still true?')),
                     frame('One more', 'It joins at the end and comes into view. Until it is there, a ring turns in its place.', box(joining, 'Is this still true?', AT.end(joining))),
                     frame('Take it away', 'The ✕ is inside, no edge cuts it. Blue: room to touch, 36 × 36. The next one slides under the same finger.', touch)))
    head_ = f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 16px; font-weight: 700">Several at once</span><span style="font-size: 13px; color: {SEC}">Pictures, long text, quotes and files in one row above the text. It scrolls sideways.</span></div>'
    return f'<div style="display: flex; flex-direction: column; gap: 18px">{head_}<div style="display: flex; gap: 34px">{phones}</div><div style="display: flex; gap: 24px">{cells}</div></div>'


rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {t["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The composer</h1>
  <span style="font-size: 15px; color: {SEC}">One row that never moves. With more to say, the text goes up a line and the model’s capsule takes its place. Sizes: composer in ue-spec.json.</span></div>
  <div style="display: flex; gap: 64px">{measured('ios')}{measured('and')}</div>
  <div style="display: flex; gap: 28px">{''.join([p1, p2, p3, p4])}</div>
  {what_you_add()}
  {handed_over()}
  <div style="max-width: 1500px">{rule_html}</div>
</div>'''
page('v2-ds-composer-model', 'PocketIon v9 · The composer', body, 1680, 3960, th, bg='#0B0C0E')
print('composer spec ok')
