"""Completeness pass C: Diff view — conversation changes, single file, load states, revert."""
from v2_dsl import *
import v2_android as A

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


EM, AM, CO, BL = (tone(th, k) for k in ('emerald', 'amber', 'coral', 'blue'))
EMt, AMt, COt, BLt = (tone(th, k, True) for k in ('emerald', 'amber', 'coral', 'blue'))
CHIP_BG = 'rgba(255,255,255,0.10)'

HUNK = [('@', '', '@@ -0,0 +1,96 @@ package middleware'),
        ('+', 12, 'type Limiter struct {'),
        ('+', 13, '    store  Store'),
        ('+', 14, '    limits map[string]Rate'),
        ('+', 15, '}'),
        ('+', 16, ''),
        ('+', 17, 'func (l *Limiter) Allow(t string) bool {'),
        ('+', 18, '    r := l.limits[t]'),
        ('+', 19, '    return l.store.Take(t, r.Burst, r.Per)')]
HUNK2 = [('+', 20, '}'), ('@', '', '@@ -41,6 +105,9 @@ func Wrap(h http.Handler)'),
         (' ', 105, 'tenant := r.Header.Get("X-Tenant")'),
         ('-', 106, 'h.ServeHTTP(w, r)'),
         ('+', 106, 'if !l.Allow(tenant) {'),
         ('+', 107, '    w.Header().Set("Retry-After", "1")'),
         ('+', 108, '    http.Error(w, "rate limited", 429)')]


def dl(kind, no, txt, sel=False, fs=12.5):
    tint = {'+': 'rgba(111,216,166,0.09)', '-': 'rgba(240,113,103,0.10)', ' ': 'transparent', '@': 'transparent'}[kind]
    bar = {'+': '#6FD8A6', '-': '#F07167', ' ': 'transparent', '@': 'transparent'}[kind]
    fg = '#8B8D93' if kind == '@' else t['body']
    sg = {'+': '+', '-': '−', ' ': '', '@': ''}[kind]
    return (f'<div style="display: flex; min-height: 24px; align-items: center; background: {tint}; box-shadow: inset 2px 0 0 {bar}; color: {fg}; {MONO}; font-size: {fs}px; white-space: pre">'
            f'<span style="width: 36px; flex: none; text-align: right; padding-right: 10px; color: #5E6066; font-size: 11px">{no}</span>'
            f'<span style="width: 14px; flex: none; color: {bar if kind in "+-" else fg}">{sg}</span><span style="overflow: hidden; text-overflow: ellipsis; {"font-style: italic; font-size: 11.5px;" if kind == "@" else ""}">{txt}</span></div>')


def unchanged(n, plat):
    return f'<button style="width: 100%; height: 30px; display: flex; align-items: center; justify-content: center; gap: 6px; color: {t["sec"]}; font-size: 12px">{ic("chev_d", 13, sw=2.4)}{n} unchanged lines</button>'


def comment_box(plat):
    bg = '#1E1F22' if plat == 'ios' else A_HI
    return f'''<div style="margin: 6px 8px 8px; border-radius: {16 if plat == 'ios' else 12}px; background: {bg}; border: 1px solid rgba(255,255,255,0.16); padding: 10px 10px 8px 12px; display: flex; flex-direction: column; gap: 8px; font-family: Inter, system-ui, sans-serif">
      <span style="font-size: 12px; color: {t['sec']}">Line 18 · ratelimit.go</span>
      <span style="font-size: 14.5px; line-height: 1.4">What happens if the tenant has no entry in limits?<span style="display: inline-block; width: 2px; height: 16px; background: {t['ink']}; vertical-align: -3px; margin-left: 1px"></span></span>
      <div style="display: flex; align-items: center; justify-content: flex-end; gap: 6px">{btn('Cancel', 'text', plat, h=32, fs=13)}{btn('Send to agent', 'mono', plat, h=32, fs=13, icon='up')}</div></div>'''


def file_head(key, name, d, a, r, plat, open_=True, more=True):
    chev = ic('chev_u' if open_ else 'chev_d', 16, t['sec'], 2.2)
    lead_ = (f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}; border: 1px solid {t["hair"]}; box-sizing: border-box; display: flex; align-items: center; justify-content: center; flex: none">{lang(key, 18, th)}</span>' if plat == 'ios'
             else f'<span style="width: 40px; height: 40px; border-radius: 12px; background: {A_HI}; display: flex; align-items: center; justify-content: center; flex: none">{lang(key, 22, th)}</span>')
    return f'''<div style="display: flex; align-items: center; gap: 10px; min-height: {54 if plat == 'ios' else 64}px; padding: 0 8px 0 12px">{lead_}
      <span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="{MONO}; font-size: 14px; font-weight: 600">{name}</span><span style="{MONO}; font-size: 11.5px; color: {t['sec']}">{d}</span></span>
      <span style="{MONO}; font-size: 12.5px"><span style="color: {EMt}">+{a}</span> <span style="color: {COt}">−{r}</span></span>
      {f'<button aria-label="More actions for {name}" style="width: 32px; height: 32px; display: flex; align-items: center; justify-content: center; color: {t["sec"]}">{ic("more", 18)}</button>' if more else ''}
      <button aria-expanded="{str(open_).lower()}" aria-label="Toggle {name}" style="width: 28px; height: 32px; display: flex; align-items: center; justify-content: center">{chev}</button></div>'''


def file_card(head_html, body_html, plat):
    if plat == 'ios':
        return f'<section style="border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; overflow: hidden">{head_html}{body_html}</section>'
    return f'<section style="border-radius: 16px; background: {A_CONT}; overflow: hidden">{head_html}{body_html}</section>'


def diff_review(plat):
    body = (f'<div style="background: {t["code"]}; border-top: 1px solid {t["hair"]}; padding: 4px 0">' + ''.join(dl(*x) for x in HUNK) + '</div>'
            + f'<div style="background: {t["code"]}">' + unchanged(64, plat) + '</div>' + f'<div style="background: {t["code"]}; padding: 0 0 4px">' + ''.join(dl(*x) for x in HUNK2[1:7]) + '</div>')
    f1 = file_card(file_head('go', 'ratelimit.go', 'internal/middleware/', 96, 4, plat), body, plat)
    rest = ''.join(file_card(file_head(k, n, d, a, r, plat, False), '', plat) for k, n, d, a, r in [('go', 'transfers.go', 'router/', 18, 6), ('go', 'ratelimit_test.go', 'internal/middleware/', 10, 2), ('yaml', 'limits.yaml', 'config/', 4, 2)])
    content = f'<div style="display: flex; flex-direction: column; gap: 8px">{f1}{rest}</div>'
    summary = f'<div style="display: flex; align-items: center; gap: 10px; font-size: 13px; color: {t["sec"]}"><span style="flex: 1">4 files · <span style="{MONO}; color: {EMt}">+128</span> <span style="{MONO}; color: {COt}">−14</span> · since your first message</span></div>'
    bar = f'<div role="img" aria-label="128 added, 14 removed" style="display: flex; gap: 2px; height: 4px; border-radius: 2px; overflow: hidden"><span style="flex: 128; background: {EM}"></span><span style="flex: 14; background: {CO}"></span></div>'
    if plat == 'ios':
        top = f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic("back", 20, sw=2.4), "Back")}<span style="flex: 1; text-align: center; font-size: 17px; font-weight: 700">Conversation changes</span>{gpill(th, ic("list", 16) + "Go to file", h=40, pad="0 14px", fs=14)}</div>'
        return mist(th, 110) + top + f'<div style="position: absolute; left: 12px; right: 12px; top: 112px; bottom: 0; display: flex; flex-direction: column; gap: 10px; overflow: hidden">{summary}{bar}{content}</div>'
    top = f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 20px">Conversation changes</span><span style="font-size: 13px; color: {t["sec"]}">Add rate limiter</span></span>{A.icon_btn(ic("list", 22), "Go to file")}{A.icon_btn(ic("more_v", 22), "More")}</div>'
    return top + f'<div style="position: absolute; left: 12px; right: 12px; top: 112px; bottom: 0; display: flex; flex-direction: column; gap: 10px; overflow: hidden">{summary}{bar}{content}</div>'


B({'id': 'diff-review', 'name': 'Diff · conversation changes', 'custom': diff_review})


def file_diff(plat):
    lines = HUNK + HUNK2
    ident = f'''<div style="display: flex; align-items: center; gap: 10px">{lead(("lang", "go"), plat)}
      <span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="{MONO}; font-size: 15px; font-weight: 600">ratelimit.go</span><span style="font-size: 12.5px; color: {t['sec']}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis"><span style="{MONO}">internal/middleware/</span> · <span style="{MONO}; color: {EMt}">+96</span> <span style="{MONO}; color: {COt}">−4</span></span></span>
      {(gpill(th, 'Done', h=36, pad='0 14px', fs=14, nested=True) if plat == 'ios' else btn('Done', 'text', 'and', h=40, fs=14))}</div>'''
    tabs = f'''<div style="display: flex; gap: 4px">{''.join(f'<span style="height: 30px; padding: 0 14px; border-radius: 15px; display: flex; align-items: center; font-size: 13px; font-weight: 600; {("background: " + t["cta_bg"] + "; color: " + t["cta_fg"] + ";") if i == 0 else ("color: " + t["sec"] + ";")}">{x}</span>' for i, x in enumerate(["Diff", "File"]))}</div>'''
    code = f'<div style="margin: 0 -14px; background: {t["code"]}; border-top: 1px solid {t["hair"]}; padding: 6px 0; flex: 1; overflow: hidden">' + ''.join(dl(*x) for x in lines) + '</div>'
    if plat == 'ios':
        return ios_backdrop('chat') + f'''<section aria-label="ratelimit.go diff" style="position: absolute; left: 8px; right: 8px; top: 64px; bottom: 8px; border-radius: 44px; {lg_sheet(th)}; padding: 8px 14px 0; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; overflow: hidden">
          <span aria-hidden="true" style="align-self: center; width: 36px; height: 5px; border-radius: 3px; background: {t['muted']}; opacity: 0.55; flex: none"></span>{ident}{tabs}{code}</section>'''
    return and_backdrop('chat') + f'''<section aria-label="ratelimit.go diff" style="position: absolute; left: 0; right: 0; top: 48px; bottom: 0; border-radius: 28px 28px 0 0; background: #141517; padding: 0 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 12px; overflow: hidden">
          <span aria-hidden="true" style="align-self: center; width: 32px; height: 4px; border-radius: 2px; background: #6E7076; margin-top: 16px; flex: none"></span>{ident}{tabs}{code}</section>'''


B({'id': 'file-diff', 'name': 'Diff · single file', 'custom': file_diff})


def skel(plat, n=3):
    row_ = lambda w: f'<div style="display: flex; align-items: center; gap: 12px; height: 52px; padding: 0 14px"><span class="shimmer" style="width: 34px; height: 28px; border-radius: 14px; background: {t["well"]}"></span><span style="flex: 1; display: flex; flex-direction: column; gap: 6px"><span class="shimmer" style="height: 10px; width: {w}%; border-radius: 5px; background: {t["well"]}"></span><span class="shimmer" style="height: 8px; width: {w - 25}%; border-radius: 4px; background: {t["well"]}"></span></span></div>'
    return ''.join(row_(w) for w in (70, 55, 62)[:n])


def state_card(label, inner, plat):
    bg = t['card'] if plat == 'ios' else A_CONT
    bd = f'border: 1px solid {t["hair"]};' if plat == 'ios' else ''
    return f'<div style="display: flex; flex-direction: column; gap: 6px"><span style="font-size: 11.5px; font-weight: 700; letter-spacing: 0.06em; color: {t["muted"]}; padding: 0 4px">{label}</span><div style="border-radius: {18 if plat == "ios" else 16}px; background: {bg}; {bd} overflow: hidden">{inner}</div></div>'


def diff_states(plat):
    loading = f'<div style="padding: 10px 14px 0; display: flex; align-items: center; gap: 8px; font-size: 13px; color: {t["sec"]}">{arc(th, 13)}Loading changed files…</div>' + skel(plat, 2)
    syncing = f'<div style="display: flex; align-items: center; gap: 10px; padding: 12px 14px; font-size: 13.5px">{arc(th, 14)}<span style="flex: 1">Syncing latest changes from host…</span></div>'
    stale = f'<div style="display: flex; align-items: center; gap: 10px; padding: 10px 10px 10px 14px; font-size: 13.5px; background: {rgba(AM, 0.10)}">{fi("warn", 15, AM)}<span style="flex: 1; color: {AMt}">Couldn’t refresh · these may not be the latest changes</span>{btn("Retry", "tonal", plat, h=32, fs=13)}</div>'
    fallback = f'<div style="display: flex; align-items: center; gap: 10px; padding: 12px 14px; font-size: 13.5px; color: {t["body"]}">{fi("info", 15, t["sec"])}<span style="flex: 1">Full diff unavailable · showing edits recorded in this conversation</span></div>'
    err = f'''<div style="display: flex; flex-direction: column; align-items: center; gap: 8px; padding: 18px 16px; text-align: center">{lead(('badge', 'coral', 'lock'), plat)}<span style="font-size: 15.5px; font-weight: 600">The host rejected access</span><span style="font-size: 13px; color: {t['sec']}; line-height: 1.45">Sign in again on the host, then retry.</span>{btn('Retry', 'mono', plat, h=40, fs=14, icon='retry')}</div>'''
    empty = f'''<div style="display: flex; flex-direction: column; align-items: center; gap: 6px; padding: 16px; text-align: center">{lead(('badge', 'neutral', 'doc'), plat)}<span style="font-size: 15px; font-weight: 600">No changed files yet</span><span style="font-size: 13px; color: {t['sec']}">Edits show up here as the agent makes them.</span></div>'''
    col = ''.join(state_card(l, h, plat) for l, h in [('LOADING', loading), ('SYNCING', syncing), ('STALE · REFRESH FAILED', stale), ('FALLBACK', fallback), ('ERROR · 401 / 403', err), ('EMPTY', empty)])
    if plat == 'ios':
        top = f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gbtn(th, ic("back", 20, sw=2.4), "Back")}<span style="flex: 1; text-align: center; font-size: 17px; font-weight: 700">Diff · load states</span><span style="width: 44px"></span></div>'
        return mist(th, 110) + top + f'<div style="position: absolute; left: 12px; right: 12px; top: 112px; display: flex; flex-direction: column; gap: 12px">{col}</div>'
    top = f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<span style="flex: 1; font-size: 20px">Diff · load states</span></div>'
    return top + f'<div style="position: absolute; left: 12px; right: 12px; top: 112px; display: flex; flex-direction: column; gap: 12px">{col}</div>'


B({'id': 'diff-states', 'name': 'Diff · load states', 'custom': diff_states})


def diff_revert(plat):
    under = diff_review(plat)
    if plat == 'ios':
        return under + f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.45); z-index: 4"></div>
      <div role="alertdialog" aria-label="Revert file changes?" style="position: absolute; left: 10px; right: 10px; bottom: 10px; z-index: 5; display: flex; flex-direction: column; gap: 8px">
        <div style="border-radius: 34px; padding: 22px 18px 14px; display: flex; flex-direction: column; gap: 6px; text-align: center; {glass(th, True)}">
          <span style="font-size: 17px; font-weight: 700">Revert file changes?</span>
          <span style="font-size: 14px; color: {t['sec']}; line-height: 1.45"><span style="{MONO}; font-size: 13px; color: {t['ink']}">ratelimit.go</span> goes back to how it was before this conversation. The agent is told so it won’t redo it.</span>
          <div style="display: flex; flex-direction: column; gap: 8px; margin-top: 12px">{btn('Revert file', 'danger', 'ios', h=50, fs=16)}{btn('Cancel', 'tonal', 'ios', h=50, fs=16)}</div></div></div>'''
    return under + f'''<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,0.55)"></div>
      <div role="alertdialog" aria-label="Revert file changes?" style="position: absolute; left: 40px; right: 40px; top: 300px; border-radius: 28px; background: #2A2B2E; padding: 24px; display: flex; flex-direction: column; gap: 16px">
        <span style="display: flex; justify-content: center; color: {COt}">{ic('retry', 24, sw=2)}</span>
        <span style="font-size: 24px; text-align: center">Revert file changes?</span>
        <span style="font-size: 14px; line-height: 1.5; color: {t['body']}"><span style="{MONO}; font-size: 13px">ratelimit.go</span> goes back to how it was before this conversation. The agent is told so it won’t redo it.</span>
        <div style="display: flex; justify-content: flex-end; gap: 8px">{btn('Cancel', 'text', 'and', h=40, fs=14)}<button style="height: 40px; padding: 0 16px; border-radius: 20px; color: {COt}; font-size: 14px; font-weight: 600">Revert</button></div></div>'''


B({'id': 'diff-revert', 'name': 'Diff · revert file', 'custom': diff_revert})

print('C', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_c.txt'), 'w').write('\n'.join(OUT_NAMES))
