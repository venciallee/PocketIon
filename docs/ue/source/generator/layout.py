"""Where every board is shown: one table, subject by subject. Writes the canvas (source/canvas.json) and docs/ue/index.html.

    python3 layout.py docs/ue

A board is in the table exactly once, else this stops. A new state is one word here; its iPhone and Android, dark and light
boards follow from the name. Titles never carry a version: this is only ever the newest design, git has the older ones."""
import html, json, math, os, sys
from v2spec import RETIRED

E = '.dc.html'
# page id, name, groups: (title, boards that explain, states). A state is 'name|title'; 'a/b|title' when iPhone and Android differ.
PAGES = [
    ('start', '总览', [('最新的样子', 'overview|每一块的主要状态：左 iPhone，右 Android', '')]),
    ('standard', '规范', [
        ('一个用途一个值', 'standard|数值：间距、字号、颜色、圆角、文案;parts|零件：每种只有一个组件;interaction|行为和用词', ''),
        ('放到页面上', 'pages|十个关键页面的对齐线;flow|一个任务从头到尾;file-icons|文件类型图标', '')]),
    ('launch', '启动和登录', [
        ('Logo', 'v2-brand-icon|Logo 和 App 图标', ''),
        ('启动', 'launch-motion|启动页到首页;v2-launch|启动页', 'launch-motion|启动到首页，会动;ios:launch-motion-dark|启动到有列表的首页，会动'),
        ('连上电脑、登录', 'signin|配对和登录', 'welcome|第一次打开;welcome-connect|选怎么连;qr-scan|扫码;welcome-connecting|连接中;welcome-expired|登录过期;signin-opening|正在打开;signin|Google 的页面;signin-slow|超过 5 秒;signin-error|打不开;signin-done|已登录;signin-motion|从头到尾，会动')]),
    ('home', '首页和侧栏', [
        ('首页的三个列表', 'home-unread|三个列表，一套交互;home-lists|3 条，再多进弹窗；电脑离线时', 'home|只有一件事;home-unread|三个列表;home-unread-only|只有未读;home-running|每个都很多;home-waiting-sheet|全部等你处理;home-unread-sheet|全部未读;home-running-open|全部运行中'),
        ('全部批准、全部已读', 'home-actions|两个按钮;approve-all|全部批准，以及电脑离线时', 'review-asks|正在批准;home-unread-marked|已读，可以撤销;home-actions-motion|会动'),
        ('问候和顶部的电脑', 'home-greeting|问候怎么变小、变大;host-status|电脑胶囊怎么变', 'home-greeting-motion|问候变小、变大，会动;host-status-motion|离线到在线，会动;host-late-motion|同步变慢，会动'),
        ('侧栏', 'drawer-computers|电脑、项目、会话', 'drawer|侧栏;drawer-pinned|置顶展开;display-options|显示选项'),
        ('菜单', 'menus|一套菜单', 'context-menu|长按一条会话;chat-menu|会话里的 •••;menu-pinned|置顶以后;menu-archived|归档以后;menu-failed|没成功')]),
    ('chat', '会话', [
        ('读一段会话', 'chat-type|一行过程，然后是回答', 'chat-type-running|运行中;chat-type-done|完成;chat-type-open|点开过程;chat-type-report|长回答;chat-type-report-2|长回答，往下;chat-type-report-open|长回答，点开过程;chat-offline|电脑离线;chat-type-motion|收起和点开，会动'),
        ('步骤', 'steps-rail|一条线、一行字、只写名字', 'steps-rail-running|运行中;steps-rail-done|完成;steps-rail-open|点开一步;steps-rail-waiting|等你批准;steps-plan|计划;steps-messages|消息;steps-asks|几个审批;steps-bg|有后台任务'),
        ('后台任务', '', 'activity|半屏;activity-full|展开;activity-swarm|Swarm;bg-task-output|一个任务的输出;command-detail|一条命令'),
        ('加载', 'top-of-list|对话的两头：更早的消息、它的电脑；下拉刷新', '')]),
    ('content', '回答里的内容', [
        ('所有类型', 'chat-render|每一种内容', 'rich-markdown|文字、代码;rich-callouts|提示、公式;rich-embeds|文件、视频、音频;rich-media|图片;image-preview|图片，全屏;rich-html|网页;html-full|网页，全屏;rich-mermaid|流程图;mermaid-full|流程图，全屏'),
        ('表格', '', 'rich-table|很多列;table-groups|一个名字管几行;table-full|全屏;rich-table-motion|左右滑、展开，会动'),
        ('长文本', 'long-text|超长就收成卡片', 'longtext-composer|粘贴以后;longtext-sent|发出以后;longtext-page|打开;longtext-motion|从头到尾，会动'),
        ('一轮的结果', 'turn-cards|做出来的东西和 PR 状态;turn-changes|改了哪些文件，总在最后', 'chat-cards|三样东西和改动;chat-plan|计划等你点头;chat-changes|改了哪些文件;chat-changes-open|点开;ios:chat-changes-motion|点开、滑动、收起，会动'),
        ('改动', '', 'diff-review|这次会话的改动;file-diff|一个文件;diff-revert|撤销;diff-states|加载、失败、没有'),
        ('Artifacts 和计划', '', 'artifacts|半屏;artifacts-full|展开;artifacts-loading|加载中;artifacts-empty|还没有;artifacts-error|加载失败;artifact-viewer|打开一个;plan-review|审计划')]),
    ('composer', '输入框和审批', [
        ('输入框', 'composer-model|一行不动，多张图和长文本', 'composer-idle|键盘弹起，还没输入;typing|输入中;voice|说话;composer-chips|命令、skill、文件是句子里的词'),
        ('@ 和 /', 'composer-budget|列表占多高', 'composer-mention|@;composer-offline|@，电脑离线;slash|/'),
        ('排队的消息', 'queue|排队', 'queued|排着;queued-menu|长按;queued-edit|改;queued-unsent|撤回以后'),
        ('审批', 'approve-scopes|批准一次、这个会话、一直', 'chat|等你批准;approve-scopes|三种范围;approve-scoped|选了“这个会话”;approval-long|长命令;approval-long-open|长命令，展开'),
        ('提问', '', 'ask-question|它问你;side-question|/btw，你顺便问它')]),
    ('popup', '弹窗', [
        ('弹窗的标准', 'sheets|什么时候用哪种', ''),
        ('搜索会话', '', 'sheet-search|半屏;sheet-search-full|展开;sheet-search-none|没有结果'),
        ('选分支', 'branch|一步一步', 'branch-picker|半屏;branch-full|展开;branch-search|搜索;branch-loading|加载中;branch-more|滚到底;branch-error|加载失败'),
        ('选项目', '', 'sheet-project|半屏;sheet-project-full|展开;create-project|新建;folder-picker|选文件夹'),
        ('模型、权限、加内容', '', 'sheet-model/model|模型;sheet-permissions/permissions|权限;sheet-context/add-context|加内容'),
        ('跑在哪、确认', '', 'chat-location|会话跑在哪;alert|确认')]),
    ('automation', '自动化和插件', [
        ('自动化', '', 'automations|列表;automation-detail|一条;automation-new|新建;automation-edit|编辑;automation-prompt|用一句话建;automation-prompt-offline|用一句话建，电脑离线'),
        ('会话里的自动化卡片', 'auto-cards|卡片', 'auto-card|没打开;auto-card-running|运行中'),
        ('插件、规则', '', 'plugins|插件;rules-skills|Rules 和 skills')]),
    ('settings', '设置、反馈、版本', [
        ('设置', 'settings-3|三段', 'settings-3|设置;settings|要更新时;settings-zh|中文;settings-host|电脑;settings-appearance|外观;settings-permissions|权限;settings-notifications|通知;about|关于'),
        ('反馈', 'feedback|从 /feedback 到 GitHub', 'feedback-slash|/feedback;feedback-sheet|确认要发的内容;feedback-preview|看原文;feedback-connect|连 GitHub;feedback-done|发出去了;feedback-failed|没发出去;feedback-help|设置里的入口'),
        ('电脑和手机的版本', 'compat|四种情况', 'compat-banner|电脑稍旧;compat-pc-old|电脑太旧;compat-steps|怎么更新;compat-app-old|手机太旧;compat-verify|不知道版本;compat-offline-cache|离线只读'),
        ('从别的 App 分享过来', '', 'share|分享')]),
    ('notebook', '同步到 NotebookLM', [
        ('怎么走、和需求哪里不同', 'notebooklm|每天、第一次、三种结果、和需求哪里不同;notebooklm-notes|最终的文档，每种产物怎么处理，怎么改，文案', ''),
        ('每天看到的', '', 'notebooklm-sheet|主弹窗;notebooklm-preview|预览'),
        ('只看一次的、一闪而过的', 'v2-ios-notebooklm-entry|从哪进、选格式;v2-ios-notebooklm-picker|选笔记本、选产物;v2-ios-notebooklm-connect|第一次连接;v2-ios-notebooklm-progress-done|进行中、完成、看全文、修改;v2-ios-notebooklm-errors|停住的时候;v2-and-notebooklm-picker|Android，选笔记本、选产物;v2-and-notebooklm-connect|Android，第一次连接;v2-and-notebooklm-progress-done|Android，进行中、完成、修改', '')]),
    ('live', '灵动岛和小组件', [
        ('几个会话排着看', 'live-queue|灵动岛、锁屏、Live Update', 'live-needs|等你处理;live-unread|未读;live-lock|锁屏，几个会话;live-lock-unread|锁屏，一条未读;live-motion|切换、标为已读，会动'),
        ('有新消息', 'island-update|圆环走一圈，点亮起来', 'island-update-motion|会动'),
        ('尺寸和小组件', 'v2-live-activity|每种机型的尺寸;v2-widgets|小组件', '')]),
    ('watch', 'Apple Watch', [
        ('标准', 'watch-standard|颜色、字号、组件、动画、触感;watch-flow|页面怎么走', 'flow-motion|打开、交给 iPhone、返回，会动'),
        ('首页和电脑', 'watch-hosts|电脑名、切换;watch-first-sync|还没有电脑时', 'home|首页;home-connected|刚连上;home-switched|换到另一台;home-all-hosts|全部电脑;home-sent|刚发出去;home-motion|连上、收起，会动;home-first-sync-busy|正在同步;home-first-sync|没有回应;home-sign-in|iPhone 没登录;home-empty|没有任务;devices|选电脑'),
        ('断开时', 'watch-offline|三种断开', 'home-no-iphone|没连 iPhone;home-no-network|iPhone 没网;home-host-offline|电脑离线;devices-no-iphone|选电脑，没连 iPhone;devices-no-network|选电脑，没网;approve-blocked|审批，没连 iPhone;approve-blocked-network|审批，没网;chat-queued|回复排着'),
        ('说话', 'watch-voice|按住说，松开发', 'voice|按住回复;voice-listening|说话中;voice-cancel|滑出取消;voice-tap|轻点，不用按住;voice-motion|会动'),
        ('会话', 'watch-chat|打开在最新一轮;watch-render|每一种内容', 'chat|工作中;chat-latest|最新一轮;chat-done|完成;chat-told|超过 10 行;chat-history|往上滚;chat-loading|加载更早的;chat-new|来了新的;chat-plan|有计划;chat-missing|手表上没有;chat-motion|读、点、滚，会动'),
        ('等你处理', 'watch-asks|审批、权限、提问', 'chat-ask|会话里;approve|审批;approve-hold|按住中;approve-long|命令太长;approve-risk|有风险;question|提问;question-answered|已回答')]),
]
GAP, TITLE, SPACE = 80, 300, 620
READ = """这里只有最新的一版，一样东西一张。

左边是总览。其他分页按用途分：规范、首页、会话、输入框、弹窗……

每一页里，规则在左，状态在右；从上到下是 iPhone 深色、浅色，Android 深色、浅色。

旧版本不放在这里，在仓库的 git 历史里：每次设计更新是一个提交。"""


def split(s):
    return [x.split('|') for x in s.split(';') if x]


def boards_of(state, watch):
    """rows of (board, what to add to the title): iPhone dark, light, Android dark, light"""
    if watch:
        return [('v2-watch-' + state, '')], [], [], []
    only, _, state = state.rpartition(':')
    i, _, a = state.partition('/')
    a = a or i
    row = lambda n, t: [(n, t)] if n + E in SIZE else []
    r = (row(f'v2-ios-{i}', ' · iPhone'), row(f'v2-ios-{i}-light', ' · iPhone 浅色'), row(f'v2-and-{a}', ' · Android'), row(f'v2-and-{a}-light', ' · Android 浅色'))
    return r[:2] + ([], []) if only == 'ios' else r


def build(src):
    global SIZE
    SIZE = {}
    for f in os.listdir(src):
        if f.endswith(E):
            t = open(os.path.join(src, f)).read()
            p = json.loads('{' + t[t.index('"$preview"'):t.index("}}'") + 1] + '}')['$preview']
            SIZE[f] = (p['width'], p['height'])
            assert max(SIZE[f]) <= 8000, f'the canvas cuts it off: {f} {SIZE[f]}'
    boards, notes = {}, {}

    def put(name, x, y, title, page):
        f = name + E
        assert f in SIZE, f'no such board: {name}'
        assert f not in boards, f'twice in the table: {name}'
        w, h = SIZE[f]
        r = 52 if '-ios-' in f else 36 if '-and-' in f else 42 if w == 208 else 0
        round_ = {'radius': r} if r and w <= 412 else {}    # several phones on one board: the board has no corners
        boards[f] = {'x': x, 'y': y, 'w': w, 'h': h, 'title': title, 'page': page, **round_, **({'is_interactive': True} if r else {})}
        return w, h

    for pid, _, groups in PAGES:
        blocks = []
        for n, (title, specs, states) in enumerate(groups):
            first, x, ry = len(boards), 0, 0
            for s, t in split(specs):
                x += put(s if s.startswith('v2-') else 'v2-ds-' + s, x, 0, t, pid)[0] + GAP
            x += GAP if x and states else 0
            cols, step = split(states), 288 if pid == 'watch' else 492
            rows = [boards_of(s, pid == 'watch') for s, _ in cols]
            for c, col in enumerate(rows):
                assert any(col), f'no board for the state {cols[c]}'
            for r in range(4):
                tall = [put(b, x + c * step, ry, cols[c][1] + plat, pid)[1] for c, col in enumerate(rows) for b, plat in col[r]]
                ry += max(tall) + 120 if tall else 0
            own = list(boards.values())[first:]
            blocks.append((n, title, own, max(b['x'] + b['w'] for b in own), max(b['y'] + b['h'] for b in own)))
        # Subjects stand next to each other, a short one under its neighbour, and the page has little empty room and is no strip.
        def shelves(limit):
            at, x, y, high, wide, col = [], 0, 0, 0, 0, None
            for *_, w, h in blocks:
                if col and w <= col[1] and col[2] + SPACE + h <= high:
                    at.append((col[0], y + col[2] + SPACE))
                    col = (col[0], col[1], col[2] + SPACE + h)
                    continue
                if x and x + w > limit:
                    x, y, high = 0, y + high + SPACE, 0
                at.append((x, y))
                col, x, high = (x, w, h), x + w + 2 * SPACE, max(high, h)
                wide = max(wide, x - 2 * SPACE)
            shape = wide / (y + high)
            return wide * (y + high) * (1 + 0.3 * abs(math.log(shape / 2)) + (9 if shape > 4 or shape < 1 else 0)), at
        _, at = min((shelves(k) for k in range(4000, 40000, 500)), key=lambda k: k[0])
        for (n, title, own, w, _), (x, y) in zip(blocks, at):
            for b in own:
                b['x'] += x
                b['y'] += y
            notes[f'{pid}{n}'] = {'kind': 'title1', 'x': x, 'y': y - TITLE, 'text': title, 'maxW': max(1200, w), 'w': 240, 'page': pid}
    notes['read'] = {'x': 3040, 'y': 0, 'w': 760, 'size': 'l', 'fill': 'gray', 'page': 'start', 'text': READ}
    left = sorted(set(SIZE) - set(boards))
    assert not left, f'not in the table: {left}'
    back = sorted(set(k + E for k in RETIRED) & set(SIZE))
    assert not back, f'retired, but still there: {back}'
    return {'v': 3, 'createdOnFiles': {'v': 1, 'at': '2026-12-14T12:00:00Z'}, 'title': 'PocketIon Mobile · UE', 'launch': {'view': 'canvas', 'page': PAGES[0][0]},
            'pages': [{'id': i, 'name': n} for i, n, _ in PAGES], 'boards': boards, 'order': list(boards), 'notes': notes, 'designSystems': []}


CSS = ''':root { color-scheme: light dark; --bg:#F4F5F7; --fg:#0C0D10; --sec:#5E6066; --card:#FFFFFF; --hair:rgba(12,13,16,.08) }
@media (prefers-color-scheme: dark) { :root { --bg:#08090A; --fg:#F4F5F6; --sec:#8B8D93; --card:#131416; --hair:rgba(255,255,255,.09) } }
body { margin:0; background:var(--bg); color:var(--fg); font:15px/1.45 -apple-system, "Segoe UI", Inter, sans-serif }
a { color:inherit } header { padding:32px 32px 0 } h1 { margin:0; font-size:28px } header p { margin:6px 0 0; color:var(--sec); max-width:760px }
nav { position:sticky; top:0; z-index:1; background:var(--bg); display:flex; flex-wrap:wrap; gap:6px 18px; padding:14px 32px; border-bottom:1px solid var(--hair) } nav a { text-decoration:none; font-weight:600 }
section { padding:24px 32px 8px; scroll-margin-top:48px } h2 { font-size:22px; margin:0 } h3 { font-size:15px; margin:20px 0 10px; color:var(--sec) }
.row { display:flex; flex-wrap:wrap; gap:16px; align-items:flex-start; margin-bottom:16px }
.card { width:var(--w); text-decoration:none; display:flex; flex-direction:column; gap:4px }
.card img { width:100%; border-radius:14px; border:1px solid var(--hair); background:var(--card) } .card span { font-size:13px; font-weight:600 }
code { font-size:11px; color:var(--sec); overflow-wrap:anywhere } table { border-collapse:collapse } td { padding:3px 28px 3px 0; font-size:13px }'''


def index(root, c):
    esc = html.escape

    def picture(f):
        return next(p for d in ('ios', 'android', 'watch', 'system') if os.path.exists(os.path.join(root, p := f'{d}/{f.replace(E, ".png")}')))

    out, done = '', 0
    for pid, name, groups in PAGES:
        out += f'<section id="{pid}"><h2>{name}</h2>'
        for n, (title, specs, states) in enumerate(groups):
            size = len(split(specs)) + sum(len(r) for s, _ in split(states) for r in boards_of(s, pid == 'watch'))
            rows = {}
            for f, b in list(c['boards'].items())[done:done + size]:
                rows.setdefault(0 if b['w'] > 500 else b['y'] + 1, []).append((f, b))
            done += size
            out += f'<h3>{title}</h3>'
            for k in sorted(rows):
                out += '<div class="row">' + ''.join(
                    f'<a class="card" href="{picture(f)}" style="--w:{960 if pid == "start" else 320 if b["w"] > 500 else 170}px"><img loading="lazy" src="{picture(f)}" alt="{esc(b["title"])}"><span>{esc(b["title"])}</span><code>{f.replace(E, "")}</code></a>'
                    for f, b in rows[k]) + '</div>'
        out += '</section>'
    old = ''.join(f'<tr><td><code>{a}</code></td><td>{b}</td></tr>' for a, b in sorted(RETIRED.items()))
    nav = ''.join(f'<a href="#{p}">{n}</a>' for p, n, _ in PAGES) + '<a href="#gone">以前的名字</a>'
    return f'''<!doctype html><html lang="zh"><head><meta charset="utf-8"><meta name="viewport" content="width=device-width, initial-scale=1">
<title>PocketIon Mobile · UE</title>
<style>
{CSS}
</style></head><body>
<header><h1>PocketIon Mobile · UE</h1><p>只有最新的一版，一样东西一张。规则看 <a href="STANDARD.md">STANDARD.md</a>；旧版本在 git 里，两个版本之间改了什么：<code>python3 scripts/ue-diff.py &lt;commit&gt;</code>。</p></header>
<nav>{nav}</nav>
{out}
<section id="gone"><h2>以前的名字</h2><h3>左边的板子没有了，现在看右边的</h3><table>{old}</table></section>
</body></html>
'''


if __name__ == '__main__':
    root = sys.argv[1]
    c = build(os.path.join(root, 'source'))
    json.dump(c, open(os.path.join(root, 'source/canvas.json'), 'w'), ensure_ascii=False, indent=1)
    open(os.path.join(root, 'index.html'), 'w').write(index(root, c))
    for pid, name, _ in PAGES:
        b = [v for v in c['boards'].values() if v['page'] == pid]
        print(f'{name}: {len(b)} boards, {max(v["x"] + v["w"] for v in b)} x {max(v["y"] + v["h"] for v in b)}')
