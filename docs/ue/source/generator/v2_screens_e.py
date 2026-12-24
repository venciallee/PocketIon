"""Completeness pass E: every other rich block / step card that can appear in a conversation (iOS + Android)."""
from v2_dsl import *
import v2_ios as I
import v2_android as A
from v2_screens_b import head, bub, P, stream
from v2_screens_d import idle_comp, rich
import v2_chat_render as R
from v2_chat_kit import Chat

OUT_NAMES = []


def B(spec):
    OUT_NAMES.extend(build(spec))


EM, AM, CO, BL, VI, CY = (tone(th, k) for k in ('emerald', 'amber', 'coral', 'blue', 'violet', 'cyan'))
EMt, AMt, COt, BLt = (tone(th, k, True) for k in ('emerald', 'amber', 'coral', 'blue'))
SEC, INK, BODY = t['sec'], t['ink'], t['body']


# Row spacing spec (see v2-ds-row-spec): iOS inset 16 / slot 34 / gap 12 / trailing inset 14 -> text at x=62;
# Android inset 16 / slot 40 / gap 16 / trailing inset 16 -> text at x=72.
RPAD = {'ios': '10px 14px 10px 16px', 'and': '12px 16px'}


def C(plat, inner, pad=None, extra=''):
    pad = pad or ('12px 14px 12px 16px' if plat == 'ios' else '12px 16px')
    r = 18 if plat == 'ios' else 16
    bg = t['card'] if plat == 'ios' else A_CONT
    bd = f'border: 1px solid {t["hair"]};' if plat == 'ios' else ''
    return f'<div style="border-radius: {r}px; background: {bg}; {bd} padding: {pad}; display: flex; flex-direction: column; gap: 8px; {extra}">{inner}</div>'


def row(lead_html, title, sub='', trail_html='', mono_sub=False, plat=None):
    # One lead slot per platform, wide enough for the badge (iOS 34×28 capsule, Android 40×40 box),
    # so glyph rows and badge rows share the same text edge and nothing spills into the card padding.
    import sys
    plat = plat or sys._getframe(1).f_locals.get('plat', 'ios')
    slot = 34 if plat == 'ios' else 40
    sb = f'<span style="font-size: 12px; color: {SEC}; {MONO if mono_sub else ""}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{sub}</span>' if sub else ''
    return f'<div style="display: flex; align-items: center; gap: {12 if plat == "ios" else 16}px; min-height: 30px"><span style="width: {slot}px; display: flex; justify-content: center; flex: none">{lead_html}</span><span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.3"><span style="font-size: 14px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{title}</span>{sb}</span>{trail_html}</div>'


def chev(d='r'):
    return ic('chev_' + d, 14, SEC, 2.4)


def page_with(items, plat, kind=None):
    if plat == 'ios':
        comp = I.composer_running(th) if kind == 'running' else idle_comp()
        return mist(th, 150) + I.nav_chat(th) + (I.status_strip(th, kind) if kind else '') + stream(items, 'ios', top=112, bottom=96) + comp
    return head('and', kind) + stream(items, 'and', top=112, bottom=100) + (A.input_bar('Queue for after this turn…', running=True) if kind == 'running' else A.input_bar('Reply…', running=False))


# ================================================================== 1 · callouts, math, footnotes
def rich_callouts(plat):
    return rich(plat, R.s_callouts)


B({'id': 'rich-callouts', 'name': 'Callouts · math · footnotes', 'custom': rich_callouts})


# ================================================================== 2 · images, carousel, plugin card, details
def rich_media(plat):
    return rich(plat, R.s_media)


B({'id': 'rich-media', 'name': 'Images · carousel · plugin · details', 'custom': rich_media})


# ================================================================== 3 · file embeds: PDF, video, audio, long code
def rich_embeds(plat):
    return rich(plat, R.s_embeds)


def rich_table(plat):
    return rich(plat, R.s_table)


B({'id': 'rich-table', 'name': 'A table with many columns', 'custom': rich_table})


def table_full(plat):
    return R.full_table(Chat(th, plat))


B({'id': 'table-full', 'name': 'Table · full screen', 'custom': table_full})


B({'id': 'rich-embeds', 'name': 'PDF · video · audio · file preview', 'custom': rich_embeds})


# ================================================================== 4 · tool steps (what the agent did)
def steps_tools(plat):
    # Process layer (v2-ds-process-weight): grey lines on the canvas, no cards. The earlier steps of the
    # running turn are opened here so every row kind shows once; the live line closes the turn.
    import v2_process as PR
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    rows = PR.steps(th,
        PR.row(th, 'Thought for 12s', PR.chev(th, 'r')),
        PR.row(th, 'Explored 6 files · 2 searches', PR.chev(th, 'r')),
        PR.row(th, 'Edited ratelimit.go', PR.diff(th, 96, 4) + PR.chev(th, 'r')),
        PR.row(th, 'Ran the race tests for middleware and router', PR.chev(th, 'r')),
        PR.row(th, 'Queried p99 latency for the last hour · metrics', PR.chev(th, 'r')),
        PR.row(th, 'Ran the Verify workflow · 4 phases', PR.chev(th, 'r')),
        PR.row(th, '3 agents split the work · 3 done', PR.chev(th, 'r')),
        PR.row(th, 'Read redis.io · Rate limiting with Redis', PR.chev(th, 'x')))
    head_ = PR.summary(th, 'done', '8 earlier steps', '', open_=True)
    block = f'<div style="display: flex; flex-direction: column; gap: 2px">{head_}{rows}</div>'
    live = PR.live(th, 'Load testing /transfers at 2000 rps…', clock='2m 41s')
    items = [P('Tracking down where to hook the limiter.', plat), block, live]
    PR.PLAT = 'ios'
    return page_with(items, plat, 'running')


B({'id': 'steps-tools', 'name': 'Steps · tools & edits', 'custom': steps_tools})


# ================================================================== 5 · plan, workflow, subagents
def steps_plan(plat):
    steps = [('done', 'Read router and middleware'), ('done', 'Add token bucket + Redis store'), ('done', 'Wire into POST /transfers'), ('done', 'Table-driven tests with -race'),
             ('run', 'Load test at 2000 rps'), ('todo', 'Write PR description'), ('todo', 'Open PR')]
    mark_ = {'done': ic('check', 14, EM, 2.8), 'run': arc(th, 13), 'todo': f'<span style="width: 10px; height: 10px; border-radius: 5px; border: 1.5px solid {t["muted"]}"></span>'}
    # Progress lives only in the status strip; the plan is the list itself, under the opened line (no second bar / count).
    import v2_process as PR
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    plan = PR.plan(th, steps, href=f'v2-{"ios" if plat == "ios" else "and"}-artifacts.dc.html')
    PR.PLAT = 'ios'
    # v3: workflows, subagents and swarms are steps like any other — one grey sentence in the step list,
    # never a card of their own. The running one is the live line.
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    live = PR.live(th, 'Load testing in a subagent…', clock='2m 41s', open_=True)
    PR.PLAT = 'ios'
    items = [P('Load test is next.', plat), f'<div style="display: flex; flex-direction: column">{live}{plan}</div>']
    return page_with(items, plat, 'running')


B({'id': 'steps-plan', 'name': 'Steps · plan · workflow · subagents', 'custom': steps_plan})


# ================================================================== 6 · other permission asks (same dock, different subject)
def ask_card(plat, glyph, tone_, title, subject, allow='Allow'):
    """Every ask is the same v3 panel: question, subject, Deny · Allow (no badge, no host line)."""
    import v2_approval as AP
    return AP.panel(th, plat, title, [subject], mono=True, inline=True, allow=allow).replace('font-size: 17px; font-weight: 600; line-height: 1.3', 'font-size: 15px; font-weight: 600; line-height: 1.3')


def _line(plat, text):
    import v2_process as PR
    PR.PLAT = 'and' if plat == 'and' else 'ios'
    r = PR.row(th, text)
    PR.PLAT = 'ios'
    return r


def steps_asks(plat):
    """Several asks waiting: one panel at a time, with "1 of 3". After an answer the next one slides in.
    The same panel for every kind of ask (command, browser action, URL, tool). Answered asks leave one grey line."""
    import v2_approval as AP
    panel = AP.panel(th, plat, 'Allow fetching this URL?', ['https://raw.githubusercontent.com/acme/ledger-config/main/limits.yaml'], count='1 of 3')
    items = [bub('Check the shared limits file, then set up a p99 alert.', plat), _line(plat, 'You allowed vegeta attack -rate=2000/s'),
             P('Next I’ll read the shared limits file and add the alert.', plat)]
    if plat == 'ios':
        return mist(th, 150) + I.nav_chat(th) + stream(items, 'ios', top=112, bottom=330) + panel + I.composer_running(th, AP.PLACEHOLDER)
    return head('and', None) + stream(items, 'and', top=112, bottom=350) + panel + A.input_bar(AP.PLACEHOLDER)


B({'id': 'steps-asks', 'name': 'Steps · other permission asks', 'custom': steps_asks})


# ================================================================== 7 · message states & actions
def steps_messages(plat):
    """Messages: attachments sit above the bubble; actions (Copy · Fork · Good · Bad) only under the latest reply,
    no timestamp; a failed turn is one coral line with Retry. Fork opens a two-item menu (not drawn: it is a menu)."""
    prompt = f'''<div style="align-self: flex-end; max-width: 300px; display: flex; flex-direction: column; align-items: flex-end; gap: 6px">
      <div style="display: flex; gap: 6px">{''.join(f'<span style="height: 28px; padding: 0 9px; border-radius: 14px; background: rgba(255,255,255,0.08); border: 1px solid rgba(255,255,255,0.12); display: flex; align-items: center; gap: 5px; font-size: 12px; {MONO}">{ico}{n}</span>' for ico, n in [(lang('go', 13, th), 'transfers.go'), (fi('image', 13, SEC), 'p99.png')])}</div>
      {bub('Why is p99 higher for acme?', plat).replace('align-self: flex-end; ', '')}</div>'''
    answer = P('acme sends 4× more requests in short bursts, so it hits the Redis round-trip more often.', plat)
    def act(x, lab):
        return f'<span role="button" aria-label="{lab}" style="width: 32px; height: 32px; border-radius: 16px; display: flex; align-items: center; justify-content: center; color: {SEC}">{x}</span>'
    actions = f'<div style="display: flex; align-items: center; gap: 4px; margin: -4px 0 0 -6px">{act(ic("copy", 16), "Copy")}{act(ic("branch", 16), "Fork")}{act(ic("thumb_up", 16), "Good response")}{act(ic("thumb_down", 16), "Bad response")}</div>'
    fs = 13 if plat == 'ios' else 14
    stopped = (f'<div role="status" style="display: flex; align-items: center; gap: 8px; min-height: 28px; font-size: {fs}px; line-height: 1.4">'
               f'<span style="flex: 1; min-width: 0; color: {COt}">Stopped · the model is overloaded</span><button style="font-size: {fs}px; font-weight: 600; color: {INK}">Retry</button></div>')
    items = [prompt, answer, actions, bub('Then try 1500 rps.', plat), stopped]
    return page_with(items, plat)


B({'id': 'steps-messages', 'name': 'Messages · attachments · actions · failures', 'custom': steps_messages})

print('E', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_e.txt'), 'w').write('\n'.join(OUT_NAMES))
