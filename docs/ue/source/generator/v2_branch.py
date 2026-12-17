"""Branch picker (new conversation): a sheet like the desktop picker — search on top, the repo, the branches,
"New worktree" pinned at the bottom — with paging: 50 per page, the next page loads inline before the end.
Run after v2_ios / v2_android (it reuses the home boards from OUT as the page behind the sheet)."""
import io, contextlib, os, re
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_screens_b as SB

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
OUT = os.environ.get('OUT', '.')
TOTAL = 214
ELSEWHERE = '~/code/ledger-svc-wt/rate-limiter'
PAGE1 = [('main', '', 'current'), ('feat/tenant-quota-limits', '12m', None), ('fix/redis-timeout-retry', '2h', None),
         ('feat/rate-limiter-per-tenant', '5h', 'elsewhere'), ('chore/bump-go-1-24', '1d', None), ('feat/transfers-idempotency-key', '2d', None),
         ('docs/api-error-codes', '3d', None), ('ci/release-e2e-gate', '4d', None), ('refactor/ledger-store-interface', '6d', None),
         ('fix/flaky-retry-clock', '1w', None), ('feat/webhook-signatures', '2w', None)]
TAIL1 = [('fix/decimal-rounding-in-fx', '3w', None), ('chore/remove-legacy-v1-routes', '1mo', None), ('feat/audit-log-export', '1mo', None),
         ('docs/onboarding-local-redis', '2mo', None), ('refactor/split-transfer-handler', '3mo', None), ('feat/settlement-batches', '4mo', None),
         ('perf/pgx-pool-tuning', '5mo', None), ('fix/negative-balance-guard', '5mo', None), ('chore/renovate-config', '6mo', None),
         ('exp/batch-writer-benchmark', '6mo', None), ('feat/fx-rates-cache', '6mo', None)]
LAST = [('fix/utc-cutoff-for-reports', '1y', None), ('feat/csv-statement-export', '1y', None), ('chore/go-1-19', '1y', None),
        ('exp/event-sourcing-spike', '1y', None), ('docs/architecture-v1', '2y', None), ('feat/double-entry-core', '2y', None),
        ('feat/ledger-v0-prototype', '2y', None), ('chore/initial-ci', '2y', None), ('docs/readme-badges', '2y', None),
        ('fix/typo-in-migrations', '2y', None), ('init/scaffold', '2y', None)]
SEARCH = [('feat/tenant-quota-limits', '12m', None), ('feat/rate-limiter-per-tenant', '5h', 'elsewhere'), ('fix/tenant-header-case', '3w', None),
          ('chore/tenant-fixtures', '2mo', None), ('feat/multi-tenant-billing', '4mo', None)]


def name_html(name, plat, dim=False, q=None):
    """Never cut: wraps to two lines. The prefix (feat/, fix/) is grey, the name ink; a search match is ink, the rest grey."""
    fs = 16 if plat == 'ios' else 16
    base = MUT if dim else INK
    if q:
        i = name.lower().find(q.lower())
        if i >= 0:
            inner = (f'<span style="color: {SEC}">{name[:i]}</span><span style="color: {base}; font-weight: 600">{name[i:i + len(q)]}</span>'
                     f'<span style="color: {SEC}">{name[i + len(q):]}</span>')
        else:
            inner = f'<span style="color: {SEC}">{name}</span>'
    elif '/' in name:
        pre, leaf = name.rsplit('/', 1)
        inner = f'<span style="color: {MUT if dim else SEC}">{pre}/</span><span style="color: {base}">{leaf}</span>'
    else:
        inner = f'<span style="color: {base}">{name}</span>'
    return (f'<span style="font-size: {fs}px; line-height: 1.35; overflow-wrap: anywhere; display: -webkit-box; -webkit-line-clamp: 2; '
            f'-webkit-box-orient: vertical; overflow: hidden">{inner}</span>')


def row(plat, name, when, state, q=None):
    dim = state == 'elsewhere'
    lead = ic('branch', 16, MUT if dim else SEC)
    sub = (f'<span style="font-size: 12px; line-height: 1.35; color: {MUT}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">In another worktree · {ELSEWHERE}</span>'
           if dim else '')
    trail = ic('check', 18, INK, 2.4) if state == 'current' else f'<span style="font-size: 13px; color: {MUT}; white-space: nowrap">{when}</span>'
    h = 48 if plat == 'ios' else 56
    return (f'<div role="option" aria-selected="{str(state == "current").lower()}" aria-disabled="{str(dim).lower()}" style="display: flex; align-items: center; gap: 12px; '
            f'min-height: {h}px; padding: 6px 4px; box-sizing: border-box"><span style="width: 20px; display: flex; justify-content: center; flex: none">{lead}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px">{name_html(name, plat, dim, q)}{sub}</span>{trail}</div>')


def status_row(plat, kind):
    """The last row of the list. Paging lives here, inline: loading · error · end · searching."""
    fs = 13
    if kind == 'loading':
        return f'<div role="status" style="display: flex; align-items: center; gap: 12px; min-height: 44px; padding: 0 4px; font-size: {fs}px; color: {SEC}"><span style="width: 20px; display: flex; justify-content: center">{arc(th, 14, 1.8, SEC)}</span>Loading more…</div>'
    if kind == 'searching':
        return f'<div role="status" style="display: flex; align-items: center; gap: 12px; min-height: 44px; padding: 0 4px; font-size: {fs}px; color: {SEC}"><span style="width: 20px; display: flex; justify-content: center">{arc(th, 14, 1.8, SEC)}</span>Searching all {TOTAL} branches…</div>'
    if kind == 'error':
        return f'<div role="status" style="display: flex; align-items: center; gap: 12px; min-height: 44px; padding: 0 4px; font-size: {fs}px; color: {SEC}"><span style="width: 20px"></span>Couldn’t load more<span style="opacity: .6">·</span><button style="font-size: {fs}px; font-weight: 600; color: {INK}">Retry</button></div>'
    return f'<div role="status" style="display: flex; align-items: center; justify-content: center; min-height: 44px; font-size: 12px; color: {MUT}">All {TOTAL} branches</div>'


def search_field(plat, q=None):
    ios = plat == 'ios'
    txt = (f'<span style="flex: 1; color: {INK}">{q}</span><span aria-label="Clear" style="width: 18px; height: 18px; border-radius: 9px; background: {rgba(INK, 0.3)}; display: flex; align-items: center; justify-content: center; color: {t["canvas"]}">{ic("close", 11, t["canvas"], 3)}</span>'
           if q else f'<span style="flex: 1; color: {MUT}">Search {TOTAL} branches</span>')
    st = (f'height: 40px; border-radius: 20px; padding: 0 12px; {glass_in(th)}' if ios else 'height: 52px; border-radius: 26px; padding: 0 16px; background: #2B2C2F;')
    return f'<div role="search" style="display: flex; align-items: center; gap: 8px; flex: none; font-size: 16px; box-sizing: border-box; {st}">{ic("search", 17, SEC)}{txt}</div>'


def repo_head():
    return f'<div style="display: flex; align-items: center; gap: 8px; padding: 2px 4px 0; font-size: 13px; font-weight: 600; color: {SEC}; flex: none">{ic("folder", 15, SEC)}ledger-svc</div>'


def worktree_row(plat, on=False):
    sw = ios_switch(on, 'wt-lab') if plat == 'ios' else m3_switch(th, on, 'wt-lab')
    return (f'<div style="flex: none; display: flex; align-items: center; gap: 12px; padding: 12px 4px 0; border-top: 1px solid {HAIR}">'
            f'<span style="width: 20px; display: flex; justify-content: center">{ic("split", 17, SEC)}</span>'
            f'<span style="flex: 1; display: flex; flex-direction: column"><span id="wt-lab" style="font-size: 15px">New worktree</span>'
            f'<span style="font-size: 12px; color: {SEC}">Keeps your checkout untouched</span></span>{sw}</div>')


def sheet(plat, rows_html, q=None, top=None, scrolled=False):
    ios = plat == 'ios'
    lst = (f'<div role="listbox" aria-label="Branches" style="flex: 1; min-height: 0; overflow: hidden; position: relative; display: flex; flex-direction: column; '
           f'{"justify-content: flex-end;" if scrolled else ""}">{rows_html}</div>')
    inner = search_field(plat, q) + ('' if scrolled else repo_head()) + lst + worktree_row(plat)
    if ios:
        return SB.ios_sheet_shell(top or 330, inner, 'Choose a branch')
    return SB.and_sheet_shell(top or 330, inner, 'Choose a branch')


def behind(plat, chip=None):
    """The real home board behind the sheet; chip= shows the branch chip after a choice."""
    name = 'v2-ios-home' if plat == 'ios' else 'v2-and-home'
    src = open(os.path.join(OUT, name + '.dc.html')).read()
    body = src[src.index('</helmet>') + len('</helmet>'):src.rindex('</x-dc>')].strip()
    if chip:
        a = body.index('aria-label="Branch')
        b = body.index('</a>', a) if body.find('</a>', a) != -1 and body.find('</a>', a) < body.find('</button>', a) else body.index('</button>', a)
        seg = body[a:b].replace('>main<', f'>{chip}<', 1)
        body = body[:a] + seg + body[b:]
    return body


def keyboard():
    keys = ''.join(f'<span style="flex: 1; height: 42px; border-radius: 6px; background: rgba(255,255,255,0.22)"></span>' for _ in range(10))
    rowk = f'<div style="display: flex; gap: 6px">{keys}</div>'
    return (f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 300px; z-index: 6; background: #2B2C30; padding: 10px 4px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">'
            f'{rowk}{rowk}{rowk}<div style="display: flex; gap: 6px"><span style="flex: 1; height: 42px; border-radius: 6px; background: rgba(255,255,255,0.22)"></span></div></div>')


def picker(plat):
    rows = ''.join(row(plat, *r) for r in PAGE1[:9])
    return behind(plat) + SB.scrim(0.4) + sheet(plat, rows)


def scrolled(plat, end=False, error=False):
    if end:
        rows = ''.join(row(plat, *r) for r in LAST) + status_row(plat, 'end')
    else:
        rows = ''.join(row(plat, *r) for r in TAIL1) + status_row(plat, 'error' if error else 'loading')
    return behind(plat) + SB.scrim(0.4) + sheet(plat, rows, top=72, scrolled=True)


def search(plat):
    rows = ''.join(row(plat, *r, q='tenant') for r in SEARCH) + status_row(plat, 'searching')
    sh = sheet(plat, rows, q='tenant', top=72)
    if plat == 'ios':
        # with the keyboard up the sheet's list ends above it; the New worktree row hides under the keyboard
        sh = sh.replace('bottom: 8px; top: 72px', 'bottom: 300px; top: 72px')
    else:
        sh = sh.replace('bottom: 0; top: 72px', 'bottom: 300px; top: 72px')
    return behind(plat) + SB.scrim(0.4) + sh + keyboard()


for plat, pref, W_, H_ in (('ios', 'v2-ios', 390, 844), ('and', 'v2-and', 412, 915)):
    fam = {} if plat == 'ios' else dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
    lab = '' if plat == 'ios' else 'Android '
    page(f'{pref}-branch-picker', f'PocketIon v2 · {lab}Branch picker', picker(plat), W_, H_, th, **fam)
    page(f'{pref}-branch-more', f'PocketIon v2 · {lab}Branch picker · next page', scrolled(plat), W_, H_, th, **fam)
    page(f'{pref}-branch-search', f'PocketIon v2 · {lab}Branch picker · search', search(plat), W_, H_, th, **fam)


# ---------------------------------------------------------------- spec board
W, H, S = 390, 844, 0.6


def mini(n, title, see, body):
    w, h = round(W * S), round(H * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 86px"><span style="font-size: 13px; font-weight: 700">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: 1px solid {t["hair2"]}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 24px; align-self: center; margin-top: 60px; color: {MUT}">'
         f'<svg width="24" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
steps = [('①', 'Tap the branch chip', 'On Home, above the composer: “main ⌄”.', behind('ios')),
         ('②', 'Page 1, at once', 'A sheet: search, the repo, current ✓ and default first, then newest commits first with their age.', picker('ios')),
         ('③', 'Scroll = next page', 'Ten rows before the end the next 50 load inline: “Loading more…”. No button, no page numbers.', scrolled('ios')),
         ('④', 'The end', '“All 214 branches”. A failed page says “Couldn’t load more · Retry” in the same row.', scrolled('ios', end=True)),
         ('⑤', 'Search', 'Filters what is loaded at once, then searches all 214 on the host, paged the same way.', search('ios')),
         ('⑥', 'Tap = done', 'The sheet closes; the chip shows the branch. Swipe down = cancel.', behind('ios', chip='feat/tenant-quota-limits'))]
row_html = ARROW.join(mini(*s) for s in steps)

rules = [('Order', 'Current ✓ and the repo’s default branch first, then every other branch by last commit, newest first, with its age. Desktop sorts A→Z, but with paging page 1 must hold the branches you are likely to want.'),
         ('Paging', '50 per page from the host (cursor). The next page starts loading ten rows before the end, inside the list. End: “All 214 branches”. A failed page keeps the loaded rows and offers Retry in the last row.'),
         ('Opening', 'Cached page 1 shows at once and refreshes quietly; with nothing cached, six skeleton rows. The sheet opens at half height and grows when you scroll or search.'),
         ('Search', 'Placeholder “Search 214 branches”. Filters loaded rows instantly, then asks the host (250 ms after the last key) with the same paging. Match in ink, the rest grey. None: “No branch matches “x””.'),
         ('Names', 'Never cut: up to two lines. The prefix (feat/, fix/) grey, the name ink.'),
         ('In another worktree', 'Grey with “In another worktree · &lt;path&gt;”: git can’t check out one branch twice. With New worktree on, it can be the base of the new worktree.'),
         ('New worktree', 'A switch pinned at the bottom: “Keeps your checkout untouched”. On: the chosen branch is the base of a new worktree; the chip reads “feat/x · new worktree”. If the checkout has uncommitted changes it turns on by itself and says so.'),
         ('Scope', 'New conversations (Home composer). In a running chat the branch is fixed; the subtitle opens “Where this runs”.')]
compare = [('Same as desktop', 'Search on top, the repo name, current ✓, a branch checked out elsewhere greyed with its path, “New worktree · Keeps your checkout untouched” at the bottom.'),
           ('Different on the phone', 'A sheet, not a popover; newest first with age; paging inline; a switch instead of an action row, so it combines with any branch; names wrap instead of being cut.')]
lst = lambda xs: ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 160px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in xs)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Branch picker</h1>
  <span style="font-size: 15px; color: {SEC}">The desktop picker on a phone: search, the branches newest first, paging that you never see as pages.</span></div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row_html}</div>
  <div style="display: flex; gap: 48px">
    <div style="flex: 1.3; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst(rules)}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Compared with desktop</div>{lst(compare)}</div>
  </div>
</div>'''
page('v2-ds-branch', 'PocketIon v3 · Branch picker', body, 1720, 1300, th, bg='#0B0C0E')
print('branch ok')
