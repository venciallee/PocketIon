"""“2 tasks running ›”: background tasks are one quiet line at the end of the turn, not rows on the rail."""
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


for plat, W_, H_ in (('ios', 390, 844), ('and', 412, 915)):
    fam = {} if plat == 'ios' else dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
    lab = '' if plat == 'ios' else 'Android '
    page(f'v2-{plat}-steps-bg', f'PocketIon v2 · {lab}Steps · background tasks line', folded(plat), W_, H_, th, **fam)
