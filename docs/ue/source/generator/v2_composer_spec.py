"""Spec board: the composer. One row that never moves, a line of text above it when there is more to say."""
import io, contextlib
from v2common import *
from v2spec import UE
with contextlib.redirect_stdout(io.StringIO()):
    import v2_turnstates as TS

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
    ('What you add', 'A command, a skill, a file, a picture: 32 high, starts at 16 like the text, grey fill (ink 6 % light, 10 % dark), Subhead medium in ink, ✕ in muted. No border, no glass, no blue. The glyph keeps the colour it has elsewhere: Automations violet, skills and plugins cyan, Browser green, a file its own icon. In a message that is sent it is its glyph (15) and its name in medium, on the text’s own line: no box, and the line isn’t taller than the others. It isn’t blue, because nothing opens. While you still type /… or @…, that text is blue and has no fill.'),
    ('The model', f'The capsule stays as it is: “{MODEL_NAME} · {MODEL_EFFORT} ⌄”, {C["button"]} high like the button at the other end, Subhead semibold in ink, the level in secondary. Android: Material’s assist chip, 32. Only when the row runs out of room does the name shorten, in the middle, keeping the version; the level never does. Tap → the Model sheet.'),
    ('Two states', 'One row: empty and not focused. Two: focused, holding a draft or a file. Keyboard down with text in it: stays, so the draft and Send stay in sight.'),
    ('Speaking', 'The same row again: ✕ where the + was, ■ where the button was, the wave between them.'),
    ('Motion', 'Height: composer spring 0.25 / 1.0 (iOS), fastSpatial 0.9 / 1400 (Android). The model fades in after 120 ms. Its label: numericText / 150 ms; width 0.30 / 0.82.'),
    ('Read aloud', f'“Model: {MODEL_NAME}, thinking {MODEL_EFFORT}. Change model”. At the largest text sizes the model goes under the +, the level isn’t cut.'),
]
def what_you_add():
    head_ = f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 16px; font-weight: 700">What you add to a message</span><span style="font-size: 13px; color: {SEC}">In the composer a grey chip, no border. In a message that is sent, a word of the sentence. The colour is only in the glyph, the one it has in the sidebar and the + sheet.</span></div>'
    def col_(x):
        tt = T[x]
        lab = lambda a, b: f'<div style="display: flex; align-items: center; gap: 12px; min-height: 40px"><span style="width: 116px; flex: none; font-size: 12px; color: {tt["sec"]}">{a}</span>{b}</div>'
        comp = added(x, 'automation') + added(x, 'skill', 'api-review') + added(x, 'browser')
        sent = f'<span style="background: {tt["bubble"]}; padding: 10px 14px; border-radius: 20px 20px 6px 20px; font-size: 16px; line-height: 22px; max-width: 330px">Good. Let {said(x, "skill", "api-review")} check the transfers endpoint, then {said(x, "browser")} the staging page</span>'
        return f'<div style="flex: 1; border-radius: 22px; background: {tt["canvas"]}; border: 1px solid {t["hair2"]}; padding: 16px 20px; box-sizing: border-box; color: {tt["ink"]}; display: flex; flex-direction: column; gap: 12px">{lab("In the composer", comp)}{lab("In your message", sent)}</div>'
    return f'<div style="display: flex; flex-direction: column; gap: 14px">{head_}<div style="display: flex; gap: 28px">{col_("light")}{col_("dark")}</div></div>'


rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {t["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The composer</h1>
  <span style="font-size: 15px; color: {SEC}">One row that never moves. With more to say, the text goes up a line and the model’s capsule takes its place. Sizes: composer in ue-spec.json.</span></div>
  <div style="display: flex; gap: 64px">{measured('ios')}{measured('and')}</div>
  <div style="display: flex; gap: 28px">{''.join([p1, p2, p3, p4])}</div>
  {what_you_add()}
  <div style="max-width: 1500px">{rule_html}</div>
</div>'''
page('v2-ds-composer-model', 'PocketIon v9 · The composer', body, 1680, 2102, th, bg='#0B0C0E')
print('composer spec ok')
