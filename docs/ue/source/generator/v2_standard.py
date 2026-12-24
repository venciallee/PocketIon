"""The standard: distances, type, colour, controls, corners, rows, words. One use, one value, one name in the code.
Replaces v2-ds-standard, v2-ds-tokens and v2-ds-row-spec. The numbers come from v2spec.py, which also puts every board on
them; verification/verify_ui_standard.py checks the code against the same list."""
from v2common import *
from v2spec import DIST, ROW, RADIUS, BUTTON, MOTION, SPACE, UE
import v2_pages as P
from v2_pages import D, W, AW, AF

SEC, INK, BODY, HAIR = D['sec'], D['ink'], D['body'], D['hair']
B = '#255CE6'


def sp(x, y, w, h, n, fs=11):
    """A distance, drawn: the space itself is blue, its number is in it."""
    return f'<span aria-hidden="true" style="position: absolute; left: {x}px; top: {y}px; width: {w}px; height: {h}px; background: {rgba(B, 0.22)}; color: {B}; font: 700 {fs}px/1 JetBrains Mono, ui-monospace, monospace; display: flex; align-items: center; justify-content: center; z-index: 8">{n}</span>'


at = lambda x, y, inner, w='', extra='': f'<div style="position: absolute; left: {x}px; top: {y}px; {"width: %dpx;" % w if w else ""} {extra}">{inner}</div>'


def ios_sheet_(th='light'):
    """A page made of nothing but the rules, with every space filled in."""
    t = T[th]
    y = 20
    bar = P.bar(th, False, ic('back', 20, sw=2.2), 'Settings', gbtn(th, ic('refresh', 20), 'Refresh')).replace('top: 68px', f'top: {y}px')
    bg = lambda tn, g: badge(th, tn, g)
    rows = [P.row(th, bg('blue', 'laptop' if 'laptop' in F else 'server' if 'server' in F else 'globe'), 'MacBook Pro', 'Antigravity 2.42.0'), P.row(th, bg('violet', 'doc'), 'Rules', value='4'), P.row(th, bg('neutral', 'bell' if 'bell' in F else 'star'), 'Notifications', value='On')]
    x = at(16, 80, P.sec(th, 'Computers'), 370) + at(16, 106, P.box(th, rows), 370) + at(16, 282, P.note(th, 'A note belongs to the box above it, on the same edge.'), 370) + at(16, 320, P.sec(th, 'About'), 370) + at(16, 346, P.box(th, [P.row(th, '', 'Version', value='1.8.2', arrow=False).replace('gap: 12px', 'gap: 0', 1)], inset=16), 370)
    btn = f'<button style="width: 370px; height: 50px; border-radius: 25px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 17px; font-weight: 600; text-align: center">Save</button>'
    x += at(16, 420, btn)
    m = (sp(0, 20, 16, 44, 16) + sp(386, 20, 16, 44, 16) + sp(60, 20, 12, 44, 12) + sp(16, 64, 370, 16, 16) + sp(16, 98, 370, 8, 8, 9) + sp(17, 107, 16, 59, 16) + sp(67, 107, 12, 59, 12) + sp(369, 107, 16, 59, 16)
         + sp(16, 274, 370, 8, 8, 9) + sp(16, 300, 370, 20, 20) + sp(16, 338, 370, 8, 8, 9) + sp(17, 347, 16, 51, 16) + sp(16, 399, 370, 21, 20) + sp(0, 420, 16, 50, 16) + sp(386, 420, 16, 50, 16))
    return bar + x + m


def and_sheet_():
    t = P.TD
    bar = P.a_bar(P.a_btn('arrow_back', 'Back'), 'Settings', P.a_btn('refresh', 'Refresh')).replace('top: 40px', 'top: 8px')
    rows = [P.a_row(P.a_tile('blue', 'globe'), 'MacBook Pro', 'Antigravity 2.42.0'), P.a_row(P.a_tile('violet', 'doc'), 'Rules', value='4')]
    x = at(16, 88, P.a_sec('Computers'), 380) + at(16, 116, P.a_card(rows), 380) + at(16, 254, P.a_note('A note belongs to the box above it.'), 380) + at(16, 294, P.a_sec('About'), 380) + at(16, 322, P.a_card([P.a_row('', 'Version', value='1.8.2', arrow=False).replace('gap: 16px', 'gap: 0', 1)]), 380)
    btn = f'<button style="width: 380px; height: 56px; border-radius: 28px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 16px; font-weight: 500; text-align: center">Save</button>'
    x += at(16, 398, btn)
    m = (sp(0, 20, 16, 40, 16) + sp(396, 20, 16, 40, 16) + sp(16, 72, 380, 16, 16) + sp(16, 108, 380, 8, 8, 9) + sp(16, 116, 16, 72, 16) + sp(72, 116, 16, 72, 16) + sp(380, 116, 16, 72, 16)
         + sp(16, 246, 380, 8, 8, 9) + sp(16, 274, 380, 20, 20) + sp(16, 314, 380, 8, 8, 9) + sp(16, 322, 16, 56, 16) + sp(16, 378, 380, 20, 20) + sp(0, 398, 16, 56, 16) + sp(396, 398, 16, 56, 16))
    return (bar + x + m).replace(B, '#8EB4FF').replace(rgba(B, 0.22), rgba('#8EB4FF', 0.30))


h2 = lambda x, s='': f'<div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 16px"><h2 style="margin: 0; font-size: 22px; font-weight: 700">{x}</h2>' + (f'<span style="font-size: 14px; color: {SEC}">{s}</span>' if s else '') + '</div>'
code = lambda s: f'<span style="{MONO}; font-size: 12px; color: {SEC}">{s}</span>'


def frame(body, w, h, sc, th, fam, fs):
    t = T[th]
    return (f'<div style="width: {round(w * sc)}px; height: {round(h * sc)}px; border-radius: 28px; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box; flex: none">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({sc}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; line-height: 1.38; color: {t["ink"]}">{body}</div></div>')


NAMES = {'edge': ('screenHorizontalPadding', 'screenHorizontal'), 'inset': ('rowLeadingInset, rowTrailingInset', 'cardInnerPadding'), 'iconGap': ('rowLeadToTextGap', 'androidRowLeadToTextGap'), 'underTitle': ('s8', 's8'),
         'section': ('sectionGap', 'sectionGap'), 'inline': ('s8', 's8'), 'lines': ('s2', '–')}
I_TYPE = [('Page title', 'title1', 28, 34, 700, 'Settings'), ('Sheet or list title', 'headline', 17, 22, 600, 'Background tasks'), ('Reading', 'body', 17, 26, 400, 'The limiter now falls back to memory.'), ('Row title', 'calloutSemibold', 16, 21, 600, 'Rate limiter for transfers'),
          ('Button, value, step', 'subhead', 15, 20, 400, 'Worked for 12m'), ('Second line, section title, chip', 'footnote', 13, 18, 400, 'ledger-svc · New reply'), ('In a bar, under a chart', 'caption1', 12, 16, 400, 'main'), ('Smallest', 'caption2', 11, 13, 400, '12'),
          ('Code', 'monoRegular', 13, 18, 400, 'go test ./... -race')]
A_TYPE = [('Page title', 'titleLarge', 22, 28, 400, 'Settings'), ('Sheet title', 'titleLarge', 22, 28, 400, 'Background tasks'), ('Reading', 'bodyLarge', 16, 24, 400, 'The limiter now falls back to memory.'), ('Row title', 'bodyLarge', 16, 24, 400, 'Rate limiter for transfers'),
          ('Button, section title', 'labelLarge', 14, 20, 500, 'Approve'), ('Second line, value, step', 'bodyMedium', 14, 20, 400, 'ledger-svc · New reply'), ('Time, note in a bar', 'bodySmall', 12, 16, 400, '12m ago'), ('Smallest', 'labelSmall', 11, 16, 500, '12'),
          ('Code', 'mono14', 14, 20, 400, 'go test ./... -race')]
_use = lambda *names: [({'secondary': 'sec'}.get(k, k), UE['color'][k][0]) for k in names]
COLORS = [('Text', _use('ink', 'body', 'secondary', 'muted')), ('Surfaces', _use('canvas', 'card', 'bubble', 'well', 'code'))]
STATE = [(k, v[0]) for k, v in UE['accent'].items()]
SAYS = {x['key']: x['word'] or ('None', '') for x in UE['states']}


def typ(rows, fam, sizes):
    out = ''
    for use, nm, s, l, w, eg in rows:
        ff = 'JetBrains Mono, ui-monospace, monospace' if use == 'Code' else fam
        out += (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 44px; border-bottom: 1px solid {HAIR}"><span style="width: 206px; flex: none; font-size: 13px; font-weight: 600">{use}</span>'
                f'<span style="flex: 1; min-width: 0; font-family: {ff}; font-size: {s}px; line-height: {l}px; font-weight: {w}; white-space: nowrap; overflow: hidden">{eg}</span><span style="width: 74px; flex: none; {MONO}; font-size: 12px; color: {BODY}">{s}/{l}</span><span style="width: 116px; flex: none">{code(nm)}</span></div>')
    return out


def swatch(th, k, use):
    t = T[th]
    c = t.get(k)
    return f'<div style="display: flex; align-items: center; gap: 12px"><span style="width: 40px; height: 28px; border-radius: 14px; background: {c}; box-shadow: 0 0 0 1px {T[th]["hair2"]}; flex: none"></span><span style="display: flex; flex-direction: column"><span style="font-size: 13px; line-height: 18px; font-weight: 600">{ {"sec": "secondary"}.get(k, k) }</span><span style="font-size: 12px; line-height: 16px; color: {t["sec"]}">{use}</span></span></div>'


def colours(th):
    t = T[th]
    col = lambda name, items: f'<div style="display: flex; flex-direction: column; gap: 12px"><span style="font-size: 13px; font-weight: 600; color: {t["sec"]}">{name}</span>{items}</div>'
    st = ''.join(f'<div style="display: flex; align-items: center; gap: 12px"><span style="width: 40px; height: 28px; border-radius: 14px; background: {rgba(tone(th, k), 0.16)}; display: flex; align-items: center; justify-content: center; flex: none">{dot(tone(th, k), 9)}</span><span style="display: flex; flex-direction: column"><span style="font-size: 13px; line-height: 18px; font-weight: 600; color: {tone(th, k, True)}">{ {"emerald": "emerald"}.get(k, k) }</span><span style="font-size: 12px; line-height: 16px; color: {t["sec"]}">{u}</span></span></div>' for k, u in STATE)
    return (f'<div style="width: 786px; border-radius: 28px; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box; padding: 24px; color: {t["ink"]}; display: grid; grid-template-columns: 1fr 1fr 1.25fr; gap: 24px">'
            + ''.join(col(n, ''.join(swatch(th, k, u) for k, u in items if T[th].get(k))) for n, items in COLORS) + col('State', st) + '</div>')


def states():
    """What a conversation says about itself. One table for every place: lists, mark, island, widgets, Watch, notifications."""
    c = lambda k, txt=False: tone('dark', k, txt)
    grey = lambda: f'<svg width="26" height="26" viewBox="0 0 24 24" fill="none" stroke="{SEC}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"><path d="M19.43 8.53A8.2 8.2 0 1 1 13.42 3.92"/><path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/></svg>'
    at = lambda x: f'<span style="height: 32px; display: flex; align-items: center; gap: 10px">{x}</span>'
    num = lambda x, k=None: f'<span style="{MONO}; font-size: 14px; font-weight: 600; color: {c(k) if k else INK}">{x}</span>'
    word = lambda a, z, k=None: f'<span style="font-weight: 600; color: {c(k, True) if k else SEC}">{a}</span><span style="color: {SEC}">{z}</span>'
    ask = f'<span style="width: 26px; height: 26px; border-radius: 13px; background: {rgba(c("amber"), 0.18)}; display: flex; align-items: center; justify-content: center">{fi("terminal", 14, c("amber"))}</span>'
    rows = [('Needs you', brand(26, 'dark', dot_c=c('amber')), ask, ask, word(*SAYS['needsYou'], 'amber'), 'amber · slotAmber'),
            ('Running', brand(26, 'dark'), arc('dark', 16), num('4/7'), word('The step it is at', ''), 'none'),
            ('Failed', brand(26, 'dark', dot_c=c('coral')), dot(c('coral'), 8), dot(c('coral'), 8), word(*SAYS['failed'], 'coral'), 'coral · slotCoral'),
            ('Unread', brand(26, 'dark', dot_c=c('emerald')), dot(c('emerald'), 8), num('1', 'emerald'), word(*SAYS['unread'], 'emerald'), 'emerald · slotEmerald'),
            ('Read', brand(26, 'dark'), f'<span style="color: {SEC}">2h</span>', ic('check', 17, c('emerald'), 3) + f'<span style="color: {SEC}">3 s, then it is gone</span>', word(*SAYS['read']), 'none'),
            ('Not connected', grey(), f'<span style="color: {SEC}">The computer’s capsule says it</span>', f'<span style="{MONO}; font-size: 14px; font-weight: 600; color: {SEC}">4/7</span>', word(*SAYS['notConnected']), 'secondary')]
    t = P.table(['State', 'The mark', 'In a list', 'Dynamic Island, right side', 'Its words', 'In the code, iPhone · Android'],
                [(f'<span style="height: 32px; display: flex; align-items: center; font-size: 15px">{n}</span>', at(m), at(l), at(i), at(w), at(code(k))) for n, m, l, i, w, k in rows], ['15%', '11%', '19%', '20%', '18%', '17%'])
    a = P.table(['', ''], [('One dot', 'The first in this table that is true. Never blue, never gold: blue is progress, gold is the ring.'), ('It goes out', 'When you open the conversation or mark it as read, on every device. Nothing takes its place.'),
                           ('Finished', 'Is not a state. Until you have looked it is unread, after that it is read.'), ('Not connected', 'Takes the place of Needs you and Running. Unread and Failed stay: they can’t get old.')], ['32%', '68%'])
    b = P.table(['', ''], [('Green somewhere else', 'Beside a computer’s name: online. A check: your tap worked. In a diff: added lines. On a conversation: unread, nothing else.'),
                           ('Android notification', 'The same colours on its icon and bar: amber, coral, green. Blue while it runs.'), ('Its words', 'In colour in the island, on the Lock Screen and in widgets. In the app’s lists New reply stays grey, its dot is beside it.'), ('Lock Screen widget, status bar', 'One colour, the system’s. The word says which.')], ['32%', '68%'])
    return t + f'<div style="display: flex; justify-content: space-between; align-items: flex-start; padding-top: 16px"><div style="width: 786px">{a}</div><div style="width: 786px">{b}</div></div>'


def controls_ios():
    th, t = 'dark', T['dark']
    tonal = rgba(t['ink'], 0.12)
    b = lambda h, label, w='', bg=tonal, fg=t['ink'], fs=15: f'<span style="height: {h}px; {"width: %dpx;" % w if w else ""} padding: 0 {16 if h > 32 else 12}px; box-sizing: border-box; border-radius: {h // 2}px; background: {bg}; color: {fg}; font-size: {fs}px; font-weight: 600; display: inline-flex; align-items: center; justify-content: center; white-space: nowrap; flex: none">{label}</span>'
    line = lambda n, use, ex, nm: f'<div style="display: flex; align-items: center; gap: 16px; min-height: 66px; border-bottom: 1px solid {HAIR}"><span style="width: 40px; font-size: 17px; font-weight: 700">{n}</span><span style="width: 210px; font-size: 13px; line-height: 18px; color: {BODY}">{use}</span><span style="flex: 1; display: flex; align-items: center; gap: 8px">{ex}</span>{code(nm)}</div>'
    return (line(50, 'Full width, one per page', b(50, 'Create Project', 240, t['cta_bg'], t['cta_fg'], 17), 'Button.fullWidthHeight') + line(44, 'In a bar, in a sheet’s header, on a page', gbtn(th, ic('back', 20, sw=2.2), 'Back') + b(44, 'Run Now', fs=16) + gbtn(th, ic('more', 20), 'More'), 'Button.regularHeight')
            + line(36, 'In a row or a card', b(36, 'Resume') + b(36, 'Retry'), 'Button.compactHeight') + line(32, 'Next to a list’s title, chips', b(32, 'Approve all', fs=13) + b(32, 'main', fs=13), 'FilterPill.height'))


def controls_and():
    t = P.TD
    b = lambda h, label, w='', bg='#2B2C2F', fg=t['ink'], fs=14, r=None: f'<span style="height: {h}px; {"width: %dpx;" % w if w else ""} padding: 0 {24 if h > 40 else 16}px; box-sizing: border-box; border-radius: {r or h // 2}px; background: {bg}; color: {fg}; font: 500 {fs}px/1 {AF}; display: inline-flex; align-items: center; justify-content: center; white-space: nowrap; flex: none">{label}</span>'
    line = lambda n, use, ex, nm: f'<div style="display: flex; align-items: center; gap: 16px; min-height: 66px; border-bottom: 1px solid {HAIR}"><span style="width: 40px; font-size: 17px; font-weight: 700">{n}</span><span style="width: 210px; font-size: 13px; line-height: 18px; color: {BODY}">{use}</span><span style="flex: 1; display: flex; align-items: center; gap: 8px">{ex}</span>{code(nm)}</div>'
    return (line(56, 'Full width, one per page', b(56, 'Create project', 240, t['cta_bg'], t['cta_fg'], 16), 'buttonMediumHeight') + line(48, 'Icon in a bar; the least you can touch', P.a_btn('arrow_back', 'Back') + P.a_btn('more_v', 'More'), 'minTouchTarget')
            + line(40, 'In a row or a card', b(40, 'Resume') + b(40, 'Retry'), 'buttonSmallHeight') + line(32, 'Chip, corners 8', b(32, 'main', r=8, bg='transparent').replace('box-sizing', 'border: 1px solid ' + t['hair2'] + '; box-sizing'), 'filterPillHeight'))


def corners():
    c = lambda r, name, use, nm, w=120, h=72: f'<div style="display: flex; flex-direction: column; gap: 8px; width: 168px"><span style="width: {w}px; height: {h}px; border-radius: {r}; background: {D["card"]}; box-shadow: 0 0 0 1px {D["hair2"]}; display: flex; align-items: center; justify-content: center; font-size: 17px; font-weight: 700">{name}</span><span style="font-size: 13px; line-height: 18px; color: {BODY}">{use}</span>{code(nm)}</div>'
    i = c('36px', 'Round', 'Anything you tap', 'Capsule()') + c('22px', '22', 'A box', 'card') + c('12px', '12', 'Picture, code block', 'codeBlock') + c('5px', '5', 'Code in a sentence', 'inlineChip') 
    a = c('36px', 'Round', 'Buttons', 'full') + c('20px 20px 4px 4px', '20 · 4', 'A box, between its rows 4', 'card · xs4') + c('12px', '12', 'Icon tile, picture, code', 'md12') + c('28px 28px 0 0', '28', 'A sheet', 'sheet')
    return f'<div style="display: flex; justify-content: space-between"><div style="width: 786px; display: flex; justify-content: space-between">{i}</div><div style="width: 786px; display: flex; justify-content: space-between">{a}</div></div>'


def board():
    pair = lambda a, b: f'<div style="display: flex; justify-content: space-between; align-items: flex-start"><div style="width: 786px">{a}</div><div style="width: 786px">{b}</div></div>'
    sc = 1.0
    nm = lambda n, c: f'<span style="display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; color: {INK}">{n}</span>{code(c)}</span>'
    dist = P.table(['Use', 'iPhone', 'Android'], [(u, nm(i, NAMES[k][0]), nm(a, NAMES[k][1])) for k, u, i, a in DIST] + [('Under a bar', nm(16, 's16'), nm(16, 's16')), ('Row with an icon: its text starts at', nm(78, '16 + rowDividerInset'), nm(88, '16 + androidRowTextStartX')),
                    ('Row, one line · two lines', nm('52 · 60', 'listRowHeightSingle, listRowHeightSubtitle'), nm('56 · 72', 'androidRowSingleLineHeight, …TwoLineHeight')),
                    ('In the sidebar: a name under a section title · under a project', nm('16 · 62', 's16, drawerNameLeading'), nm('28 · 64', 's28, DrawerNameStart')),
                    ('Composer: corner · its button · from that to the edge', *(nm(' · '.join(str(UE['size']['composer'][k][i]) for k in ('corner', 'button', 'inset')), 'Composer') for i in (1, 2)))], ['34%', '33%', '33%'])
    old = P.table(['Written today', 'Becomes', 'Places'], [
        ('10', '8 between things, 12 inside a box', '227 + 103'), ('14', '16 to an edge, 12 between things', '157 + 68'), ('28, 40, 48', '24 or 32', '24 + 28'), ('Box corners 16, 18, 20, 24', '22 on iPhone, 20 on Android', '113 + 90'),
        ('Text 12.5, 13.5, 14, 14.5, 15.5', 'The next style up in the table', '312 + 180'), ('Heights 38, 40, 42', '44 in a bar, 36 in a row', '37')], ['34%', '42%', '24%'])
    words = P.table(['', ''], [('Say it once', 'A computer’s name, a version, a note: once per page.'), ('Say what differs', 'On, Idle and Compatible are normal. No pill, no colour, no word.'), ('Looks like a button, is a button', 'A capsule can be tapped. A fact is plain text.'),
                               ('One way to do it', 'One button opens a form. The facts it edits are not buttons too.'), ('What you must fill in', 'Comes first and has the cursor.'), ('Colour', 'Only with a reason from the State column. One solid button per page.'), ('A colour never speaks alone', 'Amber says Needs approval, green says New reply, coral says Failed.')], ['32%', '68%'])
    mi, ma = MOTION['ios'], MOTION['and']
    motion = P.table(['Moves', 'iPhone', 'Android'], [
        ('Sheet, menu, page', 'The system’s', 'The system’s'), ('Press', f'spring {mi["press"][0]} s', 'fastSpatial'), ('Opens in place', f'spring {mi["expand"][0]} s, {mi["expand"][1]}', 'defaultSpatial'), ('Content replaces grey bars', 'fade 200 ms', 'fade 200 ms'),
        ('Longest', '500 ms', '500 ms'), ('Launch into Home', '1 s, once', '1 s, once'), ('Syncing', 'a halo, 1.8 s', 'a halo, 1.8 s'), ('Reduce Motion', 'A fade, or nothing', 'A fade, or nothing')], ['34%', '33%', '33%'])
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 56px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The standard</h1>
  <span style="font-size: 15px; color: {SEC}">Look for the use, not for a number. One use has one value, and one name in the code. Allowed distances: {", ".join(map(str, SPACE))}.</span></div>
  <div>{h2("Distances", "The blue is the space.")}<div style="display: flex; justify-content: space-between; align-items: flex-start">{frame(ios_sheet_(), W, 490, 1.0, "light", "Inter, system-ui, sans-serif", 15)}{frame(and_sheet_(), AW, 490, 1.0, "dark", AF, 16)}<div style="width: 740px">{dist}</div></div></div>
  <div>{h2("Type")}{pair(f'<span style="font-size: 13px; font-weight: 600; color: {SEC}">iPhone, Apple’s text styles</span>' + typ(I_TYPE, "Inter, system-ui, sans-serif", 0), f'<span style="font-size: 13px; font-weight: 600; color: {SEC}">Android, Material’s type scale</span>' + typ(A_TYPE, AF, 0))}</div>
  <div>{h2("Colour", "Text is at least 4.5 : 1 on what it stands on. Violet, cyan and neutral are for icon badges only. Gold is only in the ring of the app’s own mark.")}{pair(colours("light"), colours("dark"))}</div>
  <div>{h2("States of a conversation", "The same six in lists, the mark, the Dynamic Island, the Lock Screen, widgets, the Watch and notifications.")}{states()}</div>
  <div>{h2("Controls", "Four heights. Pick by where the control sits.")}{pair(controls_ios(), controls_and())}</div>
  <div>{h2("Corners")}{corners()}</div>
  {pair(h2("Words and colour") + words, h2("Motion") + motion)}
  {pair(h2("What goes away", "Counted on this branch, iPhone + Android.") + old, h2("Popups", "Which one, and the one frame they share: v2-ds-sheets.") + P.table(['', ''], [('It stays true', 'Banner'), ('Something is done', 'Toast'), ('You are typing @ or /', 'Suggestions'), ('A few actions', 'Menu'), ('The agent asks', 'Panel'), ('Pick, look up, fill in', 'Sheet'), ('It can’t be undone', 'Alert'), ('Look closely', 'Full screen')], ['40%', '60%']))}
</div>"""



if __name__ == '__main__':
    page('v2-ds-standard', 'PocketIon v5 · The standard', board(), 1720, 4212, 'dark', bg='#0B0C0E')
    page('v2-ds-tokens', 'PocketIon · Tokens (retired)', '', 1440, 180, 'dark', bg='#0B0C0E')
    page('v2-ds-row-spec', 'PocketIon · Row spacing (retired)', '', 1440, 180, 'dark', bg='#0B0C0E')
    print('standard ok')
