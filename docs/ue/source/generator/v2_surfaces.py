"""System surfaces outside the app: Android Live Updates, iOS widgets, Android Glance widgets."""
from v2common import *
from v2_la_watch import ring, SILVER, TRK

th = 'dark'
t = T[th]
EM, AM, BL, CO = (tone(th, k) for k in ('emerald', 'amber', 'blue', 'coral'))
NAMES = []


# ---------------------------------------------------------------- Android 16 Live Updates
def segs(done, total=7, cur_amber=True, h=6):
    out = []
    for i in range(total):
        c = '#8EB4FF' if i < done else (AM if (i == done and cur_amber) else '#3A3C40')
        out.append(f'<span style="flex: 1; height: {h}px; border-radius: {h // 2}px; background: {c}"></span>')
    return f'<div aria-hidden="true" style="display: flex; gap: 3px; align-items: center">{"".join(out)}</div>'


def notif(title, text, prog, actions='', expanded=True, time='now'):
    head = f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12.5px; color: {t["sec"]}"><span style="width: 20px; height: 20px; border-radius: 10px; background: #2A2C30; display: flex; align-items: center; justify-content: center">{mark(13, "#F4F5F6", 2.4)}</span>PocketIon · MacBook Pro · {time}{ic("chev_d" if not expanded else "chev_u", 14, t["sec"], 2.2)}</div>'
    return f'''<div style="border-radius: 24px; background: #1E2023; padding: 14px 16px; display: flex; flex-direction: column; gap: 10px">{head}
      <div style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 16px; font-weight: 600">{title}</span><span style="font-size: 14px; color: {t['body']}">{text}</span></div>{prog}{actions}</div>'''


chip = f'<span style="height: 28px; padding: 0 10px 0 6px; border-radius: 14px; background: #2A2C30; display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600">{ring(18, 4 / 7, SILVER, TRK, dot_color=AM)}<span style="{MONO}">4/7</span></span>'
status = f'<div style="position: absolute; left: 20px; right: 20px; top: 14px; display: flex; align-items: center; justify-content: space-between; font-size: 14px; font-weight: 600">{chip}<span style="{MONO}; font-size: 13px">9:41</span></div>'
acts = f'<div style="display: flex; gap: 8px; margin-top: 2px"><button style="height: 40px; padding: 0 18px; border-radius: 20px; background: #2E3033; font-size: 14px; font-weight: 600">Deny</button><button style="height: 40px; padding: 0 18px; border-radius: 20px; background: #F4F5F6; color: #08090A; font-size: 14px; font-weight: 600; display: flex; align-items: center; gap: 6px">{ic("fingerprint", 17, sw=2)}Allow</button><button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 600; color: {t["sec"]}">Open</button></div>'
body = f'''<div style="position: absolute; inset: 0; background: linear-gradient(180deg, #151820, #0A0B0D)"></div>{status}
  <div style="position: absolute; left: 0; right: 0; top: 70px; text-align: center; font-size: 64px; font-weight: 300; letter-spacing: -0.02em">9:41</div>
  <div style="position: absolute; left: 0; right: 0; top: 152px; text-align: center; font-size: 15px; color: {t['sec']}">Tuesday, 15 December</div>
  <div style="position: absolute; left: 12px; right: 12px; top: 210px; display: flex; flex-direction: column; gap: 8px">
    {notif('Add rate limiter · needs you', 'Run a command? · step 5 of 7', segs(4), acts)}
    {notif('Dark mode for settings', 'Cloud · 2 of 5 done · 1:12', segs(1, 5, False), '', True, '2m')}
    <div style="border-radius: 24px; background: #1E2023; padding: 12px 16px; display: flex; align-items: center; gap: 10px; font-size: 14px"><span style="width: 20px; height: 20px; border-radius: 10px; background: #2A2C30; display: flex; align-items: center; justify-content: center">{mark(13, "#F4F5F6", 2.4)}</span><span style="flex: 1">Fix flaky test · <span style="color: {EM}">Done</span> · 2 files</span><span style="font-size: 12.5px; color: {t['sec']}">12m</span></div>
  </div>
  <div style="position: absolute; left: 16px; right: 16px; bottom: 34px; display: flex; flex-direction: column; gap: 6px; font-size: 12.5px; color: {t['sec']}; line-height: 1.45">
    <span><b style="color: {t['ink']}">Status chip</b> — ring + step, amber dot at the gap when it needs you. Pulses once (scale 1 → 1.06 → 1).</span>
    <span><b style="color: {t['ink']}">ProgressStyle</b> — one segment per plan step; the current step is amber only while it waits for you.</span>
    <span><b style="color: {t['ink']}">Lock screen</b> shows the public version — no command text; Allow needs unlock (fingerprint / PIN) before it reaches the host.</span></div>'''
page('v2-and-live-updates', 'PocketIon v2 · Android Live Updates', body, 412, 915, th, family="Inter, Roboto, system-ui, sans-serif", font_size=16)
NAMES.append('v2-and-live-updates')


# ---------------------------------------------------------------- Widgets
def w_ios(w, h, inner, r=22):
    return f'<div style="width: {w}px; height: {h}px; border-radius: {r}px; background: linear-gradient(180deg, #1C1D20, #121315); border: 1px solid rgba(255,255,255,0.08); box-shadow: inset 0 1px 0 rgba(255,255,255,0.10); padding: 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; overflow: hidden">{inner}</div>'


def cap(lbl, sub):
    return f'<div style="display: flex; flex-direction: column; gap: 2px; margin-top: 10px"><span style="font-size: 13px; font-weight: 600">{lbl}</span><span style="font-size: 12px; color: {t["sec"]}">{sub}</span></div>'


small = w_ios(158, 158, f'''<div style="display: flex; justify-content: space-between; align-items: flex-start">{ring(40, 4 / 7, SILVER, TRK, dot_color=AM)}<span style="{MONO}; font-size: 12px; color: {t['sec']}">4/7</span></div>
  <span style="margin-top: auto; font-size: 15px; font-weight: 600; line-height: 1.2">Add rate limiter</span><span style="font-size: 12px; color: {tone(th, 'amber', True)}; font-weight: 600">Needs approval</span>''')
med_rows = ''.join(f'<div style="display: flex; align-items: center; gap: 10px; min-height: 30px">{ld}<span style="flex: 1; min-width: 0; font-size: 13.5px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{n}</span><span style="font-size: 12px; color: {c}; white-space: nowrap">{s}</span></div>' for ld, n, s, c in [
    (ring(20, 4 / 7, SILVER, TRK, dot_color=AM), 'Add rate limiter', 'Approve', tone(th, 'amber', True)),
    (ring(20, 1 / 5, SILVER, TRK), 'Dark mode for settings', '2/5 · Cloud', t['sec']),
    (ring(20, 1, EM, TRK, prompt_color=SILVER), 'Fix flaky test', 'Done', t['sec'])])
medium = w_ios(338, 158, f'<div style="display: flex; align-items: center; gap: 6px; font-size: 12px; color: {t["sec"]}">{mark(14, SILVER, 2.4)}PocketIon · {dot(EM, 6)} MacBook Pro<span style="margin-left: auto">2 running</span></div>{med_rows}')
acc_c = f'<div style="width: 64px; height: 64px; border-radius: 32px; background: rgba(255,255,255,0.12); display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 0">{ring(34, 4 / 7, "#FFFFFF", "rgba(255,255,255,0.25)", dot_color="#FFFFFF")}<span style="{MONO}; font-size: 10px">4/7</span></div>'
acc_r = f'<div style="width: 160px; height: 64px; border-radius: 14px; background: rgba(255,255,255,0.12); padding: 8px 10px; box-sizing: border-box; display: flex; flex-direction: column; gap: 2px"><span style="display: flex; align-items: center; gap: 5px; font-size: 13px; font-weight: 700">{mark(13, "#FFFFFF", 2.6)}Rate limiter</span><span style="font-size: 12px">Needs approval</span>{segs(4, 7, False, 4).replace("#8EB4FF", "#FFFFFF").replace("#3A3C40", "rgba(255,255,255,0.25)")}</div>'
acc_i = f'<div style="height: 24px; display: flex; align-items: center; gap: 6px; font-size: 14px; font-weight: 600">{mark(14, "#FFFFFF", 2.6)}Rate limiter · 4/7 · needs you</div>'

g_small = f'''<div style="width: 170px; height: 170px; border-radius: 28px; background: #1B1C1E; padding: 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 6px">
  <span style="width: 48px; height: 48px; border-radius: 16px; background: #2A2C30; display: flex; align-items: center; justify-content: center">{ring(30, 4 / 7, SILVER, TRK, dot_color=AM)}</span>
  <span style="margin-top: auto; font-size: 16px; font-weight: 500">Add rate limiter</span><span style="font-size: 13px; color: {tone(th, 'amber', True)}">Needs approval</span></div>'''
g_rows = ''.join(f'<div style="display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 12px; border-radius: {r}; background: #222326">{ld}<span style="flex: 1; min-width: 0; font-size: 14.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{n}</span>{tr}</div>' for ld, n, tr, r in [
    (ring(22, 4 / 7, SILVER, TRK, dot_color=AM), 'Add rate limiter', f'<span style="height: 30px; padding: 0 12px; border-radius: 15px; background: #F4F5F6; color: #08090A; font-size: 13px; font-weight: 600; display: flex; align-items: center">Review</span>', '16px 16px 4px 4px'),
    (ring(22, 1 / 5, SILVER, TRK), 'Dark mode for settings', f'<span style="font-size: 12.5px; color: {t["sec"]}">2/5</span>', '4px'),
    (ring(22, 1, EM, TRK, prompt_color=SILVER), 'Fix flaky test', f'<span style="font-size: 12.5px; color: {t["sec"]}">Done</span>', '4px 4px 16px 16px')])
g_med = f'<div style="width: 360px; height: 230px; border-radius: 28px; background: #1B1C1E; padding: 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 2px"><div style="display: flex; align-items: center; gap: 8px; height: 30px; padding: 0 4px; font-size: 14px">{mark(16, SILVER, 2.4)}<span style="flex: 1">PocketIon</span><span style="width: 32px; height: 32px; border-radius: 16px; background: #2A2C30; display: flex; align-items: center; justify-content: center">{ic("plus", 18, sw=2.2)}</span></div>{g_rows}</div>'

body = f'''<div style="position: absolute; inset: 0; padding: 40px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 26px">
  <div><h1 style="margin: 0; font-size: 28px; font-weight: 700; letter-spacing: -0.02em">Widgets · iOS WidgetKit & Android Glance</h1><span style="font-size: 14px; color: {t['sec']}">The app mark again, one per conversation. Tapping a row deep-links to that conversation; only “needs you” gets a button.</span></div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="display: flex; flex-direction: column">{small}{cap('iOS · small', 'Most urgent conversation')}</div>
    <div style="display: flex; flex-direction: column">{medium}{cap('iOS · medium', 'Top 3 by urgency, then recency')}</div>
    <div style="display: flex; flex-direction: column; gap: 14px; padding: 18px; border-radius: 24px; background: linear-gradient(180deg, #2B3550, #151A28)">
      <div style="display: flex; gap: 14px; align-items: center">{acc_c}{acc_r}</div>{acc_i}{cap('iOS · Lock Screen', 'Circular · rectangular · inline — vibrant, no colour')}</div>
  </div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="display: flex; flex-direction: column">{g_small}{cap('Android · 2×2', 'Glance · 28dp corners · dynamic colour off')}</div>
    <div style="display: flex; flex-direction: column">{g_med}{cap('Android · 4×2', 'Segmented list like the app; + starts a new conversation')}</div>
    <div style="flex: 1; display: flex; flex-direction: column; gap: 8px; font-size: 13px; line-height: 1.5; color: {t['body']}">
      <b style="color: {t['ink']}">Refresh</b><span>iOS: timeline reloads on push from the relay, budget-friendly (≤ 1 per minute per conversation). Android: Glance updates from the same Live Update stream.</span>
      <b style="color: {t['ink']}">Privacy</b><span>Commands never appear on widgets or the Lock Screen accessory — only titles and step counts. Approve opens the app (Face ID / fingerprint there).</span>
      <b style="color: {t['ink']}">Offline</b><span>Ring turns grey, subtitle “MacBook Pro offline · 4m”.</span></div>
  </div></div>'''
page('v2-widgets', 'PocketIon v2 · Widgets', body, 1440, 680, th, bg='#0B0C0E')
NAMES.append('v2-widgets')
print('surfaces', NAMES)
