"""Android 16 · Material 3 Expressive renditions (not de-blurred iOS screens)."""
from v2common import *

W, H = 412, 915
th = 'dark'
t = T[th]
CONT = '#1B1C1E'      # surfaceContainer
CONT_HI = '#222326'   # surfaceContainerHigh
OUTL = 'rgba(255,255,255,0.12)'
ROBOTO = "Roboto, Inter, system-ui, sans-serif"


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


def _act(kind):
    """The one button of the composer, always in the box and always in the same place: 48 to touch, a circle of 40 when it is send or stop."""
    if kind == 'mic':
        return f'<button aria-label="Voice input" style="width: 48px; height: 48px; border-radius: 24px; display: flex; align-items: center; justify-content: center; color: {t["ink"]}; flex: none">{ic("mic", 24, sw=2)}</button>'
    look, inner = ((f'background: {t["cta_bg"]}; color: {t["cta_fg"]}', ic("up", 22, sw=2.4)) if kind == 'send' else (f'background: {t["cta_bg"]}; color: {t["cta_fg"]}', ic("check", 22, sw=2.4)) if kind == 'save'
                   else (f'background: {rgba(t["ink"], 0.10)}', f'<span style="width: 13px; height: 13px; border-radius: 3px; background: {tone(th, "coral")}"></span>'))
    return (f'<button aria-label="{ {"send": "Send", "stop": "Stop agent", "save": "Save"}[kind] }" style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center; flex: none">'
            f'<span style="width: 40px; height: 40px; border-radius: 20px; {look}; display: flex; align-items: center; justify-content: center">{inner}</span></button>')


def input_bar(placeholder, running=True):
    return f'''
  <div style="position: absolute; left: 16px; right: 16px; bottom: 24px">
    <div style="height: 56px; border-radius: 28px; background: {CONT_HI}; display: flex; align-items: center; gap: 2px; padding: 0 4px; box-sizing: border-box">
      {icon_btn(ic('plus', 22, sw=2), 'Add context')}
      <span style="flex: 1; min-width: 0; font-size: 16px; color: {t['muted']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{placeholder}</span>
      {_act('stop' if running else 'mic')}
    </div>
  </div>'''


def model_chip_m3(pressed=False, href='v2-and-model.dc.html'):
    """M3 assist chip with a dropdown arrow: current model + thinking level."""
    bg = f'background: {rgba(t["ink"], 0.12)}; border: 1px solid transparent;' if pressed else f'border: 1px solid {OUTL};'
    return (f'<a href="{href}" aria-label="Model: {MODEL_NAME}, thinking {MODEL_EFFORT}. Change model" style="height: 32px; padding: 0 8px 0 12px; border-radius: 8px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 500; color: {t["ink"]}; text-decoration: none; box-sizing: border-box; flex: none; white-space: nowrap; {bg}">'
            f'<span style="overflow: hidden; text-overflow: ellipsis">{MODEL_NAME}</span><span style="color: {t["sec"]}">· {MODEL_EFFORT}</span>{ic("chev_d", 18, t["sec"], 2.2)}</a>')


def input_bar_idle(placeholder='Ask anything, @ files, / actions', text=None, pressed=False, top='', bottom=24, act=None):
    """Composer with two lines or more: the text, below it the row that is there with one line too. The box is always as wide as the page."""
    txt = f'<span style="color: {t["ink"]}">{text}</span>' if text else f'<span style="color: {t["muted"]}">{placeholder}</span>'
    return f'''
  <div style="position: absolute; left: 16px; right: 16px; bottom: {bottom}px; border-radius: 28px; background: {CONT_HI}; padding: 16px 4px 4px; box-sizing: border-box; display: flex; flex-direction: column; gap: 4px">
    {top}<div style="padding: 0 12px; min-height: 24px; font-size: 16px; line-height: 1.4">{txt}</div>
    <div style="display: flex; align-items: center; gap: 8px">
      <a href="v2-and-add-context.dc.html" aria-label="Add context and permissions" style="width: 48px; height: 48px; border-radius: 24px; display: flex; align-items: center; justify-content: center; color: {t["ink"]}; flex: none">{ic('plus', 24, sw=2)}</a>
      {model_chip_m3(pressed)}<span style="flex: 1"></span>{_act(act or ('send' if text else 'mic'))}
    </div>
  </div>'''


def and_title(dot_tone=None, pressed=False, title='Add rate limiter'):
    pre = dot(tone(th, dot_tone), 7) if dot_tone else ''
    br = f'<svg width="13" height="13" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true">{S["branch"]}</svg>'
    bg = f'background: {rgba(t["ink"], 0.12)}; color: {t["ink"]};' if pressed else f'color: {t["sec"]};'
    return (f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; align-items: flex-start; color: {t["ink"]}"><span role="heading" aria-level="1" style="max-width: 100%; font-size: 20px; font-weight: 500; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>'
            f'<a href="v2-and-chat-location.dc.html" aria-label="Where this runs: MacBook Pro, ledger-svc, branch main" aria-expanded="{str(pressed).lower()}" style="display: flex; align-items: center; gap: 5px; margin: 0 -8px; padding: 2px 8px; border-radius: 10px; font-size: 13px; text-decoration: none; {bg}">{pre}ledger-svc<span style="opacity: 0.6">·</span>{br}main{ic("chev_d", 14, t["sec"], 2.4)}</a></div>')


def chat_bar(title='Add rate limiter'):
    """The conversation's top bar: back, title over project · branch, more."""
    return (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">'
            f'{icon_btn(ic("arrow_back", 24, sw=2), "Back")}{and_title(title=title)}{icon_btn(ic("more_v", 22), "More options")}</div>')


# ------------------------------------------------------------------ chat with approval
def chat():
    """Waiting for an approval (v3 Simple): see v2_approval."""
    import v2_approval as AP
    import v2_process as PR
    PR.PLAT = 'and'
    summ = PR.summary(th, 'done', 'Worked for 2m 41s', open_=False)
    PR.PLAT = 'ios'
    body = f'''
  <div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">
    {icon_btn(ic('arrow_back', 24, sw=2), 'Back', 'v2-and-home.dc.html')}
    {and_title()}
    {icon_btn(ic('more_v', 22), 'More options')}
  </div>
  <div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 350px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">
    <div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: #18191B; padding: 10px 14px; font-size: 16px">Add a token-bucket limiter to POST /transfers. Per tenant, p99 under 5 ms.</div>
    {summ}
    <p style="margin: 0; font-size: 16px; line-height: 1.45; color: {t['body']}">Tests pass. Next is a load test against staging, which needs your OK.</p>
  </div>
  {AP.panel(th, 'and', 'Run this command?', ['vegeta attack -rate=2000/s -duration=30s | vegeta report'])}''' + input_bar(AP.PLACEHOLDER)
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
  <div style="position: absolute; left: 16px; right: 16px; bottom: 156px; display: flex; flex-direction: column; gap: 2px">
    {list_head(th, 'Needs you · 1', list_action(th, 'approve', 1, 1, plat='and'), 'and')}
    {seg_item(lead_box(fi('terminal', 20, tone(th,'amber')), rgba(tone(th,'amber'), 0.14)), 'Add rate limiter to /transfers', f'<span style="color: {tone(th, "amber", True)}">Run a command · 3m</span>', ic('chev_r', 20, t['sec'], 2), 'only', 'v2-and-chat.dc.html', 64)}
  </div>
  <div style="position: absolute; left: 16px; right: 16px; bottom: 92px; display: flex; gap: 8px">
    {m3chip(ic('folder', 18, t['sec']) + 'ledger-svc' + ic('chev_d', 16, t['sec'], 2.2), label='Project')}
    {m3chip(ic('branch', 18, t['sec']) + 'main' + ic('chev_d', 16, t['sec'], 2.2), href='v2-and-branch-picker.dc.html', label='Branch: main')}
  </div>''' + input_bar('Ask anything, @ files, / actions', running=False)
    page('v2-and-home', 'PocketIon v2 · Android home', margins(body, 'and'), W, H, th, family=ROBOTO, font_size=16)


# The Artifacts sheet is drawn in v2_popups.py.


chat()
home()
print('android ok')
