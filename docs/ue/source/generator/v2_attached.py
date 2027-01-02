"""What you hand over with a message: pictures, pasted text, a quote, files from this phone. One row above the text that scrolls
sideways, so the composer is as high with seven as with one. Parts for v2_longtext and v2_composer_spec; no page of its own.
Synthetic text and pictures only (AGENTS.md)."""
from v2common import *
from v2spec import UE

Z = {k: dict(ios=v[1], **{'and': v[2]}) for k, v in UE['size']['attached'].items()}
TILE, CARD, GAP, REM = Z['tile']['ios'], Z['card']['ios'], UE['size']['distance']['inline'][1], Z['remove']['ios']
CLAMP = 'display: -webkit-box; -webkit-box-orient: vertical; overflow: hidden; overflow-wrap: anywhere'


# ---------------------------------------------------------------- made-up pictures
def _screen(bg, line, hot):
    return (f'<span style="position: absolute; inset: 0; background: {bg}; padding: 7px 7px 0; box-sizing: border-box; display: flex; flex-direction: column; gap: 4px"><span style="width: 60%; height: 4px; border-radius: 2px; background: {hot}"></span>'
            + ''.join(f'<span style="width: {w}%; height: 3px; border-radius: 2px; background: {line}"></span>' for w in (100, 84, 92, 48)) + f'<span style="height: 12px; border-radius: 4px; background: {line}"></span></span>')


PICS = [
    _screen('#FFFFFF', '#D9DCE3', '#3E7BFA'),
    '<span style="position: absolute; inset: 0; background: #F7F8FA; display: flex; align-items: flex-end; gap: 4px; padding: 0 8px 9px; box-sizing: border-box">' + ''.join(f'<span style="flex: 1; height: {h}px; border-radius: 2px 2px 0 0; background: {c}"></span>' for h, c in ((12, '#B9CDF8'), (22, '#8EB0F4'), (17, '#B9CDF8'), (34, '#3E7BFA'), (26, '#8EB0F4'))) + '</span>',
    '<span style="position: absolute; inset: 0; background: linear-gradient(180deg, #BFD5EE 0 52%, #7E9A86 52% 74%, #5E7A68 74%)"><span style="position: absolute; left: 32px; top: 9px; width: 12px; height: 12px; border-radius: 6px; background: #F6E3B4"></span></span>',
    _screen('#14161A', '#3A3E47', '#6FD8A6'),
    '<span style="position: absolute; inset: 0; background: linear-gradient(135deg, #E9D9C6, #C7A98A 60%, #9A7A5E)"><span style="position: absolute; left: 14px; top: 12px; width: 28px; height: 34px; border-radius: 9px; background: #1B1C20; border: 2px solid #3A3B40; box-sizing: border-box"></span></span>',
    _screen('#F1ECFB', '#D5C9F0', '#7C4DDB'),
    '<span style="position: absolute; inset: 0; background: #0E1116"><svg width="56" height="56" viewBox="0 0 56 56" fill="none" stroke="#F2B866" stroke-width="2.4" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M7 40l9-10 8 6 10-19 8 9 8-5"/></svg></span>',
]


# ---------------------------------------------------------------- the two shapes
def cross(name, out=False):
    """4 inside the corner, so a row that scrolls can't cut it off. out: as it was, over the edge."""
    o = -5 if out else 4
    return (f'<button aria-label="Remove {name}" style="position: absolute; right: {o}px; top: {o}px; width: {REM}px; height: {REM}px; border-radius: {REM // 2}px; background: rgba(28,29,32,.82); box-shadow: 0 0 0 .75px rgba(255,255,255,.28); color: #FFFFFF; '
            f'display: flex; align-items: center; justify-content: center">{ic("close", 10, sw=2.8)}</button>')


def pic(th, n=0, cls='', out=False, video=''):
    v = f'<span style="position: absolute; left: 5px; bottom: 4px; font-size: 10px; line-height: 12px; font-weight: 600; color: #FFFFFF; text-shadow: 0 0 3px rgba(0,0,0,.7)">{video}</span>' if video else ''
    return (f'<span class="{cls}" style="position: relative; width: {TILE}px; height: {TILE}px; flex: none"><span style="position: absolute; inset: 0; border-radius: 12px; overflow: hidden">{PICS[n % len(PICS)]}</span>'
            f'<span aria-hidden="true" style="position: absolute; inset: 0; border-radius: 12px; box-shadow: inset 0 0 0 1px {T[th]["hair2"]}"></span>{v}{cross("picture " + str(n + 1), out)}</span>')


def busy(th):
    """A picture on its way: its room, and a ring that turns."""
    t = T[th]
    return f'<span role="progressbar" aria-label="Adding photo" style="width: {TILE}px; height: {TILE}px; border-radius: 12px; background: {rgba(t["ink"], .06)}; flex: none; display: flex; align-items: center; justify-content: center">{arc(th, 16)}</span>'


def card(th, title, kind='Text', size='', cls='', big=False):
    """The beginning of it, two lines, and what it is. big: text at 200 %."""
    t = T[th]
    w, f1, l1, f2, l2 = (Z['cardLarge']['ios'], 24, 29, 20, 25) if big else (CARD, 12.5, 15, 11, 14)
    return (f'<span class="{cls}" style="display: block; position: relative; width: {w}px; {"" if big else f"height: {TILE}px; "}flex: none"><a href="#" aria-label="{title}. {kind}, {size}. Opens" style="display: flex; flex-direction: column; justify-content: center; gap: 1px; '
            f'height: 100%; padding: {"10px 12px" if big else "0 10px"}; border-radius: 12px; box-sizing: border-box; background: {rgba(t["ink"], .06)}; box-shadow: inset 0 0 0 1px {t["hair"]}; text-decoration: none">'
            f'<span style="padding-right: {26 if big else 18}px; font-size: {f1}px; line-height: {l1}px; font-weight: 600; letter-spacing: -0.005em; color: {t["ink"]}; {CLAMP}; -webkit-line-clamp: 2">{title}</span>'
            f'<span style="font-size: {f2}px; line-height: {l2}px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{kind}{" · " + size if size else ""}</span></a>{cross(title)}</span>')


def strip(items, left=0, pad=(14, 10), r=29, side=18, under=0):
    """Goes to both edges of the box, and its round corners cut it. left: how far it is scrolled. pad: the box's own, top and side."""
    return (f'<div style="position: relative; overflow: hidden; margin: -{pad[0]}px -{pad[1]}px {under}px; padding-top: {pad[0]}px; border-radius: {r}px {r}px 0 0; flex: none"><div style="display: flex; align-items: stretch; gap: {GAP}px; padding: 0 {side}px; width: max-content; transform: translateX({-left}px)">{"".join(items)}</div></div>')


width = lambda items: sum((CARD if 'Opens"' in x else TILE) for x in items) + GAP * (len(items) - 1)
end = lambda items, box=358, side=18: max(0, width(items) + 2 * side - box)        # scrolled to the newest
