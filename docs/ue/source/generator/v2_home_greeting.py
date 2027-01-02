"""Home's greeting: large with at most one list, one short line with two or more. Getting small, the logo and the big line go
first, then "Welcome back" and the lists move to their place; getting large it is the other way round. The button that opens
the sidebar never changes. One value p for what moves, one for what fades. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE
import io, contextlib, math
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_watch_kit as K

W, H = 390, 844
D = T['dark']
LOGO = (195, 153, 52, 12)                                  # centre, side and corner of its tile; points on 390 x 844
HELLO = ((195, 193, -50), (16, 116, 0))                    # x, y, and how far it is pulled back by its own width, in %
LISTS = (303, 146)
M = {k: v[1] for k, v in UE['motion']['value']['greeting'].items()}
RESP = UE['motion']['spring']['greeting'][1]
UNREAD = [('Bundle size regression', 'New reply · 214 steps', 'done', '19m'), ('Webhook signatures', 'New reply · 64 steps', 'done', '1h')]
NEW = ('Dark mode for settings page', 'New reply · 86 steps', 'done', 'now')
RUN = ('Dark mode for settings page', 'Updating the settings screens…', '12m')
lerp = lambda a, b, p: a + (b - a) * p
clamp = lambda x: max(0, min(1, x))


def spring(ms, r=RESP):
    """Critically damped: it never goes too far."""
    k = 2 * math.pi / r * max(0, ms) / 1000
    return 1 - (1 + k) * math.exp(-k)


small_at = lambda ms: (spring(ms - M['moveAfter']), 1 - clamp(ms / M['out']))          # (p, how much of the logo is there), ms after a second list came
large_at = lambda ms: (1 - spring(ms), clamp((ms - M['inAfter']) / M['in']))           # the same after only one is left


def chrome(th, inner):
    t = T[th]
    return margins(mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {home_btn(th)}{gpill(th, dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host', h=44, pad='0 16px', fs=15, extra='gap: 8px;')}{gbtn(th, ic('search', 20), 'Search conversations')}</div>{inner}
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=32, pad='0 10px', fs=13)}{gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=32, pad='0 10px', fs=13)}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic('plus', 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t['muted']}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</span></div>''')


# ---------------------------------------------------------------- where everything is
def at(p, there):
    return {'logo': f'opacity: {there:.3f}; transform: scale({lerp(M["scale"], 1, there):.3f})', 'big': f'opacity: {there:.3f}',
            'hello': f'transform: translate({lerp(HELLO[0][0], HELLO[1][0], p):.2f}px, {lerp(HELLO[0][1], HELLO[1][1], p):.2f}px)', 'back': f'transform: translateX({lerp(HELLO[0][2], HELLO[1][2], p):.2f}%)',
            'lists': f'transform: translateY({lerp(LISTS[0], LISTS[1], p):.2f}px)'}


def parts(th, cls=None, p=0.0, lists='', there=None):
    """cls: animated classes per part; without them the still picture at p."""
    t, st, (x, y, side, r) = T[th], at(p, 1 - p if there is None else there), LOGO
    a = lambda k: f'class="{cls[k]}" style="' if cls else f'style="{st[k]}; '
    return (f'<span {a("logo")}position: absolute; left: {x - side / 2:.0f}px; top: {y - side / 2:.0f}px" aria-hidden="true">{app_icon(th, side, r)}</span>'
            f'<h1 {a("big")}position: absolute; left: 28px; right: 28px; top: 219px; margin: 0; text-align: center; font-size: 27px; line-height: 35px; font-weight: 700; letter-spacing: -0.02em; text-wrap: balance; color: {t["ink"]}">I’m PocketIon, your Personal Dev Agent.</h1>'
            f'<div {a("lists")}position: absolute; left: 16px; right: 16px; top: 0">{lists}</div>'
            f'<div {a("hello")}position: absolute; left: 0; top: 0"><span {a("back")}position: absolute; left: 0; top: 0; font-size: 15px; line-height: 20px; white-space: nowrap; color: {t["sec"]}">Welcome back, Alex</span></div>')


def two_lists(th, running=1.0):
    u = list_head(th, 'Unread · 2', list_action(th, 'read')) + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_unread(th, x) for x in UNREAD])
    r = list_head(th, 'Running · 1') + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_run(th, RUN)])
    return u + (f'<div style="padding-top: 8px; opacity: {running:.2f}">{r}</div>' if running else '')


# ---------------------------------------------------------------- motion
UP, DOWN, BACK, END = 1.4, 4.6, 7.2, 8.0


def motion(th='light'):
    """1.4 a task starts, Running appears: the greeting gets small · 4.6 the task is done, one list is left: it gets large
    again · 7.2 the new row was read."""
    L = K.Loop('hg', END)
    N, t, d = L.N, T[th], .45
    ms = list(range(0, 481, 20)) + [540, 620, 720]
    now = [(0, 0, 1)] + [(UP + m / 1000, *(small_at(m) if m < 720 else (1, 0))) for m in ms] + [(DOWN + m / 1000, *(large_at(m) if m < 720 else (0, 1))) for m in ms] + [(N, 0, 1)]
    cls = {k: L.an('$', [(s, at(p, x)[k]) for s, p, x in now], at(0, 1)[k] + '; ', 'linear') for k in at(0, 1)}
    fold = lambda h, on, off: L.an('$', [(0, 'height: 0px; opacity: 0'), (on, 'height: 0px; opacity: 0'), (on + d, f'height: {h}px; opacity: 1'), (off, f'height: {h}px; opacity: 1'), (off + d - .1, 'height: 0px; opacity: 0'), (N, 'height: 0px; opacity: 0')], 'height: 0px; overflow: hidden; ')
    cnt = lambda a, b: f'<span style="position: relative; display: inline-grid"><span class="{L.show((0, DOWN), (BACK, N))}" style="grid-area: 1 / 1">{a}</span><span class="{L.show((DOWN + .05, BACK))}" style="grid-area: 1 / 1">{b}</span></span>'
    line = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 44px"></div>'
    head = list_head(th, 'Unread · 2', list_action(th, 'read')).replace('>2</span>', f'>{cnt(2, 3)}</span>', 1)
    card = f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden"><div class="{fold(57, DOWN, BACK)}">{HU.r_unread(th, NEW)}{line}</div>{line.join(HU.r_unread(th, x) for x in UNREAD)}</div>'
    run = f'<div class="{fold(8 + 38 + 8 + 58, UP + M["moveAfter"] / 1000, DOWN)}"><div style="height: 8px"></div>{list_head(th, "Running · 1")}<div style="height: 8px"></div>{HU.card(th, [HU.r_run(th, RUN)])}</div>'
    return chrome(th, parts(th, cls, lists=head + '<div style="height: 8px"></div>' + card + run)) + L.style()


# ---------------------------------------------------------------- spec
def spec():
    a = 312
    def cell(title, see, w, h, body, th='light', fam=''):
        t, s = T[th], a / w
        return (f'<div style="width: {a}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="display: flex; flex-direction: column; gap: 4px; min-height: 42px"><span style="font-size: 13px; font-weight: 700">{title}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
                f'<div style="width: {a}px; height: 416px; border-radius: 36px 36px 0 0; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; border-bottom: 0; box-sizing: border-box">'
                f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({s:.4f}); transform-origin: 0 0; font-size: 15px; {fam}color: {t["ink"]}">{body}</div></div></div>')
    frame = lambda title, see, now, run, th='light': cell(title, see, W, H, chrome(th, parts(th, None, now[0], two_lists(th, run), now[1])), th)
    one = (frame('0 ms', 'A second list appears.', (0, 1), 0) + frame('80 ms', 'The logo and the big line go, where they stand.', small_at(80), .1) + frame('160 ms', 'Then the rest moves. Nothing is in its way.', small_at(160), .45)
           + frame('260 ms', '“Welcome back” goes in a straight line.', small_at(260), .8) + frame('480 ms', 'One short line. The sidebar’s button hasn’t changed.', (1, 0), 1))
    two = (frame('0 ms', 'Only one list is left.', (1, 0), .99) + frame('140 ms', 'The lists and “Welcome back” make room.', large_at(140), .4) + frame('300 ms', 'The logo and the big line come back where it is free.', large_at(300), 0)
           + frame('Dark', '', (1, 0), 1, 'dark') + cell('Android', 'The same. The line is 16 there.', 412, 915, HU.and_home(), 'dark', 'font-family: Roboto, system-ui, sans-serif; '))
    th_ = lambda s_, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s_}</th>'
    td_ = lambda s_, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + D["body"]}">{s_}</td>'
    rows = [('The sidebar’s button', 'The sidebar’s icon', 'The sidebar’s icon', 'Never changes'),
            ('The logo', 'In the middle, 52', '—', f'Small: fades first, in {M["out"]} ms, and gets {round(100 - M["scale"] * 100)}% smaller. Large: comes back after {M["inAfter"]} ms, in {M["in"]}'),
            ('I’m PocketIon…', 'Title, 27', '—', 'With the logo, where it stands'),
            ('Welcome back, Alex', 'In the middle, under the logo', '16 from the left, one line', f'A straight line, begins after {M["moveAfter"]} ms. Subhead 15 in both'),
            ('The lists', 'Under the title', '10 under that line', 'With “Welcome back”')]
    tab = ('<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(('', 'Large', 'Small', 'On the way'), ('19%', '22%', '23%', '36%'))) + '</tr>' + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(x)) + '</tr>' for x in rows) + '</table>')
    rules = [('When', 'Small with two or more lists, large with one or none.'),
             ('No logo', 'Small, it stood right under the sidebar’s icon: two signs in one corner, and one did nothing. It is at the top of the sidebar. As the button it wouldn’t say that a sidebar opens; next to the button the two get read as one banner.'),
             ('No sum', 'How many there are stands beside each list’s name. A line that adds them up said the same right above. The lists start 22 higher now.'),
             ('First away, then move', 'So nothing slides through the big line, and there is one thing to follow.'),
             ('Turning around', f'What moves is one value, a spring without a bounce ({RESP} s, damping 1); what fades has its own. Each goes back from where it is.'),
             ('Cheap', 'Position, scale and opacity. Nothing crosses the bar, no blur, no text that changes its size.'),
             ('Not on launch', 'The first picture already has the right size.'),
             ('Reduce Motion', 'A 200 ms fade, nothing travels.'),
             ('Read aloud', '“Open sidebar, button”, “Welcome back, Alex”, then the lists with their numbers.'),
             ('Android', 'The same values. The large greeting stands at the left there, so the line goes straight up.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 11px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5"><span style="width: 150px; flex: none; font-weight: 600">{x}</span><span style="color: {D["body"]}">{b}</span></div>' for x, b in rules)
    hd = lambda s_: f'<div style="font-size: 16px; font-weight: 700; padding-bottom: 12px">{s_}</div>'
    h2 = lambda s_: f'<div style="font-size: 20px; font-weight: 700; padding-bottom: 16px">{s_}</div>'
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Home’s greeting, large and small</h1>
  <span style="font-size: 15px; color: {D["sec"]}">Small it is one short line: no logo, no sum. In motion: v2-ios-home-greeting-motion.</span></div>
  <div>{h2("It gets small")}<div style="display: flex; justify-content: space-between">{one}</div></div>
  <div>{h2("It gets large again")}<div style="display: flex; justify-content: space-between">{two}</div></div>
  <div style="display: flex; align-items: flex-start; gap: 56px"><div style="width: 800px; flex: none">{hd("What moves")}{tab}</div><div style="flex: 1; min-width: 0">{hd("Rules")}{lst}</div></div>
</div>'''


if __name__ == '__main__':
    page('v2-ios-home-greeting-motion', 'PocketIon · Home · The greeting gets small and large (motion)', motion('light'), W, H, 'light')
    page('v2-ds-home-greeting', 'PocketIon · Home’s greeting, large and small', spec(), 1720, 1816, 'dark', bg='#0B0C0E')
    print('home greeting ok')
