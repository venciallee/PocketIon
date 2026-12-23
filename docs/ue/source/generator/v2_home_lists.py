"""Home lists (v3): Needs you, then Running — one pattern for both. Each shows 3 rows; past 3, the last row of
the same card says "N more waiting ›" / "N more running ›" and opens a sheet with that whole section. The sheet
is where the list grows and scrolls (it fits its content up to the large detent); Home never grows.
A running row says what it is doing now (its live line) and for how long — not the host, "Running" or a step
number. A waiting row says what it asks in words — not the raw command."""
import io, contextlib
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A
    import v2_screens_b as SB

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
AM, AMt, CO, COt = tone(th, 'amber'), tone(th, 'amber', True), tone(th, 'coral'), tone(th, 'coral', True)
NEED = [('Add rate limiter to /transfers', 'Run a command · 12m', 'amber', 'terminal'),
        ('Checkout flow e2e', 'Click “Accept cookies” · 8m', 'amber', 'globe'),
        ('Ship rate limiter', 'Merge PR #42 into main · risky', 'coral', 'terminal'),
        ('Migrate to Vite 7', 'Answer a question · 3m', 'amber', 'chat'),
        ('Clean up old worktrees', 'Delete 3 folders · 1m', 'amber', 'terminal')]
RUN = [('Dark mode for settings page', 'Updating the settings screens…', '12m'),
       ('Fix flaky TestSettlementBatch', 'Running the flaky test 200 times…', '4m'),
       ('Upgrade to Go 1.25', 'Fixing the deprecated crypto calls…', '31m'),
       ('Nightly dependency audit', 'Checking 214 modules for advisories…', '2m'),
       ('Bundle size regression', 'Comparing the last 20 builds…', '1h 3m'),
       ('Refactor the ledger store', 'Moving the store behind an interface…', '18m'),
       ('API error codes', 'Writing the error code table…', '6m'),
       ('Webhook signatures', 'Signing outgoing webhooks…', '22m'),
       ('Settlement batches', 'Running the batch job against fixtures…', '9m')]


# ---------------------------------------------------------------- iOS
DIV = f'<div style="height: 1px; background: {HAIR}; margin-left: 60px"></div>'


def i_need(ttl, sub, tn, g):
    return (f'<a href="v2-ios-chat.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span>'
            f'<span style="font-size: 13px; color: {tone(th, tn, True)}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{ic("chev_r", 16, MUT, 2.2)}</a>')


def i_run(ttl, now, clock):
    return (f'<a href="v2-ios-steps-plan.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; text-decoration: none">'
            f'<span style="width: 34px; display: flex; justify-content: center; flex: none">{arc(th, 16)}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span>'
            f'<span style="font-size: 13px; color: {SEC}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{now}</span></span>'
            f'<span style="font-size: 12px; color: {MUT}; white-space: nowrap">{clock}</span>{ic("chev_r", 16, MUT, 2.2)}</a>')


def i_more(label, lead, href):
    """The last row of the same card: the section's status glyph, "N more …", a chevron. Opens the sheet."""
    return (f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: 48px; padding: 0 14px 0 16px; text-decoration: none">'
            f'<span style="width: 34px; display: flex; justify-content: center; flex: none">{lead}</span>'
            f'<span style="flex: 1; font-size: 15px; font-weight: 600">{label}</span>{ic("chev_r", 16, MUT, 2.2)}</a>')


def i_card(rows):
    return f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {HAIR}; overflow: hidden">{DIV.join(rows)}</div>'


def capsule_(n=4, of=5, wide=False):
    return list_action(th, 'approve', n, of, wide=wide)


def capsule(href='v2-ios-review-asks.dc.html'):
    return (f'<a href="{href}" role="button" style="display: flex; align-items: center; gap: 6px; height: 30px; padding: 0 12px; border-radius: 15px; font-size: 13px; font-weight: 600; color: {INK}; text-decoration: none; {glass_btn(th)}">'
            f'{ic("check", 13, INK, 2.6)}Approve all</a>')


def i_head(text, right=''):
    return f'<div style="display: flex; align-items: center; justify-content: space-between; min-height: 30px; padding: 6px 4px 0; font-size: 13px; font-weight: 600; color: {SEC}"><span>{text}</span>{right}</div>'


def ios_home(lists=None):
    return margins(_ios_home(lists))


def _ios_home(lists=None):
    if lists is None:
        need = [i_need(*n) for n in NEED[:3]] + [i_more(f'{len(NEED) - 3} more waiting', dot(AM, 8), 'v2-ios-home-waiting-sheet.dc.html')]
        runs = [i_run(*r) for r in RUN[:3]] + [i_more(f'{len(RUN) - 3} more running', arc(th, 14, 1.8, SEC), 'v2-ios-home-running-open.dc.html')]
        lists = list_head(th, f'Needs you · {len(NEED)}', capsule_()) + i_card(need) + list_head(th, f'Running · {len(RUN)}') + i_card(runs)
    return mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar', 'v2-ios-drawer.dc.html')}
    {gpill(th, dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, SEC, 2.4), 'Host', h=40, pad='0 12px 0 14px', fs=14)}
    {gbtn(th, ic('search', 20), 'Search conversations')}
  </div>
  <div style="position: absolute; left: 20px; right: 20px; top: 116px; display: flex; align-items: center; gap: 12px">
    {app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {SEC}">Welcome back, Alex</span><span style="font-size: 20px; font-weight: 700; letter-spacing: -0.01em">{len(NEED)} need you · {len(RUN)} running</span></span></div>
  <div style="position: absolute; left: 16px; right: 16px; top: 168px; display: flex; flex-direction: column; gap: 8px">{lists}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, SEC) + 'ledger-svc' + ic('chev_d', 13, SEC, 2.4), 'Project: ledger-svc', h=32, pad='0 10px', fs=13)}
    {gpill(th, ic('branch', 15, SEC) + 'main' + ic('chev_d', 13, SEC, 2.4), 'Branch: main', 'v2-ios-branch-picker.dc.html', h=32, pad='0 10px', fs=13)}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <a href="v2-ios-sheet-context.dc.html" aria-label="Add" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {INK}">{ic('plus', 22, sw=2)}</a>
    <span style="flex: 1; font-size: 15.5px; color: {MUT}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic('mic', 21)}</span></div>'''


def ios_sheet(kind):
    return margins(_ios_sheet(kind))


def _ios_sheet(kind):
    """The whole section in a sheet: title with the count (and Approve all for Needs you), the same rows, scrolling
    inside the sheet. It opens at the height of its content, up to the large detent. Tap a row: the sheet closes and
    the chat opens."""
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=40, nested=True)
    if kind == 'run':
        title, right, rows = f'Running · {len(RUN)}', '', [i_run(*r) for r in RUN]
    else:
        title, right, rows = f'Needs you · {len(NEED)}', capsule_(wide=True), [i_need(*n) for n in NEED]
    head_ = f'<div style="display: flex; align-items: center; height: 44px; position: relative; flex: none"><span style="flex: 1; text-align: center; font-size: 17px; font-weight: 600">{title}</span><span style="position: absolute; right: 0">{close}</span></div>'
    card = f'<div style="border-radius: 22px; {lg_card(th)}; overflow: hidden; flex: none">{DIV.join(rows)}</div>'
    fade = f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 48px; background: linear-gradient(180deg, rgba(28,29,32,0), rgba(28,29,32,0.95))"></div>'
    lst = f'<div style="flex: 1; min-height: 0; overflow: hidden; position: relative; display: flex; flex-direction: column">{card}{fade if kind == "run" else ""}</div>'
    top = 150 if kind == 'run' else 389
    # Home's sheets keep Home's margin: 16 at the sides, and 16 under the button.
    return ios_home() + SB.scrim(0.35) + SB.ios_sheet_shell(top, head_ + lst + right, title).replace('padding: 8px 18px 22px', 'padding: 8px 16px 16px', 1)


# ---------------------------------------------------------------- Android
def a_more(label, lead, href):
    return A.seg_item(A.lead_box(lead), label, '', ic('chev_r', 20, SEC, 2), 'last', href, 56).replace(
        f'<span style="font-size: 14px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis"></span>', '')


def a_need(i, n, pos):
    ttl, sub, tn, g = n
    c = tone(th, tn)
    return A.seg_item(A.lead_box(fi(g, 20, c), rgba(c, 0.14)), ttl, f'<span style="color: {tone(th, tn, True)}">{sub}</span>', ic('chev_r', 20, SEC, 2), pos, 'v2-and-chat.dc.html', 64)


def a_run(r, pos):
    a, b, c = r
    return A.seg_item(A.lead_box(arc(th, 18)), a, b, f'<span style="font-size: 12px; color: {MUT}; white-space: nowrap">{c}</span>' + ic('chev_r', 20, SEC, 2), pos, 'v2-and-steps-plan.dc.html', 64)


def a_button():
    return (f'<a href="v2-and-review-asks.dc.html" role="button" style="height: 40px; padding: 0 16px 0 12px; border-radius: 20px; background: #2B2C2F; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; color: {INK}; text-decoration: none">'
            f'{ic("check", 18, INK, 2.4)}Approve all</a>')


def and_home():
    return margins(_and_home(), 'and')


def _and_home():
    need = ''.join(a_need(i, n, 'first' if i == 0 else 'mid') for i, n in enumerate(NEED[:3])) + a_more(f'{len(NEED) - 3} more waiting', dot(AM, 8), 'v2-and-home-waiting-sheet.dc.html')
    # Running gives up rows first: as many as fit above the project chips with 12 dp free, the rest is in "N more running"
    fit = 2
    runs = ''.join(a_run(r, 'first' if i == 0 else 'mid') for i, r in enumerate(RUN[:fit])) + a_more(f'{len(RUN) - fit} more running', arc(th, 16, 1.8, SEC), 'v2-and-home-running-open.dc.html')
    return f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">
    {A.icon_btn(ic('menu', 24, sw=2), 'Open navigation drawer')}
    {A.m3chip(dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 16, SEC, 2.2), label='Host: MacBook Pro, online')}
    {A.icon_btn(ic('search', 22), 'Search')}
  </div>
  <div style="position: absolute; left: 24px; right: 24px; top: 112px; display: flex; align-items: center; gap: 14px">{app_icon(th, 40)}
    <span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {SEC}">Welcome back, Alex</span><span style="font-size: 22px; font-weight: 500">{len(NEED)} need you · {len(RUN)} running</span></span></div>
  <div style="position: absolute; left: 12px; right: 12px; top: 170px; display: flex; flex-direction: column; gap: 2px">
    {list_head(th, f'Needs you · {len(NEED)}', list_action(th, 'approve', 4, 5, plat='and'), 'and')}{need}
    {list_head(th, f'Running · {len(RUN)}', plat='and')}{runs}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 92px; display: flex; gap: 8px">
    {A.m3chip(ic('folder', 18, SEC) + 'ledger-svc' + ic('chev_d', 16, SEC, 2.2), label='Project')}
    {A.m3chip(ic('branch', 18, SEC) + 'main' + ic('chev_d', 16, SEC, 2.2), href='v2-and-branch-picker.dc.html', label='Branch: main')}
  </div>''' + A.input_bar('Ask anything, @ files, / actions', running=False)


def and_sheet(kind):
    close = A.icon_btn(ic('close', 22, sw=2), 'Close')
    if kind == 'run':
        title, right = f'Running · {len(RUN)}', ''
        rows = ''.join(a_run(r, 'first' if i == 0 else ('last' if i == len(RUN) - 1 else 'mid')) for i, r in enumerate(RUN))
    else:
        title, right = f'Needs you · {len(NEED)}', list_action(th, 'approve', 4, 5, plat='and')
        rows = ''.join(a_need(i, n, 'first' if i == 0 else ('last' if i == len(NEED) - 1 else 'mid')) for i, n in enumerate(NEED))
    head_ = f'<div style="display: flex; align-items: center; gap: 8px"><span style="flex: 1; font-size: 22px">{title}</span>{right}{close}</div>'
    lst = f'<div style="flex: 1; min-height: 0; overflow: hidden; display: flex; flex-direction: column; gap: 2px">{rows}</div>'
    top = 150 if kind == 'run' else 453
    return and_home() + SB.scrim(0.4) + SB.and_sheet_shell(top, head_ + lst, title)


page('v2-ios-home-running', 'PocketIon v2 · Home · 3 + “N more” per section', ios_home(), 390, 844, th)
page('v2-ios-home-running-open', 'PocketIon v2 · Home · Running sheet', ios_sheet('run'), 390, 844, th)
page('v2-ios-home-waiting-sheet', 'PocketIon v2 · Home · Needs you sheet', ios_sheet('need'), 390, 844, th)
FAM = dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
page('v2-and-home-running', 'PocketIon v2 · Android Home · 3 + “N more” per section', and_home(), 412, 915, th, **FAM)
page('v2-and-home-running-open', 'PocketIon v2 · Android Home · Running sheet', and_sheet('run'), 412, 915, th, **FAM)
page('v2-and-home-waiting-sheet', 'PocketIon v2 · Android Home · Needs you sheet', and_sheet('need'), 412, 915, th, **FAM)


# ---------------------------------------------------------------- spec board
W, H, S = 390, 844, 0.62


def mini(n, title, see, body, bad=False):
    w, h = round(W * S), round(H * S)
    col = COt if bad else INK
    border = f'2px solid {rgba(CO, 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 70px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: {border}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


def today():
    """✕ what ships: the header counts 9, three rows show, nothing leads to the other six; Needs you rows show raw commands."""
    raw = [('Add rate limiter to /transfers', 'git -C /tmp/ledger-svc-rate merge --no-ff…', 'amber', 'terminal'),
           ('Checkout flow e2e', 'git worktree remove /tmp/ledger-svc-e2e…', 'amber', 'terminal'),
           ('Ship rate limiter', 'gh pr merge 42 --squash --delete-branch…', 'amber', 'terminal')]
    need = [i_need(*n) for n in raw] + [i_more('2 more waiting', dot(AM, 8), '#')]
    runs = [i_run(a, f'MacBook Pro · Running · Step {s}', '') for (a, _, _), s in zip(RUN[:3], (110, 386, 318))]
    return ios_home(i_head('Needs you', capsule()) + i_card(need) + i_head(f'Running · {len(RUN)}') + i_card(runs))


row = ''.join([mini('✕', 'Today', '“Running · 9” but three rows and no way to the other six. Waiting rows show raw commands; running rows repeat the host, “Running” and a step number.', today(), True),
               mini('①', 'Same pattern in both', 'Three rows each. The last row of the card: “2 more waiting ›” / “6 more running ›”, with the section’s own glyph.', ios_home()),
               mini('②', '“6 more running” → sheet', 'The whole section, the same rows, scrolling inside the sheet. Tap a row: the sheet closes, the chat opens.', ios_sheet('run')),
               mini('③', '“2 more waiting” → sheet', 'Same sheet for Needs you, with its button under the list. One of the five needs an answer, so it says Approve 4.', ios_sheet('need'))])
rules = [('One pattern', 'Needs you and Running work the same: up to three rows, then “N more waiting ›” / “N more running ›” as the last row of the same card, then a sheet. Where three don’t fit above the project chips, Running gives up rows first. No “See all”, no inline growing.'),
         ('The sheet', 'Title with the count, and for Needs you the Approve button at full width under the list. The same rows as Home. It opens at the height of its content, up to the large detent, and the list scrolls inside it. Home itself never grows; it scrolls only when it is too tall for the screen.'),
         ('Rows', 'Running: title, then what it is doing now; on the right, how long the turn has run (only when known). No host — the pill already says it, so “Cloud ·” / “MacBook Pro ·” appears only in All hosts. Never “Running” or “Step 386”. Waiting: what it asks in words (“Run a command · 12m”, “Merge PR #42 into main · risky”), never the raw command.'),
         ('Order', 'Needs you: oldest first. Running: most recent activity first. Rows keep their order while the sheet is open; a finished one fades out.'),
         ('Greeting', 'With two or more lists on screen the big greeting is one line: “5 need you · 9 running”.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 120px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Home lists</h1>
  <span style="font-size: 15px; color: {SEC}">Needs you and Running, one pattern: three rows, “N more ›”, a sheet that scrolls.</span></div>
  <div style="display: flex; gap: 28px; align-items: flex-start">{row}</div>
  <div style="max-width: 1240px"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-home-lists', 'PocketIon v3 · Home lists', body, 1240, 1100, th, bg='#0B0C0E')
print('home lists ok')
