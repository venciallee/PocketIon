"""Pairing a computer: the scanner and the sign-in page. The sign-in page is one page instead of a box in a box in a sheet:
the address sits under the title, Google's page fills the rest, and while there is nothing to do the mark stands there,
its ring turning, instead of an empty page. Google's page is never drawn: a dashed frame stands for it. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import normalize
import io, contextlib, math
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_greeting as HG
    import v2_watch_kit as K
    import v2_pages as P
    import v2_to_home as LM
    import v2_popups as U

D = T['dark']
SEC, INK, BODY = D['sec'], D['ink'], D['body']
W, H, AW, AH = 390, 844, 412, 915
TOP = 62
HOST = 'MacBook Pro'


# ---------------------------------------------------------------- the ring turns, for as long as it takes
def waiting(th, size=72, turn=110, loop=None):
    """The mark, its ring turning: once in 0.9 s, slow, fast, slow. The same as at launch."""
    if not loop: return LM.glyph(size, th, turn)
    n = int(loop.N / .9)
    c = loop.an('transform: rotate($deg)', [(r * .9, r * 360) for r in range(n + 1)] + ([(loop.N, n * 360)] if n * .9 < loop.N else []), f'transform: rotate({turn}deg); ', 'cubic-bezier(.65,0,.35,1)')
    return LM.glyph(size, th, attr=f'class="{c}" style="transform-origin: 12px 12px"')


# ---------------------------------------------------------------- the page
def address(th, host):
    return f'{fi("lock", 11, tone(th, "emerald"))}<span>{host}</span>'


def head(th, plat, host, title='Sign in with Google', left='close', more=True):
    m = (gbtn(th, ic('more', 20), 'More', nested=True) if plat == 'ios' else P.a_btn('more_v', 'More')) if more else ''
    return sheet_top(th, plat, title, m, address(th, host) if host else '', left)


def google(th, plat):
    """Google's page is Google's. A dashed frame, grey bars, no field and no button."""
    bar = lambda w, h=10: f'<span style="display: block; width: {w}; height: {h}px; border-radius: {h // 2}px; background: #DADDE2"></span>'
    return (f'<div style="position: absolute; inset: 0; background: #FFFFFF; color: #2A2C31"><div style="position: absolute; left: 16px; right: 16px; top: 16px; bottom: 34px; border: 1.5px dashed #B8BCC4; border-radius: 22px; padding: 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 16px">'
            f'<span style="font-size: 13px; font-weight: 600; color: #55585F">Google’s own page, not drawn here</span>{bar("52%", 14)}{bar("84%")}{bar("66%")}'
            f'<span style="margin-top: auto; font-size: 13px; line-height: 18px; color: #55585F">It fills everything from the bar to the bottom. Account, password and the second step happen here, with the phone’s own keyboard and password manager.</span></div></div>')


def middle(th, plat, big, small, mark_, more='', note=''):
    t = T[th]
    n = f'<p style="position: absolute; left: 32px; right: 32px; bottom: 50px; margin: 0; text-align: center; font-size: 13px; line-height: 18px; color: {t["sec"]}; text-wrap: balance">{note}</p>' if note else ''
    return (f'<div style="position: absolute; left: 32px; right: 32px; top: 0; bottom: 130px; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; gap: 20px">{mark_}'
            f'<span style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 17px; line-height: 22px; font-weight: 600">{big}</span><span style="font-size: 15px; line-height: 20px; color: {t["sec"]}; text-wrap: balance">{small}</span></span>{more}</div>{n}')


NOTE = 'You type your password on Google’s page. PocketIon keeps only what Google gives back, on this phone.'


def state(th, plat, name, mark_=None):
    """(address, how far the page is, what stands under the bar)"""
    big = lambda label: f'<button style="height: {50 if plat == "ios" else 56}px; padding: 0 28px; border-radius: 28px; background: {T[th]["cta_bg"]}; color: {T[th]["cta_fg"]}; font-size: {17 if plat == "ios" else 16}px; font-weight: 600">{label}</button>'
    w = mark_ or waiting(th)
    return {'opening': ('antigravity.google.com', .35, middle(th, plat, 'Opening Google', 'This can take a few seconds.', w, note=NOTE)),
            'slow': ('antigravity.google.com', .35, middle(th, plat, 'Still opening', 'Check your network or your VPN.', w, note=NOTE)),
            'page': ('accounts.google.com', 0, google(th, plat)),
            'done': ('antigravity.google.com', .7, middle(th, plat, 'Signed in', f'Connecting to {HOST}', w)),
            'wait': ('antigravity.google.com', 0, middle(th, plat, 'Signed in', f'Connecting to {HOST}', w, big('Continue'))),
            'error': ('accounts.google.com', 0, middle(th, plat, 'Google can’t be reached', 'Check your network or your VPN. It tries again by itself when the network is back.', f'<span style="color: {tone(th, "amber", True)}">{fi("warn", 40)}</span>', big('Try again'), f'<span style="{MONO}; font-size: 12px">Code -1001</span>'))}[name]


def line(th, part, cls=''):
    return f'<span aria-hidden="true" style="position: absolute; left: 0; right: 0; top: -1px; height: 1px; background: {T[th]["hair"]}"></span>' + (f'<span aria-hidden="true" {cls} style="position: absolute; left: 0; top: -2px; height: 2px; width: {part * 100:.0f}%; background: {tone(th, "blue")}"></span>' if part else '')


def page_ios(th, name, body=None, host=None, part=None):
    t = T[th]
    h, p, b = state(th, 'ios', name)
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["canvas"]}"></div><div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}"></div>'
            f'<section aria-label="Sign in with Google" style="position: absolute; left: 0; right: 0; top: {TOP}px; bottom: 0; border-radius: 38px 38px 0 0; background: {t["sheet"]}; overflow: hidden; display: flex; flex-direction: column">'
            f'<div style="padding: 16px 16px 12px; flex: none">{head(th, "ios", host or h)}</div><div style="flex: 1; position: relative">{body or b}{line(th, p if part is None else part)}</div></section>')


def page_and(th, name):
    h, p, b = state(th, 'and', name)
    return (f'<section aria-label="Sign in with Google" style="position: absolute; inset: 0; background: {T[th]["canvas"]}; display: flex; flex-direction: column"><div style="padding: 48px 4px 8px 16px; flex: none; display: flex; align-items: center; gap: 16px">'
            f'<button aria-label="Close" style="width: 24px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("close", 24, sw=2)}</button><span style="flex: 1"><h2 style="margin: 0; font-size: 22px; line-height: 28px; font-weight: 400">Sign in with Google</h2>'
            f'<span style="display: flex; align-items: center; gap: 4px; font-size: 14px; line-height: 20px; color: {T[th]["sec"]}">{address(th, h)}</span></span>{P.a_btn("more_v", "More")}</div><div style="flex: 1; position: relative">{b}{line(th, p)}</div></section>')


# ---------------------------------------------------------------- the scanner
STEPS = [('Settings', 'Environments'), ('Turn on', 'Remote Control'), ('Scan the code next to', 'Device name')]


def viewfinder(h):
    c = '#F4F5F6'
    corner = lambda a, b, r: f'<span style="position: absolute; {a}: 0; {b}: 0; width: 38px; height: 38px; border-{a}: 4px solid {c}; border-{b}: 4px solid {c}; border-radius: {r}"></span>'
    return (f'<div style="position: relative; height: {h}px; border-radius: 22px; background: radial-gradient(120% 90% at 50% 40%, #2A2C31, #0B0C0E); overflow: hidden; display: flex; align-items: center; justify-content: center"><div aria-hidden="true" style="position: relative; width: 200px; height: 200px">'
            + corner('left', 'top', '16px 0 0 0') + corner('right', 'top', '0 16px 0 0') + corner('left', 'bottom', '0 0 0 16px') + corner('right', 'bottom', '0 0 16px 0')
            + f'<span style="position: absolute; left: 26px; right: 26px; top: 99px; height: 2px; border-radius: 1px; background: {c}; box-shadow: 0 0 14px rgba(255,255,255,0.6)"></span></div>'
            f'<div style="position: absolute; left: 12px; right: 12px; bottom: 12px; display: flex; justify-content: space-between">{gbtn("dark", ic("flash", 18), "Torch")}{gbtn("dark", fi("image", 18), "Choose from Photos")}</div></div>')


def scanner(th, plat):
    t = T[th]
    fs, sm = (16, 13) if plat == 'ios' else (16, 14)
    num = lambda i: f'<span style="width: 34px; height: 28px; display: flex; align-items: center; justify-content: center; flex: none; font-size: {fs}px; font-weight: 600; color: {t["sec"]}; font-variant-numeric: tabular-nums">{i}</span>'
    words = [f'Settings → <b style="font-weight: 600">Environments</b>', f'Turn on <b style="font-weight: 600">Remote Control</b>', f'Scan the code next to <b style="font-weight: 600">Device name</b>']
    rows = [f'<div style="display: flex; align-items: center; gap: 12px; min-height: 44px; padding: 0 16px; font-size: {fs}px; line-height: 21px">{num(i + 1)}<span>{w}</span></div>' for i, w in enumerate(words)]
    paste = f'<div style="display: flex; align-items: center; gap: 12px; min-height: 60px; padding: 0 16px"><span style="width: 34px; display: flex; justify-content: center; flex: none">{badge(th, "neutral", "link")}</span><span style="flex: 1; display: flex; flex-direction: column; gap: 2px"><span style="font-size: {fs}px; line-height: 21px">Paste link instead</span><span style="font-size: {sm}px; line-height: 18px; color: {t["sec"]}">From “copy link” next to the code</span></span>{ic("chev_r", 16, t["muted"], 2.2)}</div>'
    box = lambda r: P.box(th, r, inset=62)
    title = f'<span style="font-size: {sm}px; line-height: 18px; font-weight: 600; color: {t["sec"]}">On your computer, in Antigravity</span>'
    return (f'{viewfinder(300)}<div style="display: flex; flex-direction: column; gap: 8px; padding-top: 20px">{title}{box(rows)}</div><div style="padding-top: 20px">{box([paste])}</div>'
            f'<p style="margin: 8px 0 0; font-size: {sm}px; line-height: 18px; color: {t["sec"]}">Turn Remote Control off there to end the access.</p>')


def scan_ios(th):
    t = T[th]
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["canvas"]}"></div><div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}"></div>'
            f'<section aria-label="Pair via QR Code" style="position: absolute; left: 0; right: 0; top: {TOP}px; bottom: 0; border-radius: 38px 38px 0 0; background: {t["sheet"]}; overflow: hidden; padding: 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 16px">{sheet_top(th, "ios", "Pair via QR Code")}<div>{scanner(th, "ios")}</div></section>')


def scan_and(th='dark'):
    return (f'<section aria-label="Pair via QR Code" style="position: absolute; inset: 0; background: {T[th]["canvas"]}; display: flex; flex-direction: column"><div style="padding: 48px 16px 16px; display: flex; align-items: center; gap: 16px"><button aria-label="Close" style="width: 24px; height: 48px; display: flex; align-items: center; justify-content: center">{ic("close", 24, sw=2)}</button>'
            f'<h2 style="margin: 0; font-size: 22px; line-height: 28px; font-weight: 400">Pair via QR Code</h2></div><div style="padding: 0 16px">{scanner(th, "and")}</div></section>')


# ---------------------------------------------------------------- motion
def motion(th='light'):
    L = K.Loop('si', 9)
    a, g = 2.6, 5.4
    w = waiting(th, 72, loop=L)
    show = lambda *s: L.show(*s, up=.2, down=.2)
    A, G, Z = show((0, a), (8.8, 9)), show((a, g)), show((g, 8.8))
    t = T[th]
    lay_ = lambda c, x, z='': f'<div class="{c}" style="position: absolute; inset: 0; {z}">{x}</div>'
    grow = L.an('width: $%', [(0, 0), (.4, 18), (1.6, 55), (a - .1, 100), (a, 0), (g, 0), (g + .5, 30), (8, 100), (8.8, 100), (8.801, 0), (9, 0)], 'width: 35%; ', 'ease-out')
    hosts = f'<span style="position: relative; display: grid"><span class="{show((0, a), (g, 9))}" style="grid-area: 1 / 1">antigravity.google.com</span><span class="{show((a, g))}" style="grid-area: 1 / 1">accounts.google.com</span></span>'
    body = (lay_(A, state(th, 'ios', 'opening', w)[2]) + lay_(G, google(th, 'ios')) + lay_(Z, state(th, 'ios', 'done', w)[2])
            + f'<span aria-hidden="true" class="{grow}" style="position: absolute; left: 0; top: -2px; height: 2px; background: {tone(th, "blue")}"></span>')
    return page_ios(th, 'opening', body, hosts, 0) + L.style()


# ---------------------------------------------------------------- spec
h2, rowf, shot = LM.h2, LM.rowf, LM.shot


def spec():
    fam = lambda b: normalize(b, 'v2-ios-')
    a = rowf(shot('1 · Opening', 'The ring of the mark turns. The line under the bar is the real progress.', page_ios('light', 'opening')), shot('Longer than 5 s', 'It says what to check.', page_ios('light', 'slow')),
             shot('2 · Google’s page', 'Edge to edge under the bar. The address is always the real one.', page_ios('light', 'page')), shot('3 · Signed in', 'The remote page loads behind this. Then the sheet closes by itself.', page_ios('light', 'done')),
             shot('Longer than 6 s', 'Continue takes what is there.', page_ios('light', 'wait')), shot('Not reachable', 'One sentence and one button.', page_ios('light', 'error')))
    b = rowf(shot('Scanner', 'Where the code is now, in the words the computer uses.', scan_ios('light')), shot('Scanner, dark', '', scan_ios('dark'), 'dark'), shot('Opening, dark', 'No white flash: the page is covered until Google’s is there.', page_ios('dark', 'opening'), 'dark'),
             shot('Android, scanner', '', scan_and(), 'dark', 'and', 540 / 915), shot('Android, opening', '', page_and('dark', 'opening'), 'dark', 'and', 540 / 915), shot('Android, Google’s page', '', page_and('dark', 'page'), 'dark', 'and', 540 / 915))
    gone = P.table(['Today', 'New'], [
        ('A web page in a box, in a sheet, 14 from its edge', 'One page. Google’s fills it from the bar to the bottom'), ('Step 1 of 3, 2 of 3, 3 of 3', 'Nothing. Opening and connecting aren’t your steps; signing in is the only one'), ('“Pair Antigravity Desktop”', 'The computer’s name, once it is known'),
        ('A blue line that always has its full length', 'The page’s own progress'), ('An empty white page, up to 15 s', 'The mark, its ring turning, and one sentence'), ('After signing in, the desktop’s web page flashes up', '“Signed in”, until it is connected'),
        ('“capturing Cloud Relay API key…”', 'Connecting to MacBook Pro'), ('Reset Cookies', 'Use another account'), ('A grabber that touches the buttons', 'No grabber. A swipe can’t throw away what you typed')], ['46%', '54%'])
    when = P.table(['', 'What is shown'], [
        ('Nothing of the page yet', 'Opening'), ('The page is on accounts.google.com, or on your company’s sign-in', 'The page'), ('The page is back on antigravity.google.com and the sign-in is there', 'Signed in'), ('It is on antigravity.google.com, has loaded, and there is no sign-in after 3 s', 'The page, so nobody is stuck'),
        ('It can’t load, or nothing came for 15 s', 'Not reachable')], ['64%', '36%'])
    path = P.table(['Where', 'Now it says'], [
        ('Connect to Remote Host', 'On your computer: Antigravity → Settings → Environments. Scan the code there.'), ('Scanner', 'Settings → Environments · Turn on Remote Control · Scan the code next to Device name'), ('Settings › Hosts, nothing paired', 'Antigravity → Settings → Environments'),
        ('Paste link instead', 'From “copy link” next to the code'), ('In Chinese too', 'The names on the computer stay in English: Settings, Environments, Remote Control, Device name.')], ['30%', '70%'])
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 48px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Pair and sign in</h1>
  <span style="font-size: 15px; color: {SEC}">One page, three moments. Google’s part is Google’s own page and isn’t drawn here. In motion: v2-ios-signin-motion.</span></div>
  {a}
  {b}
  {rowf(f'<div style="width: 788px">{h2("What changes")}{gone}</div>', f'<div style="width: 788px">{h2("Which one, by what the page is doing")}{when}<div style="height: 40px"></div>{h2("The code has moved", "Antigravity on the computer shows it under Settings, System, Environments, or in a conversation under ⋮, Remote Control.")}{path}</div>')}
</div>"""


if __name__ == '__main__':
    F = "Roboto, system-ui, -apple-system, sans-serif"
    for th in ('dark', 'light'):
        x = '' if th == 'dark' else '-light'
        page('v2-ios-qr-scan' + x, 'PocketIon v7 · Pair via QR Code', scan_ios(th), W, H, th)
        page('v2-ios-signin' + x, 'PocketIon v7 · Sign in · Google’s page', page_ios(th, 'page'), W, H, th)
        page('v2-ios-signin-opening' + x, 'PocketIon v7 · Sign in · Opening', page_ios(th, 'opening'), W, H, th)
        page('v2-ios-signin-slow' + x, 'PocketIon v7 · Sign in · Still opening', page_ios(th, 'slow'), W, H, th)
        page('v2-ios-signin-done' + x, 'PocketIon v7 · Sign in · Signed in', page_ios(th, 'done'), W, H, th)
        page('v2-ios-signin-error' + x, 'PocketIon v7 · Sign in · Not reachable', page_ios(th, 'error'), W, H, th)
    for th in ('light', 'dark'):
        x = '' if th == 'dark' else '-light'
        P.android(th)
        page('v2-and-qr-scan' + x, 'PocketIon v7 · Android · Pair via QR Code', scan_and(th), AW, AH, th, family=F, font_size=16)
        for name, title in (('page', 'Google’s page'), ('opening', 'Opening'), ('slow', 'Still opening'), ('done', 'Signed in'), ('error', 'Not reachable')):
            page('v2-and-signin' + ('' if name == 'page' else '-' + name) + x, f'PocketIon v7 · Android · Sign in · {title}', page_and(th, name), AW, AH, th, family=F, font_size=16)
    page('v2-ios-signin-motion', 'PocketIon v7 · Sign in (motion)', motion(), W, H, 'light')
    page('v2-ds-signin', 'PocketIon v7 · Pair and sign in', spec(), 1720, 2204, 'dark', bg='#0B0C0E')
    print('sign in ok')
