"""Something new waits: the mark in the Dynamic Island goes round once and its dot lights up. The system only compares the
picture before with the picture after, so nothing turns: the ring is drawn again, piece by piece, clockwise, in its colours, and ends
at the gap, where the dot is. Opacity and scale only, 1.2 s. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE
import io, contextlib, math
with contextlib.redirect_stdout(io.StringIO()):
    import v2_la_watch as LA
    import v2_live_queue as Q
    import v2_watch_kit as K

D = T['dark']
INK, BODY, SEC, LINE = D['ink'], D['body'], D['sec'], D['hair']
SILVER, EMR, AMB, COR = LA.SILVER, LA.EMR, LA.AMB, tone('dark', 'coral')
_M = UE['motion']['value']['island']
N, OUT_, STEP, FADE, DOT = _M['pieces'][1], *(_M[k][1] / 1000 for k in ('leave', 'step', 'piece', 'dot'))
POP = .40          # pieces; the old ring goes; from piece to piece; one piece; the dot starts; its spring
GAP0, SWEEP = GAP
WHEN = {'unread': EMR, 'needs': AMB, 'failed': COR}


def shade(deg):
    """The ring's colour at this angle: the gradient runs from bottom left to top right."""
    k = (math.cos(math.radians(deg)) - math.sin(math.radians(deg))) / 2 ** .5 / 2 + .5
    at, cs = RING_AT, RING['dark']
    n = next(i for i in range(1, len(at)) if k <= at[i] + 1e-9)
    f = (k - at[n - 1]) / (at[n] - at[n - 1])
    mix = lambda i: round(int(cs[n - 1][i:i + 2], 16) * (1 - f) + int(cs[n][i:i + 2], 16) * f)
    return '#%02X%02X%02X' % (mix(1), mix(3), mix(5))


def arc(r, a0, sweep):
    (x0, y0), (x1, y1) = LA._pt(12, 12, r, a0), LA._pt(12, 12, r, a0 + sweep)
    return f'M{x0:.2f} {y0:.2f}A{r:.2f} {r:.2f} 0 {1 if sweep > 180 else 0} 1 {x1:.2f} {y1:.2f}'


def table(rows, split, heads=None):
    cell = lambda x, w, b: f'<span style="width: {w}%; flex: none; box-sizing: border-box; padding-right: 12px; {b}">{x}</span>'
    h = f'<div style="display: flex; padding: 9px 0; font-size: 12px; line-height: 18px; font-weight: 600; color: {SEC}">{cell(heads[0], split, "")}{cell(heads[1], 100 - split, "")}</div>' if heads else ''
    return h + ''.join(f'<div style="display: flex; border-top: 1px solid {LINE}; padding: 9px 0; font-size: 13px; line-height: 19px">{cell(a, split, "font-weight: 600")}{cell(b, 100 - split, f"color: {BODY}")}</div>' for a, b in rows)


def pop(k):
    """The dot's spring: past its size and back."""
    return 0 if k <= 0 else max(0, 1 - math.exp(-6 * k) * math.cos(2 * math.pi * k * .95) * (1 - k)) if k < 1 else 1


def piece(i, attr):
    """One of the pieces of the ring, clockwise from the gap, in the colour the ring has there. Flat ends, so that they join;
    the first and the last have a round one."""
    w, end = SWEEP / N, {0: GAP0, N - 1: GAP0 + SWEEP}.get(i)
    color, cap = shade(GAP0 + (i + .5) * w), ''
    if end is not None:
        x, y = LA._pt(12, 12, 8.2, end)
        cap = f'<circle cx="{x:.2f}" cy="{y:.2f}" r="1.1" fill="{color}"/>'
    return f'<g {attr}><path d="{arc(8.2, GAP0 + i * w, w + (.6 if i < N - 1 else 0))}" stroke="{color}" stroke-linecap="butt"/>{cap}</g>'


def mark_at(size, kind, at, old_dot=None):
    """at(name, i) gives the attribute that shows a part: a style for one moment or a class for the loop."""
    was = brand(size, 'dark', dot_c=old_dot)
    was = was[was.index('<defs>'):was.index('<path d="M8.7')] + (was[was.index('<circle'):was.index('</svg>')] if old_dot else '')
    new = ''.join(piece(i, at("piece", i)) for i in range(N))
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style="flex: none; overflow: visible"><g {at("old", 0)}>{was}</g>{new}<g {at("whole", 0)}>{ring_paint("dark")[0]}<path d="{ring_arc(*GAP)}" stroke="{ring_paint("dark")[1]}"/></g>'
            f'<g stroke="#F4F5F6"><path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/></g><g transform="translate(17.05 5.54)"><circle r="{DOT_R}" fill="{WHEN[kind]}" {at("dot", 0)}/></g></svg>')


def css(name, i, t):
    clamp = lambda x: max(0, min(1, x))
    if name == 'old': return f'opacity: {1 - clamp(t / OUT_):.3f}'
    if name == 'piece': return f'opacity: {clamp((t - OUT_ - i * STEP) / FADE):.3f}'
    if name == 'whole': return f'opacity: {clamp((t - .8) / .2):.3f}'
    if name == 'num': return f'opacity: {clamp((t - DOT) / .2):.3f}'
    k = (t - DOT) / POP
    return f'transform: scale({pop(k):.3f}); opacity: {clamp(k * 4):.3f}'


still = lambda size, kind, t, **k: mark_at(size, kind, lambda n, i: f'style="{css(n, i, t)}"', **k)


# ---------------------------------------------------------------- the island, as the app lays it out
def compact(mk, kind='unread', text='1', s=1.0, end=None):
    old, was = Q.mark_(kind, 22), Q.trail(kind, text)
    return f'<div style="position: relative; width: {229.66 * s:.1f}px; height: {36.67 * s:.1f}px"><div style="transform: scale({s}); transform-origin: 0 0; width: 230px">{Q.compact(kind, text, False).replace(old, mk).replace(was, end or was)}</div></div>'


def minimal(mk, s=1.0):
    return f'<div style="position: relative; width: {36.67 * s:.1f}px; height: {36.67 * s:.1f}px"><div style="transform: scale({s}); transform-origin: 0 0; width: 36.67px; height: 36.67px; border-radius: 18.4px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.10); display: flex; align-items: center; justify-content: center">{mk}</div></div>'


# ---------------------------------------------------------------- motion
count = lambda n, c: f'<span style="{MONO}; font-size: 14px; font-weight: 600; color: {c}">{n}</span>'


def loop():
    L = K.Loop('iu', 4.2)
    GO, BACK = .9, 3.7
    memo = {}

    def at(name, i):
        if (name, i) not in memo:
            a, z = css(name, i, 0), css(name, i, 9)
            pts = [(0, a), (GO, a)]
            pts += [(GO + k * .02, css(name, i, k * .02)) for k in range(1, 66)] if name in ('dot', 'num', 'whole') else [(GO + (0 if name == 'old' else OUT_ + i * STEP), a), (GO + (OUT_ if name == 'old' else OUT_ + i * STEP + FADE), z)]
            pts += [(BACK, z), (BACK + .3, a), (4.2, a)]
            memo[(name, i)] = L.an('$', pts, css(name, i, 9) + '; ', 'linear')
        return f'class="{memo[(name, i)]}"'
    turn = lambda a, c, k, b, m: f'<span style="position: relative; display: flex"><span {at(k, 0)}>{count(a, c)}</span><span {at(m, 0)}><span style="position: absolute; left: 0; top: 0">{b}</span></span></span>'
    body = (f'<div style="position: absolute; inset: 0; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 56px; color: {INK}">'
            f'<div style="display: flex; align-items: center; gap: 56px">' + ''.join(f'<span style="display: flex; flex-direction: column; align-items: center; gap: 16px"><span style="width: 168px; height: 168px; border-radius: 84px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.10); display: flex; align-items: center; justify-content: center">{mark_at(104, k, at)}</span><span style="font-size: 15px; color: {SEC}">{w}</span></span>' for k, w in (('unread', 'Unread'), ('needs', 'Needs you'), ('failed', 'Failed')))
            + f'</div><div style="display: flex; align-items: center; gap: 24px">{compact(mark_at(22, "unread", at), s=1.8, end=turn("4/7", "#F4F5F6", "old", count(1, EMR), "num"))}{minimal(mark_at(22, "unread", at), 1.8)}</div></div>')
    return body + L.style()


# ---------------------------------------------------------------- spec
def spec():
    big = lambda k, see, t, kind='unread', **kw: (f'<div style="width: 200px; display: flex; flex-direction: column; gap: 14px"><span style="width: 200px; height: 200px; border-radius: 28px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.10); display: flex; align-items: center; justify-content: center">{still(120, kind, t, **kw)}</span>'
                                              f'<span style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 15px; font-weight: 700">{k}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{see}</span></span></div>')
    one = ''.join([big('0 s', 'Running, before the reply.', 0), big('0.12 s', 'The ring goes. The prompt stays.', .12), big('0.4 s', 'It is drawn again, clockwise from the gap.', .42),
                   big('0.8 s', 'Almost round.', .74), big('0.95 s', 'At the gap the dot lights up and overshoots a little.', .97), big('1.2 s', 'It stands: one unread.', 9)])
    real = lambda t, w: f'<div style="display: flex; flex-direction: column; gap: 14px; align-items: flex-start"><div style="display: flex; gap: 14px; align-items: center">{t}</div><span style="font-size: 13px; color: {SEC}">{w}</span></div>'
    pair = lambda k, t: compact(still(22, k, t), k) + minimal(still(22, k, t))
    sizes = ''.join([real(pair('unread', 9), 'Unread'), real(pair('needs', 9), 'Needs you'), real(pair('failed', 9), 'Failed'), real(pair('unread', .55), 'On the way, at its real size')])
    when = table([
        ('A conversation starts to wait for you', 'A step more, the timer, the count of steps'), ('Unread: a new reply, also a second one', 'Marked as read, allowed, denied'), ('A conversation failed', 'You turn to the next card'), ('Several at once: once', 'The computer went offline')], 50, ('Goes round', 'Doesn’t'))
    how = table([
        ('Old ring and dot', 'fade, 0.12 s'), ('Ring, 24 pieces', 'fade in one after the other, 0.03 s apart, 0.16 s each. At 0.8 s the whole ring fades in over them, so that the last picture is the mark itself'), ('Dot', 'from 0.84 s: from 20% to its size, spring 0.35 / 0.5'), ('Beside it', '“4/7” goes with the old ring, the green “1” comes with the dot'), ('All of it', '1.2 s. The system allows 2'),
        ('Reduce Motion', 'a fade, 0.2 s'), ('Always-On display', 'the system shows the last picture, no motion')], 34)
    where = table([
        ('iPhone', 'Dynamic Island: compact, minimal, and the mark in the expanded view. The Lock Screen card stays still.'), ('No real turn', 'The system compares the picture before with the one after. Turned once round, they are the same.'), ('What it costs', 'Nothing in the app. The system draws it, some thirty small shapes that only fade, once. No update is sent for it, no timer runs, nothing is left when it is done.'),
        ('Android', 'The mark in the status bar is a still picture in one colour. The words beside it change.'), ('Apple Watch', 'Stays still, the Smart Stack too.')], 26)
    h2 = lambda x: f'<h2 style="margin: 0; padding-bottom: 16px; font-size: 22px; font-weight: 700">{x}</h2>'
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 44px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Dynamic Island · Something new</h1>
  <span style="font-size: 15px; color: {SEC}">The mark goes round once and its dot lights up. In motion: v2-ios-island-update-motion.</span></div>
  <div style="display: flex; justify-content: space-between">{one}</div>
  <div style="display: flex; justify-content: space-between">{sizes}</div>
  <div style="display: flex; justify-content: space-between; align-items: flex-start"><div style="width: 430px">{h2("When")}{when}</div><div style="width: 430px">{h2("Times")}{how}</div><div style="width: 430px">{h2("Where")}{where}</div></div>
</div>'''


if __name__ == '__main__':
    page('v2-ds-island-update', 'PocketIon v7 · Dynamic Island, something new', spec(), 1440, 1070, 'dark', bg='#0B0C0E')
    page('v2-ios-island-update-motion', 'PocketIon v7 · Dynamic Island, something new (motion)', loop(), 760, 480, 'dark', bg='#1B1D22')
    print('island update ok')
