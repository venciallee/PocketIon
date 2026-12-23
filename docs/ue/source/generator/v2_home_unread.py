"""Home: a third list, Unread — the same pattern as Needs you and Running.

Order by what you do next: Needs you (it waits for you) → Unread (it finished and you haven't looked) → Running
(nothing to do yet). Each section: a header with its count, up to 3 rows in one card, and past what fits, the
card's last row "N more unread ›" opens a sheet with the whole section. Unread's header action is Mark all read, as
Needs you's is Approve all; it is on Home only, the sheet just lists them. Unread = SidebarTaskStatusHelper's
unreadDone (isUnread, not waiting or running): emerald dot when the turn finished, coral when it ended in an error.
Rows fit above the composer: past what fits, Running gives up rows first, then Unread; Needs you never does. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A

W, H, AW, AH = 390, 844, 412, 915

NEED = [('Add rate limiter to /transfers', 'Run a command · 12m', 'amber', 'terminal'),
        ('Ship rate limiter', 'Merge PR #42 into main · risky', 'coral', 'terminal')]
UNREAD = [('Fix flaky TestSettlementBatch', 'Fixed the clock race; 200 runs pass.', 'done', '8m'),
          ('Bundle size regression', 'Failed · the build script exited with 1', 'fail', '21m'),
          ('API error codes', 'Wrote the error table and 12 tests.', 'done', '1h'),
          ('Webhook signatures', 'Signed outgoing webhooks; docs updated.', 'done', '2h'),
          ('Nightly dependency audit', '3 advisories, none affect us.', 'done', '5h'),
          ('Migrate to Vite 7', 'Build is green; the dev server starts 2× faster.', 'done', 'Yesterday')]
RUN = [('Dark mode for settings page', 'Updating the settings screens…', '12m'),
       ('Upgrade to Go 1.25', 'Fixing the deprecated crypto calls…', '31m'),
       ('Refactor the ledger store', 'Moving the store behind an interface…', '18m'),
       ('Settlement batches', 'Running the batch job against fixtures…', '9m'),
       ('Checkout flow e2e', 'Clicking through the checkout…', '4m'),
       ('Rate limit docs', 'Writing the operator guide…', '6m'),
       ('Ledger metrics', 'Adding latency histograms…', '15m'),
       ('Retry budgets', 'Running the race tests…', '3m'),
       ('Audit log export', 'Streaming the export to S3…', '27m')]


# ---------------------------------------------------------------- iOS rows (both themes)
def div(th):
    return f'<div style="height: 1px; background: {T[th]["hair"]}; margin-left: 62px"></div>'


def chev(th):
    return ic('chev_r', 16, T[th]['muted'], 2.2)


def slot(inner):
    return f'<span style="width: 34px; display: flex; justify-content: center; flex: none">{inner}</span>'


def row_shell(th, lead, title, sub_html, right=''):
    return (f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; text-decoration: none">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>'
            f'{sub_html}</span>{right}{chev(th)}</a>')


def sub(th, text, color=None):
    return f'<span style="font-size: 13px; color: {color or T[th]["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{text}</span>'


def time_(th, s):
    return f'<span style="font-size: 12px; color: {T[th]["muted"]}; white-space: nowrap">{s}</span>'


def r_need(th, n):
    ttl, s, tn, g = n
    return row_shell(th, badge(th, tn, g), ttl, sub(th, s, tone(th, tn, True)))


def r_unread(th, u):
    ttl, s, kind, when = u
    c = tone(th, 'emerald') if kind == 'done' else tone(th, 'coral')
    sc = tone(th, 'coral', True) if kind == 'fail' else T[th]['sec']
    return row_shell(th, slot(dot(c, 8, 'Unread')), ttl, sub(th, s, sc), time_(th, when))


def r_run(th, r):
    ttl, now, clock = r
    return row_shell(th, slot(arc(th, 16)), ttl, sub(th, now), time_(th, clock))


def r_more(th, label, lead):
    return (f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 48px; padding: 0 14px 0 16px; text-decoration: none">{slot(lead)}'
            f'<span style="flex: 1; font-size: 15px; font-weight: 600">{label}</span>{chev(th)}</a>')


def card(th, rows):
    t = T[th]
    return f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{div(th).join(rows)}</div>'


def capsule(th, label, icon=None):
    t = T[th]
    i = ic(icon, 13, t['ink'], 2.6) if icon else ''
    return (f'<button style="display: flex; align-items: center; gap: 6px; height: 30px; padding: 0 12px; border-radius: 15px; font-size: 13px; font-weight: 600; color: {t["ink"]}; {glass_btn(th)}">'
            f'{i}{label}</button>')


def head(th, text, right=''):
    return (f'<div style="display: flex; align-items: center; justify-content: space-between; min-height: 30px; padding: 6px 4px 0; font-size: 13px; font-weight: 600; color: {T[th]["sec"]}">'
            f'<span>{text}</span>{right}</div>')


def sections(th, n_need=2, n_unread=2, n_run=2, unread=True):
    out = list_head(th, f'Needs you · {len(NEED)}', list_action(th, 'approve', len(NEED[:n_need]), len(NEED))) + card(th, [r_need(th, n) for n in NEED[:n_need]])
    if unread:
        u = [r_unread(th, x) for x in UNREAD[:n_unread]] + [r_more(th, f'{len(UNREAD) - n_unread} more unread', dot(tone(th, 'emerald'), 8))]
        out += list_head(th, f'Unread · {len(UNREAD)}', list_action(th, 'read')) + card(th, u)
    rr = [r_run(th, x) for x in RUN[:n_run]] + [r_more(th, f'{len(RUN) - n_run} more running', arc(th, 14, 1.8, T[th]['sec']))]
    out += list_head(th, f'Running · {len(RUN)}') + card(th, rr)
    return out


def ios_home(th, unread=True, n=(2, 2, 1), toast=None):
    t = T[th]
    counts = f'{len(NEED)} need you · {len(UNREAD)} unread · {len(RUN)} running' if unread else f'{len(NEED)} need you · {len(RUN)} running'
    tst = ''
    if toast:
        tst = (f'<div role="status" style="position: absolute; left: 50%; bottom: 140px; transform: translateX(-50%); z-index: 6; height: 40px; padding: 0 10px 0 14px; border-radius: 20px; '
               f'display: flex; align-items: center; gap: 8px; white-space: nowrap; {glass(th, True)}">{ic("check", 15, tone(th, "emerald", True), 2.6)}'
               f'<span style="font-size: 14px; font-weight: 600">{toast}</span><span style="width: 1px; height: 18px; background: {t["hair2"]}"></span>'
               f'<button style="font-size: 14px; font-weight: 600; padding: 0 4px">Undo</button></div>')
    return margins(mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar')}{gpill(th, dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host', h=40, pad='0 12px 0 14px', fs=14)}{gbtn(th, ic('search', 20), 'Search conversations')}</div>
  <div style="position: absolute; left: 20px; right: 20px; top: 116px; display: flex; align-items: center; gap: 12px">
    {app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {t['sec']}">Welcome back, Alex</span>
    <span style="font-size: 17px; font-weight: 700; letter-spacing: -0.01em; white-space: nowrap">{counts}</span></span></div>
  <div style="position: absolute; left: 16px; right: 16px; top: 168px; display: flex; flex-direction: column; gap: 8px">{sections(th, *n, unread=unread)}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=32, pad='0 10px', fs=13)}
    {gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=32, pad='0 10px', fs=13)}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic('plus', 22, sw=2)}</span>
    <span style="flex: 1; font-size: 15.5px; color: {t['muted']}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</span></div>''' + tst)


def ios_sheet(th):
    """The whole Unread section: title with the count, the same rows, scrolling inside the sheet. No button: Mark all
    read is on Home. The same shell as the other two lists' sheets (v2_home_lists), as high as its content."""
    t = T[th]
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=40, nested=True)
    hd = (f'<div style="display: flex; align-items: center; height: 44px; position: relative"><span style="flex: 1; text-align: center; font-size: 17px; font-weight: 600">Unread · {len(UNREAD)}</span>'
          f'<span style="position: absolute; right: 0">{close}</span></div>')
    rows = f'<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden; flex: none">{div(th).join(r_unread(th, u) for u in UNREAD)}</div>'
    scrim = f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 4"></div>'
    sheet = (f'<section role="dialog" aria-label="Unread" style="position: absolute; left: 8px; right: 8px; top: 386px; bottom: 8px; z-index: 5; border-radius: 44px; padding: 8px 16px 20px; '
             f'box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; {lg_sheet(th)}">'
             f'<div style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t["hair2"]}"></div>{hd}{rows}</section>')
    return margins(ios_home(th) + scrim + sheet)


# ---------------------------------------------------------------- Android (dark, M3 segmented list)
AT = T['dark']
CONT = '#1B1C1E'


def a_item(lead, title, sub_html, trail, pos, box='#222326'):
    r = {'first': '20px 20px 4px 4px', 'mid': '4px', 'last': '4px 4px 20px 20px', 'only': '20px'}[pos]
    return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 64px; padding: 0 16px; border-radius: {r}; background: {CONT}; box-sizing: border-box">'
            f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {box}; display: flex; align-items: center; justify-content: center; flex: none">{lead}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{sub_html}</span>{trail}</div>')


def a_sub(text, color=None):
    return f'<span style="font-size: 14px; color: {color or AT["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{text}</span>'


def a_time(s):
    return f'<span style="font-size: 12px; color: {AT["muted"]}; white-space: nowrap">{s}</span>' + ic('chev_r', 20, AT['sec'], 2)


def a_more(label, lead):
    return a_item(lead, label, '', ic('chev_r', 20, AT['sec'], 2), 'last').replace('min-height: 64px', 'min-height: 56px')


def a_btn(label, icon=None):
    i = ic(icon, 18, AT['ink'], 2.4) if icon else ''
    return (f'<button style="height: 40px; padding: 0 16px 0 {12 if icon else 16}px; border-radius: 20px; background: #2B2C2F; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; color: {AT["ink"]}">{i}{label}</button>')


def a_head(text, right=''):
    return f'<div style="display: flex; align-items: center; justify-content: space-between; min-height: 40px; padding: 8px 4px 6px"><span style="font-size: 14px; font-weight: 600; color: {AT["sec"]}">{text}</span>{right}</div>'


def a_unread(u, pos):
    ttl, s, kind, when = u
    c = tone('dark', 'emerald') if kind == 'done' else tone('dark', 'coral')
    return a_item(dot(c, 9, 'Unread'), ttl, a_sub(s, tone('dark', 'coral', True) if kind == 'fail' else None), a_time(when), pos)


def and_home():
    return margins(_and_home(), 'and')


def _and_home():
    th = 'dark'
    need = ''.join(a_item(fi(g, 20, tone(th, tn)), ttl, a_sub(s, tone(th, tn, True)), ic('chev_r', 20, AT['sec'], 2), 'first' if i == 0 else 'last', rgba(tone(th, tn), 0.14))
                   for i, (ttl, s, tn, g) in enumerate(NEED))
    unread = ''.join(a_unread(u, 'first' if i == 0 else 'mid') for i, u in enumerate(UNREAD[:2])) + a_more(f'{len(UNREAD) - 2} more unread', dot(tone(th, 'emerald'), 9))
    run = ''.join(a_item(arc(th, 18), a, a_sub(b), a_time(c), 'first' if i == 0 else 'mid') for i, (a, b, c) in enumerate(RUN[:1])) + a_more(f'{len(RUN) - 1} more running', arc(th, 16, 1.8, AT['sec']))
    return f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">
    <span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic('menu', 24, sw=2)}</span>
    <span style="height: 32px; padding: 0 12px 0 8px; border-radius: 8px; border: 1px solid rgba(255,255,255,0.12); display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500">{dot(tone(th, 'emerald'), 8)}MacBook Pro{ic('chev_d', 16, AT['sec'], 2.2)}</span>
    <span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic('search', 22)}</span></div>
  <div style="position: absolute; left: 24px; right: 24px; top: 108px; display: flex; align-items: center; gap: 14px">{app_icon(th, 40)}
    <span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {AT['sec']}">Welcome back, Alex</span><span style="font-size: 22px; font-weight: 500; white-space: nowrap">{len(NEED)} need you · {len(UNREAD)} unread · {len(RUN)} running</span></span></div>
  <div style="position: absolute; left: 12px; right: 12px; top: 160px; display: flex; flex-direction: column; gap: 2px">
    {list_head(th, f'Needs you · {len(NEED)}', list_action(th, 'approve', len(NEED), len(NEED), plat='and'), 'and')}{need}
    {list_head(th, f'Unread · {len(UNREAD)}', list_action(th, 'read', plat='and'), 'and')}{unread}
    {list_head(th, f'Running · {len(RUN)}', plat='and')}{run}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 92px; display: flex; gap: 8px">
    {A.m3chip(ic('folder', 18, AT['sec']) + 'ledger-svc' + ic('chev_d', 16, AT['sec'], 2.2), label='Project')}
    {A.m3chip(ic('branch', 18, AT['sec']) + 'main' + ic('chev_d', 16, AT['sec'], 2.2), label='Branch: main')}</div>''' + A.input_bar('Ask anything, @ files, / actions', running=False)


def and_sheet():
    # as high as its content: 20 under the last row, then 24 for the gesture bar
    rows = ''.join(a_unread(u, 'first' if i == 0 else ('last' if i == len(UNREAD) - 1 else 'mid')) for i, u in enumerate(UNREAD))
    hd = (f'<div style="display: flex; align-items: center; gap: 8px"><span style="flex: 1; font-size: 22px">Unread · {len(UNREAD)}</span>'
          f'<span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("close", 22, sw=2)}</span></div>')
    return (and_home() + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.5); z-index: 4"></div>'
            f'<section role="dialog" aria-label="Unread" style="position: absolute; left: 0; right: 0; top: 373px; bottom: 0; z-index: 5; border-radius: 28px 28px 0 0; background: {CONT}; padding: 8px 16px 20px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">'
            f'<div style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: {AT["muted"]}; margin: 14px 0 6px"></div>{hd}'
            f'<div style="display: flex; flex-direction: column; gap: 2px">{rows.replace(f"background: {CONT}", "background: #222326").replace("background: #222326; display: flex; align-items: center; justify-content: center; flex: none", "background: #2B2C2F; display: flex; align-items: center; justify-content: center; flex: none")}</div></section>')


AND = dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
page('v2-ios-home-unread', 'PocketIon v4 · Home · Needs you, Unread, Running', ios_home('dark'), W, H, 'dark')
page('v2-ios-home-unread-light', 'PocketIon v4 · Home · Needs you, Unread, Running (light)', ios_home('light'), W, H, 'light')
page('v2-ios-home-unread-sheet', 'PocketIon v4 · Home · Unread sheet', ios_sheet('dark'), W, H, 'dark')
page('v2-ios-home-unread-marked', 'PocketIon v4 · Home · After Mark all read', ios_home('dark', unread=False, n=(2, 0, 3), toast='Marked 6 as read'), W, H, 'dark')
page('v2-and-home-unread', 'PocketIon v4 · Android · Home with Unread', and_home(), AW, AH, 'dark', **AND)
page('v2-and-home-unread-sheet', 'PocketIon v4 · Android · Unread sheet', and_sheet(), AW, AH, 'dark', **AND)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(n, title, see, body, th='dark', S=0.5, w0=W, h0=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15):
    t = T[th]
    w, h = round(w0 * S), round(h0 * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 80px"><span style="font-size: 13px; font-weight: 700">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 26px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


GAP = '<div style="width: 22px; flex: none"></div>'
AM_ = dict(S=0.475, w0=AW, h0=AH, fam='Roboto, Inter, system-ui, sans-serif', fs=16)
row1 = (mini('1', 'Three lists, one pattern', 'Needs you → Unread → Running. Each: header, up to 3 rows, “N more … ›”.', ios_home('dark'))
        + GAP + mini('1', 'Light', '', ios_home('light'), 'light')
        + GAP + mini('2', 'N more unread ›', 'The whole list in a sheet. It only lists them: Mark all read stays on Home.', ios_sheet('dark'))
        + GAP + mini('3', 'Mark all read', 'The section leaves; one toast with Undo; Running gets the room.', ios_home('dark', unread=False, n=(2, 0, 3), toast='Marked 6 as read'))
        + GAP + mini('A', 'Android', 'M3 segmented list, same order.', and_home(), **AM_)
        + GAP + mini('A', 'Android sheet', '', and_sheet(), **AM_))

cols = ['', 'Needs you', 'Unread', 'Running']
rows_t = [('Header', 'Needs you 2, the count in amber', 'Unread 6, the count in green', 'Running 9, the count in grey'),
          ('What it holds', 'Asks waiting for an answer', 'Ended since you last opened it', 'Turns in progress'),
          ('Row lead', 'What it asks for, as a glyph (amber; coral when risky)', 'Emerald dot = finished · coral dot = ended in an error (the sidebar’s marks)', 'Spinner'),
          ('Row text', 'What it asks, in words · how long', 'The first line of the reply (failure reason in coral)', 'What it is doing now'),
          ('Right side', '—', 'When it finished', 'How long it has run'),
          ('Header action', 'Approve all, solid. “Approve 4” when one of five needs an answer', 'Mark all read, tonal', '—'),
          ('More', '“N more waiting ›” → sheet', '“N more unread ›” → sheet, the list only', '“N more running ›” → sheet'),
          ('Leaves when', 'Answered', 'Opened, or marked read', 'Finished (→ Unread) or asks (→ Needs you)')]
th_ = lambda s: f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
td_ = lambda s, b=False: f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600;" if b else "color: " + D["body"] + ";"}">{s}</td>'
table = (f'<table style="border-collapse: collapse; width: 100%"><tr>{"".join(th_(c) for c in cols)}</tr>'
         + ''.join('<tr>' + td_(r[0], True) + ''.join(td_(x) for x in r[1:]) + '</tr>' for r in rows_t) + '</table>')

rules = [('Order', 'Needs you → Unread → Running: first what waits for you, then what finished and you haven’t looked at, then what needs nothing yet. Empty lists are hidden, as today. The short greeting shows when two or more lists are there, as today, and counts those (“2 need you · 6 unread · 9 running”).'),
         ('What is unread', 'What the sidebar already calls unreadDone: isUnread and neither waiting nor running (SidebarTaskStatusHelper.classifyConversation). Emerald dot when the turn finished, coral when it ended in an error — the sidebar’s own colours. A failed send stays where it is today.'),
         ('Rows fit above the composer', 'Each list shows up to 3 rows, as today. If the three don’t fit between the greeting and the project chips, Running gives up rows first, then Unread, down to 1 row each; Needs you never does. What’s left out is behind that list’s “N more … ›” row. Still too tall (small phone, large text): Home scrolls, as today. 390 × 844 with all three busy: 2 · 2 · 1; Android 412 × 915 the same.'),
         ('Moves', 'A running turn that finishes while you’re elsewhere slides from Running into Unread (250 ms); one that asks slides into Needs you. Opening an unread conversation marks it read: when you come back its row is gone.'),
         ('Mark all read', 'Runs at once, no confirmation; the section collapses; one toast “Marked 6 as read · Undo” (the menus’ toast host). Per row: Mark as read in the conversation menu (v4 menus: long-press a row).'),
         ('Sheet', 'Same as the other two: the title with the count, close, the same rows. It only lists them: Mark all read is on Home and not repeated here. Tap a row → the sheet closes and the chat opens; rows keep their order while the sheet is open, a read one fades out; the sheet closes itself when it empties.'),
         ('Words', 'Unread / 未读 · “4 more unread” / 还有 4 项未读 · Mark all read / 全部标为已读 · “Marked 6 as read” / 已将 6 项标为已读.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Home · Needs you, Unread, Running</h1>
  <span style="font-size: 15px; color: {D["sec"]}">A third list with the same pattern: what finished while you were away, waiting to be read. Same header, with Mark all read where Needs you has Approve all; same rows, same “N more ›” sheet.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">One pattern, three lists</div>{table}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-home-unread', 'PocketIon v4 · Home with an Unread list', body, 1720, 1460, 'dark', bg='#0B0C0E')
print('home unread ok')
