"""The computer's capsule at the top of Home, from offline to online and while it falls behind. One mark on the left changes shape: a
dot when the state stands, a ring while connecting, a dot with a halo that breathes while syncing. What the app knows changes every few
seconds; settle() decides what of it is shown. The figure "What you see" is drawn from settle(), so rule and picture can't differ.
Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE
import io, contextlib, math
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_greeting as HG
    import v2_watch_kit as K
    import v2_pages as P
    import v2_to_home as LM

D = T['dark']
SEC, INK, BODY = D['sec'], D['ink'], D['body']
NAME = 'MacBook Pro'
W1, W2 = 72, 72                              # " · Syncing", " · Delayed" at 15/600: as wide, so the capsule keeps its width
BREATH = sum(UE['motion']['value']['computer'][k][1] for k in ('haloIn', 'haloOut')) / 1000                                # seconds, in and out
SHOW, SAY, LATE, HOLD = (UE['wait'][k][0] / 1000 for k in ('show', 'say', 'wayOut', 'hold'))


# ---------------------------------------------------------------- what of it is shown
def settle(facts, end, start='online', dt=.05):
    """facts: (second, online | behind | late | offline). behind = a check is on its way, late = a check has failed.
    Gives (second, online | syncing | late | offline), only where the capsule changes."""
    out, shown, since, fine, gone, i, raw = [(0, start)], start, None, None, None, 0, start
    for n in range(int(round(end / dt)) + 1):
        now = n * dt
        while i < len(facts) and facts[i][0] <= now + 1e-9:
            raw, i = facts[i][1], i + 1
        new = shown
        if raw == 'offline':
            gone = now if gone is None else gone
            new = 'offline' if now - gone >= SHOW - 1e-9 else shown
            since = fine = None
        else:
            gone = None
            if raw == 'online':
                fine = now if fine is None else fine
                if shown in ('online', 'offline') or now - fine >= SAY - 1e-9:
                    new, since = 'online', None
            else:
                fine, since = None, now if since is None else since
                if shown != 'late' and now - since >= SAY - 1e-9:
                    new = 'late' if raw == 'late' and now - since >= LATE - 1e-9 else 'syncing'
        if new != shown:
            shown = new
            out.append((round(now, 2), shown))
    return out


def ring_svg(color, track, part=.28, size=14, cls='', arc_cls=''):
    c = 2 * math.pi * 6
    return (f'<svg {cls} width="{size}" height="{size}" viewBox="0 0 14 14" fill="none" stroke-width="1.8" stroke-linecap="round" aria-hidden="true" style="position: absolute; inset: 0; transform-origin: 50% 50%"><circle cx="7" cy="7" r="6" stroke="{track}"/>'
            f'<circle {arc_cls} cx="7" cy="7" r="6" stroke="{color}" stroke-dasharray="{c * part:.2f} 99"/></svg>')


def halo_(color, op=1.0, cls=''):
    """24 across, drawn once: soft, brightest behind the dot. Only its size and opacity change."""
    g = f'radial-gradient(circle, {rgba(color, .60)} 30%, {rgba(color, .34)} 55%, {rgba(color, 0)} 100%)'
    return f'<span {cls} style="position: absolute; left: -5px; top: -5px; width: 24px; height: 24px; border-radius: 12px; background: {g.replace("circle", "circle closest-side")}{"" if cls else f"; opacity: {op}"}"></span>'


def disc(d, color, op=1.0, cls=''):
    o = (14 - d) / 2
    st = f'opacity: {op}' if not cls else ''
    return f'<span {cls} style="position: absolute; left: {o}px; top: {o}px; width: {d}px; height: {d}px; border-radius: {d / 2}px; background: {color}; {st}"></span>'


def shell(th, mark_, text, most=None):
    t = T[th]
    room = f' max-width: {most}px;' if most else ''
    return (f'<span style="display: inline-flex; align-items: center; gap: 8px; height: 44px; padding: 0 16px; box-sizing: border-box; border-radius: 22px; font-size: 15px; font-weight: 600; white-space: nowrap; color: {t["ink"]};{room} {glass(th)}">'
            f'<span style="width: 14px; height: 14px; position: relative; flex: none">{mark_}</span><span style="display: inline-flex{"; flex: 1; min-width: 0" if most else ""}">{text}</span>{ic("chev_d", 14, t["sec"], 2.4)}</span>')


def capsule(th, state, breath=1.0):
    g, c, a = tone(th, 'emerald'), tone(th, 'coral'), tone(th, 'amber')
    t = T[th]
    word = lambda w: f'{NAME}<span style="white-space: pre"> · {w}</span>'
    return {'offline': lambda: shell(th, disc(8, c), word('Offline')), 'connecting': lambda: shell(th, ring_svg(t['ink'], t['hair2']), NAME), 'closing': lambda: shell(th, ring_svg(g, t['hair2'], .8), NAME),
            'syncing': lambda: shell(th, halo_(g, .25 + .70 * breath) + disc(8, g), NAME), 'long': lambda: shell(th, halo_(g, .25 + .70 * breath) + disc(8, g), word('Syncing')),
            'narrow': lambda: shell(th, halo_(g, .25 + .70 * breath) + disc(8, g), '<span style="min-width: 0; overflow: hidden; text-overflow: ellipsis">studio-mac-mini-berlin</span><span style="white-space: pre; flex: none"> · Syncing</span>', 254),
            'online': lambda: shell(th, disc(8, g), NAME), 'late': lambda: shell(th, disc(8, a), word('Delayed'))}[state]()


# ---------------------------------------------------------------- motion
OFF, CON, ON, DONE, LOST, N = 0, 1.6, 3.6, 7.8, 9.4, 10.0


def motion_capsule(th, tag):
    """1.6 it connects · 3.6 connected, it syncs · 7.8 up to date · 9.4 lost again; the round starts over."""
    L = K.Loop(tag, N)
    t = T[th]
    g, c = tone(th, 'emerald'), tone(th, 'coral')
    red = L.an('$', [(0, 'opacity: 1; transform: scale(1)'), (CON, 'opacity: 1; transform: scale(1)'), (CON + .2, 'opacity: 0; transform: scale(1.5)'), (LOST, 'opacity: 0; transform: scale(1)'), (LOST + .2, 'opacity: 1; transform: scale(1)'), (N, 'opacity: 1; transform: scale(1)')], 'opacity: 1; ', 'ease-out')
    turn = L.an('transform: rotate($deg)', [(0, 0), (CON, 0), (ON, 720), (ON + .22, 800), (N, 800)], '', 'linear')
    ring = L.an('$', [(0, 'opacity: 0; transform: scale(.57)'), (CON, 'opacity: 0; transform: scale(.57)'), (CON + .2, 'opacity: 1; transform: scale(1)'), (ON + .22, 'opacity: 1; transform: scale(1)'), (ON + .40, 'opacity: 0; transform: scale(.57)'), (N, 'opacity: 0; transform: scale(.57)')], 'opacity: 0; ', 'ease-out')
    full = 2 * math.pi * 6
    arc_ = L.an('$', [(0, f'stroke-dasharray: {full * .28:.2f} 99; stroke: {t["ink"]}'), (ON, f'stroke-dasharray: {full * .28:.2f} 99; stroke: {t["ink"]}'), (ON + .22, f'stroke-dasharray: {full:.2f} 99; stroke: {g}'), (N - .01, f'stroke-dasharray: {full:.2f} 99; stroke: {g}'), (N, f'stroke-dasharray: {full * .28:.2f} 99; stroke: {t["ink"]}')], '', 'linear')
    green = L.an('$', [(0, 'opacity: 0; transform: scale(1.6)'), (ON + .2, 'opacity: 0; transform: scale(1.6)'), (ON + .3, 'opacity: 1; transform: scale(1.2)'), (ON + .48, 'opacity: 1; transform: scale(1)'), (LOST, 'opacity: 1; transform: scale(1)'), (LOST + .2, 'opacity: 0; transform: scale(1)'), (N, 'opacity: 0; transform: scale(1)')], 'opacity: 0; ', 'ease-out')
    pts, s = [(0, 'opacity: 0; transform: scale(.4)'), (ON + .3, 'opacity: 0; transform: scale(.4)')], ON + .3
    while s + BREATH <= DONE + .01:
        pts += [(s + BREATH / 2, 'opacity: .95; transform: scale(1)'), (s + BREATH, 'opacity: .25; transform: scale(.6)')]
        s += BREATH
    halo = L.an('$', pts + [(s + .25, 'opacity: 0; transform: scale(.4)'), (N, 'opacity: 0; transform: scale(.4)')], 'opacity: 0; ', 'ease-in-out')
    wide = L.an('$', [(0, 'max-width: 72px; opacity: 1'), (CON, 'max-width: 72px; opacity: 1'), (CON + .32, 'max-width: 0px; opacity: 0'), (LOST, 'max-width: 0px; opacity: 0'), (LOST + .32, 'max-width: 72px; opacity: 1'), (N, 'max-width: 72px; opacity: 1')], 'max-width: 72px; ')
    m = (halo_(g, cls=f'class="{halo}"') + f'<span class="{ring}" style="position: absolute; inset: 0">' + ring_svg(t['ink'], t['hair2'], cls=f'class="{turn}"', arc_cls=f'class="{arc_}"') + '</span>'
         + disc(8, g, cls=f'class="{green}"') + disc(8, c, cls=f'class="{red}"'))
    word = f'{NAME}<span class="{wide}" style="display: inline-block; overflow: hidden; white-space: pre; vertical-align: top"> · Offline</span>'
    return shell(th, m, word), L


def motion_home(th='light', made=motion_capsule, tag='hs'):
    """Home as it is without lists, its capsule in motion."""
    cap, L = made(th, tag)
    b = LM.home_ios(th, 0)
    i = b.index(NAME)
    a = max(b.rindex('<a ', 0, i), b.rindex('<button', 0, i)) if '<a ' in b[:i] else b.rindex('<button', 0, i)
    tag = 'a' if b[a:a + 3] == '<a ' else 'button'
    e = b.index(f'</{tag}>', i) + len(tag) + 3
    icon = f'<span style="position: absolute; left: 169px; top: 278px">{app_icon(th, 52)}</span>'
    return b[:a] + cap + b[e:] + icon + L.style()


def motion_late(th, tag='hl'):
    """1.5 it falls behind, nothing shows · 3.5 Syncing · 8.5 Delayed (10 s in the app) · 13 Online again. The round is 15 s."""
    BEHIND, WORD, BAD, BACK, end = 1.5, 3.5, 8.5, 13.0, 15.0
    L, t = K.Loop(tag, end), T[th]
    g, a = tone(th, 'emerald'), tone(th, 'amber')
    dot_ = L.an('background: $', [(0, g), (BAD, g), (BAD + .3, a), (BACK, a), (BACK + .3, g), (end, g)], f'background: {g}; ', 'linear')
    pts, x = [(0, 'opacity: 0; transform: scale(.4)'), (WORD, 'opacity: 0; transform: scale(.4)')], WORD
    while x + BREATH <= BAD + .01:
        pts += [(x + BREATH / 2, 'opacity: .95; transform: scale(1)'), (x + BREATH, 'opacity: .25; transform: scale(.6)')]
        x += BREATH
    halo = L.an('$', pts + [(BAD, 'opacity: .5; transform: scale(.75)'), (BAD + .25, 'opacity: 0; transform: scale(.4)'), (end, 'opacity: 0; transform: scale(.4)')], 'opacity: 0; ', 'ease-in-out')
    room = L.an('width: $px', [(0, 0), (WORD, 0), (WORD + .32, W1), (BAD, W1), (BAD + .32, W2), (BACK, W2), (BACK + .32, 0), (end, 0)], 'width: 0; ')
    up, mid, down = 'opacity: 0; transform: translateY(-6px)', 'opacity: 1; transform: none', 'opacity: 0; transform: translateY(6px)'
    one = L.an('$', [(0, down), (WORD + .06, down), (WORD + .26, mid), (BAD, mid), (BAD + .12, up), (BAD + .13, down), (end, down)], 'opacity: 0; ', 'ease-out')
    two = L.an('$', [(0, down), (BAD + .06, down), (BAD + .26, mid), (BACK, mid), (BACK + .12, up), (BACK + .13, down), (end, down)], 'opacity: 0; ', 'ease-out')
    m = halo_(g, cls=f'class="{halo}"') + f'<span class="{dot_}" style="position: absolute; left: 3px; top: 3px; width: 8px; height: 8px; border-radius: 4px"></span>'
    w = lambda c, x: f'<span class="{c}" style="position: absolute; left: 0; top: 0; white-space: pre"> · {x}</span>'
    return shell(th, m, f'{NAME}<span class="{room}" style="display: inline-block; position: relative; height: 1.2em; overflow-x: clip; overflow-y: visible; vertical-align: top">{w(one, "Syncing")}{w(two, "Delayed")}</span>'), L


# ---------------------------------------------------------------- spec
h2, rowf = LM.h2, LM.rowf


def stage(k, see, state, w=304, s=1.1, breath=1.0):
    two = ''.join(f'<div style="height: 108px; display: flex; align-items: center; justify-content: center; background: {T[th]["canvas"]}"><span style="transform: scale({s}); display: inline-flex">{capsule(th, state, breath)}</span></div>' for th in ('light', 'dark'))
    return (f'<div style="width: {w}px; display: flex; flex-direction: column; gap: 12px"><span style="display: flex; flex-direction: column; gap: 4px; min-height: 64px"><span style="font-size: 15px; font-weight: 700">{k}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{see}</span></span>'
            f'<div style="border-radius: 20px; overflow: hidden; box-shadow: 0 0 0 1px {D["hair2"]}">{two}</div></div>')


def swap():
    """Syncing gives way to Delayed, four moments."""
    t, g, a = T['dark'], tone('dark', 'emerald'), tone('dark', 'amber')
    mix = lambda k: f'color-mix(in srgb, {a} {round(k * 100)}%, {g})'
    ms = [(0, 1, 0, 0, 1.0, 0, 6, 0), (80, .34, -4, .35, .6, .1, 5, .27), (160, 0, -6, .8, .3, .65, 2, .53), (320, 0, -6, 1, 0, 1, 0, 1)]
    out = ''
    for at, o1, y1, wide, ha, o2, y2, k in ms:
        w = lambda x, o, y: f'<span style="position: absolute; left: 0; top: 0; white-space: pre; opacity: {o}; transform: translateY({y}px)"> · {x}</span>'
        cap = shell('dark', (halo_(g, ha) if ha else '') + disc(8, mix(k)), f'{NAME}<span style="display: inline-block; position: relative; width: {W1 + (W2 - W1) * wide:.0f}px; height: 1.2em; overflow-x: clip; overflow-y: visible; vertical-align: top">{w("Syncing", o1, y1)}{w("Delayed", o2, y2)}</span>')
        out += f'<div style="display: flex; flex-direction: column; gap: 16px; align-items: center; width: 380px"><span style="transform: scale(1.2); display: inline-flex; height: 64px; align-items: center">{cap}</span><span style="font-size: 13px; color: {SEC}">{at} ms</span></div>'
    return f'<div style="display: flex; justify-content: space-between; padding: 28px 0 20px; border-radius: 20px; background: {t["canvas"]}; box-shadow: 0 0 0 1px {D["hair2"]}">{out}</div>'


FACTS = [(3, 'behind'), (3.7, 'online'), (7, 'behind'), (7.8, 'online'), (11, 'behind'), (13.5, 'late'), (15.5, 'behind'), (16.6, 'late'), (19, 'behind'), (20.2, 'late'), (23, 'behind'), (24.2, 'late'),
         (26, 'behind'), (27, 'online'), (28, 'late'), (28.9, 'online'), (35, 'behind'), (35.6, 'online')]
END = 40


def track():
    """The same 40 seconds: what the app knows and shows today, and what settle() shows."""
    g, a = tone('dark', 'emerald'), tone('dark', 'amber')
    WIDE, X0 = 1420, 204
    look = {'online': (rgba(g, .16), INK, 'Online'), 'behind': (rgba(g, .75), '#0B0C0E', 'Syncing'), 'syncing': (rgba(g, .75), '#0B0C0E', 'Syncing'), 'late': (a, '#0B0C0E', 'Delayed')}
    def lane(ev, y, h):
        o = ''
        for (at, k), (to, _) in zip(ev, ev[1:] + [(END, '')]):
            w = (to - at) / END * WIDE
            c, ink, word = look[k]
            say = word if w > len(word) * 7.2 + 12 else ''
            o += f'<span style="position: absolute; left: {X0 + at / END * WIDE:.1f}px; top: {y}px; width: {max(w - 2, 2):.1f}px; height: {h}px; border-radius: 6px; background: {c}; color: {ink}; font-size: 12px; font-weight: 600; display: flex; align-items: center; justify-content: center; overflow: hidden; white-space: nowrap">{say}</span>'
        return o
    old = [(0, 'online')] + FACTS
    new = settle(FACTS, END)
    n = lambda ev: len(ev) - 1
    name = lambda y, x, b: f'<span style="position: absolute; left: 0; top: {y}px; width: 190px; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 15px; font-weight: 700">{x}</span><span style="font-size: 13px; color: {SEC}">{b}</span></span>'
    ticks = ''.join(f'<span style="position: absolute; left: {X0 + x / END * WIDE:.0f}px; top: 138px; font-size: 12px; color: {SEC}; {MONO}; white-space: nowrap; transform: translateX({"0" if x == 0 else "-100%" if x == END else "-50%"})">{x} s</span>' for x in range(0, END + 1, 10))
    return f'<div style="position: relative; height: 156px">{name(3, "Until now", f"{n(old)} changes")}{lane(old, 0, 44)}{name(79, "From now on", f"{n(new)} changes")}{lane(new, 76, 44)}{ticks}</div>'


def spec():
    states = rowf(stage('Offline', 'A coral dot and the word. Nothing moves.', 'offline'), stage('Connecting', 'The dot opens into a ring. The word goes, the capsule gets narrower.', 'connecting'), stage('Connected', 'The ring closes, turns green and becomes the dot.', 'closing'),
                  stage('Syncing', 'A halo behind the dot breathes. The dot itself stands still.', 'syncing'), stage('Online', 'The halo closes. Nothing moves any more.', 'online'))
    two = rowf(stage('Syncing for more than 2 s', 'Now it also says so.', 'long'), stage('Delayed', 'Behind for 10 s, and the last check failed. Amber, still. As wide as Syncing.', 'late'), stage('A long name', 'Gives way between the two buttons. The state is never cut.', 'narrow'),
               f'<div style="width: 634px">{h2("What moves")}' + P.table(['', 'How long', 'How'], [
                   ('One word to the next', '320 ms', 'The old one goes up 6 and fades in 120. The new one comes from 6 below in 200, starting at 60. The width follows with a spring, 0.32 s, 0.9.'),
                   ('The colour', '300 ms', 'The dot fades from green to amber and back. It is one dot, never two.'),
                   ('Dot to ring', '200 ms', 'The dot fades as it grows, the ring comes from its size.'), ('Ring to dot', '400 ms', 'The arc grows to a full circle in 220, then shrinks into the dot in 180.'),
                   ('Halo', '1.8 s, in and out', 'A soft light in the dot’s green, 14 to 24 across, 25% to 95%. At least one breath, at most ten; after that only the word stays.'), ('Online to offline', '200 ms', 'The colour changes and the word comes. No ring, no halo.')], ['26%', '19%', '55%']) + '</div>')
    calm = P.table(['', ''], [
        ('Up to 2 s: nothing', 'While a conversation runs, the app checks the computer every few seconds. That is its work, not news. Right after connecting is the exception: the halo is there at once.'),
        ('After 2 s: Syncing', 'Halo and word come together.'),
        ('After 10 s: Delayed', 'Only if a check has failed. Until then a failed check is still Syncing: it tries again.'),
        ('Never back to Syncing', 'The next try doesn’t change Delayed. Only Online does, or losing the computer.'),
        ('Online has to last 2 s', 'Then the word goes. If it falls behind again before that, nothing has moved.'),
        ('Offline, and the ring', 'Don’t wait. The ring is for connecting, reconnecting and another computer. Only what is over in 300 ms isn’t shown.')], ['30%', '70%'])
    rules = P.table(['', ''], [
        ('Dot, ring, halo', 'A dot is how it is. A ring is trying. A halo is connected and catching up.'),
        ('The name stays', 'It is a text of its own and never fades. When there isn’t room, the name gets shorter, the state never does.'),
        ('Another computer', 'Its state is there at once, as it stands. The waits belong to the computer, not to the page.'),
        ('All computers', 'One is syncing, the others are up to date: Syncing. Delayed only if one of them is.'),
        ('A ring', 'Stays for at least 500 ms, as every ring in the app. It has no word: ring and name say it.'),
        ('Reduce Motion', 'No halo, nothing goes up or down. Words, ring and dot fade, 200 ms.'), ('VoiceOver, TalkBack', 'The value of the button says what is shown, so it doesn’t speak at every check.')], ['24%', '76%'])
    cheap = P.table(['', ''], [
        ('One place decides', 'It takes what the app knows and gives what is shown. The capsule, its menu, the sidebar and Settings read the same answer.'),
        ('No clock while it is calm', 'A wait is one wake-up at the moment it ends. Online means no timer at all.'),
        ('One layer', 'The halo is one picture of 24 points, drawn once. Only its size and opacity change. No live blur, no shadow.'), ('iPhone', 'A Core Animation layer. The system runs it; the app does nothing while it breathes. 24 pictures a second are enough.'), ('Android', 'Read in the draw phase only. Nothing is composed or measured again.'),
        ('It stops', 'When it is up to date, after ten breaths, when Home is covered or in the background, in Low Power Mode.')], ['24%', '76%'])
    sec = lambda a, b, x: f'<div style="display: flex; flex-direction: column; gap: 20px"><span style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 20px; font-weight: 700">{a}</span><span style="font-size: 14px; color: {SEC}">{b}</span></span>{x}</div>'
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 48px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">The computer’s capsule</h1>
  <span style="font-size: 15px; color: {SEC}">At the top of Home, on iPhone and Android. One mark changes its shape, one word its text. In motion: v2-ios-host-status-motion and v2-ios-host-late-motion.</span></div>
  {sec('From offline to online', 'It connects, catches up, and is quiet.', states)}
  {two}
  {sec('What you see', 'The same 40 seconds. Two checks that go well, then some that fail, then all is well again.', track())}
  {sec('One word to the next', 'Syncing becomes Delayed. Name, dot and capsule stay where they are, the word is exchanged.', swap())}
  {rowf(f'<div style="width: 788px">{h2("When it changes")}{calm}</div>', f'<div style="width: 788px">{h2("Rules")}{rules}</div>')}
  <div>{h2("Light on the phone")}{cheap}</div>
</div>"""


if __name__ == '__main__':
    page('v2-ds-host-status', 'PocketIon v9 · The computer’s capsule', spec(), 1720, 2324, 'dark', bg='#0B0C0E')
    page('v2-ios-host-status-motion', 'PocketIon v7 · Home · The computer from offline to online (motion)', motion_home(), 390, 844, 'light')
    page('v2-ios-host-late-motion', 'PocketIon v9 · Home · Syncing, Delayed, Online (motion)', motion_home(made=motion_late, tag='hl'), 390, 844, 'light')
    print('host status ok', settle(FACTS, END))
