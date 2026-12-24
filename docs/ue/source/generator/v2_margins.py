"""One margin. Measured on an iPhone, Home had five left edges: composer 12, top bar and pills 14, cards 16, section
titles 20, and the unread dot 45, while the row ended 15 from its card. Now everything on the screen starts at 16 and what
is inside a card starts 16 further in, on both sides. The helpers are v2common.bars / margins; Home, its lists and the
conversation use them. Synthetic text only (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_chat_type as CT

W, H = 402, 874                                             # the phone the measurements come from
D = T['dark']
ROWS = [('Bundle size regression on main', 'New reply · 214 steps', 'done', '19m'),
        ('Verify the settlement batches', 'New reply · 202 steps', 'done', '20m'),
        ('Webhook signatures and docs', 'New reply · 64 steps', 'done', '1h')]


def home(th, rows=ROWS, old=False):
    """Home when only Unread has something: the big greeting stays."""
    t = T[th]
    lst = (HU.head(th, f'Unread · {len(rows)}', HU.capsule(th, 'Mark all read')) if old else list_head(th, f'Unread · {len(rows)}', list_action(th, 'read'))) + HU.card(th, [HU.r_unread(th, r) for r in rows])
    return mist(th) + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 69px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">
    {gbtn(th, ic('sidebar', 21), 'Open sidebar')}{gpill(th, dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 14, t['sec'], 2.4), 'Host', h=44, pad='0 16px', fs=15, extra='gap: 8px;')}{gbtn(th, ic('search', 20), 'Search conversations')}</div>
  <div style="position: absolute; left: 28px; right: 28px; top: 140px; display: flex; flex-direction: column; align-items: center; gap: 14px; text-align: center">{app_icon(th, 52)}
    <div style="display: flex; flex-direction: column; gap: 6px"><span style="font-size: 15px; color: {t['sec']}">Welcome back, Alex</span>
    <h1 style="margin: 0; font-size: 27px; line-height: 1.28; font-weight: 700; letter-spacing: -0.02em; text-wrap: balance">I’m PocketIon, your Personal Dev Agent.</h1></div></div>
  <div style="position: absolute; left: 16px; right: 16px; top: 316px; display: flex; flex-direction: column; gap: 8px">{lst}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 100px; display: flex; gap: 8px">
    {gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=32, pad='0 14px', fs=13)}{gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=32, pad='0 14px', fs=13)}</div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 42px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}">
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic('plus', 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t['muted']}">Ask anything…</span>
    <span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {t['sec']}">{ic('mic', 21)}</span></div>'''


def today(th):
    """What ships: the same words, the edges where they were measured."""
    h = home(th, old=True).replace('left: 12px; right: 12px; top: 69px', 'left: 14px; right: 14px; top: 69px').replace('left: 12px; right: 12px; bottom: 100px', 'left: 14px; right: 14px; bottom: 100px')
    return h.replace('padding: 0 14px 0 16px', 'padding: 0 10.4px 0 16px')


new = lambda th: margins(home(th))


# ---------------------------------------------------------------- the two boards
page('v2-ios-home-unread-only', 'PocketIon v4 · Home · Only Unread', new('dark'), W, H, 'dark')
page('v2-ios-home-unread-only-light', 'PocketIon v4 · Home · Only Unread (light)', new('light'), W, H, 'light')


# ---------------------------------------------------------------- spec
def lines(xs, color, w=W, h=H):
    """Both sides at the same distance: a line and its number at the foot of the phone."""
    out = ''
    for i, x in enumerate(xs):
        for side in ('left', 'right'):
            out += f'<span aria-hidden="true" style="position: absolute; {side}: {x}px; top: 0; bottom: 0; width: 1px; background: {color}; opacity: .75; z-index: 8"></span>'
    return out


def phone(title, see, body, xs, bad=False, th='light', w=W, h=H, fam=None, sc=0.94, left=None):
    t = T[th]
    c = tone('dark', 'coral') if bad else tone('dark', 'blue')
    lc = tone('light' if th == 'light' else 'dark', 'coral' if bad else 'blue')
    a, b = round(w * sc), round(h * sc)
    nums = ''.join(f'<span style="{MONO}; font-size: 12px; font-weight: 600; color: {c}">{x}</span>' for x in (left or xs))
    fam = fam or 'Inter, system-ui, -apple-system, sans-serif'
    return (f'<div style="width: {a}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="display: flex; flex-direction: column; gap: 4px; min-height: 42px">'
            f'<span style="font-size: 13px; font-weight: 700; color: {tone("dark", "coral", True) if bad else D["ink"]}">{title}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {a}px; height: {b}px; border-radius: 42px; overflow: hidden; position: relative; background: {t["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({sc}); transform-origin: 0 0; font-family: {fam}; font-size: 15px; color: {t["ink"]}">{body}{lines(xs, lc)}</div></div>'
            f'<div style="display: flex; gap: 14px; align-items: center"><span style="font-size: 12px; color: {D["sec"]}">From the edge</span>{nums}</div></div>')


def table(cols, rows, widths):
    th_ = lambda s, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
    td_ = lambda s, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + D["body"]}">{s}</td>'
    return ('<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(cols, widths)) + '</tr>'
            + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(r)) + '</tr>' for r in rows) + '</table>')


def spec():
    chat = CT.ios_done('light', w0=W, h0=H) if 'w0' in CT.ios_done.__code__.co_varnames else CT.ios_done('light')
    gap_ = '<div style="width: 34px; flex: none"></div>'
    AF = 'Roboto, Inter, system-ui, sans-serif'
    chat_old = chat.replace('left: 16px; right: 16px; top: 56px', 'left: 14px; right: 14px; top: 56px').replace('left: 16px; right: 16px; bottom', 'left: 12px; right: 12px; bottom')
    r1 = (phone('Today', 'Five left edges. The dot sits in an empty slot.', today('light'), (12, 14, 16, 20, 45), True)
          + gap_ + phone('New, the same words', 'One edge. In the card, 16 more on both sides.', new('light'), (16, 32))
          + gap_ + phone('All three lists', 'The marks share one slot of 16, so titles still line up.', HU.ios_home('light'), (16, 32), w=390, h=844, sc=0.94)
          + gap_ + phone('Dark', '', new('dark'), (16, 32), th='dark'))
    r2 = (phone('A conversation today', 'Text 16, top bar 14, composer 12.', chat_old, (12, 14, 16), True, w=390, h=844, sc=0.94)
          + gap_ + phone('New', 'Bar, bubble, text and composer on one edge.', chat, (16,), w=390, h=844, sc=0.94)
          + gap_ + phone('Android', 'The same 16. Its tiles are visible boxes, so they keep their size.', HU.and_home(), (16, 32), th='dark', w=412, h=915, sc=0.87, fam=AF))
    side = (f'<div style="width: 390px; flex: none"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Distances</div>'
            + table(['iPhone', 'Today', 'New'], [
                ('Composer', '12', '16'), ('Top bar buttons', '14', '16'), ('Project and branch', '14', '16'), ('Card', '16', '16'),
                ('Section title, its button', '20', '16'), ('In a card: mark', '28.5', '16'), ('In a card: title', '62', '44'), ('In a card: chevron', '15', '16'),
                ('Line between rows', 'From 62', 'From 44')], ['50%', '30%', '20%'])
            + f'<div style="font-size: 13px; font-weight: 700; padding: 26px 0 6px">Android</div>'
            + table(['', 'Today', 'New'], [('Composer, chips', '12', '16'), ('Top bar icons', '24', '16'), ('Card', '16', '16'), ('Section title', '20', '16'), ('In a card', '16', '16')], ['50%', '30%', '20%']) + '</div>')
    rules = [('On the screen', 'Everything starts 16 from both edges: bar buttons, titles, their buttons, cards, pills, composer, text and bubbles.'),
             ('In a box', '16 more, on both sides. A row’s mark starts there and its chevron ends there.'),
             ('A mark without a box', 'A dot, a ring or a glyph gets a slot of 16 and starts at its left edge. A file icon or a badge with its own shape keeps 34.'),
             ('One list, one slot', 'Needs you, Unread and Running use the same slot, so their titles share one edge. Needs you shows its glyph in colour, without the capsule.'),
             ('Sheets', 'The rows look the same in the “N more” sheets.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 11px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 180px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">One margin</h1>
  <span style="font-size: 15px; color: {D["sec"]}">16 from the screen, 16 more inside a box. Left and right alike.</span></div>
  <div style="display: flex; align-items: flex-start">{r1}</div>
  <div style="display: flex; align-items: flex-start">{r2}<div style="width: 34px; flex: none"></div>{side}</div>
  <div><div style="font-size: 16px; font-weight: 700; padding-bottom: 8px">Rules</div>{lst}</div>
</div>'''


if __name__ == '__main__':
    page('v2-ds-margins', 'PocketIon v4 · One margin', spec(), 1700, 2308, 'dark', bg='#0B0C0E')
    print('margins ok')
