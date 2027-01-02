"""Live queue: every conversation that matters, one at a time, outside the app.

iOS Live Activity (Dynamic Island, Lock Screen) and Android Live Update share one queue: Needs you, Running, Unread.
You flip through it in place; flipping never marks anything read. Sizes follow HIG > Live Activities (393 x 852) and the
shipped widget: mark in .leading, timer in .trailing (at most 64 pt), everything else in .bottom (at most 81 pt).
Android uses system templates only, so its buttons and bar are drawn the way the system draws them.
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2_la_watch import ring, SILVER, TRK
from v2_watch_kit import Loop

D = T['dark']
AMB, BLU, EMR, COR = '#F2B866', '#8EB4FF', '#6FD8A6', '#F07167'
INK, BODY, SEC, PILL, CTA, ON = '#F4F5F6', '#D4D6DA', '#8B8D93', '#232427', '#F4F5F6', '#08090A'
QUIET = 'rgba(240,241,244,0.45)'
CUT = 'white-space: nowrap; overflow: hidden; text-overflow: ellipsis'
TAB = 'font-variant-numeric: tabular-nums'
DASH = 'rgba(142,180,255,0.6)'
tr = lambda en, zh, z: zh if z else en

RATE = dict(t='Add rate limiter', w='ledger-svc', h='MacBook Pro')
DARK_ = dict(t='Dark mode for settings', w='pocketion', h='Cloud')
CI = dict(t='Fix flaky CI retry', w='pocketion', h='MacBook Pro')
LOGS = dict(t='Rotate the audit logs', w='ledger-svc', h='MacBook Pro')
# What a card that isn't live says behind "Not live": the last thing known, then how long ago. Chinese puts the time first.
LAST = {'stale': ('4 of 7, 9m ago', '9 分钟前 4/7'), 'stale-open': ('9m ago', '9 分钟前'), 'stale-ask': ('Needs approval, 9m ago', '9 分钟前需要确认')}


# ---------------------------------------------------------------- the mark
def mark_(kind, size):
    if kind == 'unread': return ring(size, 1, SILVER, TRK, dot_color=EMR)
    if kind == 'needs': return ring(size, .6, SILVER, TRK, dot_color=AMB)
    if kind == 'failed': return ring(size, .6, SILVER, TRK, dot_color=COR)
    if kind == 'done': return ring(size, 1, SILVER, TRK)
    if kind == 'stale': return ring(size, .6, SEC, TRK)
    return ring(size, .6, SILVER, TRK)


# ---------------------------------------------------------------- iOS: compact, minimal
def trail(kind, text=''):
    if kind == 'needs': return f'<span style="width: 24px; height: 24px; border-radius: 12px; background: rgba(242,184,102,0.18); display: flex; align-items: center; justify-content: center">{fi("terminal", 14, AMB)}</span>'
    if kind == 'done': return ic('check', 18, EMR, 3)
    if kind == 'stale' and not text: return ''
    if kind == 'failed': return dot(COR, 8)
    c = {'unread': EMR, 'stale': SEC}.get(kind, INK)
    return f'<span style="{MONO}; font-size: 14px; font-weight: 600; color: {c}">{text}</span>'


def compact(kind, text='', guide=True):
    h, side, cut = 36.67, 52.33, 125
    o = f'outline: 1px dashed {DASH}; outline-offset: -1px;' if guide else ''
    reg = lambda x, al, pad: f'<span style="width: {side}px; height: {h}px; display: flex; align-items: center; justify-content: {al}; padding: {pad}; box-sizing: border-box; {o}">{x}</span>'
    lens = f'<span aria-hidden="true" style="width: {cut}px; height: {h}px; background: radial-gradient(circle at 84% 50%, #1B1D22 0 6px, transparent 7px)"></span>'
    return f'<div style="display: flex; width: fit-content; height: {h}px; border-radius: {h / 2}px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.09); overflow: hidden">{reg(mark_(kind, 22), "flex-end", "0 4px 0 0")}{lens}{reg(trail(kind, text), "flex-start", "0 0 0 4px")}</div>'


def minimal(kind, w=36.67, h=36.67, m=22):
    return f'<span style="width: {w}px; height: {h}px; border-radius: {h / 2}px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.09); outline: 1px dashed {DASH}; display: flex; align-items: center; justify-content: center; flex: none">{mark_(kind, m)}</span>'


# ---------------------------------------------------------------- iOS: expanded
timer = lambda s: f'<span style="{MONO}; font-size: 13px; color: {SEC}">{s}</span>'


def next_pill(i, n, tap=False):
    """Option B: one button. 60 x 32, inside the 64 pt the timer has today."""
    return (f'<button aria-label="Next conversation, {i} of {n}" style="width: 60px; height: 32px; border-radius: 16px; background: {PILL}; display: flex; align-items: center; justify-content: center; gap: 5px; {MONO}; font-size: 13px; font-weight: 600; color: {INK}">{i}/{n}{ic("chev_r", 12, INK, 2.8)}</button>')


def pair_pill(i, n):
    """Option A: back and next. Two 32 pt targets and the count between them: 92 wide."""
    b = lambda k, lab: f'<button aria-label="{lab}" style="width: 32px; height: 32px; display: flex; align-items: center; justify-content: center">{ic(k, 13, INK, 2.8)}</button>'
    return (f'<span style="width: 92px; height: 32px; border-radius: 16px; background: {PILL}; display: flex; align-items: center; justify-content: space-between; {MONO}; font-size: 13px; font-weight: 600; color: {INK}">'
            f'{b("back", "Previous conversation")}{i}/{n}{b("chev_r", "Next conversation")}</span>')


def pbtn(label, white=False, icon='', h=30):
    c = f'background: {CTA}; color: {ON}' if white else f'background: {PILL}; color: {INK}'
    ico = ic(icon, 12, ON if white else INK, 3.2) if icon else ''
    return f'<button style="height: {h}px; padding: 0 14px; border-radius: {h / 2}px; {c}; display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; white-space: nowrap; flex: none">{ico}{label}</button>'


stat = lambda s, c, age='': f'<span style="flex: 1; min-width: 0; font-size: 12px; font-weight: 500; line-height: 15px; color: {c}; {CUT}">{s}' + (f'<span style="color: {SEC}; font-weight: 400; {TAB}"> · {age}</span>' if age else '') + '</span>'


def segs(done, active=None, n=7, c=BLU, h=4, track='rgba(255,255,255,0.16)'):
    x = ''.join(f'<span style="flex: 1; height: {h}px; border-radius: 2px; background: {c if i < done else (active if (active and i == done) else track)}"></span>' for i in range(n))
    return f'<div aria-hidden="true" style="display: flex; gap: 3px">{x}</div>'


def words_(it, ts=14, ss=11.5):
    return (f'<span style="display: flex; flex-direction: column; gap: 1px"><span class="ttl" style="font-size: {ts}px; line-height: {ts + 3}px; font-weight: 600; color: {INK}; {CUT}">{it["t"]}</span>'
            f'<span style="font-size: {ss}px; line-height: 14px; color: {SEC}; {CUT}">{it["w"]} · {it["h"]}</span></span>')


def bottom(kind, z=False, solo=False, cmd=False):
    """The .bottom region, 81 at most, 4 of it padding under the last row."""
    col = lambda gap, *x: f'<div class="bottom" style="display: flex; flex-direction: column; gap: {gap}px; padding-bottom: 4px">{"".join(x)}</div>'
    row = lambda *x: f'<div class="row" style="display: flex; align-items: center; gap: 8px; height: 30px">{"".join(x)}</div>'
    if kind == 'needs':
        age = '' if solo else '2:41'
        acts = pbtn(tr('Deny', '拒绝', z)) + pbtn(tr('Allow', '允许', z), True, 'check')
        if cmd:
            c = f'<code style="{MONO}; font-size: 11.5px; line-height: 14px; color: {BODY}; background: #0E0F11; border-radius: 7px; padding: 2px 8px; {CUT}">vegeta attack -rate=2000/s -duration=30s</code>'
            return col(4, f'<span style="font-size: 14px; line-height: 17px; font-weight: 600; {CUT}">{RATE["t"]}</span>', c, row(stat(tr('Needs approval', '需要确认', z), AMB, age), acts))
        return col(8, words_(RATE), row(stat(tr('Needs approval', '需要确认', z), AMB, age), acts))
    if kind == 'running':
        act = f'<span style="flex: 1; min-width: 0; {MONO}; font-size: 12.5px; color: {BODY}; {CUT}">go test ./internal/...</span>' if cmd else f'<span style="flex: 1; min-width: 0; font-size: 12.5px; color: {BODY}; {CUT}">{tr("Running the tests", "正在运行测试", z)}</span>'
        cnt = tr('4 of 7', '4/7', z) + ('' if solo else ' · 6:12')
        line_ = f'<div class="row" style="display: flex; align-items: center; gap: 8px; height: 15px">{arc("dark", 12)}{act}<span style="font-size: 12.5px; color: {SEC}; {TAB}; white-space: nowrap">{cnt}</span></div>'
        return col(10, words_(DARK_), line_, segs(4, SILVER))
    if kind == 'read':
        return col(8, words_(CI), row(ic('check', 13, EMR, 3.2), f'<span style="font-size: 13px; font-weight: 600; color: {EMR}">{tr("Read", "已读", z)}</span>'))
    if kind == 'failed':
        return col(8, words_(CI), row(stat(tr('Failed', '失败', z), '#F48A81', tr('5m', '5 分钟前', z)), pbtn(tr('Mark read', '标为已读', z), True, 'check')))
    if kind in LAST:
        return col(8, words_(RATE if kind == 'stale-ask' else LOGS if kind == 'stale-open' else DARK_), row(stat(tr('Not live', '未实时同步', z), BODY, tr(*LAST[kind], z))))
    if kind == 'sync':
        return col(8, words_(DARK_), row(arc('dark', 12), f'<span style="font-size: 12.5px; color: {BODY}">{tr("Syncing", "正在同步", z)}</span>'))
    return col(8, words_(CI), row(stat(tr('New reply', '新回复', z), EMR, tr('5m', '5 分钟前', z)), pbtn(tr('Mark read', '标为已读', z), True, 'check')))


MK = {'needs': 'needs', 'running': 'running', 'unread': 'unread', 'read': 'done', 'failed': 'failed', 'stale': 'stale', 'stale-open': 'stale', 'stale-ask': 'stale', 'sync': 'stale'}
AGE = {'needs': '2:41', 'running': '6:12'}


def island(kind, i=1, n=1, z=False, cmd=False, opt='B', guide=False, cls='', trail_=None, mk=None):
    """371 wide. The camera takes the middle of the first row; .bottom starts under it."""
    tr_ = trail_ if trail_ is not None else ('' if kind == 'read' and n == 1 else (timer(AGE[kind]) if n == 1 and kind in AGE else ('' if n == 1 else (next_pill(i, n) if opt == 'B' else pair_pill(i, n)))))
    g = (f'<span aria-hidden="true" style="position: absolute; left: 13px; right: 13px; top: 48px; height: 81px; border: 1px dashed {DASH}; border-radius: 4px; box-sizing: border-box"></span>' if guide else '')
    return (f'<div class="{cls}" style="position: relative; width: 371px; border-radius: 44px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,0.10); color: {INK}; box-sizing: border-box; padding: 48px 20px 14px; font-family: Inter, system-ui, sans-serif">'
            f'<span aria-hidden="true" style="position: absolute; left: 123px; top: 0; width: 125px; height: 37px; border-radius: 0 0 19px 19px; background: radial-gradient(circle at 84% 50%, #1B1D22 0 6px, transparent 7px)"></span>'
            f'<span style="position: absolute; left: 20px; top: 8px; height: 32px; display: flex; align-items: center">{mk or mark_(MK[kind], 28)}</span><span class="trailing" style="position: absolute; right: 16px; top: 8px; height: 32px; display: flex; align-items: center">{tr_}</span>'
            f'<div style="min-height: 77px">{bottom(kind, z, n == 1, cmd)}</div>{g}</div>')


# ---------------------------------------------------------------- iOS: Lock Screen
LOCK = 'background: rgba(24,25,27,0.92); box-shadow: 0 0 0 1px rgba(255,255,255,0.08)'


def lock_one(kind='unread', z=False):
    if kind in LAST:
        return (f'<div class="lock" style="width: 371px; border-radius: 24px; {LOCK}; padding: 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 10px; color: {INK}"><div style="display: flex; align-items: center; gap: 10px">{mark_("stale", 32)}'
                f'<span style="flex: 1; min-width: 0">{words_(RATE if kind == "stale-ask" else DARK_, 15, 12)}</span></div><div style="display: flex; align-items: center; height: 18px">{stat(tr("Not live", "未实时同步", z), BODY, tr(*LAST[kind], z)).replace("font-size: 12px", "font-size: 13px")}</div></div>')
    age = tr('5m', '5 分钟前', z)
    row = {'unread': f'<div style="display: flex; align-items: center; gap: 8px">{stat(tr("New reply", "新回复", z), EMR)}{pbtn(tr("Mark read", "标为已读", z), True, "check", 34)}</div>',
           'read': f'<div style="display: flex; align-items: center; gap: 7px; height: 34px; font-size: 13px; font-weight: 600; color: {EMR}">{ic("check", 13, EMR, 3.2)}{tr("Read", "已读", z)}</div>'}[kind]
    return (f'<div class="lock" style="width: 371px; border-radius: 24px; {LOCK}; padding: 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 10px; color: {INK}"><div style="display: flex; align-items: center; gap: 10px">{mark_("unread" if kind == "unread" else "done", 32)}'
            f'<span style="flex: 1; min-width: 0">{words_(CI, 15, 12)}</span><span style="font-size: 13px; color: {SEC}; {TAB}">{age}</span></div>{row}</div>')


def lrow(kind, it, sub, end):
    return (f'<div style="display: flex; align-items: center; gap: 10px; height: 38px">{mark_(kind, 26)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 14px; line-height: 17px; font-weight: 600; {CUT}">{it["t"]}</span>'
            f'<span style="font-size: 12px; line-height: 15px; color: {SEC}; {CUT}">{sub}</span></span>{end}</div>')


def lock_many(z=False, rows=3, read=False, old=False):
    ln = f'<span style="height: 1px; margin-left: 36px; background: rgba(255,255,255,0.09)"></span>'
    head_ = {3: tr('1 needs you · 1 running · 1 unread', '1 项等你处理 · 1 项运行中 · 1 项未读', z), 2: tr('1 needs you · 1 running', '1 项等你处理 · 1 项运行中', z)}[rows]
    end3 = f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; color: {EMR}">{ic("check", 12, EMR, 3.2)}{tr("Read", "已读", z)}</span>' if read else pbtn(tr('Mark read', '标为已读', z), False, '', 30)
    was = f'<span style="font-size: 13px; color: {SEC}; {TAB}">{tr("9m", "9 分钟前", z)}</span>'
    if old: head_ = tr('Not live', '未实时同步', z) + (tr(' · 1 unread', ' · 1 项未读', z) if rows == 3 else '')
    rs = [lrow('stale' if old else 'needs', RATE, tr('4 of 7 done · needs approval', '已完成 4/7 · 需要确认', z), was if old else pbtn(tr('Review', '查看', z), True, '', 30)),
          lrow('stale' if old else 'running', DARK_, tr('Cloud · 4 of 7 done', '云端 · 已完成 4/7', z), was if old else timer('6:12')),
          lrow('done' if read else 'unread', CI, tr('MacBook Pro · new reply, 5m', 'MacBook Pro · 新回复 · 5 分钟前', z), end3)][:rows]
    return (f'<div class="lock" style="width: 371px; border-radius: 24px; {LOCK}; padding: 10px 14px; box-sizing: border-box; display: flex; flex-direction: column; gap: 1px; color: {INK}">'
            f'<div style="display: flex; align-items: center; gap: 8px; height: 17px; font-size: 12px; color: {SEC}; {CUT}">{mark(15, SILVER, 2.4)}PocketIon · {head_}</div>{ln.join(rs)}</div>')


# ---------------------------------------------------------------- Android: system templates only
AF = 'font-family: Roboto, Inter, system-ui, sans-serif'


def chip(kind, text):
    icon = f'<span style="width: 18px; height: 18px; display: flex; align-items: center; justify-content: center">{mark(14, "#E6E7EA", 2.6)}</span>'
    return f'<span class="chip" style="align-self: flex-start; height: 24px; padding: 0 9px 0 5px; border-radius: 12px; background: #34363B; display: inline-flex; align-items: center; gap: 4px; font-size: 13px; font-weight: 600; color: #F4F5F6; white-space: nowrap; {TAB}; {AF}">{icon}{text}</span>'


def act_row(*labels):
    return '<div class="acts" style="display: flex; gap: 4px; margin: 2px -12px -6px">' + ''.join(f'<button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 600; color: #DDE3F0; white-space: nowrap">{x}</button>' for x in labels) + '</div>'


def note_old(kind, i=1, n=1, z=False, w=372):
    """Not live. The time in the head is the system's own and counts on by itself, so the text doesn't say it again. No bar."""
    it = RATE if kind == 'stale-ask' else LOGS if kind == 'stale-open' else DARK_
    text = tr('Syncing', '正在同步', z) if kind == 'sync' else tr('Not live', '未实时同步', z) + {'stale': tr(' · 4 of 7', ' · 4/7', z), 'stale-open': '', 'stale-ask': tr(' · Needs approval', ' · 需要确认', z)}[kind]
    head_ = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12px; color: #B9BCC4"><span style="width: 20px; height: 20px; border-radius: 10px; background: #8B8D93; display: flex; align-items: center; justify-content: center">{mark(13, "#0B0C0E", 2.6)}</span>'
             f'<span style="{CUT}">PocketIon · {it["w"]} · {tr(it["h"], "云端" if it["h"] == "Cloud" else it["h"], z)} · {tr("9m", "9 分钟", z)}</span></div>')
    return (f'<div class="and" style="width: {w}px; border-radius: 28px; background: #1E2023; padding: 14px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 9px; color: {INK}; {AF}">{head_}'
            f'<div style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 15px; font-weight: 600; {CUT}">{it["t"]}</span><span style="font-size: 14px; color: #C9CCD3; {CUT}">{text}</span></div>'
            + (act_row(tr(f'Next ({i}/{n})', f'下一个 ({i}/{n})', z)) if n > 1 else '') + '</div>')


def note_(kind, i=1, n=1, z=False, public=False, old=False, cmd=False, w=372):
    """One system notification. Title, text, bar, up to three actions: nothing here is ours to style but words, order and colours."""
    it = {'needs': RATE, 'running': DARK_, 'unread': CI, 'read': CI}[kind]
    nx = [tr(f'Next ({i}/{n})', f'下一个 ({i}/{n})', z)] if n > 1 else []
    title = it['t'] + (tr(' · needs you', ' · 需要你', z) if kind == 'needs' and public else '')
    text = {'needs': tr('Run a command? · step 5 of 7', '运行命令？· 第 5/7 步', z) if (public or not cmd) else 'vegeta attack -rate=2000/s -duration=30s',
            'running': tr('Cloud · 4 of 7 done', '云端 · 已完成 4/7', z) if public else tr('Running the tests · step 5 of 7', '正在运行测试 · 第 5/7 步', z),
            'unread': tr('New reply', '新回复', z), 'read': tr('Read', '已读', z)}[kind]
    acts = {'needs': nx + [tr('Deny', '拒绝', z), tr('Allow', '允许', z)] + ([] if nx else [tr('Open', '打开', z)]), 'running': nx + [tr('Stop', '停止', z)], 'unread': nx + [tr('Mark read', '标为已读', z)], 'read': []}[kind]
    trk = '#3A3C40'
    h = 4 if old else 6
    if old:
        frac = {'needs': 4 / 7, 'running': 4 / 7, 'unread': 1, 'read': 1}[kind]
        c = {'needs': AMB, 'running': BLU, 'unread': EMR, 'read': EMR}[kind]
        bar = f'<span aria-hidden="true" style="height: {h}px; border-radius: 2px; background: linear-gradient(90deg, {c} {frac * 100:.0f}%, {trk} 0)"></span>'
    else:
        bar = {'needs': segs(4, AMB, h=h, track=trk), 'running': segs(4, None, h=h, track=trk), 'unread': segs(7, c=EMR, h=h), 'read': segs(7, c=EMR, h=h)}[kind]
    when = {'needs': tr('now', '现在', z), 'running': tr('now', '现在', z), 'unread': tr('5m', '5 分钟', z), 'read': tr('now', '现在', z)}[kind]
    sub = it['h'] if public else f'{it["w"]} · {it["h"]}'
    small = {'needs': AMB, 'running': BLU, 'unread': EMR, 'read': EMR}[kind]
    head_ = (f'<div style="display: flex; align-items: center; gap: 8px; font-size: 12px; color: #B9BCC4"><span style="width: 20px; height: 20px; border-radius: 10px; background: {small}; display: flex; align-items: center; justify-content: center">{mark(13, "#0B0C0E", 2.6)}</span>'
             f'<span style="{CUT}">PocketIon · {sub} · {when}</span></div>')
    return (f'<div class="and" style="width: {w}px; border-radius: 28px; background: #1E2023; padding: 14px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 9px; color: {INK}; {AF}">{head_}'
            f'<div style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 15px; font-weight: 600; {CUT}">{title}</span><span style="font-size: 14px; color: #C9CCD3; {CUT}">{text}</span></div>{bar}{act_row(*acts) if acts else ""}</div>')


def folded(w=372):
    """A normal notification, folded by the system: name, state, time. The buttons come when it is opened."""
    return (f'<div class="and" style="width: {w}px; border-radius: 28px; background: #1E2023; padding: 13px 16px; box-sizing: border-box; display: flex; align-items: center; gap: 12px; color: {INK}; {AF}"><span style="width: 24px; height: 24px; border-radius: 12px; background: {EMR}; display: flex; align-items: center; justify-content: center; flex: none">{mark(15, "#0B0C0E", 2.6)}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 15px; font-weight: 600; {CUT}">{CI["t"]} <span style="font-size: 12px; font-weight: 400; color: #B9BCC4">· 5m</span></span><span style="font-size: 14px; color: #C9CCD3">New reply</span></span>{ic("chev_d", 16, "#B9BCC4", 2.2)}</div>')


# ---------------------------------------------------------------- whole screens
WALL = 'background: radial-gradient(120% 70% at 20% 0%, #26304A 0%, #12161F 45%, #0A0B0E 100%)'
clock_i = f'<span style="position: absolute; left: 0; right: 0; top: 104px; text-align: center; font-size: 17px; font-weight: 600; color: rgba(255,255,255,.8)">Tuesday, 22 December</span><span style="position: absolute; left: 0; right: 0; top: 122px; text-align: center; font-size: 92px; line-height: 1.1; font-weight: 600; letter-spacing: -0.02em; color: #fff">9:41</span>'


def ios_home(card, tag=''):
    apps = ''.join(f'<span style="width: 62px; height: 62px; border-radius: 15px; background: rgba(255,255,255,{0.07 + (i * 7 % 5) * .012:.3f})"></span>' for i in range(20))
    return (f'<div style="position: absolute; inset: 0; {WALL}"></div><div aria-hidden="true" style="position: absolute; left: 28px; right: 28px; top: 236px; display: grid; grid-template-columns: repeat(4, 62px); justify-content: space-between; gap: 30px 0; opacity: .8">{apps}</div>'
            f'<div style="position: absolute; left: 11px; top: 11px">{card}</div>')


def ios_lock(card):
    return f'<div style="position: absolute; inset: 0; {WALL}"></div>{clock_i}<div style="position: absolute; left: 11px; bottom: 116px">{card}</div><span aria-hidden="true" style="position: absolute; left: 128px; right: 128px; bottom: 9px; height: 5px; border-radius: 3px; background: rgba(255,255,255,.7)"></span>'


def and_bar(c=''):
    return f'<div style="position: absolute; left: 20px; right: 20px; top: 12px; height: 24px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; {AF}">9:41{c}</div>'


def and_shade(c, *cards):
    tiles = ''.join(f'<span style="height: 56px; border-radius: 28px; background: {"#2F3A55" if i == 0 else "#24262A"}"></span>' for i in range(4))
    return (f'<div style="position: absolute; inset: 0; background: #0F1013"></div>{and_bar(c)}<div aria-hidden="true" style="position: absolute; left: 12px; right: 12px; top: 56px; display: grid; grid-template-columns: 1fr 1fr; gap: 8px">{tiles}</div>'
            f'<div style="position: absolute; left: 12px; right: 12px; top: 200px; display: flex; flex-direction: column; gap: 6px">{"".join(cards)}</div>')


def and_lock(*cards):
    return (f'<div style="position: absolute; inset: 0; {WALL}"></div>{and_bar()}<div style="position: absolute; left: 24px; top: 84px; font-size: 76px; line-height: .98; font-weight: 500; letter-spacing: -0.03em">09<br>41</div><span style="position: absolute; left: 28px; top: 248px; font-size: 15px; color: #C9CCD3">Tue, 22 Dec</span>'
            f'<div style="position: absolute; left: 12px; right: 12px; top: 296px; display: flex; flex-direction: column; gap: 6px">{"".join(cards)}</div><span style="position: absolute; left: 0; right: 0; bottom: 28px; display: flex; justify-content: center; color: #C9CCD3">{ic("fingerprint", 34, sw=1.6)}</span>')


# ---------------------------------------------------------------- motion: compact, open, flip, mark read, gone
def motion():
    """17 s loop on a Home Screen."""
    L = Loop('lq', 17)
    N = L.N
    T0, F1, F2, MR, NX, F3, MR2, GO, END = 1.6, 4.0, 5.8, 8.0, 8.9, 0, 0, 0, 15.6
    # shell: compact 230 x 37 at x 81 → expanded 371 x 139 at x 11
    c_, e_ = 'left: 81px; top: 11px; width: 230px; height: 37px; border-radius: 19px', 'left: 11px; top: 11px; width: 371px; height: 139px; border-radius: 44px'
    sh = L.an('$', [(0, c_), (T0, c_), (T0 + .42, e_), (13.6, e_), (13.98, c_), (N, c_)])
    vis = lambda *s, up=.18: L.show(*s, up=up)
    lay = lambda k, x: f'<div class="{k}" style="position: absolute; left: 0; top: 0; width: 371px; opacity: 0">{x}</div>'
    strip = lambda kind, i, n, **k: island(kind, i, n, **k).replace('box-shadow: 0 0 0 1px rgba(255,255,255,0.10);', '').replace('background: #000;', '', 1)
    x = (lay(vis((T0 + .2, F1)), strip('needs', 1, 3)) + lay(vis((F1 + .05, F2)), strip('running', 2, 3)) + lay(vis((F2 + .05, MR)), strip('unread', 3, 3))
         + lay(vis((MR + .03, NX), up=.08), strip('read', 3, 3, trail_='')) + lay(vis((NX + .05, 13.6)), strip('needs', 1, 2)))
    def co(kind, t='', k=''):
        s = compact(kind, t, False).replace('box-shadow: 0 0 0 1px rgba(255,255,255,0.09);', '').replace('background: #000;', '')
        return f'<div class="{k}" style="position: absolute; left: 0; top: 0">{s}</div>'
    cmp_ = co('needs', '', L.show((0, T0 + .1), (13.9, N)))
    shell = f'<div class="{sh}" style="position: absolute; background: #000; overflow: hidden; box-shadow: 0 0 0 1px rgba(255,255,255,0.10)">{x}{cmp_}</div>'
    hold = L.an('$', [(0, 'opacity: 0; transform: scale(.6)'), (.7, 'opacity: 0; transform: scale(.6)'), (.95, 'opacity: .5; transform: scale(1)'), (T0 + .05, 'opacity: .5; transform: scale(1.12)'), (T0 + .3, 'opacity: 0; transform: scale(1.2)'), (N, 'opacity: 0; transform: scale(.6)')], 'opacity: 0;', 'ease-out')
    press = f'<span class="{hold}" aria-hidden="true" style="position: absolute; left: 179px; top: 12px; width: 34px; height: 34px; border-radius: 17px; background: #fff; z-index: 9"></span>'
    PX, PY, BX, BY = 336, 35, 307, 114
    taps = press + L.tap(PX, PY, F1 - .02, F2 - .02) + L.tap(BX, BY, MR - .02)
    cap = lambda t, *s: f'<span class="{L.show(*s)}" style="position: absolute; left: 0; right: 0; top: 176px; text-align: center; font-size: 13px; color: rgba(255,255,255,.72); opacity: 0">{t}</span>'
    caps = (cap('Touch and hold', (.3, T0 + .3)) + cap('Flip. Nothing is marked read', (T0 + .6, MR - .5)) + cap('Mark read, on purpose', (MR - .3, NX - .1)) + cap('Two left. The count follows', (NX + .1, 12.6)))
    return ios_home('') + shell + taps + caps + L.style()


# ---------------------------------------------------------------- spec
# pt, English / Chinese, measured in the browser with Inter and Noto Sans CJK (SF Pro and PingFang are close)
WIDE = dict(needs='127 / 85', unread='87 / 93', btn='64 / 52', read='32 / 26', head='261 / 262', next='70 / 80', chip='53 · 23 / 39 · 23', n1='134 / 139', n2='96 / 117', n3='193 / 165', n4='48 / 50', n5='177 / 190', n6='20 / 51', n7='156 / 137')
def h2(n, s, sub=''):
    return f'<div style="display: flex; flex-direction: column; gap: 5px; padding-top: 26px; border-top: 1px solid {D["hair2"]}"><span style="font-size: 20px; font-weight: 700; letter-spacing: -0.01em"><span style="color: {SEC}">{n}</span>&nbsp; {s}</span>' + (f'<span style="font-size: 13.5px; line-height: 1.5; color: {SEC}">{sub}</span>' if sub else '') + '</div>'


def cell(title, sub, x, w=None, mh=36):
    ws = f'width: {w}px; ' if w else ''
    return (f'<div style="{ws}flex: none; display: flex; flex-direction: column; gap: 10px"><div style="min-height: {mh}px; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            + (f'<span style="font-size: 12px; line-height: 1.4; color: {SEC}">{sub}</span>' if sub else '') + f'</div>{x}</div>')


row = lambda *x, gap=36, wrap=True: f'<div style="display: flex; {"flex-wrap: wrap; " if wrap else ""}gap: 26px {gap}px; align-items: flex-start">{"".join(x)}</div>'


def table(cols, rows, widths=None):
    wd = widths or [None] * len(cols)
    st = lambda i: f'width: {wd[i]}px; ' if wd[i] else ''
    th_ = ''.join(f'<th style="{st(i)}text-align: left; padding: 8px 14px 8px 0; font-size: 12px; font-weight: 600; color: {SEC}; border-bottom: 1px solid {D["hair2"]}">{c}</th>' for i, c in enumerate(cols))
    td = lambda c, b: f'<td style="padding: 9px 14px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600; color: " + INK if b else "color: " + BODY}">{c}</td>'
    return f'<table style="border-collapse: collapse; width: 100%"><tr>{th_}</tr>' + ''.join('<tr>' + ''.join(td(c, i == 0) for i, c in enumerate(r)) + '</tr>' for r in rows) + '</table>'


def small(x, S=.62, w=371, h=142):
    return f'<div style="width: {w * S:.0f}px; height: {h * S:.0f}px; flex: none; position: relative"><div style="position: absolute; left: 0; top: 0; transform: scale({S}); transform-origin: 0 0">{x}</div></div>'


def arrow(lab, w=86):
    return f'<div style="width: {w}px; height: 88px; flex: none; display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 5px; font-size: 11.5px; line-height: 1.3; text-align: center; color: {SEC}">{lab}<svg width="{w - 16}" height="8" viewBox="0 0 {w - 16} 8" aria-hidden="true"><path d="M1 4H{w - 19}M{w - 23} 1l4 3-4 3" fill="none" stroke="#6B6E76" stroke-width="1.4"/></svg></div>'


def zone(x, y, w, h, c, n):
    return f'<span style="position: absolute; left: {x}px; top: {y}px; width: {w}px; height: {h}px; border-radius: 10px; border: 1.5px solid {c}; background: {rgba(c, .14)}; box-sizing: border-box"></span><span style="position: absolute; left: {x + w - 9}px; top: {y - 9}px; width: 18px; height: 18px; border-radius: 9px; background: {c}; color: #08090A; font-size: 11px; font-weight: 700; display: flex; align-items: center; justify-content: center">{n}</span>'


def spec():
    G = lambda i, s: f'<span style="display: flex; align-items: center; gap: 10px; font-size: 14px; font-weight: 600">{mark_(i, 24)}{s}</span>'
    ar = f'<span style="color: #6B6E76; display: flex">{ic("chev_r", 16, "#6B6E76", 2.2)}</span>'
    queue = (f'<div style="display: flex; align-items: center; gap: 18px; padding: 16px 22px; border-radius: 20px; background: #101114; border: 1px solid {D["hair"]}; width: fit-content">{G("needs", "Needs you")}{ar}{G("running", "Running")}{ar}{G("failed", "Failed")}{ar}{G("unread", "Unread")}'
             f'<span style="font-size: 13px; color: {SEC}; margin-left: 14px">Newest first in each group. A failed run is an unread one, with a coral dot. Nine at most.</span></div>')
    cm = lambda t, s, *a: cell(t, s, compact(*a), 230, 52)
    comp = (row(cm('Running', 'Its own progress', 'running', '4/7'), cm('Several running', 'The front one. No steps known: how many cards are inside', 'running', '2'), cm('Needs you', 'Always this while anything waits, whatever you flipped to', 'needs'), cm('Unread', 'How many, in green', 'unread', '1'), cm('Several unread', '', 'unread', '3'), cm('Just read, or done', '', 'done'), gap=46))
    bad = lambda x: f'<span style="color: #F48A81">{x}</span>'
    comp2 = (f'<div style="display: flex; gap: 46px; align-items: flex-start">{cm(bad("Not live, before"), "Counted what waits and runs: 4. The card inside says 6", "stale", "4")}{cm("Not live", "Grey. The number is how many cards are inside", "stale", "6")}{cm("Not live, only one", "No number: there is nothing to count", "stale")}'
             f'<div style="flex: 1; padding-left: 34px; border-left: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5; color: {BODY}"><b>One number, one meaning.</b> Outside there is either the front one’s steps, 4/7, or how many cards are inside: the 6 of 3/6. Both come from the same saved queue, so they can’t differ, live or not. '
             'How many still run or wait is never said once it isn’t live: nobody knows. Minimal has no number, one or several.</div></div>')
    mn = lambda t, k: cell(t, '', f'<div style="display: flex; align-items: center; gap: 14px">{minimal(k)}{minimal(k, 28, 28, 18)}</div>', 120, 18)
    big = lambda x, cap: f'<div style="display: flex; flex-direction: column; align-items: center; gap: 8px; font-size: 12px; color: {SEC}"><span style="width: 92px; height: 92px; border-radius: 46px; background: #000; box-shadow: 0 0 0 1px rgba(255,255,255,.09); display: flex; align-items: center; justify-content: center">{x}</span>{cap}</div>'
    mini = (row(mn('Running', 'running'), mn('Needs you', 'needs'), mn('Unread', 'unread'), mn('Failed', 'failed'), mn('Read, done', 'done'), mn('Not live', 'stale'),
                f'<div style="display: flex; gap: 22px; align-items: flex-start; padding-left: 34px; border-left: 1px solid {D["hair"]}">{big(mark_("running", 56), "Running")}{big(mark_("needs", 56), "Needs you")}{big(mark_("unread", 56), "Unread")}'
                f'<span style="width: 350px; font-size: 13px; line-height: 1.5; color: {BODY}"><b>One mark, one dot.</b> The mark always has its colours: blue, and gold at the gap. The dot says what is going on, in the colours of the lists in the app: amber needs you, green unread, coral failed. None while it runs, and once you have read it the dot goes out. When the computer isn’t connected, all of it is grey. The dot is small: 3.8 of 24, where the ring’s line is 2.2. It sits in the gap and touches nothing. Beside it the number, the terminal or the check says the same without colour.</span></div>', gap=18))
    tz = lambda w, c: f'<span aria-hidden="true" style="position: absolute; right: 16px; top: 4px; width: {w}px; height: 40px; border: 1px dashed {c}; border-radius: 4px; box-sizing: border-box"></span>'
    optA = f'<div style="position: relative">{island("unread", 2, 3, opt="A")}{tz(64, DASH)}</div>'
    optB = f'<div style="position: relative">{island("unread", 2, 3)}{tz(64, DASH)}</div>'
    opts = row(cell('A · Back and next', 'Dashed: the 64 pt the timer has there today', optA, 371), cell(f'<span style="color: {EMR}">B · One button. Use this one</span>', 'Fits inside those 64 pt', optB, 371),
               '<div style="flex: 1; min-width: 620px">' + table(['', 'A', 'B'], [
                   ('Width in .trailing', '92 pt. More than the widget has ever used there. Too much, and iOS blacks out the card', '60 pt. Inside the 64 pt that ship today'),
                   ('Each target', '32 × 32, side by side', '60 × 32. The region is 36.67 high, so 44 isn’t possible for either'),
                   ('A missed tap', 'Goes the wrong way, or opens the app', 'Less likely: nearly twice as wide'),
                   ('Going back', 'One tap', 'Round again: 2 taps with 3 conversations'),
                   ('Same as Android', 'No, there is only Next', 'Yes'),
                   ('Timer', 'In the status line', 'In the status line. With one conversation it stays top right')], [130, None, None]) + '</div>', wrap=False)
    ex = lambda t, s, *a, **k: cell(t, s, island(*a, **k), 371)
    exp1 = row(ex('One · Needs you', 'As today: timer top right, no pill', 'needs', guide=True), ex('One · Running', '', 'running', guide=True), ex('One · Unread', 'Nothing top right', 'unread', guide=True), cell('One · Read', '3 s, then it is gone', island('read'), 371), gap=38)
    exp2 = row(ex('Several · Needs you', 'The time moves next to the status', 'needs', 1, 3), ex('Several · Running', 'Stop stays in the app', 'running', 2, 3), ex('Several · Unread', 'New reply, never its text', 'unread', 3, 3), cell('Several · Read', '0.8 s, no buttons, then the next one', island('read', 3, 3, trail_=''), 371), gap=38)
    exp3 = row(ex('Commands shown', 'Only if turned on in Settings', 'needs', 1, 3, cmd=True), ex('Commands shown · Running', '', 'running', 2, 3, cmd=True), ex('Failed', 'Same button', 'failed', 3, 3), cell('One · Not live', 'Grey, no clock: it would run on by itself', island('stale'), 371), gap=38)
    exz = row(ex('简体中文', '', 'needs', 1, 3, z=True), ex('&nbsp;', '', 'running', 2, 3, z=True), ex('&nbsp;', '', 'unread', 3, 3, z=True), cell('&nbsp;', '', island('read', z=True), 371), gap=38)
    nl = lambda z: [island('stale', 3, 6, z), island('stale-open', 4, 6, z), island('stale-ask', 1, 6, z), island('sync', 3, 6, z)]
    en_, zh_ = nl(False), nl(True)
    exn = row(*(cell(t, s_, f'<div style="display: flex; flex-direction: column; gap: 14px">{a}{b}</div>', 371) for (t, s_), a, b in zip((
        ('Not live · Running', 'The last thing known, then how long ago'), ('Not live · No steps known', 'Only how long ago'),
        ('Not live · Needs you', 'It asked; nobody knows if it still does. So no Deny, no Allow'), ('You tap ›', 'The next card at once, and it asks the computers: Syncing')), en_, zh_)), gap=38)
    exo = (f'<div style="display: flex; gap: 38px; align-items: flex-start">{cell("In the same queue · Unread", "It can’t get old: its colours, its button", island("unread", 5, 6), 371)}<div style="flex: 1">'
           + table(['After ›', ''], [
               ('At once', 'The next card, from the queue saved on the phone. If it runs or waits, its line says Syncing with a small ring. No buttons. An unread one looks as always'),
               ('An answer', 'Everything is live again: colours, buttons, bar, the clock. Buttons count 0.7 s later, as on any new card. A second › while it asks only flips'),
               ('No answer in 10 s', 'Not live again, with the same time as before. No error: nothing was lost'),
               ('No internet', 'It doesn’t ask. The card flips and stays Not live')], [150, None]) + '</div></div>')
    lock2 = row(cell('One · Not live', 'Grey, no clock, no bar. The line says the last thing known', lock_one('stale'), 371), cell('One · Needs you, not live', 'No buttons. A tap opens it', lock_one('stale-ask'), 371),
                cell('Several · Two are not live', 'The head says it, the row says since when', lock_many(old=True), 371), cell('简体中文', '', lock_many(True, old=True), 371), gap=38)
    lock = row(cell('One · Unread', 'No bar: it is finished. 105 high', lock_one(), 371), cell('One · Read', '3 s, then it is gone', lock_one('read'), 371), cell('Several', 'Up to three rows, so no flipping here', lock_many(), 371), cell('Several · 简体中文', '', lock_many(True), 371), gap=38)
    A = lambda t, s, c, *cards: cell(t, s, f'<div style="width: 372px; display: flex; flex-direction: column; gap: 12px">{c}{"".join(cards)}</div>', 372)
    lab = lambda s: f'<span style="font-size: 11.5px; font-weight: 600; color: {SEC}; margin: 4px 0 -4px">{s}</span>'
    L16, LK, O15 = lab('Unlocked, Android 16'), lab('Locked, public version'), lab('Android 10 to 15')
    andm = row(A('Needs you', 'Chip: Approve', chip('needs', 'Approve'), L16, note_('needs', 1, 3), LK, note_('needs', 1, 3, public=True), O15, note_('needs', 1, 3, old=True)),
               A('Running', 'Chip: steps done', chip('running', '4/7'), L16, note_('running', 2, 3), LK, note_('running', 2, 3, public=True), O15, note_('running', 2, 3, old=True)),
               A('Unread', 'Chip: still the front of the queue', chip('unread', 'Approve'), L16, note_('unread', 3, 3), LK, note_('unread', 3, 3, public=True), O15, note_('unread', 3, 3, old=True)),
               A('Only unread left', 'A normal notification: no chip, you can fold it and swipe it away', f'<span style="height: 24px; display: flex; align-items: center; font-size: 12.5px; color: {SEC}">No chip</span>', lab('Folded, opened, then Read for 3 s'), folded(), note_('unread'), note_('read'), lab('简体中文'), note_('needs', 1, 3, z=True), note_('unread', 3, 3, z=True)), gap=45)
    andn = row(*(cell(t, s_, f'<div style="display: flex; flex-direction: column; gap: 12px">{a}{b}</div>', 372, 54) for t, s_, a, b in (
        ('Not live · Running', 'No chip: the system has it only for what is live', note_old('stale', 3, 6), note_old('stale', 3, 6, True)),
        ('Not live · No steps known', 'The time in the head is the system’s and counts on', note_old('stale-open', 4, 6), note_old('stale-open', 4, 6, True)),
        ('Not live · Needs you', 'No Deny, no Allow. Next stays where it is', note_old('stale-ask', 1, 6), note_old('stale-ask', 1, 6, True)),
        ('You tap Next', 'The next card at once. With an answer the chip is back', note_old('sync', 3, 6), note_old('sync', 3, 6, True)))), gap=45)
    order = (f'<div style="display: flex; gap: 40px; align-items: flex-start"><div style="width: 372px; display: flex; flex-direction: column; gap: 6px"><span style="font-size: 13px; font-weight: 700; color: #F48A81">Next last</span><span style="font-size: 12px; color: {SEC}; min-height: 34px">Running, tap Next, tap again in the same place: Allow</span>'
             + ''.join(f'<div style="border-radius: 16px; background: #1E2023; padding: 6px 16px; position: relative; {AF}">{act_row(*a)}<span style="position: absolute; left: {x}px; top: 10px; width: {w}px; height: 36px; border-radius: 18px; border: 1.5px solid {c}; box-sizing: border-box"></span></div>' for a, x, w, c in ((('Stop', 'Next (2/3)'), 62, 96, '#8B8D93'), (('Deny', 'Allow', 'Next (1/3)'), 64, 64, '#F07167')))
             + f'</div><div style="width: 372px; display: flex; flex-direction: column; gap: 6px"><span style="font-size: 13px; font-weight: 700; color: {EMR}">Next first. Use this one</span><span style="font-size: 12px; color: {SEC}; min-height: 34px">Next never moves. Allow is alone in the third place</span>'
             + ''.join(f'<div style="border-radius: 16px; background: #1E2023; padding: 6px 16px; position: relative; {AF}">{act_row(*a)}<span style="position: absolute; left: 6px; top: 10px; width: 96px; height: 36px; border-radius: 18px; border: 1.5px solid {EMR}; box-sizing: border-box"></span></div>' for a in (('Next (2/3)', 'Stop'), ('Next (1/3)', 'Deny', 'Allow')))
             + '</div><div style="flex: 1">' + table(['', 'Android 16', 'Android 10 to 15'], [
                 ('Template', 'ProgressStyle, one segment per step', 'BigTextStyle and setProgress'),
                 ('Bar', 'Done blue, the step that waits amber. Finished: all green', 'One colour, the same meaning'),
                 ('Chip', 'Only while something waits or runs: Approve, 4/7. Never for unread', 'None'),
                 ('Buttons', 'Text only, drawn by the system. We choose words, order, and which ask for unlock: Allow, Mark read', 'Same'),
                 ('Only unread left', 'No longer a Live Update: no chip, no foreground service. Same card and buttons, until you read it or swipe it away', 'The same')], [120, None, None]) + '</div></div>')
    S = lambda *a, **k: small(island(*a, **k))
    story = lambda t, s, *x: f'<div style="display: flex; flex-direction: column; gap: 12px"><div style="display: flex; gap: 10px; align-items: baseline"><span style="font-size: 14px; font-weight: 700">{t}</span><span style="font-size: 13px; color: {SEC}">{s}</span></div><div style="display: flex; align-items: center; gap: 6px">{"".join(x)}</div></div>'
    gone = lambda s: f'<div style="width: 150px; height: 88px; border-radius: 20px; border: 1.5px dashed #44474F; display: flex; align-items: center; justify-content: center; text-align: center; font-size: 12px; line-height: 1.4; color: {SEC}; box-sizing: border-box; padding: 0 12px">{s}</div>'
    cs = lambda *a: f'<div style="height: 88px; display: flex; align-items: center">{small(compact(*a, guide=False), .8, 230, 37)}</div>'
    maps = '<div style="display: flex; flex-direction: column; gap: 34px">' + ''.join((
        story('Flip', 'Goes round. Changes nothing but the card', S('needs', 1, 3), arrow('›'), S('running', 2, 3), arrow('›'), S('unread', 3, 3), arrow('› back to the first'), S('needs', 1, 3)),
        story('Mark read, more left', 'The one after it takes over; the count follows', S('unread', 3, 3), arrow('Mark read'), S('read', 3, 3, trail_=''), arrow('0.8 s'), S('needs', 1, 2), arrow('›'), S('running', 2, 2)),
        story('The last one', 'Two become one: the pill leaves, the time returns', S('unread', 2, 2), arrow('Mark read'), S('running'), arrow('It finishes'), S('unread'), arrow('Mark read'), S('read'), arrow('3 s', 60), gone('Gone')),
        story('Not live, then ›', 'Outside 6, inside 1/6. Grey until there is an answer', cs('stale', '6'), arrow('Touch and hold'), S('stale-ask', 1, 6), arrow('›'), S('sync', 2, 6), arrow('It answers'), S('running', 2, 6), arrow('10 s after your last tap'), cs('needs')),
        story('Only unread, when you leave', 'Starts as the app goes to the background', cs('unread', '2'), arrow('Touch and hold'), S('unread', 1, 2), arrow('30 min, or you open the app'), gone('Ends. The unread list keeps them')))) + '</div>'
    zn = (f'<div style="display: flex; gap: 40px"><div style="position: relative; width: 371px; flex: none">{island("needs", 1, 3)}{zone(290, 4, 68, 40, BLU, 1)}{zone(196, 84, 66, 38, SEC, 3)}{zone(266, 84, 90, 38, "#F4F5F6", 4)}{zone(10, 46, 180, 78, "#6B7FA8", 5)}</div>'
          f'<div style="position: relative; width: 371px; flex: none">{island("unread", 3, 3)}{zone(290, 4, 68, 40, BLU, 1)}{zone(237, 84, 119, 38, EMR, 2)}{zone(10, 46, 220, 78, "#6B7FA8", 5)}</div><div style="flex: 1">'
          + table(['', 'What it does', 'Opens the app'], [
              ('1 · 2/3 ›', 'Next card at once, from the queue saved on the phone; then asks the hosts for news', 'No'),
              ('2 · Mark read', 'That conversation only, always to read, never a toggle. Its notification goes too', 'No'),
              ('3 · Deny', 'Then the front of the queue', 'No'), ('4 · Allow', 'iOS: runs here, shows Allowed for 4 s. Android: unlock, then opens it, as today', 'Android only'),
              ('5 · Anywhere else', 'That conversation. Opening it marks it read', 'Yes'),
              ('Compact, chip', 'The front of the queue, the one it shows', 'Yes')], [130, None, 110]) + '</div></div>')
    edge = table(['When', 'Then'], [
        ('A second tap lands on a new card', 'Allow, Deny, Stop and Mark read count from 0.7 s after their card appeared. The tap also names its conversation and step; if that ask is gone, nothing happens'),
        ('Something new needs you', 'It goes to the front and takes the card, once, with the alert. Everything else joins without moving the card you are on'),
        ('You flipped, then closed it', 'Compact and chip keep showing the front of the queue. A waiting ask is never hidden behind an unread one. 10 s after your last tap the card goes back to the front too'),
        ('Offline when you mark read', 'Read here at once and out of the queue. The change waits and is sent on the next connection. Today a failed send brings the unread mark back'),
        ('The host says no', 'The conversation is unread again next time you open the app. No error on the Island'),
        ('Read somewhere else', 'It leaves the queue with the next sync. If it was on the card, the next one comes'),
        ('iOS pauses the app, or the computer is lost', 'Running and Needs you become Not live: grey, the last thing known and since when, no button, no clock, no bar. Failed and Unread stay as they are: they can’t get old. In a mixed queue both stand side by side, see below'),
        ('Swiped away, or 30 min over on iOS', 'The same conversations don’t bring it back; something new does. Runs that finished more than 24 h ago never start it'),
        ('Lock Screen', 'iOS asks for unlock before any button. No commands, no reply text, on either phone'),
        ('Two hosts, same name', 'The queue goes by conversation. The second line changes with the card: today it stays on the first host')], [300, None])
    place = table(['Not live', 'Several: 4 that run or wait, 2 unread', 'Only one', 'Only Failed or Unread: never Not live'], [
        ('Compact', 'Grey mark, grey 6: all cards, as in 3/6', 'Grey mark, no number', 'The mark in its colours, a coral dot or a green number'),
        ('Minimal', 'Grey mark', 'Grey mark', 'The mark with its dot'),
        ('Expanded', 'The card you are on: grey and its last line, or an unread one in its colours. 3/6 › stays', 'Grey, its last line. No pill, no clock', 'As always'),
        ('Lock Screen', 'Head: Not live · 2 unread. Rows that run or wait: grey mark, and how long ago in the place of the clock or Review. Unread rows: Mark read', 'Grey mark, its last line. No bar', 'As always'),
        ('Watch, Smart Stack', 'Not live beside the grey mark; the line under the name as in the card', 'The same', 'As always'),
        ('Android chip', 'None', 'None', 'None, as always'),
        ('Android card', 'A normal notification, grey icon: you can swipe it away. Next stays, the others go', 'The same without buttons. A tap opens it', 'As always')], [170, None, 380, 380])
    copy_ = table(['', 'English', '简体中文', 'Width, English / Chinese', 'Room'], [(a, b, c, WIDE[k], r) for a, b, c, k, r in (
        ('Status, needs you', 'Needs approval · 2:41', '需要确认 · 2:41', 'needs', '174 next to Deny and Allow'), ('Status, unread', 'New reply · 5m', '新回复 · 5 分钟前', 'unread', '213 next to Mark read'),
        ('Not live, running', 'Not live · 4 of 7, 9m ago', '未实时同步 · 9 分钟前 4/7', 'n1', '331'), ('Not live, no steps known', 'Not live · 9m ago', '未实时同步 · 9 分钟前', 'n2', '331'), ('Not live, needs you', 'Not live · Needs approval, 9m ago', '未实时同步 · 9 分钟前需要确认', 'n3', '331'), ('After ›', 'Syncing', '正在同步', 'n4', '311 next to the ring'),
        ('Button', 'Mark read', '标为已读', 'btn', 'The button is 110 / 98 wide'), ('After it', 'Read', '已读', 'read', '310'),
        ('Lock Screen head', '1 needs you · 1 running · 1 unread', '1 项等你处理 · 1 项运行中 · 1 项未读', 'head', '320'), ('Lock Screen head, not live', 'Not live · 2 unread', '未实时同步 · 2 项未读', 'n5', '320 with PocketIon'), ('Lock Screen row, not live', '9m', '9 分钟前', 'n6', '64'), ('Android text, not live', 'Not live · Needs approval', '未实时同步 · 需要确认', 'n7', '340'), ('Android, first button', 'Next (1/3)', '下一个 (1/3)', 'next', '340 for all three; they take 218 / 218'), ('Android chip', 'Approve · 4/7', '待确认 · 4/7', 'chip', 'About 60; the chip is 96 at most with its icon'))], [170, 280, 240, 260, None])
    note = lambda s: f'<span style="font-size: 13px; line-height: 1.55; color: {BODY}">{s}</span>'
    return (f'<div style="position: absolute; inset: 0; padding: 52px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 25px"><div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 32px; font-weight: 700; letter-spacing: -0.02em">Live queue</h1>'
            f'<span style="font-size: 15px; color: {SEC}">Every conversation that matters, one card at a time, without opening the app. Dynamic Island, Lock Screen, Android Live Update.</span></div>{queue}'
            f'{h2("1", "Compact and Minimal", "393 pt iPhone: 52.33 × 36.67 on each side of the camera. Buttons don’t work here; a tap opens the app, touch and hold opens the card.")}{comp}{comp2}{mini}'
            f'{h2("2", "Switcher: two ways", "Same card, same row. No extra line for pages, and nothing at all with one conversation.")}{opts}'
            f'{h2("3", "Expanded", "371 wide. Dashed: 81 pt, the most .bottom may use. Every card is 77 high, so nothing moves under your finger as you flip.")}{exp1}{exp2}{exp3}{exz}{exn}{exo}'
            f'{h2("4", "Lock Screen", "At most 160 high. One white button; the rest is quiet.")}{lock}{lock2}'
            f'{h2("5", "Android", "System templates only. A Live Update is always open in the shade; closed, it is the chip.")}{andm}{andn}{order}'
            f'{h2("6", "How it moves on")}{maps}'
            f'{h2("7", "Where you tap")}{zn}'
            f'{h2("8", "Edges")}{edge}{place}'
            f'{h2("9", "Words")}{copy_}</div>')


if __name__ == '__main__':
    W, H, AW, AH = 393, 852, 412, 915
    page('v2-ios-live-needs', 'PocketIon v4 · Live queue, needs you', ios_home(island('needs', 1, 3)), W, H, 'dark')
    page('v2-ios-live-unread', 'PocketIon v4 · Live queue, unread', ios_home(island('unread', 3, 3)), W, H, 'dark')
    page('v2-ios-live-lock', 'PocketIon v4 · Live queue, Lock Screen', ios_lock(lock_many()), W, H, 'dark')
    page('v2-ios-live-lock-unread', 'PocketIon v4 · Lock Screen, one unread', ios_lock(lock_one()), W, H, 'dark')
    page('v2-ios-live-motion', 'PocketIon v4 · Live queue, in motion (17 s loop)', motion(), W, H, 'dark')
    kw = dict(family='Roboto, Inter, system-ui, sans-serif', font_size=16)
    page('v2-and-live-needs', 'PocketIon v4 · Android live queue, needs you', and_shade(chip('needs', 'Approve'), note_('needs', 1, 3, w=388)), AW, AH, 'dark', **kw)
    page('v2-and-live-unread', 'PocketIon v4 · Android live queue, unread', and_shade('', note_('unread', 1, 2, w=388)), AW, AH, 'dark', **kw)
    page('v2-and-live-lock', 'PocketIon v4 · Android live queue, locked', and_lock(note_('needs', 1, 3, public=True, w=388)), AW, AH, 'dark', **kw)
    page('v2-ds-live-queue', 'PocketIon v4 · Live queue', spec(), 1720, 7772, 'dark')
    print('live queue ok')
