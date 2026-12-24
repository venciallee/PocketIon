"""Everything that slides up is one frame: way out, title or field, one action; sections of rows in a box; one thing pinned
at the bottom. The rows are the rows of a page (16 from the sheet, 16 more in the box), so a sheet and a page line up.
List: half by default, full when scrolled (HIG: "A resizable sheet expands when people scroll its contents or drag the
grabber"). Short: as tall as its content. Form: full. Grey bars only for what comes over the network. The rules and the
other popups are in v2_which_popup.py. Synthetic text only (AGENTS.md)."""
from v2common import *
import v2_pages as P
from v2_pages import W, H, AW, AH, AF, TD, D, RED, BLU, raw, TERM, PIN, sec, chat, behind, a_btn, a_host

HALF, FULL = 414, 62                                          # where the sheet's top edge is, measured
BAR = 'rgba(12,13,16,0.08)', 'rgba(255,255,255,0.10)'          # skeleton: the tonal ink of the quiet button


# ---------------------------------------------------------------- the sheet
def grip(th):
    return f'<span aria-hidden="true" style="position: absolute; left: 50%; top: 6px; margin-left: -18px; width: 36px; height: 5px; border-radius: 3px; background: {T[th]["muted"]}; opacity: .5"></span>'


def field(th, text, query='', focus=False, full=False):
    """The search field is the header. Close joins it when the sheet is full and there is no page left to tap."""
    t = T[th]
    caret = f'<span aria-hidden="true" style="width: 2px; height: 20px; border-radius: 1px; background: {tone(th, "blue")}"></span>' if focus else ''
    inner = f'<span style="color: {t["ink"]}">{query}{caret.replace('style="', 'style="display: inline-block; vertical-align: -4px; ')}</span>' if query else caret + text
    f = f'<div style="flex: 1; min-width: 0; height: 44px; border-radius: 22px; background: {rgba(t["ink"], 0.06 if th == "light" else 0.10)}; display: flex; align-items: center; gap: 8px; padding: 0 16px; font-size: 17px; color: {t["muted"]}; box-sizing: border-box; white-space: nowrap; overflow: hidden">{ic("search", 18, t["sec"], 2)}{inner}</div>'
    x = gbtn(th, ic('close', 17, sw=2.4), 'Close', nested=True) if focus or full else ''
    return f'<div style="display: flex; align-items: center; gap: 8px">{f}{x}</div>'


titled = lambda th, title, action='': sheet_top(th, 'ios', title, action)


def sheet(th, head, body, at='half', foot='', bg='home', label='Sheet', h=0, keyboard=False):
    """The frame. head: 44 high, 16 from the top. body: starts 16 under it. foot: pinned, the list fades out under it."""
    t = T[th]
    back = behind(th) if bg == 'home' else chat(th, False) + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 4"></div>'
    if at == 'full':
        pos, r, face = f'left: 0; right: 0; top: {FULL}px; bottom: {KEYS if keyboard else 0}px', '38px 38px 0 0', f'background: {t["sheet"]}'
    else:
        pos, r, face = f'left: 8px; right: 8px; {"top: %dpx" % HALF if at == "half" else "height: %dpx" % h}; bottom: 8px', '44px', lg_sheet(th)
    mask = 'linear-gradient(180deg, #000 calc(100% - 28px), transparent)'
    ft = f'<div style="flex: none; padding: 8px 0 {16 if at != "full" else 34}px">{foot}</div>' if foot else ''
    fade = f'-webkit-mask-image: {mask}; mask-image: {mask};' if foot else ''
    return (back + f'<section aria-label="{label}" style="position: absolute; {pos}; border-radius: {r}; {face}; padding: 16px 16px 0; box-sizing: border-box; overflow: hidden; z-index: 5; display: flex; flex-direction: column">'
            f'{grip(th) if at != "fit" else ""}<div style="flex: none">{head}</div><div style="flex: 1; min-height: 0; overflow: hidden; margin-top: 16px; {fade}">{body}</div>{ft}</section>' + (keys(th, KEYS) if keyboard else ''))


KEYS = 300


def keys(th, h):
    """A keyboard, only as a shape: it says how much room is left."""
    face, key = ('#D5D7DC', '#FFFFFF') if th == 'light' else ('#2B2C30', 'rgba(255,255,255,0.22)')
    line = lambda n, side=0: f'<div style="display: flex; gap: 6px; padding: 0 {side}px">' + f'<span style="flex: 1; height: 42px; border-radius: 6px; background: {key}"></span>' * n + '</div>'
    return f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: {h}px; z-index: 6; background: {face}; padding: 10px 4px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">{line(10)}{line(9, 18)}{line(7, 52)}{line(1, 84)}</div>'


def middle(th, big, small, btn='', plat='ios', pad=60):
    """Nothing here, or it failed: one line that says it, one that says what to do, one button. In the middle of the free space."""
    t, ios = T[th], plat == 'ios'
    b = (f'<button style="height: {44 if ios else 48}px; padding: 0 {20 if ios else 24}px; border-radius: {22 if ios else 24}px; font-size: {16 if ios else 14}px; font-weight: {600 if ios else 500}; background: {rgba(t["ink"], 0.08 if th == "light" else 0.12)}">{btn}</button>') if btn else ''
    return (f'<div role="status" style="height: 100%; padding-bottom: {pad}px; box-sizing: border-box; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 16px"><span style="text-align: center; padding: 0 16px"><span style="display: block; font-size: 16px; line-height: {21 if ios else 24}px; font-weight: {600 if ios else 500}">{big}</span>'
            f'<span style="font-size: {13 if ios else 14}px; line-height: {18 if ios else 20}px; color: {t["sec"]}">{small}</span></span>{b}</div>')


def last(th, text, btn='', plat='ios'):
    """The last row of a list that comes in pages: a ring, the end, or what went wrong."""
    t = T[th]
    if text == 'ring':
        return f'<div role="progressbar" aria-label="Loading" style="display: flex; justify-content: center; align-items: center; height: 52px">{arc(th, 16, 2, t["sec"])}</div>'
    h, fs = (36, 15) if plat == 'ios' else (40, 14)
    b = f'<button style="height: {h}px; padding: 0 16px; border-radius: {h // 2}px; font-size: {fs}px; font-weight: 500; color: {t["ink"]}; background: {rgba(t["ink"], 0.08 if th == "light" else 0.12)}">{btn}</button>' if btn else ''
    return f'<div style="display: flex; align-items: center; justify-content: {"space-between" if btn else "center"}; min-height: 52px; padding: 0 16px; font-size: {13 if plat == "ios" else 14}px; color: {t["sec"]}">{text}{b}</div>'


# ---------------------------------------------------------------- what is in it: sections of rows in a box, the same as on a page
def item(th, title, sub='', right='', lead='', strong=False, dim=False, lines=1):
    """One row for every list. The state is said in the second line; the right side holds one thing."""
    t = T[th]
    clamp = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis' if lines == 1 else f'overflow-wrap: anywhere; display: -webkit-box; -webkit-line-clamp: {lines}; -webkit-box-orient: vertical; overflow: hidden'
    s = f'<span style="font-size: 13px; line-height: 18px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    r = f'<span style="flex: none; display: flex; align-items: center; font-size: 13px; line-height: 21px; color: {t["muted" if dim else "sec"]}; font-variant-numeric: tabular-nums">{right}</span>' if right else ''
    return (f'<div style="display: flex; align-items: center; gap: 12px; min-height: {60 if sub else 52}px; padding: {10 if sub or lines > 1 else 0}px 16px; box-sizing: border-box; {"color: " + t["muted"] if dim else ""}">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 16px; line-height: 21px; font-weight: {600 if strong else 400}; {clamp}">{title}</span>{s}</span>{r}</div>')


def group(th, rows, title='', right='', first=True, glassy=True, inset=16):
    b = P.box(th, rows, inset=inset, glassy=glassy)
    return f'<div style="padding-top: {0 if first else 20}px">{P.part(sec(th, title, right), b) if title else b}</div>'


def bone(th, w, h=12, r=6):
    return f'<span class="bone" style="display: block; width: {w}; height: {h}px; border-radius: {r}px; background: {BAR[0 if th == "light" else 1]}"></span>'


def bone_row(th, w1, w2='', tile=False):
    """The same height and the same left edge as the row it stands for."""
    lead = bone(th, '34px', 28, 14) if tile else ''
    s = bone(th, w2, 10, 5) if w2 else ''
    return f'<div style="display: flex; align-items: center; gap: 12px; min-height: {60 if w2 else 52}px; padding: 0 16px">{lead}<span style="flex: 1; display: flex; flex-direction: column; gap: 9px">{bone(th, w1)}{s}</span></div>'


check = lambda th: ic('check', 18, T[th]['ink'], 2.4)
DOT = lambda th, k, l: dot(tone(th, k), 9, l)
sd = lambda th, k: f'<span style="display: inline-block; width: 7px; height: 7px; border-radius: 4px; background: {tone(th, k)}; margin-right: 6px; vertical-align: 1px"></span>'
STATE = lambda th: {'new': f'{sd(th, "emerald")}New reply · ', 'ask': f'{sd(th, "amber")}<span style="color: {tone(th, "amber", True)}">Needs approval</span> · ', 'task': 'Background task running · ', '': ''}


# ---------------------------------------------------------------- 1 search conversations (local, no skeleton)
def search(th, at='half', query='', focus=False, none=False):
    W_ = STATE(th)
    if none:
        return sheet(th, field(th, '', 'payroll', True, True), middle(th, 'No matches for “payroll”', 'Search looks at titles and project names.', 'Clear search', pad=20), 'full', label='Search', keyboard=True)
    rows = [item(th, a, W_.get(st, '') + p, tm, strong=True) for a, p, st, tm, o, w in P.FOUND[:6 if at == 'half' else 12]]
    return sheet(th, field(th, 'Search chats &amp; projects', query, focus, at == 'full'), group(th, rows, 'Recent', glassy=at != 'full'), at, label='Search')


# ---------------------------------------------------------------- 2 branch (network, skeleton)
BR = [('main', '', True, ''), ('feat/tenant-quota-limits', '12m', False, ''), ('fix/redis-timeout-retry', '2h', False, ''), ('feat/rate-limiter-per-tenant', '5h', False, 'In another worktree · ~/code/ledger-svc-wt'),
      ('feat/transfers-idempotency-key-for-partial-refunds', '1d', False, ''), ('docs/api-error-codes', '3d', False, ''), ('ci/release-e2e-gate', '4d', False, ''), ('refactor/ledger-store-interface', '6d', False, ''),
      ('fix/flaky-retry-clock', '1w', False, ''), ('feat/webhook-signatures', '2w', False, ''), ('fix/decimal-rounding-in-fx', '3w', False, ''), ('feat/audit-log-export', '1mo', False, ''), ('docs/onboarding-local-redis', '2mo', False, ''), ('feat/settlement-batches', '4mo', False, '')]


def bname(th, n, dim=False):
    t = T[th]
    a, s, b = n.rpartition('/')
    return f'<span style="color: {t["muted" if dim else "sec"]}">{a}{s}</span>{b}'.replace('-', '-<wbr>') if s else n


def worktree(th, on=False, glassy=True):
    t = T[th]
    sw = f'<span role="switch" aria-checked="{str(on).lower()}" aria-label="New worktree" style="width: 64px; height: 28px; border-radius: 14px; background: {"#34C759" if on else rgba(t["ink"], 0.16)}; position: relative; flex: none"><span style="position: absolute; {"right" if on else "left"}: 2px; top: 2px; width: 39px; height: 24px; border-radius: 12px; background: #FFFFFF; box-shadow: 0 1px 3px rgba(0,0,0,.18)"></span></span>'
    return P.box(th, [f'<div style="display: flex; align-items: center; gap: 12px; min-height: 60px; padding: 10px 16px; box-sizing: border-box"><span style="flex: 1; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 16px; line-height: 21px; font-weight: 600">New worktree</span><span style="font-size: 13px; line-height: 18px; color: {t["sec"]}">Keeps your checkout untouched</span></span>{sw}</div>'], glassy=glassy)


Q = 'tenant'
FOUND_BR = [('feat/tenant-quota-limits', '12m', False, ''), ('feat/rate-limiter-per-tenant', '5h', False, 'In another worktree · ~/code/ledger-svc-wt'), ('fix/tenant-header-case', '3w', False, ''), ('chore/tenant-fixtures', '2mo', False, '')]
OLD_BR = [('ci/cache-go-modules', '3w', False, ''), ('fix/decimal-rounding-in-fx', '3w', False, ''), ('feat/audit-log-export', '1mo', False, ''), ('chore/remove-legacy-v1-routes', '1mo', False, ''), ('refactor/split-transfer-handler', '3mo', False, ''), ('perf/pgx-pool-tuning', '5mo', False, ''), ('fix/negative-balance-guard', '5mo', False, ''), ('chore/renovate-config', '6mo', False, ''),
          ('exp/batch-writer-benchmark', '6mo', False, ''), ('feat/fx-rates-cache', '6mo', False, ''), ('fix/utc-cutoff-for-reports', '8mo', False, ''), ('feat/csv-statement-export', '14mo', False, '')]


def match(th, n, dim=False):
    """What was typed is ink and semibold, the rest is grey."""
    t = T[th]
    return f'<span style="color: {t["muted" if dim else "sec"]}">{n}</span>'.replace(Q, f'<span style="color: {t["muted" if dim else "ink"]}; font-weight: 600">{Q}</span>').replace('-', '-<wbr>').replace('font-<wbr>weight', 'font-weight')


def branch(th, at='half', loading=False, on=False, state=''):
    """state: more (the next page is on its way), stuck (it didn't come), end, search, error."""
    g = at != 'full' and not state or state == 'error'
    row_ = lambda f: lambda a, tm, c, s: item(th, f(th, a, bool(s) and not on), s, check(th) if c else tm, strong=c, dim=bool(s) and not on, lines=2)
    if loading:
        return sheet(th, field(th, 'Search branches'), group(th, [bone_row(th, w) for w in ('24%', '46%', '58%', '40%', '66%')], 'ledger-svc'), at, worktree(th), label='Branch')
    if state == 'error':
        return sheet(th, field(th, 'Search branches'), middle(th, 'Couldn’t load branches', 'MacBook Pro didn’t answer. You can start on main.', 'Retry', pad=24), at, worktree(th), label='Branch')
    if state == 'search':
        return sheet(th, field(th, '', Q, True, True), group(th, [row_(match)(*x) for x in FOUND_BR], 'ledger-svc', glassy=False) + last(th, 'ring'), 'full', worktree(th, on, False), label='Branch', keyboard=True)
    if state:
        end = {'more': last(th, 'ring'), 'stuck': last(th, 'Couldn’t load more', 'Retry'), 'end': last(th, 'All 214 branches')}[state]
        body = f'<div style="height: 100%; display: flex; flex-direction: column; justify-content: flex-end; padding-bottom: 12px; box-sizing: border-box">{group(th, [row_(bname)(*x) for x in OLD_BR], glassy=False)}{end}</div>'
        return sheet(th, field(th, 'Search 214 branches', full=True), body, 'full', worktree(th, on, False), label='Branch')
    n = 5 if at == 'half' else 13
    return sheet(th, field(th, 'Search 214 branches', full=at == 'full'), group(th, [row_(bname)(*x) for x in BR[:n]], 'ledger-svc', glassy=g), at, worktree(th, on, g), label='Branch')


# ---------------------------------------------------------------- 3 project (local)
PROJ = [('ledger-svc', '', True), ('web-console', '', False), ('payments-gateway', '~/code/payments-gateway', False), ('payments-gateway', '~/archive/payments-gateway', False), ('design-tokens', '', False), ('release-notes', '', False)]


def project(th, at='half'):
    t = T[th]
    rows = [item(th, a, s, check(th) if c else '', strong=c) for a, s, c in PROJ]
    new = f'<button style="width: 100%; height: 50px; border-radius: 25px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 17px; font-weight: 600; background: {rgba(t["ink"], 0.08 if th == "light" else 0.12)}">{ic("plus", 20, t["ink"], 2.2)}New project</button>'
    return sheet(th, field(th, 'Search 9 projects', full=at == 'full'), group(th, [item(th, 'No project')]) + group(th, rows, 'Local', first=False), at, new, label='Project')


# ---------------------------------------------------------------- 4 background tasks (already on the phone)
TASKS = [('blue', 'terminal', 'Run the race tests', 'go test ./... -race -count=20', '2:41')]
DONE = [('neutral', 'check', 'Sync the local branch', 'git pull --ff-only origin main', '4m'), ('coral', 'x', 'Build with bundle analysis', 'exit 1', '9m'), ('neutral', 'check', 'Add the limits table', 'psql -f migrations/0042_limits.sql', '12m'),
        ('neutral', 'check', 'Load test staging', 'vegeta attack -rate=2000', '26m'), ('neutral', 'check', 'Lint the server', 'golangci-lint run ./internal/...', '31m')]
tb = lambda th, tn, g: badge(th, tn, 'terminal') if g == 'terminal' else f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {rgba(T[th]["ink"], 0.07) if tn == "neutral" else rgba(tone(th, tn), 0.14)}; display: flex; align-items: center; justify-content: center; flex: none">{ic("check" if g == "check" else "close", 14, T[th]["sec"] if tn == "neutral" else tone(th, tn, True), 2.8)}</span>'


def tasks(th, at='half'):
    t = T[th]
    two = lambda c: f'<span style="color: {tone(th, "coral", True)}">Failed · exit 1</span>' if c == 'exit 1' else f'<span style="{MONO}; font-size: 12px">{c}</span>'
    r = lambda L: [item(th, a, two(c), tm, tb(th, tn, g), strong=True) for tn, g, a, c, tm in L]
    g = at != 'full'
    fin = f'<span style="display: flex; margin-right: -3px">{ic("chev_d", 14, t["sec"], 2.2)}</span>'
    return sheet(th, titled(th, 'Background tasks'), group(th, r(TASKS), 'Running · 1', glassy=g, inset=62) + group(th, r(DONE), 'Finished · 5', fin, False, g, 62), at, bg='chat', label='Background tasks')


# ---------------------------------------------------------------- 5 artifacts (network, skeleton)
def seg(th, items, on=0):
    t = T[th]
    return (f'<div style="display: flex; height: 36px; padding: 2px; border-radius: 18px; background: {rgba(t["ink"], 0.06 if th == "light" else 0.10)}; box-sizing: border-box">'
            + ''.join(f'<span style="flex: 1; border-radius: 16px; display: flex; align-items: center; justify-content: center; font-size: 13px; font-weight: 600; {"background: " + ("#FFFFFF" if th == "light" else "rgba(255,255,255,0.18)") + "; box-shadow: 0 1px 3px rgba(12,13,16,.10)" if i == on else "color: " + t["sec"]}">{x}</span>' for i, x in enumerate(items)) + '</div>')


def artifacts(th, at='half', loading=False):
    t = T[th]
    if loading:
        body = f'{bone(th, "100%", 36, 18)}<div style="padding: 20px 0 8px">{bone(th, "92px", 11, 5)}</div>' + P.box(th, [bone_row(th, a, b, True) for a, b in (('62%', '38%'), ('48%', '52%'), ('70%', '30%'))], glassy=at != 'full')
        return sheet(th, titled(th, 'Artifacts'), body, at, bg='chat', label='Artifacts')
    num = lambda a, b: f'<span style="{MONO}; font-size: 13px; white-space: nowrap"><span style="color: {tone(th, "emerald", True)}">+{a}</span>' + (f' <span style="color: {tone(th, "coral", True)}">−{b}</span>' if b else '') + '</span>'
    f = lambda k: f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {rgba(t["ink"], 0.06 if th == "light" else 0.10)}; display: flex; align-items: center; justify-content: center; flex: none">{fileicon(k, 17, th)}</span>'
    g = at != 'full'
    need = f'Draft · <span style="color: {tone(th, "amber", True)}">Needs review</span>'
    docs = [P.row(th, badge(th, 'violet', 'doc'), 'Rate limiter design', need), P.row(th, badge(th, 'violet', 'doc'), 'Implementation plan', 'v2 · Approved · 2 comments'), P.row(th, badge(th, 'violet', 'doc'), 'Walkthrough', '1 recording')]
    code = [P.row(th, f('go'), 'ratelimit.go', 'middleware/', trail=num(96, 4)), P.row(th, f('go'), 'transfers.go', 'router/', trail=num(18, 6)), P.row(th, f('go'), 'ratelimit_test.go', 'middleware/', trail=num(10, 2)), P.row(th, f('yaml'), 'limits.yaml', 'config/', trail=num(4, 2))]
    allb = f'<button style="height: 44px; border-radius: 22px; font-size: 16px; font-weight: 600; text-align: center; background: {rgba(t["ink"], 0.08 if th == "light" else 0.12)}">Review all changes</button>'
    media = [P.row(th, badge(th, 'cyan', 'photo'), 'Load test dashboard', 'Browser recording · 0:42')]
    s20 = lambda x: f'<div style="padding-top: 20px">{x}</div>'
    body = (seg(th, ['All 8', 'Docs 3', 'Code 4', 'Media 1']) + s20(P.part(sec(th, 'Documents'), P.box(th, docs, glassy=g)))
            + s20(P.part(sec(th, 'Code changes · 4 files', num(128, 14)), P.box(th, code, glassy=g), allb)) + s20(P.part(sec(th, 'Media'), P.box(th, media, glassy=g))))
    return sheet(th, titled(th, 'Artifacts'), body, at, bg='chat', label='Artifacts')


# ---------------------------------------------------------------- 6 where it runs (local, as tall as its three rows)
def location(th):
    t = T[th]
    ico = lambda n: f'<span style="width: 34px; flex: none; color: {t["sec"]}; display: flex; justify-content: center">{ic(n, 20)}</span>'
    cp = lambda l: f'<button aria-label="{l}" style="width: 20px; flex: none; color: {t["muted"]}; display: flex; justify-content: center">{ic("copy", 18)}</button>'
    r = lambda i, a, b, c='': f'<div style="display: flex; align-items: center; gap: 12px; min-height: 60px; padding: 10px 16px; box-sizing: border-box">{ico(i)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 16px; line-height: 21px; font-weight: 600">{a}</span>{b}</span>{c}</div>'
    mono = lambda s: f'<span style="{MONO}; font-size: 13px; line-height: 18px; color: {t["sec"]}; overflow-wrap: anywhere">{s}</span>'
    on = f'<span style="font-size: 13px; line-height: 18px; color: {t["sec"]}; display: flex; align-items: center; gap: 6px">{dot(tone(th, "emerald"), 7)}Online · This computer</span>'
    rows = [r('laptop', 'MacBook Pro', on), r('folder', 'ledger-svc', mono(P.PATH), cp('Copy path')), r('branch', 'Branch', mono(P.BRANCH.replace('-', '-<wbr>')), cp('Copy branch'))]
    return sheet(th, titled(th, 'Where it runs'), P.box(th, rows, inset=62, glassy=True), 'fit', bg='chat', label='Where it runs', h=292)


# ================================================================ Android: Material's ModalBottomSheet, half open, 28 at the top
A_HALF = AH // 2


def android(th):
    P.android(th)
    globals().update(TD=P.TD, A_SEG={'dark': '#222326', 'light': '#FFFFFF'}[th], AND_ON={'dark': '#2E3545', 'light': '#E4E7EC'}[th])


android('dark')


def a_sheet(head, body, at='half', foot='', bg='home', label='Sheet', h=0, keyboard=False):
    pos = {'half': f'top: {A_HALF}px; bottom: 0', 'full': f'top: 40px; bottom: {KEYS if keyboard else 0}px', 'fit': f'height: {h}px; bottom: 0'}[at]
    ft = f'<div style="flex: none; padding: 8px 0 24px">{foot}</div>' if foot else ''
    mask = 'linear-gradient(180deg, #000 calc(100% - 28px), transparent)'
    fade = f'-webkit-mask-image: {mask}; mask-image: {mask};' if foot else ''
    return (a_back(bg) + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {"rgba(0,0,0,0.5)" if P.AT == "dark" else "rgba(0,0,0,0.32)"}; z-index: 4"></div>'
            f'<section aria-label="{label}" style="position: absolute; left: 0; right: 0; {pos}; border-radius: 28px 28px 0 0; background: {P.A_LOW}; padding: 0 16px; box-sizing: border-box; overflow: hidden; z-index: 5; display: flex; flex-direction: column">'
            f'<span aria-hidden="true" style="align-self: center; flex: none; width: 32px; height: 4px; margin: 16px 0; border-radius: 2px; background: {rgba(TD["ink"], 0.4)}"></span><div style="flex: none">{head}</div><div style="flex: 1; min-height: 0; overflow: hidden; margin-top: 16px; {fade}">{body}</div>{ft}</section>'
            + (keys(P.AT, KEYS) if keyboard else ''))


def a_back(bg):
    if bg == 'chat':
        q = lambda x: f'<p style="margin: 0; font-size: 14px; line-height: 20px; color: {TD["sec"]}">{x}</p>'
        p = lambda x: f'<p style="margin: 0; font-size: 16px; line-height: 24px">{x}</p>'
        return P.a_bar(a_btn('arrow_back', 'Back'), 'Rate limiter for transfers', a_btn('more_v' if 'more_v' in S else 'more', 'More')) + f'<div style="position: absolute; left: 16px; right: 16px; top: 120px; display: flex; flex-direction: column; gap: 16px">{q("Worked for 12m · 6 files")}{p("The limiter now falls back to an in-memory bucket when Redis is away, and logs once per minute instead of on every request.")}{p("Load test at 2,000 requests per second: p99 is 8 ms, no dropped transfers.")}</div>'
    box_ = ''.join(f'<div style="position: absolute; left: 16px; right: 16px; top: {y}px; height: 72px; border-radius: 20px; background: {P.A_CARD}"></div>' for y in (200, 300))
    return f'<header style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">{a_btn("menu" if "menu" in S else "sidebar", "Open navigation")}{a_host(True)}{a_btn("search", "Search")}</header><div style="position: absolute; left: 16px; top: 128px; font-size: 22px; line-height: 28px">2 unread · 1 running</div>{box_}'


TILE = lambda: rgba(TD['ink'], 0.07)
a_field_ = lambda text, query='': f'<div role="search" style="height: 56px; border-radius: 28px; background: {P.A_HIGH}; display: flex; align-items: center; gap: 16px; padding: 0 16px; font-size: 16px; color: {TD["sec"]}">{ic("search", 24, TD["sec"], 2)}{a_typed(query) if query else text}</div>'
a_title = lambda x: f'<h2 style="margin: 0; font-size: 22px; line-height: 28px; font-weight: 400">{x}</h2>'


a_typed = lambda q: f'<span style="flex: 1; display: flex; align-items: center; color: {TD["ink"]}">{q}<span aria-hidden="true" style="width: 2px; height: 20px; background: {tone(P.AT, "blue")}"></span></span>{ic("close", 24, TD["sec"], 2)}'


def a_item(title, sub='', right='', lead='', strong=False, dim=False, lines=1):
    clamp = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis' if lines == 1 else f'overflow-wrap: anywhere; display: -webkit-box; -webkit-line-clamp: {lines}; -webkit-box-orient: vertical; overflow: hidden'
    x = f'<span style="font-size: 14px; line-height: 20px; color: {TD["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    r = f'<span style="flex: none; display: flex; align-items: center; font-size: 12px; line-height: 16px; color: {TD["sec"]}">{right}</span>' if right else ''
    return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: {72 if sub else 56}px; padding: {8 if sub or lines > 1 else 0}px 16px; box-sizing: border-box; background: {A_SEG}; {"color: " + TD["muted"] if dim else ""}">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; line-height: 24px; font-weight: {500 if strong else 400}; {clamp}">{title}</span>{x}</span>{r}</div>')


def a_group(rows, title='', right='', first=True):
    b = P.a_card(rows)
    return f'<div style="padding-top: {0 if first else 20}px">{P.part(P.a_sec(title, right), b) if title else b}</div>'


def and_search(at='half', none=False):
    W_ = STATE(P.AT)
    if none:
        return a_sheet(a_field_('', 'payroll'), middle(P.AT, 'No matches for “payroll”', 'Search looks at titles and project names.', 'Clear search', 'and', 20), 'full', label='Search', keyboard=True)
    return a_sheet(a_field_('Search chats &amp; projects'), a_group([a_item(a, W_.get(st, '') + p, tm) for a, p, st, tm, o, w in P.FOUND[:6 if at == 'half' else 12]], 'Recent'), at, label='Search')


def and_branch(loading=False, at='half', state=''):
    wt = P.a_card([f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 0 16px; background: {A_SEG}"><span style="flex: 1"><span id="wt" style="display: block; font-size: 16px; line-height: 24px">New worktree</span><span style="font-size: 14px; line-height: 20px; color: {TD["sec"]}">Keeps your checkout untouched</span></span>{m3_switch(P.AT, False, "wt")}</div>'])
    row_ = lambda f: lambda a, tm, c, s: a_item(f(P.AT, a, bool(s)), s, ic('check', 24, TD['ink'], 2) if c else tm, strong=c, dim=bool(s), lines=2)
    if loading:
        rows = [f'<div style="height: 56px; padding: 0 16px; display: flex; align-items: center; background: {A_SEG}">{bone(P.AT, w)}</div>' for w in ('24%', '46%', '58%', '40%')]
        return a_sheet(a_field_('Search branches'), a_group(rows, 'ledger-svc'), foot=wt, label='Branch')
    if state == 'error':
        return a_sheet(a_field_('Search branches'), middle(P.AT, 'Couldn’t load branches', 'MacBook Pro didn’t answer. You can start on main.', 'Retry', 'and', 24), foot=wt, label='Branch')
    if state == 'search':
        return a_sheet(a_field_('', Q), a_group([row_(match)(*x) for x in FOUND_BR], 'ledger-svc') + last(P.AT, 'ring'), 'full', wt, label='Branch', keyboard=True)
    if state:
        end = {'more': last(P.AT, 'ring'), 'stuck': last(P.AT, 'Couldn’t load more', 'Retry', 'and'), 'end': last(P.AT, 'All 214 branches', plat='and')}[state]
        body = f'<div style="height: 100%; display: flex; flex-direction: column; justify-content: flex-end; padding-bottom: 12px; box-sizing: border-box">{a_group([row_(bname)(*x) for x in OLD_BR])}{end}</div>'
        return a_sheet(a_field_('Search 214 branches'), body, 'full', wt, label='Branch')
    return a_sheet(a_field_('Search 214 branches'), a_group([row_(bname)(*x) for x in BR[:5 if at == 'half' else 12]], 'ledger-svc'), at, wt, label='Branch')


def and_project(at='half'):
    rows = [a_item(a, s, ic('check', 24, TD['ink'], 2) if c else '', strong=c) for a, s, c in PROJ]
    new = f'<button style="width: 100%; height: 56px; border-radius: 28px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 16px; font-weight: 500; background: {rgba(TD["ink"], 0.11)}">{ic("plus", 20, TD["ink"], 2)}New project</button>'
    return a_sheet(a_field_('Search 9 projects'), a_group([a_item('No project')]) + a_group(rows, 'Local', first=False), at, new, label='Project')


def and_location():
    """Three rows, each copied by a tap. Path and branch are never cut."""
    mono = lambda s: f'<span style="{MONO}; font-size: 14px; line-height: 20px; color: {TD["sec"]}; overflow-wrap: anywhere">{s}</span>'
    on = f'<span style="font-size: 14px; line-height: 20px; color: {TD["sec"]}; display: flex; align-items: center; gap: 6px">{dot(tone(P.AT, "emerald"), 8)}Online · This computer</span>'
    r = lambda i, a, b, cp='': (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 8px 16px; box-sizing: border-box; background: {A_SEG}"><span style="width: 24px; flex: none; color: {TD["sec"]}; display: flex">{ic(i, 24)}</span>'
                                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; line-height: 24px">{a}</span>{b}</span>' + (f'<span aria-label="{cp}" style="color: {TD["sec"]}; display: flex">{ic("copy", 20)}</span>' if cp else '') + '</div>')
    return a_sheet(a_title('Where it runs'), P.a_card([r('laptop', 'MacBook Pro', on), r('folder', 'ledger-svc', mono(P.PATH), 'Copy path'), r('branch', 'Branch', mono(P.BRANCH.replace('-', '-<wbr>')), 'Copy branch')]), 'fit', bg='chat', label='Where it runs', h=366)


def and_alert():
    """Material's basic dialog: 24 inside, 28 at the corners, text buttons at the end."""
    b = lambda x, c: f'<button style="height: 48px; padding: 0 12px; font-size: 14px; font-weight: 500; color: {c}">{x}</button>'
    return (a_back('chat') + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {"rgba(0,0,0,0.5)" if P.AT == "dark" else "rgba(0,0,0,0.32)"}; z-index: 4"></div>'
            f'<section role="alertdialog" aria-label="Delete conversation?" style="position: absolute; left: 50%; top: 50%; width: 312px; transform: translate(-50%, -50%); z-index: 5; border-radius: 28px; padding: 24px 24px 16px; box-sizing: border-box; background: {P.A_HIGH if P.AT == "dark" else "#FFFFFF"}"><h2 style="margin: 0; font-size: 24px; line-height: 32px; font-weight: 400">Delete conversation?</h2>'
            f'<p style="margin: 16px 0; font-size: 14px; line-height: 20px; color: {TD["sec"]}">This conversation will be permanently deleted.</p><div style="display: flex; justify-content: flex-end; gap: 8px; margin-right: -12px">{b("Cancel", TD["ink"])}{b("Delete", tone(P.AT, "coral", True))}</div></section>')


def and_tasks(at='half'):
    tile = lambda tn, g: f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {TILE() if tn == "neutral" else rgba(tone(P.AT, tn), 0.16)}; display: flex; align-items: center; justify-content: center; flex: none">{fi("terminal", 20, tone(P.AT, tn)) if g == "terminal" else ic("check" if g == "check" else "close", 20, TD["sec"] if tn == "neutral" else tone(P.AT, tn, True), 2.4)}</span>'
    two = lambda c: f'<span style="color: {tone(P.AT, "coral", True)}">Failed · exit 1</span>' if c == 'exit 1' else f'<span style="{MONO}; font-size: 12px">{c}</span>'
    r = lambda L: [a_item(a, two(c), tm, tile(tn, g)) for tn, g, a, c, tm in L]
    return a_sheet(a_title('Background tasks'), a_group(r(TASKS), 'Running · 1') + a_group(r(DONE), 'Finished · 5', ic('chev_d', 20, TD['sec'], 2), False), at, bg='chat', label='Background tasks')


def and_art(loading=False, at='half', state=''):
    if state:
        a = ('Couldn’t load artifacts', 'MacBook Pro didn’t answer.', 'Retry') if state == 'error' else ('No artifacts yet', 'Plans, files and recordings show up here.')
        return a_sheet(a_title('Artifacts'), middle(P.AT, *a, plat='and'), bg='chat', label='Artifacts')
    chip = lambda x, on=False: f'<span style="height: 32px; padding: 0 {12}px; border-radius: 8px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; {"background: " + AND_ON if on else "border: 1px solid " + TD["hair2"] + "; color: " + TD["sec"]}">{ic("check", 18, TD["ink"], 2) if on else ""}{x}</span>'
    if loading:
        b = lambda a, c: f'<div style="display: flex; align-items: center; gap: 16px; height: 72px; padding: 0 16px; background: {A_SEG}">{bone(P.AT, "40px", 40, 12)}<span style="flex: 1; display: flex; flex-direction: column; gap: 10px">{bone(P.AT, a)}{bone(P.AT, c, 10, 5)}</span></div>'
        return a_sheet(a_title('Artifacts'), f'<div style="display: flex; gap: 8px">{bone(P.AT, "64px", 32, 8)}{bone(P.AT, "64px", 32, 8)}{bone(P.AT, "64px", 32, 8)}</div><div style="padding: 20px 0 8px">{bone(P.AT, "92px", 12, 6)}</div>' + P.a_card([b('62%', '38%'), b('48%', '52%'), b('70%', '30%')]), bg='chat', label='Artifacts')
    f = lambda k: f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {TILE()}; display: flex; align-items: center; justify-content: center; flex: none">{fileicon(k, 20, P.AT)}</span>'
    num = lambda a, b: f'<span style="{MONO}; font-size: 14px; white-space: nowrap"><span style="color: {tone(P.AT, "emerald", True)}">+{a}</span> <span style="color: {tone(P.AT, "coral", True)}">−{b}</span></span>'
    d = lambda a, b: a_item(a, b, '', P.a_tile('violet', 'doc'))
    docs = [d('Rate limiter design', f'Draft · <span style="color: {tone(P.AT, "amber", True)}">Needs review</span>'), d('Implementation plan', 'v2 · Approved · 2 comments'), d('Walkthrough', '1 recording')]
    code = [a_item('ratelimit.go', 'middleware/', num(96, 4), f('go')), a_item('transfers.go', 'router/', num(18, 6), f('go'))]
    return a_sheet(a_title('Artifacts'), f'<div style="display: flex; gap: 8px; padding-bottom: 20px">{chip("All 8", True)}{chip("Docs 3")}{chip("Code 4")}{chip("Media 1")}</div>' + a_group(docs, 'Documents') + a_group(code, 'Code changes · 4 files', num(128, 14), False) + (a_group([a_item('Load test dashboard', 'Browser recording · 0:42', '', P.a_tile('cyan', 'photo'))], 'Media', first=False) if at == 'full' else ''), at, bg='chat', label='Artifacts')



# ================================================================ states
art_error = lambda th: sheet(th, titled(th, 'Artifacts'), middle(th, 'Couldn’t load artifacts', 'MacBook Pro didn’t answer.', 'Retry'), 'half', bg='chat', label='Artifacts')
empty = lambda th: sheet(th, titled(th, 'Artifacts'), middle(th, 'No artifacts yet', 'Plans, files and recordings show up here.'), 'half', bg='chat', label='Artifacts')
alert = lambda th: P.chat(th, False) + ios_alert(th, 'Delete conversation?', 'This conversation will be permanently deleted.', 'Delete')


# ================================================================ the boards
if __name__ == '__main__':
    IOS = [('v2-ios-sheet-search', 'Search', search), ('v2-ios-sheet-search-full', 'Search, grown', lambda th: search(th, 'full')), ('v2-ios-sheet-search-none', 'Search, no matches', lambda th: search(th, none=True)),
           ('v2-ios-branch-picker', 'Branch', branch), ('v2-ios-branch-full', 'Branch, grown', lambda th: branch(th, 'full')), ('v2-ios-branch-more', 'Branch, the next page', lambda th: branch(th, state='more')), ('v2-ios-branch-search', 'Branch, searching', lambda th: branch(th, state='search')),
           ('v2-ios-branch-loading', 'Branch, loading', lambda th: branch(th, loading=True)), ('v2-ios-branch-error', 'Branch, not loaded', lambda th: branch(th, state='error')),
           ('v2-ios-sheet-project', 'Choose a project', project), ('v2-ios-sheet-project-full', 'Choose a project, grown', lambda th: project(th, 'full')),
           ('v2-ios-activity', 'Background tasks', tasks), ('v2-ios-activity-full', 'Background tasks, grown', lambda th: tasks(th, 'full')),
           ('v2-ios-artifacts', 'Artifacts', artifacts), ('v2-ios-artifacts-full', 'Artifacts, grown', lambda th: artifacts(th, 'full')), ('v2-ios-artifacts-loading', 'Artifacts, loading', lambda th: artifacts(th, loading=True)),
           ('v2-ios-artifacts-error', 'Artifacts, not loaded', art_error), ('v2-ios-artifacts-empty', 'Artifacts, none yet', empty),
           ('v2-ios-chat-location', 'Where a conversation runs', location), ('v2-ios-alert', 'Alert', alert)]
    for name, title, f in IOS:
        for th in ('dark', 'light'):
            page(name + ('' if th == 'dark' else '-light'), f'PocketIon v5 · {title}', f(th), W, H, th)
    AND = [('v2-and-sheet-search', 'Search', and_search), ('v2-and-sheet-search-full', 'Search, grown', lambda: and_search('full')), ('v2-and-sheet-search-none', 'Search, no matches', lambda: and_search(none=True)),
           ('v2-and-branch-picker', 'Branch', and_branch), ('v2-and-branch-full', 'Branch, grown', lambda: and_branch(at='full')), ('v2-and-branch-more', 'Branch, the next page', lambda: and_branch(state='more')), ('v2-and-branch-search', 'Branch, searching', lambda: and_branch(state='search')),
           ('v2-and-branch-loading', 'Branch, loading', lambda: and_branch(True)), ('v2-and-branch-error', 'Branch, not loaded', lambda: and_branch(state='error')),
           ('v2-and-sheet-project', 'Choose a project', and_project), ('v2-and-sheet-project-full', 'Choose a project, grown', lambda: and_project('full')),
           ('v2-and-activity', 'Background tasks', and_tasks), ('v2-and-activity-full', 'Background tasks, grown', lambda: and_tasks('full')),
           ('v2-and-artifacts', 'Artifacts', and_art), ('v2-and-artifacts-full', 'Artifacts, grown', lambda: and_art(at='full')), ('v2-and-artifacts-loading', 'Artifacts, loading', lambda: and_art(True)),
           ('v2-and-artifacts-error', 'Artifacts, not loaded', lambda: and_art(state='error')), ('v2-and-artifacts-empty', 'Artifacts, none yet', lambda: and_art(state='empty')),
           ('v2-and-chat-location', 'Where a conversation runs', and_location), ('v2-and-alert', 'Alert', and_alert)]
    for th in ('light', 'dark'):
        android(th)
        for name, title, f in AND:
            page(name + ('' if th == 'dark' else '-light'), f'PocketIon v5 · Android · {title}', f(), AW, AH, th, family=AF, font_size=16)
    print('popups ok')
