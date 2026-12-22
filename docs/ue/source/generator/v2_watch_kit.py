"""Apple Watch kit: one frame, a few tokens, a few parts. Every Watch board is built from this file.

  Frame    clock band (page name left, system clock right) · control row (circle + pill) · content · dock (asks only)
  Colour   two inks, one platter, one white action, four signals
  Type     17 / 15 / 13 — the system's Body, Caption 2 and Footnote 2 at 46 mm, so Dynamic Type works
  Space    4 inside a pair · 8 between siblings · 12 padding · 16 between groups; shapes start at 10, words at 16
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_la_watch as WL

WW, WH, WBG = WL.WW, WL.WH, WL.WBG
ring, TRK = WL.ring, WL.TRK

# ---------------------------------------------------------------- tokens
INK, SOFT, PLAT, WHITE, ON_WHITE = '#F4F5F6', '#9A9CA2', 'rgba(255,255,255,0.11)', '#F4F5F6', '#08090A'
AMBER, EMERALD, CORAL, BLUE_ = '#F2B866', '#6FD8A6', '#F48A81', '#8EB4FF'
EDGE, WORD = 10, 16                      # shapes start at 10, words at 16
PAIR, SIB, PAD, GROUP = 4, 8, 12, 16     # inside a pair · siblings · padding · groups
BAND_Y, ROW_Y, CTRL = 10, 34, 32
BODY_Y = ROW_Y + CTRL + GROUP            # 82
F17 = 'font-size: 17px; line-height: 19.5px; letter-spacing: -0.01em'
F15 = 'font-size: 15px; line-height: 17.5px; letter-spacing: -0.01em'
F13 = 'font-size: 13px; line-height: 15.5px'
MONO13 = f'{MONO}; font-size: 13px; line-height: 16px; letter-spacing: -0.03em'
B = 'font-weight: 600'
CUT = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis'
clamp = lambda n: f'display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: {n}; overflow: hidden'


def svg(inner, size, color, sw=2.0):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{sw}" '
            f'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style="flex: none">{inner}</svg>')


def iphone_slash(size=14, color=CORAL):
    return svg('<path d="M9.5 2.5H14.5A2.5 2.5 0 0 1 17 5V13M17 18.5A2.5 2.5 0 0 1 14.5 21.5H9.5A2.5 2.5 0 0 1 7 19V7"/><path d="M3.5 3.5 20.5 20.5"/>', size, color, 2.1)


def wifi_slash(size=14, color=CORAL):
    return svg('<path d="M2.5 9.2a14 14 0 0 1 19 0M5.6 12.6a9.5 9.5 0 0 1 12.8 0M9 16a4.5 4.5 0 0 1 6 0"/>'
               f'<circle cx="12" cy="19.3" r="1.1" fill="{color}" stroke="none"/><path d="M3.5 3.5 20.5 20.5" stroke="#15171C" stroke-width="4.6"/><path d="M3.5 3.5 20.5 20.5"/>', size, color, 2.1)


GLYPH = {'laptop': '<rect x="4.5" y="5" width="15" height="10.5" rx="2"/><path d="M2.5 19h19"/>',
         'desktop': '<rect x="3" y="4" width="18" height="12" rx="2.2"/><path d="M12 16v4M8.5 20h7"/>',
         'cloud': '<path d="M7 18.5a4.3 4.3 0 0 1-.5-8.57 5.8 5.8 0 0 1 11.2 1.2A3.75 3.75 0 0 1 17.3 18.5z"/>',
         'stack': '<rect x="3.5" y="9.5" width="17" height="11" rx="2.4"/><path d="M6 6.2h12M8.5 3h7"/>',
         'doc': '<path d="M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/><path d="M14 3v5h5M9 13h6M9 17h4"/>',
         'web': '<circle cx="12" cy="12" r="9"/><path d="M3 12h18M12 3c2.6 2.6 3.8 5.6 3.8 9s-1.2 6.4-3.8 9c-2.6-2.6-3.8-5.6-3.8-9S9.4 5.6 12 3z"/>',
         'code': '<path d="m8.500 7-5 5 5 5M15.500 7l5 5-5 5"/>',
         'image': '<rect x="3" y="4.500" width="18" height="15" rx="2.500"/><circle cx="8.500" cy="10" r="1.600"/><path d="m4 17.500 5-4.500 3.500 3 3-2.500 4.500 4"/>',
         'files': '<path d="M8 7V5a2 2 0 0 1 2-2h5l4 4v8a2 2 0 0 1-2 2h-1"/><path d="M5 7h6l4 4v8a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2V9a2 2 0 0 1 2-2z"/>',
         'other': '<path d="M12 3 4 7.500v9L12 21l8-4.500v-9z"/><path d="m4 7.500 8 4.500 8-4.500M12 12v9"/>',
         'phone': '<rect x="7" y="2.500" width="10" height="19" rx="2.500"/><path d="M11 18.500h2"/>'}


# ---------------------------------------------------------------- frame
def band(title):
    return (f'<span style="position: absolute; left: {WORD}px; top: {BAND_Y}px; max-width: 124px; {F13}; {B}; color: {SOFT}; {CUT}">{title}</span>'
            f'<span aria-hidden="true" style="position: absolute; right: 18px; top: 8px; font-size: 15px; line-height: 20px; font-weight: 500; color: {INK}">10:09</span>')


def frame(title, left='', right='', body=''):
    return (band(title) + f'<div style="position: absolute; left: {EDGE}px; right: {EDGE}px; top: {ROW_Y}px; height: {CTRL}px; display: flex; align-items: center; justify-content: space-between">{left}{right}</div>' + body)


def shapes(inner, top=None, gap=SIB):
    """Rows and cards."""
    return f'<div style="position: absolute; left: {EDGE}px; right: {EDGE}px; top: {top or BODY_Y}px; display: flex; flex-direction: column; gap: {gap}px">{inner}</div>'


def words(inner, top=None, gap=SIB):
    """Text without a platter."""
    return f'<div style="position: absolute; left: {WORD}px; right: {WORD}px; top: {top or BODY_Y - 2}px; display: flex; flex-direction: column; align-items: flex-start; gap: {gap}px">{inner}</div>'


# ---------------------------------------------------------------- control row
_g = lambda: f'height: {CTRL}px; box-sizing: border-box; border-radius: 16px; display: flex; align-items: center; color: {INK}; text-decoration: none; {glass("dark")};'


def circle(icon, label, href='#'):
    return f'<a href="{href}" aria-label="{label}" style="{_g()} width: {CTRL}px; justify-content: center; flex: none">{icon}</a>'


back = lambda href='v2-watch-home.dc.html': circle(ic('back', 16, INK, 2.4), 'Back', href)
cancel = lambda href='v2-watch-home.dc.html': circle(ic('close', 15, INK, 2.4), 'Cancel', href)


def host_icon(kind='laptop', dot_c=EMERALD, size=17):
    d = f'<span style="position: absolute; right: -2px; bottom: -1px; width: 6px; height: 6px; border-radius: 50%; background: {dot_c}; box-shadow: 0 0 0 1.6px #1B1E26"></span>' if dot_c else ''
    return f'<span aria-hidden="true" style="position: relative; width: {size}px; height: {size}px; flex: none; display: flex">{svg(GLYPH[kind], size, INK, 2.1)}{d}</span>'


CHEV = f'<span style="display: flex; flex: none; margin-left: -3px">{ic("chev_d", 11, SOFT, 3)}</span>'


def chip(inner, more=False, href='v2-watch-devices.dc.html', label='Devices'):
    """The left control with words: up to 148 pt."""
    return (f'<a href="{href}" aria-label="{label}" style="{_g()} gap: 6px; padding: 0 {7 if more else 12}px 0 7px; max-width: 148px; {F15}; letter-spacing: -0.02em; {B}">{inner}{CHEV if more else ""}</a>')


word_ = lambda s: f'<span style="padding-top: 1px; {CUT}">{s}</span>'


def left_btn(kind='laptop', name=None, dot_c=EMERALD, more=False):
    if name:
        return chip(host_icon(kind, dot_c) + word_(name), more, label=f'{name}. Devices')
    return f'<a href="v2-watch-home-connected.dc.html" aria-label="Host, show name" style="{_g()} width: {CTRL}px; padding-left: 7px; flex: none">{host_icon(kind, dot_c)}</a>'


PILL_W = WW - 2 * EDGE - CTRL - SIB      # 148


def mic_btn(href='v2-watch-voice-listening.dc.html'):
    return circle(ic('mic', 16), 'New task by voice', href)


def pill(label, icon='mic', white=False, href='v2-watch-voice-listening.dc.html', aria=None):
    """The page's one main action: words left, icon pinned right."""
    col = f'background: {WHITE}; color: {ON_WHITE}; border: none; box-shadow: none; backdrop-filter: none; -webkit-backdrop-filter: none;' if white else ''
    c = ON_WHITE if white else INK
    icon = {'phone': svg(GLYPH['phone'], 16, c, 2.1)}.get(icon) or ic(icon, 16, c, 2.6 if white else 1.9)
    return (f'<a href="{href}" aria-label="{aria or label}" style="{_g()} {col} width: {PILL_W}px; padding: 0 8px 0 14px; {F15}; {B}"><span style="flex: 1; padding-top: 1px; {CUT}">{label}</span>{icon}</a>')


speak = lambda wide=True: pill('Hold to speak', aria='New task by voice') if wide else mic_btn()
BARS = [6, 9, 14, 10, 17, 12, 20, 15, 9, 16, 11, 7, 13, 8]


def voice_pill(off=False):
    """The pill while it listens: bars, and an arrow under the finger. Off = the finger has left it."""
    c = CORAL if off else INK
    bars = ''.join(f'<span style="width: 3px; height: {4 if off else h}px; border-radius: 2px; background: {c}"></span>' for h in BARS)
    end = (f'<span style="width: 26px; height: 26px; border-radius: 13px; border: 1.5px solid {CORAL}; box-sizing: border-box; flex: none"></span>' if off else
           f'<span style="width: 26px; height: 26px; border-radius: 13px; background: {WHITE}; display: flex; align-items: center; justify-content: center; flex: none">{ic("up", 15, ON_WHITE, 2.8)}</span>')
    return (f'<button aria-label="Send" style="{_g()} width: {PILL_W}px; padding: 0 2px 0 14px; justify-content: space-between{"; border-color: " + CORAL if off else ""}">'
            f'<span aria-hidden="true" style="display: flex; align-items: center; gap: 3.6px">{bars}</span>{end}</button>')


# ---------------------------------------------------------------- content
def row(lead, title, sub, href='v2-watch-chat.dc.html', trail='', sub_c=SOFT):
    return (f'<a href="{href}" style="display: flex; align-items: center; gap: 9px; min-height: 54px; padding: 0 10px; border-radius: 18px; background: {PLAT}; text-decoration: none; color: {INK}; box-sizing: border-box">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="{F15}; {B}; {CUT}">{title}</span>'
            f'<span style="{F13}; color: {sub_c}; {"display: flex; align-items: center; gap: 4px; white-space: nowrap; overflow: hidden" if "<svg" in sub else CUT}">{sub}</span></span>{trail}</a>')


def tile(kind, c='255,255,255'):
    return (f'<span style="width: 28px; height: 28px; border-radius: 9px; flex: none; display: flex; align-items: center; justify-content: center; background: rgba({c},0.10)">{svg(GLYPH[kind], 16, INK, 2)}</span>')


def button(label, off=False, href=None):
    st = f'height: 40px; border-radius: 20px; background: {WHITE}; color: {ON_WHITE}; display: flex; align-items: center; justify-content: center; {F15}; {B}; text-decoration: none'
    return f'<button{" disabled" if off else ""} style="{st}{"; opacity: 0.35" if off else ""}">{label}</button>'


def card(title, body, btn=''):
    b = f'<div style="margin-top: {PAD}px; display: flex; flex-direction: column">{btn}</div>' if btn else ''
    return (f'<div style="border-radius: 18px; background: {PLAT}; padding: {PAD}px; box-sizing: border-box; display: flex; flex-direction: column"><span style="{F17}; {B}">{title}</span>'
            f'<span style="margin-top: {PAIR}px; {F15}; color: {SOFT}">{body}</span>{b}</div>')


SPIN = lambda size=24, frac=1 / 3: ring(size, frac, INK, TRK)
ASK = lambda size=24: ring(size, 4 / 7, INK, TRK, dot_color=AMBER)
DONE = lambda size=24: ring(size, 1, EMERALD, TRK, prompt_color=INK)
GREY = lambda size=24, dot_c=None: ring(size, 4 / 7, '#808288', TRK, prompt_color='#808288', dot_color=dot_c)


status = lambda mark, text, c=SOFT: f'<span style="display: flex; align-items: center; gap: 6px; {F13}; {B}; color: {c}; white-space: nowrap">{mark}{text}</span>'
soft = lambda s, icon='': f'<span style="{F13}; letter-spacing: -0.02em; color: {SOFT}; display: flex; align-items: center; gap: 5px; white-space: nowrap">{icon}{s}</span>'
quiet = lambda s, icon='', c=SOFT, href='#': f'<a href="{href}" style="min-height: 24px; display: flex; align-items: center; gap: 5px; {F13}; {B}; color: {c}; text-decoration: none">{icon}{s}</a>'
say = lambda s, n=5, bold=False: f'<p style="margin: 0; {F17}; {B if bold else ""}; color: {INK}; {clamp(n)}">{s}</p>'
PHONE = lambda c=SOFT, size=13: svg(GLYPH['phone'], size, c, 2.2)
OK_ = lambda size=13: ic('check', size, EMERALD, 3)


def product(kind, name, sort, sent=False):
    """Something the agent made: what it is, never what's in it. A tap hands it to the iPhone; the row says so."""
    return row(tile(kind), name, (OK_() + 'Ready on iPhone') if sent else sort, '#', sub_c=EMERALD if sent else SOFT)


def well(text, n=4):
    """A command. Four lines are what fits above the dock on 46 mm: 80 + 19.5 + 8 + 16 + 4 x 15.5 = 185.5, dock at 196."""
    return f'<div style="align-self: stretch; margin: 0 -6px; border-radius: 12px; background: {PLAT}; padding: 8px 10px"><span style="{MONO13}; color: {INK}; white-space: pre-wrap; word-break: break-word; {clamp(n)}">{text}</span></div>'


def hold(frac=0.0, label='Hold to allow'):
    fill = f'<span aria-hidden="true" style="position: absolute; left: 0; top: 0; bottom: 0; width: {frac * 100:.0f}%; background: {EMERALD}"></span>' if frac else ''
    return (f'<button aria-label="{label}" style="position: relative; overflow: hidden; flex: 1; height: 40px; border-radius: 20px; background: {WHITE}; color: {ON_WHITE}; display: flex; align-items: center; justify-content: center; {F15}; {B}; white-space: nowrap">'
            f'{fill}<span style="position: relative">{label}</span></button>')


def dock(main, deny=True):
    """Asks only, at the bottom: away from the spot the finger has just tapped."""
    d = f'<button style="{_g()} height: 40px; border-radius: 20px; width: 60px; justify-content: center; flex: none; {F15}; {B}">Deny</button>' if deny else ''
    return f'<div style="position: absolute; left: {EDGE}px; right: {EDGE}px; bottom: 12px; display: flex; gap: {SIB}px">{d}{main}</div>'


def locked(reason):
    return (f'<div role="status" style="position: absolute; left: 0; right: 0; bottom: 60px; display: flex; justify-content: center">{reason}</div>'
            + dock(f'<button disabled aria-disabled="true" style="flex: 1; height: 40px; border-radius: 20px; background: rgba(255,255,255,0.08); color: {SOFT}; display: flex; align-items: center; justify-content: center; gap: 7px; {F15}; {B}">{fi("lock", 13, SOFT)}Hold to allow</button>', deny=False))


CMD = 'vegeta attack \\\n  -rate=2000/s'
LONG = 'cd ledger-svc &amp;&amp;\n  go test ./... -race\n  &amp;&amp; docker compose up'


def approve(main=None, cmd=CMD, ask='Run on MacBook Pro?', name='Add rate limiter', extra='', bottom=None):
    return (frame(name, back(), pill('On iPhone', 'phone', href='#'), words(f'<span style="{F17}; letter-spacing: -0.03em; {B}; white-space: nowrap">{ask}</span>{well(cmd)}{extra}'))
            + (bottom or dock(main or hold())))


def chat(name, act, stat, text, n=5, more=False, after='', at='#'):
    """The latest exchange only: where it stands, the last reply, what it made."""
    m = quiet('More on iPhone', PHONE()) if more else ''
    return frame(name, back(), act, words(stat + say(text, n) + m + (f'<div style="align-self: stretch; margin: {SIB}px -6px 0; display: flex; flex-direction: column; gap: {SIB}px">{after}</div>' if after else '')))


REPLY = lambda: pill('Hold to reply', href='v2-watch-voice.dc.html', aria='Reply by voice')
REVIEW = lambda: pill('Review', 'chev_r', True, 'v2-watch-approve.dc.html')


def voice_page(target, mode='hold', title='New task', word='On'):
    """While it listens. hold: the finger is on the pill · off: it has slid away · tap: hands free, for a quick tap."""
    head, sub = {'hold': ('Release to send', 'Slide off to cancel.'), 'off': ('Release to cancel', 'Slide back to go on.'), 'tap': ('Tap to send', 'Take your time.')}[mode]
    where = f'<span style="max-width: 176px; {F13}; color: {SOFT}; {CUT}">{word} <span style="color: {INK}; {B}">{target}</span></span>'
    x = cancel() if mode != 'off' else circle(ic('close', 15, ON_WHITE, 2.8), 'Cancel').replace(glass('dark'), f'background: {CORAL}; border: none')
    return frame(title, x, voice_pill(mode == 'off'), words(where + f'<span style="{F17}; {B}; color: {CORAL if mode == "off" else INK}">{head}</span>' + soft(sub)))


def finger(x=178, y=50, r=22):
    """Where the finger is, on the boards only."""
    return f'<span aria-hidden="true" style="position: absolute; left: {x - r}px; top: {y - r}px; width: {2 * r}px; height: {2 * r}px; border-radius: {r}px; background: rgba(255,255,255,0.22); border: 1.5px solid rgba(255,255,255,0.55); box-sizing: border-box; z-index: 9"></span>'


def bubble(text, dashed=False):
    st = 'background: rgba(255,255,255,0.09); border: 1px dashed rgba(255,255,255,0.24)' if dashed else f'background: rgba(255,255,255,0.16); border: 1px solid transparent'
    return f'<span style="align-self: flex-end; max-width: 156px; {F15}; padding: 8px 12px; border-radius: 16px 16px 4px 16px; {st}; {clamp(2)}">{text}</span>'


def toast(text, icon=''):
    return (f'<div role="status" style="position: absolute; left: 50%; bottom: 14px; transform: translateX(-50%); z-index: 5; height: 32px; padding: 0 14px; border-radius: 16px; display: flex; align-items: center; gap: 6px; {F13}; {B}; '
            f'white-space: nowrap; background: rgba(44,45,50,0.96); border: 1px solid rgba(255,255,255,0.14)">{icon}{text}</div>')


# ---------------------------------------------------------------- motion on the boards
class Loop:
    """Keyframe tracks that share one clock. MOVE = spring(0.35, 0.86), LEAVE = spring(0.24, 1), FADE = 0.2 s."""
    MOVE = 'cubic-bezier(.3,.9,.3,1)'

    def __init__(self, tag, seconds):
        self.tag, self.N, self.css, self.n = tag, seconds, [], 0

    def an(self, prop, pts, base='', ease=MOVE, delay=0):
        self.n += 1
        k = f'{self.tag}{self.n}'
        kf = ''.join(f'{t / self.N * 100:.2f}%{{{prop.replace("$", str(v))}}}' for t, v in pts)
        self.css.append(f'@keyframes {k}{{{kf}}}.{k}{{{base}animation: {k} {self.N}s {ease} {delay}s infinite}}')
        return k

    def show(self, *on, up=.2, down=.12):
        """Visible during the (start, end) spans; the still image is second 0."""
        first = 1 if on[0][0] == 0 else 0
        pts = [(0, first)]
        for s, e in on:
            pts += ([(s, 0), (s + up, 1)] if s else []) + ([(e, 1), (e + down, 0)] if e < self.N else [])
        return self.an('opacity: $', pts + [(self.N, 1 if on[-1][1] == self.N else 0)], f'opacity: {first};', 'linear')

    def tap(self, cx, cy, *ts):
        off = 'opacity: 0; transform: scale(.5)'
        pts = [(0, off)]
        for t in ts:
            pts += [(t - .35, off), (t - .08, 'opacity: .45; transform: scale(1)'), (t + .08, 'opacity: .45; transform: scale(.9)'), (t + .4, 'opacity: 0; transform: scale(1.3)'), (t + .41, off)]
        k = self.an('$', pts + [(self.N, off)], 'opacity: 0;', 'ease-out')
        return f'<span class="{k}" aria-hidden="true" style="position: absolute; left: {cx - 17}px; top: {cy - 17}px; width: 34px; height: 34px; border-radius: 17px; background: #FFFFFF; z-index: 9"></span>'

    def style(self):
        return f'<style>{"".join(self.css)}@media (prefers-reduced-motion: reduce){{[class^="{self.tag}"]{{animation: none}}}}</style>'


lay = lambda cls, inner, st='': f'<span class="{cls}" style="position: absolute; {st}">{inner}</span>'
SHELL = f'position: absolute; top: {ROW_Y}px; height: {CTRL}px; box-sizing: border-box; border-radius: 16px; {glass("dark")};'
TXT = f'top: 1px; height: 30px; display: flex; align-items: center; {F15}; {B}; white-space: nowrap'

# ---------------------------------------------------------------- spec boards
D = T['dark']
S_ = 1.15
CORAL_G = CORAL


def mini(n, title, see, body, bad=False, s=S_, head=92):
    w, h = round(WW * s), round(WH * s)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: {head}px"><span style="font-size: 13px; font-weight: 700; color: {CORAL if bad else D["ink"]}">{n + " · " if n else ""}{title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>{thumb(body, s)}</div>')


def thumb(body, s=S_):
    w, h = round(WW * s), round(WH * s)
    return (f'<div style="width: {w}px; height: {h}px; border-radius: {round(40 * s)}px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {WBG}; color: {D["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {WW}px; height: {WH}px; transform: scale({s}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px">{body}</div></div>')


GAP = '<div style="width: 28px; flex: none"></div>'


def note(title, items):
    li = ''.join(f'<li style="margin: 0 0 6px">{x}</li>' for x in items)
    return (f'<div style="flex: 1; min-width: 0; padding-left: 12px; display: flex; flex-direction: column; gap: 8px">'
            f'<span style="font-size: 14px; font-weight: 700">{title}</span><ol style="margin: 0; padding-left: 18px; font-size: 13px; line-height: 1.5; color: {D["body"]}">{li}</ol></div>')


_th = lambda s: f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
_td = lambda s, b=False: f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600; white-space: nowrap;" if b else "color: " + D["body"] + ";"}">{s}</td>'


def table(cols, rows):
    return (f'<table style="border-collapse: collapse; width: 100%"><tr>{"".join(_th(c) for c in cols)}</tr>'
            + ''.join('<tr>' + _td(r[0], True) + ''.join(_td(x) for x in r[1:]) + '</tr>' for r in rows) + '</table>')


def rules(items, w=130):
    return ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: {w}px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in items)


sec = lambda t, x: f'<div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">{t}</div>{x}</div>'
line = lambda *x: f'<div style="display: flex; align-items: flex-start">{GAP.join(x)}</div>'


def spec(name, title, head, sub, h, *blocks):
    body = (f'<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 30px; color: {D["ink"]}">'
            f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">{head}</h1><span style="font-size: 15px; color: {D["sec"]}">{sub}</span></div>{"".join(blocks)}</div>')
    page(name, title, body, 1720, h, 'dark', bg='#0B0C0E')


wpage = lambda name, title, body: page(name, title, body, WW, WH, 'dark', bg=WBG, font_size=15)
