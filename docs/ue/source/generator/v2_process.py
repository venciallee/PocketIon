"""Process layer: what the agent did (worked-for summary, step rows, a live step, command output).

It reads one level quieter than the conversation, so a long turn never looks like another message:
                 iOS (pt, text style)            Android (sp, M3 role)
  message body   15 / 400 body #D4D6DA           16 bodyLarge            <- the answer
  process title  13 / 500 sec  (.footnote)       14 / 500 titleSmall     <- "Worked for 2h 3m"
  step row       13 / 400, object 500 (.footnote) 14 bodyMedium           <- "Read  output.txt"
  meta           12 / 400 muted (.caption1)      12 bodySmall
  command, path  12 mono sec                     12 mono
  output         11 mono muted (.caption2)       11 mono, in a code well (the only filled surface)
No ink (#F4F5F6), no weight above 500, no card fill or border. Colour only on the status token
(exit code, failed count, failed glyph). `k` scales every size for the small spec phones (0.86)."""
from v2common import *


def _c(th):
    t = T[th]
    return t, t['sec'], t['muted'], t['hair']


SZ = {'ios': dict(title=13, row=13, meta=12, mono=12, out=11, rowh=28, head=30),
      'and': dict(title=14, row=14, meta=12, mono=12, out=11, rowh=32, head=36)}
PLAT = 'ios'   # callers set PR.PLAT = 'and' before building Android rows


def z(key):
    return SZ[PLAT][key]


def px(v, k):
    return f'{round(v * k, 2)}px'


def chev(th, kind, k=1.0):
    t, SEC, MUT, _ = _c(th)
    return ic({'r': 'chev_r', 'd': 'chev_d', 'u': 'chev_u', 'x': 'ext'}[kind], round(12 * k), MUT, 2.4)


def exit_tag(th, code=0, k=1.0):
    col = tone(th, 'emerald', True) if code == 0 else tone(th, 'coral', True)
    return f'<span style="{MONO}; font-size: {px(z("meta") - 1, k)}; font-weight: 500; color: {col}; white-space: nowrap">exit {code}</span>'


def lead(th, inner, k=1.0):
    return f'<span style="width: {px(16, k)}; display: flex; justify-content: center; flex: none">{inner}</span>'


def summary(th, kind, title, meta='', failed='', open_=None, k=1.0, href=None):
    """One line. kind: done / failed / stopped. open_: None = no chevron, False = ›, True = ⌄."""
    t, SEC, MUT, _ = _c(th)
    co = tone(th, 'coral', True)
    g = {'done': ic('check', round(13 * k), SEC, 2.6),
         'failed': fi('warn', round(13 * k), tone(th, 'coral')),
         'stopped': f'<span style="width: {px(9, k)}; height: {px(9, k)}; border-radius: 2px; background: {SEC}"></span>'}[kind]
    m = f'<span style="font-weight: 400; color: {MUT}"> · {meta}</span>' if meta else ''
    f = f'<span style="font-weight: 400; color: {co}"> · {failed}</span>' if failed else ''
    ch = '' if open_ is None else chev(th, 'd' if open_ else 'r', k)
    tag = 'a' if href else 'div'
    hr = f' href="{href}"' if href else ''
    return (f'<{tag}{hr} role="button" aria-expanded="{"true" if open_ else "false"}" style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(z('head'), k)}; text-decoration: none; color: {SEC}; flex: none">'
            f'{lead(th, g, k)}<span style="min-width: 0; font-size: {px(z('title'), k)}; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}{m}{f}</span>{ch}</{tag}>')


def row(th, glyph, verb, obj='', meta='', trail='', mono=False, k=1.0):
    """One step = one line: glyph · verb · object · meta … trailing status/chevron."""
    t, SEC, MUT, _ = _c(th)
    o = ''
    if obj:
        o = (f'<span style="{MONO}; font-size: {px(z('mono'), k)}; color: {SEC}">{obj}</span>' if mono
             else f'<span style="font-weight: 500; color: {SEC}">{obj}</span>')
    v = f'<span style="color: {SEC}">{verb}</span>' if verb else ''
    sep = ' ' if verb and obj else ''
    mt = f'<span style="font-size: {px(z('meta'), k)}; color: {MUT}; flex: none; white-space: nowrap">{meta}</span>' if meta else ''
    return (f'<div style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(z('rowh'), k)}">'
            f'{lead(th, glyph, k)}<span style="flex: 1; min-width: 0; font-size: {px(z('row'), k)}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{v}{sep}{o}</span>'
            f'{mt}<span style="display: flex; align-items: center; gap: {px(6, k)}; flex: none">{trail}</span></div>')


def steps(th, *rows, k=1.0):
    """Opened steps hang under the summary on a 1 px rail aligned with the summary glyph; no card."""
    t, SEC, MUT, HAIR = _c(th)
    return (f'<div role="list" style="margin-left: {px(7.5, k)}; padding-left: {px(11.5, k)}; border-left: 1px solid {HAIR}; display: flex; flex-direction: column; flex: none">'
            + ''.join(rows) + '</div>')


def cmd_open(th, cmd, lines, above, meta, code=0, k=1.0):
    """A command opened in place: title row is the toggle; whole command; last lines in a code well; Copy · Full screen."""
    t, SEC, MUT, HAIR = _c(th)
    head = row(th, fi('terminal', round(13 * k), SEC), 'Ran a command', '', '', exit_tag(th, code, k) + chev(th, 'u', k), k=k)
    c = f'<div style="padding: 0 0 0 {px(24, k)}; {MONO}; font-size: {px(z('mono'), k)}; line-height: 1.5; color: {SEC}; overflow-wrap: anywhere; display: -webkit-box; -webkit-line-clamp: 3; -webkit-box-orient: vertical; overflow: hidden">{cmd}</div>'
    ls = ''.join(f'<div style="white-space: pre; overflow: hidden; text-overflow: ellipsis">{l}</div>' for l in lines)
    ab = f'<div style="opacity: .8">··· {above}</div>' if above else ''
    well = (f'<div style="margin: {px(6, k)} 0 0 {px(24, k)}; border-radius: {px(10, k)}; background: {t["code"]}; padding: {px(7, k)} {px(10, k)}; {MONO}; font-size: {px(z('out'), k)}; line-height: 1.55; color: {MUT}">'
            f'{ab}{ls}</div>')
    foot = (f'<div style="display: flex; align-items: center; gap: {px(14, k)}; padding: {px(6, k)} 0 {px(2, k)} {px(24, k)}; font-size: {px(z('meta'), k)}; color: {MUT}; white-space: nowrap">'
            f'<span style="flex: 1">{meta}</span><span style="display: flex; align-items: center; gap: 4px; color: {SEC}; font-weight: 500">{ic("copy", round(12 * k), SEC, 2.1)}Copy</span>'
            f'<span style="display: flex; align-items: center; gap: 4px; color: {SEC}; font-weight: 500">{ic("expand", round(12 * k), SEC, 2.1)}Full screen</span></div>')
    return f'<div style="display: flex; flex-direction: column; padding-bottom: {px(4, k)}">{head}{c}{well}{foot}</div>'


def live(th, title, detail='', earlier=0, k=1.0):
    """The one running step at the bottom of a turn: spinner + what it does now; tool · argument in mono below."""
    t, SEC, MUT, _ = _c(th)
    e = ''
    if earlier:
        e = (f'<div style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(26, k)}; color: {MUT}; font-size: {px(z('meta'), k)}">'
             f'{lead(th, ic("history", round(12 * k), MUT, 2), k)}<span>{earlier} earlier steps</span>{chev(th, "r", k)}</div>')
    d = (f'<div style="padding-left: {px(24, k)}; {MONO}; font-size: {px(z('out'), k)}; color: {MUT}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{detail}</div>' if detail else '')
    shimmer = (f'background: linear-gradient(90deg, {SEC} 0%, {SEC} 38%, {t["body"]} 50%, {SEC} 62%, {SEC} 100%); '
               f'-webkit-background-clip: text; background-clip: text; color: transparent')
    return (f'<div style="display: flex; flex-direction: column; flex: none">{e}'
            f'<div style="display: flex; align-items: center; gap: {px(8, k)}; min-height: {px(z('rowh'), k)}">{lead(th, arc(th, round(12 * k), 1.8, SEC), k)}'
            f'<span style="min-width: 0; font-size: {px(z('title'), k)}; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; {shimmer}">{title}</span></div>{d}</div>')
