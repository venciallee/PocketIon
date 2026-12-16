"""Spec board: a finished turn ("Worked for …") opened — steps list, a command opened in place, full-screen output."""
import os, sys, io, contextlib
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_turnstates as TS  # reuse nav / bubble / composer so both boards match

th = 'dark'
t = T[th]
SEC, INK, MUT = t['sec'], t['ink'], t['muted']
EM, EMt = tone(th, 'emerald'), tone(th, 'emerald', True)
CO, COt = tone(th, 'coral'), tone(th, 'coral', True)
HAIR = t['hair']


def lead(inner):
    return f'<span style="width: 26px; display: flex; justify-content: center; flex: none; color: {SEC}">{inner}</span>'


def summary_row(open_, failed=False):
    sub = '7 steps · 2 files changed' + (f'<span style="color: {COt}"> · 1 failed</span>' if failed else '')
    chev = ic('chev_d' if open_ else 'chev_r', 13, SEC, 2.4)
    return (f'<div style="display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 7px 12px">'
            f'{lead(ic("check", 15, SEC, 2.6))}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 13px; font-weight: 600">Worked for 1m 58s</span>'
            f'<span style="font-size: 11px; color: {SEC}">{sub}</span></span>{chev}</div>')


def step(glyph, title, sub='', trail='', mono=False, dim=False):
    tt = f'<span style="font-size: {11.5 if mono else 12.5}px; {MONO if mono else "font-weight: 500"}; color: {INK}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>'
    sb = f'<span style="font-size: 10.5px; color: {SEC}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    return (f'<div style="display: flex; align-items: center; gap: 10px; min-height: 38px; padding: 4px 12px; {"opacity: .5;" if dim else ""}">'
            f'{lead(glyph)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3">{tt}{sb}</span>{trail}</div>')


def div(x=48):
    return f'<div style="height: 1px; background: {HAIR}; margin-left: {x}px"></div>'


def group(*rows, top_div=True):
    out = ''
    for i, r in enumerate(rows):
        out += (div() if i else '') + r
    return f'<div style="border-radius: 14px; background: {t["card"]}; border: 1px solid {HAIR}; overflow: hidden; flex: none">{out}</div>'


def exit_tag(code=0):
    return f'<span style="{MONO}; font-size: 10.5px; font-weight: 600; color: {EMt if code == 0 else COt}">exit {code}</span>'


def chev(kind):
    return {'d': ic('chev_d', 12, SEC, 2.4), 'u': ic('chev_u', 12, SEC, 2.4), 'r': ic('chev_r', 12, SEC, 2.4), 'x': ic('ext', 13, SEC, 2.2)}[kind]


def diffn(a, d):
    return f'<span style="{MONO}; font-size: 10.5px; font-weight: 600"><span style="color: {EMt}">+{a}</span> <span style="color: {COt}">−{d}</span></span>'


TERM = fi('terminal', 14, SEC)
GO = fileicon('go', 15)
ROWS = {
    'thought': step(fi('sparkle', 13, SEC), 'Thought for 12s', '', chev('d')),
    'explored': step(ic('search', 14, SEC, 2.1), 'Explored 6 files · 2 searches', 'router/ · middleware/ · config/', chev('d')),
    'edit1': step(GO, 'Edited ratelimit.go', 'internal/middleware/', diffn(96, 4) + chev('r')),
    'test': step(TERM, 'go test -race ./internal/...', '', exit_tag(0) + chev('d'), mono=True),
    'edit2': step(GO, 'Edited router.go', 'internal/router/', diffn(12, 2) + chev('r')),
    'load': step(TERM, 'vegeta attack -rate=2000/s -duration=30s', '', exit_tag(0) + chev('d'), mono=True),
    'web': step(fi('globe', 13, SEC), 'Read redis.io/docs/…/patterns', 'Rate limiting with Redis', chev('x')),
}

OUT_LINES = ['=== RUN   TestRateLimit/burst', '--- PASS: TestRateLimit/burst (0.21s)', '=== RUN   TestTransfers/limited',
             '--- PASS: TestTransfers/limited (0.34s)', 'PASS', 'ok   ledger/internal/middleware  1.284s', 'ok   ledger/internal/router      0.912s']
CMD_FULL = "go test -race -count=1 ./internal/middleware/... ./internal/router/... -run 'TestRateLimit|TestTransfers'"


def cmd_open():
    head = (f'<div style="display: flex; align-items: center; gap: 10px; min-height: 34px; padding: 4px 12px 0">{lead(TERM)}'
            f'<span style="flex: 1; font-size: 12.5px; font-weight: 500">Ran a command</span>'
            f'<span style="display: flex; align-items: center; gap: 6px">{exit_tag(0)}{chev("u")}</span></div>'
            f'<div style="padding: 2px 12px 0 48px; {MONO}; font-size: 11px; line-height: 1.5; color: {INK}; overflow-wrap: anywhere">{CMD_FULL}</div>')
    lines = ''.join(f'<div style="white-space: pre; overflow: hidden; text-overflow: ellipsis">{l}</div>' for l in OUT_LINES)
    block = (f'<div style="margin: 8px 12px 0 48px; border-radius: 10px; background: {t["code"]}; padding: 7px 9px; {MONO}; font-size: 9.5px; line-height: 1.55; color: {t["body"]}">'
             f'<div style="color: {MUT}; margin-bottom: 2px">··· 207 lines above</div>{lines}</div>')
    meta = (f'<div style="display: flex; align-items: center; gap: 12px; padding: 8px 12px 10px 48px; font-size: 11px; font-weight: 600; color: {SEC}; white-space: nowrap">'
            f'<span style="flex: 1; font-weight: 500">2.4s · 214 lines</span>'
            f'<span style="display: flex; align-items: center; gap: 4px">{ic("copy", 12, SEC, 2.1)}Copy</span>'
            f'<span style="display: flex; align-items: center; gap: 4px">{ic("expand", 12, SEC, 2.1)}Full screen</span></div>')
    return f'<div style="background: rgba(255,255,255,0.025)">{head}{block}{meta}</div>'


answer = f'<p style="margin: 0; font-size: 13px; line-height: 1.45; color: {t["body"]}; flex: none">Added a token-bucket limiter on /transfers. Tests pass with -race and the load test holds 2000 rps…</p>'
ask = TS.bubble('Add a rate limiter, then load test.')


def panel(label, sub, stream, bottom='', running=False, top=False):
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700">{label}</span>'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 64px">{sub}</span>'
            f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; border: 1px solid {t["hair2"]}; padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden; position: relative">'
            f'{TS.nav()}<div style="flex: 1; display: flex; flex-direction: column; justify-content: {'flex-start' if top else 'flex-end'}; gap: 8px; padding: {'4px' if top else '0'} 12px 0; overflow: hidden">{stream}</div>{bottom}{TS.composer(running)}</div></div>')


p1 = panel('① Done', 'One row per finished turn. The whole row is the button; › means it opens.<br><span style="color: #D4D6DA">中文：已执行 1m 58s · 7 个步骤 · 改了 2 个文件</span>',
           ask + group(summary_row(False)) + answer)

p2 = panel('② Steps open', 'Scrolled to the turn. The summary row stays as the header (› turns ⌄); every step sits in the same card, oldest first, one line each.',
           ask + group(summary_row(True), ROWS['thought'], ROWS['explored'], ROWS['edit1'], ROWS['test'], ROWS['edit2'], ROWS['load'], ROWS['web']) + answer, top=True)

p3 = panel('③ Command open (展开命令)', 'Tap a command row to open it in place: the whole command, the last 7 lines of output, time and line count. Tap the row again to close.',
           group(summary_row(True), cmd_open(), ROWS['edit2'], ROWS['load']) + answer, top=True)

full_lines = ['ok   ledger/internal/config      0.104s', '=== RUN   TestRateLimit', '=== RUN   TestRateLimit/steady', '--- PASS: TestRateLimit/steady (0.18s)',
              '=== RUN   TestRateLimit/burst', '--- PASS: TestRateLimit/burst (0.21s)', '=== RUN   TestTransfers', '=== RUN   TestTransfers/limited',
              '--- PASS: TestTransfers/limited (0.34s)', '--- PASS: TestTransfers (0.52s)', 'PASS', 'ok   ledger/internal/middleware  1.284s', 'ok   ledger/internal/router      0.912s']
nums = ''.join(f'<div style="display: flex; gap: 10px"><span style="width: 22px; text-align: right; color: {MUT}; flex: none">{202 + i}</span><span style="white-space: pre-wrap; overflow-wrap: anywhere">{l}</span></div>' for i, l in enumerate(full_lines))
sheet = (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.45); z-index: 3"></div>'
         f'<section style="position: absolute; left: 5px; right: 5px; bottom: 5px; top: 58px; z-index: 4; border-radius: 32px; padding: 6px 12px 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 10px; {lg_sheet(th)}">'
         f'<span style="align-self: center; width: 30px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.28)"></span>'
         f'<div style="display: flex; align-items: center; gap: 8px"><span style="width: 30px"></span><span style="flex: 1; text-align: center; font-size: 13px; font-weight: 600">Command output</span>'
         f'<span style="width: 30px; height: 30px; border-radius: 15px; display: flex; align-items: center; justify-content: center; {glass_in(th)}">{ic("close", 13, INK, 2.4)}</span></div>'
         f'<div style="border-radius: 12px; background: {t["code"]}; padding: 8px 10px; display: flex; flex-direction: column; gap: 5px">'
         f'<span style="{MONO}; font-size: 10.5px; line-height: 1.5; color: {INK}; overflow-wrap: anywhere">$ {CMD_FULL}</span>'
         f'<span style="font-size: 10.5px; color: {SEC}">ledger-svc · {exit_tag(0)} · 2.4s · 214 lines</span></div>'
         f'<div style="flex: 1; min-height: 0; overflow: hidden; {MONO}; font-size: 9.5px; line-height: 1.6; color: {t["body"]}; display: flex; flex-direction: column; justify-content: flex-end">{nums}</div>'
         f'<div style="display: flex; gap: 8px"><span style="height: 36px; padding: 0 14px; border-radius: 18px; display: flex; align-items: center; gap: 6px; font-size: 12.5px; font-weight: 600; {glass_btn(th)}">{ic("wrap", 14, INK, 2)}Wrap</span>'
         f'<span style="flex: 1"></span><span style="height: 36px; padding: 0 16px; border-radius: 18px; display: flex; align-items: center; gap: 6px; font-size: 12.5px; font-weight: 600; {glass_btn(th)}">{ic("copy", 14, INK, 2)}Copy output</span></div></section>')
p4 = panel('④ Full screen', 'For long output. Whole command on top, every line below with line numbers, opened at the end. Wrap and Copy output only.',
           group(summary_row(True), ROWS['edit1'], cmd_open()) + answer, sheet, top=True)

rules = [
    ('Summary row', '✓ “Worked for 1m 58s” · “7 steps · 2 files changed” (files only when &gt; 0). 中文 “已执行 1m 58s · 7 个步骤 · 改了 2 个文件”. No magnifying glass. It is the header of the steps card: closed, the card shows only this row.'),
    ('Open / close', 'Tap anywhere on the row. › rotates to ⌄; tap again to close. Kept per turn while the chat is open; a reopened chat starts closed.'),
    ('Step rows', 'One card, hairline dividers from the text edge, oldest first. One line per step (title + optional detail). Same rows as the live stream, so nothing changes shape when the turn ends.'),
    ('Chevrons', '⌄ opens in place (Thought, Explored, a command). › opens a screen (Edited → diff). ↗ leaves the app (web page → in-app browser).'),
    ('Command closed', 'Terminal glyph, first line of the command in mono, exit code at the right: emerald “exit 0”, coral “exit 1”, spinner + “running” while it runs.'),
    ('Command open', 'Title becomes “Ran a command” (中文 “运行了命令”) with the exit code; the row itself is the toggle — no separate “Expand command / 展开命令” and “收起” buttons. Shows the whole command, the last 7 lines (“··· N lines above”), time · line count, then Copy · Full screen.'),
    ('Failed command', 'exit ≠ 0 opens by default and the summary adds “· 1 failed” in coral. The answer below explains what happened; no Retry here.'),
    ('Full screen', 'Sheet (iOS large detent) / full-screen dialog (Android). Command + host + exit on top, all output with line numbers, scrolled to the end. Wrap, Copy output. Swipe down / Close.'),
    ('Long turns', 'Over 30 steps: first 30, then “Show 42 more” as the last row. Rows are virtualized.'),
    ('Motion', 'Open/close: expand spring 0.32 / 0.90 (iOS), fastSpatial 0.9 / 1400 (Android); chevron rotates with it; new rows fade in 150 ms. Sheet 0.35 / 0.86.'),
    ('Android', 'Same structure in M3: card = surfaceContainer, rows 16 │ 40 │ 16 list items, icons expand_more / chevron_right / open_in_new, Full screen = full-screen dialog with Close and Copy.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 7px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Worked for → steps → command</h1>
  <span style="font-size: 15px; color: {SEC}">What a finished turn looks like when you open it. iOS shown; Android follows the same rules with M3 components.</span></div>
  <div style="display: flex; gap: 28px">{''.join([p1, p2, p3, p4])}</div>
  <div style="max-width: 1300px">{rule_html}</div>
</div>'''
page('v2-ds-turn-expanded', 'PocketIon v2 · Worked for, opened', body, 1440, 1360, th, bg='#0B0C0E')
print('turn expanded ok')
