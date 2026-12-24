"""Approval panel (v3 Simple): one surface above the composer, the only focus while the agent waits.

  Run this command?                          <- the question is the title (17/600 iOS, 16/500 Android)
  ⚠ Deletes ./loadtest/tmp                   <- only when the classifier marks it risky, one line
  ┌ vegeta attack -rate=2000/s … ┐           <- the subject, whole, wrapped at spaces (never mid-word)
  [ Deny ]  [        Allow        ]

  Allow in this chat      Always allow        <- only when the host can remember the answer (see scope_row)

Not drawn (如无必要，勿增实体): icon badge, host / mode line, Edit / Details, "waiting below" divider, top
status strip, Face ID / fingerprint, a "Show all 1 line" toggle. Nothing hides behind a long-press: the same
answers as Antigravity desktop (this time / always in this conversation / always / no, tell the agent what to do
instead) are each one tap. Typing in the composer instead = deny and tell the agent what to do (placeholder says
so). Subjects longer than 8 lines show 8 + "Show all N lines"."""
from v2common import *

PLACEHOLDER = 'Or tell the agent what to do instead…'
MAX_LINES = 8


def _code(th, lines, plat, mono=True, show=None):
    t = T[th]
    show = MAX_LINES if show is None else show
    shown = lines[:show]
    more = len(lines) - len(shown)
    txt = '\n'.join(shown)
    fs = 13 if plat == 'ios' else 14
    style = (f'{MONO}; font-size: {fs - 0.5}px;' if mono else f'font-size: {fs}px;')
    code = (f'<div style="border-radius: 14px; background: {t["code"]}; padding: 10px 12px; {style} line-height: 1.5; color: {t["body"]}; '
            f'white-space: pre-wrap; word-break: normal; overflow-wrap: anywhere">{txt}</div>')
    if more > 0:
        code += (f'<button style="align-self: flex-start; height: 32px; padding: 0 2px; font-size: 13px; font-weight: 600; color: {t["sec"]}; '
                 f'display: flex; align-items: center; gap: 4px">Show all {len(lines)} lines{ic("chev_d", 13, t["sec"], 2.4)}</button>')
    return code


def risk_line(th, text, plat):
    t = T[th]
    return (f'<div style="display: flex; align-items: flex-start; gap: 6px; font-size: {13 if plat == "ios" else 14}px; line-height: 1.4; color: {t["sec"]}">'
            f'<span style="padding-top: 1px; flex: none">{fi("warn", 13, tone(th, "amber"))}</span><span>{text}</span></div>')


def buttons(th, plat, allow='Allow', deny='Deny'):
    t = T[th]
    if plat == 'ios':
        return (f'<div role="group" aria-label="Approve or deny" style="display: flex; gap: 8px">'
                f'<button style="width: 104px; height: 50px; border-radius: 25px; {glass_in(th)}; color: {t["ink"]}; font-size: 17px; font-weight: 600; flex: none; display: flex; align-items: center; justify-content: center">{deny}</button>'
                f'<button style="flex: 1; height: 50px; border-radius: 25px; {glass_prominent(th)}; font-size: 17px; font-weight: 600; display: flex; align-items: center; justify-content: center">{allow}</button></div>')
    return (f'<div role="group" aria-label="Approve or deny" style="display: flex; gap: 8px">'
            f'<button style="width: 120px; height: 48px; border-radius: 24px; border: 1px solid rgba(255,255,255,0.16); font-size: 15px; font-weight: 500; color: {t["ink"]}; flex: none; display: flex; align-items: center; justify-content: center">{deny}</button>'
            f'<button style="flex: 1; height: 48px; border-radius: 24px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 15px; font-weight: 500; display: flex; align-items: center; justify-content: center">{allow}</button></div>')


def scope_row(th, plat, remembers=None, always=True):
    """Remembered answers, one tap each, under Deny · Allow (Allow = this time). Same answers and order as desktop:
    "Allow in this chat" (PERMISSION_SCOPE_CONVERSATION) and "Always allow" (PERMISSION_SCOPE_GLOBAL). Shown only when
    the host can remember it; "Always allow" is left out for risky asks. `remembers`: the host's pattern when it is
    broader than the subject ("go test *"), so the user sees what they agree to."""
    t = T[th]
    fs, h = (15, 44) if plat == 'ios' else (14, 40)
    fw = 600 if plat == 'ios' else 500
    btn = lambda label: (f'<button style="flex: 1 0 auto; white-space: nowrap; height: {h}px; border-radius: {h // 2}px; font-size: {fs}px; font-weight: {fw}; color: {t["ink"]}; '
                         f'display: flex; align-items: center; justify-content: center">{label}</button>')
    row = f'<div role="group" aria-label="Remember this answer" style="display: flex; gap: 8px; margin-top: -6px">{btn("Allow in this chat")}' + (btn('Always allow') if always else '') + '</div>'
    if remembers:
        row += (f'<div style="margin-top: -8px; text-align: center; font-size: 12px; color: {t["muted"]}">Remembers '
                f'<span style="{MONO}; font-size: 11.5px; color: {t["sec"]}">{remembers}</span></div>')
    return row


def tool_subject(th, plat, tool, server):
    """An MCP tool ask: the tool in mono, its server in grey on the right. Never "mcp: server_server/tool"."""
    t = T[th]
    fs = 13 if plat == 'ios' else 14
    return (f'<div style="border-radius: 14px; background: {t["code"]}; padding: 10px 12px; display: flex; align-items: baseline; gap: 10px">'
            f'<span style="flex: 1; min-width: 0; {MONO}; font-size: {fs - 0.5}px; color: {t["body"]}">{tool}</span>'
            f'<span style="flex: none; font-size: {fs - 1}px; color: {t["muted"]}">{server}</span></div>')


def _title(th, plat, title, count=''):
    t = T[th]
    if not count:
        return f'<span style="font-size: {17 if plat == "ios" else 16}px; font-weight: {600 if plat == "ios" else 500}; line-height: 1.3">{title}</span>'
    c = f'<span style="flex: none; font-size: 13px; font-weight: 400; color: {t["muted"]}">{count}</span>'
    return (f'<div style="display: flex; align-items: baseline; gap: 10px"><span style="flex: 1; min-width: 0; font-size: {17 if plat == "ios" else 16}px; '
            f'font-weight: {600 if plat == "ios" else 500}; line-height: 1.3">{title}</span>{c}</div>')


def _surface(th, plat, label, inner, bottom=None, z=3, inline=False, gap=12, quiet=False):
    """The one docked surface above the composer. Everything that waits for the user lives here, one at a time."""
    if plat == 'ios':
        surf = f'border-radius: {22 if quiet else 26}px; padding: {"6px 16px" if quiet else "16px"}; {glass(th, strong=not quiet)}'
        pos = f'position: absolute; left: 12px; right: 12px; bottom: {bottom or 90}px; z-index: {z};'
    else:
        surf = f'border-radius: {20 if quiet else 28}px; background: {"#1B1C1E" if quiet else "#222326"}; padding: {"6px 16px" if quiet else "16px"};'
        pos = f'position: absolute; left: 16px; right: 16px; bottom: {bottom or 96}px; z-index: {z};'
    if inline:
        pos = ''
    return (f'<section aria-label="{label}" style="{pos} box-sizing: border-box; display: flex; flex-direction: column; gap: {gap}px; {surf}">'
            f'{inner}</section>')


def panel(th, plat, title, lines, risk=None, mono=True, show=None, allow='Allow', bottom=None, z=3, inline=False, count='',
          scopes=False, remembers=None, always=True, subject=None):
    """The docked panel (or, inline=True, the same content without positioning for spec boards).
    count="1 of 3": several asks wait; they come one at a time, the next one slides in after an answer.
    scopes=True adds the remembered answers (scope_row); subject= replaces the code well (e.g. tool_subject)."""
    body = subject if subject is not None else _code(th, lines, plat, mono, show)
    inner = (_title(th, plat, title, count) + (risk_line(th, risk, plat) if risk else '') + body + buttons(th, plat, allow)
             + (scope_row(th, plat, remembers, always) if scopes else ''))
    return _surface(th, plat, f'Approval: {title}', inner, bottom, z, inline)


QUESTION_PLACEHOLDER = 'Or type your own answer…'


def question_panel(th, plat, title, options, sel=0, bottom=None, inline=False, count='', multi=False):
    """The agent asks a question (same surface as an approval): the question, the choices, Submit.
    No badge, no "Question pending" header, no close button, no "Something else" row: typing in the
    composer is the free answer. The agent's pick is first and pre-selected, marked "Recommended" in grey.
    multi: several answers; the third item of an option says whether it is ticked. count: "2 of 3" when the agent asks
    several questions; then Back and Next stand where Submit is."""
    t = T[th]
    fs, ss = (15, 13) if plat == 'ios' else (16, 14)
    def opt(i, name, why, rec):
        on = rec if multi else i == sel
        radio = (f'<span style="width: 20px; height: 20px; border-radius: 10px; background: {t["ink"]}; display: flex; align-items: center; justify-content: center; flex: none; margin-top: 1px">'
                 f'<span style="width: 7px; height: 7px; border-radius: 4px; background: {t["canvas"]}"></span></span>' if on else
                 f'<span style="width: 20px; height: 20px; border-radius: 10px; border: 1.6px solid {t["muted"]}; box-sizing: border-box; flex: none; margin-top: 1px"></span>')
        if multi:
            rec, box = False, 'width: 20px; height: 20px; border-radius: 6px; box-sizing: border-box; flex: none; margin-top: 1px'
            radio = (f'<span style="{box}; background: {t["ink"]}; display: flex; align-items: center; justify-content: center">{ic("check", 14, t["canvas"], 3)}</span>' if on
                     else f'<span style="{box}; border: 1.6px solid {t["muted"]}"></span>')
        tag = f'<span style="font-weight: 400; color: {t["muted"]}"> · Recommended</span>' if rec else ''
        bg = f'background: {rgba("#FFFFFF", 0.06) if th == "dark" else rgba("#0C0D10", 0.04)};' if on else ''
        return (f'<div role="{"checkbox" if multi else "radio"}" aria-checked="{str(on).lower()}" style="display: flex; align-items: flex-start; gap: 12px; padding: 10px 10px; margin: 0 -10px; border-radius: 14px; {bg}">{radio}'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="font-size: {fs}px; font-weight: 500; line-height: 1.3">{name}{tag}</span>'
                f'<span style="font-size: {ss}px; line-height: 1.4; color: {t["sec"]}">{why}</span></span></div>')
    opts = ''.join(opt(i, *o) for i, o in enumerate(options))
    if count:
        size = 'height: 50px; border-radius: 25px; font-size: 17px; font-weight: 600' if plat == 'ios' else 'height: 48px; border-radius: 24px; font-size: 15px; font-weight: 500'
        base = f'flex: 1; {size}; display: flex; align-items: center; justify-content: center; box-sizing: border-box'
        back = glass_btn(th) if plat == 'ios' else f'border: 1px solid {t["hair2"]}'
        go = glass_prominent(th) if plat == 'ios' else f'background: {t["cta_bg"]}; color: {t["cta_fg"]}'
        submit = f'<div style="display: flex; gap: 8px"><button style="{base}; flex: none; width: 104px; color: {t["ink"]}; {back}">Back</button><button style="{base}; {go}">Next</button></div>'
    elif plat == 'ios':
        submit = f'<button style="height: 50px; border-radius: 25px; {glass_prominent(th)}; font-size: 17px; font-weight: 600; display: flex; align-items: center; justify-content: center">Submit</button>'
    else:
        submit = f'<button style="height: 48px; border-radius: 24px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 15px; font-weight: 500; display: flex; align-items: center; justify-content: center">Submit</button>'
    inner = _title(th, plat, title, count) + f'<div role="{"group" if multi else "radiogroup"}" aria-label="{title}" style="display: flex; flex-direction: column; gap: 2px">{opts}</div>' + submit
    return _surface(th, plat, f'Question: {title}', inner, bottom, 3, inline)
