"""Home's two buttons, and what a tap does.

They were the same pale glass capsule on a pale page: two buttons that looked alike and hardly looked like buttons. Now
the list that waits for you has the one solid button; the one that only tidies up is tonal, like Expand. A title in ink
leads each list, its count in the colour of the list's marks. A tap answers in the button itself: a ring counts the asks
that are through, a second check draws. Synthetic text only (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_watch_kit as K

W, H, AW, AH = HU.W, HU.H, HU.AW, HU.AH
D = T['dark']
ROW, MORE = 56, 48


def old(th):
    """The same Home with the buttons and titles that ship."""
    def lists():
        need = HU.head(th, 'Needs you', HU.capsule(th, 'Approve all', 'check')) + HU.card(th, [HU.r_need(th, n) for n in HU.NEED])
        unread = HU.head(th, 'Unread · 6', HU.capsule(th, 'Mark all read')) + HU.card(th, [HU.r_unread(th, x) for x in HU.UNREAD[:2]] + [HU.r_more(th, '4 more unread', dot(tone(th, 'emerald'), 8))])
        run = HU.head(th, 'Running · 9') + HU.card(th, [HU.r_run(th, HU.RUN[0]), HU.r_more(th, '8 more running', arc(th, 14, 1.8, T[th]['sec']))])
        return need + unread + run
    keep, HU.sections = HU.sections, lambda *a, **k: lists()
    try:
        return HU.ios_home(th)
    finally:
        HU.sections = keep


# ---------------------------------------------------------------- the scene, as layers that share one clock
def scene(th, L):
    """0 idle · 1.6 tap Approve all · 2.4 and 3.2 one ask through each · 3.8 the list leaves · 5.6 tap Mark all read ·
    6.5 the list leaves, a toast offers Undo, Running gets the room · 11 back to the start."""
    t, N, END = T[th], L.N, 11.2
    lay = lambda *xs, st='': f'<span style="position: relative; display: inline-grid; justify-items: end; align-items: center; {st}">' + ''.join(f'<span class="{L.show(*on, up=.16, down=.12)}" style="grid-area: 1 / 1; display: flex; align-items: center">{x}</span>' for x, on in xs) + '</span>'
    head = lambda title, n, btn='': (f'<div style="display: flex; align-items: center; justify-content: space-between; height: 38px; padding-top: 0"><span style="display: flex; gap: 7px; font-size: 17px; line-height: 22px; font-weight: 600; letter-spacing: -0.01em; color: {t["ink"]}">{title}{n}</span>{btn}</div>')
    cnt = lambda c, *xs: '<span style="font-variant-numeric: tabular-nums; color: ' + c + '">' + lay(*xs, st='justify-items: start;') + '</span>'
    A = lambda *a, **k: list_action(th, *a, **k)
    line = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 44px"></div>'
    slot = lambda x: f'<span style="width: 16px; display: flex; flex: none">{x}</span>'
    ok = ic('check', 17, tone(th, 'emerald', True), 2.8)
    ring = arc(th, 16)
    first = lambda up: ((0, up), (END, N))

    def row(mark, ttl, sub_, right):
        return (f'<div style="display: flex; align-items: center; gap: 12px; height: {ROW}px; padding: 0 11.5px 0 16px">{slot(mark)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column">'
                f'<span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span>{sub_}</span>{right}</div>')

    def block(h, t0, inner):
        """A list with its title; it folds away at t0 and is back for the next round."""
        c = L.an('$', [(0, f'height: {h}px; opacity: 1'), (t0, f'height: {h}px; opacity: 1'), (t0 + .18, f'height: {h}px; opacity: 0'), (t0 + .5, 'height: 0px; opacity: 0'), (END, 'height: 0px; opacity: 0'), (END + .02, f'height: {h}px; opacity: 1'), (N, f'height: {h}px; opacity: 1')], f'height: {h}px; overflow: hidden; ')
        return f'<div class="{c}">{inner}</div>'

    card = lambda x: f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{x}</div>'
    need = ''
    for i, (ttl, s_, tn, g) in enumerate(HU.NEED):
        done = (2.4, 3.2)[i]
        need += (line if i else '') + row(lay((fi(g, 18, tone(th, tn, True)), first(1.62)), (ring, ((1.7, done),)), (ok, ((done + .05, END - .05),)), st='justify-items: start;'), ttl,
                                         '<span style="position: relative; height: 18px">' + ''.join(f'<span class="{L.show(*on)}" style="position: absolute; left: 0; font-size: 13px; line-height: 18px; white-space: nowrap; color: {c}">{x}</span>' for x, c, on in ((s_, tone(th, tn, True), ((0, done), (END, N))), ('Approved', tone(th, 'emerald', True), ((done + .05, END - .05),)))) + '</span>',
                                         f'<span class="{L.show(*first(1.62))}">{HU.chev(th)}</span>')
    btn = lay((A('approve', 2, 2), first(1.6)), (A('approve', 0, 2, 'busy'), ((1.62, 2.4),)), (A('approve', 1, 2, 'busy'), ((2.42, 3.2),)), (A('approve', 2, 2, 'done'), ((3.22, END - .05),)))
    a = block(38 + 8 + 2 * ROW + 1 + 2 + 8, 3.8, head('Needs you', cnt(tone(th, 'amber', True), ('2', ((0, 2.4), (END, N))), ('1', ((2.45, 3.2),)), ('0', ((3.25, END - .05),))), btn) + '<div style="height: 8px"></div>' + card(need))

    unread = ''
    for i, (ttl, s_, kind, when) in enumerate(HU.UNREAD[:2] + [('4 more unread', '', 'done', '')]):
        t0 = 5.75 + i * .1
        c = tone(th, 'emerald') if kind == 'done' else tone(th, 'coral')
        g = L.an('transform: scale($)', [(0, 1), (t0, 1), (t0 + .22, 0), (END - .05, 0), (END, 1), (N, 1)])
        sub_ = HU.sub(th, s_, tone(th, 'coral', True) if kind == 'fail' else None) if s_ else ''
        r = row(f'<span class="{g}" style="display: flex">{dot(c, 8, "")}</span>', ttl, sub_, HU.time_(th, when) + HU.chev(th))
        unread += (line if i else '') + (r if s_ else r.replace(f'height: {ROW}px', f'height: {MORE}px'))
    tick = lay((A('read'), first(5.6)), (A('read', state='done'), ((5.68, END - .05),)))
    b = block(38 + 8 + 2 * ROW + MORE + 2 + 2 + 8, 6.5, head('Unread', cnt(tone(th, 'emerald', True), ('6', ((0, 5.75), (END, N))), ('0', ((5.8, END - .05),))), tick) + '<div style="height: 8px"></div>' + card(unread))

    more = L.an('height: $px', [(0, 0), (6.7, 0), (7.05, 2 * ROW + 2), (END - .05, 2 * ROW + 2), (END, 0), (N, 0)], 'height: 0px; overflow: hidden; ')
    rr = lambda x: row(arc(th, 16), x[0], HU.sub(th, x[1]), HU.time_(th, x[2]) + HU.chev(th))
    rest = lay(('8 more running', ((0, 2.4), (6.7, N))), ('9 more running', ((2.45, 3.2),)), ('10 more running', ((3.25, 6.65),)), st='justify-items: start;')
    run = rr(HU.RUN[0]) + f'<div class="{more}">{line}{rr(HU.RUN[1])}{line}{rr(HU.RUN[2])}</div>' + line + row(arc(th, 14, 1.8, t['sec']), rest, '', HU.chev(th)).replace(f'height: {ROW}px', f'height: {MORE}px')
    c = head('Running', cnt(t['muted'], ('9', ((0, 2.4), (END, N))), ('10', ((2.45, 3.2),)), ('11', ((3.25, END - .05),)))) + '<div style="height: 8px"></div>' + card(run)

    greet = lay(('2 need you · 6 unread · 9 running', ((0, 2.4), (END, N))), ('1 needs you · 6 unread · 10 running', ((2.45, 3.2),)), ('6 unread · 11 running', ((3.25, 5.75),)), ('11 running', ((5.8, END - .05),)), st='justify-items: start;')
    veil = L.an('opacity: $', [(0, 1), (10.9, 1), (11.1, 0), (11.35, 0), (11.6, 1), (N, 1)])
    return f'<div class="{veil}">{a}{b}{c}</div>', greet




def motion(th='light'):
    L = K.Loop('ha', 12)
    t = T[th]
    lists, greet = scene(th, L)
    base = HU.ios_home(th)
    i = base.index('<div style="position: absolute; left: 16px; right: 16px; top: 168px'); j = base.index('<div style="position: absolute; left: 16px; right: 16px; bottom: 90px')
    base = base[:i] + f'<div style="position: absolute; left: 16px; right: 16px; top: 168px">{lists}</div>\n  ' + base[j:]
    base = base.replace(f'{len(HU.NEED)} need you · {len(HU.UNREAD)} unread · {len(HU.RUN)} running', greet, 1)

    def tap(t0, x, y):
        q = L.an('$', [(0, 'opacity: 0; transform: scale(1.25)'), (t0 - .25, 'opacity: 0; transform: scale(1.25)'), (t0 - .05, 'opacity: .4; transform: scale(1)'), (t0 + .08, 'opacity: .4; transform: scale(1)'), (t0 + .3, 'opacity: 0; transform: scale(1.1)'), (L.N, 'opacity: 0; transform: scale(1.25)')], 'opacity: 0; ')
        return f'<span class="{q}" aria-hidden="true" style="position: absolute; left: {x - 17}px; top: {y - 17}px; width: 34px; height: 34px; border-radius: 17px; background: #7A8090; z-index: 9"></span>'
    toast = (f'<div class="{L.show((6.7, 10.4), up=.25, down=.25)}" role="status" style="position: absolute; left: 0; right: 0; bottom: 140px; z-index: 6; display: flex; justify-content: center"><div style="height: 40px; padding: 0 10px 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; white-space: nowrap; {glass(th, True)}">'
             f'{ic("checks", 17, tone(th, "emerald", True), 2.4)}<span style="font-size: 14px; font-weight: 600">Marked 6 as read</span><span style="width: 1px; height: 18px; background: {t["hair2"]}"></span><span style="font-size: 14px; font-weight: 600; padding: 0 4px">Undo</span></div></div>')
    return base + toast + tap(1.55, 318, 188) + tap(5.55, 306, 188) + L.style()


page('v2-ios-home-actions-motion', 'PocketIon v4 · Home · Approve all, then Mark all read (motion)', motion('light'), W, H, 'light')


# ---------------------------------------------------------------- spec board
def phone(title, see, body, th='light', w=W, h=H, sc=.94, bad=False, fam='Inter, system-ui, -apple-system, sans-serif', fs=15):
    t = T[th]
    a, b = round(w * sc), round(h * sc)
    return (f'<div style="width: {a}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="display: flex; flex-direction: column; gap: 4px; min-height: 42px"><span style="font-size: 13px; font-weight: 700; color: {tone("dark", "coral", True) if bad else D["ink"]}">{title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div><div style="width: {a}px; height: {b}px; border-radius: 42px; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({sc}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


def spec():
    g = '<div style="width: 34px; flex: none"></div>'
    r1 = (phone('Today', 'Two pale capsules that look the same.', old('light'), bad=True) + g + phone('New, the same words', 'One solid button: the list that waits for you.', HU.ios_home('light'))
          + g + phone('Dark', '', HU.ios_home('dark'), 'dark') + g + phone('Android', 'A filled and a tonal button, 40 high.', HU.and_home(), 'dark', AW, AH, .867, fam='Inter, Roboto, system-ui, sans-serif', fs=16))
    A = list_action
    sw = lambda th, x: f'<span style="display: inline-flex; align-items: center; justify-content: center; width: 164px; height: 52px; box-sizing: border-box; border-radius: 14px; background: {T[th]["canvas"]}; border: 1px solid {D["hair2"]}">{x}</span>'
    st = [('All of them can go', 'Approve all', lambda th, z: A(th, 'approve', 2, 2, zh=z)),
          ('One needs an answer', 'It says how many: 4 of the 5', lambda th, z: A(th, 'approve', 4, 5, zh=z)),
          ('A single ask', 'No “all”', lambda th, z: A(th, 'approve', 1, 1, zh=z)),
          ('While they go through', 'The ring fills with each answer', lambda th, z: A(th, 'approve', 1, 4, 'busy', zh=z)),
          ('Through', 'For half a second, then the list leaves', lambda th, z: A(th, 'approve', 4, 4, 'done', zh=z)),
          ('Mark all read', 'Tonal: it changes nothing on the Mac', lambda th, z: A(th, 'read', zh=z)),
          ('Read', 'The dots go out from the top', lambda th, z: A(th, 'read', state='done', zh=z))]
    states = ''.join(f'<div style="display: flex; align-items: center; gap: 16px; padding: 10px 0; border-top: 1px solid {D["hair"]}"><span style="width: 260px; flex: none; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 13px; font-weight: 600">{a}</span><span style="font-size: 12px; color: {D["sec"]}">{b}</span></span>'
                     f'{sw("light", f("light", False))}{sw("dark", f("dark", False))}<span lang="zh-Hans" style="display: contents">{sw("light", f("light", True))}</span></div>' for a, b, f in st)
    rules = [('One solid button', 'Only the list that waits for you has it. Mark all read is tonal, the same fill as Expand. Both are capsules 32 high on iPhone, 40 on Android, with a touch area of 44 and 48.'),
             ('The label is true', '“Approve all” when all of them can be approved, “Approve 4” when a fifth needs an answer, “Approve” for one. Not shown when nothing can be approved or the computer is offline, as today.'),
             ('Titles lead', 'Headline in ink instead of 13 grey. The count has the colour of the list’s marks: amber waits for you, green is new, grey is running.'),
             ('A tap answers at once', 'Press: 0.96, a light haptic. Approve all: the check becomes a ring, “1 of 4”, each row’s mark becomes a check. Mark all read: the dots go out one after the other, 100 ms apart.'),
             ('Then it leaves', 'The list folds in 300 ms, the one below moves up, Running counts up and gets the room. Mark all read keeps its toast with Undo. A row that failed stays, with Retry, as today.'),
             ('Reduce Motion', 'No folding and no wave: a 200 ms fade.'),
             ('In the sheets', 'Only Needs you has its button there too: on iPhone under the list at full width, 44 high, on Android beside the title. The Unread sheet only lists them; Mark all read stays on Home.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 11px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
    hd = lambda s_: f'<div style="font-size: 16px; font-weight: 700; padding-bottom: 12px">{s_}</div>'
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Home’s two buttons</h1>
  <span style="font-size: 15px; color: {D["sec"]}">One stands out, one stays quiet, and both show what they did. In motion: v2-ios-home-actions-motion.</span></div>
  <div style="display: flex; align-items: flex-start">{r1}</div>
  <div style="display: flex; align-items: flex-start; gap: 56px"><div style="width: 800px; flex: none">{hd("What they say")}{states}</div><div style="flex: 1; min-width: 0">{hd("Rules")}{lst}</div></div>
</div>'''


if __name__ == '__main__':
    page('v2-ds-home-actions', 'PocketIon v4 · Home’s two buttons', spec(), 1700, 1640, 'dark', bg='#0B0C0E')
    print('home actions ok')
