"""/feedback → a GitHub issue on venciallee/PocketIon, posted as the user.

  1  Type /fe in any composer: the menu shows /feedback under "PocketIon · not sent to the agent".
     /feedback + Send (or tap the row) opens the sheet; text after the command becomes the title.
  2  One sheet: Bug | Idea, title, what happened, then "Also included" with the exact values and a switch per group,
     "Never included", who it posts as and that it is public. Preview shows the exact issue GitHub receives.
  3  First time only: Connect GitHub with a one-time code (device flow, GitHub App limited to issues in this repo).
  4  Posted: issue number, Open on GitHub, Copy link. Failed: the report is kept, Try again, Open in browser instead.
All values are synthetic placeholders (AGENTS.md): handle, issue number, device, versions and error code."""
from v2common import *
import io, contextlib, os
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A

W, H = 390, 844
AW, AH = 412, 915
REPO, HANDLE, ISSUE = 'venciallee/PocketIon', 'alex-dev', 142
APP, BUILD, AG, CONN = '1.8.2', '182', '2.42.0', 'LAN'
DEV_I, OS_I, DEV_A, OS_A = 'iPhone 16', 'iOS 26.1', 'Pixel 9', 'Android 16'
ERR, ERR_AGO = 'PI-STREAM-RESET · 2C91-04', '3 min ago'
TITLE = 'Diff view jumps to the top when a step finishes'
DESC = 'On long turns I’m reading the diff and it scrolls back up each time a new step lands.'
CODE = 'K7QD-2FMX'


def tnum(s, color=None, w=None):
    c = f' color: {color};' if color else ''
    ww = f' font-weight: {w};' if w else ''
    return f'<span style="font-variant-numeric: tabular-nums;{c}{ww}">{s}</span>'


def cmd(th, s='/feedback'):
    return f'<span style="color: {tone(th, "blue", True)}; font-weight: 600">{s}</span>'


def caret(th):
    return f'<span style="display: inline-block; width: 2px; height: 19px; background: {tone(th, "blue", True)}; vertical-align: -3px; margin-left: 1px"></span>'


# ---------------------------------------------------------------- iOS background: a conversation
def bubble(th, txt):
    return (f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {T[th]["bubble"]}; '
            f'padding: 10px 14px; font-size: 15px; line-height: 1.4">{txt}</div>')


def para(th, txt):
    return f'<p style="margin: 0; font-size: 15px; line-height: 1.45; color: {T[th]["body"]}">{txt}</p>'


def ios_chat(th, composer_text=None, bottom=140):
    items = [bubble(th, 'Add a retry budget per tenant to the limiter.'),
             para(th, 'Done. Each tenant gets 3 retries per minute; the tests cover the budget running out.')]
    comp = composer_idle(th, text=composer_text) if composer_text else composer_idle(th)
    return (mist(th, 150) + I.nav_chat(th)
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {bottom}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
            + f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; z-index: 3">{comp}</div>')


# ---------------------------------------------------------------- 1 · slash menu
def ios_slash(th):
    t = T[th]
    row = (f'<div role="option" aria-selected="true" style="display: flex; align-items: center; gap: 12px; height: 52px; padding: 0 10px; border-radius: 16px; background: {rgba(t["ink"], 0.08)}">'
           f'{badge(th, "neutral", "feedback")}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25">'
           f'<span style="{MONO}; font-size: 14px; font-weight: 500"><b>/fe</b>edback</span>'
           f'<span style="font-size: 13px; color: {t["sec"]}">Report a bug or idea on GitHub</span></span></div>')
    head = (f'<div style="display: flex; justify-content: space-between; padding: 6px 10px 4px; font-size: 12.5px; font-weight: 600; color: {t["sec"]}">'
            f'<span>PocketIon</span><span style="font-weight: 400">Not sent to the agent</span></div>')
    pop = (f'<div role="listbox" aria-label="Slash commands" style="position: absolute; left: 12px; right: 12px; bottom: 130px; border-radius: 24px; padding: 6px; z-index: 4; '
           f'box-sizing: border-box; {glass(th, True)}">{head}{row}</div>')
    return ios_chat(th, cmd(th, '/fe') + caret(th), bottom=250) + pop


def ios_typed(th):
    """/feedback + words + Send → the sheet opens with the words as the title. Nothing goes to the agent."""
    return ios_chat(th, cmd(th) + ' Diff view jumps to the top when a…')


# ---------------------------------------------------------------- 2 · the sheet
def scrim(th):
    return f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {T[th]["scrim"]}; z-index: 4"></div>'


def grabber(th):
    return f'<div style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {T[th]["hair2"]}; flex: none"></div>'


def big_sheet(th, inner, label, top=60):
    return (scrim(th) + f'<section role="dialog" aria-label="{label}" style="position: absolute; left: 8px; right: 8px; top: {top}px; bottom: 8px; z-index: 5; border-radius: 34px; '
            f'padding: 10px 18px 20px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; {lg_sheet(th)}">{grabber(th)}{inner}</section>')


def sheet_head(th, title, sub, back=False):
    t = T[th]
    lead = gbtn(th, ic('back', 18, sw=2.4), 'Back', size=36, nested=True) if back else ''
    return (f'<div style="display: flex; align-items: center; gap: 10px">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px"><span style="font-size: 19px; font-weight: 700; letter-spacing: -0.01em">{title}</span>'
            f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; color: {t["sec"]}">{sub}</span></span>'
            f'{gbtn(th, ic("close", 16, sw=2.4), "Close", size=36, nested=True)}</div>')


def public_sub(th):
    return f'{fi("globe", 13, T[th]["sec"])}Public issue · {REPO}'


def segmented(th, sel='Bug'):
    t = T[th]
    on = 'background: rgba(255,255,255,0.16); box-shadow: inset 0 1px 0 rgba(255,255,255,0.12);' if th == 'dark' else 'background: #FFFFFF; box-shadow: 0 1px 3px rgba(12,13,16,0.12);'
    b = lambda s: (f'<button role="radio" aria-checked="{str(s == sel).lower()}" style="display: flex; align-items: center; justify-content: center; border-radius: 15px; font-size: 14px; font-weight: 600; '
                   f'color: {t["ink"] if s == sel else t["sec"]}; {on if s == sel else ""}">{s}</button>')
    return (f'<div role="radiogroup" aria-label="Kind" style="display: grid; grid-template-columns: 1fr 1fr; height: 36px; padding: 3px; border-radius: 18px; box-sizing: border-box; '
            f'background: {rgba(t["ink"], 0.07)}; flex: none">{b("Bug")}{b("Idea")}</div>')


def fields(th, title=TITLE, desc=DESC, disabled=False):
    t = T[th]
    op = 'opacity: 0.55;' if disabled else ''
    return (f'<div style="border-radius: 20px; {lg_card(th)}; overflow: hidden; flex: none; {op}">'
            f'<div style="padding: 12px 14px; font-size: 16px; font-weight: 600; line-height: 1.35" aria-label="Title">{title}</div>'
            f'<div style="height: 1px; background: {t["hair"]}; margin-left: 14px"></div>'
            f'<div style="padding: 11px 14px 14px; font-size: 15px; line-height: 1.42; color: {t["body"]}; min-height: 44px" aria-label="What happened">{desc}</div></div>')


def inc_row(th, title, sub_html, on=True, lab='x'):
    t = T[th]
    return (f'<div style="display: flex; align-items: center; gap: 12px; padding: 11px 12px 11px 14px">'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px"><span id="{lab}" style="font-size: 15px; font-weight: 600">{title}</span>'
            f'<span style="font-size: 12.5px; line-height: 1.45; color: {t["sec"]}">{sub_html}</span></span>{ios_switch(on, lab)}</div>')


def included(th, plat='ios', disabled=False):
    t = T[th]
    dev, os_ = (DEV_I, OS_I) if plat == 'ios' else (DEV_A, OS_A)
    v = tnum(f'{dev} · {os_}') + '<br>' + tnum(f'PocketIon {APP} ({BUILD})') + '<br>' + tnum(f'Antigravity {AG} · {CONN}')
    e = f'<span style="{MONO}; font-size: 11.5px">{ERR}</span><br>{ERR_AGO}'
    head = (f'<div style="display: flex; align-items: baseline; justify-content: space-between; padding: 0 4px">'
            f'<span style="font-size: 13px; font-weight: 600; color: {t["sec"]}">Also included</span>'
            f'<a href="v2-ios-feedback-preview.dc.html" style="display: flex; align-items: center; gap: 2px; font-size: 13.5px; font-weight: 600; color: {t["ink"]}; text-decoration: none">Preview{ic("chev_r", 13, t["sec"], 2.4)}</a></div>')
    card_ = (f'<div style="border-radius: 20px; {lg_card(th)}; overflow: hidden; {"opacity: 0.55;" if disabled else ""}">' + inc_row(th, 'Versions', v, True, 'fb-v')
             + f'<div style="height: 1px; background: {t["hair"]}; margin-left: 14px"></div>' + inc_row(th, 'Last error', e, True, 'fb-e') + '</div>')
    never = (f'<div style="display: flex; gap: 8px; padding: 0 4px; font-size: 12.5px; line-height: 1.45; color: {t["sec"]}">'
             f'<span style="margin-top: 2px; flex: none">{fi("lock", 13, t["sec"])}</span>'
             f'<span><span style="color: {t["ink"]}; font-weight: 600">Never included:</span> conversations, prompts, code, file paths, host names, screenshots.</span></div>')
    return f'<div style="display: flex; flex-direction: column; gap: 8px; flex: none">{head}{card_}{never}</div>'


def avatar(th, size=22):
    return (f'<span aria-hidden="true" style="width: {size}px; height: {size}px; border-radius: 50%; background: {rgba(tone(th, "violet"), 0.28)}; color: {tone(th, "violet", True)}; '
            f'font-size: {round(size * 0.5)}px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">A</span>')


def foot(th, state='ready'):
    """ready · first (not connected) · posting · failed"""
    t = T[th]
    if state == 'first':
        line = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 13px; color: {t["sec"]}">{fi("info", 14, t["sec"])}'
                f'First time: connect GitHub with a one-time code.</div>')
        btns = cta(th, 'Continue with GitHub', 'mono', h=50, fs=16, full=True)
    elif state == 'failed':
        line = (f'<div role="alert" style="display: flex; gap: 10px; padding: 10px 12px; border-radius: 14px; background: {rgba(tone(th, "coral"), 0.12)}">'
                f'<span style="margin-top: 1px">{fi("warn", 16, tone(th, "coral"))}</span><span style="display: flex; flex-direction: column; gap: 2px">'
                f'<span style="font-size: 14px; font-weight: 600">Couldn’t reach GitHub</span>'
                f'<span style="font-size: 13px; color: {t["sec"]}">Nothing was posted. Your report is kept.</span></span></div>')
        btns = cta(th, 'Try again', 'mono', h=50, fs=16, full=True, icon='refresh')
    else:
        line = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 13px; color: {t["sec"]}">{avatar(th)}'
                f'<span>Posts publicly as <span style="color: {t["ink"]}; font-weight: 600">@{HANDLE}</span></span></div>')
        if state == 'posting':
            btns = (f'<button aria-busy="true" style="width: 100%; height: 50px; border-radius: 25px; display: flex; align-items: center; justify-content: center; gap: 10px; '
                    f'font-size: 16px; font-weight: 600; {glass_prominent(th)}; opacity: 0.85">{arc("light" if th == "dark" else "dark", 15, 2)}Posting…</button>')
        else:
            btns = cta(th, 'Post issue', 'mono', h=50, fs=16, full=True)
    alt = '' if state == 'posting' else cta(th, 'Open in browser instead', 'text', h=40, fs=15, full=True, extra=f'color: {t["sec"]};')
    return f'<div style="margin-top: auto; display: flex; flex-direction: column; gap: 10px; flex: none">{line}<div style="display: flex; flex-direction: column; gap: 4px">{btns}{alt}</div></div>'


def ios_sheet(th, state='ready'):
    dis = state == 'posting'
    inner = (sheet_head(th, 'Report on GitHub', public_sub(th)) + segmented(th) + fields(th, disabled=dis)
             + included(th, disabled=dis) + foot(th, state))
    return ios_chat(th, cmd(th) + ' Diff view jumps to the top when a…') + big_sheet(th, inner, 'Report on GitHub')


# ---------------------------------------------------------------- preview: exactly what GitHub receives
def issue_md(plat='ios'):
    dev, os_ = (DEV_I, OS_I) if plat == 'ios' else (DEV_A, OS_A)
    return ('### What happened\n' + DESC + '\n\n### Environment\n'
            f'- PocketIon {APP} ({BUILD}) · {os_} · {dev}\n- Antigravity {AG} · {CONN}\n- Last error: {ERR} ({ERR_AGO})\n\n'
            '&lt;sub&gt;Sent from PocketIon with /feedback&lt;/sub&gt;')


def ios_preview(th):
    t = T[th]
    body = (f'<div style="border-radius: 20px; {lg_card(th)}; padding: 14px; display: flex; flex-direction: column; gap: 10px; flex: none">'
            f'<div style="display: flex; flex-direction: column; gap: 3px"><span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">Title</span>'
            f'<span style="font-size: 15px; font-weight: 600; line-height: 1.35">[Bug] {TITLE}</span></div>'
            f'<div style="height: 1px; background: {t["hair"]}"></div>'
            f'<div style="display: flex; flex-direction: column; gap: 6px"><span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">Body · Markdown</span>'
            f'<div style="{MONO}; font-size: 11.5px; line-height: 1.6; color: {t["body"]}; white-space: pre-wrap; overflow-wrap: anywhere">{issue_md()}</div></div></div>')
    note = (f'<div style="display: flex; gap: 8px; padding: 0 4px; font-size: 12.5px; line-height: 1.45; color: {t["sec"]}"><span style="margin-top: 2px">{fi("info", 13, t["sec"])}</span>'
            f'<span>“[Bug]” is in the title because GitHub drops labels sent by people who can’t push to the repo.</span></div>')
    inner = (sheet_head(th, 'Preview', 'Exactly what GitHub receives', back=True) + body + note
             + f'<div style="margin-top: auto; display: flex; flex-direction: column; gap: 10px; flex: none">'
             f'<div style="display: flex; align-items: center; gap: 8px; font-size: 13px; color: {t["sec"]}">{avatar(th)}<span>Posts publicly as <span style="color: {t["ink"]}; font-weight: 600">@{HANDLE}</span></span></div>'
             + cta(th, 'Post issue', 'mono', h=50, fs=16, full=True) + '</div>')
    return ios_chat(th, cmd(th) + ' Diff view jumps to the top when a…') + big_sheet(th, inner, 'Preview issue')


# ---------------------------------------------------------------- first time: connect GitHub (device flow)
def code_box(th, fs=30):
    t = T[th]
    return (f'<div style="display: flex; align-items: center; justify-content: space-between; border-radius: 18px; background: {t["code"]}; border: 1px solid {t["hair"]}; padding: 12px 8px 12px 18px; flex: none">'
            f'<span aria-label="One-time code {" ".join(CODE)}" style="{MONO}; font-size: {fs}px; font-weight: 600; letter-spacing: 0.08em">{CODE}</span>'
            f'<button aria-label="Copy code" style="height: 36px; padding: 0 12px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600; color: {t["ink"]}">{ic("copy", 15, sw=2.1)}Copy</button></div>')


def steps(th, items):
    t = T[th]
    return ''.join(f'<div style="display: flex; gap: 10px; font-size: 14px; line-height: 1.42"><span style="width: 20px; height: 20px; border-radius: 10px; background: {t["well"]}; '
                   f'font-size: 12px; font-weight: 600; display: flex; align-items: center; justify-content: center; flex: none; font-variant-numeric: tabular-nums">{i + 1}</span><span>{s}</span></div>'
                   for i, s in enumerate(items))


def access_box(th):
    t = T[th]
    return (f'<div style="display: flex; gap: 10px; padding: 12px 14px; border-radius: 16px; {lg_card(th)}; flex: none">'
            f'<span style="margin-top: 1px">{fi("shield_check", 16, tone(th, "emerald"))}</span>'
            f'<span style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 14px; font-weight: 600">Only opens issues in {REPO}</span>'
            f'<span style="font-size: 13px; line-height: 1.4; color: {t["sec"]}">It can’t change your code or any other repo. Disconnect any time in Settings.</span></span></div>')


def ios_connect(th):
    t = T[th]
    live = (f'<div role="status" style="display: flex; align-items: center; gap: 8px; font-size: 13.5px; color: {t["sec"]}">{arc(th, 13, 1.8, t["sec"])}'
            f'<span style="flex: 1">Waiting for you to approve on GitHub…</span><span style="color: {t["muted"]}">{tnum("14:32")}</span></div>')
    inner = (sheet_head(th, 'Connect GitHub', 'Once, so the issue is posted as you', back=True)
             + code_box(th)
             + f'<div style="display: flex; flex-direction: column; gap: 10px; flex: none">' + steps(th, [
                 'Tap Open GitHub. It copies the code for you.',
                 'Paste it at github.com/login/device and approve <b>PocketIon Feedback</b>.',
                 'Come back. Your issue posts by itself.']) + '</div>'
             + access_box(th) + live
             + f'<div style="margin-top: auto; display: flex; flex-direction: column; gap: 4px; flex: none">'
             + cta(th, 'Open GitHub', 'mono', h=50, fs=16, full=True, icon='ext')
             + cta(th, 'Cancel', 'text', h=40, fs=15, full=True, extra=f'color: {t["sec"]};') + '</div>')
    return ios_chat(th, cmd(th) + ' Diff view jumps to the top when a…') + big_sheet(th, inner, 'Connect GitHub')


# ---------------------------------------------------------------- posted
def glyph(th, name, tn, size=44):
    return (f'<span style="width: {size}px; height: {size}px; border-radius: {size // 2}px; background: {rgba(tone(th, tn), 0.16)}; display: flex; align-items: center; '
            f'justify-content: center; flex: none">{fi(name, round(size * 0.48), tone(th, tn))}</span>')


def ios_done(th):
    t = T[th]
    inner = (f'<div style="display: flex; flex-direction: column; align-items: center; gap: 10px; text-align: center; padding: 4px 6px 0">{glyph(th, "check", "emerald")}'
             f'<span style="font-size: 20px; font-weight: 700; letter-spacing: -0.01em">Issue {tnum("#" + str(ISSUE))} posted</span>'
             f'<span style="font-size: 14.5px; line-height: 1.4; color: {t["body"]}">[Bug] {TITLE}</span>'
             f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; color: {t["sec"]}">{fi("globe", 13, t["sec"])}{REPO} · replies arrive on GitHub</span></div>'
             f'<div style="display: flex; flex-direction: column; gap: 8px">'
             + cta(th, 'Open on GitHub', 'mono', h=50, fs=16, full=True, icon='ext')
             + f'<div style="display: flex; gap: 8px">{cta(th, "Copy link", "tonal", h=46, fs=15, icon="link", extra="flex: 1")}{cta(th, "Done", "tonal", h=46, fs=15, extra="flex: 1")}</div></div>')
    sheet = (scrim(th) + f'<section role="dialog" aria-label="Issue posted" style="position: absolute; left: 8px; right: 8px; bottom: 8px; z-index: 5; border-radius: 34px; '
             f'padding: 10px 20px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 18px; {lg_sheet(th)}">{grabber(th)}{inner}</section>')
    return ios_chat(th) + sheet


# ---------------------------------------------------------------- Settings › System › Help & feedback
def ios_help(th):
    t = T[th]
    chev = ic('chev_r', 15, t['muted'], 2.2)
    sep = f'<div style="height: 1px; background: {t["hair"]}; margin-left: 62px"></div>'

    def row(lead, title, sub='', trail=chev, href='#'):
        s = f'<span style="font-size: 13px; color: {t["sec"]}">{sub}</span>' if sub else ''
        return (f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: {58 if sub else 52}px; padding: 0 14px 0 16px; text-decoration: none">{lead}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{title}</span>{s}</span>{trail}</a>')

    def group(title, rows, note=''):
        n = f'<span style="padding: 0 4px; font-size: 12.5px; line-height: 1.45; color: {t["sec"]}">{note}</span>' if note else ''
        return (f'<div style="display: flex; flex-direction: column; gap: 8px"><span style="padding: 0 4px; font-size: 13px; font-weight: 600; color: {t["sec"]}">{title}</span>'
                f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{sep.join(rows)}</div>{n}</div>')

    ext = ic('ext', 15, t['muted'], 2.2)
    disc = f'<button style="font-size: 15px; font-weight: 600; color: {tone(th, "coral", True)}">Disconnect</button>'
    av = f'<span style="width: 34px; display: flex; justify-content: center">{avatar(th, 28)}</span>'
    g1 = group('Feedback', [row(badge(th, 'neutral', 'feedback'), 'Report an issue', 'Same sheet as /feedback', href='v2-ios-feedback-sheet.dc.html'),
                            row(badge(th, 'neutral', 'globe'), 'Open issues on GitHub', trail=ext)])
    g2 = group('GitHub', [row(av, f'@{HANDLE}', 'Issues in PocketIon only', trail=disc)],
               'Disconnect forgets the token on this phone. To revoke it everywhere, remove PocketIon Feedback in GitHub › Settings › Applications.')
    g3 = group('About', [row(badge(th, 'neutral', 'lock'), 'Privacy'), row(badge(th, 'neutral', 'info'), 'About', trail=f'<span style="font-size: 15px; color: {t["sec"]}">{tnum(APP)}</span>{chev}')])
    head = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 12px; z-index: 3">'
            f'{gbtn(th, ic("back", 20, sw=2.2), "Back", "v2-ios-settings-3.dc.html")}<span style="font-size: 24px; font-weight: 700; letter-spacing: -0.01em">Help &amp; feedback</span></div>')
    return head + f'<div style="position: absolute; left: 16px; right: 16px; top: 116px; display: flex; flex-direction: column; gap: 20px">{g1}{g2}{g3}</div>'


# ---------------------------------------------------------------- Android (dark, Material 3)
AT = T['dark']
SHEET_BG = '#1B1C1E'


def and_chat(text_html=None, bottom=150):
    items = [f'<div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: #222326; padding: 12px 16px; font-size: 16px">Add a retry budget per tenant to the limiter.</div>',
             f'<p style="margin: 0; font-size: 16px; line-height: 1.45; color: {AT["body"]}">Done. Each tenant gets 3 retries per minute; the tests cover the budget running out.</p>']
    hdr = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">'
           f'{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<div style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 22px">Add rate limiter</span>'
           f'<span style="font-size: 14px; color: {AT["sec"]}">ledger-svc · main</span></div>{A.icon_btn(ic("more_v", 22), "More options")}</div>')
    return hdr + (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: {bottom}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
                  + A.input_bar_idle(text=text_html))


def and_slash():
    row = (f'<div role="option" aria-selected="true" style="display: flex; align-items: center; gap: 14px; height: 60px; padding: 0 16px; background: rgba(255,255,255,0.08)">'
           f'{fi("feedback", 22, AT["sec"])}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="{MONO}; font-size: 15px"><b>/fe</b>edback</span>'
           f'<span style="font-size: 13px; color: {AT["sec"]}">Report a bug or idea on GitHub</span></span></div>')
    head = (f'<div style="display: flex; justify-content: space-between; padding: 4px 16px 6px; font-size: 12.5px; font-weight: 600; color: {AT["sec"]}">'
            f'<span>PocketIon</span><span style="font-weight: 400">Not sent to the agent</span></div>')
    pop = (f'<div role="listbox" aria-label="Slash commands" style="position: absolute; left: 12px; right: 12px; bottom: 140px; border-radius: 16px; padding: 8px 0; background: #2A2B2E; '
           f'box-shadow: 0 6px 24px rgba(0,0,0,0.5); z-index: 4">{head}{row}</div>')
    return and_chat(cmd('dark', '/fe') + caret('dark'), bottom=250) + pop


def m3_field(label, value, multi=False):
    return (f'<div style="position: relative; border: 1px solid {AT["muted"]}; border-radius: 4px; padding: {"14px 16px" if not multi else "14px 16px 16px"}; font-size: 16px; line-height: 1.4; color: {AT["ink"]}">'
            f'<span style="position: absolute; top: -9px; left: 12px; padding: 0 4px; background: {SHEET_BG}; font-size: 12px; color: {AT["sec"]}">{label}</span>{value}</div>')


def m3_seg(sel='Bug'):
    b = lambda s, r: (f'<button role="radio" aria-checked="{str(s == sel).lower()}" style="height: 40px; border-radius: {r}; display: flex; align-items: center; justify-content: center; gap: 6px; '
                      f'font-size: 14px; font-weight: 500; color: {"#D6E3FF" if s == sel else AT["ink"]}; {"background: #2E3545;" if s == sel else ""}">'
                      + (ic('check', 16, '#D6E3FF', 2.4) if s == sel else '') + f'{s}</button>')
    return (f'<div role="radiogroup" aria-label="Kind" style="display: grid; grid-template-columns: 1fr 1fr; border: 1px solid {AT["muted"]}; border-radius: 20px; overflow: hidden">'
            f'{b("Bug", "0")}{b("Idea", "0").replace("style=\"", "style=\"border-left: 1px solid " + AT["muted"] + "; ", 1)}</div>')


def and_inc():
    v = tnum(f'{DEV_A} · {OS_A}') + '<br>' + tnum(f'PocketIon {APP} ({BUILD})') + '<br>' + tnum(f'Antigravity {AG} · {CONN}')
    e = f'<span style="{MONO}; font-size: 12px">{ERR}</span> · {ERR_AGO}'
    r = lambda title, sub, lab: (f'<div style="display: flex; align-items: center; gap: 16px; padding: 12px 16px; background: #222326; border-radius: {lab[1]}">'
                                 f'<span style="flex: 1; display: flex; flex-direction: column; gap: 2px"><span id="{lab[0]}" style="font-size: 16px">{title}</span>'
                                 f'<span style="font-size: 13px; line-height: 1.45; color: {AT["sec"]}">{sub}</span></span>{m3_switch("dark", True, lab[0])}</div>')
    return (f'<div style="display: flex; flex-direction: column; gap: 8px"><div style="display: flex; justify-content: space-between; padding: 0 4px">'
            f'<span style="font-size: 14px; font-weight: 500; color: {AT["sec"]}">Also included</span><span style="font-size: 14px; font-weight: 500; color: #8EB4FF">Preview</span></div>'
            f'<div style="display: flex; flex-direction: column; gap: 2px">{r("Versions", v, ("a-v", "16px 16px 4px 4px"))}{r("Last error", e, ("a-e", "4px 4px 16px 16px"))}</div>'
            f'<div style="display: flex; gap: 8px; padding: 0 4px; font-size: 13px; line-height: 1.45; color: {AT["sec"]}"><span style="margin-top: 2px">{fi("lock", 14, AT["sec"])}</span>'
            f'<span><span style="color: {AT["ink"]}; font-weight: 500">Never included:</span> conversations, prompts, code, file paths, host names, screenshots.</span></div></div>')


def and_sheet_wrap(inner, label, top=None):
    pos = f'top: {top}px;' if top is not None else ''
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.55); z-index: 4"></div>'
            f'<section role="dialog" aria-label="{label}" style="position: absolute; left: 0; right: 0; {pos} bottom: 0; z-index: 5; border-radius: 28px 28px 0 0; background: {SHEET_BG}; '
            f'padding: 8px 20px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 16px">'
            f'<div style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: {AT["muted"]}; margin: 14px 0 6px"></div>{inner}</section>')


def and_sheet():
    head = (f'<div style="display: flex; align-items: flex-start; gap: 8px"><span style="flex: 1; display: flex; flex-direction: column; gap: 4px">'
            f'<span style="font-size: 24px; line-height: 1.25">Report on GitHub</span>'
            f'<span style="display: flex; align-items: center; gap: 6px; font-size: 14px; color: {AT["sec"]}">{fi("globe", 14, AT["sec"])}Public issue · {REPO}</span></span>'
            f'{A.icon_btn(ic("close", 22, sw=2), "Close")}</div>')
    flds = f'<div style="display: flex; flex-direction: column; gap: 18px; padding-top: 6px">{m3_field("Title", TITLE)}{m3_field("What happened", DESC, True)}</div>'
    foot_ = (f'<div style="margin-top: auto; display: flex; flex-direction: column; gap: 12px">'
             f'<div style="display: flex; align-items: center; gap: 8px; font-size: 14px; color: {AT["sec"]}">{avatar("dark", 24)}<span>Posts publicly as <span style="color: {AT["ink"]}; font-weight: 500">@{HANDLE}</span></span></div>'
             f'<button style="display: flex; align-items: center; justify-content: center; height: 56px; border-radius: 28px; background: {AT["cta_bg"]}; color: {AT["cta_fg"]}; font-size: 16px; font-weight: 500">Post issue</button>'
             f'<button style="display: flex; align-items: center; justify-content: center; height: 40px; border-radius: 20px; font-size: 14px; font-weight: 500; color: #8EB4FF">Open in browser instead</button></div>')
    return and_chat(cmd('dark') + ' Diff view jumps to the top…') + and_sheet_wrap(head + m3_seg() + flds + and_inc() + foot_, 'Report on GitHub', top=40)


def and_done():
    inner = (f'<div style="display: flex; flex-direction: column; align-items: center; gap: 12px; text-align: center">{glyph("dark", "check", "emerald", 48)}'
             f'<span style="font-size: 24px; line-height: 1.25">Issue {tnum("#" + str(ISSUE))} posted</span>'
             f'<span style="font-size: 15px; line-height: 1.4; color: {AT["body"]}">[Bug] {TITLE}</span>'
             f'<span style="font-size: 14px; color: {AT["sec"]}">{REPO} · replies arrive on GitHub</span></div>'
             f'<div style="display: flex; flex-direction: column; gap: 8px; padding-top: 4px">'
             f'<button style="display: flex; align-items: center; justify-content: center; height: 56px; border-radius: 28px; background: {AT["cta_bg"]}; color: {AT["cta_fg"]}; font-size: 16px; font-weight: 500; display: flex; align-items: center; justify-content: center; gap: 8px">{ic("ext", 18, sw=2.2)}Open on GitHub</button>'
             f'<div style="display: flex; gap: 8px"><button style="display: flex; align-items: center; justify-content: center; flex: 1; height: 48px; border-radius: 24px; background: #2E3033; font-size: 14px; font-weight: 500">Copy link</button>'
             f'<button style="display: flex; align-items: center; justify-content: center; flex: 1; height: 48px; border-radius: 24px; background: #2E3033; font-size: 14px; font-weight: 500">Done</button></div></div>')
    return and_chat() + and_sheet_wrap(inner, 'Issue posted')


AND = dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
for th in ('dark', 'light'):
    sx = '' if th == 'dark' else '-light'
    page(f'v2-ios-feedback-sheet{sx}', 'PocketIon v2 · /feedback · Report on GitHub', ios_sheet(th), W, H, th)
page('v2-ios-feedback-slash', 'PocketIon v2 · /feedback in the slash menu', ios_slash('dark'), W, H, 'dark')
page('v2-ios-feedback-preview', 'PocketIon v2 · /feedback · Preview issue', ios_preview('dark'), W, H, 'dark')
page('v2-ios-feedback-connect', 'PocketIon v2 · /feedback · Connect GitHub (first time)', ios_connect('dark'), W, H, 'dark')
page('v2-ios-feedback-done', 'PocketIon v2 · /feedback · Issue posted', ios_done('dark'), W, H, 'dark')
page('v2-ios-feedback-failed', 'PocketIon v2 · /feedback · Couldn’t post', ios_sheet('dark', 'failed'), W, H, 'dark')
page('v2-ios-feedback-help', 'PocketIon v2 · Settings · Help & feedback', ios_help('dark'), W, H, 'dark')
page('v2-and-feedback-slash', 'PocketIon v2 · Android · /feedback in the slash menu', and_slash(), AW, AH, 'dark', **AND)
page('v2-and-feedback-sheet', 'PocketIon v2 · Android · Report on GitHub', and_sheet(), AW, AH, 'dark', **AND)
page('v2-and-feedback-done', 'PocketIon v2 · Android · Issue posted', and_done(), AW, AH, 'dark', **AND)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(n, title, see, body, th='dark', S=0.56, w0=W, h0=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15):
    t = T[th]
    w, h = round(w0 * S), round(h0 * S)
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 92px"><span style="font-size: 13px; font-weight: 700">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 28px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 22px; align-self: center; margin-top: 90px; color: {D["muted"]}">'
         f'<svg width="22" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
GAP = '<div style="width: 22px; flex: none"></div>'

row1 = (mini('1', 'Type /fe', 'The menu shows /feedback under “PocketIon · Not sent to the agent”. Home and chat, online or not.', ios_slash('dark'))
        + ARROW + mini('1b', 'Or one line', '/feedback + words + Send: the words become the title. Nothing goes to the agent.', ios_typed('dark'))
        + ARROW + mini('2', 'One sheet', 'Bug | Idea, title, what happened, the exact values that go with it, what never does, who it posts as. Public, said twice.', ios_sheet('dark'))
        + ARROW + mini('3', 'First time only', 'Continue with GitHub → a one-time code. Approve on github.com; the sheet posts by itself when it’s approved.', ios_connect('dark'))
        + ARROW + mini('4', 'Posted', 'Issue number, the title, Open on GitHub, Copy link. The composer is cleared.', ios_done('dark')))
row2 = (mini('2', 'Not connected yet', 'Same sheet; the button says Continue with GitHub and one line says why.', ios_sheet('dark', 'first'))
        + GAP + mini('2', 'Preview', 'The exact title and Markdown body. No hidden fields.', ios_preview('dark'))
        + GAP + mini('2', 'Posting', 'Fields dim, one spinner on the button, no second tap.', ios_sheet('dark', 'posting'))
        + GAP + mini('✕', 'Couldn’t post', 'Says nothing was posted, keeps the report. Try again · Open in browser instead.', ios_sheet('dark', 'failed'))
        + GAP + mini('2', 'Light', '', ios_sheet('light'), 'light')
        + GAP + mini('A', 'Android', 'M3 bottom sheet: outlined fields, segmented button, switches.', and_sheet(), S=0.53, w0=AW, h0=AH, fam='Inter, Roboto, system-ui, sans-serif', fs=16))

th_ = lambda s, w='': f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}; {w}">{s}</th>'
td_ = lambda s, b=False, m=False: (f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; '
                                   f'{"font-weight: 600;" if b else "color: " + D["body"] + ";"} {MONO + "; font-size: 12px;" if m else ""}">{s}</td>')
sent = [('Kind', '[Bug] / [Idea] title prefix', 'Bug', 'Labels from people without push access are dropped, so the kind lives in the title.'),
        ('Title', 'what the user typed', 'required', 'Text after /feedback fills it. Post issue is off while it’s empty.'),
        ('What happened', 'what the user typed', 'optional', 'Plain text, sent as written.'),
        ('Versions', f'{DEV_I} · {OS_I}<br>PocketIon {APP} ({BUILD})<br>Antigravity {AG} · {CONN}', 'on', 'Connection is the kind only: LAN or Cloud relay. PC version “unknown” when it can’t be read.'),
        ('Last error', f'{ERR} · {ERR_AGO}', 'on if any', 'The code and when. Row hidden when there is none.'),
        ('Author', f'@{HANDLE}', 'always', 'The issue is posted as the connected GitHub account. Public.')]
table = (f'<table style="border-collapse: collapse; width: 100%"><tr>{th_("Field", "width: 120px")}{th_("Example (synthetic)")}{th_("Default", "width: 80px")}{th_("Note")}</tr>'
         + ''.join(f'<tr>{td_(a, True)}{td_(b, m=(a in ("Last error",)))}{td_(c)}{td_(d)}</tr>' for a, b, c, d in sent) + '</table>')
never = ['Conversation text, prompts, replies', 'Code, diffs, file names and paths', 'Host names, IPs, pairing keys, workspace names',
         'Model, usage, account email', 'Screenshots and logs']
never_html = ''.join(f'<div style="display: flex; gap: 8px; padding: 6px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; color: {D["body"]}">{fi("xmark", 13, tone("dark", "coral"))}{x}</div>' for x in never)

rules = [('Command', '/feedback is a PocketIon command: matched by matchImmediateClientAction, handled on the phone, never sent to Antigravity. In the full “/” list it is the last group, “PocketIon”, nearest the thumb. Works offline from the host.'),
         ('One sheet', 'Large detent. Order: kind, title, what happened, Also included, Never included, who it posts as, Post issue, Open in browser instead. Closing keeps “/feedback …” in the composer, so nothing is lost.'),
         ('Show values, not categories', 'Every included value is shown as it will be sent. Two switches (Versions, Last error), on by default. Preview shows the exact title and Markdown body.'),
         ('Public, said twice', 'Under the title (“Public issue · venciallee/PocketIon”) and above the button (“Posts publicly as @handle”).'),
         ('Connect once', 'GitHub device flow: a one-time code, approved at github.com/login/device. Use a GitHub App “PocketIon Feedback” with Issues: write, installed only on venciallee/PocketIon, device flow enabled. The app ships the client ID only, no secret.'),
         ('Least access', 'A GitHub App user token only has permissions that both the user and the app have. An OAuth App would need public_repo, which grants read/write to code in every public repo the user can reach. Don’t use it.'),
         ('Token', 'Keychain / Android Keystore. GitHub App user tokens expire after 8 hours by default. Recommended: turn expiry off for this app, since the token can only open issues here. If it stays on, an expired token or a 401 shows Connect again with the draft kept. Disconnect lives in Settings › Help & feedback.'),
         ('Post', 'POST /repos/venciallee/PocketIon/issues with title and body only (labels, assignees and milestone are dropped for non-maintainers). Button shows “Posting…”; a second tap is ignored.'),
         ('Failures', 'Offline or 5xx: “Nothing was posted”, Try again. Timeout after sending: “It may have posted” plus a Check on GitHub link before Try again. 401: Connect again. 403 or secondary rate limit: “GitHub asked us to slow down, try in a minute.” 410: “Issues are off for this repo”, Copy report.'),
         ('Browser fallback', 'Open in browser instead = github.com/venciallee/PocketIon/issues/new?title=…&body=… (same text). If the URL is too long (GitHub answers 414), open with the title only and copy the body. Used when the user doesn’t want to connect, too.'),
         ('Entry points', '/feedback in any composer · Settings › System › Help & feedback › Report an issue (replaces opening the issues page). Nothing else, no shake-to-report.'),
         ('Synthetic data', 'Boards, tests and fixtures use placeholders only (@alex-dev, #142, iPhone 16, PI-STREAM-RESET). Never real handles, hosts, paths or conversation titles (AGENTS.md).'),
         ('Sizes', 'iOS sheet: 34 pt radius, 18 pt padding, title 19/700, groups 20 pt radius, rows 15/600 + 12.5, Post 50 pt. Android: M3 bottom sheet 28 dp, outlined fields, segmented button 40 dp, filled button 56 dp.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 190px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">/feedback → GitHub issue</h1>
  <span style="font-size: 15px; color: {D["sec"]}">One command, one sheet that shows exactly what is sent, posted as the user on github.com/{REPO}. Nothing from the conversation, ever.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div style="display: flex; align-items: flex-start">{row2}</div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="flex: 1.6; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">What is sent</div>{table}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Never sent</div>{never_html}</div>
  </div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-feedback', 'PocketIon v3 · /feedback → GitHub issue', body, 1720, 2340, 'dark', bg='#0B0C0E')
print('feedback ok')
