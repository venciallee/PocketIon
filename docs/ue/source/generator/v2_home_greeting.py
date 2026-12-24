"""Home's greeting has two sizes: large in the middle when at most one list is there, small at the top left when there are
two or more. Until now one faded into the other. Now the icon and "Welcome back" are the same two views in both, and they
travel: up and to the left when the greeting gets small, down and to the right when it gets large again. One progress value
from 0 to 1 drives everything; only position, scale and opacity change. Synthetic text only (AGENTS.md)."""
from v2common import *
import io, contextlib, math
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_watch_kit as K

W, H = 390, 844
D = T['dark']
# large → small, in points on 390 × 844
ICON = ((169, 127, 1), (16, 116, 40 / 52))
HELLO = ((195, 193, -50), (68, 116, 0))                    # x, y, and how far it is pulled back by its own width, in %
LISTS = (303, 168)
UNREAD = [('Bundle size regression', 'New reply · 214 steps', 'done', '19m'), ('Webhook signatures', 'New reply · 64 steps', 'done', '1h')]
NEW = ('Dark mode for settings page', 'New reply · 86 steps', 'done', 'now')
RUN = ('Dark mode for settings page', 'Updating the settings screens…', '12m')
lerp = lambda a, b, p: a + (b - a) * p
spring = lambda ms, r=.4: 1 - (1 + 2 * math.pi / r * ms / 1000) * math.exp(-2 * math.pi / r * ms / 1000)      # critically damped: it never overshoots
clamp = lambda x: max(0, min(1, x))


def chrome(th, inner):
    t = T[th]
    return margins(mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar')}{gpill(th, dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host', h=44, pad='0 16px', fs=15, extra='gap: 8px;')}{gbtn(th, ic('search', 20), 'Search conversations')}</div>{inner}
  <div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=32, pad='0 10px', fs=13)}{gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=32, pad='0 10px', fs=13)}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic('plus', 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t['muted']}">Ask anything, @ files, / actions</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</span></div>''')


# ---------------------------------------------------------------- where everything is at progress p
def at(p):
    """The icon leads in a straight line. The text follows under it and tucks in beside it: x = p^2.5, y = p^4, so the two
    keep 5 points between them all the way. The counts hang under the text; the big line fades before anything reaches it."""
    q, r = p ** 2.5, p ** 4
    hx, back, hy = lerp(HELLO[0][0], HELLO[1][0], q), lerp(HELLO[0][2], HELLO[1][2], q), lerp(HELLO[0][1], HELLO[1][1], r)
    return {'icon': f'transform: translate({lerp(ICON[0][0], ICON[1][0], p):.2f}px, {lerp(ICON[0][1], ICON[1][1], p):.2f}px) scale({lerp(1, ICON[1][2], p):.4f})',
            'hello': f'transform: translate({hx:.2f}px, {hy:.2f}px)', 'back': f'transform: translateX({back:.2f}%)',
            'big': f'opacity: {clamp(1 - p / .3):.3f}', 'small': f'opacity: {clamp((p - .72) / .28):.3f}',
            'lists': f'transform: translateY({lerp(LISTS[0], LISTS[1], p):.2f}px)'}


def parts(th, cls=None, p=0.0, lists='', count='2 unread · 1 running'):
    """cls: animated classes per part; without them the still picture at progress p."""
    t = T[th]
    st = at(p)
    a = lambda k: f'class="{cls[k]}" style="' if cls else f'style="{st[k]}; '
    return (f'<h1 {a("big")}position: absolute; left: 28px; right: 28px; top: 219px; margin: 0; text-align: center; font-size: 27px; line-height: 35px; font-weight: 700; letter-spacing: -0.02em; text-wrap: balance; color: {t["ink"]}">I’m PocketIon, your Personal Dev Agent.</h1>'
            f'<div {a("lists")}position: absolute; left: 16px; right: 16px; top: 0">{lists}</div>'
            f'<div {a("hello")}position: absolute; left: 0; top: 0"><span {a("back")}position: absolute; left: 0; top: 0; font-size: 15px; line-height: 20px; white-space: nowrap; color: {t["sec"]}">Welcome back, Alex'
            f'<span {a("small")}position: absolute; left: 0; top: 20px; font-size: 17px; line-height: 22px; font-weight: 700; letter-spacing: -0.01em; white-space: nowrap; color: {t["ink"]}">{count}</span></span></div>'
            f'<span {a("icon")}position: absolute; left: 0; top: 0; transform-origin: 0 0">{app_icon(th, 52)}</span>')


def two_lists(th, running=1.0):
    u = list_head(th, 'Unread · 2', list_action(th, 'read')) + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_unread(th, x) for x in UNREAD])
    r = list_head(th, 'Running · 1') + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_run(th, RUN)])
    return u + (f'<div style="padding-top: 8px; opacity: {running:.2f}">{r}</div>' if running else '')


# ---------------------------------------------------------------- motion
UP, DOWN, BACK = 1.6, 5.4, 8.2


def motion(th='light'):
    """1.6 a task starts, Running appears: the greeting gets small · 5.4 it is done, its row is unread, one list is left:
    the greeting is large again · 8.2 the new row was read; the round starts over."""
    L = K.Loop('hg', 9)
    N, t, d = L.N, T[th], .45
    ms = list(range(0, 331, 30)) + [380, 440, 520, 620]                  # the spring, sampled; all parts read the same value
    cls = {}
    for k in at(0):
        pts = [(0, at(0)[k])] + [(UP + m / 1000, at(spring(m) if m < 620 else 1)[k]) for m in ms] + [(DOWN + m / 1000, at(1 - spring(m) if m < 620 else 0)[k]) for m in ms] + [(N, at(0)[k])]
        cls[k] = L.an('$', pts, at(0)[k] + '; ', 'linear')
    fold = lambda h, on, off: L.an('$', [(0, 'height: 0px; opacity: 0'), (on, 'height: 0px; opacity: 0'), (on + d, f'height: {h}px; opacity: 1'), (off, f'height: {h}px; opacity: 1'), (off + d - .1, 'height: 0px; opacity: 0'), (N, 'height: 0px; opacity: 0')], 'height: 0px; overflow: hidden; ')
    cnt = lambda a, b: f'<span style="position: relative; display: inline-grid"><span class="{L.show((0, DOWN), (BACK, N))}" style="grid-area: 1 / 1">{a}</span><span class="{L.show((DOWN + .05, BACK))}" style="grid-area: 1 / 1">{b}</span></span>'
    line = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 44px"></div>'
    head = list_head(th, 'Unread · 2', list_action(th, 'read')).replace('>2</span>', f'>{cnt(2, 3)}</span>', 1)
    card = f'<div style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden"><div class="{fold(57, DOWN, BACK)}">{HU.r_unread(th, NEW)}{line}</div>{line.join(HU.r_unread(th, x) for x in UNREAD)}</div>'
    run = f'<div class="{fold(8 + 38 + 8 + 58, UP, DOWN)}"><div style="height: 8px"></div>{list_head(th, "Running · 1")}<div style="height: 8px"></div>{HU.card(th, [HU.r_run(th, RUN)])}</div>'
    return chrome(th, parts(th, cls, lists=head + '<div style="height: 8px"></div>' + card + run)) + L.style()


page('v2-ios-home-greeting-motion', 'PocketIon v4 · Home · The greeting gets small and large again (motion)', motion('light'), W, H, 'light')


# ---------------------------------------------------------------- spec
def spec():
    def frame(title, see, p, run, path=False, th='light', cut=520, s=.8):
        t = T[th]
        b = tone(th, 'blue')
        curve = 'M' + ' '.join(f'{lerp(195, 133, (i / 20) ** 2.5):.1f} {lerp(203, 126, (i / 20) ** 4):.1f}' for i in range(21))
        way = (f'<svg aria-hidden="true" width="390" height="400" style="position: absolute; left: 0; top: 0; z-index: 6" fill="none" stroke="{b}" stroke-width="1.5" stroke-dasharray="4 4"><path d="M195 153 36 136"/><path d="{curve}"/><rect x="16" y="116" width="40" height="40" rx="10"/><rect x="68" y="117" width="131" height="18" rx="5"/></svg>' if path else '')
        a = round(W * s)
        return (f'<div style="width: {a}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="display: flex; flex-direction: column; gap: 4px; min-height: 42px"><span style="font-size: 13px; font-weight: 700">{title}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
                f'<div style="width: {a}px; height: {round(cut * s)}px; border-radius: 36px 36px 0 0; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; border-bottom: 0; box-sizing: border-box">'
                f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({s}); transform-origin: 0 0; font-size: 15px; color: {t["ink"]}">{chrome(th, parts(th, None, p, two_lists(th, run)))}{way}</div></div></div>')
    P = spring
    r = (frame('0 ms', 'A second list appears. The dashes: where they go.', 0, 0, True) + frame('60 ms', 'The big line goes first.', P(60), .1) + frame('120 ms', 'The icon leads, the text follows under it.', P(120), .4)
         + frame('200 ms', 'The text goes up beside it, the counts appear.', P(200), .8) + frame('450 ms', 'Small. Back is the same, from here to there.', 1, 1))
    th_ = lambda s_, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s_}</th>'
    td_ = lambda s_, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + D["body"]}">{s_}</td>'
    rows = [('Icon', 'In the middle, 52', '16 from the left, 40', 'A straight line, x = y = p, and a scale'), ('Welcome back, Alex', 'In the middle, under the icon', 'Right of the icon', 'Follows under the icon, then goes up beside it: x = p^2.5, y = p^4. They never touch. Subhead 15 in both'),
            ('I’m PocketIon…', 'Title, 27', '—', 'Fades in place, gone at 30% of the way'), ('2 unread · 1 running', '—', 'Headline', 'Hangs under “Welcome back”, appears over the last quarter'), ('The lists', 'Under the title', 'Under the small greeting', 'Move with the same value')]
    tab = ('<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(('', 'Large', 'Small', 'On the way'), ('20%', '24%', '22%', '34%'))) + '</tr>' + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(x)) + '</tr>' for x in rows) + '</table>')
    rules = [('When', 'Small with two or more lists, large with one or none, as today.'),
             ('One value', 'A single progress from 0 to 1, one spring without a bounce (0.4 s, damping 1). Up and left, down and right are the same movement in two directions. If it changes its mind halfway it turns around from where it is.'),
             ('Cheap', 'Only position, scale and opacity. No blur, no glass, no size of text that changes, nothing that repeats. One icon and one text, not two copies that fade.'),
             ('Not on launch', 'The first picture is already the right size. It moves only when a list comes or goes while you look at Home.'),
             ('Reduce Motion', 'A 200 ms fade, as today.'),
             ('Android', 'The large greeting is at the left there, so icon and text travel mostly up. The same value and the same rules; icon 48 to 40, text 14 in both.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 11px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
    hd = lambda s_: f'<div style="font-size: 16px; font-weight: 700; padding-bottom: 12px">{s_}</div>'
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The greeting moves</h1>
  <span style="font-size: 15px; color: {D["sec"]}">The icon and “Welcome back” travel between the middle and the top left. In motion: v2-ios-home-greeting-motion.</span></div>
  <div style="display: flex; justify-content: space-between">{r}</div>
  <div style="display: flex; align-items: flex-start; gap: 56px"><div style="width: 800px; flex: none">{hd("What moves")}{tab}</div><div style="flex: 1; min-width: 0">{hd("Rules")}{lst}</div></div>
</div>'''


if __name__ == '__main__':
    page('v2-ds-home-greeting', 'PocketIon v4 · The greeting moves', spec(), 1720, 1100, 'dark', bg='#0B0C0E')
    print('home greeting ok')
