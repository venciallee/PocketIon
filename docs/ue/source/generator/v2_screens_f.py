"""Completeness pass F: Share into PocketIon (iOS share extension / Android share target)."""
from v2_dsl import *
import v2_android as A
from v2_screens_b import and_composer

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


BLt = tone(th, 'blue', True)
SEC = t['sec']
URL = 'https://docs.example.dev/rate-limiting#token-bucket'
QUOTE = 'A token bucket refills r tokens per second up to a burst of B. Each request takes one token; an empty bucket returns 429.'


def host_page():
    """A generic web page in a browser, behind the share sheet (no real brand)."""
    lines = ''.join(f'<span style="display: block; height: 9px; width: {w}%; border-radius: 5px; background: #D9DCE2; margin: 9px 0"></span>' for w in (92, 86, 95, 70, 88, 93, 64))
    return f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: #F4F5F7; color: #0C0D10">
      <div style="position: absolute; left: 0; right: 0; top: 0; height: 104px; background: #FFFFFF; border-bottom: 1px solid #E3E5EA"></div>
      <div style="position: absolute; left: 20px; right: 20px; top: 120px; display: flex; flex-direction: column; gap: 6px">
        <span style="font-size: 13px; color: #6B6F78">docs.example.dev · Rate limiting</span>
        <span style="font-size: 28px; font-weight: 700; letter-spacing: -0.02em">Token bucket</span>
        <p style="margin: 6px 0 0; font-size: 17px; line-height: 1.45; background: rgba(37,92,230,0.16); border-radius: 4px">{QUOTE}</p>{lines}</div>
      <div style="position: absolute; left: 12px; right: 12px; bottom: 30px; height: 50px; border-radius: 25px; background: rgba(255,255,255,0.8); border: 1px solid #E3E5EA; display: flex; align-items: center; justify-content: center; font-size: 15px; color: #3A3D44">docs.example.dev</div>
      <div style="position: absolute; inset: 0; background: rgba(0,0,0,0.58)"></div></div>'''


def share(plat):
    if plat == 'ios':
        # Mirrors AntigravityShareViewController: header · target · link · shared text · Cancel / Open in PocketIon.
        head_ = (f'<div style="display: flex; align-items: center; gap: 10px"><span style="width: 28px; height: 28px; border-radius: 8px; background: #0C0D10; border: 1px solid rgba(255,255,255,0.16); display: flex; align-items: center; justify-content: center; color: #F4F5F6">{mark(18)}</span>'
                 f'<span style="flex: 1; font-size: 17px; font-weight: 600">Send to PocketIon</span></div>')
        target = (f'<div style="display: flex; align-items: center; gap: 12px; min-height: 54px; padding: 0 14px 0 16px; border-radius: 22px; {lg_card(th)}">'
                  f'<span style="width: 34px; display: flex; justify-content: center">{badge(th, "neutral", "folder")}</span>'
                  f'<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 16px; font-weight: 600">ledger-svc</span><span style="font-size: 13px; color: {SEC}">MacBook Pro · new conversation</span></span>{ic("chev_r", 16, t["muted"], 2.2)}</div>')
        link = f'<div style="display: flex; align-items: center; gap: 8px; font-size: 13px; color: {BLt}; {MONO}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{ic("link", 15)}<span style="overflow: hidden; text-overflow: ellipsis">{URL}</span></div>'
        quote = f'<div style="border-radius: 18px; padding: 12px 14px; font-size: 15px; line-height: 1.45; color: {t["body"]}; {lg_card(th)}">{QUOTE}</div>'
        btns = f'<div style="display: flex; gap: 8px; margin-top: auto">{btn("Cancel", "tonal", "ios", h=50, w=120)}{btn("Open in PocketIon", "mono", "ios", h=50, grow=True)}</div>'
        sheet = (f'<section aria-label="Send to PocketIon" style="position: absolute; left: 8px; right: 8px; bottom: 8px; top: 452px; z-index: 4; border-radius: 44px; padding: 8px 18px 22px; box-sizing: border-box; display: flex; flex-direction: column; gap: 14px; {lg_sheet(th)}">'
                 f'<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: rgba(255,255,255,0.28)"></span>{head_}{target}{link}{quote}{btns}</section>')
        return host_page() + sheet
    # Android: ACTION_SEND opens PocketIon with the composer pre-filled (subject, text, links); nothing is sent until you tap Send.
    top = f'''<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">
      {A.icon_btn(ic('menu', 24, sw=2), 'Open navigation drawer')}<span style="flex: 1; display: flex; justify-content: center">{A.m3chip(dot(tone(th, 'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 16, t['sec'], 2.2), label='Host')}</span>{A.icon_btn(ic('search', 22), 'Search')}</div>'''
    greet = f'''<div style="position: absolute; left: 20px; right: 20px; top: 150px; display: flex; flex-direction: column; gap: 6px">
      <span style="font-size: 14px; color: {SEC}">Welcome back, Alex</span><span style="font-size: 28px; line-height: 36px">Shared into a new conversation</span>
      <span style="font-size: 14px; color: {SEC}">Review the text, pick where it runs, then send.</span></div>'''
    chips_row = f'''<div style="position: absolute; left: 12px; right: 12px; bottom: 262px; display: flex; gap: 8px">
      {A.m3chip(ic('folder', 18, t['sec']) + 'ledger-svc' + ic('chev_d', 16, t['sec'], 2.2), label='Project')}{A.m3chip(ic('branch', 18, t['sec']) + 'main' + ic('chev_d', 16, t['sec'], 2.2), label='Branch')}</div>'''
    text = (f'<span style="display: block; font-weight: 500">Token bucket</span><span style="display: block; color: {t["body"]}">{QUOTE}</span>'
            f'<span style="display: block; color: {BLt}; {MONO}; font-size: 13px; word-break: break-all">{URL}</span>')
    return top + greet + chips_row + and_composer(text, bottom=24)


B({'id': 'share', 'name': 'Share into PocketIon', 'custom': share})
print('F', len(OUT_NAMES))
