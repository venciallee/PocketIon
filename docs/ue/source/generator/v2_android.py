"""Android 16 · Material 3 Expressive renditions (not de-blurred iOS screens)."""
from v2common import *

W, H = 412, 915
th = 'dark'
t = T[th]
CONT = '#1B1C1E'      # surfaceContainer
CONT_HI = '#222326'   # surfaceContainerHigh
OUTL = 'rgba(255,255,255,0.12)'
ROBOTO = "Inter, Roboto, system-ui, sans-serif"


def icon_btn(inner, label, href=None, extra=''):
    st = f'width: 48px; height: 48px; border-radius: 24px; display: flex; align-items: center; justify-content: center; color: {t["ink"]}; text-decoration: none; flex: none; {extra}'
    return f'<a href="{href}" aria-label="{label}" style="{st}">{inner}</a>' if href else f'<button aria-label="{label}" style="{st}">{inner}</button>'


def m3chip(inner, sel=False, href=None, label=None):
    bg = f'background: #2E3033; border: 1px solid transparent;' if sel else f'border: 1px solid {OUTL};'
    al = f' aria-label="{label}"' if label else ''
    st = f'height: 32px; padding: 0 12px 0 8px; border-radius: 8px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; color: {t["ink"]}; text-decoration: none; box-sizing: border-box; flex: none; {bg}'
    return f'<a href="{href}"{al} style="{st}">{inner}</a>' if href else f'<button{al} style="{st}">{inner}</button>'


def wavy(frac=0.57, width=380, color='#8EB4FF'):
    import math
    pts = []
    end = width * frac
    x = 0.0
    while x <= end:
        pts.append(f'{x:.1f},{5 + 2.2 * math.sin(x / 5.2):.2f}')
        x += 2
    return (f'<svg width="{width}" height="10" viewBox="0 0 {width} 10" role="img" aria-label="Running, step 5 of 7" style="display: block">'
            f'<polyline points="{" ".join(pts)}" fill="none" stroke="{color}" stroke-width="3" stroke-linecap="round"/>'
            f'<line x1="{end + 8:.1f}" y1="5" x2="{width - 2}" y2="5" stroke="#2E3033" stroke-width="3" stroke-linecap="round"/>'
            f'<circle cx="{width - 2}" cy="5" r="2" fill="{color}"/></svg>')


def seg_item(lead, title, sub, trail='', pos='mid', href='#', h=72):
    r = {'first': '20px 20px 4px 4px', 'mid': '4px', 'last': '4px 4px 20px 20px', 'only': '20px'}[pos]
    return f'<a href="{href}" style="display: flex; align-items: center; gap: 16px; min-height: {h}px; padding: 0 16px; border-radius: {r}; background: {CONT}; text-decoration: none; color: {t["ink"]}; box-sizing: border-box">{lead}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span><span style="font-size: 14px; color: {t["sec"]}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span></span>{trail}</a>'


def lead_box(inner, bg=CONT_HI):
    return f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {bg}; display: flex; align-items: center; justify-content: center; flex: none">{inner}</span>'


def input_bar(placeholder, running=True):
    trail = (f'<button aria-label="Stop agent" style="width: 48px; height: 48px; border-radius: 16px; background: {CONT_HI}; display: flex; align-items: center; justify-content: center; flex: none"><span style="width: 14px; height: 14px; border-radius: 4px; background: {tone(th,"coral")}"></span></button>'
             if running else '')
    return f'''
  <div style="position: absolute; left: 12px; right: 12px; bottom: 24px; display: flex; align-items: center; gap: 8px">
    <div style="flex: 1; height: 56px; border-radius: 28px; background: {CONT_HI}; display: flex; align-items: center; gap: 2px; padding: 0 4px; box-sizing: border-box">
      {icon_btn(ic('plus', 22, sw=2), 'Add context')}
      <span style="flex: 1; min-width: 0; font-size: 16px; color: {t['muted']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{placeholder}</span>
      {'' if running else icon_btn(ic('mic', 22), 'Voice input', extra=f'color: {t["sec"]}')}
    </div>
    {trail}
  </div>'''


def model_chip_m3(pressed=False, href='v2-and-model.dc.html'):
    """M3 assist chip with a dropdown arrow: current model + thinking level."""
    bg = f'background: {rgba(t["ink"], 0.12)}; border: 1px solid transparent;' if pressed else f'border: 1px solid {OUTL};'
    return (f'<a href="{href}" aria-label="Model: {MODEL_NAME}, thinking {MODEL_EFFORT}. Change model" style="height: 32px; max-width: 220px; padding: 0 8px 0 12px; border-radius: 8px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; color: {t["ink"]}; text-decoration: none; box-sizing: border-box; flex: none; white-space: nowrap; {bg}">'
            f'<span style="overflow: hidden; text-overflow: ellipsis">{MODEL_NAME}</span><span style="color: {t["sec"]}">· {MODEL_EFFORT}</span>{ic("chev_d", 18, t["sec"], 2.2)}</a>')


def input_bar_idle(placeholder='Ask anything, @ files, / actions', text=None, pressed=False):
    """Composer when a new turn can start: text field on top, toolbar (+, model chip, mic/send) below. Height 104."""
    txt = f'<span style="color: {t["ink"]}">{text}</span>' if text else f'<span style="color: {t["muted"]}">{placeholder}</span>'
    act = (f'<button aria-label="Send" style="width: 40px; height: 40px; border-radius: 20px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; display: flex; align-items: center; justify-content: center; flex: none">{ic("up", 20, sw=2.4)}</button>'
           if text else f'<button aria-label="Voice input" style="width: 40px; height: 40px; border-radius: 20px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}; flex: none">{ic("mic", 22)}</button>')
    return f'''
  <div style="position: absolute; left: 12px; right: 12px; bottom: 24px; border-radius: 28px; background: {CONT_HI}; padding: 16px 8px 8px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px">
    <div style="padding: 0 12px; min-height: 24px; display: flex; align-items: center; font-size: 16px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{txt}</div>
    <div style="display: flex; align-items: center; gap: 8px">
      <a href="v2-and-add-context.dc.html" aria-label="Add context and permissions" style="width: 40px; height: 40px; border-radius: 20px; background: #2B2C2F; display: flex; align-items: center; justify-content: center; color: {t["ink"]}; flex: none">{ic('plus', 22, sw=2)}</a>
      {model_chip_m3(pressed)}<span style="flex: 1"></span>{act}
    </div>
  </div>'''


def and_title(dot_tone=None, pressed=False):
    pre = dot(tone(th, dot_tone), 7) if dot_tone else ''
    br = f'<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">{S["branch"]}</svg>'
    bg = f'background: {rgba(t["ink"], 0.12)}; color: {t["ink"]};' if pressed else f'color: {t["sec"]};'
    return (f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: flex-start; color: {t["ink"]}"><span role="heading" aria-level="1" style="max-width: 100%; font-size: 20px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">Add rate limiter</span>'
            f'<a href="v2-and-chat-info.dc.html" aria-label="Where this runs: MacBook Pro, ledger-svc, branch main" aria-expanded="{str(pressed).lower()}" style="display: flex; align-items: center; gap: 5px; margin: 0 -8px; padding: 2px 8px; border-radius: 10px; font-size: 13px; text-decoration: none; {bg}">{pre}ledger-svc<span style="opacity: 0.6">·</span>{br}main{ic("chev_d", 14, t["sec"], 2.4)}</a></div>')


# ------------------------------------------------------------------ chat with approval
def chat():
    body = f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">
    {icon_btn(ic('arrow_back', 24, sw=2), 'Back', 'v2-and-home.dc.html')}
    {and_title()}
    {m3chip(f'<span style="{MONO}; font-size: 13px; color: {tone(th,"emerald",True)}">+128</span><span style="{MONO}; font-size: 13px; color: {tone(th,"coral",True)}">−14</span>', href='v2-and-artifacts.dc.html', label='Artifacts, 128 added, 14 removed')}
    {icon_btn(ic('more_v', 22), 'More options')}
  </div>
  <div style="position: absolute; left: 16px; right: 16px; top: 110px; display: flex; flex-direction: column; gap: 6px">
    <div style="display: flex; justify-content: space-between; font-size: 13px"><span><span style="color: {tone(th,'amber',True)}; font-weight: 600">Needs approval</span><span style="color: {t['sec']}"> · 4 of 7 done</span></span><span style="{MONO}; font-size: 12px; color: {t['sec']}">2:41</span></div>
    {seg(th, 4, 7, 'amber', h=4, gap=4)}
  </div>
  <div style="position: absolute; left: 16px; right: 16px; top: 152px; bottom: 336px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">
    <div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: {CONT_HI}; padding: 12px 16px; font-size: 16px">Add a token-bucket limiter to POST /transfers. Per tenant, p99 under 5 ms.</div>
    <p style="margin: 0; font-size: 16px; color: {t['body']}">Plan approved with your 2 comments. Tests pass — next is a load test, which needs your OK.</p>
    <div style="display: flex; flex-direction: column; gap: 2px">
      {seg_item(lead_box(fi('doc', 20, tone(th,'violet'))), 'Implementation Plan', 'v2 · Approved · 2 comments', ic('chev_r', 20, t['sec'], 2), 'first', 'v2-and-artifacts.dc.html', 68)}
      {seg_item(lead_box(fi('check', 20, tone(th,'emerald'))), '4 of 7 steps done', 'go test ./internal/... · 42 passed', ic('chev_d', 20, t['sec'], 2), 'last', '#', 68)}
    </div>
  </div>

  <section aria-label="Approval: Run this command?" style="position: absolute; left: 12px; right: 12px; bottom: 96px; border-radius: 28px; background: {CONT_HI}; border: 1px solid {OUTL}; padding: 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px">
    <div style="display: flex; align-items: center; gap: 12px">
      {lead_box(fi('terminal', 20, tone(th,'amber')), rgba(tone(th,'amber'), 0.14))}
      <span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">Run this command?</span><span style="font-size: 13px; color: {t['sec']}">MacBook Pro · ledger-svc</span></span>
      {icon_btn(ic('edit', 20), 'Edit command', extra=f'color: {t["sec"]}')}
    </div>
    <code style="display: block; {MONO}; font-size: 13px; line-height: 1.5; color: {t['body']}; background: {t['code']}; border-radius: 12px; padding: 10px 12px; white-space: pre-wrap">vegeta attack -rate=2000/s -duration=30s
  | vegeta report</code>
    <div role="group" aria-label="Approve or deny" style="display: flex; gap: 8px"><button style="width: 120px; height: 56px; border-radius: 28px; background: #2E3033; font-size: 15px; font-weight: 600; text-align: center">Deny</button><button aria-label="Allow, confirms with fingerprint or screen lock" style="flex: 1; height: 56px; border-radius: 28px; background: {t['cta_bg']}; color: {t['cta_fg']}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 15px; font-weight: 600">{ic('fingerprint', 20, sw=2)}Allow</button></div>
  </section>''' + input_bar('Reply to steer, or queue…')
    page('v2-and-chat', 'PocketIon v2 · Android chat', body, W, H, th, family=ROBOTO, font_size=16)


# ------------------------------------------------------------------ home
def home():
    body = f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">
    {icon_btn(ic('menu', 24, sw=2), 'Open navigation drawer')}
    {m3chip(dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 16, t['sec'], 2.2), label='Host: MacBook Pro, online')}
    {icon_btn(ic('search', 22), 'Search')}
  </div>
  <div style="position: absolute; left: 24px; right: 24px; top: 250px; display: flex; flex-direction: column; gap: 8px">
    {app_icon(th, 48)}
    <span style="margin-top: 12px; font-size: 16px; color: {t['sec']}">Welcome back, Alex</span>
    <h1 style="margin: 0; font-size: 32px; line-height: 40px; font-weight: 500; letter-spacing: -0.01em">I’m PocketIon, your Personal Dev Agent.</h1>
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 156px; display: flex; flex-direction: column; gap: 2px">
    <span style="padding: 0 4px 8px; font-size: 14px; font-weight: 600; color: {t['sec']}">Needs you</span>
    {seg_item(lead_box(fi('terminal', 20, tone(th,'amber')), rgba(tone(th,'amber'), 0.14)), 'Add rate limiter to /transfers', 'Approve a command · 3m', ic('chev_r', 20, t['sec'], 2), 'first', 'v2-and-chat.dc.html')}
    {seg_item(lead_box(arc(th, 18)), 'Dark mode for settings page', 'Cloud · 2 of 5 done', ic('chev_r', 20, t['sec'], 2), 'last')}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 92px; display: flex; gap: 8px">
    {m3chip(ic('folder', 18, t['sec']) + 'ledger-svc' + ic('chev_d', 16, t['sec'], 2.2), label='Project')}
    {m3chip(ic('branch', 18, t['sec']) + 'main' + ic('chev_d', 16, t['sec'], 2.2), label='Branch')}
  </div>''' + input_bar('Ask anything, @ files, / actions', running=False)
    page('v2-and-home', 'PocketIon v2 · Android home', body, W, H, th, family=ROBOTO, font_size=16)


# ------------------------------------------------------------------ artifacts bottom sheet
def artifacts():
    def frow(key, name, folder, add, rem, pos, tag=''):
        tg = f'<span style="height: 20px; padding: 0 6px; border-radius: 6px; border: 1px solid {OUTL}; font-size: 11px; color: {t["sec"]}; display: inline-flex; align-items: center; margin-left: 6px">{tag}</span>' if tag else ''
        trail = f'<span style="{MONO}; font-size: 13px"><span style="color: {tone(th,"emerald",True)}">+{add}</span> <span style="color: {tone(th,"coral",True)}">−{rem}</span></span>'
        return seg_item(lead_box(lang(key, 20, th)), f'<span style="{MONO}; font-size: 15px">{name}</span>{tg}', f'<span style="{MONO}; font-size: 12.5px">{folder}</span>', trail, pos, '#', 64)

    body = f'''
  <div aria-hidden="true" style="position: absolute; inset: 0; padding: 40px 16px; display: flex; flex-direction: column; gap: 14px"><div style="height: 64px; display: flex; align-items: center; font-size: 20px">Add rate limiter</div><div style="align-self: flex-end; width: 260px; height: 64px; border-radius: 20px; background: {CONT_HI}"></div></div>
  <div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.6)"></div>
  <section aria-label="Artifacts" style="position: absolute; left: 0; right: 0; top: 64px; bottom: 0; border-radius: 28px 28px 0 0; background: #141517; padding: 0 12px 24px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; overflow: hidden">
    <span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: #6E7076; margin: 16px 0 4px; flex: none"></span>
    <div style="display: flex; align-items: center; padding: 0 4px 0 12px"><span style="flex: 1; display: flex; flex-direction: column"><h2 style="margin: 0; font-size: 24px; font-weight: 500">Artifacts</h2><span style="font-size: 14px; color: {t['sec']}">Add rate limiter · 8 items</span></span>{icon_btn(ic('close', 22, sw=2), 'Close', 'v2-and-chat.dc.html')}</div>
    <div role="radiogroup" aria-label="Filter" style="display: flex; gap: 8px; padding: 0 4px">
      {m3chip(ic('check', 18, sw=2.4) + 'All 8', sel=True)}{m3chip('Docs 3').replace('padding: 0 12px 0 8px', 'padding: 0 12px')}{m3chip('Code 4').replace('padding: 0 12px 0 8px', 'padding: 0 12px')}{m3chip('Media 1').replace('padding: 0 12px 0 8px', 'padding: 0 12px')}
    </div>
    <span style="padding: 6px 16px 0; font-size: 14px; font-weight: 600; color: {t['sec']}">Documents</span>
    <div style="display: flex; flex-direction: column; gap: 2px">
      {seg_item(lead_box(fi('doc', 20, tone(th,'amber'))), 'Rate Limiter Design', 'Draft · needs your review', ic('chev_r', 20, t['sec'], 2), 'first', '#', 64)}
      {seg_item(lead_box(fi('doc', 20, tone(th,'violet'))), 'Implementation Plan', 'v2 · Approved · 2 comments', ic('chev_r', 20, t['sec'], 2), 'mid', '#', 64)}
      {seg_item(lead_box(fi('doc', 20, tone(th,'emerald'))), 'Walkthrough', 'Ready · 1 recording', ic('chev_r', 20, t['sec'], 2), 'last', '#', 64)}
    </div>
    <div style="display: flex; justify-content: space-between; padding: 6px 16px 0; font-size: 14px; font-weight: 600; color: {t['sec']}"><span>Code changes · 4 files</span><span style="{MONO}"><span style="color: {tone(th,'emerald',True)}">+128</span> <span style="color: {tone(th,'coral',True)}">−14</span></span></div>
    <div style="display: flex; flex-direction: column; gap: 2px">
      {frow('go', 'ratelimit.go', 'middleware/', 96, 4, 'first')}
      {frow('go', 'transfers.go', 'router/', 18, 6, 'mid')}
      {frow('go', 'ratelimit_test.go', 'middleware/', 10, 2, 'mid', 'test')}
      {frow('yaml', 'limits.yaml', 'config/', 4, 2, 'last')}
    </div>
    <button style="align-self: center; height: 40px; padding: 0 16px; border-radius: 20px; color: {t['ink']}; font-size: 14px; font-weight: 600; display: flex; align-items: center; gap: 6px">Review all changes{ic('chev_r', 18, t['sec'], 2)}</button>
  </section>'''
    page('v2-and-artifacts', 'PocketIon v2 · Android artifacts', body, W, H, th, family=ROBOTO, font_size=16)


def home_many():
    rows = [('terminal', 'Add rate limiter to /transfers', 'Approve a command · 12m', 'first'), ('globe', 'Checkout flow e2e', 'Allow browser action · 8m', 'mid'), ('chat', 'Migrate to Vite 7', 'Answer a question · 3m', 'mid')]
    items = ''.join(seg_item(lead_box(fi(g, 20, tone(th, 'amber')), rgba(tone(th, 'amber'), 0.14)), ttl, f'<span style="color: {tone(th, "amber", True)}">{sub}</span>', ic('chev_r', 20, t['sec'], 2), pos, 'v2-and-chat.dc.html') for g, ttl, sub, pos in rows)
    items += seg_item(lead_box(dot(tone(th, 'amber'), 8)), '2 more waiting', 'See all in Activity', ic('chev_r', 20, t['sec'], 2), 'last', '#', 60)
    body = f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; justify-content: space-between">
    {icon_btn(ic('menu', 24, sw=2), 'Open navigation drawer')}{m3chip(dot(tone(th,'emerald'), 8) + 'MacBook Pro' + ic('chev_d', 16, t['sec'], 2.2), label='Host')}{icon_btn(ic('search', 22), 'Search')}</div>
  <div style="position: absolute; left: 20px; right: 20px; top: 118px; display: flex; align-items: center; gap: 14px">{app_icon(th, 40)}<span style="display: flex; flex-direction: column"><span style="font-size: 14px; color: {t['sec']}">Welcome back, Alex</span><span style="font-size: 22px">5 things need you</span></span></div>
  <div style="position: absolute; left: 12px; right: 12px; top: 190px; display: flex; flex-direction: column; gap: 2px">
    <div style="display: flex; align-items: center; justify-content: space-between; padding: 0 4px 8px 4px"><span style="font-size: 14px; font-weight: 600; color: {t['sec']}">Needs you · 5 · oldest first</span><a href="v2-and-review-asks.dc.html" style="height: 32px; padding: 0 14px; border-radius: 16px; background: #2B2C2F; display: flex; align-items: center; font-size: 14px; font-weight: 500; color: {t['ink']}; text-decoration: none">Approve all</a></div>{items}
    <span style="padding: 10px 4px 0; font-size: 13px; color: {t['sec']}; line-height: 1.45">Approve all lists every command first. Risky ones stay off until you turn them on.</span>
    <span style="padding: 14px 4px 8px; font-size: 14px; font-weight: 600; color: {t['sec']}">Running · 2</span>
    {seg_item(lead_box(arc(th, 18)), 'Dark mode for settings page', 'Cloud · 2 of 5 done', ic('chev_r', 20, t['sec'], 2), 'only')}
  </div>
  <div style="position: absolute; left: 12px; right: 12px; bottom: 92px; display: flex; gap: 8px">
    {m3chip(ic('folder', 18, t['sec']) + 'ledger-svc' + ic('chev_d', 16, t['sec'], 2.2), label='Project')}
    {m3chip(ic('branch', 18, t['sec']) + 'main' + ic('chev_d', 16, t['sec'], 2.2), label='Branch')}
  </div>''' + input_bar('Ask anything, @ files, / actions', running=False)
    page('v2-and-home-many', 'PocketIon v2 · Android home · many approvals', body, W, H, th, family=ROBOTO, font_size=16)


chat()
home()
home_many()
artifacts()
print('android ok')
