"""Ten key pages, one set of lines. Measured on an iPhone: Settings, Plugins and Automations start their bars at 11 and
their cards at 16; New Automation starts at 14; in the drawer a conversation starts left of the project it belongs to and
the right side has six edges. Here every page uses the same two lines (16 from the screen, 16 more in a box), one bar, and
says each thing once. Every page function draws both states (old=True is what ships) with the same words, so the two can be
compared. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE

W, H = 402, 874                                             # the phone the measurements come from
BOX = 34                                                    # badge slot; 16 + 16 + 34 + 12 = 78 is where a row's text starts
S.setdefault('qr', '<path d="M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16"/><path d="M8.5 8.5h3v3h-3zM13.5 13.5h2v2h-2z"/>')
S.setdefault('sort', '<path d="M4 7h16M7 12h10M10 17h4"/>')
S.setdefault('folder_plus', '<path d="M3.5 17V6.5A1.5 1.5 0 0 1 5 5h4l2 2.2h6A1.5 1.5 0 0 1 18.5 8.7V11"/><path d="M3.5 17A1.5 1.5 0 0 0 5 18.5h7M18 14v6M15 17h6"/>')
TERM = '<rect x="3" y="4.5" width="18" height="15" rx="2.5"/><path d="m7 10 3 2.5L7 15M12.5 15h4.5"/>'
PIN = '<path d="M9 3.5h6l-1 5.4 3.5 3.3v1.3h-4.4V19L12 20.5 10.9 19v-5.5H6.5v-1.3L10 8.9z"/>'
BOX_ = '<rect x="3" y="4" width="18" height="5" rx="1.5"/><path d="M5 9v9.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V9M10 13h4"/>'
F.setdefault('star', '<path d="M12 2.8l2.8 5.9 6.4.8-4.7 4.5 1.2 6.4L12 17.3l-5.7 3.1 1.2-6.4L2.8 9.5l6.4-.8z"/>')
F.setdefault('contrast', '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 2v15a7.5 7.5 0 0 1 0-15z"/>')
F.setdefault('chip', '<path fill-rule="evenodd" d="M8 2.5h1.8V5h1.3V2.5h1.8V5h1.3V2.5H16V5h1.5A1.5 1.5 0 0 1 19 6.5V8h2.5v1.8H19v1.3h2.5v1.8H19v1.3h2.5V16H19v1.5a1.5 1.5 0 0 1-1.5 1.5H16v2.5h-1.8V19h-1.3v2.5h-1.8V19H9.8v2.5H8V19H6.5A1.5 1.5 0 0 1 5 17.5V16H2.5v-1.8H5v-1.3H2.5v-1.8H5V9.8H2.5V8H5V6.5A1.5 1.5 0 0 1 6.5 5H8zM9 9v6h6V9z"/>')
F.setdefault('slash', '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm2.6 4.6 1.6.9-6.8 9-1.6-.9z"/>')
F.setdefault('pencil', '<path d="M4 20l1-4.2L15.6 5.2a1.7 1.7 0 0 1 2.4 0l.8.8a1.7 1.7 0 0 1 0 2.4L8.2 19z"/>')
F_KEYS = F
raw = lambda p, size, c, sw=1.8: (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{c}" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style="flex: none; display: block">{p}</svg>')


# ---------------------------------------------------------------- the shared parts
def bar(th, old, left, title, right='', left_label='Back'):
    """One bar for Settings, Plugins and Automations: 44 round, title 28, 44 round. Everything 16 from the edge."""
    t = T[th]
    big = f'<span style="flex: 1; min-width: 0; font-size: 28px; line-height: 34px; font-weight: 700; letter-spacing: -0.01em; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>' if title else '<span style="flex: 1"></span>'
    x = 11 if old else 16
    return (f'<header style="position: absolute; left: {x}px; right: {x}px; top: 68px; height: 44px; display: flex; align-items: center; gap: 12px; z-index: 3">'
            f'{gbtn(th, left, left_label)}{big}{right}</header>')


def big_title(th, text, top=124):
    return f'<h1 style="position: absolute; left: 20px; top: {top}px; margin: 0; font-size: 28px; line-height: 34px; font-weight: 700; letter-spacing: -0.01em">{text}</h1>'


def sec(th, text, right='', old=False):
    """A section title: 13 semibold, on the card's edge."""
    t = T[th]
    p = 4 if old else 0
    return f'<div style="display: flex; align-items: center; justify-content: space-between; gap: 8px; min-height: 18px; padding: 0 {p}px; font-size: 13px; font-weight: 600; color: {t["sec"]}"><span>{text}</span>{right}</div>'


def box(th, rows, inset=62, glassy=False, r=22):
    t = T[th]
    sep = f'<div style="height: 1px; background: {t["hair"]}; margin-left: {inset}px"></div>'
    face = lg_card(th) if glassy else f'background: {t["card"]}; border: 1px solid {t["hair"]}'
    return f'<div style="border-radius: {r}px; {face}; overflow: hidden; box-sizing: border-box">{sep.join(rows)}</div>'


chev = lambda th: f'<span style="margin-right: -5px; display: flex">{ic("chev_r", 16, T[th]["muted"], 2.2)}</span>'   # the drawn arrow ends on the line
val = lambda th, v, c=None, w=400: f'<span style="font-size: 15px; font-weight: {w}; color: {c or T[th]["sec"]}; white-space: nowrap">{v}</span>'


def row(th, lead, title, sub='', value='', arrow=True, h=None, lines=1, trail='', wt=600):
    t = T[th]
    clamp = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis' if lines == 1 else f'display: -webkit-box; -webkit-line-clamp: {lines}; -webkit-box-orient: vertical; overflow: hidden'
    s = f'<span style="font-size: 13px; line-height: 18px; color: {t["sec"]}; {clamp}">{sub}</span>' if sub else ''
    pad = '10px 16px' if sub else '0 16px'
    return (f'<div style="display: flex; align-items: center; gap: 12px; min-height: {h or (60 if sub else 52)}px; padding: {pad}; box-sizing: border-box">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 16px; line-height: 21px; font-weight: {wt}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{s}</span>'
            f'{val(th, value) if value else ""}{trail}{chev(th) if arrow else ""}</div>')


def column(top, inner, left=16, right=16, gap=20):
    return f'<div style="position: absolute; left: {left}px; right: {right}px; top: {top}px; display: flex; flex-direction: column; gap: {gap}px">{inner}</div>'


def part(*a, gap=8):
    return f'<section style="display: flex; flex-direction: column; gap: {gap}px">{"".join(a)}</section>'


def note(th, text, pad=0):
    return f'<p style="margin: 0; padding: 0 {pad}px; font-size: 13px; line-height: 18px; color: {T[th]["sec"]}">{text}</p>'


def host(th, name='MacBook Pro', fs=13, menu=False):
    t = T[th]
    return (f'<span style="display: inline-flex; align-items: center; gap: 6px; font-size: {fs}px; font-weight: 400; color: {t["sec"]}; white-space: nowrap">{dot(tone(th, "emerald"), 7)}{name}'
            + (f'<span style="margin-right: -3px; display: flex">{ic("chev_d", 14, t["sec"], 2.2)}</span>' if menu else '') + '</span>')


# ---------------------------------------------------------------- 1 the drawer
CONVS = [('Rate limiter for transfers', 'task', ''), ('Fix the flaky settlement test', 'new', ''), ('Upgrade to Go 1.25', '', '1h'), ('Webhook signatures and docs', '', '1h'),
         ('Dark mode for the settings page', '', '2h'), ('Load test on staging', '', '2h'), ('Verify the settlement batches', '', '3h'), ('Nightly audit follow-up', '', '3h')]


PINNED = [('Token bucket for transfers', 'run', ''), ('Ledger export as CSV', 'ask', ''), ('Search index rebuild', '', '2h'), ('Move the settings to one page', '', 'Yesterday'), ('Release notes for 2.4', '', '4d')]
SHOWN = UE['limit']['pinned'][1]


def signals(th, plat='ios', **n):
    """What waits behind a closed line: the marks of the rows themselves with a number. ask, fail, run, new. The ring stands still here."""
    t = T[th]
    fs = 13 if plat == 'ios' else 14
    one = lambda m, k, c: f'<span style="display: flex; align-items: center; gap: 5px; font-size: {fs}px; font-weight: 500; color: {c}; font-variant-numeric: tabular-nums">{m}{k}</span>'
    marks = {'ask': lambda k: one(dot(tone(th, 'amber'), 8, 'Needs you'), k, tone(th, 'amber', True)), 'fail': lambda k: one(dot(tone(th, 'coral'), 8, 'Failed'), k, tone(th, 'coral', True)),
             'run': lambda k: one(arc(th, 14).replace('class="ion-arc" ', '').replace('class="arc" ', ''), k, t['sec']), 'new': lambda k: one(dot(tone(th, 'emerald'), 8, 'New reply'), k, tone(th, 'emerald', True))}
    return f'<span style="display: flex; align-items: center; gap: 10px; margin-right: 10px">{"".join(marks[k](n[k]) for k in marks if n.get(k))}</span>'


S.setdefault('folder_open', '<path d="M3 17.5v-10A1.5 1.5 0 0 1 4.5 6H9l2 2h6.5A1.5 1.5 0 0 1 19 9.5V11"/><path d="M3.3 18.200 5.700 12.100A1.700 1.700 0 0 1 7.300 11h12.300a1.300 1.300 0 0 1 1.220 1.740l-1.840 5.150A1.700 1.700 0 0 1 17.400 19H4.500a1.500 1.500 0 0 1-1.500-1.500"/>')
# (kind, name, state, open, [(project, open, count, signals, its conversations)])
COMPUTERS = [('laptop', 'MacBook Pro', '', True, [('ledger-svc', True, 8, {}, [('Rate limiter for transfers', 'run', ''), ('Fix the flaky settlement test', 'new', ''), ('Upgrade to Go 1.25', '', '1h')]), ('mobile-app', False, 6, {'run': 1}, [])]),
             ('laptop', 'Mac mini', ('coral', 'Offline'), False, [('home-lab', False, 3, {}, [])]),
             ('cloud', 'Cloud', '', True, [('docs-site', True, 2, {}, [('Search for the handbook', '', '3h'), ('Broken links', '', 'Yesterday')])])]


def drawer(th, old=False, pinned='shut', computers=None, part=None):
    """pinned: shut, open (five and “9 more”) or few (three and a pinned project). A name starts where the words it belongs to start:
    16 under a section title, 62 under a project. The number stays when the section is open."""
    t = T[th]
    DW = 324
    X = 16
    glyph = lambda name, size, w=32, sw=1.9, off=0, c=None: f'<span style="width: {w}px; height: 36px; display: flex; align-items: center; justify-content: {"center" if old else "flex-end"}; color: {c or t["sec"]}"><span style="display: flex; margin-right: {0 if old else -off}px">{ic(name, size, sw=sw) if name in S else raw(name, size, "currentColor", sw)}</span></span>'

    def nav(tn, g, label, n=''):
        num = f'<span style="font-size: 13px; color: {t["sec"]}">{n}</span>' if n else ''
        return (f'<div style="display: flex; align-items: center; gap: 12px; height: 52px; padding: 0 {20 if old else X}px 0 {18 if old else X}px; box-sizing: border-box">{badge(th, tn, g)}'
                f'<span style="flex: 1; font-size: 16px; font-weight: {500 if old else 600}">{label}</span>{num}</div>')

    def title(text, right, l=18, r=14):
        return (f'<div style="display: flex; align-items: center; height: 36px; padding: 0 {r if old else X}px 0 {l if old else X}px; box-sizing: border-box"><span style="flex: 1; font-size: 13px; font-weight: 600; color: {t["sec"]}">{text}</span>{right}</div>')

    def conv(name, state, tm, left=62):
        mk = {'task': raw(TERM, 17, t['sec']), 'new': dot(tone(th, 'emerald'), 8, 'New reply'), 'run': arc(th, 15), 'ask': dot(tone(th, 'amber'), 8, 'Needs you')}.get(state) or f'<span style="font-size: 13px; color: {t["sec"]}">{tm}</span>'
        r = {'task': 26, 'new': 24, '': 25}[state] if old else X
        return (f'<div style="display: flex; align-items: center; gap: 10px; height: {46 if old else 44}px; padding: 0 {r}px 0 {48 if old else left}px; box-sizing: border-box">'
                f'<span style="flex: 1; min-width: 0; font-size: 15px; font-weight: {600 if state == "new" else 400}; color: {t["ink"] if state == "new" else t["body"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span>{mk}</div>')

    pill = f'<span style="height: 18px; padding: 0 7px; border-radius: 9px; background: {t["well"]}; font-size: 12px; font-weight: 400; display: inline-flex; align-items: center; margin-left: 6px">14</span>' if old else ' · 14'
    folder = lambda o=True: (f'<span style="width: {22 if old else BOX}px; display: flex; justify-content: center; flex: none; color: {t["sec"]}">{ic("folder_open" if o and not old else "folder", 20)}</span>')
    proj = (f'<div style="display: flex; align-items: center; height: 44px; padding: 0 {14 if old else X}px 0 {18 if old else X}px; box-sizing: border-box">{folder()}'
            f'<span style="flex: 1; margin-left: {11 if old else 12}px; font-size: 15px; font-weight: 600">ledger-svc</span>{glyph("chev_d", 15, 32, 2.2, 0) if old else ""}{glyph("plus", 18, 36, 1.9, 3)}</div>')
    more = lambda k, sig: (f'<div style="display: flex; align-items: center; height: 44px; padding: 0 {X}px; box-sizing: border-box"><span style="flex: 1; font-size: 15px; color: {t["sec"]}">{k} more</span>{sig}{glyph("chev_d", 15, 16, 2.2, 0)}</div>')
    pj = lambda name, right, o=False: (f'<div style="display: flex; align-items: center; height: 44px; padding: 0 {X}px; box-sizing: border-box">{folder(o)}<span style="flex: 1; min-width: 0; margin: 0 8px 0 12px; font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span>{right}</div>')
    many_ = lambda n: f'<span style="font-weight: 400; color: {t["sec"]}"> · {n}</span>'
    plus = glyph('plus', 18, 36, 1.9, 3)

    def computer(kind, name, state, o, projects, first=False, sig=None):
        """A row like the ones above: its badge, its name. What is under it loses the badge, then the icon; nothing is indented.
        state: (colour of its mark, word) when something isn't as usual, '' when it is online."""
        quiet = f'color: {t["sec"]}' if state else ''
        word = f'<span style="display: flex; align-items: center; gap: 6px; margin-right: 8px; font-size: 13px; color: {t["sec"]}">{arc(th, 13) if state[0] == "ring" else dot(tone(th, state[0]), 7)}{state[1]}</span>' if state else ''
        b = badge(th, 'neutral', kind)
        row_ = (f'<div style="display: flex; align-items: center; gap: 12px; height: 52px; padding: 0 {X}px; box-sizing: border-box"><span style="display: flex; flex: none; {"opacity: .55" if state else ""}">{b}</span>'
                f'<span style="flex: 1; min-width: 0; font-size: 16px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; {quiet}">{name}{"" if o else many_(len(projects))}</span>{word}{signals(th, **sig) if sig and not o else ""}{glyph("chev_d" if o else "chev_r", 15, 16, 2.2, 0 if o else 5)}</div>')
        under = ''.join(pj(p + ('' if op else many_(n)), signals(th, **sg) + plus if sg and not op else plus, op) + ''.join(conv(*c) for c in cs) for p, op, n, sg, cs in projects) if o else ''
        return f'<div style="height: {0 if first else 12}px"></div>{row_}{under}'
    if pinned == 'open':
        rest = 14 - SHOWN
        pins = title('Pinned · 14', glyph('chev_d', 15, 32, 2.2, 0)) + ''.join(conv(*c, X) for c in PINNED[:SHOWN]) + more(rest, signals(th, new=2)) + '<div style="height: 20px"></div>'
    elif pinned == 'few':
        pins = title('Pinned · 4', glyph('chev_d', 15, 32, 2.2, 0)) + ''.join(conv(*c, X) for c in PINNED[:3]) + pj('mobile-app<span style="font-weight: 400; color: ' + t['sec'] + '"> · 6</span>', signals(th, run=1) + plus) + '<div style="height: 20px"></div>'
    else:
        pins = title('Pinned' + pill, ('' if old else signals(th, ask=1, run=1, new=2)) + glyph('chev_r', 15, 32 if old else 16, 2.2, 5), r=18) + f'<div style="height: {22 if old else 20}px"></div>'
    head = (f'<div style="display: flex; align-items: center; gap: 10px; height: 44px; padding: 0 {18 if old else X}px 0 {X}px; box-sizing: border-box">{app_icon(th, 30, 8)}'
            f'<span style="flex: 1; font-size: 17px; font-weight: 700; letter-spacing: -0.01em">PocketIon</span>{gbtn(th, ic("search", 18), "Search", size=40 if old else 44)}</div>')
    n = 8
    foot = (f'<div style="position: absolute; left: 0; right: 0; bottom: 0; height: {84}px; background: {t["drawer"]}; border-top: 1px solid {t["hair"]}; box-sizing: border-box; padding: 0 {X}px; display: flex; align-items: center; gap: 12px; padding-bottom: 32px">{badge(th, "neutral", "gear")}'
            f'<span style="flex: 1; font-size: 16px; font-weight: {500 if old else 600}">Settings</span>{host(th)}</div>')
    fade = '' if old else f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 84px; height: 28px; background: linear-gradient(180deg, {rgba(t["drawer"], 0)}, {t["drawer"]})"></div>'
    if part: return part(title, pj, conv, computer, plus, glyph, many_)
    return f'''
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {t['canvas']}"></div>
  <div aria-hidden="true" style="position: absolute; left: 332px; top: 68px; width: 44px; height: 44px; border-radius: 22px; background: {t['card']}; opacity: .8"></div>
  <div aria-hidden="true" style="position: absolute; left: 230px; right: 16px; top: 220px; height: 62px; border-radius: 22px; background: {t['card']}; opacity: .8"></div>
  <div aria-hidden="true" style="position: absolute; left: 230px; right: 16px; top: 320px; height: 62px; border-radius: 22px; background: {t['card']}; opacity: .8"></div>
  <div aria-hidden="true" style="position: absolute; inset: 0; background: {t['scrim']}"></div>
  <nav aria-label="Sidebar" style="position: absolute; left: 0; top: 0; bottom: 0; width: {DW}px; background: {t['drawer']}; box-sizing: border-box; overflow: hidden; padding-top: 68px">
    {head}<div style="height: 6px"></div>{nav('neutral', 'plus', 'New conversation')}{nav('violet', 'clock', 'Automations', '2')}{nav('cyan', 'puzzle', 'Plugins')}
    <div style="height: 1px; background: {t['hair']}; margin: 6px 16px 8px"></div>
    {pins}
    {title('Projects', glyph('sort', 18, 34, 1.9, 0) + glyph('folder_plus', 19, 36, 1.9, 2))}{''.join(computer(*c[:5], first=not i or not computers[i - 1][3], sig=c[5] if len(c) > 5 else None) for i, c in enumerate(computers)) if computers else proj + ''.join(conv(*c) for c in CONVS[:n])}{fade}{foot}
  </nav>'''


# ---------------------------------------------------------------- 2 New Automation
def pick(th, text):
    t = T[th]
    return (f'<button style="height: 36px; padding: 0 12px 0 14px; border-radius: 18px; display: flex; align-items: center; gap: 6px; font-size: 15px; font-weight: 600; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box">{text}{ic("chev_d", 14, t["sec"], 2.4)}</button>')


def capsule(th, label, solid=False, off=False, h=44):
    t = T[th]
    st = f'background: {t["cta_bg"]}; color: {t["cta_fg"]}' if solid else f'background: {rgba(t["ink"], 0.07 if th == "light" else 0.11)}; color: {t["muted"] if off else t["ink"]}'
    return f'<button style="height: {h}px; padding: 0 16px; border-radius: {h // 2}px; font-size: 15px; font-weight: 600; {st}">{label}</button>'


def field(th, label, text, placeholder, lines=1, x=16, focus=False):
    t = T[th]
    body = text or f'<span style="color: {t["muted"]}">{placeholder}</span>'
    caret = f'<span aria-hidden="true" style="display: inline-block; width: 2px; height: 19px; border-radius: 1px; background: {tone(th, "blue")}; vertical-align: -4px; margin-right: 1px"></span>' if focus else ''
    lab = f'<span style="font-size: 12px; line-height: 16px; color: {t["sec"]}">{label}</span>' if label else ''
    return (f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {rgba(t["ink"], 0.28) if focus else t["hair"]}; padding: 11px {x - 1}px 12px; box-sizing: border-box; display: flex; flex-direction: column; gap: 4px">'
            f'{lab}<span style="font-size: 16px; line-height: 22px; min-height: {22 * lines}px">{caret}{body}</span></div>')


def new_auto(th, old=False, filled=False):
    t = T[th]
    x = 14 if old else 16
    head = (f'<div style="display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; min-height: {40 if old else 44}px"><span style="justify-self: start">{capsule(th, "Cancel", h=40 if old else 44)}</span>'
            f'<h2 style="margin: 0; font-size: 17px; font-weight: 600">{"Edit" if filled else "New"} Automation</h2><span style="justify-self: end">{capsule(th, "Save" if filled else "Create", solid=filled, off=not filled, h=40 if old else 44)}</span></div>')
    prompt = 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only.' if filled else ''
    ask = 'What should the agent do on each run?'
    when = f'{pick(th, "Every day")}<span style="font-size: 15px; color: {t["sec"]}">at</span>{pick(th, "2:00 AM" if filled else "9:00 AM")}<span style="font-size: 13px; color: {t["sec"]}">GMT+8</span>'
    if old:
        clock = f'<div style="display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600">{ic("clock", 19)}Scheduled</div>'
        inner = (field(th, 'Name', '', 'Untitled', x=15)
                 + box(th, [row(th, badge(th, 'emerald', 'laptop'), 'This computer', value='MacBook Pro', arrow=False), row(th, badge(th, 'neutral', 'sparkle'), 'Model', value='Quill 4 Pro'),
                            row(th, badge(th, 'neutral', 'folder'), 'Project', value='This computer')])
                 + note(th, 'Uses your local files and tools. Schedules only.', 4) + sec(th, 'Trigger', old=True)
                 + f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; padding: 14px 16px; display: flex; flex-direction: column; gap: 12px">{clock}<div style="display: flex; align-items: center; gap: 8px">{when}</div></div>'
                 + field(th, 'Instructions', '', ask, 3, 15) + note(th, 'Each run opens a new conversation.', 4))
        col = f'<div style="display: flex; flex-direction: column; gap: 14px">{inner}</div>'
    else:
        name = (f'<div style="display: flex; align-items: center; gap: 12px; min-height: 52px; padding: 0 16px; box-sizing: border-box">{badge(th, "neutral", "pencil")}<span style="font-size: 16px; font-weight: 600; flex: 1">Name</span>'
                f'<span style="font-size: 15px; color: {t["sec" if filled else "muted"]}">{"Nightly dependency audit" if filled else "Optional"}</span></div>')
        inner = (part(sec(th, 'Instructions'), field(th, '', prompt, ask, 3, focus=not filled))
                 + part(sec(th, 'Schedule'), f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; padding: 11px 15px; display: flex; align-items: center; gap: 8px">{when}</div>')
                 + part(sec(th, 'Options'), box(th, [row(th, badge(th, 'neutral', 'sparkle'), 'Model', value='Quill 4 Pro'), row(th, badge(th, 'neutral', 'folder'), 'Project', value='ledger-svc' if filled else 'None'), name]),
                        note(th, 'Runs on MacBook Pro with your files and tools, each time in a new conversation. Anything that needs approval is denied and marked Needs review.')))
        col = f'<div style="display: flex; flex-direction: column; gap: 20px; margin-top: 4px">{inner}</div>'
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}"></div>'
            f'<section aria-label="{"Edit" if filled else "New"} Automation" style="position: absolute; left: 0; right: 0; top: 62px; bottom: 0; border-radius: 36px 36px 0 0; background: {t["canvas"]}; padding: 8px {x}px 0; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px">'
            + (f'<span aria-hidden="true" style="position: absolute; left: 50%; top: 6px; margin-left: -18px; width: 36px; height: 5px; border-radius: 3px; background: {t["muted"]}; opacity: .5"></span>' if old else '') + f'<div style="height: 4px"></div>{head}{col}</section>')


# ---------------------------------------------------------------- 3 Automations
AUTOS = [('Nightly dependency audit', 'ledger-svc', 'Daily at 02:00', 'Flash'), ('Standup summary', '', 'Weekdays at 09:30', 'Flash')]
chip_ = lambda th, text, on=False, h=32, lead='', tail='': (f'<span style="height: {h}px; padding: 0 12px; border-radius: {h // 2}px; display: inline-flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 600; white-space: nowrap; box-sizing: border-box; '
                                                             + (f'background: {T[th]["ink"]}; color: {T[th]["canvas"]}' if on else f'background: {T[th]["well"]}; border: 1px solid {T[th]["hair"]}') + f'">{lead}{text}{tail}</span>')


def automations(th, old=False, paused=False):
    t = T[th]
    clk = badge(th, 'violet', 'clock')
    ask = field(th, 'Create with Prompt', '', 'Every weekday at 9, summarize…', x=15 if old else 16)
    if old:
        rows = [row(th, clk, a, ' · '.join([p or 'This Computer', w_, m])) for a, p, w_, m in AUTOS]
        chips = (f'<div style="display: flex; align-items: center; gap: 8px">{chip_(th, "All", True)}{chip_(th, "Scheduled")}{chip_(th, "Paused")}'
                 f'{chip_(th, "MacBook Pro", h=27, lead=ic("laptop", 14, sw=2), tail=ic("chev_d", 12, sw=2.4))}</div>')
        return (bar(th, True, ic('sidebar', 21), '', gbtn(th, ic('plus', 21, sw=2), 'New Automation'), 'Open sidebar') + big_title(th, 'Automations')
                + column(170, chips + ask + part(sec(th, 'Scheduled · 2', f'<span style="font-weight: 400">Running on MacBook Pro</span>', old=True), box(th, rows), gap=10), gap=14))
    rows = [row(th, clk, a, ' · '.join([w_] + ([p] if p else []) + [m])) for a, p, w_, m in AUTOS]
    extra = ''
    chips = ''
    if paused:
        chips = f'<div style="display: flex; align-items: center; gap: 8px">{chip_(th, "All", True)}{chip_(th, "Scheduled")}{chip_(th, "Paused")}</div>'
        res = f'<button style="height: 36px; padding: 0 16px; border-radius: 18px; background: {rgba(t["ink"], 0.07 if th == "light" else 0.11)}; font-size: 15px; font-weight: 600">Resume</button>'
        extra = part(sec(th, 'Paused · 1'), box(th, [row(th, badge(th, 'neutral', 'clock'), 'Bundle size watch', 'Weekdays at 08:00 · web-console', arrow=False, trail=res)]))
    return (bar(th, False, ic('sidebar', 21), 'Automations', gbtn(th, ic('plus', 21, sw=2), 'New Automation'), 'Open sidebar')
            + column(128, chips + ask + part(sec(th, 'Scheduled · 2', host(th, menu=True)), box(th, rows)) + extra, gap=20))


# ---------------------------------------------------------------- 4 Plugins
PLUGS = [('Browser tools', 'Opens pages, reads the console and takes screenshots while you debug.', True),
         ('Postgres', 'Reads schemas and runs queries against a local or a staging database.', True),
         ('Release notes', 'Turns merged pull requests into notes for the next version.', True),
         ('Docs search', 'Looks up library docs for the versions in your lockfile.', False)]


def plugins(th, old=False):
    t = T[th]
    pz = badge(th, 'cyan', 'puzzle')
    em = tone(th, 'emerald', True)

    def on(o):
        c = em if o else t['sec']
        return f'<span style="height: 26px; padding: 0 11px; border-radius: 13px; display: flex; align-items: center; font-size: 13px; font-weight: 600; color: {c}; background: {rgba(tone(th, "emerald"), 0.14) if o else t["well"]}; border: 1px solid {rgba(tone(th, "emerald"), 0.24) if o else t["hair"]}; box-sizing: border-box">{"On" if o else "Off"}</span>'
    if old:
        r = [row(th, pz, a, b, arrow=False, trail=on(o)) for a, b, o in PLUGS]
        back = f'<span style="width: 41px; height: 41px; border-radius: 21px; display: flex; align-items: center; justify-content: center; flex: none; {glass(th)}">{ic("back", 19, sw=2.2)}</span>'
        head = f'<header style="position: absolute; left: 11px; right: 11px; top: 66px; height: 45px; display: flex; align-items: center; justify-content: space-between; z-index: 3">{back}{gbtn(th, ic("refresh", 19), "Refresh", size=45)}</header>'
        info = f'<div style="display: flex; gap: 8px; padding: 0 5px; font-size: 12px; line-height: 15px; color: {t["sec"]}"><span style="flex: none; padding-top: 1px">{ic("info", 14, sw=2) if "info" in S else ""}</span><span>Showing installed plugins on MacBook Pro. Installing from Marketplace stays in Antigravity Desktop.</span></div>'
        find = f'<div style="height: 42px; border-radius: 21px; background: {t["card"]}; border: 1px solid {t["hair"]}; display: flex; align-items: center; gap: 8px; padding: 0 14px; font-size: 15px; color: {t["muted"]}; box-sizing: border-box">{ic("search", 17, t["sec"])}Search plugins…</div>'
        return (head + big_title(th, 'Plugins', 122)
                + column(168, find + info + part(sec(th, 'Installed plugins', old=True), box(th, r), gap=10) + part(sec(th, 'Built-in plugins', old=True), box(th, [row(th, pz, 'Background agents', 'Runs long tasks next to your conversation.', arrow=False, trail=on(True))]), gap=10)
                         + part(sec(th, 'Custom agents', old=True), box(th, [row(th, badge(th, 'blue', 'chip' if 'chip' in F_KEYS else 'sparkle'), 'reviewer', 'Custom agent', arrow=False)]), gap=10)
                         + note(th, 'Read-only view of plugins installed on Antigravity Desktop. Switching plugins, installing from Marketplace, editing rules or SKILL.md, and entering API keys stay in Antigravity Desktop → Plugins.', 4), gap=14))
    r = [row(th, pz if o else badge(th, 'neutral', 'puzzle'), a, b, arrow=False, lines=2, value='' if o else 'Off') for a, b, o in PLUGS]
    return (bar(th, False, ic('back', 20, sw=2.2), 'Plugins', gbtn(th, ic('refresh', 19), 'Refresh'))
            + column(128, part(sec(th, 'Installed'), box(th, r)) + part(sec(th, 'Built-in'), box(th, [row(th, pz, 'Background agents', 'Runs long tasks next to your conversation.', arrow=False)]))
                     + part(sec(th, 'Custom agents'), box(th, [row(th, badge(th, 'blue', 'chip' if 'chip' in F_KEYS else 'sparkle'), 'reviewer', arrow=False)]))
                     + note(th, 'These come from MacBook Pro. Add plugins or change them in Antigravity on that computer.')))


# ---------------------------------------------------------------- 5 Settings
def settings(th, old=False, update=False):
    t = T[th]
    em = tone(th, 'emerald', True)
    r = lambda tn, g, a, v='', sub='', **k: row(th, badge(th, tn, g), a, sub, v, **k)
    online = f'<span style="display: inline-flex; align-items: center; gap: 6px">{dot(tone(th, "emerald"), 7)}MacBook Pro · Online</span>'
    star = 'star' if 'star' in F_KEYS else 'bolt'
    mark_ = f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex: none">{mark(16, t["ink"], 2)}</span>'
    groups = [('Preferences', [r('violet', 'contrast' if 'contrast' in F_KEYS else 'gear', 'Appearance', 'Light' if th == 'light' else 'Dark'), r('cyan', 'globe', 'Language', 'English'), r('coral', 'bell', 'Notifications &amp; live progress', 'On')]),
              ('Agent', [r('blue', 'shield_check', 'Permissions', 'Auto'), r('blue', 'queue', 'Mid-turn messages', 'Queue')]),
              ('System', [r('emerald', 'laptop', 'Hosts &amp; Connection', sub=online),
                          r('neutral', 'info', 'Versions', sub='Antigravity 2.42.0 · app 1.8.2 (4812)', trail=val(th, 'Compatible', tone(th, 'emerald'), 600)) if old else r('neutral', 'info', 'Versions', sub='Antigravity 2.36.2', trail=val(th, 'Update', tone(th, 'amber', True), 600)) if update else r('neutral', 'info', 'Versions', 'Compatible', sub='Antigravity 2.42.0')]),
              ('Help &amp; about', [r('cyan', 'chat', 'Feedback', '/feedback' if old else ''), r('amber', star, 'Rate PocketIon'), row(th, mark_, 'About PocketIon', value='v1.8.2')])]
    scan = (f'<button style="height: 40px; padding: 0 14px 0 11px; border-radius: 20px; display: flex; align-items: center; gap: 6px; font-size: 15px; font-weight: 600; color: {tone(th, "blue", True)}; background: {rgba(tone(th, "blue"), 0.16)}; border: 1px solid {rgba(tone(th, "blue"), 0.24)}; box-sizing: border-box">{ic("qr", 17, sw=2)}Scan QR</button>') if old else ''
    secs = ''.join(part(sec(th, a, old=old), box(th, rs), gap=10 if old else 8) for a, rs in groups)
    foot = f'<p style="margin: 0; text-align: center; font-size: 12px; color: {t["sec"]}">Independent client for Antigravity · not affiliated with Google</p>'
    return bar(th, old, ic('back', 20, sw=2.2), 'Settings', scan) + column(121 if old else 128, secs + foot, gap=14 if old else 20)


# ---------------------------------------------------------------- 6 Search
FOUND = [('Rate limiter for transfers', 'ledger-svc', 'task', '4m', 'Idle · 412 steps', ''), ('Fix the flaky settlement test', 'ledger-svc', 'new', '12m', 'New reply · 188 steps', 'New reply'),
         ('Upgrade to Go 1.25', 'ledger-svc', '', '38m', 'Idle · 96 steps', ''), ('Dark mode for the settings page', 'web-console', 'ask', '1h', 'Needs approval · 141 steps', 'Needs approval'),
         ('Webhook signatures and docs', 'ledger-svc', '', '1h', 'Idle · 305 steps', ''), ('Load test on staging', 'ledger-svc', '', '1h', 'Idle · 58 steps', ''),
         ('Bundle size regression on main', 'web-console', '', '2h', 'Idle · 820 steps', ''), ('Verify the settlement batches', 'ledger-svc', 'new', '3h', 'New reply · 233 steps', 'New reply'),
         ('Nightly audit follow-up', 'ledger-svc', '', '3h', 'Idle · 77 steps', ''), ('Release checklist', 'ledger-svc', '', '3h', 'Idle · 49 steps', ''), ('Token refresh after sleep', 'web-console', '', '4h', 'Idle · 127 steps', '')]


def search(th, old=False):
    if not old:
        import v2_popups
        return v2_popups.search(th)
    t = T[th]
    M = {'task': lambda: raw(TERM, 17, t['sec']), 'new': lambda: dot(tone(th, 'emerald'), 9, 'New reply'), 'ask': lambda: dot(tone(th, 'amber'), 9, 'Needs approval')}
    rows = []
    for a, p, st, tm, o, word in FOUND:
        lead = f'<span style="width: 18px; display: flex; justify-content: center; flex: none">{M[st]() if st else ic("chat_o", 17, t["muted"])}</span>'
        rows.append(f'<div style="display: flex; align-items: center; gap: 12px; min-height: 62px; padding: 0 16px">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; line-height: 21px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{a}</span>'
                    f'<span style="font-size: 13px; line-height: 18px; color: {t["sec"]}">{p} · {o}</span></span><span style="font-size: 13px; color: {t["sec"]}">{tm}</span></div>')
    top = (f'<div style="display: flex; align-items: center; gap: 10px"><div style="flex: 1; height: 44px; border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; display: flex; align-items: center; gap: 10px; padding: 0 15px; font-size: 16px; color: {t["muted"]}; box-sizing: border-box">{ic("search", 18, t["sec"])}Search chats &amp; projects</div>'
           f'{gbtn(th, ic("close", 17, sw=2.4), "Close")}</div>')
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}"></div>'
            f'<section aria-label="Search" style="position: absolute; left: 0; right: 0; top: 62px; bottom: 0; border-radius: 36px 36px 0 0; background: {t["canvas"]}; padding: 16px 16px 0; box-sizing: border-box; overflow: hidden; display: flex; flex-direction: column; gap: 14px">'
            f'<span aria-hidden="true" style="position: absolute; left: 50%; top: 6px; margin-left: -18px; width: 36px; height: 5px; border-radius: 3px; background: {t["muted"]}; opacity: .5"></span>{top}{part(sec(th, "Recent", old=True), box(th, rows, 46))}</section>')


# ---------------------------------------------------------------- 7 Add Context
def context(th, old=False):
    t = T[th]
    p = 14 if old else 16

    def tile(tn, g, a, b):
        s = f'<span style="font-size: 12px; line-height: 16px; color: {t["sec"]}; white-space: nowrap">{b}</span>' if old else ''
        return (f'<div style="flex: 1; display: flex; align-items: center; gap: {10 if old else 12}px; height: {58 if old else 52}px; padding: 0 {12 if old else 15}px; border-radius: 22px; {lg_card(th)}; box-sizing: border-box">{badge(th, tn, g)}'
                f'<span style="display: flex; flex-direction: column"><span style="font-size: {15 if old else 16}px; font-weight: 600; white-space: nowrap">{a}</span>{s}</span></div>')
    r = lambda tn, g, a, b, **k: row(th, badge(th, tn, g), a, b, h=56, **k)
    code = f'<span style="height: 30px; padding: 0 11px; border-radius: 15px; background: {t["well"]}; font-size: 13px; font-weight: 600; display: flex; align-items: center; {MONO}">/browser</span>'
    rows = [r('violet', 'doc', 'Files', 'Browse workspace files'), r('neutral', 'folder', 'Folder', 'Attach a workspace directory'), r('blue', 'at', 'Mentions', 'Rules, conversations &amp; plugins'),
            r('cyan', 'slash' if 'slash' in F_KEYS else 'bolt', 'Actions', 'Commands, skills &amp; workflows'),
            r('emerald', 'globe', 'Browser', 'Browser workflow agent', arrow=False, trail=code) if old else r('emerald', 'globe', 'Browser', 'Adds /browser to your message', arrow=False)]
    hc = (f'<span style="height: 26px; padding: 0 10px; border-radius: 13px; border: 1px solid {t["hair2"]}; display: flex; align-items: center; gap: 6px; font-size: 13px; color: {t["ink"]}">{dot(tone(th, "emerald"), 7)}MacBook Pro</span>' if old else host(th))
    head = (f'<div style="display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; min-height: 44px"><span></span><h2 style="margin: 0; font-size: 17px; font-weight: 600">Add Context</h2>'
            f'<span style="justify-self: end; margin-right: 4px">{gbtn(th, ic("close", 17, sw=2.4), "Close", size=40, nested=True)}</span></div>') if old else sheet_top(th, 'ios', 'Add Context')
    inner = (head + f'<div style="display: flex; gap: {10 if old else 8}px; {"" if old else "margin-top: -8px"}">{tile("coral", "photo", "Photos", "Photo Library")}{tile("cyan", "clip", "Device Files", "PDF, doc, media")}</div>'
             + part(sec(th, 'Workspace &amp; tools', hc, old=old), box(th, rows, glassy=True)) + part(sec(th, 'New conversations', old=old), box(th, [row(th, badge(th, 'blue', 'shield_check'), 'Permission', value='Auto')], glassy=True)))
    if old:
        inner = inner.replace('padding: 10px 16px', 'padding: 10px 16px 10px 14px').replace('padding: 0 16px', 'padding: 0 16px 0 14px')
    pos = f'top: 236px; bottom: 8px' if old else 'bottom: 8px'
    return (behind(th) + f'<section aria-label="Add Context" style="position: absolute; left: 8px; right: 8px; {pos}; border-radius: {40 if old else 44}px; {lg_sheet(th)}; padding: {14 if old else 16}px {p - 1}px {20 if not old else 0}px; box-sizing: border-box; display: flex; flex-direction: column; gap: {12 if old else 20}px; overflow: hidden">'
            + (f'<span aria-hidden="true" style="position: absolute; left: 50%; top: 6px; margin-left: -18px; width: 36px; height: 5px; border-radius: 3px; background: {t["muted"]}; opacity: .5"></span>' if old else '') + f'{inner}</section>')


def behind(th):
    """Home, quiet, behind a sheet."""
    t = T[th]
    cards = ''.join(f'<div style="position: absolute; left: 16px; right: 16px; top: {y}px; height: 62px; border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; box-sizing: border-box"></div>' for y in (230, 330))
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0">{mist(th)}<div style="position: absolute; left: 16px; right: 16px; top: 68px; height: 44px; display: flex; align-items: center; justify-content: space-between">'
            f'{home_btn(th)}{gpill(th, dot(tone(th, "emerald"), 8) + "MacBook Pro" + ic("chev_d", 14, t["sec"], 2.4), "Host", h=44, pad="0 16px", fs=15, extra="gap: 8px;")}{gbtn(th, ic("search", 20), "Search")}</div>'
            f'{hello(th, top=128)}{cards}'
            f'<div style="position: absolute; inset: 0; background: {t["scrim"]}"></div></div>')


# ---------------------------------------------------------------- 8 where this conversation runs  ·  9 the ••• menu
BRANCH, PATH = 'feat/transfer-rate-limiter-with-redis-fallback', '~/Documents/code/ledger-svc'


def chat(th, old, menu=False):
    t = T[th]
    x = 14 if old else 16
    br = f'<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" style="flex: none">{S["branch"]}</svg>'
    mid = (f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: flex-start; gap: 2px"><span style="font-size: 16px; line-height: 20px; font-weight: 600; white-space: nowrap">Rate limiter for transfers</span>'
           f'<span style="max-width: 100%; box-sizing: border-box; height: 20px; padding: 0 8px; border-radius: 10px; border: 1px solid {t["hair"]}; background: {t["well"]}; display: flex; align-items: center; gap: 4px; font-size: 12px; color: {t["sec"]}; white-space: nowrap; overflow: hidden">ledger-svc · {br}<span style="overflow: hidden; text-overflow: ellipsis">{BRANCH}</span>{ic("chev_d", 11, t["sec"], 2.6)}</span></span>')
    p = lambda s: f'<p style="margin: 0; font-size: 17px; line-height: 24px">{s}</p>'
    q = lambda s: f'<p style="margin: 0; font-size: 15px; line-height: 20px; color: {t["sec"]}">{s}</p>'
    body = (q('Worked for 12m · 6 files') + p('The limiter now falls back to an in-memory bucket when Redis is away, and logs once per minute instead of on every request.')
            + p('Load test at 2,000 requests per second: p99 is 8 ms, no dropped transfers. The pull request is ready for review.') + q('Worked for 40s · 1 command') + p('CI is green on all twelve checks.'))
    comp = (f'<div style="position: absolute; left: {12 if old else 16}px; right: {12 if old else 16}px; bottom: 42px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 16px; color: {t["muted"]}">Reply…</span><span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>')
    return (f'<header style="position: absolute; left: {x}px; right: {x}px; top: 68px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic("back", 20, sw=2.2), "Back")}{mid}{gbtn(th, ic("more", 20), "More")}</header>'
            f'<div style="position: absolute; left: 16px; right: 16px; top: 134px; display: flex; flex-direction: column; gap: 14px; ">{body}</div>{comp}')


def location(th, old=False):
    if not old:
        import v2_popups
        return v2_popups.location(th)
    t = T[th]
    up = '#222326' if th == 'dark' else t['card']
    ico = lambda n: f'<span style="width: 20px; height: 20px; flex: none; color: {t["sec"]}; display: flex; align-items: center; justify-content: center">{ic(n, 19)}</span>'
    st = f'<span style="display: flex; align-items: center; gap: 6px; font-size: 12px; line-height: 16px; color: {tone(th, "emerald", True)}">{dot(tone(th, "emerald"), 7)}Online · This computer</span>'
    r = lambda i, a, b, py=10: f'<div style="display: flex; gap: 12px; padding: {py}px 14px; align-items: flex-start">{i}<span style="display: flex; flex-direction: column; gap: 2px; min-width: 0">{a}{b}</span></div>'
    nm = lambda s: f'<span style="font-size: 15px; line-height: 20px; font-weight: 600">{s}</span>'
    inner = (r(ico('laptop'), nm('MacBook Pro'), st) + r(ico('folder'), nm('ledger-svc'), f'<span style="{MONO}; font-size: 12px; line-height: 15px; color: {t["sec"]}">~/Documents/<br>code/ledger-svc</span>')
             + r(ico('branch'), f'<span style="{MONO}; font-size: 13px; line-height: 20px">feat/transfer-…s-fallback</span>', '')
             + f'<div style="height: 1px; background: {t["hair"]}; margin: 4px 0 0"></div><div style="display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 14px; font-size: 15px">{ico("copy")}Copy path</div>')
    w, x = 288, 60
    return (chat(th, old) + f'<div aria-hidden="true" style="position: absolute; left: 190px; top: 116px; width: 16px; height: 16px; transform: rotate(45deg); background: {up}; z-index: 5; box-shadow: 0 0 0 1px {t["hair"]}"></div>'
            f'<section aria-label="Where this runs" style="position: absolute; left: {x}px; top: 122px; width: {w}px; z-index: 6; border-radius: 26px; background: {up}; box-shadow: 0 0 0 1px {t["hair"]}, 0 16px 44px rgba(12,13,16,{0.16 if th == "light" else 0.5}); padding: 4px 0; overflow: hidden">{inner}</section>')


def more(th, old=False):
    t = T[th]
    up = '#222326' if th == 'dark' else t['card']
    red = tone(th, 'coral', True)
    it = {'art': ('Artifacts', S['diff']), 'pin': ('Pin', PIN), 'ren': ('Rename', S['edit']), 'fork': ('Fork', S['branch']), 'task': ('Background tasks', TERM), 'copy': ('Copy ID', S['copy']), 'arc': ('Archive', BOX_), 'del': ('Delete', S['trash'])}
    groups = [['art'], ['pin'], ['ren', 'fork'], ['task', 'copy'], ['arc', 'del']] if old else [['art', 'task'], ['pin', 'ren', 'fork', 'copy'], ['arc', 'del']]
    html = ''
    for i, g in enumerate(groups):
        html += f'<div style="height: 1px; background: {t["hair2"]}; margin: 10px 24px"></div>' if i else ''
        for k in g:
            c = red if k == 'del' else t['ink']
            tail = ic('chev_r', 15, t['ink'], 2.2) if k == 'fork' else ''
            html += f'<div style="display: flex; align-items: center; gap: 15px; height: 42px; padding: 0 28px; color: {c}; font-size: 17px">{raw(it[k][1], 20, c)}<span style="flex: 1; white-space: nowrap">{it[k][0]}</span>{tail}</div>'
    return chat(th, old) + (f'<section role="menu" style="position: absolute; right: {14 if old else 16}px; top: 62px; width: 250px; border-radius: 32px; padding: 12px 0; z-index: 6; background: {up}; box-shadow: 0 0 0 1px {t["hair"]}, 0 16px 44px rgba(12,13,16,{0.18 if th == "light" else 0.5})">{html}</section>')


# ---------------------------------------------------------------- 10 one automation
ASK = 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only and summarize the rest.'
RUNS = [('ok', '22h ago', 'No vulnerable modules · 2 patch bumps', ''), ('ask', '2d ago', 'PR for one patch bump waiting', 'Needs review'), ('bad', '3d ago', 'Google sign-in expired', 'Failed')]


def detail(th, old=False):
    """The page's own title stays under the bar: an automation's name can be long. Edit is one button."""
    t = T[th]
    play = '<path d="M7 5.5v13l11-6.5z"/>'
    sw = (f'<span role="switch" aria-checked="true" aria-label="Active" style="width: 64px; height: 28px; border-radius: 14px; background: #34C759; position: relative; flex: none"><span style="position: absolute; right: 2px; top: 2px; width: 39px; height: 24px; border-radius: 12px; background: #FFFFFF; box-shadow: 0 1px 3px rgba(0,0,0,.18)"></span></span>')
    run = f'<button style="height: 44px; padding: 0 20px 0 18px; border-radius: 22px; display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600; background: {t["cta_bg"]}; color: {t["cta_fg"]}">{raw(play, 18, "currentColor", 2)}Run Now</button>'
    ctl = f'<div style="display: flex; align-items: center; justify-content: space-between; height: 44px"><span style="display: flex; align-items: center; gap: 10px; font-size: 15px; font-weight: 600">{sw}Active</span>{run}</div>'
    mk = lambda st: f'<span style="width: 34px; display: flex; justify-content: center; flex: none">' + {'ok': lambda: ic('check', 18, tone(th, 'emerald'), 2.2), 'ask': lambda: dot(tone(th, 'amber'), 9, 'Needs review'), 'bad': lambda: ic('close', 18, tone(th, 'coral'), 2.2)}[st]() + '</span>'
    retry = f'<button style="height: 36px; padding: 0 16px; border-radius: 18px; background: {rgba(t["ink"], 0.07 if th == "light" else 0.11)}; font-size: 15px; font-weight: 600">Retry</button>'
    word = lambda w, st: f' · <span style="color: {tone(th, "amber" if st == "ask" else "coral", True)}">{w}</span>' if w and not old else ''
    runs = [row(th, mk(st), a + word(w, st), b, arrow=st != 'bad', trail=retry if st == 'bad' else '') for st, a, b, w in RUNS]
    clk, ag = badge(th, 'neutral', 'clock'), badge(th, 'neutral', 'sparkle')
    link = lambda s_: f'<span style="font-weight: 400">{s_}</span>'
    ask = f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; padding: 13px 15px; box-sizing: border-box; font-size: 15px; line-height: 22px; color: {t["body"]}">{ASK}</div>'
    if old:
        back = f'<span style="width: 41px; height: 41px; border-radius: 21px; display: flex; align-items: center; justify-content: center; flex: none; {glass(th)}">{ic("back", 19, sw=2.2)}</span>'
        head = (f'<header style="position: absolute; left: 11px; right: 10px; top: 66px; height: 45px; display: flex; align-items: center; justify-content: space-between; z-index: 3">{back}'
                f'<span style="display: flex; gap: 6px">{gbtn(th, ic("edit", 19), "Edit", size=45)}{gbtn(th, ic("more", 20), "More", size=45)}</span></header>')
        body = (f'<h1 style="margin: 0; font-size: 28px; line-height: 34px; font-weight: 700; letter-spacing: -0.01em">Nightly dependency audit</h1>' + ctl
                + box(th, [row(th, clk, 'Daily at 2:00 AM', 'Schedule'), row(th, ag, 'Flash · ledger-svc', 'Agent')])
                + note(th, 'Next run Tonight, 2:00 AM (GMT+8:00)') + part(sec(th, 'Instructions', link('Edit')), ask) + part(sec(th, 'Runs · 3', link('All runs')), box(th, runs)))
        return head + column(120, body, gap=12)
    head = (f'<header style="position: absolute; left: 16px; right: 16px; top: 68px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">{gbtn(th, ic("back", 20, sw=2.2), "Back")}'
            f'<span style="display: flex; gap: 8px">{gbtn(th, ic("edit", 19), "Edit")}{gbtn(th, ic("more", 20), "More")}</span></header>')
    top = f'<div style="display: flex; flex-direction: column; gap: 12px"><h1 style="margin: 0; font-size: 28px; line-height: 34px; font-weight: 700; letter-spacing: -0.01em">Nightly dependency audit</h1>{ctl}</div>'
    facts = box(th, [row(th, clk, 'Daily at 2:00 AM', 'Next run tonight, 2:00 AM (GMT+8)', arrow=False), row(th, ag, 'Flash · ledger-svc', 'Runs on MacBook Pro', arrow=False)])
    return head + column(124, top + facts + part(sec(th, 'Instructions'), ask) + part(sec(th, 'Runs · 3'), box(th, runs)), gap=20)


PAGES = {'drawer': drawer, 'new-auto': new_auto, 'automations': automations, 'plugins': plugins, 'settings': settings, 'search': search, 'context': context, 'location': location, 'menu': more, 'detail': detail}


# ================================================================ Android: the same content, Material's distances
AW, AH = 412, 915
AF = 'Roboto, Inter, system-ui, sans-serif'
# One theme at a time: android('light') draws what follows in light, android('dark') goes back. The surfaces are the app's own (AntigravityTheme.kt).
ANDROID = {'dark': dict(AT='dark', TD=T['dark'], A_CARD='#1B1C1E', A_LOW='#17181A', A_HIGH='#222326', A_ON='#2E3033', A_SCRIM='rgba(0,0,0,0.55)'),
           'light': dict(AT='light', TD=T['light'], A_CARD='#FFFFFF', A_LOW='#F9FAFB', A_HIGH='#EAECEF', A_ON='#E4E7EC', A_SCRIM='rgba(0,0,0,0.32)')}


def android(th):
    globals().update(ANDROID[th])


android('dark')



def a_btn(name, label, size=24):
    return f'<button aria-label="{label}" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center; flex: none">{ic(name, size, TD["ink"], 2)}</button>'


def a_bar(left, title, right=''):
    """Small top app bar: icon at 16, title at 56 next to it, action ends 16 from the edge."""
    return (f'<header style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px; z-index: 3">{left}'
            f'<span style="flex: 1; font-size: 22px; line-height: 28px">{title}</span>{right}</header>')


def a_sec(text, right=''):
    return f'<div style="display: flex; align-items: center; justify-content: space-between; min-height: 20px; font-size: 14px; font-weight: 500; color: {TD["sec"]}"><span>{text}</span>{right}</div>'


def a_tile(tn, g):
    bg = rgba(tone(AT, tn), 0.16) if tn != 'neutral' else A_HIGH
    return f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {bg}; display: flex; align-items: center; justify-content: center; flex: none">{fi(g, 20, tone(AT, tn))}</span>'


def a_row(lead, title, sub='', value='', arrow=True, lines=1, trail=''):
    clamp = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis' if lines == 1 else f'display: -webkit-box; -webkit-line-clamp: {lines}; -webkit-box-orient: vertical; overflow: hidden'
    s = f'<span style="font-size: 14px; line-height: 20px; color: {TD["sec"]}; {clamp}">{sub}</span>' if sub else ''
    v = f'<span style="font-size: 14px; color: {TD["sec"]}; white-space: nowrap">{value}</span>' if value else ''
    return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: {72 if sub else 56}px; padding: {"12px" if lines > 1 else "0"} 16px; box-sizing: border-box; background: {A_CARD}">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; line-height: 24px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{s}</span>{v}{trail}'
            + (f'<span style="margin-right: -6px; display: flex">{ic("chev_r", 20, TD["muted"], 2)}</span>' if arrow else '') + '</div>')


def a_card(rows):
    """Segmented rows: 2 apart, 20 at the ends and 4 between."""
    n = len(rows)
    r = lambda i: f'{20 if i == 0 else 4}px {20 if i == 0 else 4}px {20 if i == n - 1 else 4}px {20 if i == n - 1 else 4}px'
    return '<div style="display: flex; flex-direction: column; gap: 2px">' + ''.join(f'<div style="border-radius: {r(i)}; overflow: hidden">{x}</div>' for i, x in enumerate(rows)) + '</div>'


def a_col(top, inner, gap=20):
    return f'<div style="position: absolute; left: 16px; right: 16px; top: {top}px; display: flex; flex-direction: column; gap: {gap}px">{inner}</div>'


a_note = lambda s: f'<p style="margin: 0; font-size: 14px; line-height: 20px; color: {TD["sec"]}">{s}</p>'
a_host = lambda menu=False: f'<span style="display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 400">{dot(tone(AT, "emerald"), 7)}MacBook Pro' + (f'<span style="margin-right: -4px; display: flex">{ic("chev_d", 18, TD["sec"], 2)}</span>' if menu else '') + '</span>'


def a_field(label, text, placeholder, lines=1, focus=False):
    b = f'2px solid {tone(AT, "blue")}' if focus else f'1px solid {rgba(TD["ink"], 0.28)}'
    p = 15 if focus else 16
    lab = f'<span style="position: absolute; left: 12px; top: -8px; padding: 0 4px; background: {A_LOW}; font-size: 12px; line-height: 16px; color: {tone(AT, "blue") if focus else TD["sec"]}">{label}</span>' if label else ''
    return f'<div style="position: relative; border-radius: 12px; border: {b}; padding: {p}px; box-sizing: border-box; font-size: 16px; line-height: 24px; min-height: {32 + 24 * lines}px">{lab}{text or f"""<span style="color: {TD["muted"]}">{placeholder}</span>"""}</div>'


def and_drawer(pinned='shut', computers=None, part=None, th=None):
    """Material navigation drawer: icons at 28, every name at 64, everything on the right ends 28 from the edge."""
    AT = th or globals()['AT']
    t = T[AT]
    nav = lambda tn, g, label, n='': (f'<div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 28px"><span style="width: 24px; display: flex; justify-content: center">{fi(g, 22, tone(AT, tn))}</span>'
                                      f'<span style="flex: 1; font-size: 16px; font-weight: 500">{label}</span><span style="font-size: 14px; color: {t["sec"]}">{n}</span></div>')
    small = lambda name, size, off, w=40: f'<span style="width: {w}px; height: 40px; display: flex; align-items: center; justify-content: flex-end; color: {t["sec"]}"><span style="display: flex; margin-right: {-off}px">{ic(name, size, sw=1.9)}</span></span>'
    title = lambda s, r: f'<div style="display: flex; align-items: center; height: 40px; padding: 0 28px"><span style="flex: 1; font-size: 14px; font-weight: 500; color: {t["sec"]}">{s}</span>{r}</div>'

    def conv(a, st, tm, on=False, left=64):
        mk = {'task': raw(TERM, 18, t['sec']), 'new': dot(tone(AT, 'emerald'), 8, 'New reply'), 'run': arc(AT, 16), 'ask': dot(tone(AT, 'amber'), 8, 'Needs you')}.get(st) or f'<span style="font-size: 14px; color: {t["sec"]}">{tm}</span>'
        bg = f'<span aria-hidden="true" style="position: absolute; left: 12px; right: 12px; top: 0; bottom: 0; border-radius: 24px; background: {rgba(tone(AT, "blue"), 0.16)}"></span>' if on else ''
        return (f'<div style="position: relative; display: flex; align-items: center; gap: 10px; height: 48px; padding: 0 28px 0 {left}px">{bg}<span style="position: relative; flex: 1; min-width: 0; font-size: 16px; font-weight: {500 if st == "new" or on else 400}; color: {t["ink"] if st == "new" or on else t["body"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{a}</span>'
                f'<span style="position: relative; display: flex">{mk}</span></div>')
    pj = lambda name, right, o=False: (f'<div style="display: flex; align-items: center; height: 48px; padding: 0 28px"><span style="width: 24px; display: flex; justify-content: center; flex: none">{ic("folder_open" if o else "folder", 22, t["sec"])}</span>'
                                       f'<span style="flex: 1; min-width: 0; margin: 0 8px 0 12px; font-size: 16px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span>{right}</div>')
    many_ = lambda n: f'<span style="font-weight: 400; color: {t["sec"]}"> · {n}</span>'
    plus = small('plus', 20, 4)

    def computer(kind, name, state, o, projects, first=False, sig=None):
        """Like the destinations above: a filled icon and a name."""
        word = f'<span style="display: flex; align-items: center; gap: 6px; margin-right: 8px; font-size: 14px; color: {t["sec"]}">{arc(AT, 14) if state[0] == "ring" else dot(tone(AT, state[0]), 8)}{state[1]}</span>' if state else ''
        row_ = (f'<div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 28px"><span style="width: 24px; display: flex; justify-content: center; flex: none">{fi(kind, 22, t["muted"] if state else t["ink"])}</span>'
                f'<span style="flex: 1; min-width: 0; font-size: 16px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; {f"color: {t['sec']}" if state else ""}">{name}{"" if o else many_(len(projects))}</span>{word}{signals(AT, "and", **sig) if sig and not o else ""}{small("chev_d" if o else "chev_r", 18, 0 if o else 6, 18)}</div>')
        under = ''.join(pj(p + ('' if op else many_(n)), signals(AT, 'and', **sg) + plus if sg and not op else plus, op) + ''.join(conv(*c) for c in cs) for p, op, n, sg, cs in projects) if o else ''
        return f'<div style="height: {0 if first else 12}px"></div>{row_}{under}'
    if part: return part(title, pj, conv, computer, plus, small, many_)
    proj = pj('ledger-svc', plus, True)
    if pinned == 'open':
        more = f'<div style="display: flex; align-items: center; height: 48px; padding: 0 28px"><span style="flex: 1; font-size: 16px; color: {t["sec"]}">{14 - SHOWN} more</span>{signals(AT, "and", new=2)}{small("chev_d", 18, 0, 18)}</div>'
        pins = title('Pinned · 14', small('chev_d', 18, 0)) + ''.join(conv(*c, left=28) for c in PINNED[:SHOWN]) + more + '<div style="height: 20px"></div>'
    else:
        pins = title('Pinned · 14', signals(AT, 'and', ask=1, run=1, new=2) + small('chev_r', 18, 6, 18)) + '<div style="height: 20px"></div>'
    return f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: {A_SCRIM}"></div>
      <nav aria-label="Navigation drawer" style="position: absolute; left: 0; top: 0; bottom: 0; width: 344px; background: {A_LOW}; border-radius: 0 28px 28px 0; overflow: hidden; box-sizing: border-box; padding-top: 48px">
        <div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 16px 0 28px">{app_icon(AT, 30, 9)}<span style="flex: 1; font-size: 20px; font-weight: 500">PocketIon</span>{a_btn('search', 'Search')}</div>
        {nav('neutral', 'pencil', 'New conversation')}{nav('violet', 'clock', 'Automations', '2')}{nav('cyan', 'puzzle', 'Plugins')}
        <div style="height: 1px; background: {rgba(t['ink'], 0.12)}; margin: 8px 28px"></div>
        {pins}{title('Projects', small('sort', 20, 0) + small('folder_plus', 22, 3))}{proj}{''.join(conv(*c) for c in CONVS[:7])}
        <div style="position: absolute; left: 0; right: 0; bottom: 0; height: 88px; background: {A_LOW}; border-top: 1px solid {rgba(t['ink'], 0.12)}; padding: 0 28px 24px; box-sizing: border-box; display: flex; align-items: center; gap: 12px"><span style="width: 24px; display: flex; justify-content: center">{fi('gear', 22, t['ink'])}</span>
          <span style="flex: 1; font-size: 16px; font-weight: 500">Settings</span><span style="color: {t['sec']}">{a_host()}</span></div>
      </nav>'''


def and_automations():
    clk = a_tile('violet', 'clock')
    chip = lambda s, on=False: f'<span style="height: 32px; padding: 0 {16 if not on else 14}px 0 {16 if not on else 8}px; border-radius: 8px; display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; box-sizing: border-box; {"background: " + A_ON if on else "border: 1px solid " + rgba(TD["ink"], 0.2)}">{ic("check", 16, sw=2.4) if on else ""}{s}</span>'
    rows = [a_row(clk, a, ' · '.join([w_] + ([p] if p else []) + [m])) for a, p, w_, m in AUTOS]
    res = f'<button style="height: 40px; padding: 0 20px; border-radius: 20px; background: {rgba(TD["ink"], 0.11)}; font-size: 14px; font-weight: 500">Resume</button>'
    return (a_bar(a_btn('menu', 'Open sidebar'), 'Automations', a_btn('plus', 'New automation'))
            + a_col(112, f'<div style="display: flex; gap: 8px">{chip("All", True)}{chip("Scheduled")}{chip("Paused")}</div>'
                    + a_field('Create with Prompt', '', 'Every weekday at 9, summarize…').replace(f'background: {A_LOW}', f'background: {TD["canvas"]}')
                    + part(a_sec('Scheduled · 2', a_host(True)), a_card(rows)) + part(a_sec('Paused · 1'), a_card([a_row(a_tile('neutral', 'clock'), 'Bundle size watch', 'Weekdays at 08:00', arrow=False, trail=res)]))))


def and_plugins():
    pz = lambda o: a_tile('cyan' if o else 'neutral', 'puzzle')
    return (a_bar(a_btn('arrow_back', 'Back'), 'Plugins', a_btn('refresh', 'Refresh', 22))
            + a_col(112, part(a_sec('Installed'), a_card([a_row(pz(o), a, b, arrow=False, lines=2, value='' if o else 'Off') for a, b, o in PLUGS]))
                    + part(a_sec('Built-in'), a_card([a_row(pz(True), 'Background agents', 'Runs long tasks next to your conversation.', arrow=False, lines=2)]))
                    + part(a_sec('Custom agents'), a_card([a_row(a_tile('blue', 'chip'), 'reviewer', arrow=False)]))
                    + a_note('These come from MacBook Pro. Add plugins or change them in Antigravity on that computer.')))


def and_new_auto(edit=False):
    t = TD
    pk = lambda s: f'<button style="height: 40px; padding: 0 12px 0 16px; border-radius: 8px; border: 1px solid {rgba(t["ink"], 0.2)}; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; box-sizing: border-box">{s}{ic("chev_d", 18, t["sec"], 2)}</button>'
    txt = 'Check go.mod for outdated or vulnerable modules. Open a PR for patch bumps only.' if edit else ''
    nm = 'Nightly dependency audit' if edit else 'Optional'
    act = f'<button style="height: 40px; padding: 0 20px; border-radius: 20px; font-size: 14px; font-weight: 500; {"background: " + t["cta_bg"] + "; color: " + t["cta_fg"] if edit else "background: " + rgba(t["ink"], 0.11) + "; color: " + t["muted"]}">{"Save" if edit else "Create"}</button>'
    rows = [a_row(a_tile('neutral', 'sparkle'), 'Model', value='Quill 4 Pro'), a_row(a_tile('neutral', 'folder'), 'Project', value='ledger-svc' if edit else 'None'),
            a_row(a_tile('neutral', 'pencil'), 'Name', value=nm, arrow=False)]
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {A_SCRIM}"></div>'
            f'<section aria-label="{"Edit" if edit else "New"} Automation" style="position: absolute; left: 0; right: 0; top: 48px; bottom: 0; border-radius: 28px 28px 0 0; background: {A_LOW}; padding: 0 16px; box-sizing: border-box">'
            f'<span aria-hidden="true" style="position: absolute; left: 50%; top: 14px; margin-left: -16px; width: 32px; height: 4px; border-radius: 2px; background: {t["muted"]}"></span>'
            f'<div style="display: flex; align-items: center; justify-content: space-between; height: 64px; margin-top: 28px"><span style="font-size: 22px; line-height: 28px">{"Edit" if edit else "New"} Automation</span>{act}</div>'
            f'<div style="display: flex; flex-direction: column; gap: 20px; margin-top: 8px">{part(a_sec("Instructions"), a_field("", txt, "What should the agent do on each run?", 3, not edit))}'
            f'{part(a_sec("Schedule"), f"""<div style="display: flex; align-items: center; gap: 8px">{pk("Every day")}<span style="font-size: 14px; color: {t["sec"]}">at</span>{pk("2:00 AM" if edit else "9:00 AM")}<span style="font-size: 14px; color: {t["sec"]}">GMT+8</span></div>""")}'
            f'{part(a_sec("Options"), a_card(rows).replace(A_CARD, A_HIGH if AT == "dark" else A_CARD).replace("background: " + A_HIGH + "; display: flex; align-items: center; justify-content: center", "background: " + A_ON + "; display: flex; align-items: center; justify-content: center"), a_note("Runs on MacBook Pro with your files and tools, each time in a new conversation. Anything that needs approval is denied and marked Needs review."))}</div></section>')


def and_detail():
    t = TD
    sw = f'<span role="switch" aria-checked="true" aria-label="Active" style="width: 52px; height: 32px; border-radius: 16px; background: {tone(AT, "emerald")}; position: relative; flex: none"><span style="position: absolute; right: 4px; top: 4px; width: 24px; height: 24px; border-radius: 12px; background: {"#0B2418" if AT == "dark" else "#FFFFFF"}; color: {tone(AT, "emerald")}; display: flex; align-items: center; justify-content: center">{ic("check", 15, sw=2.6)}</span></span>'
    run = f'<button style="height: 40px; padding: 0 20px 0 16px; border-radius: 20px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 500; background: {t["cta_bg"]}; color: {t["cta_fg"]}">{raw('<path d="M7 5.5v13l11-6.5z"/>', 18, "currentColor", 2)}Run Now</button>'
    tile = lambda st: f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {rgba(tone(AT, {"ok": "emerald", "ask": "amber", "bad": "coral"}[st]), 0.14)}; display: flex; align-items: center; justify-content: center; flex: none">' + {'ok': ic('check', 20, tone(AT, 'emerald'), 2.2), 'ask': dot(tone(AT, 'amber'), 9, 'Needs review'), 'bad': ic('close', 20, tone(AT, 'coral'), 2.2)}[st] + '</span>'
    retry = f'<button style="height: 40px; padding: 0 20px; border-radius: 20px; background: {rgba(t["ink"], 0.11)}; font-size: 14px; font-weight: 500">Retry</button>'
    word = lambda w, st: f' · <span style="color: {tone(AT, "amber" if st == "ask" else "coral", True)}">{w}</span>' if w else ''
    rows = [a_row(tile(st), a + word(w, st), b, arrow=st != 'bad', trail=retry if st == 'bad' else '') for st, a, b, w in RUNS]
    return (a_bar(a_btn('arrow_back', 'Back'), '', a_btn('edit', 'Edit', 22) + f'<button aria-label="More" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("more_v", 22, t["ink"])}</button>')
            + a_col(112, f'<div style="display: flex; flex-direction: column; gap: 12px"><span style="font-size: 28px; line-height: 36px">Nightly dependency audit</span><div style="display: flex; align-items: center; justify-content: space-between; height: 48px"><span style="display: flex; align-items: center; gap: 12px; font-size: 16px; font-weight: 500">{sw}Active</span>{run}</div></div>'
                    + a_card([a_row(a_tile('neutral', 'clock'), 'Daily at 2:00 AM', 'Next run tonight, 2:00 AM (GMT+8)', arrow=False), a_row(a_tile('neutral', 'sparkle'), 'Flash · ledger-svc', 'Runs on MacBook Pro', arrow=False)])
                    + part(a_sec('Instructions'), f'<div style="border-radius: 20px; background: {A_CARD}; padding: 16px; font-size: 16px; line-height: 24px; color: {t["body"]}">{ASK}</div>') + part(a_sec('Runs · 3'), a_card(rows))))


# ================================================================ the spec board
D = T['dark']
RED, BLU = tone('light', 'coral'), tone('light', 'blue')


def rule(x, y0, y1, c, label='', side='r'):
    pos = 'left: 4px' if side == 'r' else 'right: 4px'
    lab = f'<span style="position: absolute; {pos}; top: 0; font: 600 11px/14px JetBrains Mono, ui-monospace, monospace; color: {c}; white-space: nowrap">{label}</span>' if label else ''
    return f'<span aria-hidden="true" style="position: absolute; left: {x - 0.5}px; top: {y0}px; height: {y1 - y0}px; width: 1px; background: {c}; opacity: .85; z-index: 9">{lab}</span>'


def phone(body, marks, c, sc, th='light', w=W, h=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15):
    t = T[th]
    return (f'<div style="width: {round(w * sc)}px; height: {round(h * sc)}px; border-radius: 40px; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box; flex: none">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({sc}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; line-height: 1.38; color: {t["ink"]}">{body}{"".join(rule(*m[:3], c, *m[3:]) for m in marks)}</div></div>')


SPEC = [
    ('drawer', 'Sidebar', ['A conversation starts at 48 and the project it belongs to at 51: the child sits left of its parent.', 'The right side has six edges between 298 and 307. The line above and below is at 308.', 'The last row is cut by the footer.'],
     ['Two lines: icons and section titles at 16, every name at 62.', 'Counts, times, marks and buttons all end at 308, 16 from the edge.', 'Rows fade out above Settings.'],
     [(48, 428, 790, '48', 'l'), (51, 392, 424, '51', 'l'), (299, 428, 790, '299', 'l'), (307, 350, 384, '307', 'l')], [(16, 60, 846, '16', 'l'), (62, 122, 846, '62'), (308, 60, 846, '308')]),
    ('new-auto', 'New Automation', ['Create is grey and nothing says why: the one field you have to fill in is the last.', '“This computer” appears twice, once in a row that does nothing.', '“Trigger” and “Scheduled” name the only kind there is.'],
     ['What, when, then the options. The cursor waits in Instructions.', 'Name is optional. Left empty, it takes the first line, as the app already does.', 'Two notes become one, and it says what happens to approvals. iPhone doesn’t say that today.'],
     [(14, 124, 720, '14', 'l'), (29, 148, 700, '29', 'l')], [(16, 130, 650, '16', 'l'), (32, 176, 590, '32', 'l'), (386, 124, 650, '386', 'l')]),
    ('automations', 'Automations', ['The computer is named three times on one screen.', 'The filters repeat the sections. With nothing paused, Paused only says there is nothing.', 'Left edges at 11, 16, 20, 31 and 32; chips 32 and 27 high.'],
     ['The title sits in the bar, as in Settings. The list starts 70 higher.', 'The computer is said once, and it is the switch. With one computer it is plain text.', 'The time comes first. Filters show up when there are two kinds.'],
     [(11, 52, 118, '11'), (20, 122, 162, '20', 'l'), (31, 222, 290, '31', 'l')], [(16, 52, 380, '16'), (32, 132, 380, '32', 'l'), (78, 242, 380, '78', 'l'), (386, 52, 380, '386', 'l')]),
    ('plugins', 'Plugins', ['“On” looks like a button and is not one.', 'Descriptions are cut to make room for it.', 'The note at the top and the one at the bottom say the same. Back is 41 wide, Refresh 45.'],
     ['Only what differs is said: Off, as plain text. Hosts that can switch plugins keep the real switches.', 'Descriptions get two lines.', 'One note, at the end. Search appears from ten plugins on.'],
     [(11, 52, 118, '11'), (20, 122, 162, '20', 'l')], [(16, 52, 740, '16'), (32, 156, 680, '32', 'l'), (78, 156, 680, '78', 'l'), (386, 52, 740, '386', 'l')]),
    ('settings', 'Settings', ['Scan QR is the heaviest thing here and is needed once per computer. The same row is in Hosts &amp; Connection.', 'The app’s version is cut, and About shows it anyway.', 'Green for a state that needs nothing from you.'],
     ['The bar and the cards share one edge.', 'One fact per line: Antigravity here, the app in About.', 'Colour only when you have to act, like Update in amber.'],
     [(11, 52, 118, '11'), (391, 52, 118, '391', 'l'), (20, 118, 140, '20', 'l')], [(16, 52, 850, '16'), (32, 154, 830, '32', 'l'), (78, 154, 830, '78', 'l'), (386, 52, 850, '386', 'l')]),
    ('search', 'Search', ['“Idle” and a step count on every row help nobody find a conversation.', 'The same bubble on most rows hides the few marks that matter.'],
     ['Half the screen, like Branch. It grows when you scroll or tap the field.', 'The title first, the time on the right. The state is said in front of the project.', 'Words only for what is going on: New reply, Needs approval, Background task running.'],
     [(20, 128, 154, '20', 'l'), (62, 160, 860, '62', 'l')], [(24, 414, 866, '24', 'l'), (40, 520, 866, '40'), (378, 414, 866, '378')]),
    ('context', 'Add Context', ['Tiles start at 35, rows at 37, section titles at 26.', '/browser looks like a button inside a row that is one.', 'The sheet is taller than what is in it.'],
     ['16 from the sheet, 16 more in a card. The tiles too.', 'The row says what the tap does. Once added, it shows a check.', 'The sheet is as tall as its content.'],
     [(26, 380, 408, '26', 'l'), (35, 306, 370, '35', 'l'), (37, 414, 780, '37', 'l')], [(24, 340, 850, '24', 'l'), (40, 346, 840, '40', 'l'), (378, 340, 850, '378')]),
    ('location', 'Where it runs', ['You open it to read the branch, and it is cut again.', 'Only the path can be copied, from a row of its own.', 'The path breaks although it fits.'],
     ['A sheet as tall as its content. Apple keeps popovers for wide screens.', 'Path and branch in full, on up to three lines.', 'Tap a row to copy it. The glyph turns into a check. Reconnect still joins them when the computer is offline.'], [], [(24, 560, 866, '24', 'l'), (378, 560, 866, '378')]),
    ('menu', 'The ••• menu', ['Five groups for eight actions. Two of them hold a single one.'],
     ['Three groups: look at, change, put away.', '42 shorter, and the same order in the menu on Home’s rows.'], [], []),
    ('detail', 'One automation', ['The page is on 16. Only the bar is not: it starts at 11 and ends at 392.', 'The pencil, both arrows and “Edit” open the same form.', '“All runs” does nothing until there are more than three.', 'The next run floats between two sections, because every gap is 12. The amber dot has no word.'],
     ['Everything from 16 to 386.', 'One way to edit: the pencil. Facts have no arrow.', '“All runs” appears with the fourth run. A run says when it went wrong or needs you.', 'The next run is under its schedule, the computer under the model. 20 between sections, 8 under a title.'],
     [(11, 52, 118, '11'), (392, 52, 118, '392', 'l'), (16, 122, 716, '16', 'l'), (387, 146, 716, '387', 'l')], [(16, 52, 730, '16'), (32, 226, 730, '32', 'l'), (78, 226, 730, '78', 'l'), (386, 52, 730, '386', 'l')]),
]


def cell(k, name, bad, good, m0, m1, sc=0.95):
    from v2spec import normalize
    f = PAGES[k]
    li = lambda rows, c: ''.join(f'<li style="display: flex; gap: 9px"><span style="width: 5px; height: 5px; border-radius: 3px; background: {c}; margin-top: 7px; flex: none"></span><span>{r}</span></li>' for r in rows)
    col = lambda lab, c, body, rows: (f'<div style="width: {round(W * sc)}px; display: flex; flex-direction: column; gap: 12px"><span style="font-size: 13px; font-weight: 700; color: {c}">{lab}</span>{body}'
                                      f'<ul style="list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 6px; font-size: 13px; line-height: 19px; color: {D["body"]}">{li(rows, c)}</ul></div>')
    cb, cg = tone('dark', 'coral', True), tone('dark', 'blue', True)
    return (f'<div style="display: flex; flex-direction: column; gap: 14px"><h2 style="margin: 0; font-size: 20px; font-weight: 700">{name}</h2><div style="display: flex; gap: 22px">'
            + col('Today', cb, phone(f('light', True), m0, RED, sc), bad) + col('New', cg, phone(normalize(f('light', False), 'v2-ios-'), m1, BLU, sc), good) + '</div></div>')


def table(cols, rows, widths):
    a = ''.join(f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{c}</th>' for c, w in zip(cols, widths))
    b = ''.join('<tr>' + ''.join(f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 19px; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if i == 0 else "color: " + D["body"]}">{c}</td>' for i, c in enumerate(r)) + '</tr>' for r in rows)
    return f'<table style="border-collapse: collapse; width: 100%"><tr>{a}</tr>{b}</table>'


def spec():
    cells = [cell(*c) for c in SPEC]
    pair = lambda a, b: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{a}{b}</div>'
    side = (f'<div style="display: flex; justify-content: space-between; align-items: flex-start"><div style="width: 786px"><h2 style="margin: 0 0 8px; font-size: 20px; font-weight: 700">Rules</h2>'
            + table(['', 'iPhone', 'Android'], [
                ('Bar', '44 round, 12, title 28 bold, 44 round. 16 from both edges.', 'Small top app bar: icon 16, title 22, action 16.'),
                ('Where the title goes', 'Settings, Plugins, Automations, Rules &amp; skills: in the bar. An automation’s name can be long and stays below, at 16.', 'The same. Today Plugins and Automations have it below.'),
                ('Card', '16 from the screen, content 16 further in.', 'The same. Automations and Plugins are at 12 today.'),
                ('Section title', 'On the card’s edge: 16, not 20.', 'On the card’s edge.'),
                ('Text of a row with an icon', '78 on every page (16 + 16 + 34 + 12).', '88 (16 + 16 + 40 + 16).'),
                ('Sidebar', '16 and 62; right side 16 from its edge.', '28 and 64; right side 28 from its edge (Material’s drawer).'),
                ('Chip', '32 high, all of them.', '32 high.')], ['24%', '40%', '36%'])
            + f'</div><div style="width: 786px"><h2 style="margin: 0 0 8px; font-size: 20px; font-weight: 700">Saying less</h2>'
            + table(['', ''], [
                ('Once per page', 'A computer’s name, a version or a note appears once.'),
                ('One way to do it', 'One button opens a form. The facts it edits are not buttons too.'),
                ('Say what differs', 'On, Idle and Compatible are the normal case: no pill, no colour. Off, New reply and Update are said.'),
                ('Looks like a button, is a button', 'A capsule can be tapped. A fact is plain text.'),
                ('Required first', 'In a form, what you have to fill in comes first and has the cursor.'),
                ('One name', 'Android’s sidebar says Rules &amp; skills and opens a page called Plugins. Both say Plugins.'),
                ('Motion', 'Nothing new moves. Menus and sheets are the system’s.')], ['30%', '70%']) + '</div></div>')
    from v2spec import normalize
    A_ = 0.75
    ab = lambda f, name: f'<div style="display: flex; flex-direction: column; gap: 12px"><span style="font-size: 13px; font-weight: 700">{name}</span>{phone(normalize(f(), "v2-and-"), [], BLU, A_, "dark", AW, AH, AF, 16)}</div>'
    andr = f'<div style="display: flex; flex-direction: column; gap: 14px"><h2 style="margin: 0; font-size: 20px; font-weight: 700">Android</h2><div style="display: flex; justify-content: space-between">{ab(and_drawer, "Sidebar")}{ab(and_new_auto, "New Automation")}{ab(and_automations, "Automations")}{ab(and_plugins, "Plugins")}{ab(and_detail, "One automation")}</div></div>'
    rows = ''.join(pair(cells[i], cells[i + 1]) for i in (0, 2, 4, 6, 8)) + side
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 52px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Ten pages, one set of lines</h1>
  <span style="font-size: 15px; color: {D["sec"]}">The same words before and after. Numbers are points from the left edge, measured on a 402 wide iPhone.</span></div>
  {rows}{andr}
</div>'''


# ================================================================ the boards
if __name__ == '__main__':
    BOARDS = [('v2-ios-drawer', 'Sidebar', drawer), ('v2-ios-drawer-pinned', 'Sidebar, Pinned open', lambda th: drawer(th, pinned='open' if th == 'light' else 'few')), ('v2-ios-automations', 'Automations', lambda th: automations(th, paused=th == 'dark')), ('v2-ios-automation-new', 'New Automation', new_auto),
              ('v2-ios-plugins', 'Plugins', plugins), ('v2-ios-settings-3', 'Settings', settings),
              ('v2-ios-sheet-context', 'Add Context', context), ('v2-ios-automation-detail', 'One automation', detail)]
    for name, title, f in BOARDS:
        for th in ('dark', 'light'):
            page(name + ('' if th == 'dark' else '-light'), f'PocketIon v5 · {title}', f(th), W, H, th)
    for th in ('dark', 'light'):
        page('v2-ios-automation-edit' + ('' if th == 'dark' else '-light'), 'PocketIon v5 · Edit Automation', new_auto(th, filled=True), W, H, th)
    for th in ('light', 'dark'):
        android(th)
        for name, title, f in (('v2-and-drawer', 'Navigation drawer', and_drawer), ('v2-and-drawer-pinned', 'Navigation drawer, Pinned open', lambda: and_drawer('open')), ('v2-and-automations', 'Automations', and_automations), ('v2-and-plugins', 'Plugins', and_plugins),
                               ('v2-and-automation-new', 'New Automation', and_new_auto), ('v2-and-automation-edit', 'Edit Automation', lambda: and_new_auto(True)), ('v2-and-automation-detail', 'One automation', and_detail)):
            page(name + ('' if th == 'dark' else '-light'), f'PocketIon v5 · Android · {title}', f(), AW, AH, th, family=AF, font_size=16)
    page('v2-ds-pages', 'PocketIon v5 · Ten pages, one set of lines', spec(), 1720, 6902, 'dark', bg='#0B0C0E')
    print('pages ok')
