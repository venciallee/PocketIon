"""v2-ds-file-icons: open-source file-type icon set comparison + chosen set in context."""
from v2common import *

KEYS = [('go', 'main.go'), ('gomod', 'go.mod'), ('ts', 'api.ts'), ('tsx', 'App.tsx'), ('swift', 'Chat.swift'), ('kotlin', 'Chat.kt'),
        ('python', 'eval.py'), ('rust', 'lib.rs'), ('yaml', 'ci.yaml'), ('json', 'package.json'), ('md', 'README.md'), ('sh', 'run.sh'),
        ('docker', 'Dockerfile'), ('proto', 'api.proto')]
SETS = [('mit', 'Material Icon Theme', 'MIT · 1182 icons · 采用', 'emerald'),
        ('vsc', 'vscode-icons', 'MIT · 1804 icons · 品牌原色，偏杂', 'neutral'),
        ('dev', 'Devicon', 'MIT · 语言 logo，非文件图标，缺 go.mod / proto', 'neutral'),
        ('cat', 'Catppuccin Icons', 'MIT · 线性 16px，小尺寸发虚 · 弃用', 'coral')]


def cap(theme, inner):
    tt = T[theme]
    return f'<span style="width: 34px; height: 28px; border-radius: 14px; background: {tt["well"]}; border: 1px solid {tt["hair"]}; box-sizing: border-box; display: inline-flex; align-items: center; justify-content: center">{inner}</span>'


def matrix(theme):
    tt = T[theme]
    head = ''.join(f'<th scope="col" style="font-weight: 500; font-size: 11.5px; color: {tt["sec"]}; padding: 0 0 10px; {MONO}">{n}</th>' for _, n in KEYS)
    rows = []
    for sid, name, note, tn in SETS:
        cells = ''.join(f'<td style="text-align: center; padding: 8px 0">{cap(theme, fileicon(k, 18, theme, sid))}</td>' for k, _ in KEYS)
        tag = f'<span style="height: 22px; padding: 0 8px; border-radius: 11px; background: {rgba(tone(theme, tn), 0.15)}; color: {tone(theme, tn, True)}; font-size: 11.5px; font-weight: 700; display: inline-flex; align-items: center">{"推荐" if sid == "mit" else ("现状" if sid == "cat" else "备选")}</span>'
        rows.append(f'<tr style="border-top: 1px solid {tt["hair"]}"><th scope="row" style="text-align: left; padding: 10px 12px 10px 0; font-weight: 600; font-size: 14px; white-space: nowrap; vertical-align: middle"><span style="display: flex; flex-direction: column; gap: 3px"><span style="display: flex; gap: 8px; align-items: center">{name}{tag}</span><span style="font-size: 11.5px; font-weight: 400; color: {tt["sec"]}">{note}</span></span></th>{cells}</tr>')
    return f'''<div style="border-radius: 24px; background: {tt['card']}; border: 1px solid {tt['hair']}; padding: 18px 20px; color: {tt['ink']}">
      <div style="font-size: 13px; font-weight: 600; color: {tt['sec']}; margin-bottom: 10px">{'深色 · Obsidian' if theme == 'dark' else '浅色 · Ion Porcelain'}</div>
      <table style="width: 100%; border-collapse: collapse"><thead><tr><th></th>{head}</tr></thead><tbody>{''.join(rows)}</tbody></table></div>'''


def in_context(theme, sid, title):
    tt = T[theme]
    files = [('go', 'ratelimit.go', 'middleware/', 96, 4, ''), ('go', 'transfers.go', 'router/', 18, 6, ''),
             ('go', 'ratelimit_test.go', 'middleware/', 10, 2, 'test'), ('yaml', 'limits.yaml', 'config/', 4, 2, '')]
    em, co = tone(theme, 'emerald', True), tone(theme, 'coral', True)
    rows = []
    for i, (k, n, d, a, r, tag) in enumerate(files):
        tg = f'<span style="height: 20px; padding: 0 7px; border-radius: 10px; background: {tt["well"]}; color: {tt["sec"]}; font-size: 11px; font-weight: 600; display: inline-flex; align-items: center; {"font-family: Inter, sans-serif"}">{tag}</span>' if tag else ''
        div = f'<div style="height: 1px; background: {tt["hair"]}; margin-left: 62px"></div>' if i < len(files) - 1 else ''
        rows.append(f'<div style="display: flex; align-items: center; gap: 12px; height: 58px; padding: 0 14px 0 16px">{cap(theme, fileicon(k, 18, theme, sid))}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="display: flex; gap: 6px; align-items: center; {MONO}; font-size: 14.5px">{n}{tg}</span><span style="{MONO}; font-size: 12.5px; color: {tt["sec"]}">{d}</span></span><span style="{MONO}; font-size: 13px"><span style="color: {em}">+{a}</span> <span style="color: {co}">−{r}</span></span>{ic("chev_r", 15, tt["muted"], 2.2)}</div>{div}')
    return f'''<div style="flex: 1; display: flex; flex-direction: column; gap: 10px">
      <span style="font-size: 13px; font-weight: 600; color: {tt['sec']}">{title}</span>
      <div style="border-radius: 22px; background: {tt['canvas']}; padding: 14px; display: flex; flex-direction: column; gap: 10px">
        <div style="display: flex; justify-content: space-between; font-size: 15px; font-weight: 600; padding: 0 4px; color: {tt['ink']}">Code changes · 4 files<span style="{MONO}; font-size: 13px; font-weight: 500"><span style="color: {em}">+128</span> <span style="color: {co}">−14</span></span></div>
        <div style="border-radius: 20px; background: {tt['card']}; border: 1px solid {tt['hair']}; overflow: hidden; color: {tt['ink']}">{''.join(rows)}</div></div></div>'''


def rules():
    tt = T['dark']
    items = [('尺寸', '图标 18pt 居中放进 34×28 中性胶囊（well 底 + 1px hair 边）；列表行 Android 用 40×40 r12 容器、图标 22dp。'),
             ('颜色', '只用图标库原色，不重新着色、不加渐变；胶囊永远是中性色，语言色不进胶囊底，避免和 7 个强调色槽打架。'),
             ('映射', '按扩展名 + 特殊文件名（go.mod、Dockerfile、*_test.go 仍用 Go 图标，另加 test 标签）；未知类型回退到 F.doc 中性文档图标。'),
             ('来源', 'material-extensions/vscode-material-icon-theme · MIT。打包时把用到的 SVG 拷进 Assets / drawable，About → Acknowledgements 列出许可证。'),
             ('别做', '不要用 Devicon 的吉祥物 Gopher 当文件图标；不要混用两套库；不要在 Watch 上显示语言图标（只显示文件名 + 增删数）。')]
    return ''.join(f'<div style="display: flex; gap: 12px; padding: 10px 0; border-top: 1px solid {tt["hair"]}"><span style="width: 44px; flex: none; font-size: 13px; font-weight: 700; color: {tt["ink"]}">{a}</span><span style="font-size: 13px; line-height: 1.5; color: {tt["body"]}">{b}</span></div>' for a, b in items)


body = f'''<div style="padding: 48px 56px; display: flex; flex-direction: column; gap: 24px">
  <div style="display: flex; align-items: flex-end; justify-content: space-between"><div><div style="font-size: 13px; font-weight: 600; color: {T['dark']['sec']}; letter-spacing: 0.06em">DESIGN SYSTEM · FILE TYPE ICONS</div><h1 style="margin: 6px 0 0; font-size: 34px; font-weight: 700; letter-spacing: -0.02em">文件类型图标 · 开源图标库选型</h1></div>
  <span style="font-size: 14px; color: {T['dark']['sec']}">全部 MIT 许可 · 同一行 = 同一套库</span></div>
  {matrix('dark')}{matrix('light')}
  <div style="display: flex; gap: 24px">
    {in_context('light', 'cat', '现状 · Catppuccin')}
    {in_context('light', 'mit', '替换后 · Material Icon Theme')}
    <div style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 13px; font-weight: 600; color: {T['dark']['sec']}; margin-bottom: 10px">使用规则</span>{rules()}</div>
  </div></div>'''

page('v2-ds-file-icons', 'PocketIon v2 · File type icons', body, 1440, 1240, 'dark')
print('ok')
