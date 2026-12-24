import json, os, sys, html
root = sys.argv[1]
c = json.load(open(os.path.join(root, 'source/canvas.json')))
B, N = c['boards'], c['notes']
titles = sorted([(n['y'], n['text']) for n in N.values() if n.get('kind') == 'title1'])
def find(name):
    for dd in ('ios', 'android', 'watch', 'system'):
        p = os.path.join(dd, name.replace('.dc.html', '.png'))
        if os.path.exists(os.path.join(root, p)): return p
groups = {}
for k, b in B.items():
    sec = None
    for y, tx in titles:
        if y <= b['y']: sec = (y, tx)
    groups.setdefault(sec, []).append((b['y'], b['x'], k, b))
out = []
for sec in sorted(groups, key=lambda s: s[0] if s else -1e9):
    items = sorted(groups[sec])
    cards = ''
    for _, _, k, b in items:
        p = find(k)
        if not p: continue
        cards += (f'<a class="card" href="{p}" style="--w:{min(b["w"], 420) if b["w"] < 1000 else 640}px"><img loading="lazy" src="{p}" alt="{html.escape(b.get("title") or k)}">'
                  f'<span>{html.escape(b.get("title") or k)}</span><code>{k.replace(".dc.html", "")}</code></a>')
    out.append(f'<section><h2>{html.escape(sec[1] if sec else "")}</h2><div class="grid">{cards}</div></section>')
doc = f'''<!doctype html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>PocketIon Mobile · UE</title>
<style>
:root {{ color-scheme: light dark; --bg:#F4F5F7; --fg:#0C0D10; --sec:#5E6066; --card:#FFFFFF; --hair:rgba(12,13,16,.08) }}
@media (prefers-color-scheme: dark) {{ :root {{ --bg:#08090A; --fg:#F4F5F6; --sec:#8B8D93; --card:#131416; --hair:rgba(255,255,255,.09) }} }}
body {{ margin:0; background:var(--bg); color:var(--fg); font:15px/1.45 -apple-system, "Segoe UI", Inter, sans-serif }}
header {{ padding:32px 32px 8px }} h1 {{ margin:0; font-size:28px }} header p {{ margin:6px 0 0; color:var(--sec) }}
section {{ padding:16px 32px }} h2 {{ font-size:17px; margin:16px 0 12px }}
.grid {{ display:flex; flex-wrap:wrap; gap:16px; align-items:flex-start }}
.card {{ width:calc(var(--w) * .5); text-decoration:none; color:inherit; display:flex; flex-direction:column; gap:4px }}
.card img {{ width:100%; border-radius:14px; border:1px solid var(--hair); background:var(--card) }}
.card span {{ font-size:13px; font-weight:600 }} .card code {{ font-size:11px; color:var(--sec) }}
</style></head><body>
<header><h1>PocketIon Mobile · UE</h1><p>每张图都是 2× 导出，点开看原图。每种状态一张的总览：<a href="PocketIon-v2-canvas.png">PocketIon-v2-canvas.png</a>。规范先看 <a href="STANDARD.md">STANDARD.md</a>。源文件在 <code>source/</code>：画布 canvas.json、每块画板的 .dc.html，<code>source/generator/</code> 可以重新生成全部画板。</p></header>
{''.join(out)}
</body></html>'''
open(os.path.join(root, 'index.html'), 'w').write(doc)
print('sections', len(out))
