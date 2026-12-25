"""Composer: give the screen back.

With the keyboard up, today's Home leaves the @ list one row: the composer reserves two empty lines (lineLimit 2...6),
the project/branch chips sit above it, and the list spends its height on a title, a close button, filter pills and a
raw "HTTP 503" banner, under a 340pt cap.

After: the composer is one line + its toolbar and grows only with text; the list sits on the composer
and takes all the room up to the top bar; a hint line instead of a title; the kind of each row on its right; the
chips step aside while a list is open; a host problem is one quiet line with Retry.
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A

W, H, AW, AH = 390, 844, 412, 915
KB = 317                       # iOS keyboard with the candidate bar (measured on device, 393-pt wide phone)
TOPBAR = 112                   # top of content under the nav (56 + 44 + 12)


# ---------------------------------------------------------------- keyboard + chrome
def keyboard(th, h=KB):
    dark = th == 'dark'
    bg = '#1C1C1E' if dark else '#D2D5DB'
    key = '#4B4B4F' if dark else '#FFFFFF'
    fn = '#2F2F33' if dark else '#AEB3BC'
    sh = '0 1px 0 rgba(0,0,0,0.35)' if dark else '0 1px 0 rgba(0,0,0,0.28)'
    cands = ''.join(f'<span style="font-size: 17px; color: {"#F2F2F7" if dark else "#111"}">{c}</span>' for c in ('@', '我', '你', '嗯', '好', '这', '有', '不', '是'))
    def row(n, inset=0, wide=False):
        keys = ''.join(f'<span style="flex: 1; height: 42px; border-radius: 6px; background: {key}; box-shadow: {sh}"></span>' for _ in range(n))
        side = f'<span style="width: 44px; height: 42px; border-radius: 6px; background: {fn}; box-shadow: {sh}; flex: none"></span>' if wide else ''
        return f'<div style="display: flex; gap: 6px; padding: 0 {3 + inset}px">{side}{keys}{side}</div>'
    bottom = (f'<div style="display: flex; gap: 6px; padding: 0 3px"><span style="width: 92px; height: 42px; border-radius: 6px; background: {fn}; box-shadow: {sh}"></span>'
              f'<span style="flex: 1; height: 42px; border-radius: 6px; background: {key}; box-shadow: {sh}"></span><span style="width: 92px; height: 42px; border-radius: 6px; background: {fn}; box-shadow: {sh}"></span></div>')
    return (f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: {h}px; background: {bg}; border-radius: 26px 26px 0 0; z-index: 7; '
            f'display: flex; flex-direction: column; gap: 11px; padding-top: 10px; box-sizing: border-box">'
            f'<div style="display: flex; justify-content: space-around; height: 30px; align-items: center">{cands}</div>'
            f'{row(10)}{row(9, 16)}{row(7, 0, True)}{bottom}</div>')


def home_top(th):
    t = T[th]
    return (mist(th, 130) + f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 3">'
            f'{gbtn(th, ic("sidebar", 21), "Open sidebar")}{gpill(th, dot(tone(th, "emerald"), 8) + "All hosts" + ic("chev_d", 14, t["sec"], 2.4), "Host", h=44, pad="0 16px", fs=15, extra="gap: 8px;")}'
            f'{gbtn(th, ic("search", 20), "Search")}</div>')


def chips(th):
    t = T[th]
    f_ = gpill(th, ic('folder', 16, t['sec'], 2) + 'ledger-svc' + ic('chev_d', 13, t['sec'], 2.4), 'Project', h=34, fs=14, pad='0 12px')
    b_ = gpill(th, ic('branch', 15, t['sec'], 2) + 'main' + ic('chev_d', 13, t['sec'], 2.4), 'Branch', h=34, fs=14, pad='0 12px')
    return f'<div style="display: flex; gap: 8px">{f_}{b_}</div>'


def caret(th):
    return f'<span style="display: inline-block; width: 2px; height: 19px; background: {tone(th, "blue", True)}; vertical-align: -3px; margin-left: 1px"></span>'


def composer(th, text_html, bottom, placeholder=''):
    """One line + toolbar = 92pt. Grows only when the text wraps (up to 6 lines, then scrolls)."""
    return f'<div style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; z-index: 4">{composer_idle(th, text=text_html, placeholder=placeholder)}</div>'


# ---------------------------------------------------------------- the list (after)
def kind(th, s):
    return f'<span style="font-size: 13px; color: {T[th]["muted"]}; flex: none">{s}</span>'


def tile(th, inner):
    return f'<span style="width: 30px; height: 30px; border-radius: 9px; background: {T[th]["well"]}; display: flex; align-items: center; justify-content: center; flex: none">{inner}</span>'


def lrow(th, icon, title, sub, k, sel=False, mono=False):
    t = T[th]
    bg = f'background: {rgba(t["ink"], 0.07)};' if sel else ''
    ts = f'{MONO}; font-size: 14.5px;' if mono else 'font-size: 16px;'
    return (f'<div role="option" aria-selected="{str(sel).lower()}" style="display: flex; align-items: center; gap: 12px; min-height: 50px; padding: 0 12px; border-radius: 16px; {bg}">'
            f'{tile(th, icon)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25">'
            f'<span style="{ts} font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>'
            f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{kind(th, k)}</div>')


def mention_rows(th, offline=False):
    t = T[th]
    conv = fi('chat', 16, t['sec'])
    rows = []
    if not offline:
        rows += [lrow(th, lang('go', 18, th), 'ratelimit.go', 'internal/middleware', 'File', sel=True, mono=True),
                 lrow(th, lang('go', 18, th), 'bucket_test.go', 'internal/ratelimit', 'File', mono=True)]
    rows += [lrow(th, conv, 'Add rate limiter', 'ledger-svc · 2h ago', 'Conversation', sel=offline),
             lrow(th, conv, 'Fix flaky test', 'ledger-svc · yesterday', 'Conversation')]
    if not offline:
        rows += [lrow(th, fi('doc', 16, t['sec']), 'go-style.md', 'Workspace rule', 'Rule')]
    rows += [lrow(th, fi('puzzle', 16, tone(th, 'cyan')), 'GitHub', 'Issues, pull requests', 'Plugin'),
             lrow(th, fi('globe', 16, tone(th, 'blue')), 'Browser', 'Read a web page', 'Plugin')]
    return rows


def hint(th, text, spinning=False):
    t = T[th]
    sp = arc(th, 13, 1.8, t['sec']) if spinning else ''
    return f'<div style="display: flex; align-items: center; justify-content: space-between; padding: 8px 14px 6px; font-size: 14px; color: {t["muted"]}">{text}{sp}</div>'


def offline_line(th):
    t = T[th]
    return (f'<div role="status" style="display: flex; align-items: center; gap: 8px; margin: 0 6px 4px; padding: 8px 10px; border-radius: 12px; background: {rgba(tone(th, "amber"), 0.10)}; font-size: 13.5px">'
            f'{dot(tone(th, "amber"), 7)}<span style="flex: 1; color: {t["body"]}">MacBook Pro is offline · files and rules aren’t searchable</span>'
            f'<button style="font-size: 13.5px; font-weight: 600; color: {t["ink"]}">Retry</button></div>')


def popup(th, inner, top, bottom):
    """Anchored to the composer; as tall as its rows, at most up to the top bar; rows scroll inside (top-aligned)."""
    return (f'<div role="listbox" aria-label="Mention" style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; max-height: {H - top - bottom}px; z-index: 5; border-radius: 26px; '
            f'padding: 6px 6px 8px; box-sizing: border-box; display: flex; flex-direction: column; overflow: hidden; {glass(th, True)}">'
            f'<div style="display: flex; flex-direction: column; gap: 2px">{inner}</div></div>')


# composer bottom = keyboard + 8; composer is 92 tall; list sits 8 above it and stops 8 under the top bar
C_BOTTOM = KB + 8
P_BOTTOM = C_BOTTOM + 92 + 8


def after_mention(th, offline=False):
    t = T[th]
    inner = hint(th, 'Search files, conversations, rules, plugins') + (offline_line(th) if offline else '') + ''.join(mention_rows(th, offline))
    text = f'<span style="color: {tone(th, "blue", True)}">@</span>{caret(th)}'
    return home_top(th) + popup(th, inner, TOPBAR, P_BOTTOM) + composer(th, text, C_BOTTOM) + keyboard(th)


def after_idle(th):
    """Keyboard up, nothing typed yet: chips stay above the composer (they choose where it runs)."""
    t = T[th]
    hero = (f'<div style="position: absolute; left: 28px; right: 28px; top: 150px; display: flex; flex-direction: column; align-items: center; gap: 10px; text-align: center">'
            f'{app_icon(th, 44)}<span style="font-size: 22px; font-weight: 700; letter-spacing: -0.01em">What should we build?</span></div>')
    ch = f'<div style="position: absolute; left: 16px; bottom: {C_BOTTOM + 92 + 8}px; z-index: 4">{chips(th)}</div>'
    return home_top(th) + hero + ch + composer(th, None, C_BOTTOM, f'{caret(th)}Ask anything, @ files, / actions') + keyboard(th)


def after_slash(th):
    """In a conversation: / list on the composer, filling the room; command in mono, one line of what it does."""
    t = T[th]
    def srow(cmd, desc, k, sel=False, tn='blue', g='slash'):
        bg = f'background: {rgba(t["ink"], 0.07)};' if sel else ''
        return (f'<div role="option" style="display: flex; align-items: center; gap: 12px; min-height: 50px; padding: 0 12px; border-radius: 16px; {bg}">{badge(th, tn, g)}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25"><span style="{MONO}; font-size: 14.5px; font-weight: 500">{cmd}</span>'
                f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{desc}</span></span>{kind(th, k)}</div>')
    rows = [srow('/plan', 'Plan first, then wait for approval', 'Command', True),
            srow('/review', 'Review the current diff', 'Command', tn='emerald', g='pr'),
            srow('/btw', 'Side question, doesn’t interrupt the run', 'Command', tn='violet', g='chat'),
            srow('/compact', 'Summarize and free up context', 'Command', tn='neutral', g='doc'),
            srow('/go-testing', 'Table-driven tests with -race', 'Skill', tn='cyan', g='sparkle'),
            srow('/feedback', 'Report a bug or idea on GitHub', 'PocketIon', tn='neutral', g='feedback')]
    inner = hint(th, 'Commands and skills') + ''.join(rows)
    text = f'<span style="color: {tone(th, "blue", True)}">/</span>{caret(th)}'
    return mist(th, 150) + I.nav_chat(th) + popup(th, inner, TOPBAR, P_BOTTOM) + composer(th, text, C_BOTTOM) + keyboard(th)


# ---------------------------------------------------------------- before (today, reconstructed with synthetic data)
def before(th='light'):
    t = T[th]
    pills = ''.join(f'<span style="height: 32px; padding: 0 14px; border-radius: 16px; display: flex; align-items: center; font-size: 14px; font-weight: 600; '
                    f'{"background: " + t["cta_bg"] + "; color: " + t["cta_fg"] + ";" if i == 0 else "background: " + t["well"] + ";"}">{p}</span>' for i, p in enumerate(('All', 'Rules', 'Conversations', 'Plugins')))
    err = (f'<div style="display: flex; align-items: center; gap: 8px; margin: 0 10px; padding: 8px 10px; border-radius: 14px; background: {rgba(tone(th, "amber"), 0.14)}; font-size: 13px">'
           f'{fi("info", 14, tone(th, "amber", True))}<span style="flex: 1">HTTP 503: Selected Antigravity Desktop host is offline</span>'
           f'<span style="padding: 4px 10px; border-radius: 12px; background: {rgba(tone(th, "blue"), 0.14)}; color: {tone(th, "blue", True)}; font-weight: 600">Retry</span></div>')
    card = (f'<div style="position: absolute; left: 14px; right: 14px; top: 139px; height: 218px; z-index: 5; border-radius: 26px; background: {t["card"]}; box-shadow: 0 10px 30px rgba(12,13,16,0.12); overflow: hidden; '
            f'display: flex; flex-direction: column; gap: 8px; padding-top: 12px">'
            f'<div style="display: flex; justify-content: space-between; padding: 0 16px; font-size: 13px; font-weight: 600; color: {t["sec"]}"><span>Mention context</span>{ic("close", 14, t["sec"], 2.2)}</div>'
            f'<div style="display: flex; gap: 8px; padding: 0 12px">{pills}</div>{err}'
            f'<span style="padding: 2px 16px 0; font-size: 12.5px; font-weight: 600; color: {t["sec"]}">Conversations</span>'
            f'{lrow(th, fi("chat", 16, tone(th, "blue")), "Add rate limiter", "Conversation · ledger-svc", "")}</div>')
    ch = f'<div style="position: absolute; left: 14px; top: 370px; z-index: 4">{chips(th)}</div>'
    comp = (f'<div style="position: absolute; left: 14px; right: 14px; top: 410px; height: 115px; z-index: 4; border-radius: 28px; box-sizing: border-box; padding: 14px 10px 10px; '
            f'display: flex; flex-direction: column; justify-content: space-between; {glass(th)}">'
            f'<span style="padding: 0 8px; font-size: 16px">/review <span style="color: {tone(th, "blue", True)}">@</span>{caret(th)}</span>'
            f'<div style="display: flex; align-items: center; gap: 8px">{ic("plus", 22, sw=2)}{model_chip(th, h=36)}<span style="flex: 1"></span>'
            f'<span style="width: 38px; height: 38px; border-radius: 19px; display: flex; align-items: center; justify-content: center; {glass_prominent(th)}">{ic("up", 18, sw=2.4)}</span></div></div>')
    return home_top(th) + card + ch + comp + keyboard(th)


# ---------------------------------------------------------------- Android
AKB = 300


def a_keyboard():
    return (f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: {AKB}px; background: #1E1F22; z-index: 7; display: flex; flex-direction: column; gap: 10px; padding: 12px 6px; box-sizing: border-box">'
            + ''.join(f'<div style="display: flex; gap: 6px; padding: 0 {p}px">' + ''.join('<span style="flex: 1; height: 46px; border-radius: 8px; background: #3A3B3F"></span>' for _ in range(n)) + '</div>'
                      for n, p in ((10, 0), (9, 16), (9, 0), (5, 0))) + '</div>')


def and_mention():
    t = T['dark']
    def row(icon, title, sub, k, sel=False, mono=False):
        ts = f'{MONO}; font-size: 15px;' if mono else 'font-size: 16px;'
        return (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 56px; padding: 0 16px; {"background: rgba(255,255,255,0.08);" if sel else ""}">{icon}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="{ts}">{title}</span><span style="font-size: 13px; color: {t["sec"]}">{sub}</span></span>'
                f'<span style="font-size: 13px; color: {t["muted"]}">{k}</span></div>')
    rows = (row(lang('go', 20, 'dark'), 'ratelimit.go', 'internal/middleware', 'File', True, True) + row(lang('go', 20, 'dark'), 'bucket_test.go', 'internal/ratelimit', 'File', mono=True)
            + row(fi('chat', 20, t['sec']), 'Add rate limiter', 'ledger-svc · 2h ago', 'Conversation') + row(fi('doc', 20, t['sec']), 'go-style.md', 'Workspace rule', 'Rule')
            + row(fi('puzzle', 20, tone('dark', 'cyan')), 'GitHub', 'Issues, pull requests', 'Plugin'))
    hdr = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("menu", 24, sw=2), "Menu")}'
           f'<span style="flex: 1; font-size: 22px">All hosts</span>{A.icon_btn(ic("search", 22), "Search")}</div>')
    comp_b = AKB + 8
    pop = (f'<div role="listbox" style="position: absolute; left: 12px; right: 12px; bottom: {comp_b + 104 + 8}px; max-height: {AH - 112 - comp_b - 104 - 8}px; z-index: 5; border-radius: 16px; background: #2B2C2F; '
           f'box-shadow: 0 6px 24px rgba(0,0,0,0.5); display: flex; flex-direction: column; overflow: hidden; padding: 8px 0">'
           f'<div style="padding: 4px 16px 8px; font-size: 14px; color: {t["muted"]}">Search files, conversations, rules, plugins</div>{rows}</div>')
    bar = A.input_bar_idle(text=f'<span style="color: #8EB4FF">@</span>').replace('bottom: 24px', f'bottom: {comp_b}px')
    return hdr + pop + bar + a_keyboard()


AND = dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
page('v2-ios-composer-mention-light', 'PocketIon v4 · @ list fills the room above a one-line composer (light)', after_mention('light'), W, H, 'light')
page('v2-ios-composer-mention', 'PocketIon v4 · @ list fills the room above a one-line composer', after_mention('dark'), W, H, 'dark')
page('v2-ios-composer-offline-light', 'PocketIon v4 · @ list when the host is offline (light)', after_mention('light', True), W, H, 'light')
page('v2-ios-composer-slash', 'PocketIon v4 · / list in a conversation', after_slash('dark'), W, H, 'dark')
page('v2-ios-composer-idle-light', 'PocketIon v4 · Keyboard up, nothing typed (light)', after_idle('light'), W, H, 'light')
page('v2-and-composer-mention', 'PocketIon v4 · Android · @ list above a one-line composer', and_mention(), AW, AH, 'dark', **AND)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(n, title, see, body, th='dark', S=0.5, w0=W, h0=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15, bad=False):
    t = T[th]
    w, h = round(w0 * S), round(h0 * S)
    col = tone('dark', 'coral', True) if bad else D['ink']
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 80px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 26px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


GAP = '<div style="width: 22px; flex: none"></div>'
row1 = (mini('Before', 'Today', 'Two empty lines in the composer, chips above it, a title, a close button, filter pills and “HTTP 503” in the list: one result fits.', before('light'), 'light', bad=True)
        + GAP + mini('1', '@ · after', 'One-line composer. The list sits on it and fills the room: five results, the first highlighted.', after_mention('light'), 'light')
        + GAP + mini('1', 'Dark', '', after_mention('dark'))
        + GAP + mini('2', 'Host offline', 'One quiet line with Retry; what doesn’t need the host still shows.', after_mention('light', True), 'light')
        + GAP + mini('3', '/ in a conversation', 'Command in mono, one line of what it does, kind on the right.', after_slash('dark'))
        + GAP + mini('4', 'Nothing typed yet', 'Chips stay (they choose where it runs) and step aside only while a list is open.', after_idle('light'), 'light'))


def budget_bar(label, segs, total=844, scale=0.62):
    """segs: (name, height, colour, text colour)"""
    parts = ''.join(f'<div style="height: {h * scale:.0f}px; background: {c}; color: {tc}; font-size: 11.5px; display: flex; align-items: center; justify-content: center; text-align: center; '
                    f'border-bottom: 1px solid rgba(0,0,0,0.25); box-sizing: border-box; line-height: 1.2">{n}<br>{h} pt</div>' for n, h, c, tc in segs)
    return (f'<div style="display: flex; flex-direction: column; gap: 8px; width: 150px"><span style="font-size: 13px; font-weight: 700">{label}</span>'
            f'<div style="border-radius: 18px; overflow: hidden; border: 1px solid {D["hair2"]}">{parts}</div></div>')


G, LIST, COMP, KBC, WASTE = '#24262B', '#2E3A55', '#3A3C42', '#1A1B1E', '#4A2B2A'
bud_before = budget_bar('Before', [('Status + top bar', 112, G, D['sec']), ('gap', 27, KBC, D['muted']), ('@ list (1 result)', 218, LIST, D['ink']),
                                   ('chips', 45, WASTE, D['ink']), ('composer (2 empty lines)', 115, WASTE, D['ink']), ('gap', 8, KBC, D['muted']), ('keyboard', KB + 2, KBC, D['sec'])])
bud_after = budget_bar('After', [('Status + top bar', 112, G, D['sec']), ('@ list (5 results)', 307, LIST, D['ink']), ('gap', 8, KBC, D['muted']),
                                 ('composer', 92, COMP, D['ink']), ('gap', 8, KBC, D['muted']), ('keyboard', KB, KBC, D['sec'])])
nums = [('Room for the list', '218 pt', '307 pt'), ('Results visible', '1', '5'), ('Composer with one line', '115 pt', '92 pt'),
        ('List chrome', 'title + ✕ + pills + banner ≈ 120 pt', 'hint line 30 pt'), ('Height cap', 'min(340, canvas − 24)', 'top bar to composer')]
nt = ''.join(f'<div style="display: flex; gap: 12px; padding: 7px 0; border-top: 1px solid {D["hair"]}; font-size: 13px"><span style="flex: 1.2; font-weight: 600">{a}</span>'
             f'<span style="flex: 1; color: {tone("dark", "coral", True)}">{b}</span><span style="flex: 1; color: {tone("dark", "emerald", True)}">{c}</span></div>' for a, b, c in nums)

take = [('Seen elsewhere', 'The list sits right on the composer and uses the whole height above it; each command is mono with what it does underneath; the composer is one line + a toolbar.'),
        ('Seen elsewhere', 'A hint line (“Type to search plugins and files”) instead of a title and close button; the kind of each row on its right (“Plugin”); the first row highlighted.'),
        ('PocketIon', 'Our tokens, Liquid Glass on iOS and an M3 surface on Android; the same list for @ and /; host problems in plain words.')]
take_html = ''.join(f'<div style="display: flex; gap: 12px; padding: 7px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 80px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in take)

rules = [('Composer', 'Starts at one line and grows with the text up to 6 lines, then scrolls (lineLimit 1...6; today 2...6 reserves an empty line). One line + toolbar = 92 pt iOS, 104 dp Android. Attachments add their chip row only when there are attachments.'),
         ('List placement', 'Anchored 8 pt above the composer, growing upward to fit its rows, up to 8 pt under the top bar. Replace the min(340, canvas − 24) cap with that space. Rows scroll inside; the composer never moves.'),
         ('No title, no ✕', 'The first line is a muted hint: “Search files, conversations, rules, plugins” / “Commands and skills” (with a spinner while the host searches). What is known shows at once and later results join at the end; a typed command without a match reads “Loading skills…” only while skills still load. Close = delete the trigger, tap outside, swipe the list down, or send.'),
         ('No filter pills', 'Each row says its kind on the right (File · Conversation · Rule · Plugin · Command · Skill · PocketIon). Typing filters everything; a bare @ shows recent items.'),
         ('Rows', '50 pt (Android 56 dp): 30 pt tile, title 16/500 (file names and commands in mono), one muted line, kind 13 muted. First row highlighted; Return picks it.'),
         ('Host problems', 'One line inside the list, in words: “MacBook Pro is offline · files and rules aren’t searchable” + Retry. Results that don’t need the host (recent conversations, plugins) still show. Never a raw “HTTP 503: …”.'),
         ('Chips', 'Project · branch stay above the composer when no list is open (they choose where a new conversation runs) and step aside while a list is open; the list takes their place.'),
         ('Same everywhere', 'Home and conversation composers, @ and /, iOS and Android share these rules. The side-question composer too.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 130px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Composer · give the screen back</h1>
  <span style="font-size: 15px; color: {D["sec"]}">With the keyboard up there are about 420 pt between the top bar and the keyboard. Today the @ list gets one result of it; after, five.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 36px; align-items: flex-start">
    {bud_before}{bud_after}
    <div style="width: 420px; flex: none"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Numbers (393 × 852 phone, keyboard with candidates {KB} pt)</div>{nt}
      <div style="font-size: 13px; font-weight: 700; padding: 22px 0 6px">What we take</div>{take_html}</div>
    {mini('A', 'Android', 'Same rules on an M3 surface.', and_mention(), S=0.5, w0=AW, h0=AH, fam='Roboto, Inter, system-ui, sans-serif', fs=16)}
  </div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-composer-budget', 'PocketIon v4 · Composer, give the screen back', body, 1720, 1660, 'dark', bg='#0B0C0E')
print('composer budget ok')
