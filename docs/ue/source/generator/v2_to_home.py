"""From the launch screen into Home, like opening a present. The first picture of the app is the launch screen itself. The ring
of the mark turns once, comes off as a thin line and opens Home while it goes on turning; Home comes up from inside. What
waits for you comes out of the ring's gap and goes round with it like a planet, outwards, until it is where it belongs: amber
on an ask, green on a reply. No glow, no trails, no confetti. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE
import io, contextlib, math, os, re
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_greeting as HG
    import v2_home_unread as HU
    import v2_watch_kit as K
    import v2_pages as P

D = T['dark']
OUT = os.environ.get('OUT', '.')
IOS = dict(w=390, h=844, disc=0, r0=24.6, sw=6.6)       # the ring on the launch screen: radius and line
AND = dict(w=412, h=915, disc=160, r0=41, sw=11)
_M = {k: v[1] for k, v in UE['motion']['value']['launch'].items()}
POP, OPEN = _M['go'], _M['widen']                                    # the ring has turned; Home is open. Milliseconds
LINE = _M['line']                                              # how thin the ring gets
ION = _M['ion']                                                 # across, the size of a status dot
lerp, clamp = HG.lerp, HG.clamp
MARK = {'light': '#0C0D10', 'dark': '#F4F5F6'}
GAP0, SWEEP = -25, 305                                  # the ring starts here and runs clockwise, in degrees


def bez(x1, y1, x2, y2):
    def f(x):
        lo, hi = 0.0, 1.0
        for _ in range(30):
            m = (lo + hi) / 2
            if 3 * x1 * m * (1 - m) ** 2 + 3 * x2 * m * m * (1 - m) + m ** 3 < x: lo = m
            else: hi = m
        m = (lo + hi) / 2
        return 3 * y1 * m * (1 - m) ** 2 + 3 * y2 * m * m * (1 - m) + m ** 3
    return f


def spring(ms, resp, damp):
    """0 to 1; below damping 1 it goes a little over."""
    if ms <= 0: return 0.0
    w, t = 2 * math.pi / resp, ms / 1000
    if damp >= 1: return 1 - (1 + w * t) * math.exp(-w * t)
    d = w * math.sqrt(1 - damp * damp)
    return 1 - math.exp(-damp * w * t) * (math.cos(d * t) + damp * w / d * math.sin(d * t))


smooth = lambda a, b, x: (lambda k: k * k * (3 - 2 * k))(clamp((x - a) / (b - a)))
E_TURN, E_OPEN = bez(*UE['motion']['curve']['turn'][1:]), bez(*UE['motion']['curve']['widen'][1:])


def arc(cx, cy, r, a0=GAP0, sweep=SWEEP):
    p = lambda a: (cx + r * math.cos(math.radians(a)), cy + r * math.sin(math.radians(a)))
    (x0, y0), (x1, y1) = p(a0), p(a0 + sweep)
    return f'M{x0:.2f} {y0:.2f}A{r:.2f} {r:.2f} 0 {1 if sweep > 180 else 0} 1 {x1:.2f} {y1:.2f}'


def board_body(name):
    src = open(os.path.join(OUT, name + '.dc.html')).read()
    return src[src.index('</helmet>') + len('</helmet>'):src.rindex('</x-dc>')].strip()


# ---------------------------------------------------------------- Home, without its icon
def stored_lists(th):
    """What the phone has stored: asks and unread replies. Running comes with the computer's first answer."""
    return (list_head(th, 'Needs you · 1', list_action(th, 'approve', 1, 1)) + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_need(th, HU.NEED[0])])
            + '<div style="height: 8px"></div>' + list_head(th, 'Unread · 2', list_action(th, 'read')) + '<div style="height: 8px"></div>' + HU.card(th, [HU.r_unread(th, x) for x in HG.UNREAD]))


def home_ios(th, lists):
    """Home without its logo. Without lists it is in the middle, over the greeting; with two there is none."""
    t = T[th]
    if lists:
        return HG.chrome(th, HG.parts(th, None, 1, stored_lists(th)))
    return HG.chrome(th, f'<div style="position: absolute; left: 0; right: 0; top: 344px; text-align: center; font-size: 15px; line-height: 20px; color: {t["sec"]}">Welcome back, Alex</div>'
                     + f'<h1 style="position: absolute; left: 28px; right: 28px; top: 370px; margin: 0; text-align: center; font-size: 27px; line-height: 35px; font-weight: 700; letter-spacing: -0.02em; text-wrap: balance; color: {t["ink"]}">I’m PocketIon, your Personal Dev Agent.</h1>')


def without_icon(name, side):
    """A board's body with its first icon of this size left out, its place kept."""
    b = board_body(name)
    i = b.index(f'<span style="width: {side}px; height: {side}px; border-radius')
    j = b.index('</svg></span>', i)
    return b[:i] + f'<span style="width: {side}px; height: {side}px; flex: none">' + b[j + 6:]


SPOT = {('ios', 0): (195, 304, 52), ('ios', 2): None, ('ios', 'welcome'): (195, 244, 88), ('and', 2): None}      # centre and side of the logo there; with two lists there is none
PROMPT = '<path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/>'


def glyph(size, th, turn=0, attr='', ring=True):
    """The mark. Its ring can turn; that is how the app waits when there is nothing else on the page."""
    at_ = attr or f'transform="rotate({turn:.2f} 12 12)"'
    (d, paint), color = ring_paint(th), MARK[th]
    r = f'{d}<g {at_}><path d="{arc(12, 12, 8.2)}" stroke="{paint}"/></g>' if ring else ''
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{r}{PROMPT}</svg>')


# ---------------------------------------------------------------- what is inside
def marks(html, th, plat, lists):
    """The marks the ions land on, wrapped so that each can appear: the computer's dot, then the first rows. (html, colours)"""
    dots = r'<span[^>]*width: 8px; height: 8px;[^>]*background: (#[0-9A-Fa-f]{6})[^>]*></span>'
    tile = r'<span[^>]*width: 40px; height: 40px; border-radius: 12px; background: rgba\((?:242,184,102|240,113,103)[^>]*><svg[^>]*fill="(#[0-9A-Fa-f]{6})".*?</svg></span>' if plat == 'and' else r'<span[^>]*width: 16px; display: flex; flex: none; color: (#[0-9A-Fa-f]{6})"><svg.*?</svg></span>'
    found = sorted([(m.start(), m.end(), m.group(1)) for r in (dots, tile) for m in re.finditer(r, html, re.S)])[:4 if lists else 1]
    out, cols = html, []
    for n, (a, b, c) in reversed(list(enumerate(found))):
        out = out[:a] + f'<span data-ion="{n}" @mark{n}@>' + html[a:b] + '</span>' + out[b:]
        cols.insert(0, c)
    return out, cols


LAND = {('ios', 0): [(132, 78)], ('ios', 2): [(132, 78), (41, 221), (37, 333), (37, 390)], ('ios', 'welcome'): [], ('and', 2): [(145.5, 72), (52, 236), (52, 302), (52, 368)]}      # measured


def radius(ms, p):
    """The ring. Before it comes off it is pressed a little; then it opens to past the corners."""
    if ms <= POP: return p['r0'] * (1 - .10 * smooth(0, POP * .8, ms))
    a, reach = p['r0'] * .9, math.hypot(p['w'], p['h']) / 2 + 24
    return a * (reach / a) ** E_OPEN(clamp((ms - POP) / OPEN))


grown = lambda ms: lerp(.90, 1, spring(ms - POP - _M['homeAfter'], *UE['motion']['spring']['home'][1:3]))        # Home, from inside to its size


def lands(p, to):
    """When the ring passes the place of a mark, in ms."""
    d = math.dist((p['w'] / 2, p['h'] / 2), to)
    return next(t for t in range(POP, POP + OPEN + 1) if radius(t, p) >= d * grown(t))


def turned(ms):
    """How far the ring has turned, in degrees, clockwise."""
    return 360 * E_TURN(clamp(ms / (POP + 60))) + (_M['turnMore'] * bez(*UE['motion']['curve']['away'][1:])(clamp((ms - POP) / OPEN)) if ms > POP else 0)


BEGIN = (0, 120, 60, 180)                                # where on the ring each ion starts, in degrees from the gap


def orbit(ms, p, to, n=0):
    """Where an ion is: the first in the gap of the ring, the others beside it. It goes round, at least half a circle, slower
    and slower, until its mark is there."""
    gap, X, Y = GAP0 - (360 - SWEEP) / 2, p['w'] / 2, p['h'] / 2
    if ms <= POP: a = gap + turned(ms) + BEGIN[n]
    else:
        there, begin = math.degrees(math.atan2(to[1] - Y, to[0] - X)), gap + turned(POP) + BEGIN[n]
        way = (there - begin) % 360
        a = there - (way if way >= 180 else way + 360) * (1 - clamp((ms - POP) / (lands(p, to) - POP))) ** 1.6
    r = radius(ms, p)
    return r * math.cos(math.radians(a)), r * math.sin(math.radians(a))


# ---------------------------------------------------------------- one clock for everything
def css(name, ms, p, n=0, to=None):
    """What a part looks like ms after the app's first picture. to: the place of an ion's mark, and if it is a dot."""
    m, r = ms - POP, radius(ms, p)
    press = 1 - .10 * smooth(0, POP * .8, ms)
    if name == 'solid': return f'opacity: {1 - smooth(160, 320, m):.3f}'
    if name == 'words': return f'opacity: {1 - smooth(0, 140, m):.3f}'
    if name == 'hole': return f'--r: {r if m > 0 else 0:.1f}px'
    if name == 'ring':
        w = p['sw'] * press if m <= 0 else LINE + (p['sw'] * .9 - LINE) * (p['r0'] * .9 / r) ** .8
        return f'transform: rotate({turned(ms):.2f}deg) scale({r / 100:.4f}); stroke-width: {w:.2f}px; opacity: {1 if m < OPEN else 0}'
    if name == 'prompt': return f'transform: scale({press if m <= 0 else lerp(.9, .4, smooth(0, 120, m)):.3f}); opacity: {1 - smooth(10, 120, m):.3f}'
    if name == 'disc': return f'transform: scale({press if m <= 0 else lerp(.9, .55, smooth(0, 180, m)):.3f}); opacity: {1 - smooth(0, 160, m):.3f}'
    if name == 'page': return f'transform: scale({grown(ms):.4f})'
    if name == 'turn': return f'transform: rotate({-360 * (1 - bez(*UE['motion']['curve']['settle'][1:])(clamp((m - _M['badgeAfter']) / _M['badge']))):.2f}deg)'
    (tx, ty), is_dot = to
    t = lands(p, (tx, ty))
    if name == 'mark':
        k = 0 if ms < t else 1 + .5 * math.sin(math.pi * clamp((ms - t) / 260)) if is_dot else lerp(.35, 1, spring(ms - t, *UE['motion']['spring']['icon'][1:3]))
        return f'transform: scale({k:.3f})'
    if name == 'ion':
        (x, y), k = orbit(ms, p, (tx, ty), n), smooth(40, 180, ms) if n == 0 else smooth(0, 110, m)      # the computer's is known at once, the others come with the stored data
        return f'transform: translate({x:.2f}px, {y:.2f}px) scale({k:.3f}); opacity: {1 if k > 0 and ms < t else 0}'


def words(th, plat='ios'):
    """Two lines at the bottom of the launch screen."""
    t, b = T[th], 58 if plat == 'ios' else 79
    return (f'<span style="position: absolute; left: 0; right: 0; bottom: {b}px; text-align: center; color: {t["ink"]}"><span style="display: block; line-height: 22px">{wordmark(17, t["ink"])}</span>'
            f'<span style="display: block; margin-top: 2px; font-size: 13px; line-height: 18px; color: {t["sec"]}">Your Personal Dev Agent</span></span>')


def scene(at, sys='light', app='light', plat='ios', lists=0, home=None):
    """at(name, n, to) gives the attribute that moves a part: a style for one moment or a class for the loop."""
    p = IOS if plat == 'ios' else AND
    X, Y = p['w'] / 2, p['h'] / 2
    spot = SPOT[(plat, lists)]
    body, cols = marks(home or home_ios(app, lists), app, plat, lists)
    to = [(xy, plat == 'ios' and n != 1 or n == 0) for n, xy in enumerate(LAND[(plat, lists)])]
    body = re.sub(r'@mark(\d)@', lambda m: at('mark', int(m.group(1)), to[int(m.group(1))], 'display: inline-flex; flex: none'), body)
    icon = ''
    if spot:
        cx, cy, side = spot
        tl = app_icon(app, 96, 22)
        icon = tl[:tl.index('<svg')] + glyph(72, app, attr=at('turn', 0, 0, 'transform-origin: 12px 12px')) + tl[tl.index('</svg>') + 6:]
        icon = f'<span style="position: absolute; left: {cx - 48}px; top: {cy - 48}px; width: 96px; height: 96px; transform: scale({side / 96:.4f})">{icon}</span>'
    k = p['r0'] / 8.2 * 24
    ions = ''.join(f'<circle r="{ION / 2}" fill="{c}" {at("ion", n, to[n])}/>' for n, c in enumerate(cols))
    disc = f'<span {at("disc", 0, 0, f"""position: absolute; z-index: 21; left: {X - 80}px; top: {Y - 80}px; width: 160px; height: 160px; border-radius: 80px; background: {T[sys]["card"]}""")}></span>' if p['disc'] else ''
    inner = .84 if sys == app else .975                  # a soft edge; from dark to light a clean one, soft would look like smoke
    hole = f'radial-gradient(circle at {X}px {Y}px, {rgba(T[sys]["canvas"], 0)} calc(var(--r) * {inner}), {T[sys]["canvas"]} var(--r))'
    return (f'<div style="position: absolute; inset: 0; background: {T[app]["canvas"]}"><div {at("page", 0, 0, "position: absolute; inset: 0")}>{body}{icon}</div></div>'
            f'<div {at("hole", 0, 0, f"position: absolute; inset: 0; z-index: 19; background: {hole}")}></div><div {at("solid", 0, 0, f"""position: absolute; inset: 0; z-index: 20; background: {T[sys]["canvas"]}""")}></div><div {at("words", 0, 0, "position: absolute; inset: 0; z-index: 21")}>{words(sys, plat)}</div>{disc}'
            f'<svg aria-hidden="true" width="{p["w"]}" height="{p["h"]}" style="position: absolute; inset: 0; z-index: 22; overflow: visible" fill="none" stroke-linecap="round"><g transform="translate({X} {Y})">{ring_paint(sys, 100, 0, "-big")[0]}<path d="{arc(0, 0, 100)}" stroke="{ring_paint(sys, 100, 0, "-big")[1]}" vector-effect="non-scaling-stroke" {at("ring")}/>{ions}</g></svg>'
            f'<span {at("prompt", 0, 0, f"position: absolute; z-index: 23; left: {X - k / 2:.1f}px; top: {Y - k / 2:.1f}px; width: {k:.1f}px; height: {k:.1f}px")}>{glyph(round(k), sys, ring=False)}</span>')


def still(ms, sys='light', app='light', plat='ios', lists=0, home=None):
    p = IOS if plat == 'ios' else AND
    return scene(lambda name, n=0, to=None, st='': f'style="{st + "; " if st else ""}{css(name, ms, p, n, to)}"', sys, app, plat, lists, home)


# ---------------------------------------------------------------- motion
GO, N, BACK = .7, 4.4, 4.0                  # the app's first picture, one round of the board, the launch screen again
PROP = "<style>@property --r{syntax:'<length>';inherits:true;initial-value:0px}</style>"


def loop(tag, sys='light', app='light', plat='ios', lists=0, home=None, at=520):
    """The still picture is `at` ms after the first one."""
    p = IOS if plat == 'ios' else AND
    L = K.Loop(tag, N)
    ts = list(range(0, 1441, 20))
    memo = {}

    def cls(name, n=0, to=None, st=''):
        if (name, n) not in memo:
            f = lambda ms: css(name, ms, p, n, to)
            pts = [(0, f(0))] + [(GO + m / 1000, f(m)) for m in ts]
            if name in ('solid', 'words'): pts += [(BACK, 'opacity: 0'), (BACK + .2, 'opacity: 1'), (N, 'opacity: 1')]
            elif name in ('ring', 'prompt', 'disc'):
                a, z = f(0), f(1440)
                pts += [(BACK + .2, z), (BACK + .201, a.rsplit('opacity', 1)[0] + 'opacity: 0'), (N, a.rsplit('opacity', 1)[0] + 'opacity: 1')]
            else:
                end = f(99999)
                pts += [(GO + 1.7, end), (BACK + .25, end), (BACK + .251, f(0)), (N, f(0))]
            memo[(name, n)] = L.an('$', pts, f(at) + '; ', 'linear')
        return f'class="{memo[(name, n)]}"' + (f' style="{st}"' if st else '')
    return scene(cls, sys, app, plat, lists, home) + PROP + L.style()


# ---------------------------------------------------------------- spec
SEC, INK, BODY = D['sec'], D['ink'], D['body']
h2 = lambda x, s='': f'<div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 16px"><h2 style="margin: 0; font-size: 22px; font-weight: 700">{x}</h2>' + (f'<span style="font-size: 14px; color: {SEC}">{s}</span>' if s else '') + '</div>'
rowf = lambda *a: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(a)}</div>'


def shot(k, see, body, th='light', plat='ios', s=.64, m=64):
    p = IOS if plat == 'ios' else AND
    w, h = round(p['w'] * s), round(p['h'] * s)
    fam = 'Inter, system-ui, sans-serif' if plat == 'ios' else 'Roboto, system-ui, sans-serif'
    return (f'<div style="width: {w}px; display: flex; flex-direction: column; gap: 12px"><span style="display: flex; flex-direction: column; gap: 4px; min-height: {m}px"><span style="font-size: 15px; font-weight: 700">{k}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{see}</span></span>'
            f'<div style="width: {w}px; height: {h}px; border-radius: {30 if plat == "ios" else 24}px; overflow: hidden; position: relative; background: {T[th]["canvas"]}; box-shadow: 0 0 0 1px {D["hair2"]}"><div style="position: absolute; left: 0; top: 0; width: {p["w"]}px; height: {p["h"]}px; transform: scale({s}); transform-origin: 0 0; font-family: {fam}; font-size: {15 if plat == "ios" else 16}px; color: {T[th]["ink"]}">{body}</div></div></div>')


def spec():
    one = rowf(shot('0 ms', 'The app’s first picture is the launch screen, to the pixel.', still(0)), shot('200 ms', 'The ring turns once, like a lid. In its gap, turning with it, the computer’s dot.', still(200)),
               shot('420 ms', 'It comes off and gets thin. The words are gone.', still(420)), shot('540 ms', 'It opens Home. The dot goes round, outwards.', still(545)),
               shot('640 ms', 'Slower and slower, like a planet far out.', still(640)), shot('1000 ms', 'The dot is where it belongs: the computer is online.', still(9999)))
    two = rowf(shot('With something in it', 'What waits goes round too, each dot in the colour of its mark.', still(480, 'dark', 'dark', lists=2), 'dark'), shot('640 ms', 'Each stays where it belongs: amber on an ask, green on a reply.', still(640, 'dark', 'dark', lists=2), 'dark'),
               shot('Phone dark, app light', 'From the phone’s colour into the app’s.', still(590, 'dark', 'light', lists=2)),
               shot('No computer yet', 'It opens Welcome. The ring is empty.', still(590, 'dark', 'dark', lists='welcome', home=without_icon('v2-ios-welcome', 88)), 'dark'),
               shot('Android', 'The system’s disc goes with the lid.', still(590, 'dark', 'dark', 'and', 2, board_body('v2-and-home-running')), 'dark', 'and', 540 / 915),
               shot('From a notification', 'No turning. The launch colour fades, 200 ms.', board_body('v2-ios-chat') + f'<div style="position: absolute; inset: 0; z-index: 30; background: {rgba(D["canvas"], .6)}"></div>', 'dark'))
    parts = P.table(['', 'When', 'What it does'], [
        ('The ring turns', '0 to 300 ms', 'Once round, slow, fast, slow. The mark gets 10% smaller, as if pressed. Goes on turning if Home isn’t ready, up to 800 ms.'),
        ('It opens', '300 to 1000 ms', 'From 22 to past the corners, slow at first. The line goes from 5.9 to 1.5. It turns 200° more. Inside it Home, outside the launch colour, with a soft edge; a clean one when the two appearances differ.'),
        ('The prompt, the words', '300 to 440 ms', 'Both fade; the prompt gets small.'),
        ('Home', 'from 400 ms', 'From 90% to its size, a spring with a small overshoot (0.6 s, 0.8). In one piece.'),
        ('The logo in Home', '400 to 1200 ms', 'Its ring turns out, once, and stands. With two or more lists Home has no logo, and this is left out.'),
        ('Ions', 'from 40 ms', 'Dots of 8, at most four: the computer and the first three rows. The first turns in the gap from the start; the others join on the ring when it opens. Each goes round at least half a circle, slower and slower. When the ring passes its mark, the dot stays there and is the mark; it swells once.'),
        ('Your finger', 'from 300 ms', 'Home takes taps and typing. Nothing waits for the end.')], ['20%', '22%', '58%'])
    when = P.table(['Opened how', 'What you see'], [
        ('From its icon, was not running', 'All of it.'), ('Back from the background', 'Nothing. Home is there.'), ('Notification, link, Share, widget', 'The launch colour fades, 200 ms.'), ('Reduce Motion, animations off', 'The launch colour fades, 200 ms.'), ('No computer yet', 'It opens Welcome. No ions.'), ('Nothing waits', 'One ion, for the computer.')], ['46%', '54%'])
    why = P.table(['Why it flashes today', 'What ends it'], [
        ('Home is drawn before the stored data is read. For a moment it says No Project and has no lists; then the greeting jumps to the top.', 'Home is shown when the data is there. If it takes longer than 800 ms it is shown as it is, and what comes later moves in the usual way.'),
        ('The launch screen’s icon and Home’s stand in two places. One fades into the other.', 'The first is gone before the second is seen.'),
        ('The launch screen has the phone’s colours. The app can be set to others.', 'It opens on the app’s colours instead of cutting to them.'),
        ('Android: the first picture can be Welcome, while the stored computer is still being read.', 'The same: shown when it is known.')], ['54%', '46%'])
    cheap = P.table(['', ''], [
        ('Few things', 'One line in blue and gold, one colour with a hole, four dots, one page that gets 10% larger. No blur, no glow, no picture of the page.'), ('iPhone', 'Core Animation for ring, hole and ions, SwiftUI’s own animations for the page. The main thread is busy at launch; these don’t need it.'),
        ('Android', 'Drawn in the draw phase, nothing is composed or measured again.'), ('Afterwards', 'All of it is removed.')], ['20%', '80%'])
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 48px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">From the launch screen into Home</h1>
  <span style="font-size: 15px; color: {SEC}">Like opening a present. The ring turns and comes off; what your agents did goes round it like planets and lands in Home. Times from the app’s first picture. It moves in the boards named launch-motion.</span></div>
  {one}
  {two}
  {rowf(f'<div style="width: 788px">{h2("What moves")}{parts}</div>', f'<div style="width: 788px">{h2("When")}{when}</div>')}
  {rowf(f'<div style="width: 788px">{h2("The flash")}{why}</div>', f'<div style="width: 788px">{h2("Why it stays smooth")}{cheap}</div>')}
</div>"""


SPEC_H = 2396
if __name__ == '__main__':
    F = "Roboto, system-ui, -apple-system, sans-serif"
    page('v2-ds-launch-motion', 'PocketIon v7 · From the launch screen into Home', spec(), 1720, SPEC_H, 'dark', bg='#0B0C0E')
    page('v2-ios-launch-motion', 'PocketIon v7 · Launch into Home (motion)', loop('la'), 390, 844, 'light')
    page('v2-ios-launch-motion-dark', 'PocketIon v7 · Launch into Home with lists, dark (motion)', loop('lb', 'dark', 'dark', lists=2, at=640), 390, 844, 'dark')
    page('v2-and-launch-motion', 'PocketIon v7 · Android · Launch into Home (motion)', loop('lc', 'dark', 'dark', 'and', 2, board_body('v2-and-home-running'), at=640), 412, 915, 'dark', family=F, font_size=16)
    print('launch motion ok')
