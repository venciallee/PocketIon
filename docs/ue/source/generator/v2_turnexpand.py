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


import v2_process as PR
K = 0.86


def summary_row(open_, failed=False):
    if failed:
        return PR.summary(th, 'failed', 'Failed after 1m 58s', '7 steps', '1 failed', open_=open_, k=K)
    return PR.summary(th, 'done', 'Worked for 1m 58s', '7 steps · 2 files', open_=open_, k=K)


def chev(kind):
    return PR.chev(th, kind, K)


def exit_tag(code=0):
    return PR.exit_tag(th, code, K)


def diffn(a, d):
    return f'<span style="{MONO}; font-size: {PR.px(11, K)}"><span style="color: {EMt}">+{a}</span> <span style="color: {COt}">−{d}</span></span>'


def group(head, *rows):
    """Summary line + opened steps on the rail. No card."""
    return f'<div style="display: flex; flex-direction: column; flex: none">{head}{PR.steps(th, *rows, k=K) if rows else ""}</div>'


G = round(13 * K)
TERM = fi('terminal', G, SEC)
GO = fileicon('go', round(14 * K))
ROWS = {
    'thought': PR.row(th, fi('sparkle', G, SEC), 'Thought for 12s', '', '', chev('d'), k=K),
    'explored': PR.row(th, ic('search', G, SEC, 2.1), 'Explored', '6 files · 2 searches', '', chev('d'), k=K),
    'edit1': PR.row(th, GO, 'Edited', 'ratelimit.go', '', diffn(96, 4) + chev('r'), k=K),
    'test': PR.row(th, TERM, '', 'go test -race ./internal/...', '', exit_tag(0) + chev('d'), mono=True, k=K),
    'edit2': PR.row(th, GO, 'Edited', 'router.go', '', diffn(12, 2) + chev('r'), k=K),
    'load': PR.row(th, TERM, '', 'vegeta attack -rate=2000/s -duration=30s', '', exit_tag(0) + chev('d'), mono=True, k=K),
    'web': PR.row(th, fi('globe', G, SEC), 'Read', 'redis.io · Rate limiting', '', chev('x'), k=K),
}

OUT_LINES = ['=== RUN   TestRateLimit/burst', '--- PASS: TestRateLimit/burst (0.21s)', '=== RUN   TestTransfers/limited',
             '--- PASS: TestTransfers/limited (0.34s)', 'PASS', 'ok   ledger/internal/middleware  1.284s', 'ok   ledger/internal/router      0.912s']
CMD_FULL = "go test -race -count=1 ./internal/middleware/... ./internal/router/... -run 'TestRateLimit|TestTransfers'"


def cmd_open():
    return PR.cmd_open(th, CMD_FULL, OUT_LINES, '207 lines above', '2.4s · 214 lines', 0, K)


answer = f'<p style="margin: 0; font-size: 13px; line-height: 1.5; color: {t["body"]}; flex: none">Added a token-bucket limiter on /transfers. Tests pass with -race and the load test holds 2000 rps…</p>'
ask = TS.bubble('Add a rate limiter, then load test.')


def panel(label, sub, stream, bottom='', running=False, top=False):
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700">{label}</span>'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 64px">{sub}</span>'
            f'<div style="height: 520px; border-radius: 38px; background: {t["canvas"]}; border: 1px solid {t["hair2"]}; padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden; position: relative">'
            f'{TS.nav()}<div style="flex: 1; display: flex; flex-direction: column; justify-content: {'flex-start' if top else 'flex-end'}; gap: 10px; padding: {'4px' if top else '0'} 14px 0; overflow: hidden">{stream}</div>{bottom}{TS.composer(running)}</div></div>')


p1 = panel('① Done', 'One grey line per finished turn — no card. The whole line is the button; › means it opens.<br><span style="color: #D4D6DA">中文：已执行 1m 58s · 7 个步骤 · 改了 2 个文件</span>',
           ask + group(summary_row(False)) + answer)

p2 = panel('② Steps open', 'The summary line stays as the header (› turns ⌄); steps hang under it on a 1 px rail, oldest first, one grey line each.',
           ask + group(summary_row(True), ROWS['thought'], ROWS['explored'], ROWS['edit1'], ROWS['test'], ROWS['edit2'], ROWS['load'], ROWS['web']) + answer, top=True)

p3 = panel('③ Command open (展开命令)', 'Tap a command line to open it in place: the command (≤ 3 lines), the last 7 lines of output in a code well, time · lines. Tap the line again to close.',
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
    ('Weight', 'Everything here is the process layer (see v2-ds-process-weight): sec #8B8D93, 13/500 title, 13/400 rows, 12 meta, no ink, no card fill or border. The answer is always the brightest text.'),
    ('Summary line', '✓ “Worked for 1m 58s” · “7 steps · 2 files” (files only when &gt; 0). 中文 “已执行 1m 58s · 7 个步骤 · 改了 2 个文件”. No magnifying glass, no card.'),
    ('Open / close', 'Tap anywhere on the line (44 pt hit area). › rotates to ⌄; tap again to close. Kept per turn while the chat is open; a reopened chat starts closed.'),
    ('Step rows', 'Hang under the summary on a 1 px rail (hair) aligned with the summary glyph, oldest first, 28 pt each, one line: glyph · verb · object · meta … status. Same rows as the live stream, so nothing changes shape when the turn ends.'),
    ('Chevrons', '⌄ opens in place (Thought, Explored, a command). › opens a screen (Edited → diff, Read → file). ↗ leaves the app (web page → in-app browser).'),
    ('Command closed', 'Terminal glyph, the command in 12 mono sec (tail-truncated), exit code at the right: emerald “exit 0”, coral “exit 1”, spinner while it runs.'),
    ('Command open', 'The line becomes “Ran a command” (中文 “运行了命令”) + exit code and is itself the toggle — no “Expand command / 展开命令” or “收起” buttons. Command ≤ 3 lines, last 7 lines of output in the code well (“··· N lines above”), then time · lines, Copy, Full screen.'),
    ('Failed command', 'exit ≠ 0 opens by default and the summary adds “· 1 failed” in coral. The answer below explains what happened; no Retry here.'),
    ('Full screen', 'Sheet (iOS large detent) / full-screen dialog (Android). Command + host + exit on top, all output with line numbers, scrolled to the end. Wrap, Copy output. Swipe down / Close.'),
    ('Long turns', 'Over 30 steps: first 30, then “Show 42 more” (sec, 500) as the last row. Rows are virtualized.'),
    ('Motion', 'Open/close: expand spring 0.32 / 0.90 (iOS), fastSpatial 0.9 / 1400 (Android); chevron rotates with it; new rows fade in 150 ms. Sheet 0.35 / 0.86.'),
    ('Android', 'Same structure, no card: onSurfaceVariant text 14/13/12 sp, rail = outlineVariant, icons expand_more / chevron_right / open_in_new, Full screen = full-screen dialog with Close and Copy.'),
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
