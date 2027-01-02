"""Approve, when a computer is away: the button stays, grey, and says why when it is tapped. With several computers it approves
what can be approved now and says how many that is; what has to wait stands grey under it. Sections of v2-ds-approve-all
(v2_screens_g); no page of its own. Synthetic text only (AGENTS.md)."""
from v2common import *
from v2spec import UE
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_to_online as TO
    import v2_pages as P

D = T['dark']
F, PT, CN = UE['words']['fixed'], UE['words']['patterns'], UE['words']['counts']
fx = lambda k, zh=False: F[k][1 if zh else 0]
pt = lambda k, what, zh=False: PT[k][1 if zh else 0].replace('{what}', what)
cn = lambda k, n, zh=False: CN[k][2 if zh else 0 if n == 1 else 1].replace('{n}', str(n))
later = lambda why, zh=False: pt('approveLater', why, zh)
MAC, STU = 'MacBook Pro', 'Mac Studio'
RATE = ('Add rate limiter to /transfers', 'Run a command', 'amber', 'terminal', '12m')
SHIP = ('Ship rate limiter', 'Merge PR #42 into main · risky', 'coral', 'terminal', '9m')
E2E = ('Checkout flow e2e', 'Click “Accept cookies”', 'amber', 'globe', '8m')
AUDIT = ('Nightly dependency audit', 'Edit go.mod', 'amber', 'doc', '31m')
LOGS = ('Rotate the audit logs', 'Run a command', 'amber', 'terminal', '40m')
VITE = ('Migrate to Vite 7', 'Answer a question', 'amber', 'chat', '3m')


# ---------------------------------------------------------------- rows
def row(th, plat, a, where=None, off=False, state='idle', pos='mid', sheet=False):
    """where: the computer's name, only when several are shown. off: it can't be reached, so the row is grey and says that first."""
    t = T[th]
    ttl, what, tn, g, ago = a
    sub_ = f'{pt("whatOffline", where)} · {what}' if off and where else f'{what} · {where or ago}'
    c = t['muted'] if off else tone(th, tn, True)
    end = {'idle': None, 'busy': arc(th, 16), 'ok': ic('check', 17, tone(th, 'emerald', True), 2.8)}[state]
    if plat == 'ios':
        r = HU.row_shell(th, badge(th, 'neutral' if off else tn, g), ttl, HU.sub(th, sub_, c)).replace('min-height: 56px', 'min-height: 60px')
        if off: r = r.replace(f'color: {tone(th, "neutral", True)}">', f'color: {t["muted"]}">', 1)
        return r.replace(HU.chev(th), end) if end else r
    lead = f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {rgba(t["ink"], .06) if off else rgba(tone(th, tn), .14)}; display: flex; align-items: center; justify-content: center; flex: none">{fi(g, 20, t["muted"] if off else tone(th, tn))}</span>'
    r = {'first': '20px 20px 4px 4px', 'mid': '4px', 'last': '4px 4px 20px 20px', 'only': '20px'}[pos]
    bg = P.ANDROID[th]['A_HIGH' if sheet and th == 'dark' else 'A_CARD']
    return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 0 16px; border-radius: {r}; background: {bg}; box-sizing: border-box">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column">'
            f'<span style="font-size: 16px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ttl}</span><span style="font-size: 14px; color: {c}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub_}</span></span>{end or ic("chev_r", 20, t["sec"], 2)}</div>')


def more(th, plat, n, off=0):
    """What is folded. Its dot is amber while one of them can be answered now."""
    t = T[th]
    d = dot(tone(th, 'amber') if off < n else t['muted'], 8)
    x = cn('moreOffline', n) if off == n else cn('moreWaiting', n) + (f'<span style="font-weight: 400; color: {t["muted"]}"> · {cn("waitingOffline", off)}</span>' if off else '')
    if plat == 'ios':
        return f'<a href="#" style="display: flex; align-items: center; gap: 12px; min-height: 48px; padding: 0 14px 0 16px; text-decoration: none">{HU.slot(d)}<span style="flex: 1; font-size: 15px; font-weight: 600">{x}</span>{HU.chev(th)}</a>'
    return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 56px; padding: 0 16px; border-radius: 4px 4px 20px 20px; background: {P.ANDROID[th]["A_CARD"]}; box-sizing: border-box"><span style="width: 40px; display: flex; justify-content: center; flex: none">{d}</span>'
            f'<span style="flex: 1; font-size: 16px; font-weight: 500">{x}</span>{ic("chev_r", 20, t["sec"], 2)}</div>')


def rows(th, plat, xs, last='', sheet=False):
    """xs: (ask, where, off, state)."""
    n = len(xs) + bool(last)
    pos = lambda i: 'only' if n == 1 else 'first' if not i else 'last' if i == n - 1 else 'mid'
    rs = [row(th, plat, *x, pos=pos(i), sheet=sheet) for i, x in enumerate(xs)] + ([last] if last else [])
    if plat == 'ios': return f'<div style="border-radius: 22px; {lg_card(th) if sheet else f"""background: {T[th]["card"]}; border: 1px solid {T[th]["hair"]}"""}; overflow: hidden; flex: none">{HU.div(th).join(rs)}</div>'
    return f'<div style="display: flex; flex-direction: column; gap: 4px">{"".join(rs)}</div>'


def head(th, plat, n, btn, quiet=False):
    """quiet: none of them can be answered now, so the number isn't amber."""
    h = list_head(th, f'Needs you · {n}', btn, plat)
    return h.replace(f'color: {tone(th, "amber", True)}; font-variant', f'color: {T[th]["muted"]}; font-variant', 1) if quiet else h


act = lambda th, plat, n, of, state='idle', **k: list_action(th, 'approve', n, of, state, plat=plat, **k)


# ---------------------------------------------------------------- the page
def capsule(th, plat, name=MAC, tn='emerald', word=''):
    t = T[th]
    w = f'<span style="font-weight: 400; color: {t["sec"]}"> · {word}</span>' if word else ''
    if plat == 'ios':
        return gpill(th, dot(tone(th, tn), 8) + f'<span>{name}{w}</span>' + ic('chev_d', 14, t['sec'], 2.4), 'Computer', h=44, pad='0 16px', fs=15, extra='gap: 8px;')
    return (f'<span style="height: 32px; padding: 0 8px; border-radius: 8px; border: 1px solid {rgba(t["ink"], .14)}; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; white-space: nowrap">{dot(tone(th, tn), 8)}<span>{name}{w}</span>{ic("chev_d", 16, t["sec"], 2.2)}</span>')


def toast(th, plat, text, action='', bottom=None):
    """Two lines at most, above the composer; in a sheet above its button."""
    t = T[th]
    if plat == 'ios':
        b = bottom or 134
        a = f'<button style="height: 44px; margin: -12px -6px -12px 0; padding: 0 6px; font-size: 15px; font-weight: 600; color: {t["ink"]}; flex: none">{action}</button>' if action else ''
        return (f'<div role="status" style="position: absolute; left: 16px; right: 16px; bottom: {b}px; z-index: 6; display: flex; justify-content: center"><span style="display: flex; align-items: center; gap: 12px; padding: 12px 16px; border-radius: 22px; box-sizing: border-box; {glass(th, True)}">'
                f'<span style="font-size: 15px; line-height: 20px; font-weight: 500; text-wrap: balance; text-align: {"left" if action else "center"}">{text}</span>{a}</span></div>')
    bg, fg, ac = ('#E3E4E8', '#1B1C1E', '#255CE6') if th == 'dark' else ('#2E3033', '#F4F5F6', '#8EB4FF')
    a = f'<button style="height: 40px; padding: 0 8px; font-size: 14px; font-weight: 500; color: {ac}; flex: none">{action}</button>' if action else ''
    return (f'<div role="status" style="position: absolute; left: 16px; right: 16px; bottom: {bottom or 144}px; z-index: 6; min-height: 48px; padding: 10px 16px; border-radius: 12px; box-sizing: border-box; display: flex; align-items: center; gap: 12px; background: {bg}; color: {fg}; font-size: 14px; line-height: 20px"><span style="flex: 1">{text}</span>{a}</div>')


def home(th, plat, cap, body, over=''):
    t, ios = T[th], plat == 'ios'
    top, gap_ = (146, 8) if ios else (146, 4)
    col = f'<div style="position: absolute; left: 16px; right: 16px; top: {top}px; display: flex; flex-direction: column; gap: {gap_}px">{body}</div>'
    if ios:
        pills = (gpill(th, ic('folder', 15, t['sec']) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=32, pad='0 10px', fs=13) + gpill(th, ic('branch', 15, t['sec']) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=32, pad='0 10px', fs=13))
        return margins(mist(th) + f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">{home_btn(th)}{cap}{gbtn(th, ic("search", 20), "Search conversations")}</div>'
                       + hello(th) + col + f'<div style="position: absolute; left: 12px; right: 12px; bottom: 90px; display: flex; gap: 8px">{pills}</div>'
                       f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; {glass(th)}"><span style="width: 42px; display: flex; justify-content: center">{ic("plus", 22, sw=2)}</span>'
                       f'<span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Ask anything, @ files, / actions</span><span style="width: 42px; display: flex; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>') + over
    chip = lambda g, x: f'<span style="height: 32px; padding: 0 8px; border-radius: 8px; border: 1px solid {rgba(t["ink"], .14)}; display: inline-flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500">{ic(g, 18, t["sec"])}{x}{ic("chev_d", 16, t["sec"], 2.2)}</span>'
    b = lambda g: f'<span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{ic(g, 24 if g == "menu" else 22, sw=2)}</span>'
    return (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">{b("menu")}{cap}{b("search")}</div>' + hello(th, 'and') + col
            + f'<div style="position: absolute; left: 16px; right: 16px; bottom: 96px; display: flex; gap: 8px">{chip("folder", "ledger-svc")}{chip("branch", "main")}</div>'
            f'<div style="position: absolute; left: 16px; right: 16px; bottom: 24px; height: 56px; border-radius: 28px; background: {P.ANDROID[th]["A_HIGH"]}; display: flex; align-items: center; padding: 0 4px; box-sizing: border-box"><span style="width: 48px; display: flex; justify-content: center">{ic("plus", 22, sw=2)}</span>'
            f'<span style="flex: 1; font-size: 16px; color: {t["muted"]}">Ask anything, @ files, / actions</span><span style="width: 48px; display: flex; justify-content: center">{ic("mic", 22, t["ink"])}</span></div>') + over


def sheet(th, plat, base, n, inner, btn, why='', quiet=False):
    """The whole list. Here there is room for the reason, so it stands over the button and nothing has to be tapped for it."""
    t = T[th]
    cap = f'<p style="margin: 0; text-align: center; font-size: {13 if plat == "ios" else 14}px; line-height: {18 if plat == "ios" else 20}px; color: {t["sec"]}">{why}</p>' if why else ''
    low = f'<div style="display: flex; flex-direction: column; gap: 12px">{cap}{btn}</div>'
    top_ = sheet_top(th, plat, f'Needs you · {n}')
    scrim_ = f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 4"></div>'
    if plat == 'ios':
        return base + scrim_ + (f'<section aria-label="Needs you" style="position: absolute; left: 8px; right: 8px; bottom: 8px; z-index: 5; border-radius: 44px; {lg_sheet(th)}; padding: 6px 16px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px">'
                                f'<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t["muted"]}; opacity: .5"></span>{top_}{inner}{low}</section>')
    return base + scrim_ + (f'<section aria-label="Needs you" style="position: absolute; left: 0; right: 0; bottom: 0; z-index: 5; border-radius: 28px 28px 0 0; background: {P.ANDROID[th]["A_LOW" if th == "dark" else "A_HIGH"]}; padding: 8px 16px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 16px">'
                            f'<span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: {t["muted"]}; opacity: .6; margin: 8px 0 2px"></span>{top_}{inner}{low}</section>')


# ---------------------------------------------------------------- the cases
def away(th, plat, what='home'):
    """One computer, and it is offline."""
    cap = capsule(th, plat, MAC, 'coral', fx('offline'))
    xs = [(RATE, None, True), (SHIP, None, True)]
    h = home(th, plat, cap, head(th, plat, 2, act(th, plat, 2, 2, 'off'), True) + rows(th, plat, xs), toast(th, plat, later(pt('isOffline', MAC)).replace('. ', '.<br>', 1 if plat == 'ios' else 0)) if what == 'tap' else '')
    if what != 'sheet': return h
    xs += [(E2E, None, True), (VITE, None, True)]
    return sheet(th, plat, h, 4, rows(th, plat, xs, sheet=True), act(th, plat, 3, 4, 'off', wide=True), pt('isOffline', MAC))


def mixed(th, plat, what='home'):
    """All computers: two asks and a question on one that is there, one ask on one that isn't."""
    cap = capsule(th, plat, fx('allComputers'), 'emerald')
    q, late = (VITE, MAC, False), (AUDIT, STU, True)
    if what == 'after':
        return home(th, plat, cap, head(th, plat, 2, act(th, plat, 1, 2, 'off')) + rows(th, plat, [q, late]))
    st = ('ok', 'busy') if what == 'busy' else ('idle', 'idle')
    btn = act(th, plat, 1, 2, 'busy') if what == 'busy' else act(th, plat, 2, 4 if what != 'folded' else 6)
    first = [(RATE, MAC, False, st[0]), (SHIP, MAC, False, st[1])]
    if what == 'folded':
        return home(th, plat, cap, head(th, plat, 6, btn) + rows(th, plat, first + [q], more(th, plat, 3, 3 if th == 'dark' else 2)))
    h = home(th, plat, cap, head(th, plat, 4, btn) + rows(th, plat, first + [q, late]))
    if what != 'sheet': return h
    return sheet(th, plat, h, 4, rows(th, plat, first + [q, late], sheet=True), act(th, plat, 2, 4, wide=True), f'{pt("isOffline", STU)} · {cn("moreLater", 1)}')


# ---------------------------------------------------------------- the sections
def phone(title, see, body, th, plat, w=300):
    pw, ph, fam, fs = (390, 844, 'Inter, system-ui, sans-serif', 15) if plat == 'ios' else (412, 915, 'Roboto, Inter, system-ui, sans-serif', 16)
    s = w / pw
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px"><div style="min-height: 56px"><div style="font-size: 13px; line-height: 18px; font-weight: 700">{title}</div><div style="font-size: 12px; line-height: 17px; color: {D["sec"]}">{see}</div></div>'
            f'<div style="width: {w}px; height: {round(ph * s)}px; border-radius: {34 if plat == "ios" else 24}px; overflow: hidden; position: relative; background: {T[th]["canvas"]}; border: 1px solid {D["hair2"]}; box-sizing: border-box"><div style="position: absolute; left: 0; top: 0; width: {pw}px; height: {ph}px; transform: scale({s:.4f}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {T[th]["ink"]}">{body}</div></div></div>')


h2 = lambda a, b='': f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">{a}</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">{b}</p></div>'
line = lambda *a: f'<div style="display: flex; justify-content: space-between">{"".join(a)}</div>'


def table(heads, ws, rs):
    th_ = lambda s_, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s_}</th>'
    td_ = lambda s_, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: middle; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + D["body"]}">{s_}</td>'
    return '<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(heads, ws)) + '</tr>' + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(x)) + '</tr>' for x in rs) + '</table>'


def reasons():
    sw = lambda th, x: f'<span style="display: inline-flex; align-items: center; justify-content: center; width: 132px; height: 48px; box-sizing: border-box; border-radius: 12px; background: {T[th]["canvas"]}; border: 1px solid {D["hair2"]}; color: {T[th]["ink"]}">{x}</span>'
    zh_ = lambda x: f'<span lang="zh-Hans">{x}</span>'
    out = []
    for name, n, of, en, cn_, a in (
            ('One computer, offline', 2, 2, pt('isOffline', MAC), pt('isOffline', MAC, True), ''),
            ('The same, one ask', 1, 1, pt('isOffline', MAC), pt('isOffline', MAC, True), ''),
            ('One ask and a question', 1, 2, pt('isOffline', MAC), pt('isOffline', MAC, True), ''),
            ('All computers, all of them offline', 3, 3, cn('computersOffline', 2), cn('computersOffline', 2, True), ''),
            ('The phone has no internet', 2, 2, fx('noInternet'), fx('noInternet', True), ''),
            ('The sign-in has ended', 2, 2, fx('signInNeeded'), fx('signInNeeded', True), 'signInToGoogle')):
        out.append((name, f'<span style="display: flex; gap: 8px">{sw("light", act("light", "ios", n, of, "off"))}{sw("dark", act("dark", "ios", n, of, "off"))}{zh_(sw("light", act("light", "ios", n, of, "off", zh=True)))}</span>',
                    later(en) + '<br>' + zh_(later(cn_, True)), f'{fx(a)}<br>{zh_(fx(a, True))}' if a else '—'))
    return table(('', 'The button', 'What a tap says', 'Its action'), ('19%', '31%', '36%', '14%'), out)


def sections():
    i, a = 'ios', 'and'
    one = line(phone('Home', 'The button stays, grey. The rows are grey too, and the computer’s capsule says why.', away('light', i), 'light', i), phone('You tap it', 'It says why, once. At the same time it asks the computer again.', away('light', i, 'tap'), 'light', i),
               phone('In the sheet', 'There is room, so the reason is there without a tap.', away('light', i, 'sheet'), 'light', i), phone('Dark', '', away('dark', i), 'dark', i), phone('Dark, the sheet', '', away('dark', i, 'sheet'), 'dark', i))
    one_a = line(phone('Android', '', away('dark', a), 'dark', a), phone('You tap it', '', away('dark', a, 'tap'), 'dark', a), phone('In the sheet', 'Now under the list, as on iPhone.', away('dark', a, 'sheet'), 'dark', a), phone('Light', '', away('light', a), 'light', a), phone('Light, the sheet', '', away('light', a, 'sheet'), 'light', a))
    two = line(phone('Before', 'Two can go now. The question needs you; the grey one says what it waits for and comes last.', mixed('light', i), 'light', i), phone('You tap Approve 2', 'Only those two are asked.', mixed('light', i, 'busy'), 'light', i),
               phone('After', 'They are gone. What is left says why it is, and the button is grey.', mixed('light', i, 'after'), 'light', i), phone('In the sheet', 'How many come later, over the button.', mixed('light', i, 'sheet'), 'light', i), phone('Dark, more of them', 'What is folded says it too. All three are offline, so the dot is grey.', mixed('dark', i, 'folded'), 'dark', i))
    two_a = line(phone('Android', '', mixed('dark', a), 'dark', a), phone('You tap Approve 2', '', mixed('dark', a, 'busy'), 'dark', a), phone('After', '', mixed('dark', a, 'after'), 'dark', a), phone('In the sheet', '', mixed('dark', a, 'sheet'), 'dark', a), phone('Light, more of them', 'One of the three is a question you can answer, so the dot is amber.', mixed('light', a, 'folded'), 'light', a))
    Y, N_ = 'solid', 'grey'
    dec = table(('Can go now', 'Later (offline)', 'Other rows: a question, Check status', 'Button', 'English', 'Chinese', 'A tap'), ('12%', '13%', '20%', '10%', '12%', '12%', '21%'), [
        ('all, 2 or more', '—', '—', Y, 'Approve all', '全部批准', 'Approves all'), ('1, the only row', '—', '—', Y, 'Approve', '批准', 'Approves it'),
        ('n', 'any', 'any, and the list has more than n rows', Y, 'Approve n, also Approve 1', '批准 n 项', 'Approves those n. Nothing is sent to a computer that isn’t there'),
        ('—', 'all, 2 or more', '—', N_, 'Approve all', '全部批准', 'Says why'), ('—', '1, the only row', '—', N_, 'Approve', '批准', 'Says why'),
        ('—', 'n', 'any', N_, 'Approve n', '批准 n 项', 'Says why'), ('—', '—', 'only those, online or not', 'none', '—', '—', '—'),
        ('The phone has no internet', 'every ask', 'any', N_, 'as above', '同上', 'No internet connection'), ('The sign-in has ended', 'the asks that go through Google', 'any', 'grey, or solid for the others', 'as above', '同上', 'Sign in needed, with Sign in to Google')])
    rules = [('The label', 'The words it will have when the computer is back. So nothing changes its width when it comes.'),
             ('Grey', 'Fill off with a hairline, text and check muted: 4.5 : 1. Never the solid one with less opacity. Same size, same place, same room to touch.'),
             ('A tap on it', 'A toast, 6 s, the two sentences on two lines if one is too short. Again only after 30 s, or at once when the reason is another one; until then it only answers the finger. In the sheet the reason stands over the button, no toast.'),
             ('It also tries', 'The same tap asks the computer once more, in silence. If it answers, the button is solid again. It never approves by itself: you tap again.'),
             ('The reason', 'The first that is true: no internet, the sign-in, the computer. One is called by its name, several are counted.'),
             ('A grey row', 'Icon and second line muted, the title stays in ink: you can still open it and read. With several computers the second line says first which one is offline, then what it asks. “Risky” stays as a word.'),
             ('Order', 'What you can answer now, then what is offline, each as today. So the folded ones are the offline ones first. Rows don’t change places under a finger.'),
             ('The number', 'Amber while one of them can be answered now, else grey.'),
             ('After a tap', 'No toast: the rows that went are gone, the others say why they are still there.'),
             ('It goes away meanwhile', 'A computer that is lost while asks are on their way: those rows stay, grey, without Retry. When it is back they are checked first (Approval unconfirmed), then they count again.'),
             ('Never for questions', 'Only questions, or only asks that are being checked: no button, online or not. It could never do anything for them.'),
             ('Read aloud', '“Approve all, MacBook Pro is offline, button.” A double tap says the whole sentence every time, without the 30 s. After Approve 2: “2 approved. 2 still wait.” A grey row: “Nightly dependency audit, Mac Studio offline, edit go.mod”.'),
             ('Large text, Reduce Motion', 'The button goes under the title, the toast has three lines. Solid and grey cross-fade in 200 ms.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 10px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5"><span style="width: 170px; flex: none; font-weight: 600">{x}</span><span style="color: {D["body"]}">{b}</span></div>' for x, b in rules)
    return (h2('None of them can go now', 'The computer is offline. The button doesn’t disappear.') + one + one_a + h2('Some of them can', 'All computers, and one of them is offline.') + two + two_a
            + h2('Why it is grey', 'Light, dark, Chinese. The words of a tap.') + reasons() + h2('Which button when') + dec + h2('Rules') + f'<div>{lst}</div>')
