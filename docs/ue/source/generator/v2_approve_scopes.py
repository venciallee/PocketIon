"""Approvals that remember: the same answers as Antigravity desktop, each one tap, nothing behind a long-press.
  Deny · Allow (this time)
  Allow in this chat · Always allow          <- only when the host can remember the answer
Today the two remembered answers exist but hide behind a long-press on Allow, so a tool the agent calls twenty
times asks twenty times. Run after v2_screens_b (reuses its chat scaffolding)."""
import io, contextlib, os
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_screens_b as SB
import v2_process as PR
import v2_approval as AP

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
COt = tone(th, 'coral', True)
OUT = os.environ.get('OUT', '.')
SERVER = 'simulator'


def rows(plat, fn):
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    try:
        return fn()
    finally:
        PR.PLAT = 'ios'


def chat(plat, items, dock, bottom):
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, 'Check the transfers screen') + SB.stream(items, 'ios', top=112, bottom=bottom) + dock + I.composer_running(th, AP.PLACEHOLDER)
    return (SB.head('and', None).replace('Add rate limiter', 'Check the transfers screen') + SB.stream(items, 'and', top=112, bottom=bottom + 16)
            + dock + A.input_bar(AP.PLACEHOLDER))


def mcp_step(tool, what):
    """An MCP call as a step: what it did, then the tool in mono. Never its raw JSON arguments."""
    return PR.row(th, f'{what} · <span style="{MONO}; font-size: 12px">{tool}</span>', PR.chev(th, 'r'))


def before(plat):
    return [SB.bub('Open the transfers screen on the simulator and check the layout.', plat),
            PR.summary(th, 'done', 'Worked for 38s', open_=False),
            SB.P('The app is running on the simulator. Taking a screenshot to check the layout.', plat)]


def scopes_mcp(plat):
    """① An MCP tool: Deny · Allow, then Allow in this chat · Always allow."""
    dock = AP.panel(th, plat, 'Allow this MCP tool?', [], count='1 of 2', scopes=True,
                    subject=AP.tool_subject(th, plat, 'screenshot', SERVER))
    return chat(plat, rows(plat, lambda: before(plat)), dock, 400)


def scoped_after(plat):
    """② After "Allow in this chat": one grey line says what was remembered; the next screenshot does not ask.
    The other waiting ask (a different tool) is next, now without "1 of 2"."""
    def f():
        return before(plat) + [PR.steps(th, PR.row(th, f'Allowed <span style="{MONO}; font-size: 12px">screenshot</span> for this chat'),
                                        mcp_step('screenshot', 'Took a screenshot'), mcp_step('screenshot', 'Took a screenshot'))]
    dock = AP.panel(th, plat, 'Allow this MCP tool?', [], scopes=True, subject=AP.tool_subject(th, plat, 'ui_tree', SERVER))
    return chat(plat, rows(plat, f), dock, 400)


def scopes_cmd(plat, inline=False):
    """③ A command the host can remember by pattern: the pattern is said under the row when broader than the command."""
    return AP.panel(th, plat, 'Run this command?', ['go test -race ./internal/ratelimit'], scopes=True, remembers='go test *', inline=inline)


def no_scopes(plat, inline=False):
    """④ Risky, or the host says it can't be remembered: Deny · Allow only — Allow is this time."""
    return AP.panel(th, plat, 'Run this command?', ['git push --force origin main'], risk='Rewrites main on origin', inline=inline)


for plat, W_, H_ in (('ios', 390, 844), ('and', 412, 915)):
    fam = {} if plat == 'ios' else dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
    lab = '' if plat == 'ios' else 'Android '
    page(f'v2-{plat}-approve-scopes', f'PocketIon v2 · {lab}Approval · remembered answers', scopes_mcp(plat), W_, H_, th, **fam)
    page(f'v2-{plat}-approve-scoped', f'PocketIon v2 · {lab}Approval · after “Allow in this chat”', scoped_after(plat), W_, H_, th, **fam)


# ---------------------------------------------------------------- spec board
W, H, S = 390, 844, 0.6


def today():
    """✕ what main shows (synthetic): "Allow this action?", "mcp: server_server/tool", Deny · Allow; the remembered
    answers only behind a long-press; the tool call above as raw JSON."""
    raw = (f'<div style="padding: 4px 0 4px 16px; font-size: 13px; line-height: 1.4; color: {SEC}; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden">'
           '{"deviceId":"5F3A0C1E-0000-4000-8000-00000000A1B2","level":"all","maxLines":120,"pac…</div>')
    items = [PR.summary(th, 'done', 'Worked for 38s', open_=False),
             PR.summary(th, 'done', 'Worked for 1s · Plan 1/4', open_=True), raw]
    dock = AP.panel(th, 'ios', 'Allow this action?', [f'mcp: {SERVER}_{SERVER}/screenshot'], count='1 of 2', mono=False)
    return chat('ios', items, dock, 330)


def mini(n, title, see, body, bad=False, h=None):
    w = round(W * S)
    h = h or round(H * S)
    col = COt if bad else INK
    border = f'2px solid {rgba(tone(th, "coral"), 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 104px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: {border}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


def card(n, title, see, panel_html):
    """A panel alone (no phone), for the cases that only change the panel."""
    w = round(W * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 104px"><span style="font-size: 13px; font-weight: 700; color: {INK}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {W}px; transform: scale({S}); transform-origin: 0 0; height: 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">'
            f'<div style="padding: 0 12px">{panel_html}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 24px; align-self: center; margin-top: 80px; color: {MUT}">'
         f'<svg width="24" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
row = (mini('✕', 'Today', '“Allow this action?” over “mcp: simulator_simulator/screenshot”. The remembered answers hide behind a long-press, so the same tool asks again every time. The call above shows raw JSON.', today(), True)
       + '<div style="width: 34px; flex: none"></div>'
       + ARROW.join([mini('①', 'MCP tool', 'Deny · Allow as before (Allow = this time). Under them, one tap each: Allow in this chat · Always allow — desktop’s answers 1–3.', scopes_mcp('ios')),
                     mini('②', 'After “in this chat”', 'One grey line says what was remembered; the next screenshots don’t ask. The other waiting ask is a different tool, so it still asks.', scoped_after('ios'))])
       + '<div style="width: 34px; flex: none"></div>'
       + '<div style="display: flex; flex-direction: column; gap: 36px">'
       + card('③', 'Remembered by pattern', 'When the host remembers more than the subject (“go test *”), the panel says so.', scopes_cmd('ios', True))
       + '<div style="height: 150px"></div>'
       + card('④', 'Can’t be remembered', 'Risky, or the host marks it as not rememberable: Deny · Allow only.', no_scopes('ios', True))
       + '</div>')
rules = [('Answers', 'The same as Antigravity desktop, in its order: Allow (this time) · Allow in this chat · Always allow · Deny. Typing in the composer = desktop’s “No, tell the agent what to do instead”. Every answer is one tap; nothing hides behind a long-press.'),
         ('Hierarchy', 'Deny · Allow stay the big buttons, where the thumb already is. The remembered answers are one quiet row under them (text buttons, ink, 15 pt / 14 sp).'),
         ('When the row shows', 'Only when the answer can carry a scope to the host: permission asks the host marks as rememberable (MCP tools, commands with a pattern, files, URLs, downloads). Not for asks whose answer has no scope on the wire — saying “always” there would be a lie.'),
         ('Always allow', 'Left out when the command is risky (the same classifier as the risk line) or the host blocks remembering it. “Allow in this chat” stays unless the host blocks it.'),
         ('What is remembered', 'The host’s suggested pattern. When it is broader than the subject, the panel says it under the row: “Remembers go test *”.'),
         ('Waiting asks', 'A remembered answer also answers the other waiting asks it covers (same tool or pattern), so “1 of 3” can drop to none in one tap. Different tools still ask.'),
         ('Afterwards', 'One grey step line says it: “Allowed screenshot for this chat” / “Always allowing screenshot”. If the desktop is too old for that scope and the app falls back, the line says what really happened.'),
         ('MCP subject', 'Title “Allow this MCP tool?” (desktop: “Allow using this MCP tool?”). The tool in mono, its server in grey — never “mcp: server_server/tool”. An MCP call in the steps reads what it did, “Took a screenshot · screenshot”, never its raw JSON arguments.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Approvals that remember</h1>
  <span style="font-size: 15px; color: {SEC}">Desktop’s answers — this time, this chat, always, or tell the agent — each one tap. A tool the agent calls twenty times asks once.</span></div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-approve-scopes', 'PocketIon v3 · Approvals that remember', body, 1400, 1300, th, bg='#0B0C0E')
print('approve scopes ok')
