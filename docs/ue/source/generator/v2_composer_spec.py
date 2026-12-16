"""Spec board: model chip in the composer (when a new turn can start) vs. one-row composer while a turn runs."""
import io, contextlib
from v2common import *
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
    others = ''.join(f'<div style="display: flex; align-items: center; height: 32px; padding: 0 12px; font-size: 12px; border-top: {"none" if i == 0 else "1px solid " + t["hair"]}">{n}</div>' for i, n in enumerate(('Gemini 4 Carbon', 'Claude Opus 5.5', 'Claude Sonnet 5.5')))
    card = lambda inner, extra='': f'<div style="border-radius: 14px; background: rgba(255,255,255,0.05); border: 1px solid {t["hair"]}; {extra}">{inner}</div>'
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.4); z-index: 3"></div>'
            f'<section style="position: absolute; left: 5px; right: 5px; bottom: 5px; top: 150px; z-index: 4; border-radius: 32px; padding: 6px 12px 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; {lg_sheet(th)}">'
            f'<span style="align-self: center; width: 30px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.28)"></span>'
            f'<div style="display: flex; align-items: center"><span style="width: 44px"></span><span style="flex: 1; text-align: center; font-size: 13px; font-weight: 600">Model</span><span style="width: 44px; height: 26px; border-radius: 13px; font-size: 11px; font-weight: 600; display: flex; align-items: center; justify-content: center; {glass_in(th)}">Done</span></div>'
            + card(f'<div style="display: flex; align-items: center; gap: 8px; height: 38px; padding: 0 10px"><span style="width: 24px; height: 24px; border-radius: 12px; display: flex; align-items: center; justify-content: center; background: rgba(142,180,255,0.16); color: #8EB4FF">{fi("sparkle", 12, "#8EB4FF")}</span><span style="flex: 1; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 12px; font-weight: 600">Orchestrator</span><span style="font-size: 10px; color: {SEC}">Neon plans · Hydrogen executes</span></span>{ic("chev_r", 11, SEC, 2.4)}</div>')
            + card(f'<div style="padding: 9px 10px; display: flex; flex-direction: column; gap: 7px"><div style="display: flex; align-items: center; font-size: 13px; font-weight: 600"><span style="flex: 1">Gemini 4 Neon</span>{ic("check", 13, INK, 2.6)}</div>'
                   f'<div style="display: flex; justify-content: space-between; font-size: 10px; color: {SEC}"><span>Thinking</span><span>Uses more quota</span></div>'
                   f'<div style="display: flex; gap: 2px; padding: 2px; border-radius: 13px; background: rgba(255,255,255,0.06)">{seg_}</div></div>', 'border-color: rgba(255,255,255,0.16)')
            + card(others)
            + f'<span style="font-size: 10.5px; color: {SEC}; padding: 0 4px">Applies from your next message, in this conversation.</span></section>')


collapsed = TS.composer(False)
run_typing = f'<div style="margin: 0 10px">{composer_idle(th, text="Use 1000/s on staging", scale=0.78)}</div>'
p1 = frame('① Collapsed', 'Empty and keyboard down: one row (+ · text · mic), so the conversation keeps the room. Tap anywhere on it to expand.', TS.bubble('Workspace folder 504') + done + answer, collapsed)
p2 = frame('② Expanded', 'Focused (or holding a draft): two rows. Text on top; + · model chip · mic / Send below. Same as Claude and Codex.', answer, typing + kbd)
p3 = frame('③ Tap the chip', 'Opens the same Model sheet as before (Orchestrator, model + thinking level). Done or a swipe returns to the draft; the chip shows the new choice.', TS.bubble('Workspace folder 504') + done + answer, pressed + mini_model_sheet())
p4 = frame('④ Running', 'Collapsed: one row with Stop. Expanded: the chip stays (it applies to what you queue or steer); Send keeps its long-press menu.', TS.earlier(18) + TS.current, run_typing + kbd, TS.strip('work'))

rules = [
    ('Two states', 'Collapsed = empty and not focused: one row, + · placeholder · mic (Stop while a turn runs). Expanded = focused or holding a draft: text on top, + · model chip · mic/Send (· Stop while running) below.'),
    ('Chip', 'Right after +. “Gemini 4 Neon · High”, full name. The chip hugs its text and is laid out before the empty space (iOS .layoutPriority(1); Android no width cap) — no fixed max width. Only when the row really runs out of room does the name shorten, in the middle (“Gemini…4 Neon”), keeping the version; the level never shortens. Tap → the Model sheet; the choice applies from the next message, for this conversation.'),
    ('Draft kept', 'Keyboard down with text still in the field → stays expanded, so the draft and Send stay visible. Clearing it collapses on blur.'),
    ('+ sheet', 'Model leaves the + sheet (“This conversation” keeps Permission). /model opens the same sheet. One visible entry.'),
    ('Sizes', 'iOS: collapsed 50 capsule; expanded radius 29, text 16, toolbar 38 (+ 38 · chip 36 .glass · Send 38 .glassProminent). Android: collapsed 56; expanded radius 28 surfaceContainerHigh, + 48 icon button, assist chip 32 with arrow_drop_down, Send 48 rounded square outside.'),
    ('Motion', 'Expand/collapse: composer spring 0.25 / 1.0 (iOS), fastSpatial 0.9 / 1400 (Android); the toolbar fades in 120 ms after the field grows. Chip label: numericText / 150 ms; width springs 0.30 / 0.82.'),
    ('Accessibility', 'Chip label: “Model: Gemini 4 Neon, thinking High. Change model”. Large Dynamic Type: the chip wraps under + before the level truncates.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {t["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Model in the composer</h1>
  <span style="font-size: 15px; color: {SEC}">Collapsed is one row; expanded is two rows with the model chip — the same pattern as Claude and Codex. iOS shown; Android uses an M3 assist chip.</span></div>
  <div style="display: flex; gap: 28px">{''.join([p1, p2, p3, p4])}</div>
  <div style="max-width: 1300px">{rule_html}</div>
</div>'''
page('v2-ds-composer-model', 'PocketIon v2 · Model in the composer', body, 1440, 1160, th, bg='#0B0C0E')
print('composer spec ok')
