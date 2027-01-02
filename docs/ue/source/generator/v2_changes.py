"""What a finished turn changed on disk: one line under its answer, the list in place, the diff one tap away.

It is a surface of the reply like code or files (v2_chat_kit): one plain fill, no border, nothing framed inside. The rows are
the reply's own file rows, the numbers those of the review page. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2spec import UE
import contextlib, io
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A
    import v2_chat_type as CT
    import v2_ios as I
    import v2_longtext as LT
    import v2_watch_kit as K
    import v2_screens_c as C
    from v2_pages import ANDROID
from v2_chat_kit import Chat, flow, gap

W, H, AW, AH = 390, 844, 412, 915
D = T['dark']
FAM = {'ios': CT.IOS_F, 'and': CT.AND_F}
SIZE = {'ios': dict(list=UE['size']['changes']['list'][1]), 'and': dict(list=UE['size']['changes']['list'][2])}
FADE = UE["size"]["changes"]["fade"][1]
FILES = [('go', 'ratelimit.go', 'internal/middleware/', 412, 9), ('go', 'ratelimit_test.go', 'internal/middleware/', 386, 4), ('go', 'router.go', 'internal/router/', 24, 8), ('go', 'config.go', 'middleware/config/', 58, 2),
         ('yaml', 'limits.yaml', 'config/', 36, 3), ('go', 'bucket.go', 'internal/limiter/', 148, 2), ('go', 'bucket_test.go', 'internal/limiter/', 203, 1), ('go', 'store.go', 'internal/limiter/', 97, 5), ('md', 'README.md', 'docs/limits/', 41, 1),
         ('proto', 'limits.proto', 'api/v1/', 33, 0), ('ts', 'limits.ts', 'web/src/api/', 52, 0), ('docker', 'Dockerfile', 'deploy/', 3, 1)]
N_, ADD, DEL = 21, 1818, 43                       # nine more, not shown
assert sum(f[3] for f in FILES) < ADD and sum(f[4] for f in FILES) < DEL


def file_row(k, f, big=False):
    """The file row of a reply. Its numbers are the one thing on the right. A folder gives way in the middle; a name is never
    cut, it takes a second line (wrap: '|' in the name is where)."""
    key, name, path, add, rem = f
    if not big:
        h = k.row(lang(key, 22, k.th), name.replace('|', '<br>'), path, k.numbers(add, rem))
        return h if '|' not in name else h.replace('padding: 0 16px', 'padding: 10px 16px', 1)
    fs, ft, lead = k.z['fs'] * 2, k.z['foot'] * 2, f'<span style="width: 48px; height: 42px; flex: none; display: flex; align-items: center; justify-content: center">{lang(key, 44, k.th)}</span>'
    return (f'<div style="display: flex; gap: {12 if k.plat == "ios" else 16}px; padding: 12px 16px">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: {fs}px; line-height: 1.24; color: {k.t["ink"]}; {CT.CUT}">{name}</span>'
            f'<span style="font-size: {ft}px; line-height: 1.3; color: {k.t["muted"]}; {CT.CUT}">{path}</span>{k.numbers(add, rem, k.z["ws"] * 2)}</span></div>')


def rows(k, files, big=False):
    ln = f'<div style="height: 1px; margin-left: {(52 if k.plat == "ios" else 56) + (24 if big else 0)}px; background: {k.line}"></div>'
    return ln.join(file_row(k, f, big) for f in files)


def window(k, files, at=0, big=False):
    """At most four rows and a half. What is cut fades; at the start and at the end of the list it doesn't."""
    z = SIZE[k.plat]
    row = k.z['file'] + 1
    full = len(files) * row - 1
    if not big and full <= z['list']:
        return f'<div style="padding-bottom: 4px">{rows(k, files)}</div>'
    g = f'linear-gradient(180deg, {f"transparent, #000 {FADE}px" if at else "#000 0"}, #000 calc(100% - {FADE}px), transparent)'
    bar = '' if not at else (f'<span aria-hidden="true" style="position: absolute; right: 3px; top: {round(z["list"] * at / (N_ * row)) + 4}px; width: 3px; height: 40px; border-radius: 2px; background: {rgba(k.t["ink"], .35)}"></span>')
    return (f'<div style="position: relative"><div style="height: {z["list"]}px; overflow: hidden; -webkit-mask-image: {g}; mask-image: {g}"><div style="transform: translateY({-at}px)">{rows(k, files, big)}</div></div>{bar}</div>')


def card(k, n=N_, add=ADD, rem=DEL, files=None, at=0, zh=False, why='', big=False, two=False, arrow=None, body=None):
    """The line (v2_chat_kit), and under it the list when it is open. One surface, no line between the two."""
    t, word = k.t, UE['words']['fixed']['retry' if why else 'review'][1 if zh else 0]
    under = body or (window(k, files, at, big) if files else '')
    if why:
        under = f'<div style="padding: 0 16px 14px; margin-top: -2px; font-size: {k.z["foot"]}px; line-height: {k.z["footl"]}px; color: {t["sec"]}">{why}</div>' + under
        arrow = f'<span style="display: flex; flex: none">{ic("chev_r", 12, t["muted"], 2.4)}</span>'
    if not big and not two and add < 10000:
        return k.changes(n, add, rem, zh, word, arrow, under)
    # Too wide: the count and the arrow, then the numbers and the button
    m = 2 if big else 1
    count = f'<span style="font-size: {k.z["ws"] * m}px; line-height: 1.34; font-weight: {600 if k.plat == "ios" else 500}; color: {t["ink"]}; white-space: nowrap">{UE["words"]["counts"]["filesChanged"][1].replace("{n}", str(n))}</span>'
    arrow = f'<span style="display: flex; flex: none; transform: rotate({90 if files else 0}deg)">{ic("chev_r", 12 * m, t["muted"], 2.4)}</span>'
    return k.box(f'<div style="padding: {14 if big else 10}px 16px; display: flex; flex-direction: column; gap: {12 if big else 4}px"><button aria-expanded="{str(bool(files)).lower()}" style="display: flex; align-items: center; justify-content: {"space-between" if big else "flex-start"}; gap: 8px; min-height: 24px">{count}{arrow}</button>'
                 f'<span style="display: flex; align-items: center; justify-content: space-between; gap: 8px">{k.numbers(add, rem, k.z["ws"] * m)}{k.pill(word, (26 if k.plat == "ios" else 28) if big else None)}</span></div>' + under)


# ---------------------------------------------------------------- in a conversation
def link(k):
    """The pull request the agent left as a link: a card like all that a turn made (v2_cards)."""
    return k.card(('pr_open', tone(k.th, 'emerald', True)), 'Rate limits per tenant', f'<span style="color: {tone(k.th, "emerald", True)}">{UE["words"]["fixed"]["prOpen"][0]}</span> · acme/pocketion #42')


def turn(k, c):
    return (k.bubble('Limit requests per tenant, then open a PR') + k.work('Worked for 12m 40s · 21 edits, 9 commands')
            + flow(k.p('Each tenant has its own bucket now, and a 429 says when to try again. All 214 tests pass; CI is still running.'), k.stack(link(k), c)) + k.actions())


@contextlib.contextmanager
def android(th):
    """The Android frame is drawn in dark; for a light page its colours are changed for as long as it takes."""
    old = {n: getattr(A, n) for n in ('th', 't', 'CONT', 'CONT_HI', 'OUTL')}
    if th == 'light':
        a = ANDROID['light']
        A.th, A.t, A.CONT, A.CONT_HI, A.OUTL = 'light', T['light'], a['A_CARD'], a['A_HIGH'], 'rgba(12,13,16,0.14)'
    yield
    for n, v in old.items():
        setattr(A, n, v)


def screen(plat, th, open_=False, inner=None):
    k = Chat(th, plat)
    x = inner or turn(k, card(k, files=FILES if open_ else None))
    if plat == 'ios':
        return CT.ios_screen(th, x, title='Limits per tenant')
    with android(th):
        return CT.and_screen(x, title='Limits per tenant')


# ---------------------------------------------------------------- in motion
def motion(th='light'):
    """The line stays the line: it goes up only as far as the list needs to stand above the composer."""
    L = K.Loop('cf', 9)
    N, k = L.N, Chat(th)
    OPEN, S1, S2, SHUT, top = 1.2, 2.6, 3.9, 5.6, SIZE['ios']['list']
    h = L.an('height: $px', [(0, 0), (OPEN, 0), (OPEN + .34, top), (SHUT, top), (SHUT + .26, 0), (N, 0)], 'height: 0; overflow: hidden; position: relative;')
    y = L.an('transform: translateY($px)', [(0, 0), (S1, 0), (S1 + .7, -214), (S2, -214), (S2 + .6, 0), (N, 0)])
    c = L.an('transform: rotate($deg)', [(0, 0), (OPEN, 0), (OPEN + .3, 90), (SHUT, 90), (SHUT + .24, 0), (N, 0)], 'display: flex; flex: none;')
    f = L.show((OPEN, SHUT + .3), up=.04, down=.04)            # the rows are there, the surface uncovers them
    tops = L.show((S1 + .1, S2 + .45), up=.15, down=.15)
    fade = lambda st, a: f'<span aria-hidden="true" style="position: absolute; left: 0; right: 0; height: {FADE}px; {st}; background: linear-gradient({a}deg, {k.surface}, {rgba(k.surface, 0)})"></span>'
    body = f'<div class="{h}"><div class="{f}" style="height: {top}px; overflow: hidden; position: relative"><div class="{y}">{rows(k, FILES)}</div><span class="{tops}">{fade("top: 0", 180)}</span>{fade("bottom: 0", 0)}</div></div>'
    arrow = f'<span class="{c}">{ic("chev_r", 12, k.t["muted"], 2.4)}</span>'
    line_shut, line_open = 844 - 104 - 40 - 26, 844 - 104 - 40 - top - 26
    finger = L.an('$', [(0, 'opacity: 0; transform: translateY(0)'), (S1 - .15, 'opacity: 0; transform: translateY(0)'), (S1, 'opacity: .4; transform: translateY(0)'), (S1 + .6, 'opacity: .4; transform: translateY(-150px)'), (S1 + .75, 'opacity: 0; transform: translateY(-150px)'),
                        (S2 - .15, 'opacity: 0; transform: translateY(-150px)'), (S2, 'opacity: .4; transform: translateY(-150px)'), (S2 + .5, 'opacity: .4; transform: translateY(0)'), (S2 + .65, 'opacity: 0; transform: translateY(0)'), (N, 'opacity: 0; transform: translateY(0)')])
    dot_ = f'<span class="{finger}" aria-hidden="true" style="position: absolute; left: 180px; top: {line_open + 200}px; width: 34px; height: 34px; border-radius: 17px; background: #7A8090; z-index: 9"></span>'
    taps = (L.tap(90, line_shut, OPEN) + L.tap(90, line_open, SHUT)).replace('background: #FFFFFF', 'background: #7A8090')
    return screen('ios', th, inner=turn(k, card(k, arrow=arrow, body=body))) + taps + dot_ + L.style()


# ---------------------------------------------------------------- spec
def cell(title, see, inner, k, w):
    t = k.t
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px"><div style="min-height: 58px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{title}</div>'
            f'<div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}">{see}</div></div>'
            f'<div style="border-radius: 22px; border: 1px solid {D["hair2"]}; background: {t["canvas"]}; color: {t["ink"]}; padding: 20px 15px; box-sizing: border-box; font-family: {FAM[k.plat]}"><div style="display: flex; flex-direction: column">{inner}</div></div></div>')


def review(first, rest, down=False):
    """The review page as it is (v2_screens_c), for one turn: its own title, no scope in the second line, no Revert."""
    th, t = 'dark', D
    em, co = tone(th, 'emerald', True), tone(th, 'coral', True)
    lines = '<div style="background: ' + t['code'] + '; border-top: 1px solid ' + t['hair'] + '; padding: 4px 0">' + ''.join(C.dl(*x) for x in (C.HUNK2 if down else C.HUNK)[:7]) + '</div>'
    head = lambda f, o: C.file_head(f[0], f[1], f[2], f[3], f[4], 'ios', o)
    cards = C.file_card(head(first, True), lines, 'ios') + ''.join(C.file_card(head(f, False), '', 'ios') for f in rest)
    top = (f'<div style="position: absolute; left: 16px; right: 16px; top: 16px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic("back", 20, sw=2.4), "Back")}'
           f'<span style="flex: 1; text-align: center; font-size: 17px; font-weight: 600">{UE["words"]["fixed"]["turnChanges"][0]}</span>{gbtn(th, ic("list", 20), "Go to file")}</div>')
    sum_ = (f'<div style="font-size: 13px; line-height: 18px; color: {t["sec"]}">{N_} files · <span style="color: {em}">+{ADD:,}</span> <span style="color: {co}">−{DEL}</span></div>'
            f'<div style="display: flex; gap: 2px; height: 4px; border-radius: 2px; overflow: hidden"><span style="flex: {ADD}; background: {tone(th, "emerald")}"></span><span style="flex: {DEL}; background: {tone(th, "coral")}"></span></div>')
    if down:                                   # scrolled: the end of the file before it is just above
        sum_ = ''
    return top + f'<div style="position: absolute; left: 16px; right: 16px; top: 72px; display: flex; flex-direction: column; gap: 8px">{sum_}{cards}</div>'


def page_cell(title, see, inner):
    return (f'<div style="width: 390px; flex: none; display: flex; flex-direction: column; gap: 10px"><div style="min-height: 58px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{title}</div>'
            f'<div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}">{see}</div></div>'
            f'<div style="position: relative; height: 420px; border-radius: 22px; border: 1px solid {D["hair2"]}; box-sizing: border-box; overflow: hidden; background: {D["canvas"]}; font-family: {FAM["ios"]}">{inner}</div></div>')


def spec():
    sec = lambda a, b='': f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">{a}</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">{b}</p></div>'
    grid = lambda *c: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(c)}</div>'
    i, a, il, al = Chat('light', 'ios'), Chat('dark', 'and'), Chat('dark', 'ios'), Chat('light', 'and')
    ic_ = lambda t_, s_, x, k=i: cell(t_, s_, x, k, 390)
    ac = lambda t_, s_, x, k=a: cell(t_, s_, x, k, 412)
    long_ = [('go', 'ratelimit_integration_|test.go', 'services/…/transfers/limits/', 212, 18), ('ts', 'TenantLimitsDialog.|stories.ts', 'web/src/…/settings/limits/', 96, 0), ('yaml', 'limits.yaml', 'config/', 4, 2)]
    reply = lambda k: k.p('Each tenant has its own bucket now.')
    one = [('go', 'ratelimit.go', 'internal/middleware/', 12, 3)]
    st = (grid(ic_('Closed', 'How it comes. The whole line but Review opens the list.', card(i)),
               ic_('Open', 'In place, from what the line already knows. Four rows and a half; the cut one fades.', card(i, files=FILES)),
               ic_('Scrolled', 'It fades where there is more, on both ends. The system’s bar shows for a moment.', card(i, files=FILES, at=214)),
               ic_('Dark', 'The same surface as code and files in a reply.', card(il, files=FILES), il))
          + grid(ic_('One file', 'The same line, the same places.', card(i, 1, 12, 3)),
                 ic_('One file, open', 'As high as its rows. No fade, nothing to scroll.', card(i, 1, 12, 3, one)),
                 ic_('Long names', 'A folder gives way in the middle. A name is never cut, it takes a second line. The numbers stay whole.', card(i, 3, 312, 20, long_)),
                 ic_('Many digits', 'What doesn’t fit on one line takes a second: numbers left, Review right.', card(i, 128, 12818, 4306)))
          + grid(ic_('Text at 200 %', 'Three things, two lines. Nothing is cut, nothing touches.', card(i, big=True)),
                 ic_('Text at 200 %, open', 'The numbers go under the name. The list stays as high and shows fewer rows.', card(i, files=FILES, big=True)),
                 ic_('Chinese', 'A space on both sides of the number.', card(i, zh=True) + gap(16) + card(i, 1, 12, 3, zh=True)),
                 ic_('Review, computer offline', 'Only after you tapped it. Retry stands where Review was, until the computer is back.', card(i, why='MacBook Pro is offline'))))
    st2 = grid(ac('Android, closed', 'Material’s tonal surface, corner 12, button 40.', card(a)), ac('Android, open', 'Rows 64. The same four and a half.', card(a, files=FILES)),
               ac('Android, light', 'The surface is one step darker than the page.', card(al, files=FILES), al), ac('Text at 200 %', 'Two lines, as on iPhone.', card(a, big=True)))
    no = grid(ic_('Nothing', 'No file changed, or it isn’t known: no answer yet, no connection, a conversation you only read. No card, no grey bars, no word.', reply(i) + i.actions('now')),
              ic_('It comes late', 'It takes its place above the actions. What you are reading doesn’t move.', reply(i) + gap(16) + card(i) + i.actions('now')),
              page_cell('Review', 'The review page, with this turn only. The numbers are the card’s.', review(FILES[0], FILES[1:4])),
              page_cell('A file', 'The same page, that file open and in view.', review(FILES[2], FILES[3:6], down=True)))
    tr = lambda c, h=False: '<div style="display: flex; gap: 24px; padding: 10px 0; border-top: 1px solid ' + D['hair'] + '; font-size: 13px; line-height: 19px">' + ''.join(f'<span style="{"width: 160px; flex: none; font-weight: 600" if not n else "width: 112px; flex: none; white-space: nowrap" if n < len(c) - 1 else "flex: 1"}; color: {D["sec"] if h else D["ink"] if not n else D["body"]}">{x}</span>' for n, x in enumerate(c)) + '</div>'
    s = lambda g, n: ' · '.join(str(x) for x in UE['size'][g][n][1:3])
    sizes = [('', 'iPhone, Android', ''), ('Surface', s('corner', 'reply'), 'Corner.reply. Card on iPhone, the tonal surface on Android. No border, no line under the first row'),
             ('Edges', f'{s("distance", "inset")}', 'Distance.inset inside; the card itself stands on the text’s margin. 16 to the answer, 8 to a card above it (v2-ds-turn-cards), 8 to the actions'),
             ('The line', s('row', 'one'), 'Row.one. Count in ink, semibold (Android medium); numbers in the same size, even digits; arrow 12, muted; 8 between them. Subhead 15 · body medium 14'),
             ('Review', s('button', 'row'), 'Button.row, 16 beside the word, ink at 7 % in light and 11 % in dark like Expand: “well” has nearly the colour of Android’s surface and would not show. To touch 44 · 48'),
             ('A file', '60 · 64', 'The file row of a reply: icon in 24, name 17 · 16, folder 13 · 12, numbers 15 · 14. Lines only between rows, from where the names start'),
             ('The list', s('changes', 'list'), 'Changes.list, at most. The cut end fades over 32')]
    taps = [('The line, its arrow', 'Opens and closes the list in place. Nothing is asked for: names and numbers came with the line. Open or closed is remembered for as long as the conversation is open'),
            ('Review', 'The review page with this turn only, titled “Changes in this turn”. It opens at once; loading and failing are shown there, as today. Only when the computer is known to be offline and nothing is stored does the card stay and say so. There is no Revert file on it: that drops everything uncommitted in the file, not only this turn'),
            ('A file', 'The same page, that file open and in view. It is asked for first'),
            ('Swipe on the list', 'Moves the list while it can move, then the conversation. A swipe that starts outside never moves the list'),
            ('When it is there', 'The turn has ended, also by Stop or an error, and changed a file that isn’t an artifact. Each turn has its own, between the answer with its links and the actions. If the agent goes on, it goes and comes back with the actions')]
    mo = [('Open', f'Motion.Spring.open, {UE["motion"]["spring"]["open"][1]} s, damping {UE["motion"]["spring"]["open"][2]}; Android defaultSpatial. The arrow turns 90°. The line goes up only as far as the list needs to stand above the composer'),
          ('Close', f'Motion.Spring.close, {UE["motion"]["spring"]["close"][1]} s; Android fastSpatial. The line comes back to where it was'),
          ('Reduce Motion', 'The list is there or not, with a fade of 200 ms. The arrow doesn’t turn, it changes'),
          ('Read aloud, the line', '“21 files changed, 1,818 additions, 43 deletions, collapsed, button”. “Expanded” and “Collapsed” as on every line that opens'),
          ('Read aloud, the rest', '“Review, button” is a stop of its own. A file: “ratelimit.go, internal/middleware, 412 additions, 9 deletions, button”. The icon is silent'),
          ('Keyboard, switch', 'The line, Review, then the files from the top. The list follows the focus')]
    tab = lambda t_, r: f'<div style="flex: 1 1 0; min-width: 0"><h2 style="margin: 0 0 10px; font-size: 20px; line-height: 26px; font-weight: 700">{t_}</h2>{"".join(tr(x, h=not x[0]) for x in r)}</div>'
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 32px"><div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Changed files</h1>'
            f'<span style="font-size: 15px; color: {D["sec"]}">What a finished turn changed, right under its answer. One line, the list in place, the diff one tap away.</span></div>'
            f'{st}{sec("Android", "The same line and the same words, in Material’s surface and sizes.")}{st2}{sec("Before it and after it", "The answer never waits for the card. What a tap opens is a page we have.")}{no}'
            f'<div style="display: flex">{tab("Sizes", sizes)}</div><div style="display: flex; gap: 48px">{tab("What a tap does", taps)}{tab("Motion and access", mo)}</div></div>')


if __name__ == '__main__':
    for th in ('dark', 'light'):
        sx = '' if th == 'dark' else '-light'
        for name, title, open_ in (('chat-changes', 'Changed files', False), ('chat-changes-open', 'Changed files, open', True)):
            page(f'v2-ios-{name}{sx}', f'PocketIon · {title}', screen('ios', th, open_), W, H, th)
            page(f'v2-and-{name}{sx}', f'PocketIon · Android · {title}', screen('and', th, open_), AW, AH, th, family=A.ROBOTO, font_size=16)
    page('v2-ios-chat-changes-motion', 'PocketIon · Changed files, in motion', motion(), W, H, 'light')
    page('v2-ds-turn-changes', 'PocketIon · Changed files', spec(), 1816, 3476, 'dark', bg='#0B0C0E')
    print('changes ok')
