"""Apple Watch kit: one frame, a few tokens, a few parts. Every Watch board is built from this file.

  Frame    clock band (page name left, at most 112 pt: the system puts its own icon beside the clock) · control row (circle + pill) · content
  Ask      no control row: Close in the corner beside the clock · whose and what · the command · one line of buttons
  Colour   two inks, one platter, one white action, four signals
  Type     17 / 15 / 13 — the system's Body, Caption 2 and Footnote 2 at 46 mm, so Dynamic Type works
  Space    4 inside a pair · 8 between siblings · 12 padding · 16 between groups; shapes start at 10, words at 16
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2spec import UE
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
BAND_Y, ROW_Y, CTRL = 18, 40, 32         # the system clock's digits are at 20 to 31.5 on 46 mm (simulator), so the row starts 8 under them
BODY_Y = ROW_Y + CTRL + GROUP            # 88
F17 = 'font-size: 17px; line-height: 19.5px; letter-spacing: -0.01em'
F15 = 'font-size: 15px; line-height: 17.5px; letter-spacing: -0.01em'
F13 = 'font-size: 13px; line-height: 15.5px'
MONO13 = f'{MONO}; font-size: 13px; line-height: 15.5px; letter-spacing: -0.03em'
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
         'tasks': '<path d="m4 6.500 1.500 1.500L8 5.500M4 12.500l1.500 1.500L8 11.500M4 18.500l1.500 1.500L8 17.500M12 7h8M12 13h8M12 19h8"/>',
         'link': '<path d="M10 14a4.500 4.500 0 0 0 6.400 0l3-3a4.500 4.500 0 0 0-6.400-6.400l-1 1M14 10a4.500 4.500 0 0 0-6.400 0l-3 3a4.500 4.500 0 0 0 6.400 6.400l1-1"/>',
         'pdf': '<path d="M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/><path d="M14 3v5h5M9 17.500c2-1.500 3.500-4.500 3.300-6.500-.1-1-1.300-1-1.300 0 0 2.500 2 5 4.500 5"/>',
         'book': '<rect x="5" y="3" width="14" height="18" rx="2.400"/><path d="M9 3v18M12.500 8h3.500M12.500 12h3.500"/>',
         'play': '<rect x="3" y="5" width="18" height="14" rx="3"/><path d="M10.500 9.300v5.400l4.500-2.700z"/>',
         'wave': '<path d="M4 10v4M8 7v10M12 4v16M16 8v8M20 10.500v3"/>',
         'office': '<path d="M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z"/><path d="M14 3v5h5M8.500 13h7M8.500 16.500h7M12 13v3.500"/>',
         'table': '<rect x="3.500" y="4.500" width="17" height="15" rx="2.400"/><path d="M3.500 9.500h17M3.500 14.500h17M9.500 4.500v15"/>',
         'graph': '<rect x="8" y="3" width="8" height="5.500" rx="1.600"/><rect x="2.500" y="15.500" width="7.500" height="5.500" rx="1.600"/><rect x="14" y="15.500" width="7.500" height="5.500" rx="1.600"/><path d="M12 8.500V12M6.250 15.500V12h11.500v3.500"/>',
         'sigma': '<path d="M17.500 7V4.500h-11l6 7.500-6 7.500h11V17"/>',
         'slides': '<rect x="3" y="6" width="13" height="12" rx="2.200"/><path d="M19 8v8M22 9.500v5"/>',
         'clock_': '<circle cx="12" cy="12" r="9"/><path d="M12 7v5l3.500 2"/>',
         'key': '<circle cx="8" cy="15.500" r="4.500"/><path d="m11.300 12.200 8.200-8.200M16 7.500l3 3"/>',
         'plug': '<path d="M9 3v5M15 3v5M6.500 8h11v3.500a5.500 5.500 0 0 1-11 0zM12 17v4"/>',
         'phone': '<rect x="7" y="2.500" width="10" height="19" rx="2.500"/><path d="M11 18.500h2"/>'}


# ---------------------------------------------------------------- frame
def band(title, y=BAND_Y):
    return (f'<span style="position: absolute; left: {WORD}px; top: {y}px; max-width: 112px; {F13}; {B}; color: {SOFT}; {CUT}">{title}</span>'
            f'<span aria-hidden="true" style="position: absolute; right: 17px; top: 16px; font-size: 16px; line-height: 20px; font-weight: 500; color: {INK}">10:09</span>')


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
UNREAD = lambda size=24: ring(size, 1, INK, TRK, dot_color=EMERALD)        # finished, not read yet
READ = lambda size=24: ring(size, 1, INK, TRK)
GREY = lambda size=24, dot_c=None: ring(size, 4 / 7, '#808288', TRK, prompt_color='#808288', dot_color=dot_c)


status = lambda mark, text, c=SOFT: f'<span style="display: flex; align-items: center; gap: 6px; {F13}; {B}; color: {c}; white-space: nowrap">{mark}{text}</span>'
soft = lambda s, icon='': f'<span style="{F13}; letter-spacing: -0.02em; color: {SOFT}; display: flex; align-items: center; gap: 5px; white-space: nowrap">{icon}{s}</span>'
quiet = lambda s, icon='', c=SOFT, href='#': f'<a href="{href}" style="min-height: 24px; display: flex; align-items: center; gap: 5px; {F13}; {B}; color: {c}; text-decoration: none">{icon}{s}</a>'
LINES = 10                               # a message shows whole up to here; longer ones fold


def say(s, n=LINES, bold=False):
    """A message. A list is its paragraphs, 8 apart."""
    if isinstance(s, (list, tuple)):
        s = ''.join(f'<span style="display: block{"; margin-top: 8px" if i else ""}">{x}</span>' for i, x in enumerate(s))
    return f'<div style="margin: 0; {F17}; {B if bold else ""}; color: {INK}; {clamp(n)}">{s}</div>'



PHONE = lambda c=SOFT, size=13: svg(GLYPH['phone'], size, c, 2.2)
fold = lambda told=False: f'<div style="align-self: stretch; margin: 0 -6px">{product("doc", "Full reply", "1,240 words", told)}</div>'      # after ten lines
OK_ = lambda size=13: ic('check', size, EMERALD, 3)


def product(kind, name, sort, sent=False):
    """Something to read elsewhere: what it is, never what's in it. It doesn't open here; a tap says where, for 3 s."""
    return row(tile(kind), name, 'On iPhone or Mac' if sent else sort, '#', sub_c=INK if sent else SOFT)


def ref(title, sort, told=False):
    """A long text of yours, as a card on your side."""
    return (f'<a href="#" style="align-self: flex-end; width: 174px; box-sizing: border-box; display: flex; align-items: center; gap: 8px; min-height: 50px; padding: 0 12px 0 10px; border-radius: 16px 16px 4px 16px; background: rgba(255,255,255,0.16); color: {INK}; text-decoration: none">{tile("doc")}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="{F15}; {B}; {CUT}">{title}</span><span style="{F13}; color: {INK if told else SOFT}; {CUT}">{"On iPhone or Mac" if told else sort}</span></span></a>')


W_ = {k: v[0] for k, v in UE['words']['fixed'].items()}


def well(text, n=4):
    """A command, whole. Room for four lines on 46 mm, or three and what it can break."""
    return f'<div style="align-self: stretch; margin: 0 -6px; border-radius: 12px; background: {PLAT}; padding: 8px 10px"><span style="{MONO13}; color: {INK}; white-space: pre-wrap; word-break: break-word; {clamp(n)}">{text}</span></div>'


def hold(frac=0.0, label=W_['holdToAllow']):
    fill = f'<span aria-hidden="true" style="position: absolute; left: 0; top: 0; bottom: 0; width: {frac * 100:.0f}%; background: {EMERALD}"></span>' if frac else ''
    return (f'<button aria-label="{label}" style="position: relative; overflow: hidden; flex: 1; height: 40px; border-radius: 20px; background: {WHITE}; color: {ON_WHITE}; display: flex; align-items: center; justify-content: center; {F15}; {B}; white-space: nowrap">'
            f'{fill}<span style="position: relative">{label}</span></button>')


# ---------------------------------------------------------------- the ask: Close and the clock · whose and what · the command · one line of buttons
ASK_Y = 49                               # 8 under Close


def corner(icon, label, href):
    """In the corner, where the system puts a sheet's Close. The clock moves for it by itself."""
    return f'<a href="{href}" aria-label="{label}" style="{_g()} position: absolute; left: {EDGE}px; top: 9px; width: {CTRL}px; justify-content: center">{icon}</a>'


def buttons(*x, bottom=PAD):
    return f'<div style="position: absolute; left: {EDGE}px; right: {EDGE}px; bottom: {bottom}px; display: flex; gap: {SIB}px">{"".join(x)}</div>'


deny = lambda: f'<button style="{_g()} height: 40px; border-radius: 20px; width: 60px; padding: 0; justify-content: center; flex: none; {F15}; {B}">Deny</button>'
on_phone = lambda: (f'<button style="flex: 1; height: 40px; border-radius: 20px; background: {WHITE}; color: {ON_WHITE}; display: flex; align-items: center; justify-content: center; gap: 6px; {F15}; {B}; white-space: nowrap">'
                    f'{svg(GLYPH["phone"], 15, ON_WHITE, 2.2)}{W_["onIPhone"]}</button>')
answers = lambda frac=0.0: buttons(deny(), hold(frac))
hand_over = lambda: buttons(deny(), on_phone())


def out_of_reach(icon, word):
    """In place of the buttons while the way to the computer is broken: what is missing, as Home says it. Nothing to press."""
    return buttons(f'<div role="status" style="flex: 1; height: 40px; border-radius: 20px; background: rgba(255,255,255,0.08); color: {SOFT}; display: flex; align-items: center; justify-content: center; gap: 7px; {F15}; {B}; white-space: nowrap">{icon}{word}</div>')


CMD = 'vegeta attack \\\n  -rate=2000/s'
LONG = 'cd ledger-svc &amp;&amp;\n  go test ./... <span style="white-space: nowrap">-race</span>\n  &amp;&amp; docker compose up'
rest = lambda n: f'<span style="color: {SOFT}">{n} more lines</span>'
WARN = svg('<path d="M12 4 2.800 20h18.400zM12 10v4.500M12 17.300v.2"/>', 13, CORAL, 2.4)
warn = lambda s: f'<span style="display: flex; align-items: center; gap: 5px; margin-top: {SIB}px; {F13}; {B}; color: {CORAL}">{WARN}{s}</span>'


def ask_page(question, what, dock_, name='Add rate limiter', extra='', q=17):
    """`q`: the question gets a little smaller before it takes a second line. `name` goes first when there is too little room; the distances never do."""
    who = f'<span style="{F13}; {B}; color: {SOFT}; max-width: 100%; margin-bottom: 2px; {CUT}">{name}</span>' if name else ''
    return (corner(ic('close', 14, INK, 2.4), 'Close', 'v2-watch-chat-ask.dc.html')
            + f'<span aria-hidden="true" style="position: absolute; right: 17px; top: 16px; font-size: 16px; line-height: 20px; font-weight: 500; color: {INK}">10:09</span>'
            + f'<div style="position: absolute; left: {WORD}px; right: {WORD}px; top: {ASK_Y}px; display: flex; flex-direction: column; align-items: flex-start">{who}'
            + f'<span style="font-size: {q}px; line-height: {q * 1.147:.1f}px; letter-spacing: -0.03em; {B}; margin-bottom: {SIB}px">{question}</span>{what}{extra}</div>{dock_}')


def approve(dock_=None, cmd=CMD, ask='Run on MacBook Pro?', **k):
    return ask_page(ask, well(cmd), dock_ or answers(), **k)


approve_long = lambda name='Upgrade Go', lines=3, more=5, q=17: approve(hand_over(), '\n'.join(LONG.split('\n')[:lines]) + '\n' + rest(more), 'Run on Mac mini?', name=name, q=q)


def larger(html, step):
    """The same page with the wearer's text a few steps larger, or one smaller as on 40 and 41 mm. Sizes and distances stay."""
    import re
    return re.sub(r'font-size: (1[357])px; line-height: ([\d.]+)px', lambda m: f'font-size: {int(m[1]) + step}px; line-height: {round(float(m[2]) + step * 1.15)}px', html)


GLASS = {46: (208, 248), 42: (187, 223), 41: (176, 215), 40: (162, 197)}


def on_glass(mm, html):
    """An ask on a smaller Watch: its text one size smaller, the system's bar a little lower, Deny as wide as its word."""
    if mm < 42:
        html = (larger(html, -1).replace(f'top: {ASK_Y}px', f'top: {ASK_Y - (5 if mm == 41 else 7)}px').replace('top: 9px; width: 32px', 'top: 6px; width: 32px').replace('right: 17px; top: 16px', 'right: 15px; top: 13px'))
    html = html.replace('width: 60px; padding: 0', 'width: 50px; padding: 0')
    if mm < 42:
        html = html.replace(svg(GLYPH['phone'], 15, ON_WHITE, 2.2), '')      # the words need its room
    if mm == 40:
        html = html.replace('>Hold to allow</span>', '><span style="display: block; text-align: center; font-size: 13px; line-height: 14px">Hold to<br>allow</span></span>')
    return html


STEP_IC = {'run': 'M5 7l5 5-5 5M12.500 17H19', 'edit': 'M4 20h4L19.500 8.500a2.100 2.100 0 0 0-3-3L5 17z', 'read': 'M7 3h7l5 5v11a2 2 0 0 1-2 2H7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2zM14 3v5h5',
           'find': 'M10.500 4a6.500 6.500 0 1 0 0 13 6.500 6.500 0 0 0 0-13zM15.500 15.500 20 20', 'folder': 'M3 7a2 2 0 0 1 2-2h4l2 2.500h8a2 2 0 0 1 2 2V17a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z',
           'web': 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM3 12h18M12 3c2.600 2.600 3.800 5.600 3.800 9s-1.200 6.400-3.800 9c-2.600-2.600-3.800-5.600-3.800-9S9.400 5.600 12 3z',
           'agent': 'M12 4a4 4 0 1 0 0 8 4 4 0 0 0 0-8zM4.500 20c.8-3.600 3.800-5.500 7.500-5.500s6.700 1.900 7.500 5.500', 'think': 'M12 3l1.900 5.600L19.500 10.500l-5.600 1.900L12 18l-1.900-5.600L4.500 10.500l5.600-1.900z',
           'tool': 'M14.500 6.500a4 4 0 0 0-5.300 4.800L4 16.500 7.500 20l5.200-5.200a4 4 0 0 0 4.800-5.300L15 12l-3-3z', 'image': 'M5 4.500h14a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2v-11a2 2 0 0 1 2-2zM4 17.500l5-4.500 3.500 3 3-2.500 4.500 4',
           'flow': 'M6 4v5a3 3 0 0 0 3 3h6a3 3 0 0 1 3 3v5M15 17l3 3 3-3', 'clock': 'M12 3a9 9 0 1 0 0 18 9 9 0 0 0 0-18zM12 7.500V12l3 2'}


def step(kind, text, bad=False, live=False):
    """The step itself, in the iPhone's own sentence: what it was and on what. File names, never paths. Not a button."""
    c = CORAL if bad else SOFT
    lead = f'<span class="kspin" style="display: flex; flex: none">{ring(14, 1 / 3, INK, TRK, prompt=False)}</span>' if live else svg(f'<path d="{STEP_IC[kind]}"/>', 13, c, 2.2)
    return f'<span style="align-self: stretch; display: flex; align-items: center; gap: 6px; {F13}; color: {c}; min-width: 0">{lead}<span style="{CUT}; letter-spacing: -0.015em">{text}</span></span>'


def worked(text, last=None, fail=''):
    """A stretch of work: how long, and the last thing it did. Nothing unfolds."""
    bad = f'<span style="color: {CORAL}">· {fail}</span>' if fail else ''
    head = f'<span style="display: flex; align-items: center; gap: 4px; {F13}; {B}; letter-spacing: -0.015em; color: {SOFT}; white-space: nowrap">{text}{bad}</span>'
    return f'<div style="align-self: stretch; display: flex; flex-direction: column; gap: {PAIR}px">{head}{step(*last) if last else ""}</div>'


code_ = lambda s: f'<span style="{MONO}; font-size: 15px; letter-spacing: -0.03em">{s}</span>'
FADE_TOP = 'mask-image: linear-gradient(180deg, transparent 0, #000 16px); -webkit-mask-image: linear-gradient(180deg, transparent 0, #000 16px)'


def scrolled(inner, y=0):
    """Content somewhere in the middle of a scroll: it fades out under the control row."""
    return (f'<div style="position: absolute; left: 0; right: 0; top: {ROW_Y + CTRL}px; bottom: 0; overflow: hidden; {FADE_TOP}">'
            f'<div style="position: absolute; left: {WORD}px; right: {WORD}px; top: {y}px; display: flex; flex-direction: column; align-items: flex-start; gap: {SIB}px">{inner}</div></div>')


def chat(name, act, stat, text, n=LINES, more=False, after='', at='#'):
    """The latest turn, as the page opens: what it did, what it answered, what it made."""
    m = fold() if more else ''
    return frame(name, back(), act, words(stat + say(text, n) + m + (f'<div style="align-self: stretch; margin: {SIB}px -6px 0; display: flex; flex-direction: column; gap: {SIB}px">{after}</div>' if after else '')))


REPLY = lambda: pill('Hold to reply', href='v2-watch-voice.dc.html', aria='Reply by voice')
REVIEW = lambda: pill('Review', 'chev_r', True, 'v2-watch-approve.dc.html')


def voice_page(target, mode='hold', title='New task', word='On'):
    """While it listens. hold: the finger is on the pill · off: it has slid away · tap: hands free, for a quick tap."""
    head, sub = {'hold': ('Release to send', 'Slide off to cancel.'), 'off': ('Release to cancel', 'Slide back to go on.'), 'tap': ('Tap to send', 'Take your time.')}[mode]
    where = f'<span style="max-width: 176px; {F13}; color: {SOFT}; {CUT}">{word} <span style="color: {INK}; {B}">{target}</span></span>'
    x = cancel() if mode != 'off' else circle(ic('close', 15, ON_WHITE, 2.8), 'Cancel').replace(glass('dark'), f'background: {CORAL}; border: none')
    return frame(title, x, voice_pill(mode == 'off'), words(where + f'<span style="{F17}; {B}; color: {CORAL if mode == "off" else INK}">{head}</span>' + soft(sub)))


def finger(x=178, y=ROW_Y + 16, r=22):
    """Where the finger is, on the boards only."""
    return f'<span aria-hidden="true" style="position: absolute; left: {x - r}px; top: {y - r}px; width: {2 * r}px; height: {2 * r}px; border-radius: {r}px; background: rgba(255,255,255,0.22); border: 1.5px solid rgba(255,255,255,0.55); box-sizing: border-box; z-index: 9"></span>'


def bubble(text, dashed=False):
    st = 'background: rgba(255,255,255,0.09); border: 1px dashed rgba(255,255,255,0.24)' if dashed else f'background: rgba(255,255,255,0.16); border: 1px solid transparent'
    return f'<span style="align-self: flex-end; max-width: 156px; {F15}; padding: 8px 12px; border-radius: 16px 16px 4px 16px; {st}; {clamp(LINES)}">{text}</span>'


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


def thumb(body, s=S_, W=WW, H=WH):
    w, h = round(W * s), round(H * s)
    return (f'<div style="width: {w}px; height: {h}px; border-radius: {round(40 * W / WW * s)}px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {WBG}; color: {D["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {W}px; height: {H}px; transform: scale({s}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px">{body}</div></div>')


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
