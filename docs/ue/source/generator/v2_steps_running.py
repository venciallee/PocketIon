"""Steps of a long turn: what the app shows after #579 (✕) and what it should show.
The newest steps stay in view and older ones fold above them ("76 earlier steps ›"); every row says what was
done (no "2 operations ›"); a command without a summary keeps a short command in mono; host notices are not
steps; a read that times out retries by itself. Run after v2_screens_e (reuses its chat scaffolding)."""
import io, contextlib, os
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_screens_e as SE
    import v2_screens_b as SB
    import v2_ios as I
    import v2_android as A
import v2_process as PR

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
COt = tone(th, 'coral', True)
BLt = tone(th, 'blue', True)
OUT = os.environ.get('OUT', '.')


def plat_rows(plat, fn):
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    try:
        return fn()
    finally:
        PR.PLAT = 'ios'


r_ = lambda txt, ch='r', fail='': PR.row(th, txt, PR.chev(th, ch) if ch else '', fail)
cmd = lambda c, fail='': PR.row(th, c, PR.chev(th, 'r'), fail, mono=True)
edit = lambda f, a, d: PR.row(th, f'Edited {f}', PR.diff(th, a, d) + PR.chev(th, 'r'))


def earlier(n, open_=False):
    """Older steps fold above the newest ones. Grey, chevron right after the text, like "Worked for …"."""
    return PR.summary(th, 'done', f'{n} earlier steps', open_=open_)


def latest_rows(with_output=True):
    rows = [cmd('go test ./internal/ratelimit', PR.failed(th, 1)),
            r_('Read the output of <span style="' + MONO + '; font-size: 12px">go test</span>') if with_output else '',
            edit('bucket.go', 8, 2),
            cmd('go test -race ./...'),
            r_('Explored 4 files · 1 search'),
            cmd('git push -u origin HEAD'),
            r_('Opened PR #42 on GitHub')]
    return [x for x in rows if x]


def running(plat):
    """① Running: no header, no step count. The newest 8 steps are in view; older ones fold above them; the live
    line says what it is doing now and the turn's clock."""
    def f():
        rows = [r_('Thought for 6s')] + latest_rows()
        block = f'<div style="display: flex; flex-direction: column; gap: 2px">{earlier(76)}{PR.steps(th, *rows)}</div>'
        return [SB.P('Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR.', plat), block,
                PR.live(th, 'Watching CI for PR #42…', clock='1h 30m')]
    return SE.page_with(plat_rows(plat, f), plat, 'running')


def _top_view(items, plat):
    """The stream scrolled up (top-aligned), for the moment right after earlier steps open."""
    view = (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {96 if plat == "ios" else 100}px; display: flex; flex-direction: column; '
            f'justify-content: flex-start; gap: 12px; overflow: hidden">{"".join(items)}</div>')
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + view + I.composer_running(th)
    return SB.head('and', 'running') + view + A.input_bar('Queue for after this turn…', running=True)


def earlier_open(plat):
    """② Tap "76 earlier steps": the 30 before appear above it, in place. Scrolling up reads them; the header now
    says "46 earlier steps ›"; the newest are still below, where they were."""
    def f():
        older = [r_('Thought for 8s'), cmd('go vet ./...'), r_('Explored 6 files · 2 searches'), edit('limiter.go', 31, 6),
                 cmd('go test ./internal/ratelimit', PR.failed(th, 1)), r_('Thought for 14s'), cmd('go test -run TestRefill ./...'),
                 edit('limiter_test.go', 44, 3), cmd('go test -race ./internal/ratelimit'), r_('Explored 3 files'),
                 edit('bucket.go', 12, 9), cmd('go test ./...'), r_('Thought for 5s'), edit('middleware.go', 6, 1), cmd('go build ./...')]
        block = f'<div style="display: flex; flex-direction: column; gap: 2px">{earlier(46)}{PR.steps(th, *older)}</div>'
        return [SB.P('Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR.', plat), block]
    return _top_view(plat_rows(plat, f), plat)


def finished(plat):
    """② Finished, opened: the same rows; host notices are gone; no error banner (the read retried by itself)."""
    def f():
        rows = [edit('bucket.go', 8, 2), cmd('go test -race ./...'), r_('Explored 4 files · 1 search'), cmd('git push -u origin HEAD'),
                r_('Opened PR #42 on GitHub'), r_('Watched the CI for PR #42 · passed')]
        block = (f'<div style="display: flex; flex-direction: column; gap: 2px">{PR.summary(th, "done", "Worked for 1h 30m", open_=True)}'
                 f'{PR.steps(th, PR.summary(th, "done", "78 earlier steps", open_=False), *rows)}</div>')
        return [block, SB.P('All checks on PR #42 passed. Merged it into main and synced the local branch.', plat)]
    return SE.page_with(plat_rows(plat, f), plat, None)


# ---------------------------------------------------------------- ✕ what main shows (synthetic copy)
def _blue(txt, ch='r'):
    return (f'<div style="display: flex; align-items: center; gap: 6px; min-height: 34px; padding-left: 16px; color: {BLt}; font-size: 14px">'
            f'{txt}{ic("chev_" + ch, 13, BLt, 2.2)}</div>')


def _grey(txt, trail=True, fail=''):
    ch = f'<span style="margin-left: auto">{ic("chev_d", 13, SEC, 2.2)}</span>' if trail else ''
    return (f'<div style="display: flex; align-items: center; min-height: 32px; padding-left: 16px; color: {SEC}; font-size: 14px">'
            f'<span>{txt}{fail}</span>{ch}</div>')


def _notice(txt):
    return (f'<div style="padding: 3px 0 3px 16px; font-size: 13.5px; line-height: 1.4; color: {SEC}; display: -webkit-box; -webkit-line-clamp: 2; '
            f'-webkit-box-orient: vertical; overflow: hidden">{txt}</div>')


def main_running():
    head_ = (f'<div style="display: flex; align-items: center; gap: 8px; min-height: 30px; color: {SEC}; font-size: 14px; font-weight: 500">{arc(th, 13, 1.8, MUT)}'
             f'<span>Running · 84 steps</span><span style="font-weight: 400; color: {MUT}">1h 30m</span><span style="margin-left: auto">{ic("chev_d", 13, SEC, 2.2)}</span></div>')
    items = [head_, _blue('2 operations'), _blue('4 operations'), _grey('Ran command'), _blue('2 operations'), _blue('3 commands'),
             _blue('2 operations'), _grey('Run command', fail=f'<span style="color: {SEC}"> · Exited with code 1</span>'), _grey('Read output.txt · step 390', False),
             _blue('4 commands'), _blue('3 operations'), _blue('3 commands'), _blue('2 commands'),
             f'<div style="padding: 6px 0 0 16px; font-size: 14px; color: {SEC}">Show 54 more</div>']
    return SE.page_with([f'<div style="display: flex; flex-direction: column">{"".join(items)}</div>'], 'ios', 'running')


def main_finished():
    banner = (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 88px; z-index: 4; border-radius: 14px; border: 1px solid {rgba(tone(th, "coral"), 0.45)}; '
              f'background: {rgba(tone(th, "coral"), 0.10)}; padding: 9px 12px; display: flex; align-items: center; gap: 10px; font-size: 12.5px">'
              f'<span style="width: 7px; height: 7px; border-radius: 4px; background: {tone(th, "coral")}; flex: none"></span>'
              f'<span style="flex: 1; color: {COt}; line-height: 1.35">Request timed out over Cloud Relay (504). Tap Retry to try again.</span>'
              f'<span style="color: {BLt}; font-weight: 600">Retry</span><span style="color: {SEC}">Dismiss</span></div>')
    items = [f'<div style="display: flex; align-items: center; gap: 6px; min-height: 30px; color: {SEC}; font-size: 14px; font-weight: 500">Worked for 1h 30m{ic("chev_d", 13, SEC, 2.2)}</div>',
             _blue('2 operations', 'd'),
             _notice('[quota] model is low on quota (8% left, resets at 00:20 UTC) — check settings before starting long tasks.'),
             _notice('[board] the latest message is #12 (you have read up to #11). Read anything you have missed, and wait for messages.'),
             _blue('4 operations'), _grey('Ran command'), _blue('2 operations'), _blue('3 commands'),
             '<div style="height: 52px; flex: none"></div>']
    body = SE.page_with([f'<div style="display: flex; flex-direction: column">{"".join(items)}</div>'], 'ios', None)
    return body + banner


for plat, W_, H_ in (('ios', 390, 844), ('and', 412, 915)):
    fam = {} if plat == 'ios' else dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
    lab = '' if plat == 'ios' else 'Android '
    page(f'v2-{plat}-steps-running', f'PocketIon v2 · {lab}Steps · long turn, running', running(plat), W_, H_, th, **fam)
    page(f'v2-{plat}-steps-earlier', f'PocketIon v2 · {lab}Steps · earlier steps opened', earlier_open(plat), W_, H_, th, **fam)
    page(f'v2-{plat}-steps-finished', f'PocketIon v2 · {lab}Steps · long turn, finished', finished(plat), W_, H_, th, **fam)


# ---------------------------------------------------------------- spec board
W, H, S = 390, 844, 0.6


def mini(n, title, see, body, bad=False):
    w, h = round(W * S), round(H * S)
    col = COt if bad else INK
    border = f'2px solid {rgba(tone(th, "coral"), 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 104px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: {border}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 24px; align-self: center; margin-top: 80px; color: {MUT}">'
         f'<svg width="24" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
row = (mini('✕', 'On main · running', 'A header with a step count; a column of “2 operations ›” that say nothing; “Ran command”; the newest 54 steps hidden under “Show 54 more” at the bottom.', main_running(), True)
       + '<div style="width: 10px; flex: none"></div>'
       + mini('✕', 'On main · finished', 'Host notices (“[quota] …”, “[board] …”) shown as steps; blue rows louder than the answer; a red banner because one background read timed out.', main_finished(), True)
       + '<div style="width: 34px; flex: none"></div>'
       + ARROW.join([mini('①', 'Running', 'No header. The newest 8 steps are in view, each saying what it did; older ones fold above, “76 earlier steps ›”; the live line is the status.', running('ios')),
                     mini('②', 'Earlier steps opened', 'Tap: the 30 before appear above it, in place, and you scroll up through them. “46 earlier steps ›” stays on top; the newest stay below.', earlier_open('ios')),
                     mini('③', 'Finished', '“Worked for 1h 30m ›” folds it. Opened: the same rows. No notices, no banner — the read that timed out retried by itself.', finished('ios'))]))
rules = [('Newest in view', 'An open turn shows its newest 8 steps. Older ones fold above them: “76 earlier steps ›”; each tap adds the 30 before, in place, without moving what you are reading. Never “Show N more” at the bottom.'),
         ('Rows say what', 'Every row is what was done: “Edited bucket.go +8 −2”, “Opened PR #42 on GitHub”. Only reading folds: “Explored 4 files · 1 search ›”. Commands and edits are always their own row. No “N operations”, no “N commands”.'),
         ('Commands', 'The agent’s summary when it gave one. Otherwise “Ran” + the short command in mono — program, subcommand, plain arguments, paths as the app shows them elsewhere (relative to the workspace, never /Users/…), at most 32 characters then “…”: “Ran go test -race ./...”, “Ran gh pr create”. Never “Ran command”. The whole command is in the detail.'),
         ('Earlier output', 'Reading what a command printed: “Read the output of go test”. Unknown: “Read an earlier command’s output”. Never “output.txt · step 390”.'),
         ('Host notices', 'Lines the host injects — “[quota] …”, “[board] …”, “[message] …” — are not steps. Not shown in the chat.'),
         ('Status', 'Running: no header and no count; the live line says what it does now and the turn’s clock. Finished: “Worked for 1h 30m · 6/7 ›” (failures “· 1 failed” in coral).'),
         ('One look', 'Process rows are grey. A header’s chevron follows its text; a row’s chevron sits at the right edge. Never blue: blue means a link that leaves the chat.'),
         ('Errors', 'A read that fails (loading steps, a 504 over the relay) retries by itself, with backoff. Nothing on screen; after 10 s of failures the live line reads “Reconnecting to MacBook Pro…”. A banner with Retry only for something you did (a send), on that message.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Steps of a long turn</h1>
  <span style="font-size: 15px; color: {SEC}">The newest steps stay in view, each row says what was done, and nothing on screen is noise. Fixes what #579 shows.</span></div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-steps-running', 'PocketIon v3 · Steps of a long turn', body, 1720, 1200, th, bg='#0B0C0E')
print('steps running ok')
