"""How the branch picker behaves, step by step. The boards themselves are in v2_popups.py: it is a list like the others.
Run after v2_ios (it reuses the home board from OUT)."""
import io, contextlib, os, re
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_popups as U

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
OUT = os.environ.get('OUT', '.')


def behind(plat, chip=None):
    """The real home board; chip= shows the branch chip after a choice."""
    name = 'v2-ios-home' if plat == 'ios' else 'v2-and-home'
    src = open(os.path.join(OUT, name + '.dc.html')).read()
    body = src[src.index('</helmet>') + len('</helmet>'):src.rindex('</x-dc>')].strip()
    if chip:
        a = body.index('aria-label="Branch')
        b = body.index('</a>', a) if body.find('</a>', a) != -1 and body.find('</a>', a) < body.find('</button>', a) else body.index('</button>', a)
        seg = body[a:b].replace('>main<', f'>{chip}<', 1)
        body = body[:a] + seg + body[b:]
    return body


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
steps = [('①', 'Tap the branch', 'On Home, above the composer: “main ⌄”.', behind('ios')),
         ('②', 'The first page, at once', 'Half open. The current one with ✓ first, then the newest commit first, with its time.', U.branch(th)),
         ('③', 'Scroll: the next page', 'The sheet is full. Ten rows before the end the next 50 are fetched. A ring is the last row.', U.branch(th, state='more')),
         ('④', 'It didn’t come', 'What is there stays. “Couldn’t load more”, with Retry, is the last row. At the end: “All 214 branches”.', U.branch(th, state='stuck')),
         ('⑤', 'Search', 'What is loaded is filtered at once, then all 214 on the computer, in pages like the rest.', U.branch(th, state='search')),
         ('⑥', 'Tap: done', 'The sheet closes, the chip shows the branch. A swipe down changes nothing.', behind('ios', chip='feat/tenant-quota-limits'))]
row_html = ARROW.join(mini(*s) for s in steps)

rules = [('Order', 'The current one with ✓ and the default branch, then all others by their last commit, the newest first. The computer sorts A to Z; with pages the first one has to hold the branches you are likely to want.'),
         ('Pages', '50 at a time. The next one starts ten rows before the end, inside the list. The end says “All 214 branches”. If a page fails, the rows stay and Retry is the last row.'),
         ('Opening', 'The stored first page shows at once and is refreshed quietly. Nothing stored: grey bars where the names will be. Nothing came: “Couldn’t load branches”, Retry, and New worktree still works. Half open at first, full when you scroll or search. When it is full, Close joins the field.'),
         ('Search', '“Search 214 branches”. Filters the loaded rows at once, then asks the computer, 250 ms after the last key. What you typed is ink, the rest is grey. Nothing: “No matches for “x””.'),
         ('Names', 'Never cut: up to two lines. The prefix (feat/, fix/) grey, the name ink. No glyph in front: it would be the same on every row.'),
         ('In another worktree', 'Grey, with “In another worktree” and its path: git can’t check out one branch twice. With New worktree on, a new one can start from it.'),
         ('New worktree', 'A switch, pinned at the bottom: “Keeps your checkout untouched”. On: the chosen branch is what the new worktree starts from, and the chip says “feat/x · new worktree”. With changes that aren’t committed it turns on by itself and says so.'),
         ('Where', 'New conversations only. In a running one the branch is fixed, and “Where it runs” shows it.')]
compare = [('As on the computer', 'Search on top, the project’s name, ✓ on the current one, a branch that is checked out elsewhere in grey with its path, “New worktree” at the bottom.'),
           ('Different on the phone', 'A sheet. The newest first, with its time. Pages you don’t notice. A switch instead of one more row, so it goes with any branch. Names wrap.')]
lst = lambda xs: ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 160px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in xs)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Branch picker</h1>
  <span style="font-size: 15px; color: {SEC}">Search, the branches with the newest first, and pages you never notice.</span></div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row_html}</div>
  <div style="display: flex; gap: 48px">
    <div style="flex: 1.3; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst(rules)}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Compared with the computer</div>{lst(compare)}</div>
  </div>
</div>'''
page('v2-ds-branch', 'PocketIon v5 · Branch picker', body, 1720, 1300, th, bg='#0B0C0E')
print('branch ok')
