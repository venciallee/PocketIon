"""Everything a reply can hold, once each, on iPhone and Android.

The list follows MarkdownBlock, MarkdownInline and MarkdownEmbedKind. The pieces come from v2_chat_kit; the six
conversation screens per phone (rich-markdown, -callouts, -media, -embeds, -html, -mermaid) are built from the same pieces
in v2_screens_d and v2_screens_e. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A
from v2_chat_kit import Chat, flow, gap, PARA, ITEM

D = T['dark']
FAM = {'ios': 'Inter, system-ui, -apple-system, sans-serif', 'and': A.ROBOTO}


def go(k):
    return (f'{k.kw("func")} (l *Limiter) Allow(t string) bool {{\n    r, ok := l.limits[t]\n    {k.kw("if")} !ok {{ r = l.def }}\n    {k.kw("return")} l.store.Take(t, r.Burst)\n}}')


def diagram(k, w=326):
    """Boxes and arrows on the surface itself: grey boxes, one colour for the path that matters."""
    t = k.t
    co = tone(k.th, 'coral', True)
    n = lambda x, y, s, sub: (f'<div style="position: absolute; left: {x}px; top: {y}px; width: 136px; height: 48px; border-radius: 10px; background: {rgba(t["ink"], .07)}; display: flex; flex-direction: column; align-items: center; justify-content: center">'
                              f'<span style="font-size: 13px; font-weight: 600; color: {t["ink"]}">{s}</span><span style="font-size: 11.5px; color: {t["muted"]}">{sub}</span></div>')
    ln = lambda d, c: f'<path d="{d}" stroke="{c}"/>'
    svg = (f'<svg width="{w}" height="216" viewBox="0 0 {w} 216" style="position: absolute; left: 0; top: 0" fill="none" stroke-width="1.5" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'
           + ln('M84 64v24M80 84l4 5 4-5', t['sec']) + ln('M84 144v24M80 164l4 5 4-5', co) + ln('M154 116h32M181 112l5 4-5 4', t['sec']) + '</svg>')
    lab = lambda x, y, s, c: f'<span style="position: absolute; left: {x}px; top: {y}px; font-size: 11.5px; color: {c}">{s}</span>'
    return f'<div style="position: relative; height: 230px">{svg}{n(16, 16, "POST /transfers", "client")}{n(16, 92, "Allow()", "bucket")}{n(16, 168, "429", "Retry-After: 1")}{n(190, 92, "transfers", "handler")}{lab(94, 146, "empty", co)}{lab(156, 98, "ok", t["muted"])}</div>'


def mermaid(k):
    return k.box(f'<div style="position: relative">{diagram(k)}<span style="position: absolute; right: 10px; bottom: 10px">{k.expand()}</span></div>')


WIDE = [('Tenant', 'Rate', 'Burst', 'p50', 'p95', 'p99', '429s', 'Errors'), ('acme', '2,000/s', '400', '1.2 ms', '2.6 ms', '3.1 ms', '0.4%', '0'), ('globex', '500/s', '100', '1.0 ms', '1.9 ms', '2.4 ms', '0.1%', '0'),
        ('initech', '200/s', '50', '0.9 ms', '1.7 ms', '2.2 ms', '0%', '2'), ('umbrella', '800/s', '160', '1.1 ms', '2.2 ms', '2.9 ms', '0.2%', '0')]

SIX = WIDE + [(n, '300/s', '60', '1.0 ms', '1.8 ms', '2.3 ms', '0%', '0') for n in ('hooli', 'stark')]      # in place and expanded: the same rows


CAP = {'ios': 281, 'and': 305}                              # InlineEmbedSizingPolicy: a third of 844 and of 915
WAIT = {'ios': 219, 'and': 238}                             # placeholderHeight: 0.78 of it, so little moves when the page comes


def web(k, full=False, short=False):
    """A page the agent made, live, in its own colours: as tall as it is, at most a third of the screen. It never scrolls there."""
    h_ = 140 if short else CAP[k.plat]
    ink, sec, ln = '#0C0D10', '#686B72', 'rgba(12,13,16,.10)'
    tiles = ''.join(f'<span style="flex: 1; border-radius: 10px; background: #F4F5F7; padding: 8px 12px; display: flex; flex-direction: column"><span style="font-size: 12px; line-height: 16px; color: {sec}">{a}</span><span style="font-size: 17px; line-height: 22px; font-weight: 600">{b}</span></span>' for a, b in (('p50', '1.2 ms'), ('p99', '3.1 ms'), ('429s', '0.4%')))
    v = (20, 34, 50, 66, 78, 70, 94, 60, 42, 26, 14)
    bars = ''.join(f'<span style="flex: 1; height: {x}%; border-radius: 3px 3px 0 0; background: {"#255CE6" if x == 94 else "#C9D6F5"}"></span>' for x in v)
    rows = ''.join(f'<span style="display: flex; justify-content: space-between; padding: 11px 0; border-top: 1px solid {ln}; font-size: 15px; line-height: 20px"><span>{a}</span><span style="font-variant-numeric: tabular-nums">{b}</span></span>' for a, b in (('acme', '3.1 ms'), ('globex', '2.4 ms'), ('initech', '2.2 ms'), ('umbrella', '2.9 ms')))
    page_ = (f'<div style="padding: 18px 16px; display: flex; flex-direction: column; gap: 14px; color: {ink}; font-family: {FAM["ios"]}"><span style="font-size: 20px; line-height: 26px; font-weight: 700">Load test report</span>'
             f'<div style="display: flex; gap: 8px">{tiles}</div><div style="height: {300 if full else 118 if k.plat == "ios" else 134}px; display: flex; align-items: flex-end; gap: 6px; border-bottom: 1px solid {ln}">{bars}</div><div>{rows}</div></div>')
    if full:
        return page_
    if short:
        page_ = page_[:page_.index('<div style="height: ')] + '</div>'
    return (f'<div style="position: relative; height: {h_}px; border-radius: {k.z["r"]}px; overflow: hidden; background: #FFFFFF; flex: none">{page_}'
            f'{"" if short else '<span aria-hidden="true" style="position: absolute; left: 0; right: 0; bottom: 0; height: 36px; background: linear-gradient(180deg, rgba(255,255,255,0), #FFFFFF)"></span>'}</div>')


def web_failed(k):
    """It can't be loaded: why, in one sentence, and the one thing to do."""
    z, t = k.z, k.t
    return k.box(f'<div style="padding: 14px 16px; display: flex; align-items: center; gap: 16px; font-size: {z["ws"]}px; line-height: {z["cell"]}px"><span style="flex: 1; color: {t["sec"]}"><span style="color: {t["ink"]}">report.html</span><br>On MacBook Pro, which is offline</span>'
                 f'<span style="color: {k.blue}; font-weight: 500">Retry</span></div>')


def html_code(k):
    tg = lambda x: f'<span style="color: {tone(k.th, "violet", True)}">{x}</span>'
    return k.code('html', f'{tg("&lt;table&gt;")}\n  {tg("&lt;tr&gt;&lt;td&gt;")}acme{tg("&lt;/td&gt;&lt;/tr&gt;")}\n{tg("&lt;/table&gt;")}')


def html_page(k, h_=170):
    return k.pic(h_, '#FFFFFF' if k.th == 'dark' else '#FFFFFF', 'Load test report', None, (20, 34, 50, 66, 78, 70, 94, 60, 42, 26, 14))


def video(k, h_=168):
    return (f'<div style="position: relative; height: {h_}px; border-radius: {k.z["r"]}px; background: linear-gradient(135deg, #26304A, #11141C); display: flex; align-items: center; justify-content: center; flex: none">'
            f'<span style="width: 52px; height: 52px; border-radius: 50%; background: rgba(255,255,255,.18); display: flex; align-items: center; justify-content: center; padding-left: 3px; box-sizing: border-box">{fi("play", 22, "#FFFFFF")}</span>'
            f'<span style="position: absolute; right: 12px; bottom: 10px; font-size: 12px; color: rgba(255,255,255,.85); font-variant-numeric: tabular-nums">0:42</span></div>')


def audio(k):
    t = k.t
    bars = ''.join(f'<span style="width: 3px; height: {h}px; border-radius: 2px; background: {t["ink"] if i < 13 else rgba(t["ink"], .25)}"></span>' for i, h in enumerate([6, 10, 14, 9, 18, 22, 12, 8, 16, 20, 10, 14, 24, 12, 8, 18, 14, 9, 20, 12, 7, 15, 10, 18, 8, 12]))
    play = f'<button aria-label="Play" style="width: 36px; height: 36px; border-radius: 50%; background: {t["cta_bg"]}; display: flex; align-items: center; justify-content: center; flex: none; margin-left: -6px">{fi("play", 16, t["cta_fg"])}</button>'
    return k.box(f'<div style="display: flex; align-items: center; gap: 14px; height: {k.z["file"]}px; padding: 0 16px">{play}<span style="flex: 1; display: flex; align-items: center; gap: 3px">{bars}</span><span style="font-size: {k.z["foot"]}px; color: {t["muted"]}; font-variant-numeric: tabular-nums">0:12</span></div>')


def pill(k, s):
    """The one thing a row can do besides opening: the platform's small tonal button."""
    return f'<button style="height: 32px; padding: 0 14px; border-radius: 16px; background: {rgba(k.t["ink"], .08)}; font-size: {k.z["ws"]}px; font-weight: {600 if k.plat == "ios" else 500}; color: {k.t["ink"]}; flex: none">{s}</button>'


ficon = lambda k, n, c=None: fi(n, 22, tone(k.th, c) if c else k.t['sec'])
MATH = 'tokens(t) = min(B, tokens<sub style="font-size: .7em">0</sub> + r · Δt)'


# ---------------------------------------------------------------- the six screens, shared with v2_screens_d / _e
def s_markdown(k):
    return [k.bubble('Summarize the load test.'),
            flow(k.p('All tenants stay under the 5 ms target.'), k.h('Load test on staging'),
                 k.table([('Tenant', 'Rate', 'Burst', 'p99'), ('acme', '2,000/s', '400', '3.1 ms'), ('globex', '500/s', '100', '2.4 ms'), ('initech', '200/s', '50', '2.2 ms')], (1, 2, 3)),
                 k.h('The fallback'), k.p('A tenant without its own limit gets the default one.'), k.code('go', go(k)), k.fold('Raw output', '142 lines'))]


def s_callouts(k):
    return [k.bubble('How does the bucket refill?'),
            flow(k.p('Each tenant’s bucket refills all the time<sup style="line-height: 0; font-size: .65em; color: %s">1</sup>:' % k.blue), k.math(MATH), k.callout('Note', 'Burst is the size of the bucket, not a rate.'),
                 k.callout('Warning', 'Redis must be reachable from every pod.'), k.callout('Caution', f'A rate of 0 blocks the tenant.'), k.quote('Start burst at 20% of the per-second rate.'),
                 k.notes_('Measured on staging, 2,000 requests a second for 30 seconds.'))]


def s_media(k):
    w = 236
    two = f'<div style="display: flex; gap: 8px; margin-right: -16px; overflow: hidden">{k.pic(132, "#F5E3E1", "Before", w)}{k.pic(132, "#E1F2E9", "After", w, (24, 30, 36, 32, 40, 30, 22))}</div>'
    return [k.bubble('Show me before and after.'),
            flow(k.p('p99 per tenant, on staging:'), '<div>' + k.pic(168, label='p99 by tenant') + k.cap('load-test-p99.png') + '</div>', '<div>' + two + k.cap('1 of 3') + '</div>',
                 k.box(k.row(ficon(k, 'puzzle', 'cyan'), 'Metrics', 'Plugin · Connect on MacBook Pro', pill(k, 'Open'))))]


def s_embeds(k):
    return [k.bubble('Send me everything for the review.'),
            flow(k.p('The proposal, the code, and the recording of the failing run:'),
                 k.files(k.row(ficon(k, 'doc', 'coral'), 'rfc-rate-limits.pdf', 'PDF · 12 pages'), k.row(fileicon('go', 22, k.th), 'ratelimit.go', 'Go · 1,840 lines'), k.row(ficon(k, 'doc', 'blue'), 'rollout-plan.docx', 'Word · 4 pages')),
                 '<div>' + video(k) + k.cap('failing-run.webm') + '</div>', '<div>' + audio(k) + k.cap('standup-notes.m4a') + '</div>')]


def s_html(k):
    return [k.bubble('Make the results into a report I can share.'),
            flow(k.p('Here is the page. acme is the slowest, still under the limit.'), '<div>' + web(k) + k.foot('report.html') + '</div>', k.p('Shall I add one per tenant?'))]


LONG = [('Case', 'v0.3', 'v0.4', 'v0.5', 'v0.6', 'Goal'), ('Cold start, one request', '412 ms', '388 ms', '301 ms', '244 ms', '250 ms'), ('Cold start, two at once', '590 ms', '541 ms', '420 ms', '318 ms', '350 ms'),
        ('Cold start, after an update', '1.9 s', '1.7 s', '1.2 s', '0.9 s', '1.0 s')]


# The agent names an area once and leaves it empty on the rows below.
AREAS = lambda k: [('Area', 'Check', 'Before', 'Now', 'Change'), ('Build', 'Image size', '412 MB', '286 MB', '−31%'), ('', 'Cold start, first request', '1.9 s', '0.9 s', '−53%'),
                   ('Load', f'p99 at {k.c("2000/s")}', '4.8 ms', '3.1 ms', '−35%'), ('', f'Refused ({k.c("429")})', '212', '18', '−92%'),
                   ('Code', f'Lines ({k.c("code_lines")})', '48,210', '41,960', '−13%'), ('', f'Never called ({k.c("deadcode")})', '37', '4', '−89%')]


def s_groups(k):
    return [k.bubble('How much did the cleanup bring?'), flow(k.p('Smaller or faster in every check:'), k.grouped(AREAS(k), 358 if k.plat == 'ios' else 380), k.p('Shall I write it up for the PR?'))]


def s_table(k, x=0, cls='', count='1–3 of 8 columns'):
    w = 358 if k.plat == 'ios' else 380
    return [k.bubble('Compare all tenants.'),
            flow(k.p('Everyone stays under 5 ms. acme is the closest to the limit.'), k.swipe(SIX, 92, x, cls, count, w), k.p('initech has two errors, both from the same client.'))]


# Long text in a table: what an agent writes about its work, a paragraph in the last column or in the middle.
def STEPS(k):
    c, a, b = k.c, k.a, k.b
    return [('Step', 'PR', 'Branch', 'State', 'What it does'),
            ('Design', a('#40'), f'{c("design/limits")} → {c("main")}', f'{b("Merged")} {c("4f1c2ab")}', f'The limits as a table in {c("limits.yaml")}, the page for operators and the words of a 429.'),
            ('Bucket', a('#42'), f'{c("feat/token-bucket")} → {c("main")}', f'{b("Merged")} {c("9a07d31")}', f'Every tenant has its own bucket in {c("limiter.go")}. While Redis is away {c("refill()")} waits, and goes on by itself. The global counter is gone, and with it the 30 s after a restart in which everything came through. Tests for both paths.'),
            ('Retry', a('#43'), f'{c("feat/retry-after")} → {c("main")}', 'Open', f'Every 429 says when to come back: {c("Retry-After")}, in seconds. Clients wait for it instead of trying all at once.')]


CAUSES = lambda k: [('问题', '原因', '改法', '状态'),
                    ('两个租户共用一个键', f'键里没有租户名，两边的请求算在一起。一边把突发额度用完，另一边什么都没做也会收到 429。压测时只有一个租户，所以一直没发现，上周 {k.c("globex")} 接入后才第一次出现。', '键前面加上租户名', k.b('已合入')),
                    ('重启后全部放行', f'计数器从零开始，头 30 秒谁都不受限。发版时几个实例一起重启，{k.c("limiter.go")} 又等第一个请求来了才去读 Redis，这段时间就更长。', '先读 Redis，再接请求', '已提交')]
FOUND = [('Tenant', 'Rate', 'Burst', 'p99'), ('acme', '2,000/s', '400', '3.1 ms'), ('globex', '500/s', '100', '2.4 ms'), ('initech', '200/s', '50', '2.2 ms')]
SAW = ['Close to the limit every Monday at 9. A burst of 600 would take the peak, the rate can stay.', 'Nothing to do. It uses a third of what it has, also at the end of the month.', 'Two errors, both from the same client, which ignores the 429 and tries again at once.']
WHY = [('Two tenants share a key', 'Their requests count together, so one can use up the other’s burst.', 'The key gets the tenant’s name in front, and the old keys run out by themselves.'), ('A restart lets all through', 'The counter starts at zero, and for 30 s nobody is limited.', 'The bucket is read from Redis before the first request.')]


def was_wide(k):
    """As it was: the paragraph is the last column, out of view, and makes every row as high as itself."""
    t, z = k.t, k.z
    h, *xs = STEPS(k)
    w = 358 if k.plat == 'ios' else 380
    line = lambda cells, hi, head=False, last=False: (f'<div style="display: flex; height: {hi}px; {"" if head else "padding-top: 10px; "}box-sizing: border-box; border-bottom: {0 if last else 1}px solid {t["hair2"] if head else t["hair"]}; white-space: nowrap; '
                                                       f'font-size: {z["foot"] if head else z["ws"]}px; line-height: {z["footl"] if head else z["cell"]}px; color: {t["muted"] if head else t["body"]}">' + ''.join(f'<span style="width: {ww}px; flex: none{f"; color: {t['ink']}" if not j and not head else ""}">{c}</span>' for j, (c, ww) in enumerate(zip(cells, (100, 92, 260)))) + '</div>')
    g = 'linear-gradient(90deg, #000 calc(100% - 34px), transparent)'
    return (f'<div><div style="width: {w}px; overflow: hidden; -webkit-mask-image: {g}; mask-image: {g}">' + line(h[:3], 26, True) + ''.join(line(x[:3], hi, last=i == 2) for i, (x, hi) in enumerate(zip(xs, (110, 262, 130)))) + f'</div>{k.foot("1–2 of 5 columns")}</div>')


def s_long(k, what):
    w = 358 if k.plat == 'ios' else 380
    h, *xs = STEPS(k)
    steps = lambda inner: [k.bubble('What came in this week?'), flow(k.p('Three steps, two of them merged:'), inner)]
    if what == 'was':
        return steps(was_wide(k))
    if what in ('list', 'open'):
        inner = k.listed(h, xs, long=(4,), fold=((1, 4),) if what == 'list' else (), open_=((1, 4),) if what == 'open' else ())
        down = (76 if k.plat == 'ios' else 0) + (3 * k.z['cell'] if what == 'open' else 0)      # the table's beginning is in view; opened: three lines more, which push down what follows
        return steps(inner) + ([down] if down else [])
    if what == 'zh':
        h, *xs = CAUSES(k)
        return [k.bubble('限流还有什么问题？'), flow(k.p('两处，都找到了原因：'), k.listed(h, xs, long=(1,), fold=((0, 1),), zh=True), k.p('第二处等评审。'))]
    if what == 'fit':
        return [k.bubble('How are the tenants doing?'), flow(k.p('Everyone stays under 5 ms. acme is the closest to the limit.'), k.texted(FOUND, 'What we saw', SAW, (1, 2, 3), w), k.p('Shall I raise the burst for acme?'))]
    return [k.bubble('What is wrong, and what do we do?'), flow(k.p('Two causes:'), k.listed(('Cause', 'What happens', 'What we do'), WHY, long=(1, 2)), k.p('Both fit in one PR.'))]


def s_mermaid(k):
    return [k.bubble('Draw how a request goes through the limiter.'), flow(k.p(f'The path of {k.c("POST /transfers")}:'), mermaid(k), k.p('Tenants without a limit of their own fall back to the default bucket.'))]


# ---------------------------------------------------------------- spec
def cell(k, title, see, inner, w=382):
    t = k.t
    return (f'<div style="width: {w}px; display: flex; flex-direction: column; gap: 10px"><div style="display: flex; flex-direction: column; gap: 3px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            + (f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span>' if see else '') + '</div>'
            f'<div style="border-radius: 20px; border: 1px solid {D["hair2"]}; background: {t["canvas"]}; color: {t["ink"]}; padding: 18px; box-sizing: border-box; overflow: hidden; font-family: {FAM[k.plat]}; display: flex; flex-direction: column">{inner}</div></div>')


def columns(k, full=True):
    c, a, b = k.c, k.a, k.b
    i, x = (lambda s: f'<i>{s}</i>'), (lambda s: f'<s style="color: {k.t["muted"]}">{s}</s>')
    hl = lambda s: f'<span style="background: {rgba(tone(k.th, "amber"), .28)}">{s}</span>'
    C1 = [cell(k, 'Headings', 'Title 2, Title 3, Headline' if k.plat == 'ios' else 'Headline small, title large, title medium', flow(k.h('Rate limits', 1), k.p('What changes on Monday.'), k.h('Per tenant', 2), k.p('Every tenant gets a bucket.'), k.h('Defaults', 3), k.p('1,000 a second.'))),
          cell(k, 'Words', 'Bold, italic, struck, marked, code and keys on a grey chip, x²', k.p(f'{b("Ship on Monday")}, {i("not")} on Friday. {x("200")} 1,000 a second is {hl("the new limit")}. Press {c("⌘K")}, then {c("limits")}. 10<sup style="line-height: 0; font-size: .65em">3</sup> a second.')),
          cell(k, 'What opens', 'A file, a PR, a page, someone you mention' + ('' if k.plat == 'ios' else '. Links are underlined'), k.p(f'{a("bucket.go")}, PR {a("#42")}, {a("the RFC")}, {a("@acme")}.')),
          cell(k, 'Lists', 'Grey markers, one text edge, two levels', flow(k.ul('One bucket per tenant', 'Limits in one file', ('Checked when it is saved',), 'A clear answer on 429'), k.ol('Merge', 'Roll out to staging', 'Watch p99 for a day'))),
          cell(k, 'Tasks', 'A circle' if k.plat == 'ios' else 'A Material checkbox', k.tasks(('done', 'Fix the race'), ('now', 'Run the load test'), ('todo', 'Write the note')))]
    C2 = [cell(k, 'Code', 'One surface. Its name, Copy. Long lines scroll', k.code('go', go(k))),
          cell(k, 'A change', 'The line’s tint says it', k.diff('limits.yaml', ['  default:', '-   rate: 200', '+   rate: 1000', '    burst: 200'])),
          cell(k, 'Properties', 'What a document says about itself', k.pairs(('Status', 'Ready'), ('Owner', 'ledger-svc')))]
    C3 = [cell(k, 'Quote', '', k.quote('Start burst at 20% of the per-second rate.')),
          cell(k, 'Callouts', 'A quote with a name. The bar, mark and name carry the colour', flow(*[k.callout(n, s) for n, s in (('Note', 'Burst is a size, not a rate.'), ('Tip', 'Start at 20% of the rate.'), ('Important', 'Limits reload without a restart.'), ('Warning', 'Redis must be reachable.'), ('Caution', 'A rate of 0 blocks the tenant.'))])),
          cell(k, 'A folded part', 'Reads like the work line. Opens in place', flow(k.fold('Raw output', '142 lines'), k.fold('Why not in memory?', '', k.p('Six pods each keep their own bucket, so a tenant could burst to six times the limit.')))),
          cell(k, 'Formula', '', k.math(MATH)),
          cell(k, 'Footnotes', '', k.notes_('Measured on staging for 30 seconds.', 'Redis 7.2, three shards.'))]
    w = 220
    C4 = [cell(k, 'Picture', 'The picture itself, its name under it. Tap to zoom', '<div>' + k.pic(150, label='p99 by tenant') + k.cap('load-test-p99.png') + '</div>'),
          cell(k, 'Several pictures', 'The next one shows at the edge', f'<div><div style="display: flex; gap: 8px; margin-right: -18px">{k.pic(116, "#F5E3E1", "Before", w)}{k.pic(116, "#E1F2E9", "After", w, (24, 30, 36, 32, 40, 30, 22))}</div>{k.cap("1 of 3")}</div>'),
          cell(k, 'Still loading', 'Same size as what comes', k.loading('flamegraph.png')),
          cell(k, 'Diagram', 'Drag it, or expand it', mermaid(k)),
          cell(k, 'Files', 'The phone’s own list. The row opens it', k.files(k.row(ficon(k, 'doc', 'coral'), 'rfc-rate-limits.pdf', 'PDF · 12 pages'), k.row(fileicon('go', 22, k.th), 'ratelimit.go', 'Go · 1,840 lines')))]
    C5 = [cell(k, 'Video', '', '<div>' + video(k, 150) + k.cap('failing-run.webm') + '</div>')]
    C6 = [cell(k, 'Sound', '', audio(k)), cell(k, 'Plugin', 'Set up on the Mac', k.box(k.row(ficon(k, 'puzzle', 'cyan'), 'Metrics', 'Plugin · Connect on MacBook Pro', pill(k, 'Open')))),
          cell(k, 'A key it uses', 'Read-only: name and purpose, never the value', k.box(k.row(ficon(k, 'shield', 'amber'), 'REDIS_URL', 'Environment · Read-only', '')))]
    C2 += [C5[0], C6[2]]; C1.append(C6[1]); C3.append(C6[0])
    return [C1, C2, C3, C4]


def table_row(k):
    c, w = k.c, 344
    fit = k.table([('Tenant', 'Rate', 'Burst', 'p99'), ('acme', '2,000/s', '400', '3.1 ms'), ('globex', '500/s', '100', '2.4 ms'), ('initech', '200/s', '50', '2.2 ms')], (1, 2, 3))
    lst = k.listed(('Check', 'Result', 'Details'), [(c('go test -race ./...'), 'Passed', '214 tests, 6 new'), (c('verify.py --stage unit'), 'Passed', 'Format, static checks, unit tests'), ('Dependency scan', 'Skipped', 'No dependency changed')], side=True)
    long = cell(k, 'Long names', 'They wrap, in up to half of the width. Never cut', k.swipe(LONG, w // 2, count='1–3 of 6 columns', w=w, col=66))
    return ['<div style="display: flex; flex-direction: column; gap: 28px">' + cell(k, 'It fits', 'No frame. Lines between rows, numbers right', fit) + long + '</div>', '<div style="display: flex; flex-direction: column; gap: 28px">' + cell(k, 'Up to 3 columns, too wide', 'Becomes a list: the same columns, one under the other', lst)
            + cell(k, 'One name for several rows', 'It goes above them. The numbers are in view, nothing to swipe', k.grouped(AREAS(k), w)) + '</div>',
            cell(k, '4 columns or more, too wide', 'Swipe. The cut, fading column and the count say so', k.swipe(WIDE, 88, w=w)),
            cell(k, 'Swiped to the end', 'The whole table has moved, names too. No fade: this is the end', k.swipe(WIDE, 88, 'end', count='5–8 of 8 columns', w=w))]


def html_row(k):
    t = k.t
    tags = flow(k.p(f'{k.b("Bold")}, {k.c("code")}, H<sub style="line-height: 0; font-size: .65em">2</sub>O, a line<br>break and {k.a("a link")}.'), k.fold('Details', '3 lines'))
    return [cell(k, 'Tags in the text', 'Known tags look like their Markdown. Others stay text', tags),
            '<div style="display: flex; flex-direction: column; gap: 28px">' + cell(k, 'HTML as an example', 'A code block stays code', html_code(k))
            + cell(k, 'A short page', 'As tall as it is. All of it shows, so no Expand', '<div>' + web(k, short=True) + k.cap('summary.html') + '</div>') + '</div>',
            cell(k, 'A page the agent made', 'Live, at most a third of the screen, then it fades', '<div>' + web(k) + k.foot('report.html') + '</div>'),
            cell(k, 'On its way, or not there', 'The same place in the conversation, one sentence, one action', '<div>' + k.loading('report.html', WAIT[k.plat]) + '</div>' + gap(PARA) + web_failed(k))]


AND_SHARE = ('<svg width="22" height="22" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">'
             '<circle cx="18" cy="5.5" r="2.5"/><circle cx="6" cy="12" r="2.5"/><circle cx="18" cy="18.5" r="2.5"/><path d="M8.2 10.8l7.6-4.1M8.2 13.2l7.6 4.1"/></svg>')


def full(k, title, sub, inner, white=False):
    """Opened: the frame of every full-screen page in the app."""
    t = k.t
    ios = k.plat == 'ios'
    b = lambda n, lab: gbtn(k.th, ic(n, 19, sw=2), lab) if ios else A.icon_btn(ic(n, 24 if n == 'close' else 22, sw=2), lab)
    names = f'<span style="flex: 1; min-width: 0; {"text-align: center" if ios else ""}; display: flex; flex-direction: column"><span role="heading" aria-level="1" style="font-size: {17 if ios else 22}px; line-height: {22 if ios else 28}px; font-weight: {600 if ios else 400}">{title}</span><span style="font-size: {13 if ios else 14}px; color: {t["sec"]}">{sub}</span></span>'
    bar = f'<div style="position: absolute; left: {16 if ios else 4}px; right: {16 if ios else 4}px; top: {56 if ios else 40}px; height: {44 if ios else 64}px; display: flex; align-items: center; gap: 4px; z-index: 3">{b("close", "Close")}{names}{b("share", "Share") if ios else A.icon_btn(AND_SHARE, "Share")}</div>'
    top = 116 if ios else 112
    return bar + f'<div style="position: absolute; left: 0; right: 0; top: {top}px; bottom: 0; overflow: hidden; {"background: #FFFFFF" if white else ""}">{inner}</div>'


def full_table(k, turned=False):
    rows = SIX
    if turned:                                             # 844 × 390: 62 beside the island, all 8 columns at the size of the conversation
        b = lambda n, lab: gbtn(k.th, ic(n, 19, sw=2), lab)
        return (f'<div style="position: absolute; left: 62px; right: 62px; top: 16px; height: 44px; display: flex; align-items: center; z-index: 3">{b("close", "Close")}'
                f'<span style="flex: 1; text-align: center; display: flex; flex-direction: column"><span style="font-size: 17px; line-height: 22px; font-weight: 600">Load test</span><span style="font-size: 13px; line-height: 18px; color: {k.t["sec"]}">8 columns, 6 rows</span></span>{b("share", "Share")}</div>'
                f'<div style="position: absolute; left: 62px; right: 62px; top: 76px; bottom: 0; overflow: hidden">{k.whole(rows, k.z["ws"], 16, None)}</div>')
    return full(k, 'Load test', '8 columns, 6 rows', f'<div style="padding: 12px 16px">{k.whole(rows, 13 if k.plat == "ios" else 14)}</div>')


full_web = lambda k: full(k, 'report.html', 'HTML · MacBook Pro', web(k, full=True), True)


def spec():
    grid = lambda k: '<div style="display: flex; gap: 32px; align-items: flex-start">' + ''.join(f'<div style="display: flex; flex-direction: column; gap: 28px">{"".join(c)}</div>' for c in columns(k)) + '</div>'
    head = lambda s, sub: f'<div style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: 18px; font-weight: 700">{s}</span><span style="font-size: 13px; color: {D["sec"]}">{sub}</span></div>'
    sect = lambda k, name, sub, cells: f'<div style="display: flex; flex-direction: column; gap: 22px">{head(name, sub)}<div style="display: flex; gap: 32px; align-items: flex-start">{"".join(cells)}</div></div>'
    def pages(k, title):
        W_, H_ = (390, 844) if k.plat == 'ios' else (412, 915)
        S = 382 / W_
        one = lambda n, see, body: (f'<div style="width: 382px; display: flex; flex-direction: column; gap: 10px"><div style="display: flex; flex-direction: column; gap: 3px"><span style="font-size: 13px; font-weight: 700">{n}</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
                                    f'<div style="width: 382px; height: {round(H_ * S)}px; border-radius: 34px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {k.t["canvas"]}; color: {k.t["ink"]}"><div style="position: absolute; left: 0; top: 0; width: {W_}px; height: {H_}px; transform: scale({S}); transform-origin: 0 0; font-family: {FAM[k.plat]}; font-size: 15px; line-height: 1.38">{body}</div></div></div>')
        scr = lambda turn: SCREEN[k.plat](k, turn)
        phones = sect(k, title, 'In the conversation, and after “Expand”.', [one('Many columns', 'The whole table moves under the finger.', scr(s_table(k))), one('Expanded', 'The same table: six columns instead of three. Turned, all eight.', full_table(k)), one('A page', 'Live, a third of the screen. It never scrolls in there.', scr(s_html(k))), one('Expanded', 'The whole page. Share it, or see its source.', full_web(k))])
        was, new = ('Before', 'The fifth column made each row high, and was out of view.', scr(s_long(k, 'was'))), ('Now', 'The same columns in the same order, each with its head.', scr(s_long(k, 'list')))
        more = [('“Read more” tapped', 'It opens in place. The row stays where it is.', scr(s_long(k, 'open'))), ('Text in the middle', 'It stays there: the cause comes before the fix.', scr(s_long(k, 'zh')))] if k.plat == 'ios' else [
            ('The others fit', 'They stay columns. The text goes under its row, its head too.', scr(s_long(k, 'fit'))), ('Two long texts', 'One under the other, each with its head.', scr(s_long(k, 'two')))]
        long_ = sect(k, f'{"iPhone" if k.plat == "ios" else "Android"} · long text in a table', 'It is never a column. It has the whole width, three lines of it, and opens in place.', [one(*x) for x in (was, new, *more)])
        phones = long_ + phones
        if k.plat == 'and':
            return phones
        side = (f'<div style="width: 796px; display: flex; flex-direction: column; gap: 10px"><div style="display: flex; flex-direction: column; gap: 3px"><span style="font-size: 13px; font-weight: 700">Expanded, the phone turned</span><span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">All 8 columns, at the size of the conversation.</span></div>'
                f'<div style="width: 796px; height: 368px; border-radius: 48px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {k.t["canvas"]}; color: {k.t["ink"]}"><div style="position: absolute; left: 0; top: 0; width: 844px; height: 390px; transform: scale({796 / 844}); transform-origin: 0 0; font-family: {FAM["ios"]}; font-size: 15px">{full_table(k, True)}</div></div></div>')
        head_ = ('租户', '速率', '突发', 'p50', 'p95', 'p99', '429', '错误')
        zh = cell(k, 'In Chinese', 'The button says 展开', '<div lang="zh-Hans">' + k.swipe([head_] + WIDE[1:], 88, w=344, count='第 1–3 列，共 8 列', word='展开') + '</div>')
        return phones + f'<div style="display: flex; gap: 32px; align-items: flex-start; margin-top: -12px">{side}{zh}</div>'
    L_, Dk = Chat('light'), Chat('dark', 'and')
    rules = [('Text is text', 'Headings, lists, tables, quotes, callouts, folds, formulas and footnotes have no frame and share one margin.'),
             ('One surface', 'Code, diagrams, files and sounds: one plain fill, no border, nothing framed inside it. Corner 16 on iPhone, 12 on Android.'),
             ('The thing itself', 'A picture, a page and a video are shown, not wrapped. One caption line, their name.'),
             ('Tables', 'A table fits when every column can hold its longest cell on one line, or when only the first has to wrap and still gets 40% of the width. If it doesn’t: up to 3 columns become a list, 4 or more swipe, all of them together. A name is never cut: it wraps, in up to half of the width.'),
             ('Long text in a table', 'A cell that needs more than 2 lines at 62% of the width makes its column long text, however many columns there are. As a column it would make the row high where nobody sees why. So it gets the whole width under its row. If it is the only one, the last, and the columns before it fit beside each other, they stay columns. If not, the table is a list.'),
             ('A list says what the table said', 'Rows and columns keep the order they were written in, and every column keeps its head. The first is the name, semibold unless a name for several rows stands above it. The others follow one under the other: a short one beside its head, a long text under it. Heads are as wide as the longest, up to a third. An empty cell has no line. Copy gives the table as it was written.'),
             ('Heads in one place', 'Beside the values, or all in the head row, never some here and some there. In the head row only if it looks like each row under it: one column is left under the name. That is so with two columns, and with three if the second takes up to a third of the width and stands at the right of the name.'),
             ('Read more', 'A long text shows 3 lines and “Read more” at the end of the third. If one line more is all there is, it is shown. A tap opens this text in place and everything above it holds still; “Read less” closes it. Only the text is folded, never a row: you always see how many there are. What is still being written is folded from the fourth line on too, so nothing jumps at the end. From the accessibility text sizes on, 150% on Android, it is 6 lines, and a head stands over its value.'),
             ('One name for several rows', 'Agents write the name once and leave the cells under it empty. An empty column says nothing and pushes the numbers out of view. So the name goes above its rows, semibold, and its column is gone, here and expanded. It is so when, counted from the top, as many cells are empty as filled. While the table moves sideways, the name holds still at the left.'),
             ('How you know it swipes', 'The last column in view is always cut and fades out, the system’s scroll bar shows for a second, and the line under the table counts: “1–3 of 8 columns”.'),
             ('Expand', f'One button for what is shown in part, a wide table, a page or a diagram: {Chat("dark").expand()} &nbsp; {Chat("dark").expand("展开")}. It always means full screen, and it is there only when something is cut off.'),
             ('An expanded table', 'Text at 13 on iPhone, 14 on Android, and columns only as wide as their longest cell, so twice as many show. It scrolls both ways, and here the names and the heads hold still: there is room for it. When the phone is turned the iPhone’s text is 15 again. The app never turns the screen by itself.'),
             ('HTML', 'Tags the app knows look like their Markdown. A page the agent made is shown live: as tall as it is, at least 140, at most a third of the screen. Only a longer one fades, over 36. It doesn’t scroll there, and a link in it opens in the browser.'),
             ('Video', 'A still picture with a play button, as tall as the video’s own shape makes it, within the limits of a page: at least 140, at most a third of the screen. A tap plays it full screen, and it starts over at the end.'),
             ('An expanded diagram', 'Share hands a picture of the whole diagram to the system. Behind Code, Copy takes its place.'),
             ('A line before a heading', 'Isn’t drawn: the space above the heading says it. Elsewhere a divider is one hairline.'),
             ('Hold', 'Copy the code, the table or the picture; share a file. The system’s own menu on each phone.'),
             ('Code in a sentence', 'Markdown’s grey chip: mono in ink, a light fill, no border. It starts on the margin and never touches its neighbours.'),
             ('Colour', 'Blue opens something. Coral, amber, green and violet are states or code. Everything else is ink and greys.')]
    rl = '<div>' + ''.join(f'<div style="display: flex; gap: 24px; padding: 12px 0; border-top: 1px solid {D["hair"]}; font-size: 13.5px; line-height: 1.5"><span style="width: 170px; flex: none; font-weight: 700">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules) + '</div>'
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 44px">'
            f'<div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Everything a reply can hold</h1><span style="font-size: 15px; color: {D["sec"]}">Each kind of content once, 1:1. Text has no frame; what opens has one plain surface; blue is only what you can tap.</span></div>'
            f'<div style="display: flex; gap: 64px; align-items: flex-start"><div style="width: 1624px; flex: none; display: flex; flex-direction: column; gap: 44px">{head("iPhone", "Body, Subhead, Footnote")}<div style="margin-top: -22px">{grid(L_)}</div>{sect(L_, "iPhone · tables", "Three shapes, by width and number of columns.", table_row(L_))}{sect(L_, "iPhone · HTML", "Four ways HTML turns up in a reply.", html_row(L_))}{pages(L_, "iPhone · wide tables and pages, in place")}</div>'
            f'<div style="width: 1624px; flex: none; display: flex; flex-direction: column; gap: 44px">{head("Android", "Body large, body medium, body small")}<div style="margin-top: -22px">{grid(Dk)}</div>{sect(Dk, "Android · tables", "The same three shapes.", table_row(Dk))}{sect(Dk, "Android · HTML", "The same four.", html_row(Dk))}{pages(Dk, "Android · wide tables and pages, in place")}</div></div>'
            f'<div style="display: flex; flex-direction: column; gap: 10px">{head("Rules", "")}{rl}</div></div>')


def _ios(k, turn):
    import v2_chat_type as CT
    down = turn[2] - 20 if len(turn) > 2 else 0            # what an opened text pushes down; a faded end is 20 lower already
    low = f'<div style="margin-top: -{down}px; flex: none"></div>' if down else ''
    return CT.ios_screen(k.th, f'{turn[0]}{gap(20)}{turn[1]}{k.actions()}{low}', title='Load test', fade=bool(down))


def _and(k, turn):
    import v2_chat_type as CT
    return CT.and_screen(f'{turn[0]}{gap(20)}{turn[1]}{k.actions()}', title='Load test')


SCREEN = {'ios': _ios, 'and': _and}


def motion(th='light'):
    """How you know it swipes: the cut column fades, the system bar shows for a second, the count follows the finger."""
    import v2_watch_kit as K
    import v2_chat_type as CT
    L = K.Loop('tb', 11.5)
    N, k, t = L.N, Chat(th), T[th]
    COL = round((358 - 92) / 2.72)
    END, MID = 92 + 7 * COL - 358, 92 + COL
    trk = L.an('transform: translateX($px)', [(0, 0), (2.2, 0), (2.9, -MID), (3.9, -MID), (4.6, -END), (5.6, -END), (6.2, 0), (N, 0)])
    ask, reply = s_table(k, 0, trk, 'COUNT')
    cnt = ''.join(f'<span class="{L.show(*on, up=.12, down=.12)}" style="position: absolute; left: 0; top: 0; white-space: nowrap">{s_} of 8 columns</span>' for s_, on in (('1–3', ((0, 2.45), (6.0, N))), ('3–5', ((2.55, 4.15),)), ('5–8', ((4.25, 5.9),))))
    reply = reply.replace('COUNT', f'<span style="position: relative; display: inline-block; width: 160px; height: 18px">{cnt}</span>', 1)
    # the fade leaves at the end
    g = 'linear-gradient(90deg, #000 0, #000 calc(100% - 34px), transparent)'
    mask = f'-webkit-mask-image: {g}; mask-image: {g}'
    veil = L.show((0, 4.4), (5.8, N), up=.15, down=.15)
    reply = reply.replace(f'overflow: hidden; {mask}', 'overflow: hidden; position: relative', 1).replace(f'class="{trk}" style="', f'class="{trk}" style="position: relative; ', 1)
    reply = reply.replace(f'<div class="{trk}"', f'<span class="{veil}" aria-hidden="true" style="position: absolute; right: 0; top: 0; bottom: 0; width: 34px; z-index: 2; background: linear-gradient(90deg, {rgba(t["canvas"], 0)}, {t["canvas"]})"></span><div class="{trk}"', 1)
    bar_x = L.an('transform: translateX($px)', [(0, 0), (2.2, 0), (2.9, 76), (3.9, 76), (4.6, 163), (5.6, 163), (6.2, 0), (N, 0)], 'width: 103px; height: 3px; border-radius: 2px;')
    bar = f'<div class="{L.show((.3, 1.5), (2.2, 5.1), (5.6, 6.6), up=.15, down=.35)}" style="position: absolute; left: 92px; right: 0; bottom: 40px; height: 3px"><div class="{bar_x}" style="background: {rgba(t["ink"], .35)}"></div></div>'
    reply = reply.replace('<div><div style="display: flex"><div style="width: 92px', f'<div style="position: relative">{bar}<div style="display: flex"><div style="width: 92px', 1)
    dots = lambda t0, x0, x1: (lambda q: f'<span class="{q}" aria-hidden="true" style="position: absolute; left: 0; top: 452px; width: 34px; height: 34px; border-radius: 17px; background: #7A8090; z-index: 9"></span>')(L.an('$', [(0, f'opacity: 0; transform: translateX({x0}px)'), (t0 - .25, f'opacity: 0; transform: translateX({x0}px)'), (t0, f'opacity: .4; transform: translateX({x0}px)'), (t0 + .6, f'opacity: .4; transform: translateX({x1}px)'), (t0 + .85, f'opacity: 0; transform: translateX({x1}px)'), (N, f'opacity: 0; transform: translateX({x1}px)')], 'opacity: 0;'))
    tap = lambda t0, x, y, z=9: (lambda q: f'<span class="{q}" aria-hidden="true" style="position: absolute; left: {x - 17}px; top: {y - 17}px; width: 34px; height: 34px; border-radius: 17px; background: #7A8090; z-index: {z}"></span>')(
        L.an('$', [(0, 'opacity: 0; transform: scale(1.25)'), (t0 - .2, 'opacity: 0; transform: scale(1.25)'), (t0, 'opacity: .35; transform: scale(1)'), (t0 + .12, 'opacity: .35; transform: scale(1)'), (t0 + .3, 'opacity: 0; transform: scale(1.1)'), (N, 'opacity: 0; transform: scale(1.25)')]))
    up = L.an('transform: translateY($px)', [(0, 860), (7.4, 860), (7.8, 0), (10.4, 0), (10.75, 860), (N, 860)])
    sheet = f'<div class="{up}" style="position: absolute; inset: 0; z-index: 9; background: {t["canvas"]}; border-radius: 40px; overflow: hidden">{full_table(k)}</div>'
    TY = 604
    return CT.ios_screen(th, f'{ask}{gap(20)}{reply}{k.actions()}', title='Load test') + dots(2.2, 310, 160) + dots(3.9, 310, 180) + dots(5.6, 130, 330) + tap(7.3, 334, TY) + sheet + tap(10.3, 38, 78, 10) + L.style()


if __name__ == '__main__':
    page('v2-ios-rich-table-motion', 'PocketIon v4 · A wide table, in motion', motion(), 390, 844, 'light')
    page('v2-ds-chat-render', 'PocketIon v4 · Everything a reply can hold', spec(), 3408, 6688, 'dark')
    Lk, Ak = Chat('light'), Chat('dark', 'and')
    page('v2-ios-table-groups', 'PocketIon v9 · One name for several rows', SCREEN['ios'](Chat('dark'), s_groups(Chat('dark'))), 390, 844, 'dark')
    page('v2-ios-table-groups-light', 'PocketIon v9 · One name for several rows', SCREEN['ios'](Lk, s_groups(Lk)), 390, 844, 'light')
    page('v2-and-table-groups', 'PocketIon v9 · One name for several rows (Android)', SCREEN['and'](Ak, s_groups(Ak)), 412, 915, 'dark', family=A.ROBOTO, font_size=16)
    print('chat render ok')
