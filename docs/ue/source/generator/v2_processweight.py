"""Spec board: the process layer (tool steps) reads one level quieter than messages."""
import io, contextlib
from v2common import *
import v2_process as PR
with contextlib.redirect_stdout(io.StringIO()):
    import v2_turnstates as TS

th = 'dark'
t = T[th]
SEC, INK, MUT, BODY, HAIR = t['sec'], t['ink'], t['muted'], t['body'], t['hair']
CO, COt, EMt = tone(th, 'coral'), tone(th, 'coral', True), tone(th, 'emerald', True)
K = 0.86


def nav():
    return (f'<div style="display: flex; align-items: center; gap: 8px; padding: 0 10px; height: 40px; flex: none">'
            f'<span style="width: 34px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; {glass(th)}">{ic("back", 16, sw=2.4)}</span>'
            f'<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 13px; font-weight: 600">Chat scroll hitch</span><span style="font-size: 11px; color: {SEC}">PocketIon · main ⌄</span></span>'
            f'<span style="width: 34px; height: 34px; border-radius: 17px; display: flex; align-items: center; justify-content: center; {glass(th)}">{ic("more", 16)}</span></div>')


def strip(detail=''):
    d = f'<span style="color: {SEC}"> · {detail}</span>' if detail else ''
    return (f'<div style="margin: 0 10px; border-radius: 18px; padding: 8px 12px; flex: none; {glass(th)}"><div style="display: flex; align-items: center; gap: 8px; font-size: 12px">'
            f'<span style="width: 16px; display: flex; justify-content: center">{arc(th, 14)}</span><span style="flex: 1; min-width: 0; white-space: nowrap; overflow: hidden; text-overflow: ellipsis"><b style="font-weight: 600">Working…</b>{d}</span>'
            f'<span style="{MONO}; font-size: 11px; color: {SEC}">4:55</span></div></div>')


def msg(txt):
    return f'<p style="margin: 0; font-size: 13px; line-height: 1.5; color: {BODY}; flex: none">{txt}</p>'


def phone(label, sub, stream, top_html='', running=False, bad=False, top=False):
    border = f'border: 2px solid {rgba(CO, 0.8)};' if bad else f'border: 1px solid {t["hair2"]};'
    tag = f'<span style="font-size: 12px; font-weight: 700; color: {COt if bad else INK}">{"✕ " if bad else ""}{label}</span>'
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px">{tag}<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 64px">{sub}</span>'
            f'<div style="height: 560px; border-radius: 38px; background: {t["canvas"]}; {border} padding: 34px 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">'
            f'{nav()}{top_html}<div style="flex: 1; min-height: 0; display: flex; flex-direction: column; justify-content: {"flex-start" if top else "flex-end"}; gap: 10px; padding: 4px 14px 0; overflow: hidden">{stream}</div>{TS.composer(running)}</div></div>')


# ---------------------------------------------------------------- ① what ships today (heavy)
def heavy_row(lead, title, sub='', trail='', mono=False):
    tt = f'<span style="font-size: 12.5px; {MONO if mono else "font-weight: 500"}; color: {INK}; overflow-wrap: anywhere; line-height: 1.3">{title}</span>'
    sb = f'<span style="font-size: 10.5px; color: {SEC}">{sub}</span>' if sub else ''
    return (f'<div style="display: flex; align-items: center; gap: 10px; min-height: 42px; padding: 5px 12px; border-top: 1px solid {HAIR}">'
            f'<span style="width: 22px; display: flex; justify-content: center; flex: none; color: {SEC}">{lead}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column">{tt}{sb}</span>{trail}</div>')


heavy = (f'<div style="border-radius: 16px; background: {t["card"]}; border: 1px solid {t["hair2"]}; overflow: hidden; flex: none">'
         f'<div style="display: flex; align-items: center; gap: 10px; padding: 9px 12px"><span style="width: 22px; display: flex; justify-content: center">{fi("warn", 17, CO)}</span>'
         f'<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 14px; font-weight: 600; color: {INK}">Failed after 1h 49m</span><span style="font-size: 11.5px; color: {SEC}">146 steps · <span style="color: {COt}">10 failed</span></span></span>{ic("chev_d", 14, SEC, 2.4)}</div>'
         + heavy_row(ic("link", 16, SEC, 2), 'file:///Users/alex/.gemini/antigravity/brain/3c61a2a6-9d89-…')
         + heavy_row(fi('doc', 16, SEC), 'output.txt', 'steps/52/', f'<span style="{MONO}; font-size: 10.5px; color: {SEC}">L1–98</span>{ic("chev_r", 13, SEC, 2.4)}')
         + heavy_row(fi('terminal', 15, SEC), "python3 -c '", '', f'<span style="{MONO}; font-size: 11px; color: {EMt}">exit 0</span>', True)
         + f'<div style="padding: 8px 12px 10px; border-top: 1px solid {HAIR}; background: rgba(255,255,255,0.025)"><div style="display: flex; align-items: center; gap: 10px"><span style="width: 22px; display: flex; justify-content: center">{fi("terminal", 15, SEC)}</span><span style="flex: 1; font-size: 13px; font-weight: 600; color: {INK}">Ran a command</span><span style="{MONO}; font-size: 11px; color: {COt}">exit 1</span></div>'
         f'<div style="padding: 4px 0 0 32px; {MONO}; font-size: 12px; line-height: 1.45; color: {INK}">ls -la /Users/alex/.instruments-mcp/traces/profile-1797.trace</div>'
         f'<div style="margin: 6px 0 0 32px; border-radius: 9px; background: {t["code"]}; padding: 6px 8px; {MONO}; font-size: 10.5px; line-height: 1.5; color: {BODY}">Command exited with code 1.<br>ls: /Users/alex/.instruments-mcp/trace…</div></div></div>')

p1 = phone('Now in the app', 'Step text is ink #F4F5F6 at 600 inside a bordered card, so it is brighter than the answer (body #D4D6DA, 15/400). Raw file:// URLs and home paths, a 7-line command at 12 pt mono.',
           TS.bubble('Pause for now — sync is too slow.') + heavy, bad=True, top=True)

# ---------------------------------------------------------------- ② done
p2 = phone('① Done', 'The turn folds into one grey line between the request and the answer. No card, no icon, no counts: the answer is the brightest thing on screen.',
           TS.bubble('Profile the chat scroll hitch, then fix it.')
           + PR.summary(th, 'done', 'Worked for 2h 3m', open_=False, k=K)
           + msg('The hitch came from re-measuring every thumbnail on each update. Thumbnails are now cached by ID, and the sync loop no longer rebuilds the whole list.')
           + msg('Scrolling a 2,000-message chat stays at 120 fps in Instruments; all checks pass.'))

# ---------------------------------------------------------------- ③ opened, one failed command
p3_rows = PR.steps(th,
                   PR.row(th, 'Read output.txt · step 52', PR.chev(th, 'r', K), k=K),
                   PR.row(th, 'Ran check the trace export with python', PR.chev(th, 'r', K), k=K),
                   PR.cmd_open(th, 'Ran list the Instruments trace file', 'ls -la ~/.instruments-mcp/traces/profile-1797.trace', ['Command exited with code 1.', 'ls: ~/.instruments-mcp/traces/profile-1797.trace:', '    No such file or directory'], '', 1, K),
                   PR.row(th, 'Edited ChatListView.swift', PR.diff(th, 38, 12, K) + PR.chev(th, 'r', K), k=K),
                   f'<div style="display: flex; align-items: center; min-height: {PR.px(28, K)}; font-size: {PR.px(12, K)}; color: {SEC}; font-weight: 500">Show 142 more</div>',
                   k=K)
p3 = phone('② Opened · a failed command', 'Each step is one grey sentence in the agent’s words (its tool summary), like Antigravity desktop. The failed command opens by itself: whole command, output, Copy · Full screen.',
           PR.summary(th, 'failed', 'Failed after 1h 49m', '', '10 failed', open_=True, k=K) + p3_rows
           + msg('Instruments wrote the trace somewhere else, so the last step failed. I paused here as you asked.'), top=True)

# ---------------------------------------------------------------- ④ running
p4 = phone('③ Running', 'One live line at the bottom: a spinner and the agent’s summary of what it does now. No raw tool call, no card. The strip says only state + clock.',
           msg('All other checks passed; only the iOS build is left. I’ll merge as soon as it’s green.')
           + PR.live(th, 'Verifying PR #518 is mergeable…', earlier=2, k=K),
           top_html=strip(), running=True)

# ---------------------------------------------------------------- ladder + rules
def ladder_row(sample, spec):
    return (f'<div style="display: flex; align-items: center; gap: 16px; padding: 9px 0; border-top: 1px solid {HAIR}">'
            f'<span style="width: 300px; flex: none; overflow: hidden">{sample}</span><span style="font-size: 12.5px; color: {SEC}; line-height: 1.4">{spec}</span></div>')


ladder = ''.join([
    ladder_row(f'<span style="font-size: 15px; color: {BODY}">The hitch came from re-measuring…</span>', '<b style="color: #F4F5F6; font-weight: 600">Answer</b> · 15 / 400 · body #D4D6DA · no container (Android 16 sp)'),
    ladder_row(f'<span style="font-size: 15px; color: {INK}; background: {t["bubble"]}; border-radius: 14px; padding: 5px 10px">Profile the scroll hitch</span>', '<b style="color: #F4F5F6; font-weight: 600">Your message</b> · 15 / 400 · ink · bubble #18191B'),
    ladder_row(PR.summary(th, 'done', 'Worked for 2h 3m', open_=False), '<b style="color: #F4F5F6; font-weight: 600">Process title</b> · 13 / 500 · sec #8B8D93 (.footnote · Android 14 sp titleSmall)'),
    ladder_row(PR.row(th, 'Ran inspect the earlier-history loader', PR.chev(th, 'r')), '<b style="color: #F4F5F6; font-weight: 600">Step row</b> · one sentence, 13 / 400 · sec · wraps to 2 lines, no icon (.footnote · 14 sp bodyMedium)'),
    ladder_row(f'<span style="{MONO}; font-size: 12px; color: {SEC}">gh pr merge 518 --auto</span>', '<b style="color: #F4F5F6; font-weight: 600">Command</b> · 12 mono · sec · only when a row is opened, wrapped, never cut'),
    ladder_row(f'<span style="display: inline-block; {MONO}; font-size: 11px; color: {MUT}; background: {t["code"]}; border-radius: 8px; padding: 4px 8px">ok  ledger/internal 1.28s</span>', '<b style="color: #F4F5F6; font-weight: 600">Output</b> · 11 mono · muted · code well #0B0C0E r10 (only filled surface)'),
    ladder_row(f'<span style="font-size: 13px; color: {MUT}">12 earlier steps · step 52</span>', '<b style="color: #F4F5F6; font-weight: 600">Meta</b> · 12 / 400 · muted #808288 (.caption1 · 12 sp bodySmall)'),
])

rules = [
    ('Never brighter than the answer', 'Process text never uses ink #F4F5F6 or weight above 500, and never sits in a card with a fill or border. Only the code well and the approval dock are filled.'),
    ('One sentence per step', 'Like Antigravity desktop: “Ran inspect the earlier-history loader”, “Edited ChatListView.swift +38 −12”, “Read output.txt · step 52”. The text is the tool’s own summary (toolSummary); the verb is ours (Ran / Read / Edited / Searched / Explored). No icon, no raw command, no “exit 0”.'),
    ('Wrap, don’t cut', 'A sentence wraps to two lines before it is ever cut. A raw command is shown only when the row is opened — whole, wrapped, in 12 mono — then the last 7 lines of output and Copy · Full screen.'),
    ('No summary?', 'Fallback “Ran ” + the command in mono, still wrapping to two lines.'),
    ('Colour = status only', 'Coral only for “· Exited with code 1” and the failed count; emerald / coral only on diff counts. Success has no tag.'),
    ('Paths', 'Workspace-relative, or ~/… outside the workspace. Agent files (brain/&lt;id&gt;/…/steps/52/output.txt) read “Read output.txt · step 52”. Never a raw file:// URL or /Users/&lt;name&gt;.'),
    ('One live line', 'Only the bottom of a running turn has a spinner: spinner + the agent’s summary. The strip says “Working… · 4:55” — state, progress, clock — never the step text.'),
    ('Nothing extra', '如无必要，勿增实体: no card, rail, icon, shimmer, exit 0, step count or time/line-count footer. If a line, colour or motion tells you nothing new, it is not drawn.'),
    ('Scroll edge', 'The strip and nav float over a soft scroll-edge blur (iOS 26 .scrollEdgeEffectStyle(.soft); Android 24 dp top fade). Text never shows through them.'),
    ('Type', 'iOS text styles with Dynamic Type: title .footnote 500, rows .footnote, meta .caption1, output .caption2 mono. Android: titleSmall 14 sp/500, bodyMedium 14 sp, bodySmall 12 sp; onSurfaceVariant / outline.'),
    ('中文', '已执行 2h 3m ／ 已在 1h 49m 后失败 · 10 个失败 ／ 运行 检查历史消息加载 ／ 读取 output.txt · 第 52 步 ／ · 退出码 1 ／ 显示其余 142 个'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 190px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Process layer</h1>
  <span style="font-size: 15px; color: {SEC}">What the agent did is a grey note between messages: one level smaller, one level dimmer, no card. iOS shown; Android uses the same values in sp.</span></div>
  <div style="display: flex; gap: 28px">{p1}{p2}{p3}{p4}</div>
  <div style="display: flex; gap: 48px; align-items: flex-start">
    <div style="width: 600px; flex: none"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Type ladder</div>{ladder}</div>
    <div style="flex: 1"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{rule_html}</div>
  </div>
</div>'''
page('v2-ds-process-weight', 'PocketIon v2 · Process layer', body, 1440, 1440, th, bg='#0B0C0E')
print('process weight ok')
