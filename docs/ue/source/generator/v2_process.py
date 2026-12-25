"""Process layer: what the agent did (worked-for summary, step rows, a live step, command output).

Same shape as Antigravity's own step list: each step is one plain grey sentence ("Ran inspect the
earlier-history loader", "Edited ratelimit.go"), no icon, no card, no raw command, no "exit 0".
It reads one level quieter than the conversation:
                 iOS (pt, text style)            Android (sp, M3 role)
  message body   15 / 400 body #D4D6DA           16 bodyLarge            <- the answer
  process title  13 / 500 sec  (.footnote)       14 / 500 titleSmall     <- "Worked for 2h 3m"
  step row       13 / 400 sec  (.footnote)       14 bodyMedium           <- "Ran inspect the loader"
  meta           12 / 400 muted (.caption1)      12 bodySmall
  command        12 mono sec, only once a row is opened, never truncated
  output         11 mono muted (.caption2), in a code well (the only filled surface)
A row wraps to two lines instead of cutting words. Colour only on failure ("Exited with code 1") and
diff counts. Nothing that repeats what is already on screen (如无必要，勿增实体).
`k` scales every size for the small spec phones (0.86)."""
from v2common import *


def _c(th):
    t = T[th]
    return t, t['sec'], t['muted'], t['hair']


SZ = {'ios': dict(title=13, row=13, meta=12, mono=12, out=11, rowh=28, head=30),
      'and': dict(title=14, row=14, meta=12, mono=12, out=11, rowh=32, head=36)}
PLAT = 'ios'   # callers set PR.PLAT = 'and' before building Android rows
INDENT = 16


def z(key):
    return SZ[PLAT][key]


def px(v, k):
    return f'{round(v * k, 2)}px'


def chev(th, kind, k=1.0):
    t, SEC, MUT, _ = _c(th)
    return ic({'r': 'chev_r', 'd': 'chev_d', 'u': 'chev_u', 'x': 'ext'}[kind], round(12 * k), MUT, 2.4)


def failed(th, code=1):
    return f'<span style="color: {tone(th, "coral", True)}"> · Exited with code {code}</span>'


def diff(th, a, d, k=1.0):
    return (f'<span style="{MONO}; font-size: {px(z("out"), k)}; white-space: nowrap"><span style="color: {tone(th, "emerald", True)}">+{a}</span> '
            f'<span style="color: {tone(th, "coral", True)}">−{d}</span></span>')


def summary(th, kind, title, meta='', fail='', open_=None, k=1.0, href=None):
    """One line, no glyph: "Worked for 2h 3m" / "Failed after 1h 49m · 10 failed" / "Stopped after 2m".
    open_: None = no chevron, False = ›, True = ⌄."""
    t, SEC, MUT, _ = _c(th)
    m = f'<span style="font-weight: 400; color: {MUT}"> · {meta}</span>' if meta else ''
    f = f'<span style="font-weight: 400; color: {tone(th, "coral", True)}"> · {fail}</span>' if fail else ''
    ch = '' if open_ is None else chev(th, 'd' if open_ else 'r', k)
    tag = 'a' if href else 'div'
    hr = f' href="{href}"' if href else ''
    return (f'<{tag}{hr} role="button" aria-expanded="{"true" if open_ else "false"}" style="display: flex; align-items: center; gap: {px(6, k)}; min-height: {px(z("head"), k)}; text-decoration: none; color: {SEC}; flex: none">'
            f'<span style="min-width: 0; font-size: {px(z("title"), k)}; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}{m}{f}</span>{ch}</{tag}>')


def row(th, text, trail='', fail='', k=1.0, mono=False):
    """One step = one grey sentence (wraps to two lines, never cut mid-word) … trailing diff / chevron.
    `mono` only for the fallback when the agent gave no summary: "Ran `<command>`"."""
    t, SEC, MUT, _ = _c(th)
    body = text if not mono else f'Ran <span style="{MONO}; font-size: {px(z("mono"), k)}">{text}</span>'
    return (f'<div role="listitem" style="display: flex; align-items: flex-start; gap: {px(8, k)}; min-height: {px(z("rowh"), k)}; padding: {px(4, k)} 0; box-sizing: border-box">'
            f'<span style="flex: 1; min-width: 0; font-size: {px(z("row"), k)}; line-height: 1.4; color: {SEC}; display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden">{body}{fail}</span>'
            f'<span style="display: flex; align-items: center; gap: {px(6, k)}; flex: none; min-height: {px(z("row") * 1.4, k)}">{trail}</span></div>')


def steps(th, *rows, k=1.0):
    """Opened steps sit indented under the summary. No card, no rail, no icons."""
    return (f'<div role="list" style="padding-left: {px(INDENT, k)}; display: flex; flex-direction: column; flex: none">'
            + ''.join(rows) + '</div>')


def cmd_open(th, text, cmd, lines, above='', code=0, k=1.0):
    """A command row opened in place: the same sentence (now ⌄), then the whole command — wrapped, never
    truncated — the last lines of output in a code well, and Copy · Full screen."""
    t, SEC, MUT, HAIR = _c(th)
    head = row(th, text, chev(th, 'u', k), failed(th, code) if code else '', k)
    c = f'<div style="{MONO}; font-size: {px(z("mono"), k)}; line-height: 1.5; color: {SEC}; overflow-wrap: anywhere">{cmd}</div>'
    ls = ''.join(f'<div style="white-space: pre; overflow: hidden; text-overflow: ellipsis">{l}</div>' for l in lines)
    ab = f'<div style="opacity: .8">··· {above}</div>' if above else ''
    well = (f'<div style="margin-top: {px(6, k)}; border-radius: {px(10, k)}; background: {t["code"]}; padding: {px(7, k)} {px(10, k)}; {MONO}; font-size: {px(z("out"), k)}; line-height: 1.55; color: {MUT}">'
            f'{ab}{ls}</div>')
    foot = (f'<div style="display: flex; align-items: center; gap: {px(16, k)}; padding: {px(6, k)} 0 {px(2, k)}; font-size: {px(z("meta"), k)}; white-space: nowrap">'
            f'<span style="display: flex; align-items: center; gap: 4px; color: {SEC}; font-weight: 500">{ic("copy", round(12 * k), SEC, 2.1)}Copy</span>'
            f'<span style="display: flex; align-items: center; gap: 4px; color: {SEC}; font-weight: 500">{ic("expand", round(12 * k), SEC, 2.1)}Full screen</span></div>')
    return f'<div style="display: flex; flex-direction: column; padding-bottom: {px(6, k)}">{head}{c}{well}{foot}</div>'


def live(th, title, earlier=0, k=1.0, clock=None, under=None):
    """The one running step at the bottom of a turn: a spinner, the agent's own summary of what it does now
    ("Running the flaky test 200 times…") and the turn's clock, muted, like Antigravity desktop. There is no
    top status strip, so this line is the only running indicator. The spinner is the only motion.
    under: tapped, the plan is the first thing under it; the arrow points down."""
    t, SEC, MUT, _ = _c(th)
    e = ''
    if earlier:
        e = (f'<div style="display: flex; align-items: center; gap: {px(4, k)}; min-height: {px(26, k)}; color: {MUT}; font-size: {px(z("meta"), k)}">'
             f'<span>{earlier} earlier steps</span>{chev(th, "r", k)}</div>')
    row = (f'<div style="display: flex; flex-direction: column; flex: none">{e}'
            f'<div style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(z("rowh"), k)}">{arc(th, round(12 * k), 1.8, SEC)}'
            f'<span style="min-width: 0; font-size: {px(z("title"), k)}; font-weight: 500; line-height: 1.4; color: {SEC}">{title}'
            + (f'<span style="font-weight: 400; color: {MUT}">  {clock}</span>' if clock else '') + f'</span>{ic("chev_d", 12 if k == 1 else round(12 * k), MUT, 2.4) if under else ""}</div></div>')
    return f'<div style="display: flex; flex-direction: column">{row}{under}</div>' if under else row


def plan(th, items, k=1.0, href=None):
    """The turn's TODO list (Antigravity update_steps). Part of the steps, never a card beside them: no box, one row per item. Done is a
    quiet disc with a check, the current item is in ink with a spinner, what is left is a ring. One per turn, the latest snapshot, first
    under the turn's line once that is opened. No count or bar anywhere else. items: [(state, text)] with state done / run / todo."""
    t, SEC, MUT, HAIR = _c(th)
    d = px(15, k)
    mk = {'done': f'<span style="width: {d}; height: {d}; border-radius: 50%; background: {rgba(t["ink"], 0.10).replace("0.10", "0.1")}; display: flex; align-items: center; justify-content: center">{ic("check", round(9 * k), SEC, 3.2)}</span>',
          'run': arc(th, round(15 * k), 1.8, t['ink']), 'todo': f'<span style="width: {d}; height: {d}; border-radius: 50%; border: 1.5px solid {MUT}; box-sizing: border-box"></span>'}
    col = {'done': MUT, 'run': t['ink'], 'todo': t['body']}
    rows = ''.join(f'<div style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(28, k)}; font-size: {px(z("row"), k)}; color: {col[s]}">'
                   f'<span style="width: {d}; display: flex; justify-content: center; flex: none">{mk[s]}</span><span style="min-width: 0">{txt}</span></div>' for s, txt in items)
    tag = 'a' if href else 'div'
    hr = f' href="{href}"' if href else ''
    return (f'<{tag}{hr} aria-label="Plan" style="display: flex; flex-direction: column; padding: 0 0 {px(6, k)} {px(3, k)}; '
            f'text-decoration: none; color: inherit; flex: none">{rows}</{tag}>')
