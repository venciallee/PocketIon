"""Steps: one rail, one line, names not paths.

A step timeline: a thin rail with small dots, one plain sentence per row, the chevron right after
the text, the older steps as the first item on the rail, and a fold line that counts what was done by kind.
Taken from Antigravity: the "Worked for" fold with the reply outside it, commands described in plain language
(2.30.0), status marks for working / waiting / skipped (2.28.0, 2.34.0), parallel subagents as one row (2.35.0), and
outputs gathered in Overview rather than in the step list.
Drawn in PocketIon's monochrome: grey sentence, the object a step brighter, colour only for state.

It replaces the row look of v2-ds-steps-running / -levels / -process-weight; their rules on what folds and when
still apply. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2_plan_marks import MARKS
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A

W, H, AW, AH = 390, 844, 412, 915
SZ = {'ios': dict(fs=15, row=34, gut=22, dot=5, spin=12, meta=12.5, mono=13.5),
      'and': dict(fs=14, row=40, gut=24, dot=6, spin=14, meta=12, mono=12.5)}


# ---------------------------------------------------------------- the rail
def sentence(th, verb, obj='', meta='', mono=False, live=False, fail=False):
    """verb (grey) + object (a step brighter; mono only for a command fallback) + meta (muted)."""
    t = T[th]
    vc = t['body'] if live else t['sec']
    oc = t['ink'] if live else t['body']
    o = ''
    if obj:
        ost = f'{MONO}; font-size: 0.9em;' if mono else ''
        o = f' <span style="color: {oc}; font-weight: 500; {ost}">{obj}</span>'
    m = f'<span style="color: {t["muted"]}; font-weight: 400">{meta}</span>' if meta else ''
    f_ = f'<span style="color: {tone(th, "coral", True)}; font-weight: 500"> · failed</span>' if fail else ''
    return f'<span style="color: {vc}; font-weight: {500 if live else 400}">{verb}</span>{o}{f_}{m}'


def diffm(th, a, d):
    return (f'<span style="{MONO}; font-size: 0.82em; margin-left: 6px"><span style="color: {tone(th, "emerald", True)}">+{a}</span> '
            f'<span style="color: {tone(th, "coral", True)}">−{d}</span></span>')


def mark(th, kind, plat):
    z, t = SZ[plat], T[th]
    if kind == 'live':
        return arc(th, z['spin'], 1.8, t['sec'])
    if kind == 'fold':
        return f'<span style="width: {z["dot"] + 2}px; height: {z["dot"] + 2}px; border-radius: 50%; border: 1.5px solid {t["muted"]}; box-sizing: border-box"></span>'
    if kind == 'skip':
        return f'<span style="width: {z["dot"] + 3}px; height: {z["dot"] + 3}px; border-radius: 50%; border: 1.5px dashed {t["muted"]}; box-sizing: border-box"></span>'
    c = {'fail': tone(th, 'coral'), 'wait': tone(th, 'amber')}.get(kind, rgba(t['muted'], 0.75) if th == 'dark' else rgba(t['muted'], 0.6))
    s = z['dot'] + (1 if kind in ('fail', 'wait') else 0)
    return f'<span style="width: {s}px; height: {s}px; border-radius: 50%; background: {c}"></span>'


def rail(th, items, plat='ios', chev=True):
    """items: (mark, html, opts). opts: {'chev': 'r'|'d'|None, 'detail': html}. The line runs between marks with a
    4pt gap around each, from the first mark to the last."""
    z, t = SZ[plat], T[th]
    line = t['hair2'] if th == 'dark' else 'rgba(12,13,16,0.13)'
    n = len(items)
    out = []
    for i, (mk, html, opts) in enumerate(items):
        ch = opts.get('chev', 'r' if chev else None)
        chev_html = (f'<span style="display: inline-flex; margin-left: 5px; vertical-align: -1px; color: {t["muted"]}">{ic("chev_d" if ch == "d" else "chev_r", 11, t["muted"], 2.4)}</span>' if ch else '')
        c = z['row'] / 2
        top = f'<span style="position: absolute; left: 50%; top: 0; height: {c - 8}px; width: 1px; background: {line}"></span>' if i > 0 else ''
        bot_h = 'bottom: 0' if (i < n - 1) else ''
        detail = opts.get('detail', '')
        bot = f'<span style="position: absolute; left: 50%; top: {c + 8}px; {bot_h}; width: 1px; background: {line}"></span>' if (i < n - 1) else ''
        out.append(
            f'<div style="display: flex; align-items: stretch">'
            f'<span aria-hidden="true" style="position: relative; width: {z["gut"]}px; flex: none">{top}{bot}'
            f'<span style="position: absolute; left: 0; right: 0; top: 0; height: {z["row"]}px; display: flex; align-items: center; justify-content: center">{mark(th, mk, plat)}</span></span>'
            f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column">'
            f'<div style="height: {z["row"]}px; display: flex; align-items: center; min-width: 0; padding-left: 4px">'
            f'<span style="min-width: 0; font-size: {z["fs"]}px; line-height: 1.3; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{html}</span>{chev_html}</div>'
            f'{detail}</div></div>')
    return f'<div role="list" style="display: flex; flex-direction: column">{"".join(out)}</div>'


def fold_line(th, text, open_=False, plat='ios', fail=0):
    """Antigravity's "Worked for" with counts by kind. Chevron right after the text."""
    t = T[th]
    f_ = f'<span style="color: {tone(th, "coral", True)}"> · {fail} failed</span>' if fail else ''
    return (f'<button aria-expanded="{str(open_).lower()}" style="display: flex; align-items: center; gap: 5px; height: {SZ[plat]["row"]}px; font-size: {SZ[plat]["fs"]}px; '
            f'font-weight: 400; color: {t["sec"]}; white-space: nowrap; max-width: 100%"><span style="overflow: hidden; text-overflow: ellipsis">{text}{f_}</span>'
            f'{ic("chev_d" if open_ else "chev_r", 11, t["muted"], 2.4)}</button>')


def clock(th, s):
    return f'<span style="font-variant-numeric: tabular-nums; color: {T[th]["muted"]}; font-weight: 400">  {s}</span>'


def term_detail(th, plat='ios'):
    """The existing inline command detail, under its row: command, last lines, Copy · Full screen."""
    t = T[th]
    return (f'<div style="margin: 0 0 8px 4px; border-radius: 12px; background: {t["code"]}; border: 1px solid {t["hair"]}; padding: 9px 11px; display: flex; flex-direction: column; gap: 6px; {MONO}; font-size: 12px; line-height: 1.5">'
            f'<span style="color: {t["body"]}">$ go test -race ./...</span>'
            f'<span style="color: {t["sec"]}">ok   ledger-svc/internal/ratelimit   1.204s<br>ok   ledger-svc/internal/router      0.388s</span>'
            f'<span style="display: flex; gap: 14px; font-family: Inter, system-ui, sans-serif; font-size: 12.5px; font-weight: 600; color: {t["sec"]}">'
            f'<span style="display: flex; align-items: center; gap: 4px">{ic("copy", 12, t["sec"], 2.2)}Copy</span><span style="display: flex; align-items: center; gap: 4px">{ic("expand", 12, t["sec"], 2.2)}Full screen</span></span></div>')


def running_items(th, plat='ios'):
    S_ = lambda *a, **k: sentence(th, *a, **k)
    return [('fold', S_('76 earlier steps'), {}),
            ('done', S_('Thought for 6s'), {}),
            ('fail', S_('Ran', 'go test ./internal/ratelimit', mono=True, fail=True), {}),
            ('done', S_('Read the test output'), {}),
            ('done', S_('Edited', 'bucket.go') + diffm(th, 8, 2), {}),
            ('done', S_('Ran the race tests'), {}),
            ('done', S_('Explored 4 files · 1 search'), {}),
            ('done', S_('Pushed', 'feat/rate-limiter'), {}),
            ('live', S_('Reading', 'bucket_test.go', live=True) + clock(th, '32:10'), {'chev': None})]


def finished_items(th, plat='ios', open_detail=True):
    S_ = lambda *a, **k: sentence(th, *a, **k)
    det = term_detail(th, plat) if open_detail else ''
    return [('fold', S_('78 earlier steps'), {}),
            ('done', S_('Edited', 'bucket.go') + diffm(th, 8, 2), {}),
            ('done', S_('Ran the race tests'), {'chev': 'd' if open_detail else 'r', 'detail': det}),
            ('done', S_('Opened', 'PR #42') + f'<span style="color: {T[th]["sec"]}"> on GitHub</span>', {}),
            ('done', S_('Watched CI for', 'PR #42') + f'<span style="color: {T[th]["muted"]}"> · passed</span>', {})]


# ---------------------------------------------------------------- iOS chat scaffolding (both themes)
def P(th, txt):
    return f'<p style="margin: 0; font-size: 16px; line-height: 1.45; color: {T[th]["ink"]}">{txt}</p>'


def bubble(th, txt):
    return (f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {T[th]["bubble"]}; padding: 10px 14px; '
            f'font-size: 16px; line-height: 1.4">{txt}</div>')


def ios_page(th, items, running=True):
    comp = I.composer_running(th) if running else (
        f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; z-index: 3">{composer_idle(th, placeholder="Reply…")}</div>')
    return (mist(th, 150) + I.nav_chat(th)
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {104 if running else 136}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 10px; overflow: hidden">{"".join(items)}</div>'
            + comp)


def ios_running(th):
    return ios_page(th, [P(th, 'Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR.'),
                         rail(th, running_items(th))])


def ios_done(th):
    return ios_page(th, [bubble(th, 'Add a token-bucket limiter to POST /transfers.'),
                         fold_line(th, 'Worked for 1h 30m · 6 edits, 12 commands'),
                         P(th, 'All checks on PR #42 passed. Merged it into main and synced the local branch.')], running=False)


def ios_open(th):
    return ios_page(th, [fold_line(th, 'Worked for 1h 30m · 6 edits, 12 commands', open_=True),
                         rail(th, finished_items(th)),
                         P(th, 'All checks on PR #42 passed. Merged it into main and synced the local branch.')], running=False)


def ios_waiting(th):
    """The rail ends on the ask: amber mark, the ask in words; the approval panel (unchanged) follows."""
    S_ = lambda *a, **k: sentence(th, *a, **k)
    items = [('fold', S_('12 earlier steps'), {}),
             ('done', S_('Edited', 'ratelimit.go') + diffm(th, 24, 3), {}),
             ('done', S_('Ran the unit tests'), {}),
             ('skip', f'<span style="color: {T[th]["muted"]}; text-decoration: line-through">Benchmark the old limiter</span>', {'chev': None}),
             ('wait', sentence(th, 'Waiting for you ·', 'Run a command', live=True), {'chev': None})]
    t = T[th]
    panel = (f'<div style="border-radius: 22px; padding: 14px; display: flex; flex-direction: column; gap: 10px; {lg_card(th)}">'
             f'<span style="font-size: 15px; font-weight: 600">Run a command?</span>'
             f'<span style="{MONO}; font-size: 12.5px; color: {t["body"]}; background: {t["code"]}; border-radius: 10px; padding: 8px 10px">vegeta attack -rate=2000/s</span>'
             f'<div style="display: flex; gap: 8px">{cta(th, "Deny", "tonal", h=42, fs=15, extra="flex: 1")}{cta(th, "Allow", "mono", h=42, fs=15, extra="flex: 1.4")}</div></div>')
    return ios_page(th, [P(th, 'Tests pass. Next I’ll load test staging.'), rail(th, items), panel])


# ---------------------------------------------------------------- Before (today, reconstructed with synthetic data)
def ios_before(th='light'):
    t = T[th]
    def row(txt, mono=False, live=False):
        lead = f'<span style="width: 16px; display: flex; justify-content: center; margin-top: 3px">{arc(th, 14, 1.8, t["sec"])}</span>' if live else ''
        return (f'<div style="display: flex; align-items: center; gap: 8px; padding: 4px 0 4px {0 if live else 16}px">{lead}'
                f'<span style="flex: 1; min-width: 0; font-size: 15px; line-height: 1.35; color: {t["sec"]}; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden; overflow-wrap: anywhere">{txt}</span>'
                f'{ic("chev_r", 12, t["muted"], 2.2)}</div>')
    items = [P(th, 'Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR.'),
             f'<div style="display: flex; flex-direction: column">'
             + row('Ran go test ./internal/ratelimit · Exited with code 1')
             + row('Edited internal/ratelimit/bucket.go')
             + row('Ran go test -race ./...')
             + row('Read /tmp/ledger-fix-lock-order/internal/ratelimit/testdata/bucket_refill_test.go', live=True) + '</div>']
    return ios_page(th, items)


# ---------------------------------------------------------------- Android (dark)
def and_page(items):
    t = T['dark']
    hdr = A.chat_bar()
    return hdr + (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 104px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
                  + A.input_bar('Queue for after this turn…', running=True))


def and_running():
    return and_page([f'<p style="margin: 0; font-size: 16px; line-height: 1.45; color: {T["dark"]["ink"]}">Found it: two goroutines refill the same bucket. Fixing the lock order, then I’ll push and open the PR.</p>',
                     rail('dark', running_items('dark', 'and'), 'and')])


AND = dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
page('v2-ios-steps-rail-running-light', 'PocketIon v4 · Steps on a rail · running (light)', ios_running('light'), W, H, 'light')
page('v2-ios-steps-rail-running', 'PocketIon v4 · Steps on a rail · running', ios_running('dark'), W, H, 'dark')
page('v2-ios-steps-rail-done-light', 'PocketIon v4 · Steps · finished, folded (light)', ios_done('light'), W, H, 'light')
page('v2-ios-steps-rail-open-light', 'PocketIon v4 · Steps · finished, open with detail (light)', ios_open('light'), W, H, 'light')
page('v2-ios-steps-rail-waiting-light', 'PocketIon v4 · Steps · waiting for you (light)', ios_waiting('light'), W, H, 'light')
page('v2-and-steps-rail-running', 'PocketIon v4 · Android · Steps on a rail · running', and_running(), AW, AH, 'dark', **AND)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(n, title, see, body, th='dark', S=0.56, w0=W, h0=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15, bad=False):
    t = T[th]
    w, h = round(w0 * S), round(h0 * S)
    col = tone('dark', 'coral', True) if bad else D['ink']
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 92px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 28px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


GAP = '<div style="width: 24px; flex: none"></div>'
row1 = (mini('Before', 'Today', 'Tool verb + raw path, past tense while running, two lines, the file name cut off, chevrons pinned to the edge.', ios_before('light'), 'light', bad=True)
        + GAP + mini('1', 'Running', 'One rail. Older steps are its first item. Each row one line; the live row is a step brighter, with the clock.', ios_running('light'), 'light')
        + GAP + mini('1', 'Running · dark', '', ios_running('dark'))
        + GAP + mini('2', 'Finished, folded', '“Worked for 1h 30m · 6 edits, 12 commands ›”. The reply sits outside the fold.', ios_done('light'), 'light')
        + GAP + mini('3', 'Finished, open', 'The fold opens into the same rail. A command opens its output under its own row.', ios_open('light'), 'light')
        + GAP + mini('4', 'Waiting for you', 'The rail ends on an amber mark and the ask in words; the approval panel follows. Skipped = dashed mark + strikethrough.', ios_waiting('light'), 'light'))

ref_rows = [('Fold line', '“Created 4 files, updated an artifact, and 81 more”', '“Worked for …” section; the reply stays outside it', '“Worked for 1h 30m · 6 edits, 12 commands” — the two biggest kinds, no “and N more”'),
            ('Row', 'One plain sentence per row', '“Describes commands in plain language” (2.30.0)', 'The agent’s summary when it has one; else verb + name. One line, always'),
            ('Structure', 'Small dots on a thin line', 'Status icons for working / background / waiting (2.28.0); skipped = dashed circle (2.34.0)', 'Hairline rail: dot = done, spinner = now, coral = failed, amber = waiting on you, dashed = skipped'),
            ('Tap', 'Chevron right after the text', 'Progress updates collapsed; toggle shows the exact steps', 'Chevron right after the text; tap opens the detail under the row'),
            ('Older steps', '“Show all ›” is the first item', '—', '“76 earlier steps ›” is the first item on the rail'),
            ('Outputs', 'Artifact and file cards', 'Overview panel: Review +/−, artifacts, PRs', 'Keep Conversation Overview (exists). No new cards in the stream'),
            ('Parallel', '—', 'Parallel subagent launches collapse into one row (2.35.0)', 'Same: “Ran 3 subagents ›”')]
th_ = lambda s: f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
td_ = lambda s, b=False: f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600;" if b else "color: " + D["body"] + ";"}">{s}</td>'
ref = (f'<table style="border-collapse: collapse; width: 100%"><tr>{th_("")}{th_("A plain timeline")}{th_("Antigravity")}{th_("PocketIon")}</tr>'
       + ''.join(f'<tr>{td_(a, True)}{td_(b)}{td_(c)}{td_(d, True)}</tr>' for a, b, c, d in ref_rows) + '</table>')

words = [('Read a file', 'Reading bucket.go', 'Read bucket.go'), ('Open a folder', 'Exploring ratelimit/', 'Explored ratelimit/'),
         ('Edit', 'Editing bucket.go', 'Edited bucket.go +8 −2'), ('Command with a summary', 'Running the race tests', 'Ran the race tests'),
         ('Command without one', 'Running <code>go test -race ./...</code>', 'Ran <code>go test -race ./...</code>'), ('Search', 'Searching for “refill”', 'Searched for “refill”'),
         ('An earlier output', 'Reading the test output', 'Read the test output'), ('Web page', 'Reading docs.github.com', 'Read docs.github.com')]
wt = (f'<table style="border-collapse: collapse; width: 100%"><tr>{th_("Step")}{th_("While it runs")}{th_("When done")}</tr>'
      + ''.join(f'<tr>{td_(a, True)}{td_(b)}{td_(c)}</tr>' for a, b, c in words) + '</table>').replace('<code>', f'<code style="{MONO}; font-size: 12px">')

# anatomy: one live row and one done row at 2x with labels
def anatomy():
    """One done row and the live row at 1.6x, with the measurements listed beside them."""
    inner = rail('dark', [('done', sentence('dark', 'Edited', 'bucket.go') + diffm('dark', 8, 2), {}),
                          ('live', sentence('dark', 'Reading', 'bucket_test.go', live=True) + clock('dark', '32:10'), {'chev': None})])
    specs = ['Rail 22pt gutter · 1px line · 4pt gap around each mark', 'Dot 5pt = done · spinner 12pt = now', 'Verb grey 400 · 15pt (Android 14sp) · one line',
             'Object one step brighter, 500', 'Meta muted · diff in mono · chevron 11pt right after the text', 'Row 34pt (Android 40dp)',
             'Live row: body colour 500 + tabular clock']
    li = ''.join(f'<li style="margin: 0 0 4px">{x}</li>' for x in specs)
    return (f'<div style="display: flex; gap: 28px; align-items: flex-start">'
            f'<div style="width: 420px; height: 110px; flex: none"><div style="width: 260px; transform: scale(1.6); transform-origin: 0 0">{inner}</div></div>'
            f'<ul style="margin: 0; padding-left: 16px; font-size: 12.5px; line-height: 1.45; color: {D["body"]}">{li}</ul></div>')


# ---------------------------------------------------------------- the plan's marks
def plan_mark(th, plat, state, live=False):
    """One step of the plan. state: done / now / failed / skipped / todo. live: the turn still runs; once it is over, a
    step that was in progress is one that isn't done."""
    t, s = T[th], 15
    mut, coral, sw = t['muted'], tone(th, 'coral', True), 1.5
    ring_ = lambda c, inner='': (f'<span style="width: {s}px; height: {s}px; border-radius: 50%; border: {sw}px solid {c}; box-sizing: border-box; {"display: flex; align-items: center; justify-content: center; " if inner else ""}flex: none">{inner}</span>')
    line = lambda d, c, n=9: f'<svg width="{n}" height="{n}" viewBox="0 0 24 24" fill="none" stroke="{c}" stroke-width="4" stroke-linecap="round" aria-hidden="true" style="flex: none"><path d="{d}"/></svg>'
    if state == 'done':
        return (
            f'<span style="width: 15px; height: 15px; border-radius: 50%; background: {rgba(t["ink"], .1)}; display: flex; align-items: center; justify-content: center; flex: none">{ic("check", 9, t["sec"], 3.2)}</span>')
    if state == 'now' and live:
        if plat == 'and':
            return arc(th, 15, 1.8, t['ink'])
        d = f'<span style="width: 3.2px; height: 3.2px; border-radius: 50%; background: {t["ink"]}"></span>'
        return f'<span style="width: 15px; height: 15px; display: grid; grid-template-columns: 3.2px 3.2px; gap: 2.6px; place-content: center; flex: none">{d * 4}</span>'
    if state == 'failed':
        if plat == 'and':
            return f'<svg width="{s}" height="{s}" viewBox="2 2 20 20" fill="none" stroke="{coral}" stroke-width="2" stroke-linecap="round" aria-hidden="true" style="flex: none"><circle cx="12" cy="12" r="9"/><path d="M12 8v4.6M12 16h.01"/></svg>'
        return ring_(coral, line('M6 6l12 12M18 6 6 18', coral, 8))
    if state == 'skipped' and plat == 'ios':
        return ring_(mut, line('M5 12h14', mut, 8))
    return ring_(mut)


PLAN = [('done', 'Done', 'Find the race'), ('now', 'In progress', 'Fix it, with a test'), ('failed', 'Failed', 'Run the load test'), ('skipped', 'Skipped', 'Update the docs'), ('todo', 'Waiting', 'Open the PR')]


def plan_list(th, plat, live):
    t, coral = T[th], tone(th, 'coral', True)
    fs = SZ[plat]['fs']
    col = lambda s: coral if s == 'failed' else t['muted'] if s in ('done', 'skipped') else t['ink'] if s == 'now' and live else t['body']
    rows = ''.join(f'<span style="display: flex; align-items: center; gap: 8px; height: 28px; font-size: {fs}px; color: {col(s)}; {"text-decoration: line-through;" if s == "skipped" else ""}">'
                   f'{plan_mark(th, plat, s, live)}{x}</span>' for s, _, x in PLAN)
    fam = 'Inter, system-ui, sans-serif' if plat == 'ios' else 'Roboto, Inter, system-ui, sans-serif'
    return f'<div style="flex: 1; min-width: 0; box-sizing: border-box; padding: 7px 0 7px 3px; font-family: {fam}; display: flex; flex-direction: column">{rows}</div>'


def plan_block():
    names = ''.join(f'<span style="height: 28px; display: flex; align-items: center; font-size: 13px; font-weight: 600">{n}</span>' for _, n, _ in PLAN)
    lab = f'<div style="width: 92px; flex: none; padding-top: 7px; display: flex; flex-direction: column">{names}</div>'
    cap = lambda x: f'<span style="flex: 1; font-size: 12px; font-weight: 600; color: {D["sec"]}">{x}</span>'
    part = lambda title, see, live: (f'<div style="display: flex; flex-direction: column; gap: 8px"><span style="font-size: 13px; line-height: 1.45; color: {D["body"]}"><b style="color: {D["ink"]}">{title}</b> {see}</span>'
                                     f'<div style="display: flex; gap: 20px"><span style="width: 92px; flex: none"></span>{cap("iPhone")}{cap("Android")}</div>'
                                     f'<div style="display: flex; gap: 20px">{lab}{plan_list("dark", "ios", live)}{plan_list("dark", "and", live)}</div></div>')
    return (f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 24px"><div style="font-size: 13px; font-weight: 700; margin-bottom: -14px">Plan marks</div>'
            + part('While the turn runs:', 'first under the live line once that is tapped, no box. The step in progress is the one bright line.', True)
            + part('When the turn is over:', 'the same list in the same place, under “Worked for …”. A step that was still in progress shows as not done.', False) + '</div>')


rules = [('One line', 'Every row is one line (lineLimit 1). Long objects truncate in the middle (bucket_ref…test.go) so the extension stays; the sentence never wraps under the rail.'),
         ('Names, not paths', 'A file is its name; a folder its name + “/”; a page its site. Files outside the workspace (e.g. a /tmp worktree) also show only the name. The full path lives in the detail. StepDisplayPathFormatter today keeps absolute paths outside the workspace and home folder — fix that there.'),
         ('Tense', 'While a step runs: “Reading / Editing / Running / Searching for / Exploring …”. When done: “Read / Edited / Ran / Searched for / Explored …”. Today a running read says “Read …”.'),
         ('Plain language first', 'Use the agent’s summary of a step when it has one (Antigravity 2.30.0). Otherwise verb + name; a command without a summary keeps the short command in mono (≤ 32 chars).'),
         ('Weight', 'Verb grey 400, object one step brighter at 500, meta muted. The live row: body colour 500 + the turn’s clock. Colour only for state: coral failed, amber waiting, green/coral diff counts.'),
         ('Rail', '22pt gutter, 1px line, 4pt gap around each mark. Marks: dot done · spinner now · coral dot failed · amber dot waiting on you · dashed ring skipped · hollow ring = the fold of earlier steps. No per-row icons.'),
         ('Chevron', 'Right after the text, 11pt muted. Points right when it opens something, down when its detail is open in place. Never pinned to the screen edge.'),
         ('Fold line', 'A finished turn folds to one line, “Worked for 1h 30m · 6 edits, 12 commands”: the two biggest kinds (files edited and commands run before files read), regular weight, grey; zh “工作了 1 小时 30 分 · 编辑 6 个文件，运行 12 条命令”. Notes the agent wrote on the way fold with it, failed steps keep their coral mark inside, the reply sits outside: v2-ds-chat-type.'),
         ('Newest in view', 'The newest 8 steps while it runs. Older ones are the rail’s first item, “76 earlier steps ›”, 30 more per tap, without moving what you are reading. Never “Show more” at the bottom.'),
         ('Levels', 'The turn’s line, then its steps, then one step’s detail, then full screen. One tap each, opened in place. A task with several steps is one row in the agent’s words, “Ran 4 commands, edited 1 file ›”; never a level that only repeats its child.'),
         ('Background tasks', 'Not rows on the rail. “2 tasks running ›” at the end of the turn opens Background tasks, and a task there opens its output. Done, it is a step like any other: “Watched the iOS CI run ›”.'),
         ('Not steps', 'Lines the computer adds (“[quota] …”, “[board] …”) are not shown. A read that fails tries again by itself; after 10 s the end of the conversation says it: v2-ds-top-of-list. Process rows are never blue.'),
         ('Not added', 'No output cards in the stream (Overview already gathers changes, artifacts and PRs, like Antigravity’s panel). No icons per row, no per-row timestamps.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">One rail, one line, names not paths</h1>
  <span style="font-size: 15px; color: {D["sec"]}">A plain timeline and Antigravity’s “Worked for” and plain-language progress, drawn in PocketIon’s quiet monochrome.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="flex: 1.25; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">What we take from each</div>{ref}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Words</div>{wt}</div>
  </div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="width: 640px; flex: none"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Anatomy</div>{anatomy()}</div>
    {mini('A', 'Android', 'Same rail, 40dp rows, 14sp.', and_running(), S=0.5, w0=AW, h0=AH, fam='Roboto, Inter, system-ui, sans-serif', fs=16)}
  {MARKS}
  </div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-steps-rail', 'PocketIon v4 · Steps on a rail', body, 1720, 2390, 'dark', bg='#0B0C0E')
print('steps rail ok')
