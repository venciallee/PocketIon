"""Completeness pass D: rich content in the conversation — Mermaid, Markdown blocks, HTML embeds (iOS + Android)."""
from v2_dsl import *
import v2_ios as I
import v2_android as A
from v2_screens_b import head, bub, P, stream

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


EM, AM, CO, BL, VI = (tone(th, k) for k in ('emerald', 'amber', 'coral', 'blue', 'violet'))
INK, SEC = t['ink'], t['sec']
NODE_BG, NODE_BD, GROUP_BG = '#16181C', 'rgba(142,180,255,0.55)', 'rgba(142,180,255,0.06)'


def idle_comp():
    return (f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 2px; padding: 0 5px 0 4px; box-sizing: border-box; z-index: 3; {glass(th)}">'
            f'<span style="width: 42px; height: 42px; display: flex; align-items: center; justify-content: center">{ic("plus", 22, sw=2)}</span><span style="flex: 1; font-size: 15.5px; color: {t["muted"]}">Reply…</span>'
            f'<span style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center; color: {SEC}">{ic("mic", 21)}</span></div>')


# ------------------------------------------------------------------ Mermaid diagram (1:1 readable, scroll inside the card)
def node(x, y, w, title, sub=''):
    s = f'<span style="font-size: 11.5px; color: {SEC}; {MONO}">{sub}</span>' if sub else ''
    return f'<div style="position: absolute; left: {x}px; top: {y}px; width: {w}px; min-height: 44px; border-radius: 10px; background: {NODE_BG}; border: 1.5px solid {NODE_BD}; display: flex; flex-direction: column; align-items: center; justify-content: center; text-align: center; padding: 6px 8px; box-sizing: border-box; font-size: 13px; font-weight: 600">{title}{s}</div>'


def edge_label(x, y, txt):
    return f'<span style="position: absolute; left: {x}px; top: {y}px; padding: 2px 8px; border-radius: 10px; background: #0B0C0E; border: 1px solid rgba(255,255,255,0.12); font-size: 11.5px; color: {t["body"]}; white-space: nowrap">{txt}</span>'


def diagram(scale=1.0):
    W, H = 640, 300
    groups = (f'<div style="position: absolute; left: 8px; top: 8px; width: 300px; height: 284px; border-radius: 14px; background: {GROUP_BG}; border: 1px solid rgba(142,180,255,0.18)"><span style="position: absolute; left: 12px; top: 8px; font-size: 12px; font-weight: 700; color: #B9CCFF">Edge · per-tenant bucket</span></div>'
              f'<div style="position: absolute; left: 330px; top: 8px; width: 300px; height: 284px; border-radius: 14px; background: rgba(111,216,166,0.05); border: 1px solid rgba(111,216,166,0.18)"><span style="position: absolute; left: 12px; top: 8px; font-size: 12px; font-weight: 700; color: #A8E9C8">Service</span></div>')
    nodes = (node(28, 46, 170, 'POST /transfers', 'X-Tenant: acme') + node(28, 136, 170, 'ratelimit.Allow()', 'Redis token bucket') + node(28, 226, 170, '429 Too Many', 'Retry-After: 1')
             + node(372, 136, 170, 'transfers.Handler', 'router/transfers.go') + node(372, 226, 170, 'ledger.Post()', 'Postgres tx'))
    svg = f'''<svg width="{W}" height="{H}" viewBox="0 0 {W} {H}" style="position: absolute; left: 0; top: 0" fill="none" stroke="#8EB4FF" stroke-width="1.6" stroke-linecap="round">
      <path d="M113 92v42"/><path d="M109 128l4 6 4-6"/>
      <path d="M113 182v42" stroke="#F07167"/><path d="M109 218l4 6 4-6" stroke="#F07167"/>
      <path d="M198 160h172"/><path d="M364 156l6 4-6 4"/>
      <path d="M457 182v42"/><path d="M453 218l4 6 4-6"/></svg>'''
    labels = edge_label(208, 136, 'allowed') + edge_label(122, 195, 'empty bucket')
    inner = f'<div style="position: relative; width: {W}px; height: {H}px; transform: scale({scale}); transform-origin: 0 0">{groups}{svg}{nodes}{labels}</div>'
    return inner, W, H


def mermaid_card(plat, w=358):
    inner, W, H = diagram()
    pill = lambda txt, ico='': f'<span style="height: 30px; padding: 0 11px; border-radius: 15px; background: rgba(255,255,255,0.08); display: flex; align-items: center; gap: 5px; font-size: 12.5px; font-weight: 600">{ico}{txt}</span>'
    r = 20 if plat == 'ios' else 16
    bg = t['card'] if plat == 'ios' else A_CONT
    return f'''<div style="border-radius: {r}px; background: {bg}; border: 1px solid {t['hair']}; overflow: hidden">
      <div style="display: flex; align-items: center; gap: 8px; height: 46px; padding: 0 8px 0 14px; border-bottom: 1px solid {t['hair']}">
        <span style="color: #8EB4FF; display: flex">{ic('split', 16, '#8EB4FF', 2)}</span><span style="flex: 1; font-size: 13.5px; font-weight: 600">Mermaid <span style="color: {SEC}; font-weight: 500">· 2 groups</span></span>
        {pill('Code')}{pill('Copy', ic('copy', 13, sw=2.2))}</div>
      <div style="position: relative; height: {H + 16}px; overflow: hidden; background: #0E0F11">
        <div style="position: absolute; left: 6px; top: 8px">{inner}</div>
        <span aria-hidden="true" style="position: absolute; right: 0; top: 0; bottom: 0; width: 46px; background: linear-gradient(90deg, rgba(14,15,17,0), #0E0F11)"></span>
        <span aria-hidden="true" style="position: absolute; left: 10px; bottom: 6px; width: 120px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.28)"></span>
        <button aria-label="Open fullscreen diagram zoom" style="position: absolute; right: 10px; bottom: 12px; height: 34px; padding: 0 12px; border-radius: 17px; display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; {glass(th, True) if plat == 'ios' else 'background: #2E3033;'}">{ic('expand', 14, sw=2.2)}Expand</button>
      </div>
      <div style="display: flex; justify-content: space-between; padding: 8px 14px; font-size: 12px; color: {SEC}"><span>← Drag inside the card</span><span>Text stays 1:1</span></div></div>'''


def rich_mermaid(plat):
    items = [bub('Draw how a request flows through the new limiter.', plat), P('Here’s the path for <code style="' + MONO + '; font-size: 13px">POST /transfers</code>:', plat), mermaid_card(plat),
             P('Tenants without an entry fall back to the default bucket.', plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', top=112, bottom=96) + idle_comp()
    return head('and', None) + stream(items, 'and', top=112, bottom=100) + A.input_bar('Reply…', running=False)


B({'id': 'rich-mermaid', 'name': 'Mermaid in chat', 'custom': rich_mermaid})


def mermaid_full(plat):
    inner, W, H = diagram(1.25)
    canvas = f'<div style="position: absolute; left: 12px; top: 190px">{inner}</div>'
    grid = '<div aria-hidden="true" style="position: absolute; inset: 0; background-image: radial-gradient(rgba(255,255,255,0.07) 1px, transparent 1px); background-size: 18px 18px"></div>'
    zoom = f'''<div style="position: absolute; left: 50%; bottom: 34px; transform: translateX(-50%); height: 48px; border-radius: 24px; padding: 0 6px; display: flex; align-items: center; gap: 2px; {glass(th, True) if plat == 'ios' else 'background: #2A2B2E;'}">
      <button aria-label="Zoom Out" style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center"><span style="font-size: 22px; line-height: 1">−</span></button>
      <span style="{MONO}; font-size: 13px; min-width: 52px; text-align: center">125%</span>
      <button aria-label="Zoom In" style="width: 40px; height: 40px; display: flex; align-items: center; justify-content: center">{ic('plus', 18, sw=2.2)}</button>
      <span style="width: 1px; height: 22px; background: rgba(255,255,255,0.14); margin: 0 4px"></span>
      <button style="height: 36px; padding: 0 14px; border-radius: 18px; font-size: 14px; font-weight: 600">Fit</button></div>'''
    if plat == 'ios':
        top = f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gpill(th, "Done", h=40, pad="0 16px", fs=15)}<span style="flex: 1; text-align: center; font-size: 16px; font-weight: 700">Diagram</span>{gpill(th, "Code", h=40, pad="0 14px", fs=14)}{gbtn(th, ic("copy", 17), "Copy", size=40)}</div>'
        return '<div style="position: absolute; inset: 0; background: #0B0C0E"></div>' + grid + canvas + top + zoom
    top = f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px; background: #0B0C0E">{A.icon_btn(ic("close", 24, sw=2), "Done")}<span style="flex: 1; font-size: 20px">Diagram</span>{btn("Code", "text", "and", h=40, fs=14)}{A.icon_btn(ic("copy", 22), "Copy")}</div>'
    return '<div style="position: absolute; inset: 0; background: #0B0C0E"></div>' + grid + canvas + top + zoom


B({'id': 'mermaid-full', 'name': 'Mermaid · full screen', 'custom': mermaid_full})


# ------------------------------------------------------------------ Markdown blocks
def md_blocks(plat):
    r = 16 if plat == 'ios' else 14
    bg = t['card'] if plat == 'ios' else A_CONT
    table_rows = [('Tenant', 'Rate', 'Burst', 'p99'), ('acme', '2000/s', '400', '3.1 ms'), ('globex', '500/s', '100', '2.4 ms'), ('initech', '200/s', '50', '2.2 ms')]
    tr_ = ''.join(f'<tr style="border-top: {0 if i == 0 else 1}px solid {t["hair"]}">' + ''.join(f'<{"th" if i == 0 else "td"} style="text-align: {"left" if j == 0 else "right"}; padding: 7px 12px; font-size: 13px; {"color: " + SEC + "; font-weight: 600;" if i == 0 else ""} {MONO if j > 0 and i > 0 else ""}; white-space: nowrap">{c}</{"th" if i == 0 else "td"}>' for j, c in enumerate(row)) + '</tr>' for i, row in enumerate(table_rows))
    table = f'<div style="border-radius: {r}px; background: {bg}; border: 1px solid {t["hair"]}; overflow: hidden"><table style="width: 100%; border-collapse: collapse">{tr_}</table></div>'
    code = f'''<div style="border-radius: {r}px; background: {t['code']}; border: 1px solid {t['hair']}; overflow: hidden">
      <div style="display: flex; align-items: center; gap: 8px; height: 36px; padding: 0 8px 0 12px; border-bottom: 1px solid {t['hair']}; font-size: 12.5px; color: {SEC}">{lang('go', 14, th)}<span style="flex: 1; {MONO}">go</span><span style="padding: 0 8px">Wrap</span><span style="display: flex; align-items: center; gap: 4px; padding: 0 8px">{ic('copy', 13, sw=2.2)}Copy</span></div>
      <pre style="margin: 0; padding: 10px 12px; {MONO}; font-size: 12.5px; line-height: 1.55; color: {t['body']}"><span style="color: #B794F6">func</span> (l *Limiter) <span style="color: #8EB4FF">Allow</span>(t <span style="color: #5FD4E8">string</span>) <span style="color: #5FD4E8">bool</span> {{
    r, ok := l.limits[t]
    <span style="color: #B794F6">if</span> !ok {{ r = l.def }}
    <span style="color: #B794F6">return</span> l.store.Take(t, r.Burst, r.Per)
}}</pre></div>'''
    callout = f'<div style="border-radius: {r}px; background: {rgba(AM, 0.10)}; border: 1px solid {rgba(AM, 0.22)}; padding: 10px 12px; display: flex; gap: 10px; font-size: 14px; line-height: 1.45"><span style="color: {AM}; flex: none; padding-top: 1px">{fi("warn", 16, AM)}</span><span><b style="color: {tone(th, "amber", True)}">Warning</b> · Redis must be reachable from every pod, or the limiter fails open.</span></div>'
    details = f'<div style="border-radius: {r}px; background: {bg}; border: 1px solid {t["hair"]}; display: flex; align-items: center; gap: 10px; height: 46px; padding: 0 14px; font-size: 14px; font-weight: 600">{ic("chev_r", 15, SEC, 2.4)}<span style="flex: 1">Load-test raw output</span><span style="font-size: 12px; color: {SEC}; font-weight: 500">142 lines</span></div>'
    h = lambda x: f'<h3 style="margin: 4px 0 0; font-size: 17px; font-weight: 700">{x}</h3>'
    return [h('Load test · staging'), P('All tenants stay under the 5 ms target:', plat), table, h('The fallback'), code, callout, details]


def rich_markdown(plat):
    items = [bub('Summarize the load test.', plat)] + md_blocks(plat)
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', top=112, bottom=96) + idle_comp()
    return head('and', None) + stream(items, 'and', top=112, bottom=100) + A.input_bar('Reply…', running=False)


B({'id': 'rich-markdown', 'name': 'Markdown in chat', 'custom': rich_markdown})


# ------------------------------------------------------------------ HTML embed (interactive preview)
def mini_report(w, h, scale=1.0):
    bars = ''.join(f'<span style="flex: 1; height: {v}%; border-radius: 3px 3px 0 0; background: {"#255CE6" if i == 6 else "#C9D6F5"}"></span>' for i, v in enumerate([20, 34, 50, 66, 78, 70, 94, 60, 42, 26, 14]))
    return f'''<div style="width: {w}px; height: {h}px; background: #FFFFFF; color: #0C0D10; padding: 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 8px; font-family: Inter, sans-serif">
      <div style="display: flex; justify-content: space-between; align-items: baseline"><b style="font-size: 15px">Load test report</b><span style="font-size: 11px; color: #55585F">staging · 2000 rps</span></div>
      <div style="display: flex; gap: 6px">{''.join(f'<span style="flex: 1; border-radius: 8px; background: #F1F3F7; padding: 6px 8px; display: flex; flex-direction: column"><span style="font-size: 10px; color: #55585F">{k}</span><b style="font-size: 14px">{v}</b></span>' for k, v in [('p50', '1.2 ms'), ('p99', '3.1 ms'), ('429s', '0.4%')])}</div>
      <div style="flex: 1; display: flex; align-items: flex-end; gap: 4px; border-bottom: 1px solid #DADDE2; padding: 0 4px">{bars}</div></div>'''


def html_card(plat, streaming=False):
    r = 20 if plat == 'ios' else 16
    bg = t['card'] if plat == 'ios' else A_CONT
    body = (f'<div style="height: 190px; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 10px; background: #0E0F11">{arc(th, 22)}<span style="font-size: 13px; color: {SEC}">Streaming interactive embed…</span></div>' if streaming
            else f'<div style="position: relative; height: 190px; overflow: hidden; background: #FFFFFF">{mini_report(358, 230)}<span aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 40px; background: linear-gradient(180deg, rgba(255,255,255,0), #FFFFFF)"></span></div>')
    return f'''<div style="border-radius: {r}px; background: {bg}; border: 1px solid {t['hair']}; overflow: hidden">
      <div style="display: flex; align-items: center; gap: 8px; height: 46px; padding: 0 8px 0 14px; border-bottom: 1px solid {t['hair']}"><span style="color: #F07167; display: flex">{ic('doc', 16, '#F07167', 2)}</span><span style="flex: 1; font-size: 13.5px; font-weight: 600">report.html <span style="color: {SEC}; font-weight: 500">· HTML</span></span>
      <span style="height: 30px; padding: 0 11px; border-radius: 15px; background: rgba(255,255,255,0.08); display: flex; align-items: center; gap: 5px; font-size: 12.5px; font-weight: 600">{ic('expand', 13, sw=2.2)}Open Preview</span></div>{body}</div>'''


def rich_html(plat):
    items = [bub('Make the results into a small report I can share.', plat), P('Here’s an interactive report. Tap to open it full screen.', plat), html_card(plat), html_card(plat, True)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', top=112, bottom=96) + idle_comp()
    return head('and', None) + stream(items, 'and', top=112, bottom=100) + A.input_bar('Reply…', running=False)


B({'id': 'rich-html', 'name': 'HTML embed in chat', 'custom': rich_html})


def html_full(plat):
    page_ = f'<div style="position: absolute; left: 0; right: 0; top: 112px; bottom: 0; overflow: hidden; background: #FFFFFF">{mini_report(412 if plat == "and" else 390, 420)}<div style="padding: 0 14px; display: flex; flex-direction: column; gap: 8px; font-family: Inter, sans-serif; color: #0C0D10">{"".join(f"<div style=\"display: flex; justify-content: space-between; padding: 8px 0; border-bottom: 1px solid #ECEEF1; font-size: 13px\"><span>{a}</span><b style=\"font-family: JetBrains Mono, monospace\">{b}</b></div>" for a, b in [("acme", "3.1 ms"), ("globex", "2.4 ms"), ("initech", "2.2 ms"), ("umbrella", "2.9 ms")])}</div></div>'
    if plat == 'ios':
        top = f'<div style="position: absolute; left: 0; right: 0; top: 0; height: 112px; background: #0B0C0E"></div><div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px; z-index: 3">{gpill(th, "Done", h=40, pad="0 16px", fs=15)}<span style="flex: 1; text-align: center; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 700">report.html</span><span style="font-size: 11.5px; color: {SEC}">Sandboxed preview · no network</span></span>{gbtn(th, ic("share", 18), "Share", size=40)}{gbtn(th, ic("more", 19), "More", size=40)}</div>'
        return page_ + top
    top = f'<div style="position: absolute; left: 0; right: 0; top: 0; height: 112px; background: #0B0C0E"></div><div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("close", 24, sw=2), "Done")}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 18px">report.html</span><span style="font-size: 12px; color: {SEC}">Sandboxed preview · no network</span></span>{A.icon_btn(ic("share", 22), "Share")}{A.icon_btn(ic("more_v", 22), "More")}</div>'
    return page_ + top


B({'id': 'html-full', 'name': 'HTML · full preview', 'custom': html_full})

print('D', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_d.txt'), 'w').write('\n'.join(OUT_NAMES))
