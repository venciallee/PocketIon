"""Reading a conversation: one line of work, then the answer, set in each phone's own type.

A finished turn is your message, one quiet line for everything the agent did on the way, and its last message. The notes
it wrote while working ("Tests pass, pushing the branch.") are part of the work: they show while it runs and open with the
line afterwards. The pieces come from v2_chat_kit; every other type of content is on v2-ds-chat-render.

Boards: v2-ds-chat-type (spec), v2-ios-chat-type-{running,done,open,report,report-2} + -light, v2-ios-chat-type-motion,
v2-and-chat-type-{running,done,open,report}. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_steps_rail as SR
    import v2_longtext as LT
    import v2_watch_kit as K
from v2_chat_kit import Chat, flow, gap, SHOW, ITEM, PARA, WORK, TURN

W, H, AW, AH = 390, 844, 412, 915
D = T['dark']
CUT = LT.CUT
IOS_F, AND_F = 'Inter, system-ui, -apple-system, sans-serif', A.ROBOTO
SUM = 'Worked for 3m 25s · 1 edit, 9 commands'


# ---------------------------------------------------------------- a short turn
def text(k, lang):
    c, z, a = k.c, k.zc, k.a
    if lang == 'zh':
        return dict(ask='修好限流器的竞态，再开个 PR',
                    notes=[f'先看{z("bucket.go")}的加锁顺序。', f'找到了：两个请求同时调用{z("refill()", 1)}。先改顺序，再跑{z("go test -race", 1)}。', '测试通过，正在推送分支。', f'分支{z("feat/rate-limiter")}推上去了，开 PR。'],
                    reply=flow(k.p(f'竞态修好了，改动在 PR {a("#42")}。CI 还在跑。'), k.p(f'原因是两个请求同时调用{z("refill()", 1)}，同一秒的令牌加了两次。现在先加锁，再补充。'),
                               k.ul(f'{a("bucket.go")}：读时间之前先加锁', f'{a("bucket_test.go")}：200 个并发请求'), k.p(f'CI 过了就合入{z("main", 1)}，可以吗？')))
    return dict(ask='Fix the race, then open a PR',
                notes=[f'Looking at the lock order in {c("bucket.go")}.', f'Found it: two requests call {c("refill()")} at once. Fixing the order, then {c("go test -race")}.', 'Tests pass. Pushing the branch.', f'{c("feat/rate-limiter")} is up. Opening the PR.'],
                reply=flow(k.p(f'Fixed in PR {a("#42")}. CI is still running.'), k.p(f'Two requests called {c("refill()")} at once, so one second’s tokens were added twice. The lock now comes first.'),
                           k.ul(f'{a("bucket.go")} locks before it reads the clock', f'{a("bucket_test.go")} sends 200 at once'), k.p(f'When CI passes, merge it into {c("main")}?')))


PREV = {'zh': ('限流上限是哪天改的？', '上周二。之前是每秒 200 个请求，现在是 1,000。'), 'en': ('When did the limit change?', 'Last Tuesday. It was 200 requests a second; it is 1,000 now.')}
prev = lambda k, lang: k.bubble(PREV[lang][0]) + gap(20) + k.p(PREV[lang][1]) + gap(TURN)


def done_items(k, lang):
    x = text(k, lang)
    return k.bubble(x['ask']) + k.work(SUM) + x['reply'] + gap(PARA) + k.changes(2, 61, 4, lang == 'zh') + k.actions() + k.bg()


def running_items(k, lang):
    x = text(k, lang)
    n = x['notes']
    return (k.bubble(x['ask']) + gap(20) + k.p(n[0]) + k.work('Worked for 18s · 1 command') + k.p(n[1]) + k.work('Worked for 52s · 1 edit, 2 commands') + k.p(n[2]) + k.live('Pushing the branch', '2:14'))


def steps(k, n):
    """The open line: each note where it was said, and one row for each stretch of work between two notes."""
    return [('note', n[0]), ('done', k.step('Read', 'bucket.go')), ('note', n[1]), ('done', k.step('Edited 1 file, ran 2 commands')), ('note', n[2]),
            ('fail', k.step('Ran 4 commands', fail='2 failed')), ('note', n[3]), ('done', k.step('Ran 2 commands'))]


def open_items(k, lang):
    x = text(k, lang)
    pl = [('找到竞态', 1), ('修好并补测试', 1), ('开 PR', 1), ('等 CI 结果', 0)] if lang == 'zh' else [('Find the race', 1), ('Fix it, with a test', 1), ('Open the PR', 1), ('Wait for CI', 0)]
    return k.bubble(x['ask']) + k.work(SUM, True) + k.plan(*pl) + k.rail(steps(k, x['notes'])) + gap(PARA) + x['reply']


# ---------------------------------------------------------------- a report: headings, lists, names, a table that doesn't fit
HASH = 'b41f0c27ad93e5118c60f2d47be9a30c5d71e846'


def report(k, lang, part=1, show='folded'):
    """One finished turn. show: 'folded' (how it stays), 'open' (the line tapped), 'live' (the answer has just arrived,
    nothing folded yet: the same rows, in the same order, as today's screen). part 2 is the rest of the answer."""
    c, z, a, b = k.c, k.zc, k.a, k.b
    whole = f'<span style="word-break: break-all">{c(HASH)}</span>'
    if lang == 'zh':
        ask = '上线前把限流器再查一遍'
        note = f'{c("ratelimit")}<span style="margin-right: 3px"></span>编译通过，等待{z("go test -race", 1)}。'
        A1 = [k.p('限流器可以上线。检查都过了，还剩一处风险要在预发环境看。'), k.h('1. 改动'),
              k.ul(f'{b("分支")}：{c("feat/rate-limiter")}，已经合到最新的{z("main")}', f'{b("提交")}：{whole}，6 个文件，+248 −31', f'{b("范围")}：只动 {a("ratelimit")}，对外接口不变'),
              k.h('2. 上一轮的三个问题'),
              k.ol(f'{b("令牌会加两次")}：{a("bucket.go")} 先加锁，再调用{z("refill()", 1)}。', f'{b("重启后清零")}：{c("isSuspended")} 为真时，{a("store.go")} 不再写回旧值。', f'{b("429 没有等待时间")}：{a("limiter.go")} 每次都带{z("Retry-After", 1)}。')]
        head_ = ('检查项', '结果', '说明')
        rows = [(c('go test -race ./...'), '通过', '214 个用例，新增 6 个'), (c('scripts/verify.py --stage unit'), '通过', '格式、静态检查和单元测试'), ('压测，每秒 2,000 个请求', '通过', 'p99 是 3.1 ms，上限 5 ms'), ('依赖扫描', '跳过', '这次没有改依赖')]
        A2 = [k.h('3. 验证'), k.listed(head_, rows, side=True), k.h('4. 还要看的'), k.p(f'Redis 断开时限流器会放行。先按这个值上线，出现 {c("limiter_open")} 告警就回滚：')]
    else:
        ask = 'Check the limiter before we ship'
        note = f'{c("ratelimit")} builds. Waiting for {c("go test -race")}.'
        A1 = [k.p('The limiter is ready to ship. Every check passed; one risk is left to watch on staging.'), k.h('1. The change'),
              k.ul(f'{b("Branch")}: {c("feat/rate-limiter")}, on the latest {c("main")}', f'{b("Commit")}: {whole}, 6 files, +248 −31', f'{b("Scope")}: only {a("ratelimit")}, same interface'),
              k.h('2. The three open points'),
              k.ol(f'{b("Tokens added twice")}: {a("bucket.go")} locks before {c("refill()")}.', f'{b("Reset on restart")}: {a("store.go")} no longer writes old values while {c("isSuspended")}.', f'{b("429 without a wait")}: {a("limiter.go")} always sends {c("Retry-After")}.')]
        head_ = ('Check', 'Result', 'Details')
        rows = [(c('go test -race ./...'), 'Passed', '214 tests, 6 new'), (c('scripts/verify.py --stage unit'), 'Passed', 'Format, static checks, unit tests'), ('Load test, 2,000 requests a second', 'Passed', 'p99 is 3.1 ms, limit 5 ms'), ('Dependency scan', 'Skipped', 'No dependency changed')]
        A2 = [k.h('3. Checks'), k.listed(head_, rows, side=True), k.h('4. Still to watch'), k.p(f'The limiter lets requests through when Redis is down. Ship with these values and roll back on a {c("limiter_open")} alert:')]
    A2.append(k.code('yaml', f'default:\n  rate: 1000   {k.cm("# per second")}\n  burst: 200\n  on_error: {k.st("allow")}'))
    if part == 2:
        return flow(*A2, k.changes(1, 18, 4, lang == 'zh')) + k.actions()
    top = {'folded': lambda: k.work(TOTAL),
           'live': lambda: k.work('Worked for 52s · 3 commands') + k.p(note) + k.work('Worked for 5m 48s · 1 edit, 11 commands'),
           'open': lambda: k.work(TOTAL, True) + k.rail([('fail', k.step('Ran 3 commands', fail='1 failed')), ('note', note), ('fail', k.step('Edited 1 file, ran 11 commands', fail='2 failed'))]) + gap(PARA)}[show]()
    return k.bubble(ask) + top + flow(*A1, *A2)


TOTAL = 'Worked for 6m 40s · 1 edit, 14 commands'


# ---------------------------------------------------------------- screens
MIC = LT.MIC
FADE = '-webkit-mask-image: linear-gradient(#000 calc(100% - 36px), transparent); mask-image: linear-gradient(#000 calc(100% - 36px), transparent)'
zhw = lambda lang, x: f'<div lang="zh-Hans" style="display: contents">{x}</div>' if lang == 'zh' else x


def ios_screen(th, inner, running=False, top=None, title='Fix limiter race', fade=False):
    comp = I.composer_running(th) if running else I.composer_running(th, 'Reply…').replace(LT.STOP(th), MIC(th))
    pos = f'top: {top}px' if top else 'top: 100px; justify-content: flex-end'
    return bars(mist(th, 150) + I.nav_chat(th, title)
            + f'<div style="position: absolute; left: 16px; right: 16px; {pos}; bottom: {84 if fade else 104}px; display: flex; flex-direction: column; overflow: hidden; {FADE if fade else ""}">{inner}</div>' + comp)


def and_screen(inner, running=False, top=None, title='Fix limiter race', fade=False):
    bar = LT.and_top().replace('Add rate limiter', title)
    pos = f'top: {top}px' if top else 'top: 112px; justify-content: flex-end'
    return bar + f'<div style="position: absolute; left: 16px; right: 16px; {pos}; bottom: {84 if fade else 100}px; display: flex; flex-direction: column; overflow: hidden; {FADE if fade else ""}">{inner}</div>' + bars(A.input_bar('Queue for after this turn…' if running else 'Reply…', running=running))


ios = lambda th: Chat(th, 'ios')
AK = Chat('dark', 'and')
ios_done = lambda th, lang='en': ios_screen(th, zhw(lang, prev(ios(th), lang) + done_items(ios(th), lang)))
ios_run = lambda th, lang='en': ios_screen(th, zhw(lang, prev(ios(th), lang) + running_items(ios(th), lang)), True)
ios_open = lambda th, lang='en': ios_screen(th, zhw(lang, open_items(ios(th), lang)), top=116, fade=True)
ios_rep = lambda th, lang='en', part=1, show='folded': ios_screen(th, zhw(lang, report(ios(th), lang, part, show)), top=112 if part == 1 else None, title='Limiter check', fade=part == 1)
and_done = lambda: and_screen(prev(AK, 'en') + done_items(AK, 'en'))
and_run = lambda: and_screen(prev(AK, 'en') + running_items(AK, 'en'), True)
and_open = lambda: and_screen(open_items(AK, 'en'), top=116, fade=True)
and_rep = lambda part=1, show='folded': and_screen(report(AK, 'en', part, show), top=116 if part == 1 else None, title='Limiter check', fade=part == 1)


# ---------------------------------------------------------------- before: today's numbers, the same report
def ob(x):
    t = T['light']
    return f'<code style="{MONO}; font-size: 13.3px; line-height: 1; font-weight: 500; color: #1B44A6; background: {t["well"]}; border: 0.5px solid rgba(12,13,16,.14); border-radius: 5.5px; padding: 1.5px 3.2px; margin: 0 1.2px 0 -3.2px">{x}</code>'


def oldp(x):
    return f'<p style="margin: 0; font-size: 15px; line-height: 22.4px; color: {T["light"]["body"]}">{x}</p>'


def old(part=1):
    th = 'light'
    t, blue = T[th], tone(th, 'blue', True)
    coral = tone(th, 'coral', True)
    c, a = ob, lambda x: f'<span style="color: {blue}">{x}</span>'
    b = lambda x: f'<b style="font-weight: 600">{x}</b>'
    h = lambda x: f'<h3 style="margin: 13px 0 6px; font-size: 17px; line-height: 23px; font-weight: 700; color: {t["ink"]}">{x}</h3>'
    w = lambda x, f_='', pl='': (f'<span style="display: flex; align-items: center; gap: 5px; height: 34px; margin: 8px 0 10px; font-size: 15px; font-weight: 500; letter-spacing: -0.015em; color: {t["sec"]}; white-space: nowrap"><span style="{CUT}">{x}<span style="color: {coral}">{f_}</span><span style="font-weight: 400; color: {t["muted"]}">{pl}</span></span>{ic("chev_r", 11, t["muted"], 2.4)}</span>')
    li = lambda m, x: f'<div style="display: flex; gap: 8px; margin-bottom: 5.5px"><span style="width: 20px; flex: none; text-align: right; font-size: 14.5px; line-height: 22.4px; font-weight: 600; color: {blue}">{m}</span>{oldp(x)}</div>'
    dot_ = f'<span style="display: inline-block; width: 5.5px; height: 5.5px; border-radius: 50%; background: {blue}; margin: 0 6px 3px 0"></span>'
    if part == 1:
        return (f'<div style="align-self: flex-end; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px">{oldp("上线前把限流器再查一遍")}</div>'
                + w('Worked for 52s · 3 commands', ' · 1 failed') + oldp(f'{c("ratelimit")}编译通过，等待{c("go test -race")}&#8202;。') + w('Worked for 5m 48s · 1 edit, 11 commands', ' · 2 fai…')
                + oldp('限流器可以上线。检查都过了，还剩一处风险要在预发环境看。') + f'<div style="height: 1px; background: {t["hair"]}; margin: 14px 0 0"></div>' + h('1. 改动')
                + li(dot_, f'{b("分支")}：{c("feat/rate-limiter")}，已经合到最新的{c("main")}') + li(dot_, f'{b("提交")}：{c(HASH[:36])}<br>{c(HASH[36:])}，6 个文件，+248 −31') + li(dot_, f'{b("范围")}：只动 {a("ratelimit")}，对外接口不变')
                + f'<div style="height: 1px; background: {t["hair"]}; margin: 10px 0 0"></div>' + h('2. 上一轮的三个问题')
                + li('1.', f'{b("令牌会加两次")}：{a("bucket.go")} 先加锁，再调用{c("refill()")}&#8202;。') + li('2.', f'{b("重启后清零")}：{c("isSuspended")}为真时，{a("store.go")} 不再写回旧值。') + li('3.', f'{b("429 没有等待时间")}：{a("limiter.go")} 每次都带{c("Retry-After")}&#8202;。'))
    sm = lambda x: f'<span style="font-size: 13px; line-height: 19px; color: {t["ink"]}">{x}</span>'
    cs = lambda x: ob(x).replace('13.3px', '11.5px')
    rows = [(cs('go test -race ./...'), '通过', '214 个用'), (cs('scripts/verify.py --stage unit'), '通过', '格式、静'), ('压测，每秒 2,000 个请求', '通过', 'p99 是 3.'), ('依赖扫描', '跳过', '这次没有')]
    tab = (f'<div style="border-radius: 16px; border: 1px solid {t["hair"]}; background: {t["card"]}; overflow: hidden; flex: none"><div style="display: flex; padding: 8px 0 8px 12px; border-bottom: 1px solid {t["hair"]}; font-size: 13px; font-weight: 600; color: {t["sec"]}"><span style="width: 246px">检查项</span><span style="width: 56px">结果</span><span>说明</span></div>'
           + ''.join(f'<div style="display: flex; padding: 8px 0 8px 12px; {"border-top: 1px solid " + t["hair"] if i else ""}; white-space: nowrap"><span style="width: 246px; flex: none">{sm(x)}</span><span style="width: 56px; flex: none; font-weight: 600">{sm("<b>" + y + "</b>")}</span>{sm(v)}</div>' for i, (x, y, v) in enumerate(rows)) + '</div>')
    code = (f'<div style="border-radius: 16px; border: 1px solid {t["hair"]}; background: {t["code"]}; overflow: hidden; margin-top: 10px; flex: none"><div style="display: flex; align-items: center; height: 36px; padding: 0 12px; border-bottom: 1px solid {t["hair"]}; font-size: 12.5px; font-weight: 500; color: {t["sec"]}"><span style="flex: 1; {MONO}">yaml</span><span style="margin-right: 12px">Wrap</span>Copy</div>'
            f'<pre style="margin: 0; padding: 12px; {MONO}; font-size: 12.5px; line-height: 17.5px; color: {t["ink"]}">default:\n  rate: <span style="color: #C27A0E">1000</span>   <span style="color: {t["muted"]}"># per second</span>\n  burst: <span style="color: #C27A0E">200</span>\n  on_error: allow</pre></div>')
    return h('3. 验证') + tab + h('4. 还要看的') + oldp(f'Redis 断开时限流器会放行。先按这个值上线，出现{c("limiter_open")}告警就回滚：') + code + Chat('light').actions()


# ---------------------------------------------------------------- motion (iPhone): the turn ends, the work folds, a tap opens it
def motion(th='light', lang='en'):
    """When the turn ends the answer is the fixed point; when you tap the line, the line is."""
    L = K.Loop('ct', 11)
    N, t, k = L.N, T[th], Chat(th)
    x = text(k, lang)
    n = x['notes']
    END, FOLD, TAP, SHUT, BACK = 2.6, 3.1, 5.2, 8.0, 10.6
    RH = 7 * k.z['lh'] + 3 * PARA + ITEM                   # the answer's own height: seven lines
    IN = 4 * 34 + 3 * 32 + 54 + PARA                       # what the tap opens, and how far the answer moves down
    k_reply, k_act = L.show((1.0, BACK), up=.3), L.show((END, BACK))
    k_live = L.show((0, .95), (BACK + .15, N), up=.15)
    work_run = (k.p(n[1]) + k.work('Worked for 52s · 1 edit, 2 commands') + k.p(n[2]) + k.work('Worked for 1m 34s · 4 commands') + k.p(n[3])
                + f'<div class="{L.show((1.0, N), up=.2)}">' + k.work('Worked for 41s · 2 commands') + '</div>')
    k_run = L.show((0, FOLD), (BACK + .1, N), up=.2, down=.2)
    k_line = L.show((FOLD + .1, BACK), up=.2)
    k_above = L.an('transform: translateY($px)', [(0, -400), (FOLD, -400), (FOLD + .4, 0), (BACK, 0), (BACK + .1, -400), (N, -400)])
    k_down = L.an('transform: translateY($px)', [(0, 0), (TAP, 0), (TAP + .4, IN), (SHUT, IN), (SHUT + .4, 0), (N, 0)])
    k_rail = L.show((TAP + .1, SHUT), up=.25, down=.12)
    k_cr = L.an('transform: rotate($deg)', [(0, 0), (TAP, 0), (TAP + .25, 90), (SHUT, 90), (SHUT + .25, 0), (N, 0)], 'display: flex;')
    B0 = 104 + 8 + 32                                      # composer, actions
    line = f'<span style="display: flex; align-items: center; gap: 5px; height: 20px; font-size: {k.z["ws"]}px; color: {t["muted"]}; white-space: nowrap">{SUM}<span class="{k_cr}">{ic("chev_r", 11, t["muted"], 2.4)}</span></span>'
    yb = B0 + RH                                           # bottom edge of what sits above the answer
    body = (mist(th, 150) + I.nav_chat(th, 'Fix limiter race')
            + f'<div style="position: absolute; left: 0; right: 0; top: 0; bottom: 104px; overflow: hidden">'
            + f'<div class="{k_run}" style="position: absolute; left: 16px; right: 16px; bottom: {yb - 104}px; display: flex; flex-direction: column">{work_run}</div>'
            + f'<div class="{k_line}" style="position: absolute; left: 16px; right: 16px; bottom: {yb - 104}px"><div class="{k_above}" style="display: flex; flex-direction: column">{prev(k, lang)}{k.bubble(x["ask"])}<div style="height: {WORK[0]}px"></div>{line}<div style="height: {WORK[2]}px"></div></div></div>'
            + f'<div class="{k_rail}" style="position: absolute; left: 16px; right: 16px; top: {844 - yb}px; display: flex; flex-direction: column">{k.rail(steps(k, n))}</div>'
            + f'<div class="{k_down}" style="position: absolute; inset: 0"><div class="{k_reply}" style="position: absolute; left: 16px; right: 16px; bottom: {B0 - 104}px; height: {RH}px; display: flex; flex-direction: column">{x["reply"]}</div>'
            + f'<div class="{k_act}" style="position: absolute; left: 16px; right: 16px; bottom: 0">{k.actions("now")}</div></div>'
            + '</div>'
            + f'<div class="{L.show((0, END), (BACK + .1, N))}">{I.composer_running(th)}</div><div class="{L.show((END, BACK))}">{I.composer_running(th, "Reply…").replace(LT.STOP(th), MIC(th))}</div>'
            + f'<div class="{k_live}" style="position: absolute; left: 16px; bottom: {yb}px">{k.live("Opening the PR", "3:24")}</div>'
            + (L.tap(150, 844 - yb - 22, TAP) + L.tap(150, 844 - yb - 22, SHUT)).replace('background: #FFFFFF', 'background: #7A8090'))
    return body + L.style()


# ---------------------------------------------------------------- spec
head, row = LT.head, LT.row


def mini(title, see, body, th='light', S=0.92, w0=W, h0=H, plat='ios', bad=False):
    m = LT.mini(title, see, body, th, S, w0, h0, plat).replace('min-height: 60px', 'min-height: 44px')
    return m.replace('<span style="font-size: 13px; font-weight: 700">', f'<span style="font-size: 13px; font-weight: 700; color: {tone("dark", "coral", True)}">', 1) if bad else m


def crop(inner, th='light', h=None, w=344, pad=18, right=0, plat='ios'):
    """A piece of the conversation at 1:1."""
    t = T[th]
    return (f'<div style="width: {w}px; {f"height: {h}px;" if h else ""} box-sizing: border-box; border-radius: 20px; border: 1px solid {D["hair2"]}; background: {t["canvas"]}; color: {t["ink"]}; overflow: hidden; padding: {pad}px {pad + right}px {pad}px {pad}px; font-family: {IOS_F if plat == "ios" else AND_F}; position: relative">'
            f'<div style="display: flex; flex-direction: column">{inner}</div></div>')


def pair(title, see, a, b, h=92):
    cap = lambda s, bad=False: f'<span style="font-size: 11.5px; color: {tone("dark", "coral", True) if bad else D["sec"]}">{s}</span>'
    return (f'<div style="width: 382px; flex: none; display: flex; flex-direction: column; gap: 8px"><div style="display: flex; flex-direction: column; gap: 3px; min-height: 42px"><span style="font-size: 13px; font-weight: 700">{title}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'{cap("Today", True)}{crop(zhw("zh", a), h=h, w=382)}{cap("New")}{crop(zhw("zh", b), h=h, w=382)}</div>')


def table(cols, rows, widths):
    th_ = lambda s, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
    td_ = lambda s, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + D["body"]}">{s}</td>'
    return ('<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(cols, widths)) + '</tr>'
            + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(r)) + '</tr>' for r in rows) + '</table>')


def sizes():
    return table(['Type', 'Today, iPhone', 'iPhone', 'Android'], [
        ('Reply, your message', '15 / 22.4', 'Body 17, lines 26 · bubble 24', 'Body large 16 / 24'),
        ('Headings', '20, 18, 17, all bold', 'Title 2 · Title 3 · Headline', 'Headline small · title large · title medium'),
        ('Work line, steps, table cells', '15 medium · cells 13', 'Subhead 15 / 20, regular', 'Body medium 14 / 20'),
        ('Table heads, captions, footnotes', '13, 12', 'Footnote 13 / 18', 'Body small 12 / 16'),
        ('Code in a sentence', '13.3 medium, blue, framed', '0.86 of the text, ink on a grey chip', '0.86 of the text, ink on a grey chip'),
        ('Code block', '12.5', '13 / 20', '14 / 20')], ['26%', '22%', '26%', '26%'])


def spaces():
    return table(['Space', 'Today', 'New'], [
        ('Paragraphs, and around anything else', '10', '16'), ('List items', '5.5', '8'), ('Heading, above / below', '16 or 13 / 6', '28 / 8'),
        ('Work line, above / below', '16 / 19', '20 / 12'), ('Two messages in a row', '9', '16'), ('End of a turn, then you', '9', '32')], ['50%', '25%', '25%'])


def folds():
    return table(['When a turn ends', ''], [
        ('Commands, edits, reads, thinking', 'Fold into the line'),
        ('A note: one paragraph, up to 240 characters, with work after it', 'Folds into the line, in its place'),
        ('A longer message, or one with a list, code, a table or a picture', 'Stays; the work before and after it get a line each'),
        ('Approvals, questions and answers, errors, generated pictures', 'Stay'),
        ('The last message', 'Stays: it is the answer')], ['58%', '42%'])


def spec():
    th = 'light'
    t, k = T[th], Chat(th)
    PW, PH = 402, 874                                      # the size of the screenshots this started from
    ph = lambda title, see, body, bad=False: mini(title, see, body, S=0.892, w0=PW, h0=PH, bad=bad)
    same = lambda show: ios_screen(th, zhw('zh', report(k, 'zh', 1, show)), top=112, title='Limiter check', fade=True)
    r1 = row(ph('Today', 'Blue everywhere, a frame around every name.', ios_screen(th, zhw('zh', old()), top=112, title='Limiter check', fade=True), True),
             ph('New, the same words', 'As the answer arrives. Every line of today’s screen is here.', same('live')),
             ph('New, a moment later', 'The turn is over: the work and its note fold into one line.', same('folded')),
             ph('New, tap the line', 'The note is where it was said, with the work around it.', same('open')), gap=48)
    f = lambda a, b, x: LT.mini(a, b, x, 'dark', .87, AW, AH, 'and').replace('min-height: 60px', 'min-height: 44px')
    r1b = row(mini('Today', 'The table’s third column is cut off. Two frames in a row.', ios_screen(th, zhw('zh', old(2)), top=112, title='Limiter check'), bad=True),
              mini('New, the same words', 'The table reads as a list. Code is one plain surface.', ios_rep(th, 'zh', 2)),
              f('Android', 'Material type and shapes. Links are underlined.', and_rep()), f('Android · further down', 'A Material list where the table doesn’t fit.', and_rep(2)), gap=48)
    r2 = row(mini('1 · While it runs', 'Notes and work in order. The live line is last.', ios_run(th, 'zh')), mini('2 · Done', 'One line for all of it, then the answer.', ios_done(th, 'zh')),
             mini('3 · Tap the line', 'The plan, the notes, and a row for the work between them.', ios_open(th, 'zh')), mini('Dark', 'Text a step softer than white.', ios_done('dark'), 'dark'), gap=48)
    r3 = row(f('Android · while it runs', '', and_run()), f('Android · done', '', and_done()), f('Android · tap the line', '', and_open()), f('Android · the report’s line', '', and_rep(1, 'open')), gap=48)
    SHOW['on'] = True
    new = k.bubble('修掉限流器的竞态') + k.work(SUM) + text(k, 'zh')['reply'] + k.actions()
    SHOW['c'] = 'coral'
    oli = lambda n, x: (f'<div style="display: flex; gap: 8px"><span style="width: 20px; flex: none; text-align: right; line-height: 22.4px"><span style="display: inline-block; width: 5.5px; height: 5.5px; border-radius: 50%; background: {k.blue}; margin: 0 6px 3px 0"></span></span>'
                        + oldp(f'<span style="color: {k.blue}">{n}</span>：{x}') + '</div>')
    was = (f'<div style="align-self: flex-end; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px">{oldp("修掉限流器的竞态")}</div>' + gap(16, 'above the line')
           + f'<span style="display: flex; align-items: center; gap: 5px; height: 18px; font-size: 15px; font-weight: 500; letter-spacing: -0.02em; white-space: nowrap; color: {t["sec"]}">{SUM}<span style="color: {tone(th, "coral", True)}; margin-left: -1px">· 2 failed</span>{ic("chev_r", 11, t["muted"], 2.4)}</span>' + gap(19, 'below')
           + oldp('竞态修好了，改动在 PR #42。CI 还在跑。') + gap(10, 'paragraph') + oldp(f'原因是两个请求同时调用{ob("refill()")}&#8202;，同一秒的令牌加了两次。现在先加锁，再补充。') + gap(10, 'paragraph') + oli('bucket.go', '读时间之前先加锁') + gap(5.5, 'list item') + oli('bucket_test.go', '200 个并发请求') + gap(10, 'paragraph') + oldp(f'CI 过了就合入{ob("main")}&#8202;，可以吗？'))
    SHOW.update(on=False, c='blue')
    pic = lambda n, x, bad=False: (f'<div style="display: flex; flex-direction: column; gap: 8px"><span style="font-size: 12px; color: {tone("dark", "coral", True) if bad else D["sec"]}">{n}</span>{crop(zhw("zh", x), w=528, right=130)}</div>')
    rhythm = row(f'<div style="flex: none; display: flex; flex-direction: column; gap: 20px">{pic("New", new)}{pic("Today", was + k.actions(), True)}</div>', f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 28px">{sizes()}{spaces()}{folds()}</div>', gap=40)
    c, z, a = k.c, k.zc, k.a
    cases = row(pair('At the start of a line', 'The chip starts on the margin. It hung 4 pt outside.', oldp('上线前先确认迁移的同事跑完了') + oldp(f'{ob("scripts/migrate.py")}和回滚脚本。'), k.p(f'上线前先确认迁移的同事跑完了<br>{c("scripts/migrate.py")}<span style="margin-right: 3px"></span>和回滚脚本。')),
                pair('Beside Chinese, before 。', '3 pt between chip and character, none before a full stop.', oldp(f'把{ob("main")}合进{ob("feat/rate-limiter")}<span style="margin-left: 4.4px">。</span>再测。'), k.p(f'把{z("main")}合进{z("feat/rate-limiter", 1)}。再测。')),
                pair('What you can tap', 'Blue, in the text’s own face: a file, a PR, a page.', oldp(f'{ob("refill()")}in {ob("bucket.go")}, see PR <span style="display: inline-flex; vertical-align: -1px; margin-right: 1px">{ic("branch", 12, t["sec"], 2.2)}</span><span style="color: {k.blue}">#42</span>.'), k.p(f'{c("refill()")} in {a("bucket.go")}, see PR {a("#42")}.')),
                pair('Long names', 'Shown whole, as written. A break gives each line its own chip.', oldp(f'提交：{ob(HASH[:38])}{ob(HASH[38:])}。'), k.p(f'提交：<span style="word-break: break-all">{c(HASH)}</span>。')), gap=32)
    rules = [('The answer', 'The last message of a turn is always outside the line, whole, whatever its length.'),
             ('The work line', 'Time, then the two biggest kinds of work. A step that failed and was retried is counted inside, in coral. Coral on the line itself only when the turn failed: “Failed after 22s”. The plan opens with the line.'),
             ('Nothing jumps', 'When the turn ends, the work folds and the answer stays where it is. When you tap the line, the line stays and the work opens under it. If you had a part of the work open, or had scrolled up, it folds the next time you open the conversation.'),
             ('It goes on later', 'When a background task wakes the agent, what was folded stays folded. The new work shows below; when it ends, there is again one line and the newest answer.'),
             ('Running tasks', '“1 task running ›” looks like the live line and sits last. Grey, with the ring. It opens Tasks.'),
             ('Text size', 'Every size is a system text style, so a conversation follows the phone’s text size setting.'),
             ('As written', 'Nothing the agent wrote is changed or shortened. Copy gives the same text, with no added spaces.')]
    rl = '<div>' + ''.join(f'<div style="display: flex; gap: 24px; padding: 12px 0; border-top: 1px solid {D["hair"]}; font-size: 13.5px; line-height: 1.5"><span style="width: 150px; flex: none; font-weight: 700">{a_}</span><span style="color: {D["body"]}">{b_}</span></div>' for a_, b_ in rules) + '</div>'
    sec = lambda h_, x, g=16: f'<div style="display: flex; flex-direction: column; gap: {g}px">{h_}{x}</div>'
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 48px">'
            f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Reading a conversation</h1><span style="font-size: 15px; color: {D["sec"]}">One line of work, then the answer, set in each phone’s own type. Every other kind of content: v2-ds-chat-render.</span></div>'
            f'{sec(head("A long report", "One turn, the same words before and after."), r1)}{r1b}{sec(head("A turn"), r2)}{r3}{sec(head("Type and space", "The phone’s own text styles. The work line is nearer to the text it leads to."), rhythm)}'
            f'{sec(head("Code in a sentence", "Markdown’s grey chip: a light fill, no border, no blue."), cases)}{sec(head("Rules"), rl, 10)}</div>')


if __name__ == '__main__':
    for th in ('dark', 'light'):
        sx, lg = ('', 'en') if th == 'dark' else ('-light', 'zh')
        page('v2-ios-chat-type-report' + sx, 'PocketIon v4 · Conversation · a report', ios_rep(th, lg), W, H, th)
        page('v2-ios-chat-type-report-open' + sx, 'PocketIon v4 · Conversation · a report, the line open', ios_rep(th, lg, 1, 'open'), W, H, th)
        page('v2-ios-chat-type-report-2' + sx, 'PocketIon v4 · Conversation · a report, further down', ios_rep(th, lg, 2), W, H, th)
        page('v2-ios-chat-type-running' + sx, 'PocketIon v4 · Conversation · while it runs', ios_run(th, lg), W, H, th)
        page('v2-ios-chat-type-done' + sx, 'PocketIon v4 · Conversation · done', ios_done(th, lg), W, H, th)
        page('v2-ios-chat-type-open' + sx, 'PocketIon v4 · Conversation · the work, open', ios_open(th, lg), W, H, th)
    page('v2-ios-chat-type-motion', 'PocketIon v4 · Conversation, in motion', motion('light'), W, H, 'light')
    AND = dict(family=AND_F, font_size=16)
    page('v2-and-chat-type-report', 'PocketIon v4 · Android conversation · a report', and_rep(), AW, AH, 'dark', **AND)
    page('v2-and-chat-type-report-2', 'PocketIon v4 · Android conversation · a report, further down', and_rep(2), AW, AH, 'dark', **AND)
    page('v2-and-chat-type-running', 'PocketIon v4 · Android conversation · while it runs', and_run(), AW, AH, 'dark', **AND)
    page('v2-and-chat-type-done', 'PocketIon v4 · Android conversation · done', and_done(), AW, AH, 'dark', **AND)
    page('v2-and-chat-type-open', 'PocketIon v4 · Android conversation · the work, open', and_open(), AW, AH, 'dark', **AND)
    page('v2-ds-chat-type', 'PocketIon v4 · Reading a conversation', spec(), 1720, 5540, 'dark')
    print('chat type ok')
