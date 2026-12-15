"""Completeness pass E: every other rich block / step card that can appear in a conversation (iOS + Android)."""
from v2_dsl import *
import v2_ios as I
import v2_android as A
from v2_screens_b import head, bub, P, stream
from v2_screens_d import idle_comp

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
        return mist(th, 150) + I.nav_chat(th) + (I.status_strip(th, kind) if kind else '') + stream(items, 'ios', top=(172 if kind else 112), bottom=96) + comp
    return head('and', kind) + stream(items, 'and', top=(152 if kind else 112), bottom=100) + (A.input_bar('Reply to steer, or queue…', running=True) if kind == 'running' else A.input_bar('Reply…', running=False))


# ================================================================== 1 · callouts, math, footnotes
def callout(kind, glyph, color, text, plat):
    return f'<div style="border-radius: {14 if plat == "ios" else 12}px; background: {rgba(color, 0.09)}; border-left: 3px solid {color}; padding: 9px 12px; display: flex; gap: 9px; font-size: 13.5px; line-height: 1.45"><span style="color: {color}; flex: none; padding-top: 2px">{fi(glyph, 15, color)}</span><span><b style="color: {color}">{kind}</b> · {text}</span></div>'


def rich_callouts(plat):
    math = C(plat, f'<div style="text-align: center; font-family: \'Times New Roman\', serif; font-size: 19px; font-style: italic; padding: 6px 0">tokens(t) = min(<span style="font-style: normal">B</span>, tokens<sub>0</sub> + r · Δt)</div><span style="font-size: 11.5px; color: {SEC}; text-align: right">LaTeX · scroll if wider</span>')
    foot = f'<div style="border-top: 1px solid {t["hair"]}; padding-top: 8px; display: flex; flex-direction: column; gap: 4px; font-size: 12px; color: {SEC}; line-height: 1.45"><span><sup style="color: {BLt}">1</sup> vegeta report, staging, 2000 rps × 30 s.</span><span><sup style="color: {BLt}">2</sup> Redis 7.2 cluster, 3 shards.</span></div>'
    items = [bub('How does the bucket refill?', plat),
             P(f'Each tenant’s bucket refills continuously<sup style="color: {BLt}">1</sup>:', plat), math,
             callout('Note', 'info', BL, 'Burst is the bucket size, not a rate.', plat),
             callout('Tip', 'sparkle', EM, 'Start burst at 20% of the per-second rate.', plat),
             callout('Important', 'doc', VI, 'Limits reload without a restart.', plat),
             callout('Warning', 'warn', AM, 'Redis must be reachable from every pod<sup>2</sup>.', plat),
             callout('Caution', 'xmark', CO, 'Setting rate to 0 blocks the tenant.', plat), foot]
    return page_with(items, plat)


B({'id': 'rich-callouts', 'name': 'Callouts · math · footnotes', 'custom': rich_callouts})


# ================================================================== 2 · images, carousel, plugin card, details
def shot(w, h, label, tint='#E9EDF5'):
    bars = ''.join(f'<span style="flex: 1; height: {v}%; border-radius: 2px 2px 0 0; background: {"#255CE6" if i == 4 else "#B8C6E8"}"></span>' for i, v in enumerate([30, 52, 70, 60, 92, 48, 34]))
    return f'<div style="width: {w}px; height: {h}px; border-radius: 12px; background: {tint}; padding: 10px; box-sizing: border-box; display: flex; flex-direction: column; gap: 6px; flex: none; color: #0C0D10"><b style="font-size: 11px">{label}</b><div style="flex: 1; display: flex; align-items: flex-end; gap: 4px">{bars}</div></div>'


def rich_media(plat):
    img = C(plat, shot(330 if plat == 'ios' else 350, 150, 'p99 by tenant') + f'<span style="font-size: 12px; color: {SEC}">load-test-p99.png · tap to zoom</span>', pad='8px')
    loading = C(plat, f'<div style="height: 70px; border-radius: 12px; background: {t["well"]}; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 13px; color: {SEC}">{arc(th, 14)}Loading flamegraph.png…</div>', pad='8px')
    carousel = C(plat, f'<div style="display: flex; justify-content: space-between; font-size: 12.5px; color: {SEC}"><span style="font-weight: 600; color: {INK}">Carousel · 3</span><span>2 / 3</span></div><div style="display: flex; gap: 8px; overflow: hidden">{shot(150, 96, "Before", "#F5E3E1")}{shot(150, 96, "After", "#E1F2E9")}{shot(150, 96, "Diff", "#E9EDF5")}</div><div style="display: flex; justify-content: center; gap: 5px">{dot(t["muted"], 6)}{dot(INK, 6)}{dot(t["muted"], 6)}</div>')
    plugin = C(plat, row(lead(('badge', 'cyan', 'puzzle'), plat), 'Metrics', 'Plugin · Connect in Antigravity Plugins', f'<span style="height: 28px; padding: 0 10px; border-radius: 14px; background: rgba(255,255,255,0.08); font-size: 12.5px; font-weight: 600; display: flex; align-items: center">Open</span>'))
    details = C(plat, f'<div style="display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600">{chev("d")}<span style="flex: 1">Why not in-memory?</span></div><p style="margin: 0 0 0 22px; font-size: 13.5px; line-height: 1.45; color: {BODY}">Six pods each keep their own bucket, so a tenant could burst 6× the limit.</p>')
    items = [bub('Show me before and after.', plat), img, loading, carousel, plugin, details]
    return page_with(items, plat)


B({'id': 'rich-media', 'name': 'Images · carousel · plugin · details', 'custom': rich_media})


# ================================================================== 3 · file embeds: PDF, video, audio, long code
def rich_embeds(plat):
    pdf = C(plat, row(fi('doc', 18, CO), 'rfc-rate-limits.pdf', '12 pages · 1.4 MB', f'<span style="font-size: 12.5px; font-weight: 600; color: {INK}">Open Preview</span>')
            + f'<div style="display: flex; gap: 6px">{"".join(f"<span style=\"width: 52px; height: 60px; border-radius: 6px; background: #F7F8FA; flex: none; padding: 8px 6px; box-sizing: border-box; display: flex; flex-direction: column; gap: 4px\">{chr(10).join(f'<span style=\"height: 3px; border-radius: 2px; background: #C9CCD2; width: {w}%\"></span>' for w in (80, 95, 70, 90))}</span>" for _ in range(4))}</div>', pad='12px')
    video = C(plat, f'<div style="position: relative; height: 120px; border-radius: 12px; background: linear-gradient(135deg, #1A2033, #0B0C10); display: flex; align-items: center; justify-content: center"><span style="width: 46px; height: 46px; border-radius: 23px; {glass(th, True)}; display: flex; align-items: center; justify-content: center">{fi("play", 20, INK)}</span><span style="position: absolute; left: 10px; bottom: 8px; {MONO}; font-size: 11.5px">0:00 / 0:42</span><span style="position: absolute; right: 10px; bottom: 8px; font-size: 11.5px; color: {SEC}">browser-recording.webm</span></div>', pad='8px')
    audio = C(plat, f'<div style="display: flex; align-items: center; gap: 10px"><span style="width: 36px; height: 36px; border-radius: 18px; background: {t["cta_bg"]}; display: flex; align-items: center; justify-content: center; flex: none">{fi("play", 16, t["cta_fg"])}</span><div style="flex: 1; display: flex; align-items: center; gap: 2px; height: 26px">{"".join(f"<span style=\"flex: 1; height: {h}px; border-radius: 1px; background: {INK if i < 14 else t['muted']}\"></span>" for i, h in enumerate([6,10,16,22,14,8,18,24,12,6,10,20,16,8,12,18,10,6,14,20,12,8,6,10]))}</div><span style="{MONO}; font-size: 11.5px; color: {SEC}">0:12</span></div><span style="font-size: 12px; color: {SEC}">standup-notes.m4a</span>')
    code = C(plat, f'''<div style="display: flex; align-items: center; gap: 8px; font-size: 12.5px">{lang('go', 14, th)}<span style="flex: 1; {MONO}">internal/middleware/ratelimit.go</span><span style="color: {SEC}; white-space: nowrap">Copy path</span></div>
      <pre style="margin: 0; {MONO}; font-size: 11.5px; line-height: 1.5; color: {BODY}; background: {t['code']}; border-radius: 10px; padding: 8px 10px">package middleware

import "net/http"</pre><div style="display: flex; justify-content: space-between; font-size: 12px; color: {SEC}"><span>Showing 1–120 of 1,840 lines</span><span style="font-weight: 600; color: {INK}">Load more (+2 MB)</span></div>''')
    items = [pdf, video, audio, code]
    return page_with(items, plat)


B({'id': 'rich-embeds', 'name': 'PDF · video · audio · file preview', 'custom': rich_embeds})


# ================================================================== 4 · tool steps (what the agent did)
def steps_tools(plat):
    thought = C(plat, row(ic('sparkle', 15, SEC) if 'sparkle' in S else fi('sparkle', 15, SEC), 'Thought for 12s', '', chev('d')), pad=RPAD[plat])
    evidence = C(plat, row(fi('search', 15, SEC) if 'search' in F else ic('search', 15, SEC), 'Explored 6 files · 2 searches', 'router/ · middleware/ · config/', chev('d')), pad=RPAD[plat])
    edited = C(plat, row(lang('go', 16, th), 'Edited ratelimit.go', 'internal/middleware/', f'<span style="{MONO}; font-size: 12px"><span style="color: {EMt}">+96</span> <span style="color: {COt}">−4</span></span>'), pad=RPAD[plat])
    term = C(plat, f'''<div style="display: flex; align-items: center; gap: 8px">{fi('terminal', 15, SEC)}<span style="flex: 1; {MONO}; font-size: 12.5px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">go test -race ./internal/...</span><span style="font-size: 12px; color: {EMt}; font-weight: 600">exit 0</span></div>
      <pre style="margin: 0; {MONO}; font-size: 11.5px; line-height: 1.5; color: {SEC}; background: {t['code']}; border-radius: 10px; padding: 8px 10px">ok   ledger/internal/middleware  1.284s
ok   ledger/internal/router      0.912s
PASS  42 tests</pre><div style="display: flex; gap: 14px; font-size: 12px; font-weight: 600; color: {SEC}"><span>Expand command</span><span>Full screen</span><span>Copy</span></div>''')
    mcp = C(plat, row(lead(('badge', 'cyan', 'puzzle'), plat), 'metrics · query_metrics', 'p99 latency · last 1h', f'<span style="font-size: 12px; color: {EMt}; font-weight: 600">Done</span>'), pad=RPAD[plat])
    browser = C(plat, row(lead(('badge', 'emerald', 'globe'), plat), 'Read web page', 'redis.io/docs/latest/develop/use/patterns', chev('r')), pad=RPAD[plat])
    items = [P('Tracking down where to hook the limiter.', plat), thought, evidence, edited, term, mcp, browser]
    return page_with(items, plat, 'running')


B({'id': 'steps-tools', 'name': 'Steps · tools & edits', 'custom': steps_tools})


# ================================================================== 5 · plan, workflow, subagents
def steps_plan(plat):
    steps = [('done', 'Read router and middleware'), ('done', 'Add token bucket + Redis store'), ('done', 'Wire into POST /transfers'), ('done', 'Table-driven tests with -race'),
             ('run', 'Load test at 2000 rps'), ('todo', 'Write PR description'), ('todo', 'Open PR')]
    mark_ = {'done': ic('check', 14, EM, 2.8), 'run': arc(th, 13), 'todo': f'<span style="width: 10px; height: 10px; border-radius: 5px; border: 1.5px solid {t["muted"]}"></span>'}
    # Progress lives only in the status strip; the plan card is the list itself (no second bar / count).
    plan = C(plat, f'<div style="display: flex; justify-content: space-between; align-items: center"><span style="font-size: 14px; font-weight: 700">Plan</span><a href="v2-{"ios" if plat == "ios" else "and"}-artifacts.dc.html" style="font-size: 12.5px; font-weight: 600; color: {SEC}; text-decoration: none">Open</a></div>'
             + ''.join(f'<div style="display: flex; align-items: center; gap: 10px; font-size: 13.5px; {"font-weight: 600;" if k == "run" else ""} color: {INK if k != "todo" else SEC}"><span style="width: 16px; display: flex; justify-content: center">{mark_[k]}</span>{s_}</div>' for k, s_ in steps))
    wf = C(plat, row(lead(('badge', 'blue', 'sparkle'), plat), 'Dynamic Workflow · Verify', 'Python orchestrator · phase 3 of 4', f'<span style="font-size: 12px; color: {SEC}">Inspect</span>'), pad=RPAD[plat])
    sub = C(plat, row(lead(('badge', 'violet', 'people'), plat), 'Subagent · load-test', 'Running vegeta · 0:42', arc(th, 13)), pad=RPAD[plat])
    swarm = C(plat, row(lead(('badge', 'blue', 'people'), plat), 'Agent Swarm · rate limiter', '3 agents · 2 done · 1 running', arc(th, 13)), pad=RPAD[plat])
    items = [P('Load test is next. Here’s the plan:', plat), plan, wf, sub, swarm]
    return page_with(items, plat, 'running')


B({'id': 'steps-plan', 'name': 'Steps · plan · workflow · subagents', 'custom': steps_plan})


# ================================================================== 6 · other permission asks (same dock, different subject)
def ask_card(plat, glyph, tone_, title, subject, allow='Allow'):
    # Two choices only: Deny · Allow (= this time). Scoped options from the code ("always in this conversation",
    # "always", "No + tell the agent") live behind a tap on the card, never as a third inline button.
    ios = plat == 'ios'
    btns = btn('Deny', 'tonal', plat, h=40, fs=14, w=96) + btn(allow, 'mono', plat, h=40, fs=14, grow=True)
    return C(plat, f'''<div style="display: flex; align-items: center; gap: {12 if ios else 16}px">{lead(('badge', tone_, glyph), plat)}<span style="flex: 1; min-width: 0; display: flex; flex-direction: column"><span style="font-size: 14px; font-weight: 600">{title}</span><span style="font-size: 12px; color: {SEC}; {MONO}; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{subject}</span></span>{chev()}</div>
      <div style="display: flex; gap: 8px">{btns}</div>''', pad=('14px 16px' if ios else '16px'), extra='gap: 12px;')


def steps_asks(plat):
    items = [P('Every ask has the same two choices. Tap a card for “always allow”.', plat),
             ask_card(plat, 'globe', 'emerald', 'Allow browser action on redis.io?', 'click "Accept cookies"'),
             ask_card(plat, 'link', 'blue', 'Allow fetching this URL?', 'https://raw.githubusercontent.com/…/limits.yaml'),
             ask_card(plat, 'puzzle', 'cyan', 'Allow metrics tool action?', 'create_monitor · p99 > 5 ms'),
             C(plat, row(fi('laptop', 16, SEC), 'Approve on Desktop', 'This phone can’t show this request. Open it on your computer.', ''), pad=RPAD[plat]),
             C(plat, row(ic('check', 15, EM, 2.6), 'Command approved', 'vegeta attack -rate=2000/s · by you, 2m ago', ''), pad=RPAD[plat])]
    return page_with(items, plat)


B({'id': 'steps-asks', 'name': 'Steps · other permission asks', 'custom': steps_asks})


# ================================================================== 7 · message states & actions
def steps_messages(plat):
    prompt = f'''<div style="align-self: flex-end; max-width: 300px; display: flex; flex-direction: column; align-items: flex-end; gap: 6px">
      <div style="display: flex; gap: 6px">{''.join(f'<span style="height: 28px; padding: 0 9px; border-radius: 14px; background: rgba(255,255,255,0.08); border: 1px solid rgba(255,255,255,0.12); display: flex; align-items: center; gap: 5px; font-size: 12px; {MONO}">{ico}{n}</span>' for ico, n in [(lang('go', 13, th), 'transfers.go'), (fi('image', 13, SEC), 'p99.png')])}</div>
      {bub('Why is p99 higher for acme?', plat).replace('align-self: flex-end; ', '')}</div>'''
    failed = f'<div style="align-self: flex-end; display: flex; flex-direction: column; align-items: flex-end; gap: 4px">{bub("Also try 1500 rps.", plat).replace("align-self: flex-end; ", "opacity: 0.7; ")}<span style="font-size: 12px; color: {COt}; display: flex; align-items: center; gap: 4px">{fi("warn", 12, CO)}Send failed · host offline (retried 2×) · <b>Retry</b></span></div>'
    queued = f'<div style="align-self: flex-end; display: flex; flex-direction: column; align-items: flex-end; gap: 4px">{bub("Then open the PR.", plat).replace("align-self: flex-end; ", "opacity: 0.7; ")}<span style="font-size: 12px; color: {SEC}">Queued · Waiting for connection</span></div>'
    answer = P('acme sends 4× more requests in short bursts, so it hits the Redis round-trip more often.', plat)
    # Same order as the desktop: Copy · Fork · Good · Bad · time. No regenerate/retry here.
    def act(x, lab, on=False):
        bg = 'background: rgba(255,255,255,0.10);' if on else ''
        return f'<span role="button" aria-label="{lab}" style="width: 32px; height: 32px; border-radius: 16px; display: flex; align-items: center; justify-content: center; color: {INK if on else SEC}; {bg}">{x}</span>'
    actions = (f'<div style="display: flex; align-items: center; gap: 4px; margin-top: -4px">{act(ic("copy", 16), "Copy")}{act(ic("branch", 16), "Fork", True)}{act(ic("thumb_up", 16), "Good response")}{act(ic("thumb_down", 16), "Bad response")}'
               f'<span style="margin-left: 6px; font-size: 12.5px; color: {SEC}">24m ago</span></div>')
    menu = f'''<div role="menu" aria-label="Fork" style="align-self: flex-start; margin: -8px 0 0 28px; width: 250px; border-radius: {20 if plat == 'ios' else 14}px; padding: 6px; {glass(th, True) if plat == 'ios' else 'background: #2A2B2E; box-shadow: 0 6px 24px rgba(0,0,0,0.5);'} display: flex; flex-direction: column">
      {''.join(f'<span role="menuitem" style="display: flex; align-items: center; gap: 10px; height: 42px; padding: 0 10px; border-radius: 12px; font-size: 14.5px">{ic(g, 16)}{n}</span>' for g, n in [('folder', 'Fork in Current Folder'), ('branch', 'Fork in New Git Worktree')])}</div>'''
    err = C(plat, row(fi('warn', 16, CO), 'Model overloaded', 'The agent stopped at step 5. Nothing was lost.', f'<span style="font-size: 12.5px; font-weight: 600">Retry</span>'), pad=RPAD[plat], extra=f'border-color: {rgba(CO, 0.3)};')
    items = [prompt, answer, actions, menu, err, failed, queued]
    return page_with(items, plat)


B({'id': 'steps-messages', 'name': 'Messages · attachments · actions · failures', 'custom': steps_messages})

print('E', len(OUT_NAMES))
open(os.path.join(os.environ.get('NAMES_DIR', '.'), 'names_e.txt'), 'w').write('\n'.join(OUT_NAMES))
