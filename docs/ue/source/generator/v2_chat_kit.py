"""One kit for everything a conversation can show, on iPhone and Android.

Type comes from each system: iPhone uses Body 17, Subhead 15, Footnote 13 and Title 2 / Title 3 / Headline (HIG); Android
uses body large 16/24, body medium 14/20, body small 12/16 and headline small / title large / title medium (Material 3).
Body on iPhone is set 26 apart instead of 22: the HIG asks for loose leading in long passages.

Three rules for the look:
1. Text is text. Headings, lists, tables, quotes, callouts, folds, formulas and footnotes have no frame.
2. One plain surface, no border, for what has its own canvas or opens: code, a diagram, a file, a sound. A picture, a
   video and a page are the thing itself with one line under it.
3. Blue is only what you can tap. Code in a sentence is Markdown's grey chip: mono, ink, a light fill, no border. Markers
   are grey, colour otherwise means a state.

A table that doesn't fit: up to three columns become a list, as SwiftUI's Table advises for iPhone: the first is the title,
the others follow under it with their heads, in the order they were written. Heads are all in one place: beside their values,
or, if only one column is left under the name, all in the head row, and then a short second one sits at the name's right.
Four or more stay a table and swipe, all of it together. You can tell because the last column in view is cut and fades, and
the line under it counts the columns. Names are never cut: they wrap. Long text is never a column, or it would make the row
high where you can't see why: it has the whole width, three lines of it, and opens in place."""
from v2common import *
from v2spec import UE
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_steps_rail as SR

Z = {'ios': dict(fs=17, lh=26, bub=24, ws=15, wh=20, cell=22, foot=13, footl=18, cap=12, mono=13, r=16, bar=(20, 6),
                 h=((22, 28, 700), (20, 25, 600), (17, 24, 600)), file=60, head=44),
     'and': dict(fs=16, lh=24, bub=24, ws=14, wh=20, cell=20, foot=12, footl=16, cap=12, mono=14, r=12, bar=(20, 4),
                 h=((24, 32, 500), (22, 28, 500), (16, 24, 600)), file=64, head=48)}
ITEM, PARA = 8, 16                      # list items; paragraphs and everything else in a reply
HEAD_UP, HEAD_DOWN = 28, 8
WORK = (20, 20, 12)                     # above, line, below = 52: the whole row is the button
ITEM_Y, TO_TEXT = UE['size']['table']['item'][1], UE['size']['table']['toText'][1]      # a row with more than one line of its own
LINES = UE['limit']['tableText'][1]     # of a long text before “Read more”
TURN = 32                               # end of a turn -> your next message
SHOW = {'on': False, 'c': 'blue'}       # draws the gaps on the spec


def gap(n, name=''):
    """A gap is an element here, so the spec can show the same numbers the screens use."""
    if not SHOW['on']:
        return f'<div style="height: {n}px; flex: none"></div>'
    c = tone('light', SHOW['c'], True)
    return (f'<div style="height: {n}px; flex: none; position: relative; background: {rgba(c, .12)}">'
            f'<span style="position: absolute; left: calc(100% + 10px); top: 50%; transform: translateY(-50%); font-size: 11.5px; line-height: 14px; color: {c}; white-space: nowrap"><b style="font-weight: 700">{n}</b> {name}</span></div>')


def flow(*blocks):
    """Blocks of one reply, PARA apart. A heading takes HEAD_UP above and HEAD_DOWN below; ('t', html) is a heading."""
    out = []
    for i, b in enumerate(blocks):
        head_, html = (True, b[1]) if isinstance(b, tuple) else (False, b)
        if i:
            prev = isinstance(blocks[i - 1], tuple)
            out.append(gap(HEAD_DOWN if prev else HEAD_UP if head_ else PARA, 'heading' if prev or head_ else 'paragraph'))
        out.append(html)
    return ''.join(out)


class Chat:
    """The pieces for one theme and one phone."""

    def __init__(s, th, plat='ios'):
        s.th, s.plat, s.t, s.z = th, plat, T[th], Z[plat]
        s.surface = s.t['card'] if plat == 'ios' else ('#1B1C1E' if th == 'dark' else '#ECEEF1')
        s.blue = tone(th, 'blue', True)
        s.line = s.t['hair']

    # ------------------------------------------------------------ inline
    def c(s, x):
        """Code in a sentence, as Markdown shows it: mono in ink on a light grey chip. No border, no blue. The chip starts
        on the text margin at a new line, and a name that breaks gets a chip on each line."""
        fill = rgba(s.t['ink'], .06) if s.th == 'light' else 'rgba(255,255,255,0.11)'
        return (f'<code style="{MONO}; font-size: 0.86em; line-height: 1; color: {s.t["ink"]}; background: {fill}; border-radius: {5 if s.plat == "ios" else 4}px; padding: 2.5px 4px; '
                f'-webkit-box-decoration-break: clone; box-decoration-break: clone">{x}</code>')

    def zc(s, x, end=False):
        """Code between Chinese characters: 3 pt of air is drawn on each side, none before punctuation (end)."""
        air = '<span style="margin-right: 3px"></span>'     # on the character before, so a new line starts on the margin
        return air + s.c(x) + ('' if end else air)

    def a(s, x):
        """A file, a PR, a page: blue in the text's own face. Android also underlines, as Material does."""
        u = 'none' if s.plat == 'ios' else f'underline; text-decoration-color: {rgba(s.blue, .5)}; text-underline-offset: 3px'
        return f'<a style="color: {s.blue}; text-decoration: {u}">{x}</a>'

    def b(s, x):
        return f'<b style="font-weight: 600; color: {s.t["ink"]}">{x}</b>'

    # ------------------------------------------------------------ text
    def p(s, x, c='body'):
        return f'<p style="margin: 0; font-size: {s.z["fs"]}px; line-height: {s.z["lh"]}px; color: {s.t[c]}">{x}</p>'

    def h(s, x, lv=3):
        fs, lh, w = s.z['h'][min(lv, 3) - 1]
        return ('t', f'<h{lv} style="margin: 0; font-size: {fs}px; line-height: {lh}px; font-weight: {w}; letter-spacing: -0.01em; color: {s.t["ink"]}">{x}</h{lv}>')

    def _li(s, mark, x, ind=0, w=24):
        return (f'<div style="display: flex; padding-left: {ind}px; font-size: {s.z["fs"]}px; line-height: {s.z["lh"]}px; color: {s.t["body"]}">'
                f'<span style="width: {w}px; flex: none; color: {s.t["muted"]}; font-variant-numeric: tabular-nums">{mark}</span><span style="min-width: 0; flex: 1">{x}</span></div>')

    def dot(s, lv=0):
        k = rgba(s.t['muted'], .8)
        st = f'background: {k}' if not lv else f'border: 1.3px solid {k}; box-sizing: border-box'
        return f'<span style="display: block; width: 5px; height: 5px; border-radius: 50%; {st}; margin: {(s.z["lh"] - 5) / 2}px 0 0 4px"></span>'

    def ul(s, *xs):
        return gap(ITEM, 'list item').join(s._li(s.dot(1 if isinstance(x, tuple) else 0), x[0] if isinstance(x, tuple) else x, 24 if isinstance(x, tuple) else 0) for x in xs)

    def ol(s, *xs):
        return gap(ITEM, 'list item').join(s._li(f'{i}.', x) for i, x in enumerate(xs, 1))

    def tasks(s, *xs):
        """('done' | 'now' | 'todo', text). A circle on iPhone, a checkbox on Android."""
        t, r = s.t, 10 if s.plat == 'ios' else 4
        def mk(k):
            box = f'width: 19px; height: 19px; border-radius: {r}px; margin-top: {(s.z["lh"] - 19) / 2}px; box-sizing: border-box; display: flex; align-items: center; justify-content: center'
            if k == 'done':
                return f'<span style="{box}; background: {rgba(t["ink"], .14)}">{ic("check", 12, t["ink"], 2.8)}</span>'
            if k == 'now':
                return f'<span style="{box}">{arc(s.th, 17, 1.9, t["sec"])}</span>'
            return f'<span style="{box}; border: 1.6px solid {t["muted"]}"></span>'
        return gap(ITEM).join(s._li(mk(k), f'<span style="color: {t["muted"] if k == "done" else t["body"]}">{x}</span>', 0, 30) for k, x in xs)

    def quote(s, x):
        return f'<div style="border-left: 3px solid {s.t["hair2"]}; padding-left: 13px">{s.p(x, "sec")}</div>'

    def callout(s, kind, x):
        """Same shape as a quote; the bar, the mark and the name carry the colour."""
        col, glyph = {'Note': ('blue', 'info'), 'Tip': ('emerald', 'sparkle'), 'Important': ('violet', 'doc'), 'Warning': ('amber', 'warn'), 'Caution': ('coral', 'xmark')}[kind]
        k, kt = tone(s.th, col), tone(s.th, col, True)
        return (f'<div style="border-left: 3px solid {k}; padding-left: 13px"><span style="display: flex; align-items: center; gap: 6px; font-size: {s.z["ws"]}px; line-height: {s.z["cell"]}px; font-weight: 600; color: {kt}">{fi(glyph, 15, kt)}{kind}</span>{s.p(x)}</div>')

    def fold(s, x, meta='', open_=None):
        """A folded section reads like the work line: the words, then the chevron; it opens in place."""
        t = s.t
        m = f'<span style="color: {t["muted"]}; font-weight: 400"> · {meta}</span>' if meta else ''
        return (f'<button aria-expanded="{str(bool(open_)).lower()}" style="display: flex; align-items: center; gap: 6px; min-height: {s.z["lh"]}px; font-size: {s.z["fs"]}px; line-height: {s.z["lh"]}px; font-weight: 500; color: {t["ink"]}; white-space: nowrap">'
                f'<span>{x}{m}</span>{ic("chev_d" if open_ else "chev_r", 12, t["muted"], 2.4)}</button>' + (gap(ITEM) + open_ if open_ else ''))

    def rule(s):
        return f'<div style="height: 1px; background: {s.line}; margin: 8px 0"></div>'

    def math(s, x):
        return f'<div style="text-align: center; font-family: \'STIX Two Text\', \'Times New Roman\', serif; font-size: 20px; line-height: 32px; font-style: italic; color: {s.t["ink"]}">{x}</div>'

    def notes_(s, *xs):
        return (f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="width: 48px; height: 1px; background: {s.t["hair2"]}; margin-bottom: 8px"></span>'
                + ''.join(f'<span style="display: flex; gap: 8px; font-size: {s.z["foot"]}px; line-height: {s.z["footl"]}px; color: {s.t["muted"]}"><span style="font-variant-numeric: tabular-nums">{i}</span><span>{x}</span></span>' for i, x in enumerate(xs, 1)) + '</div>')

    def cap(s, x):
        return f'<span style="display: block; font-size: {s.z["foot"]}px; line-height: {s.z["footl"]}px; color: {s.t["muted"]}; margin-top: 8px">{x}</span>'

    def expand(s, word='Expand'):
        """The one button on what is shown in part: a wide table, a page, a diagram. It always means full screen."""
        ios = s.plat == 'ios'
        return (f'<button style="display: inline-flex; align-items: center; gap: {6 if ios else 8}px; height: {30 if ios else 32}px; padding: 0 12px; border-radius: 16px; flex: none; background: {rgba(s.t["ink"], .07 if s.th == "light" else .11)}; '
                f'color: {s.t["ink"]}; font-size: {13 if ios else 14}px; line-height: 18px; font-weight: {600 if ios else 500}; white-space: nowrap">{ic("grow", 13 if ios else 15, sw=2.4)}{word}</button>')

    def foot(s, left, word='Expand'):
        """The line under a table or a page shown in part: its size or name, and Expand."""
        z = s.z
        return (f'<div style="display: flex; justify-content: space-between; align-items: center; gap: 16px; margin-top: 8px; font-size: {z["foot"]}px; line-height: {z["footl"]}px; color: {s.t["muted"]}"><span>{left}</span>'
                f'{s.expand(word)}</div>')

    def whole(s, rows, size=13, sp=13, w=358):
        """Expanded: every column as wide as its longest cell. w: the room there is; None: all of it fits (the phone is turned)."""
        t, n = s.t, len(rows[0])
        def cell(i, j, x):
            col = t['muted'] if not i else t['ink'] if not j else t['body']
            return (f'<td style="padding: {"0 0 10px" if not i else "11px 0"}; padding-left: {0 if not j else sp}px; text-align: {"right" if j else "left"}; white-space: nowrap; color: {col}; border-bottom: 1px solid {t["hair2"] if not i else t["hair"]}">{x}</td>')
        g = '' if w is None else '-webkit-mask-image: linear-gradient(90deg, #000 calc(100% - 34px), transparent); mask-image: linear-gradient(90deg, #000 calc(100% - 34px), transparent)'
        return (f'<div style="overflow: hidden; {g}"><table data-whole style="border-collapse: collapse; width: {"100%" if w is None else "max-content"}; font-size: {size}px; line-height: {round(size * 1.34)}px; font-variant-numeric: tabular-nums">'
                + ''.join('<tr>' + ''.join(cell(i, j, x) for j, x in enumerate(r)) + '</tr>' for i, r in enumerate(rows)) + '</table></div>')

    # ------------------------------------------------------------ tables
    def swipe(s, rows, first=92, x=0, cls='', count='1–3 of 8 columns', w=358, word='Expand', col=None):
        """Many columns. The whole table moves, names too: it is one thing under the finger. x: how far it has been swiped (or cls: a track).
        The columns are as wide as it takes to cut one through its text at the edge: beside the names 2.72 of them fit."""
        t, z = s.t, s.z
        col = col or round((w - first) / 2.72)
        n = len(rows[0])
        all_ = first + (n - 1) * col
        def line(i, cells):
            fs = f'font-size: {z["foot"]}px; line-height: {z["footl"]}px; padding: 0 0 8px' if not i else f'font-size: {z["ws"]}px; line-height: {z["cell"]}px; padding: 10px 0'
            bd = f'{0 if i == len(rows) - 1 else 1}px solid {t["hair2"] if not i else t["hair"]}'
            at = lambda j: f'width: {first}px; white-space: normal; color: {t["ink"] if i else t["muted"]}' if not j else f'width: {col}px; text-align: right; padding-left: 12px'
            return (f'<div style="display: flex; {fs}; border-bottom: {bd}; color: {t["body"] if i else t["muted"]}; white-space: nowrap; font-variant-numeric: tabular-nums">'
                    + ''.join(f'<span style="{at(j)}; flex: none; box-sizing: border-box">{c}</span>' for j, c in enumerate(cells)) + '</div>')
        body = ''.join(line(i, r) for i, r in enumerate(rows))
        last = all_ - w
        x = last if x == 'end' else x
        g = f'linear-gradient(90deg, {"transparent, #000 14px" if x else "#000 0"}, {"#000" if x == last else "#000 calc(100% - 34px), transparent"})'
        fade = f'-webkit-mask-image: {g}; mask-image: {g}'
        return (f'<div><div style="overflow: hidden; {fade}"><div class="{cls}" style="width: {all_}px; {"" if cls else f"transform: translateX({-x}px)"}">{body}</div></div>{s.foot(count, word)}</div>')

    def table(s, rows, num=()):
        """It fits: lines between rows, no frame, on the text's own margin. Numbers right, with even digits."""
        t, n = s.t, len(rows[0])
        def cell(i, j, x):
            r = j in num
            col = t['muted'] if not i else t['ink'] if not j else t['body']
            return (f'<td style="padding: {"0 0 8px" if not i else "10px 0 0" if i == len(rows) - 1 else "10px 0"}; padding-right: {0 if j == n - 1 else 16}px; text-align: {"right" if r else "left"}; vertical-align: top; color: {col}; '
                    f'{f"font-size: {s.z["foot"]}px; line-height: {s.z["footl"]}px" if not i else ""}; border-bottom: {"0" if i == len(rows) - 1 else "1px"} solid {t["hair2"] if not i else t["hair"]}; font-variant-numeric: tabular-nums">{x}</td>')
        return (f'<table style="border-collapse: collapse; width: 100%; font-size: {s.z["ws"]}px; line-height: {s.z["cell"]}px">'
                + ''.join('<tr>' + ''.join(cell(i, j, x) for j, x in enumerate(r)) + '</tr>' for i, r in enumerate(rows)) + '</table>')

    def grouped(s, rows, w=358, num=None):
        """The first column names several rows: the name goes above them and gives its room to the rest. rows: head, then
        (name or '', cells...). What can wrap is the text; the numbers keep their width, so they are in view."""
        t, z, n = s.t, s.z, len(rows[0]) - 1
        num = num or tuple(range(1, n))
        def line(i, cells, last):
            top, bot = ('0', '8px') if not i else ('10px', '0' if last == 'end' else '10px')
            fs = f'font-size: {z["foot"]}px; line-height: {z["footl"]}px' if not i else f'font-size: {z["ws"]}px; line-height: {z["cell"]}px'
            bd = f'1px solid {t["hair2"]}' if not i else '0' if last else f'1px solid {t["hair"]}'
            one = lambda j, c: f'<td style="padding: {top} 0 {bot} {16 if j else 0}px; {fs}; border-bottom: {bd}; vertical-align: top; {"width: 100%; " if not j else "white-space: nowrap; "}text-align: {"right" if j in num else "left"}; color: {t["muted"] if not i else t["ink"] if not j else t["body"]}; font-variant-numeric: tabular-nums">{c}</td>'
            return '<tr>' + ''.join(one(j, c) for j, c in enumerate(cells)) + '</tr>'
        out = line(0, rows[0][1:], False)
        for i, r in enumerate(rows[1:], 1):
            if r[0]:
                out += f'<tr><th colspan="{n}" scope="rowgroup" style="padding: 14px 0 2px; text-align: left; font-size: {z["ws"]}px; line-height: {z["cell"]}px; font-weight: 600; color: {t["ink"]}">{r[0]}</th></tr>'
            out += line(i, r[1:], 'end' if i == len(rows) - 1 else i + 1 < len(rows) and bool(rows[i + 1][0]))
        return f'<table style="border-collapse: collapse; width: {w}px">{out}</table>'

    def texted(s, rows, head, text, num=(), w=358, fold=(), open_=(), zh=False):
        """One long text, the last column, and the columns before it fit beside each other: they stay columns, the text goes
        under its row, and its head under theirs. rows: as in table, without the text. head, text: its head, its cells."""
        t, z, n = s.t, s.z, len(rows[0])
        def line(i, cells):
            top = not i
            fs = f'font-size: {z["foot"]}px; line-height: {z["footl"]}px' if top else f'font-size: {z["ws"]}px; line-height: {z["cell"]}px'
            td = lambda j, c: (f'<td style="padding: {0 if top else ITEM_Y}px 0 0; padding-right: {0 if j == n - 1 else 16}px; text-align: {"right" if j in num else "left"}; vertical-align: top; {fs}; color: {t["muted"] if top else t["ink"] if not j else t["body"]}; '
                               f'{"font-weight: 600; " if not top and not j else ""}font-variant-numeric: tabular-nums">{c}</td>')
            out = '<tr>' + ''.join(td(j, c) for j, c in enumerate(cells)) + '</tr>'
            if top:
                return out + f'<tr><td colspan="{n}" style="padding: 2px 0 8px; {fs}; color: {t["muted"]}; border-bottom: 1px solid {t["hair2"]}">{head}</td></tr>'
            last = i == len(rows) - 1
            under = s.long('', text[i - 1], i - 1 in fold, i - 1 in open_, zh)
            return out + f'<tr><td colspan="{n}" style="padding: 0 0 {0 if last else ITEM_Y}px; border-bottom: {0 if last else 1}px solid {t["hair"]}">{under}</td></tr>'
        return f'<table style="border-collapse: collapse; width: {w}px">{"".join(line(i, r) for i, r in enumerate(rows))}</table>'

    def long(s, head, text, fold=False, open_=False, zh=False):
        """A long text with its head over it, as wide as the reply. Without one if the table's head row has it. fold: its first
        lines, the last one ends in “Read more”."""
        t, z = s.t, s.z
        word = lambda k, st='': f'<button style="font-size: {z["ws"]}px; line-height: {z["cell"]}px; font-weight: 500; color: {s.blue}; white-space: nowrap; {st}">{UE["words"]["fixed"][k][1 if zh else 0]}</button>'
        body = f'<span style="display: block; font-size: {z["ws"]}px; line-height: {z["cell"]}px; color: {t["body"]}'
        if fold:
            c, room = z['cell'], (48 if zh else 88)
            m = f'linear-gradient(#000, #000) top / 100% {c * (LINES - 1)}px no-repeat, linear-gradient(90deg, #000 calc(100% - {room + 34}px), transparent calc(100% - {room}px)) bottom / 100% {c}px no-repeat'
            txt = f'<span style="display: block; position: relative"><span style="display: block; height: {c * LINES}px; overflow: hidden; -webkit-mask: {m}; mask: {m}">{body}">{text}</span></span>{word("readMore", "position: absolute; right: 0; bottom: 0")}</span>'
        else:
            txt = f'{body}">{text}</span>' + (f'<span style="display: flex; justify-content: flex-end">{word("readLess")}</span>' if open_ else '')
        over = f'<span style="display: block; font-size: {z["foot"]}px; line-height: {z["footl"]}px; color: {t["muted"]}">{head}</span>' if head else ''
        return f'<span style="display: block; margin-top: {TO_TEXT if head else 2}px">{over}{txt}</span>'

    def listed(s, heads, rows, side=False, long=(), fold=(), open_=(), zh=False):
        """It doesn't fit: one item for each row, its columns in the order they were written. The first is the name. long: the
        columns with long text. Every other value has its head beside it, a long text over it. Only if one column is left under
        the name do all heads stand in the head row, which looks like every row then. side: of three columns the second is
        short and stands at the right of the name, which leaves one."""
        t, z = s.t, s.z
        sm = f'font-size: {z["foot"]}px; color: {t["muted"]}'
        first = 2 if side else 1
        alone = len(heads) == first + 1
        assert alone or not side, 'heads in two places'
        hd = (f'<div style="padding-bottom: 8px; {sm}; line-height: {z["footl"]}px; border-bottom: 1px solid {t["hair2"]}"><span style="display: flex; justify-content: space-between"><span>{heads[0]}</span>{f"<span>{heads[1]}</span>" if side else ""}</span>'
              + (f'<span style="display: block; margin-top: 2px">{heads[-1]}</span>' if alone else '') + '</div>')
        def item(i, r):
            last, out, run, up = i == len(rows) - 1, '', [], 2
            def short(up=2):
                if not run:
                    return ''
                x = ''.join(f'<span style="{sm}">{h}</span><span style="color: {t["body"]}; min-width: 0">{v}</span>' for h, v in run)
                run.clear()
                return f'<div style="display: grid; grid-template-columns: fit-content(33%) minmax(0, 1fr); column-gap: 16px; align-items: baseline; margin-top: {up}px">{x}</div>'
            for j in range(first, len(heads)):
                if not r[j]:
                    continue
                if j in long:
                    out += short(up) + s.long('' if alone else heads[j], r[j], (i, j) in fold, (i, j) in open_, zh)
                    up = TO_TEXT
                elif alone:
                    out += f'<span style="display: block; margin-top: 2px; color: {t["body"]}">{r[j]}</span>'
                else:
                    run.append((heads[j], r[j]))
            out += short(up)
            return (f'<div style="padding: {ITEM_Y}px 0 {0 if last else ITEM_Y}px; border-bottom: {0 if last else 1}px solid {t["hair"]}; font-size: {z["ws"]}px; line-height: {z["cell"]}px"><span style="display: flex; gap: 16px">'
                    f'<span style="flex: 1; min-width: 0; font-weight: 600; color: {t["ink"]}">{r[0]}</span>{f"""<span style="flex: none; color: {t['body']}">{r[1]}</span>""" if side else ""}</span>{out}</div>')
        return '<div>' + hd + ''.join(item(i, r) for i, r in enumerate(rows)) + '</div>'

    def pairs(s, *xs):
        return ''.join(f'<div style="display: flex; gap: 16px; padding: 3px 0; font-size: {s.z["ws"]}px; line-height: {s.z["cell"]}px"><span style="width: 72px; flex: none; color: {s.t["muted"]}">{a}</span><span style="color: {s.t["body"]}">{b}</span></div>' for a, b in xs)

    # ------------------------------------------------------------ surfaces
    def box(s, inner, st=''):
        return f'<div style="border-radius: {s.z["r"]}px; background: {s.surface}; overflow: hidden; flex: none; {st}">{inner}</div>'

    def sq(s, name, lab, size=17):
        return f'<button aria-label="{lab}" style="width: {s.z["head"]}px; height: {s.z["head"]}px; display: flex; align-items: center; justify-content: center; color: {s.t["muted"]}; flex: none">{ic(name, size, sw=1.8)}</button>'

    def code(s, name, src):
        """One surface: its name, Copy, the code. No divider, no border; three colours."""
        z, t = s.z, s.t
        return s.box(f'<div style="display: flex; align-items: center; height: {z["head"] - 4}px; padding-left: 16px; font-size: {z["foot"]}px; color: {t["muted"]}"><span style="flex: 1">{name}</span>{s.sq("copy", "Copy", 16)}</div>'
                     f'<pre style="margin: 0; padding: 0 16px 14px; {MONO}; font-size: {z["mono"]}px; line-height: 20px; color: {t["body"]}; overflow: hidden">{src}</pre>')

    def kw(s, x):
        return f'<span style="color: {tone(s.th, "violet", True)}">{x}</span>'

    def st(s, x):
        return f'<span style="color: {tone(s.th, "emerald", True)}">{x}</span>'

    def cm(s, x):
        return f'<span style="color: {s.t["muted"]}">{x}</span>'

    def diff(s, name, lines):
        z = s.z
        k = {'+': 'emerald', '-': 'coral'}
        body = ''.join(f'<span style="display: block; padding: 0 16px; {f"background: {rgba(tone(s.th, k[l[0]]), .12)}" if l[0] in k else ""}"><span style="color: {tone(s.th, k[l[0]], True) if l[0] in k else s.t["muted"]}">{l[0].replace("-", "−")}</span>{l[1:]}</span>' for l in lines)
        return s.box(f'<div style="display: flex; align-items: center; height: {z["head"] - 4}px; padding-left: 16px; font-size: {z["foot"]}px; color: {s.t["muted"]}"><span style="flex: 1">{name}</span>{s.sq("copy", "Copy", 16)}</div>'
                     f'<pre style="margin: 0; padding: 0 0 14px; {MONO}; font-size: {z["mono"]}px; line-height: 20px; color: {s.t["body"]}">{body}</pre>')

    def row(s, lead, name, sub, trail=None):
        """A file, a plugin, a key: the platform's own two-line row. iPhone ends it with a chevron, Android doesn't."""
        t, z = s.t, s.z
        end = trail if trail is not None else (ic('chev_r', 14, t['muted'], 2.2) if s.plat == 'ios' else '')
        return (f'<div style="display: flex; align-items: center; gap: {12 if s.plat == "ios" else 16}px; min-height: {z["file"]}px; padding: 0 16px; box-sizing: border-box"><span style="width: 24px; display: flex; justify-content: center; flex: none">{lead}</span>'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: {z["fs"]}px; line-height: 22px; color: {t["ink"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span>'
                f'<span style="font-size: {z["foot"]}px; line-height: {z["footl"]}px; color: {t["muted"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{end}</div>')

    def files(s, *rows):
        """Several files share one surface, like a grouped list."""
        ln = f'<div style="height: 1px; margin-left: {52 if s.plat == "ios" else 56}px; background: {s.line}"></div>'
        return s.box(ln.join(rows))

    def numbers(s, add, rem, size=None):
        """Lines added and removed: green and red as on the review page, even digits, never broken."""
        return (f'<span style="display: inline-flex; gap: 6px; flex: none; font-size: {size or s.z["ws"]}px; line-height: 1.34; font-variant-numeric: tabular-nums; white-space: nowrap">'
                f'<span style="color: {tone(s.th, "emerald", True)}">+{add:,}</span><span style="color: {tone(s.th, "coral", True)}">−{rem:,}</span></span>')

    def pill(s, word, size=None, solid=False, busy=False):
        """The button on a surface, as high as one in a row (size: its text at 200 %). solid: the one answer the turn waits for. busy: its ring."""
        ios, h_ = s.plat == 'ios', UE['size']['button']['row'][1 if s.plat == 'ios' else 2]
        fs = size or (15 if ios else 14)
        return (f'<button style="height: {round(size * 1.34) + 16 if size else h_}px; padding: 0 16px; border-radius: {h_ if size else h_ // 2}px; flex: none; {"position: relative; " if busy else ""}background: {s.t["cta_bg"] if solid else rgba(s.t["ink"], .07 if s.th == "light" else .11)}; color: {s.t["cta_fg"] if solid else s.t["ink"]}; '
                f'font-size: {fs}px; font-weight: {600 if ios else 500}; white-space: nowrap">'
                + (f'<span style="visibility: hidden">{word}</span><span style="position: absolute; inset: 0; display: flex; align-items: center; justify-content: center">{arc(s.th, 16, 1.8, s.t["cta_fg"] if solid else s.t["ink"])}</span>' if busy else word) + '</button>')

    def card(s, glyph, name, sub, word=None, solid=False, busy=False, opens=False, under=None, big=False):
        """One thing a turn made: its row and its button. A tap anywhere opens it; where the button does something else (solid),
        an arrow behind the name says so. under: the words need the room, the button goes under them ('sub': beside the second line)."""
        ios, z, t, m = s.plat == 'ios', s.z, s.t, 2 if big else 1
        g = 12 if ios else 16
        arrow = f'<span style="display: inline-flex; margin-left: 6px; vertical-align: {-1 * m}px">{ic("chev_r", 12 * m, t["muted"], 2.4)}</span>' if opens else ''
        fs, ft = z['fs'] * m, z['foot'] * m
        title = (f'<span style="font-size: {fs}px; line-height: {22 * m if not big else round(fs * 1.24)}px; color: {t["ink"]}; display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: {3 if big else 2}; overflow: hidden">{name if not arrow else (name.rpartition(" ")[0] + " " if " " in name else "") + f'<span style="white-space: nowrap">{name.rpartition(" ")[2]}{arrow}</span>'}</span>')
        clip = '' if big else 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis; '
        subl = f'<span style="flex: 1; min-width: 0; font-size: {ft}px; line-height: {z["footl"] * m if not big else round(ft * 1.3)}px; color: {t["muted"]}; {clip}">{sub}</span>'
        btn = s.pill(word or UE['words']['fixed']['open'][0], (26 if ios else 28) if big else None, solid, busy)
        lead = f'<span style="width: {24 * m}px; height: {22 * m}px; display: flex; align-items: center; justify-content: center; flex: none">{ic(glyph[0], 20 * m, glyph[1], 2) if isinstance(glyph, tuple) else fi(glyph, 20 * m, t["sec"])}</span>'
        if not under:
            return s.box(f'<div style="display: flex; align-items: center; gap: {g}px; min-height: {z["file"]}px; padding: 10px 16px; box-sizing: border-box">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column">{title}<span style="display: flex">{subl}</span></span>{btn}</div>')
        low = (f'<span style="display: flex; align-items: center; justify-content: space-between; gap: 8px; margin-top: {4 if not big else 8}px">{subl}{btn}</span>' if under == 'sub'
               else f'<span style="display: flex">{subl}</span><span style="display: flex; justify-content: flex-end; margin-top: {8 if not big else 12}px">{btn}</span>')
        return s.box(f'<div style="display: flex; gap: {g}px; padding: 12px 16px; box-sizing: border-box">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column">{title}{low}</span></div>')

    def stack(s, *cards):
        """What a turn made, in its order, and the changed files last."""
        return gap(UE['size']['cards']['between'][1]).join(cards)

    def changes(s, n, add, rem, zh=False, word=None, arrow=None, under=''):
        """What the turn changed on disk, the last thing before the actions: one line, and what opens under it (v2_changes)."""
        ios, h_ = s.plat == 'ios', UE['size']['row']['one'][1 if s.plat == 'ios' else 2]
        w = UE['words']['counts']['filesChanged'][2 if zh else 0 if n == 1 else 1].replace('{n}', str(n))
        arrow = arrow or f'<span style="display: flex; flex: none; transform: rotate({90 if under else 0}deg)">{ic("chev_r", 12, s.t["muted"], 2.4)}</span>'
        return s.box(f'<div style="display: flex; align-items: center; gap: 8px; min-height: {h_}px; padding: 0 16px"><button aria-expanded="{str(bool(under)).lower()}" style="flex: 1; min-width: 0; height: {h_}px; display: flex; align-items: center; gap: 8px">'
                     f'<span style="font-size: {s.z["ws"]}px; line-height: 1.34; font-weight: {600 if ios else 500}; color: {s.t["ink"]}; white-space: nowrap">{w}</span>{s.numbers(add, rem)}{arrow}</button>'
                     f'{s.pill(word or UE["words"]["fixed"]["review"][1 if zh else 0])}</div>{under}')

    def pic(s, h_, tint='#E9EDF5', label='', w=None, bars=(30, 52, 70, 60, 92, 48, 34)):
        b = ''.join(f'<span style="flex: 1; height: {v}%; border-radius: 3px 3px 0 0; background: {"#255CE6" if v == max(bars) else "#B8C6E8"}"></span>' for v in bars)
        return (f'<div style="{f"width: {w}px;" if w else ""} height: {h_}px; border-radius: {s.z["r"]}px; background: {tint}; padding: 14px 16px 0; box-sizing: border-box; display: flex; flex-direction: column; gap: 10px; flex: none; color: #0C0D10">'
                f'<b style="font-size: 12px; font-weight: 600">{label}</b><div style="flex: 1; display: flex; align-items: flex-end; gap: 6px">{b}</div></div>')

    def loading(s, name, h_=96):
        return s.box(f'<div style="height: {h_}px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: {s.z["foot"]}px; color: {s.t["muted"]}">{arc(s.th, 14, 1.8, s.t["sec"])}{name}</div>')

    # ------------------------------------------------------------ a turn
    def bubble(s, x):
        r = '20px 20px 6px 20px' if s.plat == 'ios' else '20px 20px 4px 20px'
        return f'<div style="align-self: flex-end; max-width: 300px; box-sizing: border-box; border-radius: {r}; background: {s.t["bubble"]}; padding: 10px 14px; font-size: {s.z["fs"]}px; line-height: {s.z["bub"]}px; color: {s.t["ink"]}">{x}</div>'

    def work(s, x, open_=False):
        """The work line, in the steps' own size. 20 above and 12 below, so it belongs to what follows."""
        up, line, down = WORK
        return gap(up, 'above the line') + (f'<button aria-expanded="{str(open_).lower()}" style="display: flex; align-items: center; gap: 5px; height: {line}px; font-size: {s.z["ws"]}px; line-height: {line}px; font-weight: 400; color: {s.t["muted"]}; white-space: nowrap; max-width: 100%">'
                f'<span style="white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{x}</span><span style="display: flex">{ic("chev_d" if open_ else "chev_r", 11, s.t["muted"], 2.4)}</span></button>') + gap(down, 'below')

    def live(s, x, clock):
        up, line, down = WORK
        return (gap(up) + f'<div style="display: flex; align-items: center; gap: 8px; height: {line}px; font-size: {s.z["ws"]}px; line-height: {line}px; white-space: nowrap; color: {s.t["body"]}; font-weight: 500">{arc(s.th, 13, 1.8, s.t["sec"])}<span>{x}</span>'
                f'<span style="font-weight: 400; color: {s.t["muted"]}; font-variant-numeric: tabular-nums">{clock}</span>{ic("chev_r", 11, s.t["muted"], 2.4)}</div>' + gap(down))

    def bg(s, n=1):
        """Background tasks: the live line's twin at the end of the conversation. Never blue."""
        up, line, down = WORK
        return (gap(up - 8) + f'<button style="display: flex; align-items: center; gap: 8px; height: {line}px; font-size: {s.z["ws"]}px; line-height: {line}px; color: {s.t["muted"]}; white-space: nowrap">{arc(s.th, 13, 1.8, s.t["sec"])}{n} task{"s" if n > 1 else ""} running'
                f'<span style="display: flex; margin-left: -3px">{ic("chev_r", 11, s.t["muted"], 2.4)}</span></button>' + gap(down))

    def actions(s, when='2m ago'):
        b = lambda n, lab: f'<button aria-label="{lab}" style="width: 32px; height: 32px; display: flex; align-items: center; justify-content: center; color: {s.t["sec"]}">{ic(n, 17, sw=1.8)}</button>'
        return (gap(8, 'actions') + f'<div style="display: flex; align-items: center; gap: 4px; margin-left: -7px; flex: none">{b("copy", "Copy")}{b("branch", "Fork")}{b("thumb_up", "Good")}{b("thumb_down", "Bad")}'
                f'<span style="font-size: {s.z["cap"]}px; color: {s.t["muted"]}; margin-left: 4px">{when}</span></div>')

    def plan(s, *xs):
        """(text, done). The plan as it opens with the work line."""
        t = s.t
        mk = lambda d: SR.plan_mark(s.th, s.plat, 'done' if d else 'todo')
        return '<div style="display: flex; flex-direction: column; margin: 0 0 6px 3px">' + ''.join(
            f'<span style="height: 28px; display: flex; align-items: center; gap: 8px; font-size: {s.z["ws"]}px; color: {t["muted"] if d else t["body"]}">{mk(d)}{x}</span>' for x, d in xs) + '</div>'

    def step(s, *a, **k):
        fail = k.pop('fail', '')                            # True, or the words: '2 failed'
        x = SR.sentence(s.th, *a, **k)
        return x + (f'<span style="color: {tone(s.th, "coral", True)}"> · {"failed" if fail is True else fail}</span>' if fail else '')

    def rail(s, items):
        """The steps rail with the notes in it. A note is the agent's sentence in body colour, whole, without a mark; the
        line runs on beside it. items: ('note', html) or a step as in v2_steps_rail."""
        z, t, th = SR.SZ[s.plat], s.t, s.th
        line = t['hair2'] if th == 'dark' else 'rgba(12,13,16,0.13)'
        seg_ = lambda st: f'<span style="position: absolute; left: 50%; width: 1px; background: {line}; {st}"></span>'
        out, n, c = [], len(items), z['row'] / 2
        for i, it in enumerate(items):
            if it[0] == 'note':
                out.append(f'<div style="display: flex"><span aria-hidden="true" style="position: relative; width: {z["gut"]}px; flex: none">{seg_("top: 0; bottom: 0")}</span>'
                           f'<span style="padding: 5px 0 5px 4px; font-size: {s.z["ws"]}px; line-height: 22px; color: {t["body"]}">{it[1]}</span></div>')
                continue
            g = (seg_(f'top: 0; height: {c - 8}px') if i else '') + (seg_(f'top: {c + 8}px; bottom: 0') if i < n - 1 else '')
            out.append(f'<div style="display: flex"><span aria-hidden="true" style="position: relative; width: {z["gut"]}px; height: {z["row"]}px; flex: none">{g}'
                       f'<span style="position: absolute; inset: 0; display: flex; align-items: center; justify-content: center">{SR.mark(th, it[0], s.plat)}</span></span>'
                       f'<div style="height: {z["row"]}px; display: flex; align-items: center; min-width: 0; padding-left: 4px; font-size: {s.z["ws"]}px; white-space: nowrap"><span>{it[1]}</span>'
                       f'<span style="display: flex; margin-left: 5px">{ic("chev_r", 11, t["muted"], 2.4)}</span></div></div>')
        return f'<div role="list" style="display: flex; flex-direction: column">{"".join(out)}</div>'
