"""Lay out page v2 of the canvas: flows as column-aligned iOS / Android row pairs."""
import json, sys

SRC = sys.argv[1]
OUTF = sys.argv[2]
d = json.load(open(SRC))

IOS = (390, 844)
AND = (412, 915)
STEP = 492
TITLE_GAP = 300

# remove the retired composer-anchored permission popover
for k in ['v2-ios-permissions.dc.html']:
    d['boards'].pop(k, None)
    if k in d['order']:
        d['order'].remove(k)

# drop old v2 title notes we re-create
for nid in [k for k, n in d['notes'].items() if n.get('page') == 'v2' and n.get('kind') == 'title1']:
    d['notes'].pop(nid)

boards = {}
notes = {}


def put(name, x, y, w, h, title):
    key = f'{name}.dc.html'
    old = d['boards'].get(key, {})
    e = {k: v for k, v in old.items() if k not in ('x', 'y', 'w', 'h', 'title', 'page')}
    e.update({'x': x, 'y': y, 'w': w, 'h': h, 'title': title, 'page': 'v2'})
    rad = 52 if '-ios-' in key else 36 if '-and-' in key else 42 if '-watch-' in key else None
    if rad and 'radius' not in e:
        e['radius'] = rad
        e['is_interactive'] = True
    boards[key] = e


def title(nid, text, y, w):
    notes[nid] = {'kind': 'title1', 'x': 0, 'y': y - 260, 'text': text, 'maxW': max(1200, w), 'w': 240, 'page': 'v2'}


y = 0
# ---- row 0: design system
put('v2-ds-tokens', 0, 0, 1440, 940, 'v2 · Tokens（对比度修正 + 7 槽位）')
put('v2-ds-components', 1520, 0, 1440, 1060, 'v2 · Components（三段式输入框 · 玻璃嵌套）')
put('v2-brand-icon', 3040, 0, 1440, 560, 'v2 · App 图标与变体（watchOS 修正）')
put('v2-ds-file-icons', 4560, 0, 1440, 1240, 'v2 · 文件类型图标（Material Icon Theme · MIT）')
title('v2t0', 'PocketIon v2 · 设计系统', 0, 6000)
if 'v2brief' in d['notes']:
    d['notes']['v2brief'].update({'x': 3040, 'y': 660})
y = 1240 + TITLE_GAP + 120

FLOWS = [
    ('v2f1', '① 开始使用 · 配对 · 登录', [
        ('welcome', 'Get Started'), ('welcome-connect', '连接远程主机'), ('welcome-expired', '登录过期'), ('welcome-connecting', '连接中'),
        ('qr-scan', '扫码配对'), ('signin', 'Google 登录（WebView 外壳）')]),
    ('v2f2', '② 首页 · 导航 · 项目', [
        ('home', 'Home'), ('home-light', 'Home（瓷白）'), ('drawer', '抽屉 / Navigation drawer'), ('sheet-search', 'Search'), ('display-options', '显示选项'),
        ('context-menu', '会话长按菜单'), ('create-project', '新建项目'), ('folder-picker', '远程文件夹选择')]),
    ('v2f3', '③ 会话 · 审批 · 输入', [
        ('chat', 'Chat · 审批停靠'), ('chat-light', 'Chat（瓷白）'), ('chat-running', '运行中 · 无任务计划时'), ('chat-info', '会话信息（点标题）'), ('approval-long', '长命令 · 折叠'), ('approval-long-open', '长命令 · 展开'),
        ('command-detail', '命令详情'), ('typing', '运行中输入 + 发送菜单'), ('mention', '@ 文件提及'), ('slash', '/ 命令'), ('voice', '语音输入'), ('queued', '排队消息'),
        ('ask-question', 'Agent 提问'), ('side-question', '/btw 旁路提问'), ('image-preview', '图片预览'), ('chat-offline', '主机离线')]),
    ('v2f3b', '③b 会话 · 富内容 · Mermaid / Markdown / HTML', [
        ('rich-mermaid', 'Mermaid 流程图（卡片内拖动）'), ('mermaid-full', '流程图 · 全屏缩放'), ('rich-markdown', 'Markdown · 表格 / 代码 / 提示 / 折叠'),
        ('rich-html', 'HTML 嵌入 · 预览 / 流式'), ('html-full', 'HTML · 全屏预览')]),
    ('v2f4', '④ + 弹层 · 模型 · 权限 · 活动', [
        ('sheet-context', '+ 弹层（含模型 / 权限）'), ('add-context', '+ 弹层'), ('sheet-model', 'Model'), ('model', 'Model'), ('sheet-model-light', 'Model（瓷白）'),
        ('sheet-permissions', 'Permissions'), ('permissions', 'Permissions'), ('sheet-permissions-light', 'Permissions（瓷白）'), ('activity', '活动 · Tasks'), ('activity-swarm', '活动 · Swarm')]),
    ('v2f5', '⑤ Artifacts · 计划审阅 · Diff', [
        ('artifacts', 'Artifacts'), ('artifacts-light', 'Artifacts（瓷白）'), ('artifact-viewer', 'Artifact 查看器'), ('plan-review', '计划审阅'),
        ('diff-review', 'Diff · 本次会话改动'), ('file-diff', 'Diff · 单文件'), ('diff-states', 'Diff · 加载 / 失败 / 空'), ('diff-revert', 'Diff · 撤销文件')]),
    ('v2f6', '⑥ 自动化 · 设置 · 关于', [
        ('automations', '自动化'), ('automation-detail', '自动化详情'), ('automation-edit', '编辑自动化'), ('settings-zh', '设置 · 简体中文'), ('settings-zh-light', '设置 · 瓷白（方向 3）'),
        ('settings', 'Settings'), ('settings-host', '主机与连接'), ('settings-permissions', '权限策略'), ('settings-appearance', '外观'), ('settings-notifications', '通知与实时进度'),
        ('rules-skills', 'Rules & skills'), ('about', '关于')]),
]

import os
proj = os.path.dirname(OUTF)
exists = lambda n: os.path.exists(os.path.join(proj, n + '.dc.html'))

for nid, ttl, cols in FLOWS:
    w = len(cols) * STEP
    title(nid, ttl + ' · 上 iOS 26 / 下 Android 16', y, w)
    for i, (sid, label) in enumerate(cols):
        x = i * STEP
        ios_name = f'ios-{sid}'
        and_name = f'and-{sid}'
        if exists(f'v2-{ios_name}'):
            put(f'v2-{ios_name}', x, y, *IOS, f'iOS · {label}')
        if exists(f'v2-{and_name}'):
            put(f'v2-{and_name}', x, y + IOS[1] + 120, *AND, f'Android · {label}')
    y += IOS[1] + 120 + AND[1] + TITLE_GAP + 120

# ---- system surfaces
title('v2f7', '⑦ 灵动岛 · Live Updates · 小组件（按 HIG 尺寸）', y, 3600)
put('v2-live-activity', 0, y, 1440, 1300, '灵动岛 / 锁屏 · 按机型尺寸')
put('v2-and-live-updates', 1520, y, 412, 915, 'Android 16 · Live Updates')
put('v2-widgets', 2012, y, 1440, 680, '小组件 · iOS / Android Glance')
y += 1300 + TITLE_GAP + 120

# ---- watch
title('v2f8', '⑧ Apple Watch · 46 mm · 玻璃按钮', y, 2600)
for i, (n, label) in enumerate([('home', 'Agents'), ('devices', '设备'), ('chat', '会话'), ('approve', '按住批准 · 静止'), ('approve-hold', '按住批准 · 按住中'),
                               ('artifact', '计划摘要'), ('files', '改动文件（少）'), ('files-many', '改动文件（多）'), ('voice', '语音')]):
    put(f'v2-watch-{n}', i * 288, y, 208, 248, f'Watch · {label}')
y += 248 + TITLE_GAP + 120

# ---- motion
title('v2f9', '⑨ 交互动效 · 分镜 + 时间轴 + 参数（画布里循环播放）', y, 4400)
mot = [('sheet', '弹层'), ('loading', 'Loading'), ('navigation', '页面切换'), ('island', '灵动岛'), ('expand', '展开 / 折叠'), ('composer', '输入框'), ('voice', '语音输入'), ('model', '模型切换')]
for i, (n, label) in enumerate(mot):
    put(f'v2-motion-{n}', (i % 3) * 1520, y + (i // 3) * 1060, 1440, 940, f'动效 · {label}')

# merge into index: replace v2 boards, keep everything else
for k in [k for k, b in d['boards'].items() if b.get('page') == 'v2']:
    if k not in boards:
        print('keeping untouched v2 board', k)
for k, e in boards.items():
    d['boards'][k] = e
    if k not in d['order']:
        d['order'].append(k)
d['notes'].update(notes)
missing = [f for f in os.listdir(proj) if f.startswith('v2-') and f.endswith('.dc.html') and f not in d['boards']]
print('unplaced files:', missing)
json.dump(d, open(OUTF, 'w'), ensure_ascii=False, indent=1)
print('boards', len(d['boards']), 'v2', sum(1 for b in d['boards'].values() if b.get('page') == 'v2'))
