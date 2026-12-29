"""Long text on the phones: a card that opens its own page.

A text of yours longer than 20 lines is a card, in the composer and in the conversation: its first line, "Text" and its
size. A tap opens the whole text on a reading page. The host still gets the text itself, word for word, so the agent and
the desktop see what they see today. The Watch has the same card; it doesn't open there (v2-ds-watch-render).

Boards: v2-ds-long-text (spec), v2-ios-longtext-{composer,sent,page} + -light, v2-ios-longtext-motion,
v2-and-longtext-{composer,sent,page}. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_composer_budget as CB
    import v2_watch_kit as K

W, H, AW, AH = 390, 844, 412, 915
D = T['dark']
TITLE, SIZE, ASK = 'Limiter notes', '214 lines', 'Turn this into a plan'
LOG = '10:09:41 ERROR ledger: context deadline exceeded'
CUT = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis'


def two(n):
    return f'display: -webkit-box; -webkit-line-clamp: {n}; -webkit-box-orient: vertical; overflow: hidden'


# ---------------------------------------------------------------- the card
def ctile(th, size, r):
    t = T[th]
    return (f'<span style="width: {size}px; height: {size}px; border-radius: {r}px; background: {rgba(t["ink"], 0.08)}; color: {t["body"]}; '
            f'display: flex; align-items: center; justify-content: center; flex: none">{ic("doc", round(size * .5), sw=1.8)}</span>')


def in_composer(th, title=TITLE, size=SIZE, cls='', w=204):
    """56 high, radius 12: sits in the same strip as the picture tiles, with the same x."""
    t = T[th]
    return (f'<span class="{cls}" style="display: block; position: relative; width: {w}px; height: 56px; flex: none">'
            f'<a href="#" aria-label="{title}. Text, {size}. Opens" style="position: absolute; inset: 0; display: flex; align-items: center; gap: 10px; padding: 0 16px 0 10px; border-radius: 12px; box-sizing: border-box; '
            f'background: {rgba(t["ink"], 0.06)}; border: 1px solid {t["hair"]}; text-decoration: none">{ctile(th, 36, 9)}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 14.5px; font-weight: 600; line-height: 1.3; color: {t["ink"]}; {CUT}">{title}</span>'
            f'<span style="font-size: 12.5px; line-height: 1.3; color: {t["sec"]}; {CUT}">Text · {size}</span></span></a>'
            f'<button aria-label="Remove {title}" style="position: absolute; right: -5px; top: -5px; width: 20px; height: 20px; border-radius: 10px; background: #26272A; border: 0.75px solid rgba(255,255,255,0.25); color: #FFFFFF; display: flex; align-items: center; justify-content: center">{ic("close", 10, sw=2.8)}</button></span>')


def sent(th, title=TITLE, size=SIZE, plat='ios', cls='', dim=False, w=264):
    """On your side of the conversation, in the bubble's own colour and shape. The chevron means it opens."""
    t = T[th]
    bg = A.CONT_HI if plat == 'and' and th == 'dark' else t['bubble']
    fs = 16 if plat == 'and' else 15
    r = 4 if plat == 'and' else 6
    return (f'<a href="#" class="{cls}" aria-label="{title}. Text, {size}. Opens" style="align-self: flex-end; width: {w}px; box-sizing: border-box; display: flex; align-items: center; gap: 12px; padding: 12px 12px 12px 12px; '
            f'border-radius: 20px 20px {r}px 20px; background: {bg}; text-decoration: none; {"opacity: .7;" if dim else ""}">{ctile(th, 40, 11)}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="font-size: {fs}px; font-weight: 600; line-height: 1.3; color: {t["ink"]}; {two(2)}">{title}</span>'
            f'<span style="font-size: 13px; line-height: 1.3; color: {t["sec"]}">Text · {size}</span></span>{ic("chev_r", 15, t["muted"], 2.2)}</a>')


def bub(th, s, plat='ios', cls='', dim=False):
    t = T[th]
    if plat == 'and':
        return f'<div class="{cls}" style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: {"#18191B" if th == "dark" else t["bubble"]}; padding: 10px 14px; font-size: 16px; {"opacity: .7;" if dim else ""}">{s}</div>'
    return f'<div class="{cls}" style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px; {"opacity: .7;" if dim else ""}">{s}</div>'


def live(th, s, clock='', cls=''):
    t = T[th]
    return (f'<div class="{cls}" style="display: flex; align-items: center; gap: 8px; min-height: 28px">{arc(th, 12, 1.8, t["sec"])}<span style="font-size: 13px; font-weight: 500; color: {t["sec"]}">{s}'
            f'<span style="font-weight: 400; color: {t["muted"]}">  {clock}</span></span></div>')


def para(th, s, fs=15):
    return f'<p style="margin: 0; font-size: {fs}px; line-height: 1.45; color: {T[th]["body"]}">{s}</p>'


mine = lambda *x: f'<div style="display: flex; flex-direction: column; align-items: flex-end; gap: 6px">{"".join(x)}</div>'


# ---------------------------------------------------------------- composers with the card
def ios_composer(th, bottom, text=ASK, cards=None, cls=''):
    t = T[th]
    strip = ''.join([in_composer(th)] if cards is None else cards)
    strip = f'<div style="display: flex; gap: 12px; margin: -6px -2px 0; padding: 6px 11px 0; overflow: hidden">{strip}</div>' if strip else ''
    return (f'<div class="{cls}" style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; z-index: 4; border-radius: 29px; padding: 14px 10px 10px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; {glass(th)}">'
            f'{strip}'
            f'<div style="padding: 0 8px; min-height: 26px; font-size: 16px; line-height: 1.4; color: {t["ink"]}">{text}{CB.caret(th)}</div>'
            f'<div style="display: flex; align-items: center; gap: 8px"><a href="v2-ios-sheet-context.dc.html" aria-label="Add context and permissions" style="width: 36px; height: 36px; border-radius: 18px; display: flex; align-items: center; justify-content: center; color: {t["ink"]}">{ic("plus", 24, sw=2)}</a>'
            f'{model_chip(th, h=36, fs=14, href="v2-ios-sheet-model.dc.html")}<span style="flex: 1"></span>'
            f'<button aria-label="Send" style="width: 36px; height: 36px; border-radius: 18px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center; box-sizing: border-box">{ic("up", 20, sw=2.4)}</button></div></div>')


def and_composer(bottom, text=ASK, card=True):
    return A.input_bar_idle(text=text + CB.caret('dark'), top=f'<div style="display: flex; gap: 12px; padding: 0 12px; margin-bottom: 4px">{in_composer("dark")}</div>' if card else '', bottom=bottom)


def and_keyboard(h=296):
    key, fn = '#2B2C2F', '#1F2023'
    row = lambda n, inset=0, wide=False: (f'<div style="display: flex; gap: 6px; padding: 0 {5 + inset}px">' + (f'<span style="width: 50px; height: 44px; border-radius: 8px; background: {fn}"></span>' if wide else '')
                                          + ''.join(f'<span style="flex: 1; height: 44px; border-radius: 8px; background: {key}"></span>' for _ in range(n)) + (f'<span style="width: 50px; height: 44px; border-radius: 8px; background: {fn}"></span>' if wide else '') + '</div>')
    return (f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: {h}px; background: #131416; display: flex; flex-direction: column; gap: 9px; padding-top: 12px; box-sizing: border-box">'
            f'{row(10)}{row(9, 18)}{row(7, 0, True)}<div style="display: flex; gap: 6px; padding: 0 5px"><span style="width: 62px; height: 44px; border-radius: 22px; background: {fn}"></span><span style="flex: 1; height: 44px; border-radius: 8px; background: {key}"></span><span style="width: 62px; height: 44px; border-radius: 22px; background: #3A3F4B"></span></div></div>')


# ---------------------------------------------------------------- the reading page
def code(th, s, fs):
    return f'<code style="{MONO}; font-size: {fs - 1.5}px; color: {T[th]["ink"]}">{s}</code>'


def notes(th, fs=16):
    """The text as Markdown: headings, lists, a table; file links by name, never a path."""
    t = T[th]
    h1 = lambda s: f'<h2 style="margin: 0; font-size: {fs + 6}px; line-height: 1.25; font-weight: 700; letter-spacing: -0.01em; color: {t["ink"]}">{s}</h2>'
    h2 = lambda s: f'<h3 style="margin: 14px 0 0; font-size: {fs + 1.5}px; line-height: 1.3; font-weight: 700; color: {t["ink"]}">{s}</h3>'
    p = lambda s: f'<p style="margin: 0">{s}</p>'
    li = lambda tag, *x: f'<{tag} style="margin: 0; padding-left: 22px; display: flex; flex-direction: column; gap: 6px">' + ''.join(f'<li style="padding-left: 2px">{s}</li>' for s in x) + f'</{tag}>'
    c = lambda s: code(th, s, fs)
    td = lambda s, b=False, r=False: f'<td style="padding: 9px 12px; {"font-weight: 600; color: " + t["ink"] + ";" if b else ""} text-align: {"right" if r else "left"}; border-top: 1px solid {t["hair"]}">{s}</td>'
    hd = lambda s, r=False: f'<td style="padding: 8px 12px; font-size: {fs - 3}px; font-weight: 600; color: {t["sec"]}; text-align: {"right" if r else "left"}">{s}</td>'
    tab = (f'<table style="border-collapse: separate; border-spacing: 0; width: 100%; border: 1px solid {t["hair"]}; border-radius: 14px; font-size: {fs - 1.5}px"><tr>{hd("Service")}{hd("Now", True)}{hd("Next", True)}</tr>'
           f'<tr>{td("transfers", True)}{td("200", False, True)}{td("1,000", False, True)}</tr><tr>{td("balances", True)}{td("400", False, True)}{td("2,000", False, True)}</tr><tr>{td("exports", True)}{td("20", False, True)}{td("20", False, True)}</tr></table>')
    return (h1('Limiter notes') + p('From the load test on staging. What to change first, and what can wait.')
            + h2('What we saw') + li('ul', 'p99 stays under 5 ms up to 1,000 requests a second', 'Bursts over 2,000 answer 429, but without ' + c('Retry-After'), 'One slow client can use up the budget of all the others')
            + h2('Limits per second') + tab
            + h2('What to change') + li('ol', 'Give every client its own bucket in ' + c('limiter.go'), 'Move the limits to ' + c('limits.yaml'), 'Send ' + c('Retry-After') + ' with every 429')
            + h2('Can wait') + li('ul', 'Showing the budget in the dashboard', 'Different limits for test accounts'))


LOGS = ['10:09:41 ERROR ledger: context deadline exceeded', '  trace=7f3a91 tenant=acme route=/transfers', '10:09:41 WARN  pool: 48 of 50 connections in use',
        'goroutine 218 [select]:', 'ledger/ratelimit.(*Bucket).Take(0xc0001a4000)', '    bucket.go:87 +0x1c4', 'ledger/ratelimit.Middleware.func1()', '    limiter.go:42 +0x9e',
        'net/http.HandlerFunc.ServeHTTP(...)', '    server.go:2220', '10:09:42 INFO  retry 1 of 3 in 200ms', '10:09:42 ERROR ledger: context deadline exceeded', '  trace=7f3a92 tenant=acme route=/transfers',
        '10:09:43 INFO  retry 2 of 3 in 400ms', '10:09:43 WARN  pool: 50 of 50 connections in use', '10:09:44 ERROR ledger: giving up after 3 tries']


def raw(th, fs=13):
    t = T[th]
    return f'<div style="{MONO}; font-size: {fs}px; line-height: 1.6; color: {t["body"]}; white-space: pre-wrap; word-break: break-word">' + '\n'.join(LOGS) + '</div>'


def ios_page(th, title=TITLE, size=SIZE, inner=None, edit=False, scroll='', keep=0):
    t = T[th]
    sq = 'width: 40px; height: 40px; border-radius: 20px; display: flex; align-items: center; justify-content: center; flex: none'
    actions = f'<button aria-label="Copy" style="{sq}; color: {t["ink"]}">{ic("copy", 19)}</button>'
    if edit:
        actions = (f'<button aria-label="Edit in the message" style="height: 40px; padding: 0 14px 0 12px; border-radius: 20px; display: flex; align-items: center; gap: 7px; font-size: 15px; font-weight: 600; color: {t["ink"]}">{ic("edit", 18)}Edit</button>'
                   f'<span style="width: 1px; height: 20px; background: {t["hair2"]}"></span>' + actions)
    return (mist(th, 118)
            + f'<div style="position: absolute; left: 20px; right: 20px; top: 124px; bottom: 0; overflow: hidden"><div class="{scroll}" style="font-size: 16px; line-height: 1.5; color: {t["body"]}; display: flex; flex-direction: column; gap: 10px">{inner or notes(th)}</div></div>'
            + f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic("close", 19, sw=2.1), "Close")}'
            f'<span style="flex: 1; min-width: 0; text-align: center; display: flex; flex-direction: column"><span role="heading" aria-level="1" style="font-size: 16px; font-weight: 600; {CUT}">{title}</span><span style="font-size: 12.5px; color: {t["sec"]}">Text · {size}</span></span>'
            f'{gbtn(th, ic("share", 19), "Share")}</div>'
            f'<div style="position: absolute; right: 12px; bottom: 28px; height: 52px; border-radius: 26px; padding: 0 6px; display: flex; align-items: center; gap: 4px; box-sizing: border-box; z-index: 3; {glass(th, True)}">{actions}</div>')


def and_page(title=TITLE, size=SIZE, inner=None, edit=False):
    th, t = 'dark', D
    ed = (f'<button aria-label="Edit in the message" style="height: 48px; padding: 0 16px 0 12px; border-radius: 24px; display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 500; color: {t["ink"]}">{ic("edit", 22)}Edit</button>' if edit else '')
    return (f'<div style="position: absolute; left: 20px; right: 20px; top: 120px; bottom: 80px; overflow: hidden"><div style="font-size: 16px; line-height: 1.5; color: {t["body"]}; display: flex; flex-direction: column; gap: 10px">{inner or notes(th)}</div></div>'
            f'<div style="position: absolute; left: 4px; right: 20px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("close", 24, sw=2), "Close")}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span role="heading" aria-level="1" style="font-size: 20px; font-weight: 500; line-height: 1.3; {CUT}">{title}</span><span style="font-size: 14px; color: {t["sec"]}">Text · {size}</span></span></div>'
            f'<div style="position: absolute; left: 0; right: 0; bottom: 0; height: 80px; padding: 0 8px 12px; box-sizing: border-box; background: {A.CONT}; display: flex; align-items: center; justify-content: space-evenly">{ed}{A.icon_btn(ic("copy", 22), "Copy")}{A.icon_btn(fi("share_and", 22), "Share")}</div>')


# ---------------------------------------------------------------- screens
import re
STOP = lambda th: re.search(r'<button aria-label="Stop agent".*?</button>', I.composer_running(th), re.S).group(0)
MIC = lambda th: f'<button aria-label="Dictate" style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center; color: {T[th]["sec"]}">{ic("mic", 21)}</button>'


def ios_stream(th, inner, bottom):
    return f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {bottom}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{inner}</div>'


def ios_compose(th):
    before = mine(bub(th, 'Run the load test on staging')) + para(th, 'Done. p99 stays under 5 ms up to 1,000 requests a second.')
    return mist(th, 150) + I.nav_chat(th) + ios_stream(th, before, CB.KB + 8 + 164 + 16) + ios_composer(th, CB.KB + 8) + CB.keyboard(th)


def answer(th, fs=15):
    t = T[th]
    return (f'<span style="display: flex; align-items: center; gap: 4px; font-size: 13px; font-weight: 500; color: {t["sec"]}">Worked for 48s{ic("chev_r", 12, t["muted"], 2.4)}</span>'
            + para(th, 'Three steps, smallest risk first:', fs)
            + f'<ol style="margin: -6px 0 0; padding-left: 21px; font-size: {fs}px; line-height: 1.45; color: {t["body"]}"><li>A bucket per client, behind a flag</li><li>Limits read from {code(th, "limits.yaml", fs)}</li><li>{code(th, "Retry-After", fs)} on every 429</li></ol>'
            + para(th, 'Say go and I’ll start with the first.', fs))


def ios_sent(th, inner=None):
    inner = inner or mine(sent(th), bub(th, ASK)) + answer(th)
    top = para(th, 'Done. p99 stays under 5 ms up to 1,000 requests a second.')
    return mist(th, 150) + I.nav_chat(th) + f'<div style="position: absolute; left: 16px; right: 16px; top: 128px; display: flex; flex-direction: column; gap: 16px">{top}{inner}</div>' + I.composer_running(th, 'Ask anything, @ files, / actions').replace(STOP(th), MIC(th))


def and_top():
    return f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back", "v2-and-home.dc.html")}{A.and_title()}{A.icon_btn(ic("more_v", 22), "More options")}</div>'


def and_compose():
    th = 'dark'
    before = mine(bub(th, 'Run the load test on staging', 'and')) + para(th, 'Done. p99 stays under 5 ms up to 1,000 requests a second.', 16)
    return and_top() + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {296 + 8 + 184 + 16}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 14px; overflow: hidden">{before}</div>' + and_composer(296 + 8) + and_keyboard()


def and_sent():
    th = 'dark'
    return (and_top() + f'<div style="position: absolute; left: 16px; right: 16px; top: 128px; display: flex; flex-direction: column; gap: 16px">{para(th, "Done. p99 stays under 5 ms up to 1,000 requests a second.", 16)}'
            f'{mine(sent(th, plat="and"), bub(th, ASK, "and"))}{answer(th, 16)}</div>' + A.input_bar('Ask anything, @ files, / actions', running=False))


# ---------------------------------------------------------------- commands, skills and files: words of the sentence, before and after sending
compare = lambda th, plat='ios': f'{named(th, "plan", plat=plat)} {named(th, "skill", "api-review", plat)} Compare {named(th, "file", "bucket.go", plat)} with {named(th, "file", "store.go", plat)}, then fix the slower one'
with_skill = lambda th: f'Good. Let {said(th, "skill", "api-review")} check the transfers endpoint before we ship'


def ios_chips(th):
    before = mine(bub(th, with_skill(th))) + para(th, 'Two things to fix first: the limit isn’t in the docs, and 429 has no Retry-After.') + para(th, 'Shall I do both?')
    return mist(th, 150) + I.nav_chat(th) + ios_stream(th, before, CB.KB + 8 + 136 + 16) + ios_composer(th, CB.KB + 8, compare(th), []) + CB.keyboard(th)


def draft_state(th, plat, glyph, title, line, action=''):
    """A page with nothing in it yet: Home's tile, one line, one line. No card: there is nothing to put a frame around."""
    t = T[th]
    ios = plat == 'ios'
    box = f'background: {t["card"]}; border: 1px solid {t["hair"]}' if ios else f'background: {A.CONT_HI}'
    btn = f'<button style="margin-top: 8px; height: {44 if ios else 48}px; padding: 0 20px; border-radius: 24px; background: {rgba(t["ink"], .07 if th == "light" else .11)}; font-size: {16 if ios else 14}px; font-weight: 600; color: {t["ink"]}">{action}</button>' if action else ''
    return (f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px; text-align: center"><span style="width: 56px; height: 56px; border-radius: 16px; {box}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; margin-bottom: 8px">{glyph}</span>'
            f'<span role="heading" aria-level="2" style="font-size: 22px; line-height: 28px; font-weight: {700 if ios else 500}; letter-spacing: -0.01em; color: {t["ink"]}">{title}</span><span style="font-size: {15 if ios else 14}px; line-height: 20px; color: {t["sec"]}; max-width: 310px; text-wrap: balance">{line}</span>{btn}</div>')


CLOCK = lambda th: fi('clock', 28, tone(th, 'violet'))
SETUP = ('Say what should run, and when', 'The agent sets up the schedule with you.')
GONE = ('MacBook Pro is offline', 'Your text is kept. Send it when the computer is back, or pick another one below.', 'Retry')
WHAT = 'Every weekday at 9, list the failed builds'


def ios_prompt(th, off=False):
    t = T[th]
    pill = lambda x, lab: gpill(th, x + ic('chev_d', 13, t['sec'], 2.4), lab, h=32, fs=14, pad='0 12px')
    pills = pill(ic('folder', 16, t['sec'], 2) + 'No project', 'Project') + pill(dot(t['muted'] if off else tone(th, 'emerald'), 8) + 'MacBook Pro', 'Computer')
    state = draft_state(th, 'ios', fi('laptop', 28, t['sec']), *GONE) if off else draft_state(th, 'ios', CLOCK(th), *SETUP)
    return (f'<div style="position: absolute; left: 16px; right: 16px; top: 56px; height: 44px; display: flex; align-items: center; gap: 12px">{gbtn(th, ic("back", 20, sw=2.2), "Back")}<span role="heading" aria-level="1" style="font-size: 17px; font-weight: 600">New automation</span></div>'
            f'<div style="position: absolute; left: 16px; right: 16px; top: 116px; bottom: {28 + 136 + 8 + 32 + 16}px; display: flex; align-items: center; justify-content: center">{state}</div>'
            f'<div style="position: absolute; left: 16px; right: 16px; bottom: {28 + 136 + 8}px; display: flex; gap: 8px">{pills}</div>' + ios_composer(th, 28, f'{named(th, "automation")} {WHAT}', []).replace(CB.caret(th), '').replace('<button aria-label="Send" style="', '<button aria-label="Send" style="' + ('opacity: .42; ' if off else '')))


def and_prompt(off=False):
    th, t = 'dark', D
    state = draft_state(th, 'and', fi('laptop', 28, t['sec']), *GONE) if off else draft_state(th, 'and', CLOCK(th), *SETUP)
    pills = A.m3chip(ic('folder', 18, t['sec']) + 'No project' + ic('chev_d', 16, t['sec'], 2.2), label='Project') + A.m3chip(dot(t['muted'] if off else tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 16, t['sec'], 2.2), label='Computer')
    comp = and_composer(24, f'{named(th, "automation", plat="and")} {WHAT}', card=False).replace(CB.caret(th), '')
    if off:
        comp = re.sub(r'(<[ab][^>]*aria-label="Send"[^>]*style=")', r'\1opacity: .42; ', comp)
    return (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<span role="heading" aria-level="1" style="font-size: 22px">New automation</span></div>'
            f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 218px; display: flex; align-items: center; justify-content: center">{state}</div>'
            f'<div style="position: absolute; left: 16px; right: 16px; bottom: 168px; display: flex; gap: 8px">{pills}</div>' + comp)


def and_chips():
    th = 'dark'
    before = mine(bub(th, with_skill(th), 'and')) + para(th, 'Two things to fix first: the limit isn’t in the docs, and 429 has no Retry-After.', 16) + para(th, 'Shall I do both?', 16)
    comp = and_composer(296 + 8, compare(th, 'and'), card=False)
    return and_top() + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {296 + 8 + 150 + 16}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 14px; overflow: hidden">{before}</div>' + comp + and_keyboard()


# ---------------------------------------------------------------- motion (iOS): paste -> card -> send -> open -> back
def motion(th='light'):
    t = T[th]
    L = K.Loop('lt', 15)
    N = L.N
    ty = lambda pts, base='': L.an('transform: translateY($px)', pts, base)
    kb = CB.keyboard(th)
    KBH = CB.KB
    # keyboard leaves on send
    k_kb = ty([(0, 0), (4.4, 0), (4.75, KBH + 10), (14.4, KBH + 10), (14.41, 0), (N, 0)])
    # empty field, then the card, then the words
    k_ph = L.show((0, 1.45), (14.4, N))
    k_paste = L.show((.5, 1.4))
    k_full = L.show((1.45, 4.4), up=.18)
    k_grow = L.an('height: $px', [(0, 92), (1.45, 92), (1.8, 162), (4.4, 162), (4.41, 92), (N, 92)], 'height: 92px;')
    k_card = L.an('$', [(0, 'transform: scale(.92); opacity: 0'), (1.5, 'transform: scale(.92); opacity: 0'), (1.85, 'transform: scale(1); opacity: 1'), (N, 'transform: scale(1); opacity: 1')], 'transform-origin: 20% 80%;')
    words = ''.join(f'<span class="{L.show((2.3 + i * .16, 4.6), up=.08)}">{w} </span>' for i, w in enumerate(ASK.split()))
    # the message rises into the conversation
    k_msg = L.an('$', [(0, 'transform: translateY(330px); opacity: 0'), (4.4, 'transform: translateY(330px); opacity: 0'), (4.5, 'transform: translateY(300px); opacity: 1'), (4.95, 'transform: translateY(0); opacity: 1'), (14.2, 'transform: translateY(0); opacity: 1'), (14.4, 'transform: translateY(0); opacity: 0'), (N, 'transform: translateY(330px); opacity: 0')])
    k_live = L.show((5.2, 14.2))
    k_bar = L.show((4.7, 14.3))
    # the card becomes the page: same corner, grows from where it is
    CX, CY, CWI, CH_ = 110, 190, 264, 66
    a, b = 'left: %dpx; top: %dpx; width: %dpx; height: %dpx; border-radius: %dpx' % (CX, CY, CWI, CH_, 20), 'left: 0px; top: 0px; width: 390px; height: 844px; border-radius: 0px'
    k_pg = L.an('$', [(0, a), (7.0, a), (7.38, b), (12.0, b), (12.34, a), (N, a)])
    k_pgo = L.show((7.0, 12.34), up=.06, down=.06)
    k_in = L.show((7.05, 12.04), up=.2, down=.16)
    k_scr = ty([(0, 0), (8.6, 0), (9.6, -250), (12.4, -250), (12.41, 0), (N, 0)])
    bar_txt = f'<span style="color: {t["muted"]}">Ask anything, @ files, / actions</span>{CB.caret(th)}'
    tools = (f'<div style="position: absolute; left: 6px; right: 6px; bottom: 6px; display: flex; align-items: center; gap: 8px"><span style="width: 36px; height: 36px; display: flex; align-items: center; justify-content: center; color: {t["ink"]}">{ic("plus", 24, sw=2)}</span>'
             f'{model_chip(th, h=36, fs=14)}<span style="flex: 1"></span><span style="position: relative; width: 36px; height: 36px"><span class="{k_ph}" style="position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; color: {t["ink"]}">{ic("mic", 24, sw=2)}</span>'
             f'<span class="{k_full}" style="position: absolute; inset: 0; border-radius: 18px; display: flex; align-items: center; justify-content: center; box-sizing: border-box; {glass_prominent(th)}">{ic("up", 18, sw=2.4)}</span></span></div>')
    comp = (f'<div class="{L.show((0, 4.4), (14.4, N), down=.2)}" style="position: absolute; inset: 0; z-index: 4; pointer-events: none"><div class="{k_grow}" style="position: absolute; left: 12px; right: 12px; bottom: {KBH + 8}px; border-radius: 25px; box-sizing: border-box; {glass(th)}">'
            f'<span class="{k_ph}" style="position: absolute; left: 15px; top: 14px; font-size: 16px; white-space: nowrap">{bar_txt}</span>'
            f'<span class="{k_full}" style="position: absolute; left: 15px; right: 15px; top: 14px"><span class="{k_card}" style="display: block; width: 204px">{in_composer(th)}</span>'
            f'<span style="display: block; padding: 10px 0 0; font-size: 16px">{words}</span></span>{tools}</div></div>')
    paste = (f'<div class="{k_paste}" style="position: absolute; left: 20px; bottom: {KBH + 112}px; z-index: 6; height: 40px; border-radius: 20px; padding: 0 18px; display: flex; align-items: center; font-size: 15px; font-weight: 500; {glass(th, True)}">Paste</div>')
    msg = f'<div class="{k_msg}" style="position: absolute; left: 16px; right: 16px; top: {CY}px; z-index: 2">{mine(sent(th), bub(th, ASK))}</div>'
    pg = (f'<div class="{k_pgo}" style="position: absolute; inset: 0; z-index: 8"><div class="{k_pg}" style="position: absolute; overflow: hidden; background: {t["canvas"]}; box-shadow: 0 10px 40px rgba(0,0,0,.18)">'
          f'<div class="{k_in}" style="position: absolute; left: 0; top: 0; width: 390px; height: 844px">{ios_page(th, scroll=k_scr)}</div></div></div>')
    body = (mist(th, 150) + I.nav_chat(th) + f'<div style="position: absolute; left: 16px; right: 16px; top: 128px">{para(th, "Done. p99 stays under 5 ms up to 1,000 requests a second.")}</div>'
            + msg + f'<div class="{k_live}" style="position: absolute; left: 16px; top: {CY + 66 + 6 + 41 + 14}px">{live(th, "Thinking…", "0:04")}</div>'
            + f'<div class="{k_bar}">{I.composer_running(th)}</div>' + comp + paste + f'<div class="{k_kb}" style="position: absolute; left: 0; right: 0; bottom: 0; height: {KBH}px; z-index: 5">{kb}</div>' + pg
            + (L.tap(48, 844 - KBH - 132, 1.35) + L.tap(350, 844 - KBH - 36, 4.35) + L.tap(CX + 130, CY + 34, 6.95) + L.tap(34, 78, 11.95)).replace('background: #FFFFFF', 'background: #7A8090'))
    return body + L.style()


# ---------------------------------------------------------------- spec
def mini(title, see, body, th='dark', S=0.62, w0=W, h0=H, plat='ios', h=None, y=0):
    t = T[th]
    w, hh = round(w0 * S), round((h or h0) * S)
    fam, fs = (A.ROBOTO, 16) if plat == 'and' else ('Inter, system-ui, -apple-system, sans-serif', 15)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px"><div style="display: flex; flex-direction: column; gap: 3px; min-height: 60px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {hh}px; border-radius: {28 if not h else 20}px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: {-y * S}px; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; line-height: 1.38; color: {t["ink"]}">{body}</div></div></div>')


def head(s, sub=''):
    return f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 15px; font-weight: 700">{s}</span>' + (f'<span style="font-size: 13px; color: {D["sec"]}">{sub}</span>' if sub else '') + '</div>'


row = lambda *x, gap=24: f'<div style="display: flex; gap: {gap}px; align-items: flex-start">{"".join(x)}</div>'


def case(title, see, inner, th='light', h=230, plat='ios'):
    """A piece of the conversation at 1:1 on 390 pt, shown at .8."""
    return mini(title, see, f'<div style="position: absolute; left: 16px; right: 16px; top: 22px; display: flex; flex-direction: column; gap: 12px">{inner}</div>', th, .78, W, h, plat, h)


def status(th, s, act='', bad=False, plat='ios'):
    t = T[th]
    c = tone(th, 'coral', True) if bad else t['sec']
    return f'<div style="align-self: flex-end; display: flex; gap: 8px; font-size: 12.5px; color: {c}; margin-top: -4px">{s}' + (f'<b style="font-weight: 600; color: {t["ink"]}">{act}</b>' if act else '') + '</div>'


def swatch(th, title, *cards):
    t = T[th]
    return (f'<div style="flex: 1; display: flex; flex-direction: column; gap: 10px"><span style="font-size: 12px; color: {D["sec"]}">{title}</span>'
            f'<div style="height: 134px; border-radius: 20px; border: 1px solid {D["hair"]}; background: {t["canvas"]}; color: {t["ink"]}; display: flex; align-items: center; justify-content: center; gap: 36px"><span style="display: flex">{"".join(cards)}</span></div></div>')


def spec():
    flow_i = row(mini('1 · Paste', 'More than 20 lines becomes a card. Keep typing under it.', ios_compose('light'), 'light'),
                 mini('2 · Sent', 'The card, then your words. Tap it to read.', ios_sent('light'), 'light'),
                 mini('3 · Its own page', 'It grows out of the card. ✕ puts you back where you were.', ios_page('light'), 'light'),
                 mini('Before sending', 'Same page, plus Edit: the text goes back into the field.', ios_page('light', edit=True), 'light'),
                 mini('A log or code', 'As you pasted it, every line break kept.', ios_page('light', LOG, '386 lines', raw('light')), 'light'),
                 mini('Dark', '', ios_sent('dark')))
    f = lambda title, see, body: mini(title, see, body, 'dark', .57, AW, AH, 'and')
    flow_a = row(f('1 · Paste', 'Same strip as the pictures you attach.', and_compose()), f('2 · Sent', 'Container colour and corners of the Android bubble.', and_sent()),
                 f('3 · Its own page', 'Container transform. Back or ✕ returns.', and_page()), f('Before sending', 'Edit joins Copy and Share in the bar.', and_page(edit=True)),
                 f('A log or code', '', and_page(LOG, '386 lines', raw('dark'))),
                 f'<div style="flex: 1; display: flex; flex-direction: column; gap: 10px"><div style="min-height: 60px; display: flex; flex-direction: column; gap: 3px"><span style="font-size: 13px; font-weight: 700">Apple Watch</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">Same card, over 10 lines. It doesn’t open; a tap says where.</span></div>'
                 f'{WATCH}</div>', gap=22)
    cards = row(swatch('light', 'Composer · 56 high, corner 12, like a picture tile', in_composer('light')), swatch('dark', 'Composer', in_composer('dark')),
                swatch('light', 'Sent · 264 wide, the bubble’s colour and corners', sent('light', w=264)), swatch('dark', 'Title up to two lines', sent('dark', 'Postmortem: transfers slowed down for eleven minutes on Tuesday', '1,240 words')))
    cases = row(case('Up to 20 lines', 'Stays a bubble, whole', mine(bub('light', 'p99 is fine. Two things left:<br>– limits in limits.yaml<br>– Retry-After on every 429<br>Do both, then run the tests.'))),
                case('Only the text', 'No words, no empty bubble', mine(sent('light'))),
                case('More than one', 'One under the other, in the order you pasted', mine(sent('light'), sent('light', LOG, '386 lines'), bub('light', 'Compare these two'))),
                case('With a picture', 'Pictures first, then text, then words', mine(f'<span style="width: 88px; height: 60px; border-radius: 14px; background: linear-gradient(135deg, #C9D3E6, #8EA3C8)"></span>', sent('light'), bub('light', 'Why the gap?')), h=230),
                case('Waiting for network', 'Dimmed like any queued message', mine(sent('light', dim=True), bub('light', ASK, dim=True)) + status('light', 'Queued · Waiting for connection')))
    cases2 = row(case('Not sent', 'Same line as today, under the message', mine(sent('light', dim=True), bub('light', ASK, dim=True)) + status('light', 'Send failed · Host busy', 'Retry', True)),
                 case('Written on the Mac', 'One long message: one card', mine(sent('light', 'Release checklist for the new limiter', '640 words')) + para('light', 'I’ll take it from the top.')),
                 case('With a command', '/plan stays in the bubble', mine(sent('light'), bub('light', '<b style="font-weight: 600">/plan</b>'))),
                 case('In one line elsewhere', 'Home, search, notification: your words, else the title',
                      f'<div style="border-radius: 18px; background: #FFFFFF; border: 1px solid {T["light"]["hair"]}; overflow: hidden">' + ''.join(
                          f'<div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 14px; {"border-top: 1px solid " + T["light"]["hair"] if i else ""}">{ic("doc", 17, T["light"]["sec"], 1.8)}<span style="flex: 1; {CUT}">{s}</span></div>' for i, s in enumerate((ASK, TITLE))) + '</div>'),
                 case('Two at once', 'The strip scrolls sideways', f'<div style="margin: 34px -4px 0; position: relative; height: 150px">{ios_composer("light", 0, "Compare these two", [in_composer("light"), in_composer("light", LOG, "386 lines")])}</div>'))
    rules = [('When', 'More than 20 lines, counted at 36 characters a line (18 for Chinese), so every phone and every text size agrees. On the Watch: more than 10, at 21 a line.'),
             ('Title', 'The first line that has words, without its Markdown signs. One line in the composer, two in the conversation.'),
             ('Size', 'Lines when the text has more than 20 of them. Otherwise words, or characters for Chinese.'),
             ('Page', 'Markdown is laid out, files by name. Text without Markdown keeps its line breaks: with more than 20 lines it is set in mono, otherwise as prose.'),
             ('Copy, Share', 'On the page: this text only. Hold the message: Copy takes everything, Edit puts the card and your words back.'),
             ('The agent', 'Gets the text itself, word for word, before your words. The card is only how the phone shows it. A “/word” inside it never runs as a command.'),
             ('The agent’s replies', 'Always whole on the phones: they are what you came to read. On the Watch: the first 10 lines, then a card. Files you attach keep their chips.')]
    rl = '<div>' + ''.join(f'<div style="display: flex; gap: 24px; padding: 12px 0; border-top: 1px solid {D["hair"]}; font-size: 13.5px; line-height: 1.5"><span style="width: 150px; flex: none; font-weight: 700">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules) + '</div>'
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 44px">'
            f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Long text is a card</h1><span style="font-size: 15px; color: {D["sec"]}">Its first line and its size. A tap opens it on its own page. iPhone, Android, Watch.</span></div>'
            f'<div style="display: flex; flex-direction: column; gap: 16px">{head("iPhone")}{flow_i}</div><div style="display: flex; flex-direction: column; gap: 16px">{head("Android")}{flow_a}</div>'
            f'<div style="display: flex; flex-direction: column; gap: 16px">{head("The card, 1:1")}{cards}</div>'
            f'<div style="display: flex; flex-direction: column; gap: 16px">{head("Cases")}{cases}{cases2}</div>'
            f'<div style="display: flex; flex-direction: column; gap: 10px">{head("Rules")}{rl}</div></div>')


def watch_col():
    one = lambda told: (f'<div style="width: 208px; height: 248px; border-radius: 42px; overflow: hidden; position: relative; background: #000; border: 1px solid {D["hair2"]}">'
                        + K.frame('Add rate limiter', K.back(), K.pill('Hold to reply'), K.words(K.ref(TITLE, 'Text · ' + SIZE, told) + K.bubble(ASK))) + '</div>')
    return one(False) + one(True)


if __name__ == '__main__':
    WATCH = watch_col()
    for th in ('dark', 'light'):
        sx = '' if th == 'dark' else '-light'
        page('v2-ios-longtext-composer' + sx, 'PocketIon v2 · Long text pasted', ios_compose(th), W, H, th)
        page('v2-ios-automation-prompt' + sx, 'PocketIon v9 · An automation, by saying it', ios_prompt(th), W, H, th)
        page('v2-ios-composer-chips' + sx, 'PocketIon v9 · A command and a skill in a message', ios_chips(th), W, H, th)
        page('v2-ios-longtext-sent' + sx, 'PocketIon v2 · Long text sent', ios_sent(th), W, H, th)
        page('v2-ios-longtext-page' + sx, 'PocketIon v2 · Long text page', ios_page(th), W, H, th)
    page('v2-ios-longtext-motion', 'PocketIon v2 · Long text, in motion', motion('light'), W, H, 'light')
    page('v2-and-longtext-composer', 'PocketIon v2 · Android long text pasted', and_compose(), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    for th in ('dark', 'light'):
        page('v2-ios-automation-prompt-offline' + ('' if th == 'dark' else '-light'), 'PocketIon v9 · An automation, the computer is offline', ios_prompt(th, True), W, H, th)
    page('v2-and-automation-prompt', 'PocketIon v9 · Android · An automation, by saying it', and_prompt(), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-and-automation-prompt-offline', 'PocketIon v9 · Android · An automation, the computer is offline', and_prompt(True), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-and-composer-chips', 'PocketIon v9 · Android · A command and a skill in a message', and_chips(), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-and-longtext-sent', 'PocketIon v2 · Android long text sent', and_sent(), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-and-longtext-page', 'PocketIon v2 · Android long text page', and_page(), AW, AH, 'dark', family=A.ROBOTO, font_size=16)
    page('v2-ds-long-text', 'PocketIon v2 · Long text', spec(), 1720, 2748, 'dark')
    print('long text ok')
