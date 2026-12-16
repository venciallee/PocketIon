"""Completeness pass G: Approve all from Home, one tap.

Tap "Approve all" and it runs: the capsule shows progress, every approvable row gets a spinner, approved
rows fold away, a toast says how many went through. A row that fails stays with its reason and Retry.
No sheet, no checkboxes, no Face ID / fingerprint. Questions need a typed answer, so they are skipped
and stay. Risk is shown on the Home row itself ("risky"), before the tap. Each Allow goes through the
same path as a single Allow (store.resolveNotificationApprovalAction).

Writes v2-{ios,and}-home-many (idle), v2-{ios,and}-review-asks (approving) and the spec board
v2-ds-approve-all (idle -> approving -> done -> one failed, both platforms)."""
from v2_dsl import *
import v2_android as A

OUT_NAMES = []

SEC, INK, MUT, HAIR = t['sec'], t['ink'], t['muted'], t['hair']
AM, AMt, CO, COt, EM = tone(th, 'amber'), tone(th, 'amber', True), tone(th, 'coral'), tone(th, 'coral', True), tone(th, 'emerald')

# (key, glyph, title, sub, sub tone, approvable)
ASKS = [
    ('load', 'terminal', 'Add rate limiter to /transfers', 'Run vegeta attack · 12m', 'amber', True),
    ('e2e', 'globe', 'Checkout flow e2e', 'Click “Accept cookies” · 8m', 'amber', True),
    ('ship', 'terminal', 'Ship rate limiter', 'Merge PR #42 into main · risky', 'coral', True),
    ('vite', 'chat', 'Migrate to Vite 7', 'Answer a question · 3m', 'amber', False),
]
RUNNING_AFTER = [('Add rate limiter to /transfers', 'Running vegeta attack'), ('Checkout flow e2e', 'Browser · checkout page'), ('Ship rate limiter', 'Merging PR #42')]


def _visible(state):
    """Rows left in Needs you, with the per-row state: idle / busy / failed."""
    out = []
    for key, g, ttl, sub, tn, ok in ASKS:
        if state == 'idle':
            out.append((key, g, ttl, sub, tn, 'idle'))
        elif state == 'approving':
            out.append((key, g, ttl, sub, tn, 'busy' if ok else 'idle'))
        elif state == 'done':
            if not ok:
                out.append((key, g, ttl, sub, tn, 'idle'))
        elif state == 'failed':
            if key == 'e2e':
                out.append((key, g, ttl, 'Failed · host didn’t answer', 'coral', 'failed'))
            elif not ok:
                out.append((key, g, ttl, sub, tn, 'idle'))
    return out


def headline(state):
    return {'idle': '5 things need you', 'approving': '5 things need you', 'done': '1 thing needs you', 'failed': '2 things need you'}[state]


def toast_text(state):
    return {'done': 'Approved 4', 'failed': 'Approved 3 · 1 failed'}.get(state)


def running_after(state):
    running = [('Dark mode for settings page', 'Cloud · 2 of 5 done')]
    if state in ('done', 'failed'):
        running = [r for r in RUNNING_AFTER if not (state == 'failed' and r[0] == 'Checkout flow e2e')] + running
    return running


# ------------------------------------------------------------------ iOS
def ios_retry():
    return f'<span role="button" style="height: 30px; padding: 0 12px; border-radius: 15px; display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; color: {INK}; flex: none; {glass_btn(th)}">{ic("retry", 13, INK, 2.2)}Retry</span>'


def ios_row(key, g, ttl, sub, tn, st):
    trail = {'idle': ic('chev_r', 16, MUT, 2.2), 'busy': arc(th, 16), 'failed': ios_retry()}[st]
    return (f'<a href="v2-ios-chat.dc.html" data-ask="{key}" style="display: flex; align-items: center; gap: 12px; min-height: 58px; padding: 0 14px 0 16px; text-decoration: none">{badge(th, tn, g)}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span>'
            f'<span style="font-size: 12.5px; color: {tone(th, tn, True)}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail}</a>')


def ios_capsule(state):
    if state == 'idle':
        return (f'<a href="v2-ios-review-asks.dc.html" role="button" style="display: flex; align-items: center; gap: 6px; height: 30px; padding: 0 12px; border-radius: 15px; font-size: 13px; font-weight: 600; color: {INK}; text-decoration: none; {glass_btn(th)}">'
                f'{ic("check", 13, INK, 2.6)}Approve all</a>')
    if state == 'approving':
        return (f'<span role="button" aria-disabled="true" style="display: flex; align-items: center; gap: 6px; height: 30px; padding: 0 12px; border-radius: 15px; font-size: 13px; font-weight: 600; color: {SEC}; {glass_btn(th)}">'
                f'{arc(th, 13)}Approving…</span>')
    return ''


def ios_toast(state):
    tx = toast_text(state)
    if not tx:
        return ''
    g = ic('check', 15, EM, 2.6) if state == 'done' else fi('warn', 15, CO)
    return (f'<div role="status" style="position: absolute; left: 50%; transform: translateX(-50%); bottom: 132px; height: 40px; padding: 0 16px 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; white-space: nowrap; z-index: 5; {glass(th, True)}">{g}{tx}</div>')


def ios_home(state):
    rows = _visible(state)
    div_ = f'<div style="height: 1px; background: {HAIR}; margin-left: 60px"></div>'
    items = div_.join(ios_row(*r) for r in rows)
    more = ''
    if state in ('idle', 'approving'):
        trail = arc(th, 16) if state == 'approving' else f'<span style="font-size: 13px; color: {SEC}">See all</span>{ic("chev_r", 16, MUT, 2.2)}'
        more = div_ + (f'<a href="v2-ios-activity.dc.html" style="display: flex; align-items: center; gap: 12px; min-height: 50px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 34px; display: flex; justify-content: center; flex: none">{dot(AM, 8)}</span>'
                       f'<span style="flex: 1; font-size: 15px; font-weight: 600">1 more waiting</span>{trail}</a>')
    n = {'idle': 5, 'approving': 5, 'done': 1, 'failed': 2}[state]
    running = running_after(state)
    rrows = div_.join(f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 54px; padding: 0 14px 0 16px; text-decoration: none"><span style="width: 34px; display: flex; justify-content: center; flex: none">{arc(th, 16)}</span>'
                      f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{a}</span><span style="font-size: 12.5px; color: {SEC}">{b}</span></span>{ic("chev_r", 16, MUT, 2.2)}</a>'
                      for a, b in running[:3])
    if len(running) > 3:
        rrows += div_ + f'<div style="display: flex; align-items: center; min-height: 44px; padding: 0 16px 0 62px; font-size: 14px; color: {SEC}">+{len(running) - 3} more running</div>'
    return mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar', 'v2-ios-drawer.dc.html')}
    {gpill(th, dot(EM, 8) + 'MacBook Pro' + ic('chev_d', 14, SEC, 2.4), 'Host', h=40, pad='0 12px 0 14px', fs=14)}
    {gbtn(th, ic('search', 20), 'Search conversations')}
  </div>
  <div style="position: absolute; left: 20px; right: 20px; top: 124px; display: flex; align-items: center; gap: 12px">
    {app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {SEC}">Welcome back, Alex</span><span style="font-size: 20px; font-weight: 700; letter-spacing: -0.01em">{headline(state)}</span></span></div>
  <div style="position: absolute; left: 16px; right: 16px; top: 196px; display: flex; flex-direction: column; gap: 8px">
    <div style="display: flex; align-items: center; justify-content: space-between; min-height: 30px; padding: 0 4px; font-size: 13px; font-weight: 600; color: {SEC}"><span>Needs you · {n} · oldest first</span>{ios_capsule(state)}</div>
    <div style="border-radius: 18px; background: {t['card']}; border: 1px solid {HAIR}; overflow: hidden">{items}{more}</div>
    <div style="padding: 10px 4px 0; font-size: 13px; font-weight: 600; color: {SEC}">Running · {len(running)}</div>
    <div style="border-radius: 18px; background: {t['card']}; border: 1px solid {HAIR}; overflow: hidden">{rrows}</div>
  </div>
  {ios_toast(state)}
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, SEC) + 'ledger-svc' + ic('chev_d', 13, SEC, 2.4), 'Project: ledger-svc', h=32, pad='0 10px', fs=13)}
    {gpill(th, ic('branch', 15, SEC) + 'main' + ic('chev_d', 13, SEC, 2.4), 'Branch: main', h=32, pad='0 10px', fs=13)}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <a href="v2-ios-sheet-context.dc.html" aria-label="Add" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {INK}">{ic('plus', 22, sw=2)}</a>
    <span style="flex: 1; font-size: 15.5px; color: {MUT}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic('mic', 21)}</span></div>'''


# ------------------------------------------------------------------ Android
def and_row(key, g, ttl, sub, tn, st, pos):
    trail = {'idle': ic('chev_r', 20, SEC, 2),
             'busy': arc(th, 20, 2.4),
             'failed': f'<span role="button" style="height: 40px; padding: 0 12px; border-radius: 20px; display: flex; align-items: center; font-size: 14px; font-weight: 500; color: {INK}">Retry</span>'}[st]
    c = tone(th, tn)
    return A.seg_item(A.lead_box(fi(g, 20, c), rgba(c, 0.14)), ttl, f'<span style="color: {tone(th, tn, True)}">{sub}</span>', trail, pos, 'v2-and-chat.dc.html')


def and_button(state):
    if state == 'idle':
        return (f'<a href="v2-and-review-asks.dc.html" role="button" style="height: 40px; padding: 0 16px 0 12px; border-radius: 20px; background: #2B2C2F; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; color: {INK}; text-decoration: none">'
                f'{ic("check", 18, INK, 2.4)}Approve all</a>')
    if state == 'approving':
        return (f'<span role="button" aria-disabled="true" style="height: 40px; padding: 0 16px 0 12px; border-radius: 20px; background: rgba(255,255,255,0.06); display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; color: {SEC}">'
                f'{arc(th, 18, 2.4)}Approving…</span>')
    return ''


def and_snack(state):
    tx = toast_text(state)
    if not tx:
        return ''
    act = '<span style="font-size: 14px; font-weight: 500; color: #255CE6">Retry</span>' if state == 'failed' else ''
    return (f'<div role="status" style="position: absolute; left: 12px; right: 12px; bottom: 96px; min-height: 48px; border-radius: 4px; background: #E3E3E6; color: #1B1C1E; display: flex; align-items: center; gap: 12px; padding: 0 16px; box-sizing: border-box; font-size: 14px; z-index: 5; box-shadow: 0 4px 12px rgba(0,0,0,0.4)">'
            f'<span style="flex: 1">{tx}</span>{act}</div>')


def and_home(state):
    rows = _visible(state)
    total = len(rows) + (1 if state in ('idle', 'approving') else 0)
    items = ''
    for i, r in enumerate(rows):
        pos = 'only' if total == 1 else ('first' if i == 0 else ('last' if i == total - 1 else 'mid'))
        items += and_row(*r, pos)
    if state in ('idle', 'approving'):
        trail = arc(th, 20, 2.4) if state == 'approving' else ic('chev_r', 20, SEC, 2)
        items += A.seg_item(A.lead_box(dot(AM, 8)), '1 more waiting', 'See all in Activity', trail, 'last', '#', 60)
    n = {'idle': 5, 'approving': 5, 'done': 1, 'failed': 2}[state]
    running = running_after(state)
    shown = running[:3]
    ritems = ''.join(A.seg_item(A.lead_box(arc(th, 18)), a, b, ic('chev_r', 20, SEC, 2),
                                'only' if len(shown) == 1 else ('first' if i == 0 else ('last' if i == len(shown) - 1 else 'mid')), '#', 64) for i, (a, b) in enumerate(shown))
    return f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">
    {A.icon_btn(ic('menu', 24, sw=2), 'Open navigation drawer')}{A.m3chip(dot(EM, 8) + 'MacBook Pro' + ic('chev_d', 16, SEC, 2.2), label='Host')}{A.icon_btn(ic('search', 22), 'Search')}</div>
  <div style="position: absolute; left: 20px; right: 20px; top: 118px; display: flex; align-items: center; gap: 14px">{app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {SEC}">Welcome back, Alex</span><span style="font-size: 22px">{headline(state)}</span></span></div>
  <div style="position: absolute; left: 12px; right: 12px; top: 186px; display: flex; flex-direction: column; gap: 2px">
    <div style="display: flex; align-items: center; justify-content: space-between; min-height: 40px; padding: 0 4px 8px 4px"><span style="font-size: 14px; font-weight: 600; color: {SEC}">Needs you · {n} · oldest first</span>{and_button(state)}</div>{items}
    <span style="padding: 18px 4px 8px; font-size: 14px; font-weight: 600; color: {SEC}">Running · {len(running)}</span>
    {ritems}
  </div>
  {and_snack(state)}
  <div style="position: absolute; left: 12px; right: 12px; bottom: 92px; display: flex; gap: 8px; {"opacity: 0;" if toast_text(state) else ""}">
    {A.m3chip(ic('folder', 18, SEC) + 'ledger-svc' + ic('chev_d', 16, SEC, 2.2), label='Project')}
    {A.m3chip(ic('branch', 18, SEC) + 'main' + ic('chev_d', 16, SEC, 2.2), label='Branch')}
  </div>''' + A.input_bar('Ask anything, @ files, / actions', running=False)


# ------------------------------------------------------------------ full-size screens
page('v2-ios-home-many', 'PocketIon v2 · Home · many approvals', ios_home('idle'), 390, 844, th)
page('v2-and-home-many', 'PocketIon v2 · Android home · many approvals', and_home('idle'), 412, 915, th, family=A.ROBOTO, font_size=16)
page('v2-ios-review-asks', 'PocketIon v2 · Approve all (approving)', ios_home('approving'), 390, 844, th)
page('v2-and-review-asks', 'PocketIon v2 · Android Approve all (approving)', and_home('approving'), 412, 915, th, family=A.ROBOTO, font_size=16)
OUT_NAMES += ['v2-ios-home-many', 'v2-and-home-many', 'v2-ios-review-asks', 'v2-and-review-asks']


# ------------------------------------------------------------------ spec board
def mini(body, plat, label, sub):
    w, h = (390, 844) if plat == 'ios' else (412, 915)
    s = 0.7 if plat == 'ios' else 0.66
    fam = "Inter, system-ui, -apple-system, sans-serif" if plat == 'ios' else A.ROBOTO
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; font-weight: 700">{label}</span>'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">{sub}</span>'
            f'<div style="width: {round(w * s)}px; height: {round(h * s)}px; border-radius: {34 if plat == "ios" else 24}px; overflow: hidden; border: 1px solid {t["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({s}); transform-origin: 0 0; font-family: {fam}; font-size: {15 if plat == "ios" else 16}px; color: {INK}">{body}</div></div></div>')


STEPS = [
    ('idle', '① Tap', 'Risk is on the row (“risky”, coral) before you tap. Questions can’t be batch-approved; they stay.'),
    ('approving', '② Approving', 'Runs at once. The capsule becomes “Approving…”, every approvable row (and “1 more”) swaps its chevron for a spinner.'),
    ('done', '③ Done', 'Approved rows fold away and move to Running. Toast “Approved 4” for 2 s, success haptic. Only the question is left.'),
    ('failed', '④ One failed', 'The failed row stays with its reason and Retry; the rest went through. Toast “Approved 3 · 1 failed”, error haptic.'),
]
ios_panels = ''.join(mini(ios_home(s), 'ios', l, d) for s, l, d in STEPS)
and_panels = ''.join(mini(and_home(s), 'and', l, d.replace('Toast', 'Snackbar').replace('capsule', 'tonal button')) for s, l, d in STEPS)

rules = [
    ('One tap', 'No sheet, no checkboxes, no Face ID / fingerprint. Tapping Approve all is the decision, the same as tapping Allow on one ask — single Allow has no biometric gate either.'),
    ('What it approves', 'Every waiting command, browser and file ask on this host, including the ones folded into “N more”. Questions are skipped (they need a typed answer). Shown only when ≥ 2 asks are approvable.'),
    ('Risk', 'The Home row carries the risk before the tap: coral sub-line “Merge PR #42 into main · risky” (same classifier as before). Approve all includes risky asks — the row is the review.'),
    ('Progress', 'Capsule → spinner + “Approving…”, disabled. Rows: chevron → spinner. Asks resolve in parallel (max 4 at a time) through the same path as a single Allow; each row folds away as soon as its own Allow lands.'),
    ('Done', 'Toast (iOS glass capsule) / Snackbar (Android) “Approved 4”, 2 s, success haptic. Headline recounts (“1 thing needs you”). Nothing to undo — the agent is already running.'),
    ('Failure', 'One silent retry on a network error. Still failing: the row stays with a coral reason (“Failed · host didn’t answer”) and Retry; toast “Approved 3 · 1 failed”, error haptic. Android Snackbar adds a Retry action.'),
    ('Offline host', 'Capsule hidden and the rows say “Host offline”; nothing is queued.'),
    ('Watch', 'No Approve all on the watch; it keeps hold-to-allow per ask.'),
    ('中文', '全部批准 ／ 正在批准… ／ 已批准 4 项 ／ 已批准 3 项 · 1 项失败 ／ 失败 · 主机未响应 ／ 重试 ／ 合并 PR #42 到 main · 有风险'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {t["body"]}">{b}</span></div>' for a, b in rules)

board = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 22px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Approve all, one tap</h1>
  <span style="font-size: 15px; color: {SEC}">Tap → it runs → done, or Retry on the row that failed. No sheet, no checkboxes, no Face ID.</span></div>
  <div style="font-size: 13px; font-weight: 700; color: {SEC}">iOS</div>
  <div style="display: flex; gap: 28px">{ios_panels}</div>
  <div style="font-size: 13px; font-weight: 700; color: {SEC}">Android</div>
  <div style="display: flex; gap: 28px">{and_panels}</div>
  <div style="max-width: 1340px">{rule_html}</div>
</div>'''
page('v2-ds-approve-all', 'PocketIon v2 · Approve all, one tap', board, 1440, 2060, th, bg='#0B0C0E')
OUT_NAMES.append('v2-ds-approve-all')
print('G', len(OUT_NAMES))
