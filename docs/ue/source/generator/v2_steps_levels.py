"""Steps open in levels, like Antigravity desktop: segment → task → step → detail (→ full screen).
Background tasks (e.g. watching CI) are not spinner rows in the steps: one line "2 tasks running ›" at the end
of the turn opens them. Run after v2_screens_b (it reuses the Tasks sheet and task output boards from OUT)."""
import io, contextlib, os
from v2common import *
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_screens_b as SB
import v2_process as PR

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
COt = tone(th, 'coral', True)
OUT = os.environ.get('OUT', '.')
PLAN = [('done', 'Rebase on the latest main'), ('done', 'Fix the race in the token bucket'), ('done', 'Table-driven tests with -race'),
        ('done', 'Load test at 2000 rps'), ('done', 'Update the API docs'), ('done', 'Push the branch'), ('run', 'Open the PR and watch CI')]
CMD = 'gh pr create --base main --head feat/rate-limiter --title "Per-tenant rate limiter" --body-file pr_body.md'
OUT_LINES = ['Creating pull request for feat/rate-limiter into main in ledger-svc', 'pull request create failed: GraphQL: No commits between main and feat/rate-limiter (createPullRequest)']


def with_plat(plat, fn):
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    try:
        return fn()
    finally:
        PR.PLAT = 'ios'


def tasks_line(plat, n=2):
    """End of the turn: the background tasks, one quiet line. Tap: the Tasks sheet (one task: its output)."""
    fs = 13 if plat == 'ios' else 14
    return (f'<a href="v2-{plat}-activity.dc.html" style="display: flex; align-items: center; gap: 8px; min-height: 28px; text-decoration: none; color: {SEC}; font-size: {fs}px; font-weight: 500; flex: none">'
            f'<span style="width: 16px; display: flex; justify-content: center">{arc(th, 12, 1.8, SEC)}</span>{n} tasks running{PR.chev(th, "r")}</a>')


def chat(plat, items, idle=True):
    if plat == 'ios':
        comp = SB.ios_composer('', '') if False else ''
        return mist(th, 150) + I.nav_chat(th, 'Ship rate limiter') + SB.stream(items, 'ios', bottom=96) + (_idle_ios() if idle else I.composer_running(th))
    return SB.head('and', None) + SB.stream(items, 'and', bottom=100) + A.input_bar('Reply…', running=False)


def _idle_ios():
    return (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {MUT}">Reply…</span>'
            f'<span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic("mic", 21)}</span></div>')


P = lambda x, plat: SB.P(x, plat)
r_ = lambda txt, ch='r', fail='': PR.row(th, txt, PR.chev(th, ch), fail)


def folded(plat):
    def f():
        return [SB.bub('Ship the rate limiter: rebase on main, verify, open the PR.', plat),
                PR.summary(th, 'done', 'Worked for 41m', open_=False),
                P('Rebased onto the latest main; the race tests and the load test pass.', plat),
                PR.summary(th, 'done', 'Worked for 1h 24m', meta='6/7', open_=False),
                P('Opened PR #42 against main. Watching the Go, iOS and Android CI runs until every check passes.', plat),
                r_('Watched the Go CI run'),
                P('Go checks passed. Still waiting for iOS and Android.', plat),
                tasks_line(plat)]
    return chat(plat, with_plat(plat, f))


def seg_open(plat):
    def f():
        return [P('Rebased onto the latest main; the race tests and the load test pass.', plat),
                PR.summary(th, 'done', 'Worked for 1h 24m', meta='6/7', open_=True),
                PR.plan(th, PLAN),
                PR.steps(th, r_('Pushed feat/rate-limiter to origin'), r_('Ran 4 commands, edited 1 file')),
                P('Opened PR #42 against main. Watching the Go, iOS and Android CI runs until every check passes.', plat),
                tasks_line(plat)]
    return chat(plat, with_plat(plat, f))


def task_open(plat, detail=False):
    def f():
        l3 = [r_('Created pr_body.md')]
        l3.append(PR.cmd_open(th, 'Opened PR #42 on GitHub', CMD, OUT_LINES, code=1) if detail else r_('Opened PR #42 on GitHub', fail=PR.failed(th, 1)))
        l3 += [r_('Opened PR #42 on GitHub'), r_('Checked that PR #42 can merge')]
        return [PR.summary(th, 'done', 'Worked for 1h 24m', meta='6/7', open_=True),
                PR.steps(th, r_('Pushed feat/rate-limiter to origin'),
                         PR.row(th, 'Ran 4 commands, edited 1 file', PR.chev(th, 'd')),
                         PR.steps(th, *l3)),
                P('Opened PR #42 against main. Watching the Go, iOS and Android CI runs until every check passes.', plat),
                tasks_line(plat)]
    return chat(plat, with_plat(plat, f))


def today(plat='ios'):
    """✕ what the app shows: a flat list, raw commands and paths as rows, background tasks as spinner rows
    whose spinner sits under the text (synthetic copy)."""
    mono = lambda x: f'<span style="{MONO}; font-size: 12.5px">{x}</span>'
    raw = lambda txt, ch='d': (f'<div style="display: flex; align-items: flex-start; gap: 8px; padding: 4px 0 4px 16px"><span style="flex: 1; min-width: 0; font-size: 13px; line-height: 1.45; color: {SEC}; '
                               f'display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden">{txt}</span>{PR.chev(th, ch)}</div>')
    spin = lambda txt: (f'<div style="display: flex; align-items: flex-start; gap: 8px; padding: 4px 0 4px 16px"><span style="margin-top: 16px">{arc(th, 13, 1.8, MUT)}</span>'
                        f'<span style="flex: 1; font-size: 13px; color: {SEC}">{txt}</span>{PR.chev(th, "d")}</div>')
    items = [PR.summary(th, 'done', 'Worked for 1m 25s · Plan 2/7', fail='1 failed', open_=True),
             raw('Edited ' + mono('~/.agent/brain/3f2a91c0-7d1e-4b8a-a2f0-9c1d5e6b7a80/scratch/pr_body.md'), 'r'),
             raw('Ran ' + mono('gh pr create --base main --head feat/rate-limiter --title "Per-tenant rate limiter"')),
             raw('Ran ' + mono('gh pr create --base main --head feat/rate-limiter --title "Per-tenant rate limiter"')),
             raw('Ran ' + mono('gh pr view 42 --json mergeable,mergeStateStatus,statusCheckRollup')),
             spin('Ran Watch iOS PR CI run'), spin('Ran Watch Android PR CI run'), spin('Ran Watch Go PR CI run')]
    return chat('ios', items)


for plat, W_, H_ in (('ios', 390, 844), ('and', 412, 915)):
    fam = {} if plat == 'ios' else dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
    lab = '' if plat == 'ios' else 'Android '
    page(f'v2-{plat}-steps-nested', f'PocketIon v2 · {lab}Steps · levels (segment → task → step)', task_open(plat), W_, H_, th, **fam)
    page(f'v2-{plat}-steps-bg', f'PocketIon v2 · {lab}Steps · background tasks line', folded(plat), W_, H_, th, **fam)


# ---------------------------------------------------------------- spec board
W, H, S = 390, 844, 0.6


def board_body(name):
    src = open(os.path.join(OUT, name + '.dc.html')).read()
    return src[src.index('</helmet>') + len('</helmet>'):src.rindex('</x-dc>')].strip()


def mini(n, title, see, body, bad=False):
    w, h = round(W * S), round(H * S)
    col = COt if bad else INK
    border = f'2px solid {rgba(tone(th, "coral"), 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 86px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {SEC}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 30px; overflow: hidden; border: {border}; position: relative; background: {t["canvas"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({S}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px; color: {INK}">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 24px; align-self: center; margin-top: 60px; color: {MUT}">'
         f'<svg width="24" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
row1 = (mini('✕', 'Today', 'One flat list: raw commands and paths as rows, the same command twice, background tasks as “Ran Watch…” rows with the spinner under the text.', today(), True)
        + '<div style="width: 24px; flex: none"></div>'
        + ARROW.join([mini('①', 'Folded', 'Each run of work between two messages is one line: “Worked for 1h 24m · 6/7 ›”. A task alone is shown as itself: “Watched the Go CI run ›”.', folded('ios')),
                      mini('②', 'Segment open', 'Its plan, then its tasks in the agent’s words: “Pushed feat/rate-limiter to origin”, “Ran 4 commands, edited 1 file”.', seg_open('ios')),
                      mini('③', 'Task open', 'Its steps, one sentence each, 16 pt further in. A failed one says “· Exited with code 1”.', task_open('ios')),
                      mini('④', 'Step open', 'The whole command, wrapped, the last lines of output, Copy · Full screen. That is the deepest level.', task_open('ios', True))]))
row2 = ARROW.join([mini('⑤', '“2 tasks running ›”', 'Background tasks (watching CI) are one quiet line at the end of the turn, not spinner rows in the steps.', folded('ios')),
                   mini('⑥', 'Tasks', 'Running first — what it is doing and for how long — then finished ones with their result. Swipe left: Stop.', board_body('v2-ios-activity')),
                   mini('⑦', 'Task output', 'Full screen: the command (Copy), the live output with line numbers, following the end. Stop when the host allows.', board_body('v2-ios-bg-task-output'))])
rules = [('Levels', 'Segment → task → step → detail (→ full screen). One tap per level, each opens in place, 16 pt further in (32 pt at most). What you open stays open.'),
         ('Segment', 'The work between two agent messages: “Worked for 1h 24m · 6/7 ›”, failures “· 1 failed” in coral. Open: its plan, then its tasks.'),
         ('Task', 'Antigravity’s task boundary, in the agent’s words (“Pushed feat/rate-limiter to origin”). Steps outside a task: what they were, “Ran 4 commands, edited 1 file”.'),
         ('Skip empty levels', 'A segment with one task shows that task’s steps; a task with one step is that step. Never a level that only repeats its child.'),
         ('Running', 'The running segment and its running task are open; the running step is the live line (spinner + “Opening the PR…” + its clock). When done they fold.'),
         ('Background tasks', 'Not rows. “2 tasks running ›” at the end of the turn → Tasks → output. Done: a step row in the past tense, “Watched the iOS CI run ›”.'),
         ('Words', 'Running “-ing…”, done past tense, never “Ran Watch…”. A command is the agent’s summary, or “Ran” + the short command in mono — never “Ran command” (see Steps of a long turn). Full commands and paths live in the detail; the agent’s scratch files are “a scratch note”.'),
         ('Alignment', 'A spinner or ✓ sits in a 16 pt slot centred on the first line of text — never under it.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Steps, level by level</h1>
  <span style="font-size: 15px; color: {SEC}">Like Antigravity desktop: segment → task → step → detail, each one tap, each in place. Background tasks live behind one line.</span></div>
  <div style="display: flex; gap: 10px; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 48px; align-items: flex-start"><div style="display: flex; gap: 10px">{row2}</div>
    <div style="flex: 1; min-width: 0; padding-top: 70px"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div></div>
</div>'''
page('v2-ds-steps-levels', 'PocketIon v3 · Steps, level by level', body, 1720, 1440, th, bg='#0B0C0E')
print('steps levels ok')
