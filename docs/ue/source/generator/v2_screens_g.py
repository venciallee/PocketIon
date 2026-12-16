"""Completeness pass G: Approve all from Home, with every command visible first.

One sheet lists every waiting ask. Safe ones start checked; risky ones (merge, delete, push,
rm -rf, --network host, writes outside the workspace) start unchecked; questions can't be
batch-approved. One Face ID / fingerprint allows the checked ones. Each Allow goes through
the same path as the notification action (store.resolveNotificationApprovalAction)."""
from v2_dsl import *
import v2_android as A

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


SEC, INK, MUT = t['sec'], t['ink'], t['muted']
AMt, COt, EMt = tone(th, 'amber', True), tone(th, 'coral', True), tone(th, 'emerald', True)

ASKS = [  # (glyph, title, detail, mono?, state)  state: on / risky / answer
    ('terminal', 'Add rate limiter to /transfers', 'vegeta attack -rate=2000/s -duration=30s', True, 'on'),
    ('globe', 'Checkout flow e2e', 'Browser · click “Accept cookies” on redis.io', False, 'on'),
    ('terminal', 'Fix flaky test', 'go test ./internal/... -run TestSettle -count=200', True, 'on'),
    ('terminal', 'Ship rate limiter', 'gh pr merge 42 --squash --delete-branch', True, 'risky'),
    ('chat', 'Migrate to Vite 7', 'Asks which bundler config to keep', False, 'answer'),
]


def check(on, plat):
    if on:
        return (f'<span role="checkbox" aria-checked="true" style="width: 22px; height: 22px; border-radius: {11 if plat == "ios" else 6}px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center; flex: none">{ic("check", 14, sw=3)}</span>')
    return f'<span role="checkbox" aria-checked="false" style="width: 22px; height: 22px; border-radius: {11 if plat == "ios" else 6}px; border: 2px solid {MUT}; box-sizing: border-box; display: block; flex: none"></span>'


def ask_row(plat, g, title, detail, mono, state, last=False):
    ios = plat == 'ios'
    risky = state == 'risky'
    answer = state == 'answer'
    lead = check(state == 'on', plat) if not answer else f'<span style="width: 22px; display: flex; justify-content: center; color: {MUT}">{fi("chat", 16, MUT)}</span>'
    det = f'<span style="font-size: {12 if mono else 13}px; color: {t["body"] if mono else SEC}; {MONO if mono else ""}; line-height: 1.4; overflow-wrap: anywhere">{detail}</span>'
    tag = ''
    if risky:
        tag = f'<span style="display: flex; align-items: center; gap: 5px; font-size: 12px; font-weight: 600; color: {COt}">{fi("warn", 12, tone(th, "coral"))}Merges into main · deletes the branch</span>'
    if answer:
        tag = f'<span style="font-size: 12px; font-weight: 600; color: {SEC}">Needs your answer — open it</span>'
    trail = ic('chev_r', 14, MUT, 2.4) if answer or risky else ''
    title_c = SEC if answer else INK
    row = (f'<div style="display: flex; align-items: flex-start; gap: {12 if ios else 16}px; padding: 12px {12 if ios else 16}px 12px 16px">'
           f'<span style="padding-top: 1px">{lead}</span>'
           f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 3px"><span style="font-size: 15px; font-weight: {600 if ios else 500}; color: {title_c}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{det}{tag}</span>'
           f'<span style="padding-top: 2px">{trail}</span></div>')
    div = '' if last else f'<div style="height: 1px; background: {t["hair"]}; margin-left: {50 if ios else 54}px"></div>'
    return row + div


def approve_all(plat):
    ios = plat == 'ios'
    rows = ''.join(ask_row(plat, *a, last=(i == len(ASKS) - 1)) for i, a in enumerate(ASKS))
    note = f'<p style="margin: 0; padding: 0 4px; font-size: 13px; line-height: 1.45; color: {SEC}">Check what will run. Risky asks stay off until you turn them on; questions need an answer.</p>'
    if ios:
        hdr = (f'<div style="display: flex; align-items: center; height: 44px"><button style="width: 72px; text-align: left; padding-left: 4px; font-size: 16px; color: {INK}">Cancel</button>'
               f'<span style="flex: 1; text-align: center; font-size: 17px; font-weight: 600">Approve all</span><span style="width: 72px"></span></div>')
        group = f'<div role="list" style="border-radius: 22px; {lg_card(th)}">{rows}</div>'
        btns = f'<div style="display: flex">{btn("Allow 3", "mono", "ios", h=50, icon="faceid", grow=True)}</div>'
        sheet = (f'<section aria-label="Approve all" style="position: absolute; left: 8px; right: 8px; bottom: 8px; top: 124px; z-index: 4; border-radius: 44px; padding: 8px 16px 22px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; {lg_sheet(th)}">'
                 f'<span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: rgba(255,255,255,0.28)"></span>{hdr}{note}{group}<span style="flex: 1"></span>{btns}</section>')
        scrim = '<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.4); z-index: 2"></div>'
        return ios_page_behind(th, 'home') + scrim + sheet
    hdr = (f'<div style="display: flex; align-items: center; height: 48px; padding: 0 0 0 8px"><span style="flex: 1; font-size: 22px">Approve all</span>'
           f'{A.icon_btn(ic("close", 22, sw=2), "Cancel")}</div>')
    group = f'<div role="list" style="border-radius: 20px; background: #1B1C1E">{rows}</div>'
    btns = (f'<button aria-label="Allow 3, confirms with fingerprint or screen lock" style="width: 100%; height: 56px; border-radius: 28px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 16px; font-weight: 500">{ic("fingerprint", 20, sw=2)}Allow 3</button>')
    sheet = (f'<section aria-label="Approve all" style="position: absolute; left: 0; right: 0; bottom: 0; top: 150px; z-index: 4; border-radius: 28px 28px 0 0; background: #141517; padding: 10px 16px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">'
             f'<span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.3)"></span>{hdr}{note}{group}<span style="flex: 1"></span>{btns}</section>')
    behind = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">'
              f'{A.icon_btn(ic("menu", 24, sw=2), "Menu")}{A.m3chip(dot(tone(th, "emerald"), 8) + "MacBook Pro" + ic("chev_d", 16, SEC, 2.2), label="Host")}{A.icon_btn(ic("search", 22), "Search")}</div>'
              f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.45); z-index: 2"></div>')
    return behind + sheet


B({'id': 'review-asks', 'name': 'Approve all (checked list)', 'custom': approve_all})
print('G', len(OUT_NAMES))
