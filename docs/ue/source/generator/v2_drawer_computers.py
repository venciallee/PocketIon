"""The sidebar grouped by computer: computer, project, conversation. Two columns, nothing is indented: each level has one layer
less round its icon. A folder is open or closed by itself. Synthetic text only (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_pages as P

D = T['dark']
SEC, BODY = D['sec'], D['body']
CONV = [('Rate limiter for transfers', 'run', ''), ('Fix the flaky settlement test', 'new', ''), ('Upgrade to Go 1.25', '', '1h')]
MORE = [('Webhook signatures and docs', '', '1h'), ('Load test on staging', '', '2h'), ('Verify the settlement batches', '', '3h')]
DOCS = [('Search for the handbook', '', '3h'), ('Broken links', '', 'Yesterday')]
MAC = ('laptop', 'MacBook Pro', '', True, [('ledger-svc', True, 8, {}, CONV), ('mobile-app', False, 6, {'run': 1}, [])])
MINI = ('laptop', 'Mac mini', ('coral', 'Offline'), False, [('home-lab', False, 3, {}, [])])
CLOUD = ('cloud', 'Cloud', '', True, [('docs-site', True, 2, {}, DOCS)])


def tools(glyph, plat='ios'):
    return glyph('sort', 18, 34) + glyph('folder_plus', 19, 36, 1.9, 2) if plat == 'ios' else glyph('sort', 20, 0) + glyph('folder_plus', 22, 3)


def listing(groups, th='light', plat='ios', name='Projects', title_=True):
    """The part of the sidebar under Pinned."""
    def part(title, pj, conv, computer, plus, glyph, many_):
        return (title(name, tools(glyph, plat)) if title_ else '') + ''.join(computer(*g[:5], first=not i or not groups[i - 1][3], sig=g[5] if len(g) > 5 else None) for i, g in enumerate(groups))
    return P.drawer(th, computers=groups, part=part) if plat == 'ios' else P.and_drawer(computers=groups, part=part, th=th)


def by_project(th='light'):
    def part(title, pj, conv, computer, plus, glyph, many_):
        cl = f'<span style="display: inline-flex; margin-left: 6px; vertical-align: -2px; color: {T[th]["sec"]}">{ic("cloud", 15, sw=2)}</span>'
        return (title('Projects', tools(glyph)) + pj('ledger-svc', plus, True) + ''.join(conv(*c) for c in CONV) + pj('docs-site' + cl, plus, True) + ''.join(conv(*c) for c in DOCS)
                + pj('mobile-app' + many_(6), P.signals(th, run=1) + plus) + pj('home-lab' + many_(3), plus))
    return P.drawer(th, part=part)


def scrolled(th='light'):
    """Under way in a long list: the title says which computer, the line under it which project."""
    t = T[th]
    def part(title, pj, conv, computer, plus, glyph, many_):
        return (f'<div style="position: relative; height: 262px; overflow: hidden"><div style="position: absolute; left: 0; right: 0; top: 58px">{"".join(conv(*c) for c in CONV[1:] + MORE)}</div>'
                f'<div style="position: relative; background: {t["drawer"]}; border-bottom: 1px solid {t["hair"]}">{title("MacBook Pro", tools(glyph))}{pj("ledger-svc", plus, True)}</div></div>')
    return P.drawer(th, part=part)


def before(th='light'):
    """As it is in the app today."""
    t = T[th]
    def part(title, pj, conv, computer, plus, glyph, many_):
        def proj(n, o): return (f'<div style="display: flex; align-items: center; height: 44px; padding: 0 16px 0 34px; box-sizing: border-box"><span style="width: 20px; display: flex; color: {t["sec"]}">{ic("folder", 20)}</span><span style="flex: 1; margin-left: 8px; font-size: 15px; font-weight: 600">{n}</span>{glyph("chev_d" if o else "chev_r", 15, 32, 2.2, 0 if o else 5)}{plus}</div>')
        head = lambda k, n, c, w='': (f'<div style="display: flex; align-items: center; gap: 6px; height: 28px; padding: 0 16px; box-sizing: border-box"><span style="width: 16px; display: flex; color: {tone(th, c)}">{fi(k, 16)}</span><span style="font-size: 12px; font-weight: 600; color: {t["sec"]}">{n}</span><span style="font-size: 11px; font-weight: 600; color: {tone(th, c, True)}">{w}</span></div>')
        line = lambda x: f'<div style="position: relative"><span style="position: absolute; left: 29px; top: 0; bottom: 10px; width: 1px; background: {t["hair2"]}"></span>{x}</div>'
        return (title('Projects', tools(glyph)) + head('laptop', 'MacBook Pro', 'emerald') + line(proj('ledger-svc', True) + ''.join(conv(*c) for c in CONV) + proj('mobile-app', False)) + '<div style="height: 8px"></div>'
                + head('laptop', 'Mac mini', 'coral', 'Offline') + line(proj('home-lab', False)) + '<div style="height: 8px"></div>' + head('cloud', 'Cloud', 'emerald') + line(proj('docs-site', True) + ''.join(conv(*c) for c in DOCS)))
    return P.drawer(th, part=part)


def large(th='light'):
    """Text at 200 %."""
    t = T[th]
    row = lambda icon, body, right, h: f'<div style="display: flex; align-items: center; gap: 12px; min-height: {h}px; padding: 8px 16px; box-sizing: border-box"><span style="width: 46px; display: flex; justify-content: center; flex: none; color: {t["sec"]}">{icon}</span><span style="flex: 1; min-width: 0">{body}</span>{right}</div>'
    nm = lambda s, fs, w, c=t['ink']: f'<span style="display: block; font-size: {fs}px; line-height: 1.24; font-weight: {w}; color: {c}">{s}</span>'
    ch = lambda n: f'<span style="display: flex; color: {t["sec"]}">{ic(n, 24, sw=2.2)}</span>'
    st = f'<span style="display: flex; align-items: center; gap: 8px; margin-top: 2px; font-size: 24px; line-height: 1.3; color: {t["sec"]}">{dot(tone(th, "coral"), 11)}Offline</span>'
    return (row(badge(th, 'neutral', 'laptop', 46, 38, 20), nm('MacBook Pro', 30, 600), ch('chev_d'), 64) + row(ic('folder_open', 30), nm('ledger-svc', 28, 600), ch('plus'), 56) + row('', nm('Rate limiter for transfers', 28, 400, t['body']), arc(th, 24), 56)
            + row(ic('folder', 30), nm(f'mobile-app<span style="font-weight: 400; color: {t["sec"]}"> · 6</span>', 28, 600), ch('plus'), 56) + row(f'<span style="opacity: .55; display: flex">{badge(th, "neutral", "laptop", 46, 38, 20)}</span>', nm('Mac mini · 1', 30, 600, t['sec']) + st, ch('chev_r'), 64))


def spec():
    def cell(k, see, body, th='light', plat='ios', h=None):
        t, w = T[th], 324 if plat == 'ios' else 344
        bg = t['drawer'] if plat == 'ios' else (P.A_LOW if th == 'dark' else '#FAFBFC')
        fam = '' if plat == 'ios' else 'font-family: Roboto, system-ui, sans-serif; '
        return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 14px"><span style="display: flex; flex-direction: column; gap: 4px; min-height: 82px"><span style="font-size: 15px; font-weight: 700">{k}</span><span style="font-size: 13px; line-height: 19px; color: {SEC}">{see}</span></span>'
                f'<div style="{fam}width: {w}px; {f"height: {h}px; " if h else ""}border-radius: 20px; overflow: hidden; background: {bg}; box-shadow: 0 0 0 1px {D["hair2"]}; color: {t["ink"]}; padding: 12px 0; box-sizing: border-box; font-size: 15px">{body}</div></div>')
    row = lambda *a: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(a)}</div>'
    zh = [('laptop', 'MacBook Pro', '', True, [('ledger-svc', True, 8, {}, [('给转账加限流', 'run', ''), ('修复不稳定的结算测试', 'new', ''), ('升级到 Go 1.25', '', '1 小时前')]), ('mobile-app', False, 6, {'run': 1}, [])]),
          ('laptop', 'Mac mini', ('coral', '离线'), False, [('home-lab', False, 3, {}, [])]), ('cloud', '云端', '', True, [('docs-site', True, 2, {}, [('手册站内搜索', '', '3 小时前')])])]
    states = [('laptop', 'MacBook Pro', '', False, MAC[4], {'run': 1, 'new': 2}), ('laptop', 'studio-pc', ('ring', 'Connecting'), False, [1]), ('laptop', 'build-box', ('amber', 'Delayed'), False, [1, 2]), MINI, ('cloud', 'Cloud', '', False, [1], {'ask': 1})]
    one = row(cell('Before', 'Three left edges and a line before a name. The computer is smaller and greyer than what is in it, and green only says that nothing is wrong.', before()),
              cell('Now', 'Two columns, those of New conversation and Settings. Badge, folder, nothing: each level has one layer less.', listing([MAC, MINI, CLOUD])),
              cell('Only one', 'The same when there is only one. It says where things run.', listing([('cloud', 'Cloud', '', True, [('docs-site', True, 5, {}, CONV[:2] + DOCS), ('handbook', False, 4, {}, [])])])),
              cell('Dark', '', listing([MAC, MINI, CLOUD], 'dark'), 'dark'),
              cell('Grouped by project', 'No computers, the same folders. A project in the cloud has a small cloud after its name.', by_project()))
    two = row(cell('Folded, not online', 'Folded: how many projects, and what waits in them. Online says nothing; anything else has the mark and the word of the computer’s capsule.', listing(states)),
              cell('Further down', 'The title says which computer you are in, the line under it which project.', scrolled()),
              cell('Chinese', '', listing(zh)), cell('Text at 200 %', 'Names wrap. The word goes under the name.', large()),
              cell('A long name', 'Is cut at its end. The word and the marks never are.', listing([('laptop', 'Studio workstation on the second floor', ('coral', 'Offline'), True, [('payments-reconciliation-service', True, 8, {}, [CONV[2]]), ('customer-notification-templates', False, 12, {'ask': 1, 'new': 2}, [])])])))
    th_ = lambda s_, w: f'<th style="text-align: left; width: {w}; padding: 8px 12px 8px 0; font-size: 12px; font-weight: 600; color: {SEC}; border-bottom: 1px solid {D["hair2"]}">{s_}</th>'
    td_ = lambda s_, b: f'<td style="padding: 9px 12px 9px 0; font-size: 13px; line-height: 1.45; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600" if b else "color: " + BODY}">{s_}</td>'
    table = lambda heads, ws, rows: '<table style="border-collapse: collapse; width: 100%"><tr>' + ''.join(th_(c, w) for c, w in zip(heads, ws)) + '</tr>' + ''.join('<tr>' + ''.join(td_(c, i == 0) for i, c in enumerate(x)) + '</tr>' for x in rows) + '</table>'
    levels = table(('', 'Icon', 'Name', 'High', 'At the right'), ('14%', '31%', '23%', '9%', '23%'), [
        ('Computer', 'Filled laptop or cloud, in the neutral badge of Settings; Android: without a badge, 22', '16 semibold · 16 medium', '52 · 56', 'A word if it isn’t online, chevron'),
        ('Project', 'Line folder 20 · 22, open or closed', '15 semibold · 16 medium', '44 · 48', 'New conversation'),
        ('Conversation', 'None', '15 · 16', '44 · 48', 'Its mark, or when')])
    rules = [('Columns', 'Icons round 33 · 40, names at 62 · 64, the right edge at 16 · 28. An open computer has 12 under it, a folded one nothing. No lines.'),
             ('A tap', 'On a computer or a project folds it. A computer has a chevron; a folder is open or closed, so it needs none. Both are remembered.'),
             ('Order', 'Your computers as in the list of computers, then Cloud.'),
             ('Not online', 'Name and badge step back. Its projects are still there and open, with what the phone has stored.'),
             ('Motion', 'The folder cross-fades to open, 150 ms. The chevron turns. The rows come as today. Reduce Motion: only fades.'),
             ('Marks', 'A ring that turns works, a word waits, a dot is for you: v2-ds-home-lists, When a computer is away.'), ('Read aloud', '“MacBook Pro, 2 projects, expanded”. “mobile-app, 6 conversations, 1 running, collapsed”. The status last, when there is one.')]
    lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 11px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.5"><span style="width: 110px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)
    hd = lambda s_: f'<div style="font-size: 20px; font-weight: 700; padding-bottom: 12px">{s_}</div>'
    droid = f'<div style="display: flex; gap: 32px">{cell("Android", "Material’s drawer: names at 64.", listing([MAC, MINI, CLOUD], "dark", "and"), "dark", "and")}{cell("Android, light", "", listing([MAC, MINI, CLOUD], "light", "and"), "light", "and")}</div>'
    return f'''
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 44px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Computers and folders in the sidebar</h1>
  <span style="font-size: 15px; color: {SEC}">Computer, project, conversation. The icon says which level it is, not the distance from the edge.</span></div>
  {one}{two}
  <div style="display: flex; gap: 56px; align-items: flex-start">{droid}<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 32px"><div>{hd("Three levels")}{levels}</div><div>{hd("Rules")}{lst}</div></div></div>
</div>'''


if __name__ == '__main__':
    page('v2-ds-drawer-computers', 'PocketIon · Computers and folders in the sidebar', spec(), 1816, 2292, 'dark', bg='#0B0C0E')
    print('drawer computers ok')
