"""Kept for later: the ring of the app's mark in the status colours, blue, green and amber. Not in use; the mark in use is
v2-brand-icon. Same drawing, same gradient line, other stops."""
from v2common import *

ION_AT = (0, .46, 1)
ION_RING = {'light': ('#255CE6', '#0E9A6B', '#C27A0E'), 'dark': ('#5C8DFF', '#6FD8A6', '#F2B866')}
D = T['dark']
INK, BODY, SEC, LINE = D['ink'], D['body'], D['sec'], D['hair']


def ion(svg, th):
    """A brand mark or a tile, its ring in the status colours."""
    a, b = svg.index('<defs>'), svg.index('</defs>')
    stops = ''.join(f'<stop offset="{o}" stop-color="{c}"/>' for o, c in zip(ION_AT, ION_RING[th]))
    head = svg[a:b]
    return (svg[:a] + head[:head.index('<stop')] + stops + '</linearGradient>' + svg[b:]).replace(f'pi-ring-{th}', f'pi-ion-{th}')


def big(th):
    t = T[th]
    chips = ''.join(f'<span style="display: flex; align-items: center; gap: 8px; font-size: 12px; {MONO}"><span style="width: 20px; height: 20px; border-radius: 10px; background: {c}; flex: none"></span>{c}<span style="color: {t["sec"]}">{o:g}</span></span>' for o, c in zip(ION_AT, ION_RING[th]))
    small = ''.join(ion(app_icon(th, s), th) for s in (60, 40, 29, 20))
    return (f'<div style="width: 662px; height: 236px; border-radius: 24px; background: {t["canvas"]}; color: {t["ink"]}; border: 1px solid {LINE}; box-sizing: border-box; display: flex; align-items: center; justify-content: space-between; padding: 0 32px">'
            f'{ion(app_icon(th, 160, 36), th)}<span style="display: flex; flex-direction: column; gap: 12px">{chips}</span><span style="display: flex; align-items: center; gap: 16px">{small}</span></div>')


row = lambda a, b: f'<div style="display: flex; gap: 16px; padding: 10px 0; border-top: 1px solid {LINE}; font-size: 13px; line-height: 19px"><span style="width: 196px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>'
body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 32px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Kept for later · The ring in the status colours</h1>
  <span style="font-size: 15px; color: {SEC}">Not in use. The mark in use is v2-brand-icon, blue and gold.</span></div>
  <div style="display: flex; justify-content: space-between">{big('light')}{big('dark')}</div>
  <div>{row('To switch', 'Only the stops change: mark.ring in assets/brand/icon-spec.json, the gradient “ring” in the three colour SVGs, brandRingStops on Android. Then render-brand-icons.py.')}{row('Good for', 'Something small and for a time: a badge, a sticker, a release picture.')}{row('Before it becomes the app icon', 'Blue, green and amber together are close to Google’s colours, and PocketIon isn’t from Google. And amber at the gap says needs you elsewhere in the app.')}</div>
</div>'''
if __name__ == '__main__':
    page('v2-brand-icon-ion', 'PocketIon · App icon in the status colours, kept for later', body, 1440, 572, 'dark', bg='#0B0C0E')
    print('brand ion ok')
