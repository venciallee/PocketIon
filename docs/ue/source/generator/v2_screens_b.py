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
    return f'<div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: {A_HI}; padding: 12px 16px; font-size: 16px; line-height: 1.4">{txt}</div>'


def toolrow(lead_html, title, sub, plat, trail_html=''):
    if plat == 'ios':
        return f'<div style="display: flex; align-items: center; gap: 12px; min-height: 52px; padding: 0 14px 0 16px; border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}"><span style="width: 34px; height: 28px; display: flex; align-items: center; justify-content: center; flex: none">{lead_html}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 14.5px; font-weight: 600">{title}</span><span style="font-size: 12px; color: {t["sec"]}; {MONO}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail_html}</div>'
    return f'<div style="display: flex; align-items: center; gap: 16px; min-height: 68px; padding: 0 16px; border-radius: 20px; background: {A_CONT}"><span style="width: 40px; height: 40px; border-radius: 12px; background: {A_HI}; display: flex; align-items: center; justify-content: center; flex: none">{lead_html}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 500">{title}</span><span style="font-size: 13px; color: {t["sec"]}; {MONO}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail_html}</div>'


def stream(items, plat, top=None, bottom=300):
    top = top or (172 if plat == 'ios' else 152)
    return f'<div style="position: absolute; left: 16px; right: 16px; top: {top}px; bottom: {bottom}px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'


def head(plat, kind='running', dot_tone=None, pressed=False, menu_open=False):
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, dot_tone=dot_tone, pressed=pressed) + (I.status_strip(th, kind) if kind else '')
    more_bg = f'background: {rgba(t["ink"], 0.12)};' if menu_open else ''
    hdr = f'''<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">
      {A.icon_btn(ic('arrow_back', 24, sw=2), 'Back', 'v2-and-home.dc.html')}{A.and_title(dot_tone, pressed)}
      {A.m3chip(f'<span style="{MONO}; font-size: 13px; color: {EMt}">+128</span><span style="{MONO}; font-size: 13px; color: {COt}">−14</span>', href='v2-and-artifacts.dc.html', label='Artifacts')}
      {A.icon_btn(ic('more_v', 22), 'More options', 'v2-and-chat-menu.dc.html', more_bg)}</div>'''
    if kind == 'running':
        strip = f'''<div style="position: absolute; left: 16px; right: 16px; top: 110px; display: flex; flex-direction: column; gap: 6px">
      <div style="display: flex; justify-content: space-between; font-size: 13px"><span><span style="font-weight: 600">Running</span><span style="color: {t['sec']}"> · 4 of 7 done · load test</span></span><span style="{MONO}; font-size: 12px; color: {t['sec']}">3:02</span></div>{A.wavy(0.62, 380)}</div>'''
    elif kind == 'waiting':
        strip = f'''<div style="position: absolute; left: 16px; right: 16px; top: 110px; display: flex; flex-direction: column; gap: 6px">
      <div style="display: flex; justify-content: space-between; font-size: 13px"><span><span style="color: {AMt}; font-weight: 600">Needs approval</span><span style="color: {t['sec']}"> · 4 of 7 done</span></span><span style="{MONO}; font-size: 12px; color: {t['sec']}">2:41</span></div>{seg(th, 4, 7, 'amber', h=4, gap=4)}</div>'''
    elif kind == 'noplan':
        strip = f'''<div style="position: absolute; left: 16px; right: 16px; top: 110px; display: flex; align-items: center; gap: 8px; font-size: 13px">{arc(th, 13)}<span style="flex: 1"><span style="font-weight: 600">Working…</span><span style="color: {t['sec']}"> · running go test</span></span><span style="{MONO}; font-size: 12px; color: {t['sec']}">2:41</span></div>'''
    else:
        strip = ''
    return hdr + strip


def run_stream(plat, bottom=300, extra=()):
    return stream([P('Allowed. Running the load test against staging.', plat),
                   toolrow(arc(th, 15), 'Load test', 'vegeta attack -rate=2000/s · 0:12', plat)] + list(extra), plat, bottom=bottom)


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
    return head('and', 'running', pressed=True) + run_stream('and', 120) + A.input_bar('Reply to steer, or queue…', running=True) + pop


B({'id': 'chat-info', 'name': 'Where this runs (subtitle tap)', 'custom': chat_info})


# ================================================================== 1b · ••• conversation menu (top-right)
# Code: Sync Latest Messages · Rename · Pin · Archive · Copy ID. Artifacts already has its own +128 −14 button.
# v2 adds Fork (fork from the latest finished step: Current Folder / New Git Worktree — same targets as the message Fork menu).
# No "Copy link": a conversation has no shareable URL (antigravity://cascade/<id> only opens on this device).
MENU = [('edit', 'Rename', ''), ('branch', 'Fork', 'chev'), ('pin', 'Pin', ''), ('folder', 'Archive', ''), None, ('retry', 'Sync latest messages', ''), ('copy', 'Copy ID', '')]


def chat_menu(plat):
    ios = plat == 'ios'
    items = ''
    for m in MENU:
        if m is None:
            items += (f'<div style="height: 8px; background: rgba(0,0,0,0.18); margin: 4px -6px"></div>' if ios else '<div style="height: 1px; background: rgba(255,255,255,0.10); margin: 8px 0"></div>')
            continue
        g, n, tr = m
        chev = ic('chev_r', 15 if ios else 18, t['sec'], 2.4) if tr else ''
        if ios:
            items += f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 12px; border-radius: 14px; font-size: 16px; box-sizing: border-box"><span style="width: 22px; display: flex; justify-content: center">{ic(g, 18)}</span><span style="flex: 1; text-align: left">{n}</span>{chev}</button>'
        else:
            items += f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 16px; font-size: 15px; box-sizing: border-box"><span style="width: 24px; display: flex; justify-content: center; color: {t["sec"]}">{ic(g, 20)}</span><span style="flex: 1; text-align: left">{n}</span>{chev}</button>'
    if ios:
        ring = f'<span aria-hidden="true" style="position: absolute; right: 12px; top: 56px; width: 44px; height: 44px; border-radius: 22px; background: {rgba(t["ink"], 0.14)}; z-index: 4"></span>'
        menu = f'<section role="menu" aria-label="Conversation options" style="position: absolute; right: 12px; width: 248px; top: 108px; z-index: 5; border-radius: 24px; padding: 6px; box-sizing: border-box; {glass(th, True)}">{items}</section>'
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, 'running') + run_stream('ios', 120) + I.composer_running(th) + ring + menu
    menu = f'<section role="menu" aria-label="Conversation options" style="position: absolute; right: 12px; width: 236px; top: 96px; z-index: 5; border-radius: 16px; padding: 8px 0; background: #2B2C2F; box-shadow: 0 6px 24px rgba(0,0,0,0.5)">{items}</section>'
    return head('and', 'running', menu_open=True) + run_stream('and', 120) + A.input_bar('Reply to steer, or queue…', running=True) + menu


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
    def f(plat):
        n_show = 3
        body = cmd_block(LONG_CMD, n_show, plat, expanded)
        if plat == 'ios':
            dock = f'''<section aria-label="Approval: Run this command?" style="position: absolute; left: 12px; right: 12px; bottom: 90px; border-radius: 26px; padding: 14px; display: flex; flex-direction: column; gap: 10px; box-sizing: border-box; z-index: 3; {glass(th, True)}">
              <div style="display: flex; align-items: center; gap: 10px">{badge(th, 'amber', 'terminal')}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">Run this command?</span><span style="font-size: 12px; color: {t['sec']}">MacBook Pro · Request Review</span></span><a href="v2-ios-command-detail.dc.html" style="font-size: 14px; font-weight: 600; color: {t['sec']}; text-decoration: none">Details</a></div>
              {body}
              <div style="display: flex; gap: 8px">{btn('Deny', 'tonal', 'ios', h=50, fs=16, w=96)}{btn('Allow', 'mono', 'ios', h=50, fs=16, icon='faceid', grow=True)}</div></section>'''
            s_items = [bub('Run the load test for all four tenants, then clean up.', 'ios'), P('Here’s the script. It runs each tenant for 30 s and deletes the temp folder after.', 'ios')]
            return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, 'waiting') + stream(s_items, 'ios', bottom=(560 if expanded else 420)) + (scrim(0.3) if expanded else '') + dock + I.composer_running(th)
        dock = f'''<section aria-label="Approval: Run this command?" style="position: absolute; left: 12px; right: 12px; bottom: 96px; border-radius: 28px; background: {A_HI}; border: 1px solid {A_OUT}; padding: 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; z-index: 3">
          <div style="display: flex; align-items: center; gap: 12px">{A.lead_box(fi('terminal', 20, AM), rgba(AM, 0.14))}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Run this command?</span><span style="font-size: 13px; color: {t['sec']}">MacBook Pro · ledger-svc</span></span>{btn('Details', 'text', 'and', h=40, fs=14)}</div>
          {body}
          <div role="group" aria-label="Approve or deny" style="display: flex; gap: 8px"><button style="width: 120px; height: 56px; border-radius: 28px; background: #2E3033; font-size: 15px; font-weight: 600; text-align: center">Deny</button><button aria-label="Allow, confirms with fingerprint or screen lock" style="flex: 1; height: 56px; border-radius: 28px; background: {t['cta_bg']}; color: {t['cta_fg']}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 15px; font-weight: 600">{ic('fingerprint', 20, sw=2)}Allow</button></div></section>'''
        return head('and', 'waiting') + stream([bub('Run the load test for all four tenants, then clean up.', 'and')], 'and', bottom=(600 if expanded else 460)) + (scrim(0.3) if expanded else '') + dock + A.input_bar('Reply to steer, or queue…')
    return f


B({'id': 'approval-long', 'name': 'Long command · collapsed', 'custom': approval_long(False)})
B({'id': 'approval-long-open', 'name': 'Long command · expanded', 'custom': approval_long(True)})


# ================================================================== 3 · Command detail sheet
B({'id': 'command-detail', 'name': 'Command details', 'kind': 'sheet', 'title_text': 'Command details',
   'sheet': {'top': 64, 'right': 'close', 'and_top': 48, 'backdrop': 'chat'},
   'blocks': [('html', lambda p: f'<div style="border-radius: 14px; background: {t["code"]}; border: 1px solid {t["hair"]}; max-height: 150px; overflow: hidden; position: relative"><code style="display: block; {MONO}; font-size: 11.5px; line-height: 1.55; color: {t["body"]}; padding: 10px 12px; white-space: pre">' + '\n'.join(LONG_CMD[:7]) + f'</code><span style="position: absolute; right: 10px; bottom: 8px; height: 26px; padding: 0 10px; border-radius: 13px; background: {CHIP_BG}; font-size: 12px; font-weight: 600; display: flex; align-items: center; gap: 4px">{ic("expand", 13, sw=2.2)}12 lines</span></div>'),
              ('group', [(('badge', 'neutral', 'folder'), 'MacBook Pro · ~/code/ledger-svc', 'zsh · worktree pocketion/rate-limiter', None),
                         (('badge', 'violet', 'doc'), 'Requested by the agent · task 5 of 7', 'Measure p99 under load before merge', 'chev')]),
              ('eyebrow', 'Why it needs you'),
              ('group', [(('badge', 'amber', 'globe'), 'Network', 'Sends ~240k requests to staging.ledger.internal', None),
                         (('badge', 'coral', 'xmark'), 'Deletes files', './loadtest/tmp after the run', None)]),
              ('note', 'Approving allows this exact command once. It never changes your permission preset.')],
   'bottom': [('buttons', [('Deny', 'tonal', None, False, 110), ('Allow', 'mono', 'faceid')])]})


# ================================================================== 4 · Android drawer + typing (iOS boards already exist)
def and_drawer(plat):
    def nav(tn, g, label, count, sel=False):
        bg = 'background: #2E3545; color: #D6E3FF;' if sel else ''
        return f'<a href="#" style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 16px; border-radius: 28px; text-decoration: none; color: {t["ink"]}; {bg}">{fi(g, 22, tone(th, tn) if not sel else "#D6E3FF")}<span style="flex: 1; font-size: 15px; font-weight: 600">{label}</span><span style="font-size: 13px; color: {t["sec"]}">{count}</span></a>'

    def conv(title, trail, active=False):
        bg = 'background: #2E3545; color: #D6E3FF;' if active else f'color: {t["body"]};'
        return f'<a href="v2-and-chat.dc.html" style="display: flex; align-items: center; gap: 10px; height: 48px; padding: 0 16px 0 52px; border-radius: 24px; text-decoration: none; {bg}"><span style="flex: 1; min-width: 0; font-size: 15px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{trail}</a>'
    proj = lambda n: f'<div style="display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 16px; font-size: 15px; font-weight: 600">{fi("folder", 20, t["sec"])}{n}</div>'
    return f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.55)"></div>
      <nav aria-label="Navigation drawer" style="position: absolute; left: 0; top: 0; bottom: 0; width: 336px; background: {A_CONT}; border-radius: 0 28px 28px 0; padding: 48px 12px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 2px">
        <div style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 8px 0 16px">{app_icon(th, 32, 9)}<span style="flex: 1; font-size: 22px">PocketIon</span>{A.icon_btn(ic('search', 22), 'Search')}</div>
        <button style="display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 20px; margin: 6px 4px 10px; border-radius: 16px; background: {A_HI}; font-size: 15px; font-weight: 600; width: fit-content">{ic('edit', 20, sw=2)}New conversation</button>
        {nav('violet', 'clock', 'Automations', '3')}{nav('cyan', 'puzzle', 'Rules & skills', '5')}
        <div style="height: 1px; background: {A_OUT}; margin: 10px 16px"></div>
        <div style="padding: 6px 16px; font-size: 14px; font-weight: 600; color: {t['sec']}">Pinned</div>
        {conv('Release checklist v2.3', f'<span style="font-size: 12.5px; color: {t["sec"]}">1h</span>').replace('padding: 0 16px 0 52px', 'padding: 0 16px')}
        <div style="display: flex; align-items: center; padding: 10px 4px 0 16px; font-size: 14px; font-weight: 600; color: {t['sec']}"><span style="flex: 1">Projects</span>{A.icon_btn(ic('filter', 20), 'Display options')}{A.icon_btn(ic('plus', 20), 'New project')}</div>
        {proj('ledger-svc')}
        {conv('Add rate limiter', ring(18, 4/7, SILVER, TRK, dot_color=AM), True)}
        {conv('Flaky retry test', f'<span style="font-size: 12.5px; color: {t["sec"]}">2h</span>')}
        {proj('web-console')}
        {conv('Bundle size regression', dot(BL, 8))}
        {conv('Migrate to Vite 7', f'<span style="font-size: 12.5px; color: {t["sec"]}">1d</span>')}
        <div style="margin-top: auto; display: flex; align-items: center; gap: 12px; height: 56px; padding: 0 8px 0 16px; border-radius: 28px">{dot(EM, 9)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">MacBook Pro</span><span style="font-size: 12.5px; color: {t['sec']}">Online</span></span>{A.icon_btn(fi('gear', 22, t['sec']), 'Settings')}</div>
      </nav>'''


B({'id': 'drawer', 'name': 'Navigation drawer', 'plats': ('and',), 'custom': and_drawer})


def and_typing(plat):
    menu = f'''<div role="menu" style="position: absolute; right: 12px; bottom: 200px; width: 260px; border-radius: 16px; background: #2A2B2E; padding: 8px 0; box-shadow: 0 6px 24px rgba(0,0,0,0.5); z-index: 4">
      <div style="padding: 4px 16px 8px; font-size: 13px; color: {t['sec']}">Send while running</div>
      <div style="display: flex; align-items: center; gap: 14px; height: 56px; padding: 0 16px; background: rgba(255,255,255,0.08)">{ic('queue', 22)}<span style="flex: 1; display: flex; flex-direction: column"><span>Queue</span><span style="font-size: 13px; color: {t['sec']}">Send after this step</span></span>{ic('check', 20, sw=2.4)}</div>
      <div style="display: flex; align-items: center; gap: 14px; height: 56px; padding: 0 16px">{ic('steer', 22)}<span style="flex: 1; display: flex; flex-direction: column"><span>Steer now</span><span style="font-size: 13px; color: {t['sec']}">Agent reads it mid-step</span></span></div>
      <div style="display: flex; align-items: center; gap: 14px; height: 56px; padding: 0 16px; color: {COt}">{ic('stop_send', 22)}<span>Stop &amp; send now</span></div></div>'''
    return head('and', 'running') + run_stream('and', 330) + menu + and_composer('Use 1000/s instead — staging is smaller than prod.', file_chip('ratelimit.go', 'go', 'and'))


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
    cmds = [('slash', 'blue', '/plan', 'Plan first, then wait for approval', True), ('chat', 'violet', '/btw', 'Side question · doesn’t interrupt the run', False),
            ('pr', 'emerald', '/review', 'Review the current diff', False), ('doc', 'neutral', '/compact', 'Summarize and free up context', False)]
    rows = pop_head('Commands', plat) + ''.join(pop_row(lead(('badge', tn, g), plat), f'<span style="{MONO}; font-size: {14 if plat == "ios" else 15}px">{n}</span>', d, plat, sel) for g, tn, n, d, sel in cmds)
    rows += pop_head('Skills · ledger-svc', plat) + pop_row(lead(('badge', 'cyan', 'sparkle'), plat), f'<span style="{MONO}; font-size: 14px">go-testing</span>', 'Table-driven tests with -race', plat)
    text = f'<span style="color: {BLt}">/</span><span style="display: inline-block; width: 2px; height: 19px; background: {BLt}; vertical-align: -3px"></span>'
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + I.status_strip(th, None) + stream([bub('Add a token-bucket limiter to POST /transfers.', 'ios'), P('Done — 4 files changed, 42 tests pass. Want me to open a PR?', 'ios'), toolrow(fi('check', 16, EM), 'Tests', 'go test ./internal/... · 42 passed', 'ios')], 'ios', top=120, bottom=160) + popover('ios', rows, 126, 'Slash commands') + ios_composer(text)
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
# Mirrors QueuedMessagesSheetView: per item "#1 · Next" + attachments, full text, Edit · Remove · Steer; header Clear All + Done.
# Queue: tap = edit in composer, hold = drag to reorder, swipe = delete (iOS List .onMove + .swipeActions;
# Android long-press drag + SwipeToDismissBox with Undo). One action per row: Steer (while the turn runs).
QUEUE = [('Use 1000/s instead — staging is smaller than prod.', 'Next · 1 file'), ('Then rerun go test with -race.', 'Queued 1m ago'),
         ('Open the PR when tests pass.', 'Queued just now')]
GRIP = '<svg width="18" height="18" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><path d="M5 8.5h14M5 12h14M5 15.5h14"/></svg>'


def q_row(plat, n, text, sub, lifted=False, last=False):
    ios = plat == 'ios'
    amber = tone(th, 'amber', True)
    num = f'<span style="width: 24px; height: 24px; border-radius: 12px; display: flex; align-items: center; justify-content: center; font-size: 12px; font-weight: 700; {("background: " + rgba(tone(th, "amber"), 0.18) + "; color: " + amber + ";") if n == 1 else ("background: rgba(255,255,255,0.08); color: " + t["sec"] + ";")}">{n}</span>'
    sub_html = (f'<span style="font-size: 13px; color: {amber if n == 1 else t["sec"]}">{sub}</span>')
    steer = f'<button aria-label="Steer with this message now" style="display: flex; align-items: center; gap: 5px; height: 32px; padding: 0 11px; border-radius: 16px; font-size: 13px; font-weight: 600; {glass_in(th) if ios else "background: #2B2C2F;"}">{fi("bolt", 13, amber)}Steer</button>'
    grip = f'<span aria-label="Reorder" style="width: 28px; display: flex; justify-content: center; color: {t["muted"]}">{GRIP}</span>'
    lift = ('transform: scale(1.03); box-shadow: 0 10px 28px rgba(0,0,0,0.45); background: rgba(70,72,78,0.92); border-radius: 18px; z-index: 2; position: relative;' if lifted else '')
    pad = '0 10px 0 16px' if ios else '0 8px 0 16px'
    gap = 12 if ios else 16
    row = (f'<div role="listitem" style="display: flex; align-items: center; gap: {gap}px; min-height: {60 if ios else 72}px; padding: {pad}; box-sizing: border-box; {lift}">'
           f'<span style="width: {34 if ios else 40}px; display: flex; justify-content: center; flex: none">{num}</span>'
           f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3; padding: 8px 0"><span style="font-size: 16px; {"font-weight: 600;" if ios else ""} display: -webkit-box; -webkit-line-clamp: 2; -webkit-box-orient: vertical; overflow: hidden">{text}</span>{sub_html}</span>{steer if n == 1 else ""}{grip}</div>')
    div = '' if (last or lifted) else f'<div style="height: 1px; background: {t["hair"]}; margin-left: {62 if ios else 72}px"></div>'
    return row + div


def queued(plat):
    ios = plat == 'ios'
    coral = tone(th, 'coral', True)
    rows = (q_row(plat, 1, *QUEUE[0]) + q_row(plat, 2, *QUEUE[1], lifted=True)
            + f'<div aria-hidden="true" style="height: 6px"></div>' + q_row(plat, 3, *QUEUE[2], last=True))
    note = f'<p style="margin: 0; padding: 0 6px; font-size: 13px; line-height: 1.45; color: {t["sec"]}">Sent in this order when the turn ends. Steer sends the next one now. Tap to edit, hold to reorder, swipe to delete.</p>'
    if ios:
        hdr = f'''<div style="display: flex; align-items: center; height: 44px">
          <button style="width: 88px; text-align: left; padding-left: 6px; font-size: 16px; color: {coral}">Clear all</button>
          <span style="flex: 1; text-align: center; font-size: 17px; font-weight: 600">Queued · 3</span>
          <span style="width: 88px; display: flex; justify-content: flex-end">{gbtn(th, ic('check', 20, sw=2.4), 'Done', size=40, nested=True)}</span></div>'''
        group = f'<div role="list" style="border-radius: 22px; {lg_card(th)}">{rows}</div>'
        sheet = f'''<section aria-label="Queued messages" style="position: absolute; left: 8px; right: 8px; bottom: 8px; top: 404px; z-index: 4; border-radius: 44px; padding: 8px 16px 22px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; {lg_sheet(th)}">
          <span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: rgba(255,255,255,0.28)"></span>{hdr}{note}{group}</section>'''
        return ios_page_behind(th, 'chat') + sheet
    hdr = f'''<div style="display: flex; align-items: center; height: 48px; padding: 0 4px 0 8px"><span style="flex: 1; font-size: 22px">Queued · 3</span>
      <button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500; color: {coral}">Clear all</button>{A.icon_btn(ic('close', 22, sw=2), 'Close')}</div>'''
    group = f'<div role="list" style="border-radius: 20px; background: #1B1C1E">{rows}</div>'
    sheet = f'''<section aria-label="Queued messages" style="position: absolute; left: 0; right: 0; bottom: 0; top: 432px; z-index: 4; border-radius: 28px 28px 0 0; background: #141517; padding: 10px 16px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">
      <span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.3)"></span>{hdr}{note}{group}</section>'''
    return head('and', 'running') + run_stream('and', 120) + A.input_bar('Reply to steer, or queue…', running=True) + scrim(0.35) + sheet


B({'id': 'queued', 'name': 'Queued messages', 'custom': queued})


# ================================================================== 8 · Agent asks a structured question
def opt(title, sub, sel, plat, rec=False):
    ios = plat == 'ios'
    tag = f'<span style="height: 20px; padding: 0 7px; border-radius: 10px; background: {rgba(EM, 0.16)}; color: {EMt}; font-size: 11px; font-weight: 700; display: inline-flex; align-items: center">Recommended</span>' if rec else ''
    radio = (f'<span style="width: 22px; height: 22px; border-radius: 11px; background: {BL}; display: flex; align-items: center; justify-content: center; flex: none; margin-top: 1px"><span style="width: 8px; height: 8px; border-radius: 4px; background: #0B0C0E"></span></span>' if sel
             else f'<span style="width: 22px; height: 22px; border-radius: 11px; border: 2px solid {t["muted"]}; box-sizing: border-box; flex: none; margin-top: 1px"></span>')
    if sel:
        look = f'background: {rgba(BL, 0.14)}; border: 1.5px solid {rgba(BL, 0.55)};'
    else:
        look = (lg_card(th) + ';') if ios else f'background: {A_HI}; border: 1.5px solid transparent;'
    return f'<div role="radio" aria-checked="{str(sel).lower()}" style="display: flex; align-items: flex-start; gap: 12px; padding: 12px 14px; border-radius: {18 if ios else 16}px; {look} box-sizing: border-box">{radio}<span style="flex: 1; display: flex; flex-direction: column; gap: 2px"><span style="display: flex; align-items: center; gap: 8px; font-size: 15.5px; font-weight: 600">{title}{tag}</span><span style="font-size: 13px; color: {t["sec"]}; line-height: 1.4">{sub}</span></span></div>'


def ask_opts(plat):
    other = f'<div role="textbox" aria-label="Something else" style="display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 14px; border-radius: {18 if plat == "ios" else 16}px; border: 1.5px dashed {t["hair2"]}; box-sizing: border-box; color: {t["sec"]}; font-size: 15px">{ic("edit", 18)}Something else…</div>'
    return ('<div role="radiogroup" aria-label="Where should per-tenant limits live?" style="display: flex; flex-direction: column; gap: 8px">' + opt('Redis', 'Shared across pods; we already run it for sessions.', True, plat, True)
            + opt('In-memory', 'Simplest; limits drift when pods scale.', False, plat) + opt('Postgres', 'Durable but adds a write per request.', False, plat) + other + '</div>')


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
    ios = plat == 'ios'
    q = f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: {18 if ios else 19}px; font-weight: 600; line-height: 1.35">Where should per-tenant limits live?</span><span style="font-size: 13.5px; color: {t["sec"]}">It decides the bucket store for step 6.</span></div>'
    btns = f'<div style="display: flex; margin-top: auto">{btn("Submit", "mono", plat, h=50 if ios else 52, fs=15, grow=True)}</div>'
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close (the agent keeps waiting)', size=36, nested=True) if ios else A.icon_btn(ic('close', 22, sw=2), 'Close')
    inner = sheet_head(plat, 'violet', 'chat', 'Question pending', 'Choose one · or write your own', close) + q + ask_opts(plat) + btns
    if ios:
        return ios_page_behind(th, 'chat') + ios_sheet_shell(318, inner, 'Agent question')
    return head('and', 'waiting') + run_stream('and', 120) + scrim(0.4) + and_sheet_shell(372, inner, 'Agent question')


B({'id': 'ask-question', 'name': 'Agent question', 'custom': ask_question})


# ================================================================== 9 · Image preview
def image_preview(plat):
    chart = ''.join(f'<span style="flex: 1; height: {h}%; border-radius: 3px 3px 0 0; background: {"#8EB4FF" if i == 6 else "rgba(255,255,255,0.28)"}"></span>' for i, h in enumerate([18, 30, 46, 62, 74, 66, 92, 58, 40, 26, 14]))
    img = f'''<div role="img" aria-label="Screenshot: p99 latency histogram" style="position: absolute; left: 0; right: 0; top: 230px; height: 330px; background: #F4F5F7; display: flex; flex-direction: column; padding: 18px; box-sizing: border-box; gap: 10px">
      <span style="font-size: 13px; font-weight: 700; color: #0C0D10">p99 latency · /transfers · 2000 rps</span><div style="flex: 1; display: flex; align-items: flex-end; gap: 6px; border-bottom: 1px solid #C9CCD2; padding: 0 6px"></div></div>'''
    img = img.replace('padding: 0 6px"></div>', f'padding: 0 6px">' + chart.replace('rgba(255,255,255,0.28)', '#C9CCD2') + '</div>')
    top = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; display: flex; justify-content: space-between">{gbtn(th, ic("close", 18, sw=2.4), "Close")}<span style="display: flex; gap: 8px">{gbtn(th, ic("share", 19), "Share")}{gbtn(th, ic("more", 20), "More")}</span></div>'
           if plat == 'ios' else f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<span style="flex: 1; font-size: 18px">load-test-p99.png</span>{A.icon_btn(ic("share", 22), "Share")}{A.icon_btn(ic("more_v", 22), "More")}</div>')
    cap = f'<div style="position: absolute; left: 16px; right: 16px; bottom: 40px; display: flex; flex-direction: column; gap: 6px; align-items: center; text-align: center"><span style="font-size: 15px; font-weight: 600">load-test-p99.png</span><span style="font-size: 13px; color: {t["sec"]}">1284 × 720 · from step 5 · pinch to zoom, swipe down to close</span><span style="display: flex; gap: 6px; margin-top: 8px">{dot(t["ink"], 7)}{dot(t["muted"], 7)}{dot(t["muted"], 7)}</span></div>'
    return '<div style="position: absolute; inset: 0; background: #000"></div>' + img + top + cap


B({'id': 'image-preview', 'name': 'Image preview', 'custom': image_preview})


# ================================================================== 10 · Activity center (Tasks / Swarm)
B({'id': 'activity', 'name': 'Activity · Tasks', 'kind': 'sheet', 'title_text': 'Activity',
   'sheet': {'top': 108, 'right': 'close', 'and_top': 80},
   'blocks': [('seg', ['Tasks 5', 'Swarm 3'], 0), ('eyebrow', 'Needs you'),
              ('group', [(('ring', 4/7, AM), 'Add rate limiter', 'ledger-svc · Run this command?', ('btn', 'Review', 'mono'))]),
              ('eyebrow', 'Running'),
              ('group', [(('ring', 2/6), 'Bundle size regression', 'web-console · step 2 of 6 · 1:12', ('text', 'Cloud')),
                         (('ring', 5/9), 'Nightly dependency audit', 'Automation · step 5 of 9', ('text', 'MBP'))]),
              ('eyebrow', 'Finished today'),
              ('group', [(('badge', 'emerald', 'check'), 'Flaky retry test', 'ledger-svc · 2 files · 41 min', 'chev'),
                         (('badge', 'coral', 'xmark'), 'Migrate to Vite 7', 'web-console · failed at build', 'chev')])]})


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
    ios = plat == 'ios'
    live = f'<span style="display: inline-flex; align-items: center; gap: 5px">{arc(th, 11)}Read-only · main run continues</span>'
    close = gbtn(th, ic('close', 17, sw=2.4), 'Close', size=36, nested=True) if ios else A.icon_btn(ic('close', 22, sw=2), 'Close')
    qa = (bub('What’s vegeta’s default request timeout?', plat)
          + f'<p style="margin: 0; font-size: {15 if ios else 16}px; line-height: 1.5; color: {t["body"]}">It’s <b style="color: {t["ink"]}">30 s</b> (<code style="{MONO}; font-size: 13px; padding: 1px 5px; border-radius: 5px; background: rgba(255,255,255,0.08)">-timeout=30s</code>). For a 5 ms p99 target, set <b style="color: {t["ink"]}">1 s</b> so stuck requests fail fast.</p>')
    pill_bg = glass_in(th) if ios else 'background: #2E3033;'
    acts = (f'<div style="display: flex; gap: 8px"><button style="display: flex; align-items: center; gap: 7px; height: 36px; padding: 0 14px; border-radius: 18px; font-size: 13.5px; font-weight: 600; {pill_bg}">{ic("up", 15, sw=2.4)}Insert into main conversation</button>'
            f'<button aria-label="Copy" style="width: 36px; height: 36px; border-radius: 18px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}; {pill_bg}">{ic("copy", 16)}</button></div>')
    if ios:
        comp = f'<div style="margin-top: auto; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 4px; padding: 0 5px 0 16px; {glass_in(th)}"><span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Ask another side question</span><span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("mic", 20)}</span></div>'
    else:
        comp = f'<div style="margin-top: auto; height: 56px; border-radius: 28px; display: flex; align-items: center; gap: 4px; padding: 0 4px 0 20px; background: #2E3033"><span style="flex: 1; font-size: 16px; color: {t["muted"]}">Ask another side question</span>{A.icon_btn(ic("mic", 22), "Voice input", extra="color: " + t["sec"])}</div>'
    inner = sheet_head(plat, 'cyan', 'chat', 'Side question', live, close) + qa + acts + comp
    if ios:
        return ios_page_behind(th, 'chat') + ios_sheet_shell(478, inner, 'Side question')
    return head('and', 'running') + run_stream('and', 120) + scrim(0.4) + and_sheet_shell(492, inner, 'Side question')


B({'id': 'side-question', 'name': '/btw side question', 'custom': side_question})


# ================================================================== 12 · Artifact viewer + plan review
def doc_body(plat, comments=False):
    h2 = lambda x: f'<h3 style="margin: 6px 0 0; font-size: 17px; font-weight: 700">{x}</h3>'
    li = lambda x: f'<li style="margin: 4px 0">{x}</li>'
    cm = lambda *a: ''
    return f'''<div style="font-size: {15 if plat == 'ios' else 16}px; line-height: 1.55; color: {t['body']}; display: flex; flex-direction: column; gap: 6px">
      <span style="font-size: 12.5px; color: {t['sec']}">v2 · 3 min ago</span>
      {h2('Goal')}<p style="margin: 0">Per-tenant token bucket on <code style="{MONO}; font-size: 13px">POST /transfers</code>, configurable, p99 overhead under 5 ms.</p>
      {h2('Changes')}<ol style="margin: 0; padding-left: 20px">{li('Add <code style="' + MONO + '; font-size: 13px">middleware/ratelimit.go</code> with a Redis-backed bucket')}{li('Read limits from <code style="' + MONO + '; font-size: 13px">config/limits.yaml</code>, hot-reload on change')}{li('Return <b>429</b> with <code style="' + MONO + '; font-size: 13px">Retry-After</code>')}</ol>
      {cm('Use Redis, not in-memory — we run 6 pods.', 'You ·')}
      {h2('Verification')}<ol style="margin: 0; padding-left: 20px">{li('Table-driven tests with -race')}{li('Load test at 2000 rps against staging')}</ol>
      {cm('Staging only, never prod.', 'You ·')}</div>'''


def artifact_viewer(plat, review=False):
    title = 'Implementation Plan'
    if plat == 'ios':
        top = f'''<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic('close', 18, sw=2.4), 'Close')}<span style="flex: 1; text-align: center; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 700">{title}</span><span style="font-size: 12px; color: {t['sec']}">Add rate limiter</span></span>{gbtn(th, ic('share', 19), 'Share')}</div>'''
        content = f'<div style="position: absolute; left: 20px; right: 20px; top: 116px; bottom: 120px; overflow: hidden">{doc_body("ios", review)}</div>'
        if review:
            bar = f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; display: flex; flex-direction: column; gap: 8px; z-index: 3"><span style="text-align: center; font-size: 12.5px; color: {t["sec"]}">Want changes? Reply in the conversation.</span>{btn("Approve plan", "mono", "ios", h=52, fs=16)}</div>'
        else:
            bar = f'<div style="position: absolute; right: 12px; bottom: 28px; height: 52px; border-radius: 26px; padding: 0 6px; display: flex; align-items: center; gap: 4px; box-sizing: border-box; z-index: 3; {glass(th)}">{gbtn(th, ic("copy", 18), "Copy", size=40, nested=True)}{gbtn(th, ic("doc", 19), "Versions", size=40, nested=True)}</div>'
        return mist(th, 110) + content + top + bar
    top = f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("close", 24, sw=2), "Close")}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 20px">{title}</span><span style="font-size: 13px; color: {t["sec"]}">Add rate limiter</span></span>{A.icon_btn(ic("share", 22), "Share")}{A.icon_btn(ic("more_v", 22), "More")}</div>'
    content = f'<div style="position: absolute; left: 20px; right: 20px; top: 116px; bottom: 120px; overflow: hidden">{doc_body("and", review)}</div>'
    if review:
        bar = f'<div style="position: absolute; left: 0; right: 0; bottom: 0; padding: 10px 16px 28px; background: {A_CONT}; display: flex; flex-direction: column; gap: 8px"><span style="text-align: center; font-size: 13px; color: {t["sec"]}">Want changes? Reply in the conversation.</span>{btn("Approve plan", "mono", "and", h=52)}</div>'
    else:
        bar = f'<div style="position: absolute; left: 0; right: 0; bottom: 0; height: 80px; padding: 0 8px 12px; background: {A_CONT}; display: flex; align-items: center; justify-content: space-around">{A.icon_btn(ic("copy", 22), "Copy")}{A.icon_btn(ic("doc", 22), "Versions")}{A.icon_btn(ic("share", 22), "Share")}</div>'
    return content + top + bar


B({'id': 'artifact-viewer', 'name': 'Artifact viewer', 'custom': lambda p: artifact_viewer(p, False)})
B({'id': 'plan-review', 'name': 'Plan review', 'custom': lambda p: artifact_viewer(p, True)})


# ================================================================== 13 · Host offline in a conversation
def chat_offline(plat):
    if plat == 'ios':
        banner = f'''<div role="status" style="position: absolute; left: 12px; right: 12px; top: 112px; border-radius: 20px; padding: 10px 12px 10px 14px; display: flex; align-items: center; gap: 10px; z-index: 3; {glass(th)}">{arc(th, 15)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 14px; font-weight: 600">MacBook Pro is offline</span><span style="font-size: 12px; color: {t['sec']}">Reconnecting… the agent keeps running on the host</span></span>{btn('Retry', 'tonal', 'ios', h=34, fs=13)}</div>'''
        items = [bub('Add a token-bucket limiter to POST /transfers.', 'ios'), P('Plan approved. Running the load test…', 'ios'), toolrow(dot(t['muted'], 9), 'Load test', 'last update 2 min ago', 'ios')]
        comp = f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}"><span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Queue for when it’s back</span><span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("mic", 21)}</span></div>'
        return mist(th, 150) + I.nav_chat(th, dot_tone='amber') + banner + stream(items, 'ios', bottom=110) + comp
    banner = f'<div role="status" style="position: absolute; left: 12px; right: 12px; top: 108px; border-radius: 16px; background: {A_HI}; padding: 12px 12px 12px 16px; display: flex; align-items: center; gap: 12px">{arc(th, 16)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">MacBook Pro is offline</span><span style="font-size: 13px; color: {t["sec"]}">Reconnecting… the agent keeps running</span></span>{btn("Retry", "text", "and", h=40, fs=14)}</div>'
    items = [bub('Add a token-bucket limiter to POST /transfers.', 'and'), P('Plan approved. Running the load test…', 'and'), toolrow(dot(t['muted'], 9), 'Load test', 'last update 2 min ago', 'and')]
    return head('and', None, 'amber') + banner + stream(items, 'and', bottom=110) + A.input_bar('Queue for when it’s back', running=False)


B({'id': 'chat-offline', 'name': 'Host offline', 'custom': chat_offline})


def chat_noplan(plat):
    items = [bub('Why is TestRetry flaky on CI?', plat), P('Looking at the retry loop and the fake clock…', plat),
             toolrow(arc(th, 15), 'Running command', 'go test -run TestRetry -count=200 ./internal/...', plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th, 'Flaky retry test') + I.status_strip(th, 'noplan') + stream(items, 'ios', bottom=110) + I.composer_running(th)
    return head('and', 'noplan') + stream(items, 'and', bottom=110) + A.input_bar('Reply to steer, or queue…')


B({'id': 'chat-running', 'name': 'Running · no task plan', 'custom': chat_noplan})


# ================================================================== 14 · Android versions of the iOS-only sheets
B({'id': 'model', 'name': 'Model & mode', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Model',
   'sheet': {'and_top': 150, 'right': 'txt:Done', 'backdrop': 'chat'},
   'blocks': [('group', [(('badge', 'blue', 'sparkle'), 'Orchestrator', 'Splits work across agents', ('switch', False, 'm-orch'))]),
              ('card', [('html', lambda p: f'<div style="display: flex; align-items: center; gap: 12px"><span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Gemini 4 Neon</span><span style="font-size: 13px; color: {t["sec"]}">Best for long agent runs</span></span>{ic("check", 22, sw=2.6)}</div>'), ('seg', ['Low', 'Medium', 'High', 'Extra High'], 2)]),
              ('group', [(None, 'Gemini 4 Carbon', None, None), (None, 'Gemini 4 Hydrogen', None, None), (None, 'Claude Opus 5.5', None, None), (None, 'Claude Sonnet 5.5', None, None)]),
              ('tiles', [('neutral', 'clock', '62%', 'Weekly quota'), ('neutral', 'bolt', '3 h', 'Resets in')])]})

B({'id': 'add-context', 'name': 'Add context', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Add context',
   'sheet': {'and_top': 110, 'right': 'close', 'backdrop': 'chat'},
   'blocks': [('tiles', [('coral', 'photo', 'Photos', 'Library'), ('cyan', 'doc', 'Files', 'On this phone')]),
              ('group', [(('badge', 'violet', 'doc'), 'Project files', '@ mention from ledger-svc', 'chev'), (('badge', 'neutral', 'folder'), 'Folder', 'Whole directory', 'chev'),
                         (('badge', 'blue', 'at'), 'Conversations', 'Reference another chat', 'chev'), (('badge', 'emerald', 'globe'), 'Browser', '/browser · let the agent open a page', 'chev')]),
              ('eyebrow', 'This conversation'),
              ('group', [(('badge', 'blue', 'shield_check'), 'Permission', None, ('textchev', 'Auto'))])]})

B({'id': 'permissions', 'name': 'Permission preset', 'plats': ('and',), 'kind': 'sheet', 'title_text': 'Permissions',
   'sheet': {'and_top': 270, 'right': 'close', 'backdrop': 'chat'},
   'blocks': [('html', lambda p: '<div aria-hidden="true" style="display: grid; grid-template-columns: repeat(3, 1fr); gap: 3px; padding: 0 4px">' + ''.join(f'<span style="height: 4px; border-radius: 2px; background: {tone(th, k)}"></span>' for k in ('emerald', 'blue', 'amber')) + '</div>'),
              ('group', [(('badge', 'emerald', 'eye'), 'Request Review', 'Every command requires approval', 'check', True),
                         (('badge', 'blue', 'shield_check'), 'Auto', 'Sandboxed · safe commands auto-evaluated', None),
                         (('badge', 'amber', 'bolt'), 'Turbo', 'Runs everything · asks for fingerprint once', ('tone', 'High risk', 'amber'))]),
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
open('/tmp/claude-0/s/428436126350/scratchpad/names_b.txt', 'w').write('\n'.join(OUT_NAMES))
