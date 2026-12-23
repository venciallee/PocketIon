"""Completeness pass B: everything that lives inside a conversation (iOS + Android)."""
import os
from v2_dsl import *
import v2_ios as I
import v2_android as A

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


EM, AM, CO, BL, VI, CY = (tone(th, k) for k in ('emerald', 'amber', 'coral', 'blue', 'violet', 'cyan'))
EMt, AMt, COt, BLt = (tone(th, k, True) for k in ('emerald', 'amber', 'coral', 'blue'))
CHIP_BG, CHIP_BD = 'rgba(255,255,255,0.10)', 'rgba(255,255,255,0.14)'


# ------------------------------------------------------------------ shells
def P(txt, plat):
    return f'<p style="margin: 0; font-size: {15 if plat == "ios" else 16}px; line-height: 1.45; color: {t["body"]}">{txt}</p>'


def bub(txt, plat):
    if plat == 'ios':
        return f'<div style="align-self: flex-end; max-width: 286px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px; line-height: 1.4">{txt}</div>'
    return f'<div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: #18191B; padding: 10px 14px; font-size: 16px; line-height: 1.4">{txt}</div>'


def toolrow(lead_html, title, sub, plat, trail_html='', mono=True, clock='3:02'):
    """The live step in a running turn. Process layer (v2-ds-process-weight): a spinner and the agent's own
    summary of what it does now; no raw tool call, no card, no second clock (the strip has the only one).
    `sub` is shown only for a non-tool status line (mono=False), e.g. "last update 2 min ago" when offline."""
    import v2_process as PR
    z = PR.SZ['and' if plat == 'and' else 'ios']
    if 'ion-arc' in lead_html:
        lead_html = arc(th, 12, 1.8, t['sec'])
    return (f'<div style="display: flex; flex-direction: column; flex: none"><div style="display: flex; align-items: center; gap: 8px; min-height: {z["rowh"]}px">'
            f'<span style="width: 16px; display: flex; justify-content: center; flex: none">{lead_html}</span>'
            f'<span style="flex: 1; min-width: 0; font-size: {z["title"]}px; font-weight: 500; line-height: 1.4; color: {t["sec"]}">{title}' + (f'<span style="font-weight: 400; color: {t["muted"]}">  {clock}</span>' if clock and mono else '') + f'</span>{trail_html}</div>'
            + ('' if mono else f'<div style="padding-left: 24px; font-size: {z["meta"]}px; color: {t["muted"]}">{sub}</div>') + '</div>')


def stream(items, plat, top=None, bottom=300):
    top = top or 112  # v3: no status strip above the stream
    return f'<div style="position: absolute; left: 16px; right: 16px; top: {top}px; bottom: {bottom}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'


def head(plat, kind='running', dot_tone=None, pressed=False, menu_open=False, title='Add rate limiter'):
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, title, dot_tone=dot_tone, pressed=pressed) + (I.status_strip(th, kind) if kind else '')
    more_bg = f'background: {rgba(t["ink"], 0.12)};' if menu_open else ''
    hdr = f'''<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">
      {A.icon_btn(ic('arrow_back', 24, sw=2), 'Back', 'v2-and-home.dc.html')}{A.and_title(dot_tone, pressed, title)}
      {A.icon_btn(ic('more_v', 22), 'More options', 'v2-and-chat-menu.dc.html', more_bg)}</div>'''
    strip = ''  # v3 Simple: no top status strip (see v2_ios.status_strip)
    return hdr + strip


def run_stream(plat, bottom=300, extra=()):
    return stream([P('Allowed. Running the load test against staging.', plat),
                   toolrow(arc(th, 15), 'Load testing staging at 2000 rps…', 'run_command · vegeta attack -rate=2000/s', plat)] + list(extra), plat, bottom=bottom)


def ios_composer(text, chips_html='', bottom=28, focused=True, send='send'):
    sendb = (f'<button aria-label="Send" style="width: 38px; height: 38px; border-radius: 19px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center">{ic("up", 19, sw=2.5)}</button>' if send == 'send'
             else f'<button aria-label="Stop agent" style="width: 38px; height: 38px; border-radius: 19px; {glass_in(th)}; display: flex; align-items: center; justify-content: center"><span style="width: 12px; height: 12px; border-radius: 3px; background: {CO}"></span></button>')
    chips_row = f'<div style="display: flex; gap: 6px; padding: 0 6px">{chips_html}</div>' if chips_html else ''
    return f'''<div style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; border-radius: 29px; padding: 12px 10px 10px; display: flex; flex-direction: column; gap: 8px; box-sizing: border-box; z-index: 3; {glass(th)}; {"border-color: rgba(255,255,255,0.22);" if focused else ""}">
      {chips_row}<div style="padding: 0 8px; font-size: 16px; line-height: 1.4; color: {t['ink']}">{text}</div>
      <div style="display: flex; align-items: center; gap: 6px">
        <a href="v2-ios-sheet-context.dc.html" aria-label="Add context and permissions" style="width: 38px; height: 38px; display: flex; align-items: center; justify-content: center; color: {t['ink']}">{ic('plus', 21, sw=2)}</a>
        {model_chip(th, h=36, fs=14, href='v2-ios-sheet-model.dc.html')}
        <span style="flex: 1"></span>
        {sendb}</div></div>'''


def and_composer(text, chips_html='', bottom=24, send='send'):
    sendb = (f'<button aria-label="Send" style="width: 48px; height: 48px; border-radius: 16px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center; flex: none">{ic("up", 22, sw=2.4)}</button>' if send == 'send'
             else f'<button aria-label="Stop agent" style="width: 48px; height: 48px; border-radius: 16px; background: {A_HI}; display: flex; align-items: center; justify-content: center; flex: none"><span style="width: 14px; height: 14px; border-radius: 4px; background: {CO}"></span></button>')
    chips_row = f'<div style="display: flex; gap: 8px; padding: 4px 8px 0">{chips_html}</div>' if chips_html else ''
    return f'''<div style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; display: flex; align-items: flex-end; gap: 8px">
      <div style="flex: 1; border-radius: 28px; background: {A_HI}; padding: 8px 4px 4px; display: flex; flex-direction: column; gap: 4px; box-sizing: border-box; border: 2px solid #8EB4FF">
        {chips_row}<div style="padding: 6px 12px; font-size: 16px; line-height: 1.4">{text}</div>
        <div style="display: flex; align-items: center; gap: 4px">{A.icon_btn(ic('plus', 22, sw=2), 'Add context and permissions', 'v2-and-add-context.dc.html')}{A.model_chip_m3()}<span style="flex: 1"></span></div></div>{sendb}</div>'''


def file_chip(name, key, plat):
    if plat == 'ios':
        return I.chip(th, f'{lang(key, 15, th)}<span style="{MONO}; font-size: 12.5px">{name}</span>', 'close', f'Remove {name}')
    return f'<span style="height: 32px; padding: 0 6px 0 8px; border-radius: 8px; background: #2E3033; display: flex; align-items: center; gap: 6px; font-size: 13px; {MONO}">{lang(key, 16, th)}{name}{ic("close", 16, t["sec"], 2.2)}</span>'


def popover(plat, inner, bottom, label):
    if plat == 'ios':
        return f'<div role="listbox" aria-label="{label}" style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; border-radius: 24px; padding: 6px; z-index: 4; box-sizing: border-box; {glass(th, True)}">{inner}</div>'
    return f'<div role="listbox" aria-label="{label}" style="position: absolute; left: 12px; right: 12px; bottom: {bottom}px; border-radius: 16px; padding: 8px 0; background: #2A2B2E; box-shadow: 0 6px 24px rgba(0,0,0,0.5); z-index: 4">{inner}</div>'


def pop_row(lead_html, title, sub, plat, sel=False, trail_html=''):
    if plat == 'ios':
        bg = f'background: {rgba("#FFFFFF", 0.08)};' if sel else ''
        return f'<div role="option" aria-selected="{str(sel).lower()}" style="display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 10px; border-radius: 16px; {bg}">{lead_html}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.25"><span style="font-size: 15px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 12px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail_html}</div>'
    bg = 'background: rgba(255,255,255,0.08);' if sel else ''
    return f'<div role="option" aria-selected="{str(sel).lower()}" style="display: flex; align-items: center; gap: 14px; height: 56px; padding: 0 16px; {bg}">{lead_html}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail_html}</div>'


def pop_head(txt, plat, right=''):
    pad = '6px 10px 4px' if plat == 'ios' else '4px 16px 6px'
    return f'<div style="display: flex; justify-content: space-between; padding: {pad}; font-size: 12.5px; font-weight: 600; color: {t["sec"]}"><span>{txt}</span><span style="font-weight: 400">{right}</span></div>'


def cap_icon(inner, plat):
    if plat == 'ios':
        return f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex: none">{inner}</span>'
    return f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {A_HI}; display: flex; align-items: center; justify-content: center; flex: none">{inner}</span>'


def scrim(a=0.45):
    return f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,{a}); z-index: 2"></div>'


# ================================================================== 1 · Where this runs (tap the subtitle under the title)
# Mirrors CascadeChatViewController.chatHostInfoPopoverContent / Android isHostInfoPopoverVisible:
# host + status, project + path, branch, Copy Path (+ Reconnect only when offline). No title, no rename, no link.
def info_rows(plat):
    ios = plat == 'ios'
    fs, ss = (15, 12.5) if ios else (16, 13.5)
    def r(icon_html, title, sub=None, trail_html=''):
        sb = f'<span style="font-size: {ss}px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
        return f'<div style="display: flex; align-items: center; gap: 12px; min-height: {48 if ios else 56}px; padding: 0 {12 if ios else 16}px"><span style="width: 22px; display: flex; justify-content: center; flex: none; color: {t["sec"]}">{icon_html}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: {fs}px; font-weight: {600 if ios else 500}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{sb}</span>{trail_html}</div>'
    # Status sits in the subtitle (like the code's "Online · Local Desktop"), so nothing floats between the two lines.
    online = f'<span style="display: inline-flex; align-items: center; gap: 5px"><span style="display: inline-flex; align-items: center; gap: 5px; color: {EMt}">{dot(EM, 6)}Online</span><span style="opacity: 0.6">·</span>This computer</span>'
    return (r(fi('laptop', 18, t['sec']), 'MacBook Pro', online)
            + r(fi('folder', 18, t['sec']), 'ledger-svc', f'<span style="{MONO}; font-size: {ss - 1}px">~/code/ledger-svc</span>')
            + r(ic('branch', 18, t['sec']), 'main'))


def chat_info(plat):
    if plat == 'ios':
        arrow = f'<span aria-hidden="true" style="position: absolute; left: 62px; top: -7px; width: 16px; height: 16px; transform: rotate(45deg); border-radius: 3px; background: rgba(58,60,66,0.92)"></span>'
        pop = f'''<section aria-label="Where this runs" style="position: absolute; left: 52px; width: 292px; top: 106px; z-index: 4; border-radius: 22px; padding: 6px 0; box-sizing: border-box; {glass(th, True)}">{arrow}
          {info_rows('ios')}
          <div style="height: 1px; background: {t['hair']}; margin: 4px 12px"></div>
          <button style="width: 100%; display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 12px; font-size: 15px; font-weight: 600"><span style="width: 22px; display: flex; justify-content: center">{ic('copy', 17)}</span>Copy path</button></section>'''
        return mist(th, 150) + I.nav_chat(th, pressed=True) + I.status_strip(th, 'running') + run_stream('ios', 120) + I.composer_running(th) + pop
    pop = f'''<section aria-label="Where this runs" style="position: absolute; left: 52px; width: 296px; top: 100px; z-index: 4; border-radius: 16px; padding: 8px 0; background: #2B2C2F; box-shadow: 0 6px 24px rgba(0,0,0,0.5)">
      {info_rows('and')}
      <div style="height: 1px; background: rgba(255,255,255,0.10); margin: 4px 0"></div>
      <button style="width: 100%; display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 16px; font-size: 15px; font-weight: 500"><span style="width: 22px; display: flex; justify-content: center">{ic('copy', 18)}</span>Copy path</button></section>'''
    return head('and', 'running', pressed=True) + run_stream('and', 120) + A.input_bar('Queue for after this turn…', running=True) + pop


B({'id': 'chat-info', 'name': 'Where this runs (subtitle tap)', 'custom': chat_info})


# ================================================================== 1b · ••• conversation menu (top-right)
# Code: Sync Latest Messages · Rename · Pin · Archive · Copy ID. v3: Artifacts (+128 −14) moved here from the nav.
# v2 adds Fork (fork from the latest finished step: Current Folder / New Git Worktree — same targets as the message Fork menu).
# No "Copy link": a conversation has no shareable URL (antigravity://cascade/<id> only opens on this device).
MENU = [('diff', 'Artifacts', 'diff'), None, ('edit', 'Rename', ''), ('branch', 'Fork', 'chev'), ('pin', 'Pin', ''), ('folder', 'Archive', ''), None, ('retry', 'Sync latest messages', ''), ('copy', 'Copy ID', '')]


def chat_menu(plat):
    ios = plat == 'ios'
    items = ''
    for m in MENU:
        if m is None:
            items += (f'<div style="height: 8px; background: rgba(0,0,0,0.18); margin: 4px -6px"></div>' if ios else '<div style="height: 1px; background: rgba(255,255,255,0.10); margin: 8px 0"></div>')
            continue
        g, n, tr = m
        chev = ic('chev_r', 15 if ios else 18, t['sec'], 2.4) if tr else ''
        if tr == 'diff':  # Artifacts: the diff count is the trailing detail, the row opens the Artifacts sheet
            chev = (f'<span style="{MONO}; font-size: 13px; white-space: nowrap"><span style="color: {EMt}">+128</span> <span style="color: {COt}">−14</span></span>'
                    + ic('chev_r', 15 if ios else 18, t['sec'], 2.4))
        if ios:
            items += f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 12px; border-radius: 14px; font-size: 16px; box-sizing: border-box"><span style="width: 22px; display: flex; justify-content: center">{ic(g, 18)}</span><span style="flex: 1; text-align: left">{n}</span>{chev}</button>'
        else:
            items += f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 16px; font-size: 15px; box-sizing: border-box"><span style="width: 24px; display: flex; justify-content: center; color: {t["sec"]}">{ic(g, 20)}</span><span style="flex: 1; text-align: left">{n}</span>{chev}</button>'
    if ios:
        ring = f'<span aria-hidden="true" style="position: absolute; right: 12px; top: 56px; width: 44px; height: 44px; border-radius: 22px; background: {rgba(t["ink"], 0.14)}; z-index: 4"></span>'
        menu = f'<section role="menu" aria-label="Conversation options" style="position: absolute; right: 12px; width: 248px; top: 108px; z-index: 5; border-radius: 24px; padding: 6px; box-sizing: border-box; {glass(th, True)}">{items}</section>'
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, 'running') + run_stream('ios', 120) + I.composer_running(th) + ring + menu
    menu = f'<section role="menu" aria-label="Conversation options" style="position: absolute; right: 12px; width: 236px; top: 96px; z-index: 5; border-radius: 16px; padding: 8px 0; background: #2B2C2F; box-shadow: 0 6px 24px rgba(0,0,0,0.5)">{items}</section>'
    return head('and', 'running', menu_open=True) + run_stream('and', 120) + A.input_bar('Queue for after this turn…', running=True) + menu


B({'id': 'chat-menu', 'name': 'Conversation options (•••)', 'custom': chat_menu})


# ================================================================== 2 · Long command: collapsed / expanded
LONG_CMD = [
    'docker run --rm --network host \\', '  -v "$PWD/loadtest:/work" -w /work \\', '  -e TARGET=https://staging.ledger.internal \\',
    '  -e TENANTS=acme,globex,initech,umbrella \\', '  ghcr.io/acme/vegeta:12.12 \\', '  sh -c \'for t in $TENANTS; do', '    echo "POST $TARGET/transfers" |',
    '      vegeta attack -rate=2000/s -duration=30s \\', '        -header "X-Tenant: $t" |', '      vegeta report -type=hist[0,2ms,5ms,10ms];',
    '  done\' && rm -rf ./loadtest/tmp', '# 4 tenants × 60k requests']


def cmd_block(lines, n_show, plat, expanded):
    shown = lines if expanded else lines[:n_show]
    hidden = len(lines) - n_show
    flag = lambda l: l.replace('rm -rf', f'<mark style="background: {rgba(CO, 0.22)}; color: {COt}; border-radius: 3px; padding: 0 2px">rm -rf</mark>').replace('--network host', f'<mark style="background: {rgba(AM, 0.2)}; color: {AMt}; border-radius: 3px; padding: 0 2px">--network host</mark>')
    code = '\n'.join(flag(l) for l in shown)
    fade = '' if expanded else f'<span aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 56px; border-radius: 0 0 14px 14px; background: linear-gradient(180deg, rgba(11,12,14,0), {t["code"]} 70%)"></span>'
    maxh = 'max-height: 320px; overflow: hidden;' if expanded else ''
    toggle = (f'<button aria-expanded="{str(expanded).lower()}" style="position: absolute; left: 50%; bottom: 8px; transform: translateX(-50%); display: flex; align-items: center; gap: 6px; height: 30px; padding: 0 12px; border-radius: 15px; background: {"rgba(40,41,44,0.92)"}; border: 1px solid {CHIP_BD}; font-size: 12.5px; font-weight: 600; white-space: nowrap; z-index: 2">{ic("chev_u" if expanded else "chev_d", 14, sw=2.4)}{"Collapse" if expanded else f"Show all {len(lines)} lines"}</button>')
    risk = f'<span style="display: flex; align-items: center; gap: 6px; font-size: 12.5px; color: {t["sec"]}">{fi("warn", 13, AM)}Contains <b style="color: {COt}; {MONO}; font-size: 12px">rm -rf</b> and <b style="color: {AMt}; {MONO}; font-size: 12px">--network host</b></span>'
    scroll = f'<span aria-hidden="true" style="position: absolute; right: 4px; top: 40px; width: 3px; height: 90px; border-radius: 2px; background: rgba(255,255,255,0.3)"></span>' if expanded else ''
    pad_b = 'padding-bottom: 44px;' if expanded else 'padding-bottom: 30px;'
    return f'''{risk}<div style="position: relative; border-radius: 14px; background: {t['code']}; border: 1px solid {t['hair']}; {maxh}"><code style="display: block; {MONO}; font-size: 12px; line-height: 1.55; color: {t['body']}; padding: 10px 12px; {pad_b} white-space: pre; overflow: hidden">{code}</code>{fade}{scroll}{toggle}</div>'''


def approval_long(expanded):
    """A long command: the panel shows 8 lines + "Show all 12 lines"; opened, all of them (panel grows up to the nav,
    then scrolls inside the code well). Risky parts are named in one line above the code."""
    import v2_approval as AP
    risk = 'Uses --network host and deletes ./loadtest/tmp'
    def f(plat):
        show = len(LONG_CMD) if expanded else AP.MAX_LINES
        dock = AP.panel(th, plat, 'Run this command?', LONG_CMD, risk=risk, show=show)
        if plat == 'ios':
            s_items = [bub('Run the load test for all four tenants, then clean up.', 'ios'), P('Here’s the script. It runs each tenant for 30 s and deletes the temp folder after.', 'ios')]
            return mist(th, 150) + I.nav_chat(th) + stream(s_items, 'ios', top=112, bottom=(700 if expanded else 560)) + (scrim(0.3) if expanded else '') + dock + I.composer_running(th, AP.PLACEHOLDER)
        return head('and', None) + stream([bub('Run the load test for all four tenants, then clean up.', 'and')], 'and', top=112, bottom=(760 if expanded else 620)) + (scrim(0.3) if expanded else '') + dock + A.input_bar(AP.PLACEHOLDER)
    return f


B({'id': 'approval-long', 'name': 'Long command · collapsed', 'custom': approval_long(False)})
B({'id': 'approval-long-open', 'name': 'Long command · expanded', 'custom': approval_long(True)})


# ================================================================== 3 · Command, full screen (read-only)
CMD_OUT = ['acme      60000 req  100.00%  p99 3.8ms', 'globex    60000 req  100.00%  p99 4.1ms',
           'initech   60000 req   99.98%  p99 4.6ms', 'umbrella  60000 req  100.00%  p99 3.9ms']


def command_detail(plat):
    """Opened from a ran command's "Full screen": the step sentence, the whole command wrapped, the output.
    Read-only, one action (Copy). Approving never happens here: the approval panel already shows the whole
    command, so there is no "details" step, no host / reason cards, no Face ID."""
    ios = plat == 'ios'
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=36, nested=True) if ios else A.icon_btn(ic('close', 22, sw=2), 'Close')
    head_ = (f'<div style="display: flex; align-items: flex-start; gap: 12px"><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px">'
             f'<span style="font-size: {17 if ios else 20}px; font-weight: {600 if ios else 400}; line-height: 1.3">Ran the load test for all four tenants</span>'
             f'<span style="font-size: 13px; color: {t["sec"]}">Finished in 2m 4s</span></span>{close}</div>')
    code = (f'<div style="border-radius: 14px; background: {t["code"]}; padding: 10px 12px; {MONO}; font-size: 12px; line-height: 1.55; color: {t["body"]}; '
            f'white-space: pre-wrap; overflow-wrap: anywhere">' + '\n'.join(LONG_CMD) + '</div>')
    out = (f'<div style="padding: 0 2px; {MONO}; font-size: 11px; line-height: 1.6; color: {t["sec"]}; white-space: pre; overflow: hidden">' + '\n'.join(CMD_OUT) + '</div>')
    copy = (f'<div style="margin-top: auto; display: flex">{btn("Copy", "tonal", plat, h=50 if ios else 48, fs=15, grow=True)}</div>')
    inner = head_ + code + out + copy
    if ios:
        return ios_page_behind(th, 'chat') + ios_sheet_shell(64, inner, 'Command')
    return head('and', None) + run_stream('and', 120) + scrim(0.4) + and_sheet_shell(48, inner, 'Command')


# ================================================================== 4 · Android drawer + typing (iOS boards already exist)
def and_drawer(plat):
    """Everything starts at 28, a conversation's text at 64; rows are 48 with 2 between."""
    def nav(tn, g, label, count):
        return f'<a href="#" style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 16px; border-radius: 28px; text-decoration: none; color: {t["ink"]}">{fi(g, 22, tone(th, tn))}<span style="flex: 1; font-size: 15px; font-weight: 600">{label}</span><span style="font-size: 13px; color: {t["sec"]}">{count}</span></a>'

    def conv(title, trail, active=False, unread=False, inset=52):
        bg = 'background: #2E3545; color: #D6E3FF;' if active else f'color: {t["ink"] if unread else t["body"]};'
        return f'<a href="v2-and-chat.dc.html" style="display: flex; align-items: center; gap: 10px; height: 48px; padding: 0 16px 0 {inset}px; border-radius: 24px; text-decoration: none; {bg}"><span style="flex: 1; min-width: 0; font-size: 15px; {"font-weight: 500; " if unread else ""}white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{trail}</a>'
    act = lambda g, label, size=20: A.icon_btn(ic(g, size, t['sec']), label)
    ago = lambda x: f'<span style="font-size: 12.5px; color: {t["sec"]}">{x}</span>'
    # A project shows where it runs (a computer or the cloud), folds, and takes a new conversation.
    proj = lambda n, g, c: f'<div style="display: flex; align-items: center; height: 48px; padding: 0 4px 0 16px; font-size: 16px; font-weight: 500; color: {t["ink"]}">{fi(g, 20, c)}<span style="flex: 1; padding-left: 12px">{n}</span>{act("chev_d", "Fold " + n, 18)}{act("plus", "New conversation in " + n)}</div>'
    sect = lambda n, acts: f'<div style="display: flex; align-items: center; height: 48px; padding: 0 4px 0 16px; font-size: 14px; font-weight: 600; color: {t["sec"]}"><span style="flex: 1">{n}</span>{acts}</div>'
    return f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.55)"></div>
      <nav aria-label="Navigation drawer" style="position: absolute; left: 0; top: 0; bottom: 0; width: 336px; background: {A_CONT}; border-radius: 0 28px 28px 0; padding: 48px 12px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 2px">
        <div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 8px 0 16px">{app_icon(th, 32, 9)}<span style="flex: 1; font-size: 22px">PocketIon</span>{A.icon_btn(ic('search', 22), 'Search')}</div>
        <button style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 20px; margin: 6px 4px 10px; border-radius: 16px; background: {A_HI}; font-size: 15px; font-weight: 600; width: fit-content">{ic('edit', 20, sw=2)}New conversation</button>
        {nav('violet', 'clock', 'Automations', '4')}{nav('cyan', 'puzzle', 'Rules & skills', '9')}
        <div style="height: 1px; background: {A_OUT}; margin: 6px 16px 2px; flex: none"></div>
        {sect('Pinned', act('chev_d', 'Fold Pinned', 18))}
        {conv('Release checklist v2.3', ago('1h'), inset=16)}
        {sect('Projects', act('filter', 'Display options') + act('plus', 'New project'))}
        {proj('ledger-svc', 'laptop', t["sec"])}
        {conv('Add rate limiter to /transfers', ring(18, 4/7, SILVER, TRK, dot_color=AM), active=True, unread=True)}
        {conv('Fix flaky TestSettlementBatch', dot(EM, 8), unread=True)}
        {conv('Upgrade to Go 1.25', ago('4h'))}
        {conv('Idempotency keys for payouts', ago('1d'))}
        {proj('acme/web-console', 'cloud', BL)}
        {conv('Dark mode for settings page', ring(18, 2/5, SILVER, TRK))}
        <div style="margin-top: auto; display: flex; align-items: center; gap: 12px; height: 56px; flex: none; padding: 0 8px 0 16px; border-radius: 28px">{dot(EM, 9)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">All Hosts</span><span style="font-size: 12.5px; color: {t['sec']}">Online · Desktop</span></span>{A.icon_btn(fi('gear', 22, t['sec']), 'Settings')}</div>
      </nav>'''


B({'id': 'drawer', 'name': 'Navigation drawer', 'plats': ('and',), 'custom': and_drawer})


def and_typing(plat):
    """Typing while the agent runs: Send queues the message (it goes out when the turn ends, like desktop).
    Long-press Send = send now. No "Send while running" menu with three choices."""
    return head('and', 'running') + run_stream('and', 210) + and_composer('Use 1000/s instead — staging is smaller than prod.', file_chip('ratelimit.go', 'go', 'and'))


B({'id': 'typing', 'name': 'Composer while running', 'plats': ('and',), 'custom': and_typing})


# ================================================================== 5 · @ mention & / slash autocomplete
def mention(plat):
    files = [('go', 'ratelimit.go', 'internal/middleware/', True), ('go', 'ratelimit_test.go', 'internal/middleware/', False),
             ('yaml', 'ratelimits.yaml', 'config/', False), ('md', 'rate-limiting.md', 'docs/adr/', False)]
    rows = ''.join(pop_row(cap_icon(lang(k, 18 if plat == 'ios' else 20, th), plat), f'<span style="{MONO}; font-size: {14 if plat == "ios" else 15}px">{n.replace("rate", "<b>rate</b>", 1)}</span>', d, plat, sel) for k, n, d, sel in files)
    rows += pop_row(cap_icon(fi('folder', 16 if plat == 'ios' else 20, t['sec']), plat), f'<span style="{MONO}; font-size: 14px">ratelimit/</span>', 'folder · 3 files', plat, trail_html=trail('chev', plat))
    inner = pop_head('Files matching “rate”', plat, '↑↓ · return') + rows
    text = f'Also check <span style="color: {BLt}; background: {rgba(BL, 0.14)}; border-radius: 6px; padding: 0 3px">@rate</span><span style="display: inline-block; width: 2px; height: 19px; background: {BLt}; vertical-align: -3px"></span>'
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, 'running') + run_stream('ios', 160, [P('Wiring the limiter into <code style="font-family: JetBrains Mono, monospace; font-size: 13px">router/transfers.go</code> next.', 'ios')]) + popover('ios', inner, 126, 'File suggestions') + ios_composer(text)
    return head('and', 'running') + run_stream('and', 520) + popover('and', inner, 134, 'File suggestions') + and_composer(text)


def slash(plat):
    """One list: commands first, then skills. Each row says its kind on the right, so there are no section titles."""
    cmds = [('map', 'blue', '/plan', 'Explore first, then draft a reviewable plan', 'Command', True), ('flag', 'amber', '/goal', 'Keep working until the goal is verified', 'Command', False),
            ('clock', 'amber', '/schedule', 'Wake this conversation later', 'Command', False), ('clock', 'amber', '/automation', 'Set up a recurring automation', 'Command', False),
            ('chat', 'violet', '/btw', 'Side question in a read-only fork', 'Command', False),
            ('sparkle', 'cyan', '/go-testing', 'Table-driven tests with -race', 'Skill', False), ('sparkle', 'cyan', '/api-review', 'Check handlers against API rules', 'Skill', False)]
    kind = lambda k: f'<span style="flex: none; font-size: 13px; color: {t["muted"]}">{k}</span>'
    rows = pop_head('Commands and skills', plat) + ''.join(pop_row(lead(('badge', tn, g), plat), f'<span style="{MONO}; font-size: {14 if plat == "ios" else 15}px">{n}</span>', d, plat, sel, kind(k)) for g, tn, n, d, k, sel in cmds)
    text = f'<span style="color: {BLt}">/</span><span style="display: inline-block; width: 2px; height: 19px; background: {BLt}; vertical-align: -3px"></span>'
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, None) + stream([bub('Add a token-bucket limiter to POST /transfers.', 'ios'), P('Done — 4 files changed, 42 tests pass. Want me to open a PR?', 'ios'), toolrow(fi('check', 16, EM), 'Tests', 'go test ./internal/... · 42 passed', 'ios')], 'ios', top=120, bottom=516) + popover('ios', rows, 126, 'Slash commands') + ios_composer(text)
    return head('and', None) + popover('and', rows, 134, 'Slash commands') + and_composer(text)


B({'id': 'mention', 'name': '@ file mention', 'custom': mention})
B({'id': 'slash', 'name': '/ commands', 'custom': slash})


# ================================================================== 6 · Voice input
def wave(n=44, color=None, h=36):
    import math
    color = color or t['ink']
    bars = []
    for i in range(n):
        a = abs(math.sin(i * 0.55) * math.cos(i * 0.17)) * 0.85 + 0.12
        if i > n - 8:
            a *= 0.35
        bars.append(f'<span style="width: 3px; height: {max(4, a * h):.0f}px; border-radius: 2px; background: {color}; opacity: {0.45 if i > n - 8 else 1}"></span>')
    return f'<div aria-hidden="true" style="flex: 1; min-width: 0; display: flex; align-items: center; gap: 3px; height: {h}px; overflow: hidden">{"".join(bars)}</div>'


def voice(plat):
    transcript = f'Use one thousand per second instead, staging is smaller than <span style="color: {t["sec"]}">prod and</span><span style="display: inline-block; width: 2px; height: 19px; background: {t["ink"]}; vertical-align: -3px; margin-left: 1px"></span>'
    if plat == 'ios':
        bar = f'''<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; border-radius: 30px; padding: 12px 10px 10px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; z-index: 3; {glass(th)}; border-color: rgba(255,255,255,0.22)">
          <div style="padding: 0 10px; font-size: 16px; line-height: 1.4">{transcript}</div>
          <div style="display: flex; align-items: center; gap: 10px">
            <button aria-label="Cancel recording" style="width: 40px; height: 40px; border-radius: 20px; background: {CHIP_BG}; display: flex; align-items: center; justify-content: center">{ic('close', 17, sw=2.4)}</button>
            {wave(30)}<span style="{MONO}; font-size: 13px; color: {t['sec']}; flex: none; margin-right: 2px">0:07</span>
            <button aria-label="Stop and keep text" style="width: 40px; height: 40px; border-radius: 20px; {glass_prominent(th)}; display: flex; align-items: center; justify-content: center"><span style="width: 12px; height: 12px; border-radius: 3px; background: {t['cta_fg']}"></span></button></div></div>
          <div style="position: absolute; left: 0; right: 0; bottom: 178px; text-align: center; font-size: 12.5px; color: {t['sec']}; z-index: 3">On-device dictation · tap ■ to edit before sending</div>'''
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, 'running') + run_stream('ios', 220) + bar
    bar = f'''<div style="position: absolute; left: 12px; right: 12px; bottom: 24px; border-radius: 28px; background: {A_HI}; border: 2px solid #8EB4FF; padding: 12px 8px 8px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box">
      <div style="padding: 0 10px; font-size: 16px; line-height: 1.4">{transcript}</div>
      <div style="display: flex; align-items: center; gap: 12px">{A.icon_btn(ic('close', 22, sw=2), 'Cancel recording')}{wave(40, '#8EB4FF')}<span style="{MONO}; font-size: 13px; color: {t['sec']}">0:07</span>
      <button aria-label="Stop and keep text" style="width: 48px; height: 48px; border-radius: 16px; background: {t['cta_bg']}; display: flex; align-items: center; justify-content: center"><span style="width: 14px; height: 14px; border-radius: 4px; background: {t['cta_fg']}"></span></button></div></div>'''
    return head('and', 'running') + run_stream('and', 220) + bar


B({'id': 'voice', 'name': 'Voice input', 'custom': voice})


# ================================================================== 7 · Queued messages
QUEUE = ['Use 1000/s instead — staging is smaller than prod.', 'Then rerun go test with -race.', 'Open the PR when tests pass.']


def queued_bubble(txt, plat):
    """A message typed while the agent runs: your own bubble, at the end of the chat, dimmed until it is sent.
    Long-press (or tap) it: Edit · Unsend (see queued_menu)."""
    return bub(txt, plat).replace('align-self: flex-end; ', 'align-self: flex-end; opacity: 0.58; ', 1)


def queued_caption(plat, text='Sends after this turn', send_now=True):
    """One caption under the last queued bubble, however many there are. "Send now" sends all of them now
    (hidden while one is being edited: the queue waits for the edit)."""
    fs = 12 if plat == 'ios' else 13
    btn_ = (f'<span style="opacity: 0.6">·</span><button style="font-size: {fs}px; font-weight: 600; color: {t["ink"]}">Send now</button>' if send_now else '')
    return (f'<div style="align-self: flex-end; margin-top: -6px; display: flex; gap: 6px; font-size: {fs}px; color: {t["sec"]}">'
            f'<span>{text}</span>{btn_}</div>')


def queued(plat):
    """Several queued messages: each its own dimmed bubble, in order, fully readable — no stack, no
    "N waiting" pill to expand, no panel, no counter, no reorder. One caption under the last."""
    items = [P('Allowed. Running the load test against staging.', plat),
             toolrow(arc(th, 15), 'Load testing staging at 2000 rps…', '', plat)]
    items += [queued_bubble(x, plat) for x in QUEUE] + [queued_caption(plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', bottom=96) + I.composer_running(th)
    return head('and', 'running') + stream(items, 'and', bottom=100) + A.input_bar('Queue for after this turn…', running=True)


B({'id': 'queued', 'name': 'Queued messages', 'custom': queued})


# ------------------------------------------------------------------ queued message: long-press · edit · unsend
def q_menu(plat, items):
    """The message menu of a queued bubble (long-press, or tap): only what makes sense for an unsent message."""
    ios = plat == 'ios'
    rows = ''
    for g, n, red in items:
        col = tone(th, 'coral', True) if red else t['ink']
        if ios:
            rows += (f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 14px; font-size: 16px; color: {col}; box-sizing: border-box">'
                     f'<span style="flex: 1; text-align: left">{n}</span>{ic(g, 18, col)}</button>')
        else:
            rows += (f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 16px; font-size: 16px; color: {col}; box-sizing: border-box">'
                     f'<span style="width: 24px; display: flex; justify-content: center">{ic(g, 20, col)}</span><span style="flex: 1; text-align: left">{n}</span></button>')
    if ios:
        return f'<section role="menu" aria-label="Queued message" style="width: 236px; border-radius: 18px; padding: 4px 0; box-sizing: border-box; {glass(th, True)}">{rows}</section>'
    return f'<section role="menu" aria-label="Queued message" style="width: 220px; border-radius: 16px; padding: 8px 0; background: #2B2C2F; box-shadow: 0 6px 24px rgba(0,0,0,0.5)">{rows}</section>'


Q_MENU = [('edit', 'Edit', False), ('undo', 'Unsend', True)]
Q_EDITED = 'Then rerun go test with -race -count=3.'


def queued_menu(plat):
    """Long-press (or tap) a dimmed bubble: the bubble lifts, the rest blurs, two actions: Edit · Unsend.
    "Send now" is not here: it is a queue action and lives in the caption under the last bubble."""
    ios = plat == 'ios'
    items = [P('Allowed. Running the load test against staging.', plat), toolrow(arc(th, 15), 'Load testing staging at 2000 rps…', '', plat),
             queued_bubble(QUEUE[0], plat), queued_bubble(QUEUE[1], plat), queued_bubble(QUEUE[2], plat), queued_caption(plat)]
    lifted = bub(QUEUE[1], plat).replace('align-self: flex-end; ', 'align-self: flex-end; transform: scale(1.03); box-shadow: 0 12px 32px rgba(0,0,0,0.5); ', 1)
    if ios:
        veil = f'<div aria-hidden="true" style="position: absolute; inset: 0; z-index: 4; background: rgba(0,0,0,0.35); backdrop-filter: blur(14px); -webkit-backdrop-filter: blur(14px)"></div>'
        group = f'<div style="position: absolute; right: 16px; left: 16px; bottom: 168px; z-index: 5; display: flex; flex-direction: column; align-items: flex-end; gap: 10px">{q_menu(plat, Q_MENU)}{lifted}</div>'
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', bottom=96) + I.composer_running(th) + veil + group
    veil = f'<div aria-hidden="true" style="position: absolute; inset: 0; z-index: 4; background: rgba(0,0,0,0.4)"></div>'
    group = f'<div style="position: absolute; right: 16px; left: 16px; bottom: 120px; z-index: 5; display: flex; flex-direction: column; align-items: flex-end; gap: 6px">{lifted}{q_menu(plat, Q_MENU)}</div>'
    return head('and', 'running') + stream(items, 'and', bottom=100) + A.input_bar('Queue for after this turn…', running=True) + veil + group


def edit_bar(plat):
    fs = 13 if plat == 'ios' else 14
    return (f'<div style="flex: 1; display: flex; align-items: center; gap: 8px; height: 28px; font-size: {fs}px; color: {t["sec"]}">{ic("edit", 14, t["sec"])}'
            f'<span style="flex: 1">Editing queued message</span><button aria-label="Cancel editing" style="width: 28px; height: 28px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("close", 15, t["sec"], 2.2)}</button></div>')


def editing_bubble(txt, plat):
    return bub(txt, plat).replace('align-self: flex-end; ', f'align-self: flex-end; opacity: 0.85; box-shadow: 0 0 0 1.5px {rgba(t["ink"], 0.55)}; ', 1)


def queued_edit(plat):
    """Edit in place: the bubble keeps its slot (outlined), the composer holds its text under "Editing queued
    message ✕", ✓ saves it back into the same slot. The queue waits while you edit; empty + ✓ = Unsend."""
    items = [P('Allowed. Running the load test against staging.', plat), toolrow(arc(th, 15), 'Load testing staging at 2000 rps…', '', plat),
             queued_bubble(QUEUE[0], plat), editing_bubble(QUEUE[1], plat), queued_bubble(QUEUE[2], plat), queued_caption(plat, 'Waits for your edit', send_now=False)]
    if plat == 'ios':
        comp = ios_composer(Q_EDITED, edit_bar('ios')).replace(f'{ic("up", 19, sw=2.5)}', f'{ic("check", 19, sw=2.5)}').replace('aria-label="Send"', 'aria-label="Save"')
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', bottom=200) + comp
    comp = and_composer(Q_EDITED, edit_bar('and')).replace(f'{ic("up", 22, sw=2.4)}', f'{ic("check", 22, sw=2.4)}').replace('aria-label="Send"', 'aria-label="Save"')
    return head('and', 'running') + stream(items, 'and', bottom=210) + comp


def unsent_line(plat):
    """Left in the slot of an unsent message until the turn ends (nothing of it is sent). Like 撤回 · 重新编辑."""
    fs = 12 if plat == 'ios' else 13
    return (f'<div role="status" style="align-self: flex-end; display: flex; gap: 6px; font-size: {fs}px; color: {t["sec"]}">'
            f'<span>Unsent</span><span style="opacity: 0.6">·</span><button style="font-size: {fs}px; font-weight: 600; color: {t["ink"]}">Re-edit</button></div>')


def queued_unsent(plat):
    items = [P('Allowed. Running the load test against staging.', plat), toolrow(arc(th, 15), 'Load testing staging at 2000 rps…', '', plat),
             queued_bubble(QUEUE[0], plat), unsent_line(plat), queued_bubble(QUEUE[2], plat), queued_caption(plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', bottom=96) + I.composer_running(th)
    return head('and', 'running') + stream(items, 'and', bottom=100) + A.input_bar('Queue for after this turn…', running=True)


B({'id': 'queued-menu', 'name': 'Queued message · long-press', 'custom': queued_menu})
B({'id': 'queued-edit', 'name': 'Queued message · edit in place', 'custom': queued_edit})
B({'id': 'queued-unsent', 'name': 'Queued message · unsent', 'custom': queued_unsent})


# ================================================================== 8 · Agent asks a structured question
ASK_OPTS = [('Account freeze / unfreeze', '', True), ('Limit changes', '', True), ('Manual ledger adjustments', '', True), ('Role &amp; permission changes', '', False)]


def sheet_head(plat, tn, glyph, title, sub, right=''):
    ios = plat == 'ios'
    lead_ = badge(th, tn, glyph, 40, 40, 18) if ios else A.lead_box(fi(glyph, 20, tone(th, tn, True)), rgba(tone(th, tn), 0.16))
    return f'<div style="display: flex; align-items: center; gap: 12px">{lead_}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: {17 if ios else 20}px; font-weight: {600 if ios else 400}">{title}</span><span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{right}</div>'


def ios_sheet_shell(top, inner, label):
    return (f'<section aria-label="{label}" style="position: absolute; left: 8px; right: 8px; bottom: 8px; top: {top}px; z-index: 4; border-radius: 44px; padding: 8px 18px 22px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; {lg_sheet(th)}">'
            f'<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: rgba(255,255,255,0.28)"></span>{inner}</section>')


def and_sheet_shell(top, inner, label):
    return (f'<section aria-label="{label}" style="position: absolute; left: 0; right: 0; bottom: 0; top: {top}px; z-index: 4; border-radius: 28px 28px 0 0; background: #1E1F22; padding: 10px 16px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px">'
            f'<span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.3)"></span>{inner}</section>')


def ask_question(plat):
    """A question from the agent is the same docked surface as an approval: question, choices, one button (Submit; with
    several questions Back and Next, and a quiet "2 of 3" beside the question). Answers already given stay in the turn.
    The free answer is the composer ("Or type your own answer…"). No sheet, badge, close button or header."""
    import v2_approval as AP
    title = 'Audit log for admin actions'
    panel = AP.question_panel(th, plat, 'Which admin actions should be audited?', ASK_OPTS, count='2 of 3', multi=True)
    done = (f'<div style="align-self: flex-start; display: flex; align-items: center; gap: 8px; height: 34px; padding: 0 14px 0 11px; border-radius: 17px; border: 1px solid {t["hair2"]}; background: {t["card"]}; font-size: 13px; color: {t["ink"]}; white-space: nowrap">'
            f'{ic("check", 15, tone(th, "emerald"), 2.4)}Storage: Dedicated audit_events Postgres table</div>')
    items = [bub(f'<span style="color: {BLt}">/plan</span> Add an audit log for admin actions', plat),
             P('Before I draft the plan I need three decisions. Tap to answer — or type your own answer below.', plat), done]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, title) + stream(items, 'ios', bottom=440) + panel + I.composer_running(th, AP.QUESTION_PLACEHOLDER)
    return head('and', None, title=title) + stream(items, 'and', bottom=426) + panel + A.input_bar(AP.QUESTION_PLACEHOLDER)


B({'id': 'ask-question', 'name': 'Agent question', 'custom': ask_question})
B({'id': 'command-detail', 'name': 'Command · full screen', 'custom': command_detail})


# ================================================================== 9 · Image preview
def image_preview(plat):
    chart = ''.join(f'<span style="flex: 1; height: {h}%; border-radius: 3px 3px 0 0; background: {"#8EB4FF" if i == 6 else "rgba(255,255,255,0.28)"}"></span>' for i, h in enumerate([18, 30, 46, 62, 74, 66, 92, 58, 40, 26, 14]))
    img = f'''<div role="img" aria-label="Screenshot: p99 latency histogram" style="position: absolute; left: 0; right: 0; top: 230px; height: 330px; background: #F4F5F7; display: flex; flex-direction: column; padding: 18px; box-sizing: border-box; gap: 10px">
      <span style="font-size: 13px; font-weight: 700; color: #0C0D10">p99 latency · /transfers · 2000 rps</span><div style="flex: 1; display: flex; align-items: flex-end; gap: 6px; border-bottom: 1px solid #C9CCD2; padding: 0 6px"></div></div>'''
    img = img.replace('padding: 0 6px"></div>', f'padding: 0 6px">' + chart.replace('rgba(255,255,255,0.28)', '#C9CCD2') + '</div>')
    top = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; display: flex; justify-content: space-between">{gbtn(th, ic("close", 18, sw=2.4), "Close")}<span style="display: flex; gap: 8px">{gbtn(th, ic("share", 19), "Share")}{gbtn(th, ic("more", 20), "More")}</span></div>'
           if plat == 'ios' else f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<span style="flex: 1; font-size: 18px">load-test-p99.png</span>{A.icon_btn(fi("share_and", 22), "Share")}{A.icon_btn(ic("more_v", 22), "More")}</div>')
    cap = f'<div style="position: absolute; left: 16px; right: 16px; bottom: 40px; display: flex; flex-direction: column; gap: 6px; align-items: center; text-align: center"><span style="font-size: 15px; font-weight: 600">load-test-p99.png</span><span style="font-size: 13px; color: {t["sec"]}">1284 × 720 · from step 5 · pinch to zoom, swipe down to close</span><span style="display: flex; gap: 6px; margin-top: 8px">{dot(t["ink"], 7)}{dot(t["muted"], 7)}{dot(t["muted"], 7)}</span></div>'
    return '<div style="position: absolute; inset: 0; background: #000"></div>' + img + top + cap


B({'id': 'image-preview', 'name': 'Image preview', 'custom': image_preview})


# ================================================================== 10 · Activity center (Tasks / Swarm)
# v3: this conversation's background tasks (long commands the agent left running, e.g. watching CI).
# Opened from the line "2 tasks running ›" at the end of the turn; never shown as spinner rows in the steps.
BG = [('Watching the iOS CI run', '3m', True), ('Watching the Android CI run', '3m', True), ('Watched the Go CI run', 'Passed · 4m', False)]


def bg_row(plat, ttl, sub, running, href='#'):
    ios = plat == 'ios'
    lead = arc(th, 16) if running else ic('check', 16, t['muted'], 2.4)
    if ios:
        return (f'<a href="{href}" style="display: flex; align-items: center; gap: 12px; min-height: 56px; padding: 0 14px 0 16px; text-decoration: none">'
                f'<span style="width: 22px; display: flex; justify-content: center; flex: none">{lead}</span>'
                f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600; color: {t["ink"] if running else t["sec"]}">{ttl}</span>'
                f'<span style="font-size: 13px; color: {t["sec"]}">{sub}</span></span>{ic("chev_r", 16, t["muted"], 2.2)}</a>')
    return (f'<a href="{href}" style="display: flex; align-items: center; gap: 16px; min-height: 64px; padding: 0 16px; text-decoration: none; color: {t["ink"]}">'
            f'<span style="width: 24px; display: flex; justify-content: center; flex: none">{lead}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; color: {t["ink"] if running else t["sec"]}">{ttl}</span>'
            f'<span style="font-size: 14px; color: {t["sec"]}">{sub}</span></span>{ic("chev_r", 20, t["sec"], 2)}</a>')


def bg_tasks(plat):
    """Tasks sheet: running first (spinner, what it is doing, how long), then finished (grey ✓, result).
    Tap a task: its live output. Swipe left (iOS) / long-press (Android) on a running task: Stop."""
    ios = plat == 'ios'
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=36, nested=True) if ios else A.icon_btn(ic('close', 22, sw=2), 'Close')
    head_ = (f'<div style="display: flex; align-items: center; gap: 12px"><span style="flex: 1; font-size: {17 if ios else 22}px; font-weight: {600 if ios else 400}">Tasks</span>{close}</div>')
    href = f'v2-{plat}-bg-task-output.dc.html'
    div_ = f'<div style="height: 1px; background: {t["hair"]}; margin-left: {50 if ios else 56}px"></div>'
    run = div_.join(bg_row(plat, a, b, c, href) for a, b, c in BG if c)
    done = div_.join(bg_row(plat, a, b, c, href) for a, b, c in BG if not c)
    card = (lambda x: f'<div style="border-radius: 18px; {lg_card(th)}; overflow: hidden">{x}</div>') if ios else (lambda x: f'<div style="border-radius: 20px; background: #26272A; overflow: hidden">{x}</div>')
    eb = lambda x: f'<span style="padding: 0 4px; font-size: 13px; font-weight: 600; color: {t["sec"]}">{x}</span>'
    inner = head_ + eb('Running · 2') + card(run) + eb('Finished') + card(done)
    if ios:
        return ios_page_behind(th, 'chat') + ios_sheet_shell(380, inner, 'Tasks')
    return head('and', None) + run_stream('and', 120) + scrim(0.4) + and_sheet_shell(420, inner, 'Tasks')


B({'id': 'activity', 'name': 'Tasks (background)', 'custom': bg_tasks})

BG_CMD = 'gh run watch 1204 --interval 45'
BG_OUT = ['$ gh run watch 1204 --interval 45', 'Refreshing run status every 45 seconds. Press Ctrl+C to quit.', '',
          '* feat/rate-limiter  iOS build & tests  ledger-svc#42 · 1204', 'Triggered via pull_request about 2 minutes ago', '', 'JOBS',
          '* Lint & unit tests (ID 5519)', '  ✓ Set up job', '  * Checkout repository', '', 'ANNOTATIONS',
          '! actions/cache@v3 is deprecated; use actions/cache@v4.', '',
          'Refreshing run status every 45 seconds. Press Ctrl+C to quit.', '', '* feat/rate-limiter  iOS build & tests  ledger-svc#42 · 1204',
          'Triggered via pull_request about 3 minutes ago', '', 'JOBS', '✓ Lint & unit tests in 41s', '  ✓ Set up job', '  ✓ Checkout repository',
          '  ✓ go vet ./...', '  ✓ go test -race ./...', '* iOS client build (ID 5521)', '  ✓ Set up job', '  ✓ Resolve Swift packages',
          '  * Build app for simulator', '  - Run UI tests', '', 'ANNOTATIONS', '! actions/cache@v3 is deprecated; use actions/cache@v4.']


def bg_output(plat):
    """A background task, full screen: what it is doing and for how long, the command (wrapped, Copy), then the
    live output with line numbers, following the end. Stop only when the host allows it."""
    ios = plat == 'ios'
    first = 12
    nums = ''.join(f'<div style="display: flex; gap: 10px"><span style="width: 22px; flex: none; text-align: right; color: {t["muted"]}; opacity: .7">{first + i}</span>'
                   f'<span style="flex: 1; min-width: 0; white-space: pre-wrap; overflow-wrap: anywhere">{l or " "}</span></div>' for i, l in enumerate(BG_OUT))
    out = (f'<div style="position: absolute; left: 16px; right: 12px; top: {178 if ios else 186}px; bottom: 24px; overflow: hidden; display: flex; flex-direction: column; justify-content: flex-end; '
           f'{MONO}; font-size: 11.5px; line-height: 1.55; color: {t["body"]}">{nums}</div>')
    cmd = (f'<div style="position: absolute; left: 12px; right: 12px; top: {112 if ios else 116}px; border-radius: 14px; background: {t["code"]}; padding: 10px 12px; display: flex; gap: 10px; align-items: flex-start; z-index: 2">'
           f'<span style="flex: 1; min-width: 0; {MONO}; font-size: 12.5px; line-height: 1.5; color: {t["ink"]}; overflow-wrap: anywhere">{BG_CMD}</span>'
           f'<span aria-label="Copy command" style="color: {t["sec"]}">{ic("copy", 16, t["sec"])}</span></div>')
    coral = tone(th, 'coral', True)
    if ios:
        nav = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">'
               f'{gbtn(th, ic("back", 20, sw=2.4), "Back", "v2-ios-activity.dc.html")}'
               f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; padding-left: 4px"><span style="font-size: 16px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Watching the iOS CI run</span>'
               f'<span style="display: flex; align-items: center; gap: 6px; font-size: 12px; color: {t["sec"]}">{arc(th, 10, 1.6, t["sec"])}Running · 3m 12s</span></span>'
               f'{gpill(th, "Stop", "Stop task", h=36, pad="0 14px", fs=14, extra="color: " + coral)}</div>')
        fade = f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; top: 160px; height: 40px; background: linear-gradient(180deg, {t["canvas"]}, rgba(8,9,10,0)); z-index: 1"></div>'
        return mist(th, 110) + out + fade + cmd + nav
    nav = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px; z-index: 3">'
           f'{A.icon_btn(ic("arrow_back", 24, sw=2), "Back", "v2-and-activity.dc.html")}'
           f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 20px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Watching the iOS CI run</span>'
           f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; color: {t["sec"]}">{arc(th, 10, 1.6, t["sec"])}Running · 3m 12s</span></span>'
           f'<button style="height: 40px; padding: 0 14px; font-size: 14px; font-weight: 500; color: {coral}">Stop</button></div>')
    return out + cmd + nav


B({'id': 'bg-task-output', 'name': 'Background task output', 'custom': bg_output})


def swarm_card(name, role, frac, status, tn, plat):
    bg = SHEET_CARD if plat == 'ios' else A_HI
    return f'''<div style="flex: 1; min-width: 0; border-radius: {20 if plat == 'ios' else 16}px; background: {bg}; {f"border: 1px solid {t['hair']};" if plat == 'ios' else ''} padding: 12px; display: flex; flex-direction: column; gap: 8px">
      <div style="display: flex; align-items: center; gap: 8px">{ring(22, frac, SILVER, TRK, dot_color=tone(th, tn) if tn == 'amber' else None)}<span style="font-size: 14px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{name}</span></div>
      <span style="font-size: 12.5px; color: {t['sec']}; line-height: 1.35">{role}</span>
      <span style="font-size: 12px; font-weight: 600; color: {tone(th, tn, True) if tn != 'neutral' else t['body']}">{status}</span></div>'''


def swarm_board(plat):
    orch = f'''<div style="border-radius: {20 if plat == 'ios' else 16}px; background: {SHEET_CARD if plat == 'ios' else A_HI}; {f"border: 1px solid {t['hair']};" if plat == 'ios' else ''} padding: 14px; display: flex; align-items: center; gap: 12px">{lead(('badge', 'blue', 'sparkle'), plat)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Orchestrator</span><span style="font-size: 12.5px; color: {t['sec']}">Split “rate limiter” into 3 tasks · 2 of 3 done</span></span>{ring(26, 2/3, SILVER, TRK)}</div>'''
    line = f'<div aria-hidden="true" style="display: flex; justify-content: space-around; height: 16px">' + ''.join(f'<span style="width: 1px; background: {t["hair2"]}"></span>' for _ in range(3)) + '</div>'
    cards = '<div style="display: flex; gap: 8px">' + swarm_card('limiter-core', 'Token bucket + Redis store', 1, 'Done · 4 files', 'emerald', plat) + swarm_card('router-wire', 'Wire into POST /transfers', 1, 'Done · 1 file', 'emerald', plat) + swarm_card('load-test', 'vegeta at 2000 rps', 4/7, 'Needs you', 'amber', plat) + '</div>'
    return orch + line + cards


B({'id': 'activity-swarm', 'name': 'Activity · Swarm', 'kind': 'sheet', 'title_text': 'Activity',
   'sheet': {'top': 108, 'right': 'close', 'and_top': 80},
   'blocks': [('seg', ['Tasks 5', 'Swarm 3'], 1), ('note', 'Add rate limiter · ledger-svc'), ('html', swarm_board),
              ('eyebrow', 'Shared notes'),
              ('group', [(('badge', 'violet', 'doc'), 'Implementation Plan', 'v2 · read by all 3 agents', 'chev'), (('icon', 'branch'), 'pocketion/rate-limiter', '3 commits from 3 agents', 'chev')])]})


# ================================================================== 11 · /btw side question
def side_question(plat):
    """/btw: ask something without stopping the agent. A plain sheet: title, the answer, one action, the input."""
    ios = plat == 'ios'
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=36, nested=True) if ios else A.icon_btn(ic('close', 22, sw=2), 'Close')
    head_ = f'<div style="display: flex; align-items: center; gap: 12px"><span style="flex: 1; font-size: {17 if ios else 20}px; font-weight: {600 if ios else 400}">Side question</span>{close}</div>'
    qa = (bub('What’s vegeta’s default request timeout?', plat)
          + f'<p style="margin: 0; font-size: {15 if ios else 16}px; line-height: 1.5; color: {t["body"]}">It’s <b style="color: {t["ink"]}">30 s</b> (<code style="{MONO}; font-size: 13px; padding: 1px 5px; border-radius: 5px; background: rgba(255,255,255,0.08)">-timeout=30s</code>). For a 5 ms p99 target, set <b style="color: {t["ink"]}">1 s</b> so stuck requests fail fast.</p>')
    pill_bg = glass_in(th) if ios else 'background: #2E3033;'
    acts = f'<div style="display: flex"><button style="display: flex; align-items: center; gap: 7px; height: 36px; padding: 0 14px; border-radius: 18px; font-size: 13.5px; font-weight: 600; {pill_bg}">{ic("up", 15, sw=2.4)}Add to chat</button></div>'
    if ios:
        comp = f'<div style="margin-top: auto; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 4px; padding: 0 5px 0 16px; {glass_in(th)}"><span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Ask without stopping the agent</span><span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("mic", 20)}</span></div>'
    else:
        comp = f'<div style="margin-top: auto; height: 56px; border-radius: 28px; display: flex; align-items: center; gap: 4px; padding: 0 4px 0 20px; background: #2E3033"><span style="flex: 1; font-size: 16px; color: {t["muted"]}">Ask without stopping the agent</span>{A.icon_btn(ic("mic", 22), "Voice input", extra="color: " + t["sec"])}</div>'
    inner = head_ + qa + acts + comp
    if ios:
        return ios_page_behind(th, 'chat') + ios_sheet_shell(478, inner, 'Side question')
    return head('and', 'running') + run_stream('and', 120) + scrim(0.4) + and_sheet_shell(492, inner, 'Side question')


B({'id': 'side-question', 'name': '/btw side question', 'custom': side_question})


# ================================================================== 12 · Artifact viewer + plan review
def doc_body(plat):
    """The plan is a document: it reads like a reply (v2-ds-chat-type), headings, lists and code on its chip included."""
    from v2_chat_kit import Chat, flow
    k = Chat(th, plat)
    c = k.c
    return (f'<div style="display: flex; flex-direction: column"><span style="font-size: {k.z["foot"]}px; line-height: {k.z["footl"]}px; color: {t["sec"]}; margin-bottom: 14px">v2 · 3 min ago</span>'
            + flow(k.h('Goal'), k.p(f'Per-tenant token bucket on {c("POST /transfers")}, configurable, p99 overhead under 5 ms.'),
                   k.h('Changes'), k.ol(f'Add {c("middleware/ratelimit.go")} with a Redis-backed bucket', f'Read limits from {c("config/limits.yaml")}, hot-reload on change', f'Return {k.b("429")} with {c("Retry-After")}'),
                   k.h('Verification'), k.ol(f'Table-driven tests with {c("-race")}', 'Load test at 2000 rps against staging')) + '</div>')


def artifact_viewer(plat, review=False):
    title = 'Implementation Plan'
    if plat == 'ios':
        top = f'''<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic('close', 18, sw=2.4), 'Close')}<span style="flex: 1; text-align: center; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 700">{title}</span><span style="font-size: 12px; color: {t['sec']}">Add rate limiter</span></span>{gbtn(th, ic('share', 19), 'Share')}</div>'''
        content = f'<div style="position: absolute; left: 20px; right: 20px; top: 116px; bottom: 120px; overflow: hidden">{doc_body("ios")}</div>'
        if review:
            bar = f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; display: flex; flex-direction: column; gap: 8px; z-index: 3"><span style="text-align: center; font-size: 12.5px; color: {t["sec"]}">Want changes? Reply in the conversation.</span>{btn("Approve plan", "mono", "ios", h=52, fs=16)}</div>'
        else:
            bar = f'<div style="position: absolute; right: 12px; bottom: 28px; height: 52px; border-radius: 26px; padding: 0 6px; display: flex; align-items: center; gap: 4px; box-sizing: border-box; z-index: 3; {glass(th)}">{gbtn(th, ic("copy", 18), "Copy", size=40, nested=True)}{gbtn(th, ic("doc", 19), "Versions", size=40, nested=True)}</div>'
        return mist(th, 110) + content + top + bar
    top = f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("close", 24, sw=2), "Close")}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 20px">{title}</span><span style="font-size: 13px; color: {t["sec"]}">Add rate limiter</span></span>{A.icon_btn(fi("share_and", 22), "Share")}{A.icon_btn(ic("more_v", 22), "More")}</div>'
    content = f'<div style="position: absolute; left: 20px; right: 20px; top: 116px; bottom: 120px; overflow: hidden">{doc_body("and")}</div>'
    if review:
        bar = f'<div style="position: absolute; left: 0; right: 0; bottom: 0; padding: 10px 16px 28px; background: {A_CONT}; display: flex; flex-direction: column; gap: 8px"><span style="text-align: center; font-size: 13px; color: {t["sec"]}">Want changes? Reply in the conversation.</span>{btn("Approve plan", "mono", "and", h=52)}</div>'
    else:
        bar = f'<div style="position: absolute; left: 0; right: 0; bottom: 0; height: 80px; padding: 0 8px 12px; background: {A_CONT}; display: flex; align-items: center; justify-content: space-around">{A.icon_btn(ic("copy", 22), "Copy")}{A.icon_btn(ic("doc", 22), "Versions")}{A.icon_btn(fi("share_and", 22), "Share")}</div>'
    return content + top + bar


B({'id': 'artifact-viewer', 'name': 'Artifact viewer', 'custom': lambda p: artifact_viewer(p, False)})
B({'id': 'plan-review', 'name': 'Plan review', 'custom': lambda p: artifact_viewer(p, True)})


# ================================================================== 13 · Host offline in a conversation
def chat_offline(plat):
    """Host offline: no banner. The live line becomes "Reconnecting to MacBook Pro…" with when it last heard
    from it; the title dot turns amber; the composer queues. It reconnects by itself (no Retry button)."""
    line = toolrow(arc(th, 15), 'Reconnecting to MacBook Pro…', 'Last update 2 min ago · the agent keeps running there', plat, mono=False)
    items = [bub('Add a token-bucket limiter to POST /transfers.', plat), P('Plan approved. Running the load test…', plat), line]
    if plat == 'ios':
        comp = f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}"><span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Queue for when it’s back</span><span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>'
        return mist(th, 150) + I.nav_chat(th, dot_tone='amber') + stream(items, 'ios', bottom=110) + comp
    return head('and', None, 'amber') + stream(items, 'and', bottom=110) + A.input_bar('Queue for when it’s back', running=False)


B({'id': 'chat-offline', 'name': 'Host offline', 'custom': chat_offline})


def chat_noplan(plat):
    items = [bub('Why is TestRetry flaky on CI?', plat), P('Looking at the retry loop and the fake clock…', plat),
             toolrow(arc(th, 15), 'Running the flaky test 200 times…', 'run_command · go test -run TestRetry -count=200 ./internal/...', plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, 'Flaky retry test') + I.status_strip(th, 'noplan') + stream(items, 'ios', bottom=110) + I.composer_running(th)
    return head('and', 'noplan') + stream(items, 'and', bottom=110) + A.input_bar('Queue for after this turn…')


B({'id': 'chat-running', 'name': 'Running · no task plan', 'custom': chat_noplan})


# ================================================================== 14 · Android versions of the iOS-only sheets
new_tag = f'<span style="height: 20px; padding: 0 7px; border-radius: 6px; border: 1px solid {t["hair2"]}; font-size: 11.5px; font-weight: 600; color: {t["sec"]}; display: inline-flex; align-items: center">New</span>'
done_btn = '<button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500">Done</button>'
catalog_note = (f'<div role="status" style="display: flex; align-items: center; gap: 10px; margin: 0 4px; font-size: 13px; line-height: 1.4; color: {t["sec"]}">{fi("info", 16, t["muted"])}'
                '<span>Showing default catalog · Tap Refresh to sync account models</span></div>')
model_head = (f'<div style="display: flex; align-items: center; gap: 12px"><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px"><span style="display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600">Gemini 4 Neon{new_tag}</span>'
              f'<span style="font-size: 13px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Default frontier reasoning · 512K context</span></span>{ic("check", 22, sw=2.6)}</div>')

B({'id': 'model', 'name': 'Model & mode', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Model',
   'sheet': {'and_top': 48, 'and_right': A.icon_btn(ic('refresh', 21, sw=2), 'Refresh models') + done_btn, 'backdrop': 'chat'},
   'blocks': [('html', catalog_note),
              ('group', [(('badge', 'blue', 'sparkle'), 'Orchestrator', 'Splits work across agents', ('switch', False, 'm-orch'))]),
              ('card', [('html', model_head), ('seg', ['Low', 'Medium', 'High', 'Extra High'], 3)]),
              ('group', [(None, 'Gemini 4 Carbon', 'Strongest long-horizon coding and research', None), (None, 'Gemini 4 Argon', 'High-depth architecture & multi-file debugging', None),
                         (None, 'Gemini 4 Hydrogen', 'Fast, dependable coding & agentic execution', None), (None, 'Claude Opus 5.5', 'Frontier reasoning for complex architecture', None),
                         (None, f'<span style="color: {t["sec"]}">More models</span>', None, ('html', ic('chev_d', 20, t['sec'], 2.2)))]),
              ('tiles', [('neutral', 'clock', '48%', 'Weekly quota'), ('neutral', 'bolt', '2 h', 'Resets in')])]})

B({'id': 'add-context', 'name': 'Add context', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Add context',
   'sheet': {'and_top': 232, 'right': 'close', 'backdrop': 'chat'},
   'blocks': [('tiles', [('coral', 'photo', 'Photos', 'Library'), ('cyan', 'doc', 'Files', 'On this phone')]),
              ('group', [(('badge', 'violet', 'doc'), 'Project files', '@ mention from ledger-svc', 'chev'), (('badge', 'neutral', 'folder'), 'Folder', 'Whole directory', 'chev'),
                         (('badge', 'blue', 'at'), 'Conversations', 'Reference another chat', 'chev'), (('badge', 'emerald', 'globe'), 'Browser', '/browser · let the agent open a page', 'chev'),
                         (('badge', 'violet', 'drive'), 'Drive', 'Connect Google Drive', 'chev')]),
              ('eyebrow', 'This conversation'),
              ('group', [(('badge', 'blue', 'shield_check'), 'Permission', None, ('textchev', 'Auto'))])]})

B({'id': 'permissions', 'name': 'Permission preset', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Permissions',
   'sheet': {'and_top': 474, 'right': 'close', 'backdrop': 'chat'},
   'blocks': [('html', lambda p: '<div aria-hidden="true" style="display: grid; grid-template-columns: repeat(3, 1fr); gap: 3px; padding: 0 4px">' + ''.join(f'<span style="height: 4px; border-radius: 2px; background: {tone(th, k)}"></span>' for k in ('emerald', 'blue', 'amber')) + '</div>'),
              ('group', [(('badge', 'emerald', 'eye'), 'Request Review', 'Every command requires approval', 'check', True),
                         (('badge', 'blue', 'shield_check'), 'Auto', 'Sandboxed · safe commands auto-evaluated', None),
                         (('badge', 'amber', 'shield_alert'), 'Turbo', 'Run all commands without restrictions.', ('tone', 'High risk', 'amber'))]),
              ('note', 'This conversation only. Default for new conversations: Settings › Permissions. Auto is local-only — Cloud offers Request Review or Turbo.')]})

B({'id': 'settings-permissions', 'name': 'Permission policy', 'header': {'title': 'Permissions', 'large': False},
   'blocks': [('note', 'Synced with MacBook Pro · default for new conversations'), ('seg', ['This Mac/PC', 'Cloud'], 0),
              ('group', [(('badge', 'emerald', 'eye'), 'Request Review', 'Always ask before terminal commands; workspace files only', ('tone', 'Default', 'neutral')),
                         (('badge', 'blue', 'shield_check'), 'Auto', 'Sandboxed; safe outside-sandbox commands auto-evaluated', 'check', True),
                         (('badge', 'amber', 'bolt'), 'Turbo', 'Unrestricted commands & files · browser gates remain', None)]),
              ('eyebrow', 'Cloud conversations'),
              ('group', [(('badge', 'emerald', 'eye'), 'Request Review', 'Every command requires approval', None),
                         (('badge', 'amber', 'bolt'), 'Turbo', 'Cloud default · runs in an isolated VM', ('tone', 'Default', 'neutral'))]),
              ('note', 'Auto runs only on your own Mac/PC. Changing this here also changes Antigravity on MacBook Pro.')]})

print('B', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_b.txt'), 'w').write('\n'.join(OUT_NAMES))
