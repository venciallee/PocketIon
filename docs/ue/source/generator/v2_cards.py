"""What a finished turn made for you: a card for each thing between the answer and its actions, the changed files last.

The surface, the row and the button of a reply (v2_chat_kit): a card is one file row with its button. Three kinds, one look:
a document, a page, a link. All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2spec import UE
import contextlib, io
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A
    import v2_changes as X
    import v2_chat_type as CT
from v2_chat_kit import Chat, flow, gap

W, H, AW, AH = X.W, X.H, X.AW, X.AH
D = T['dark']
F, P_, C_ = UE['words']['fixed'], UE['words']['patterns'], UE['words']['counts']
w = lambda key, zh=False: F[key][1 if zh else 0]
pr = lambda n, zh=False: P_['pullRequest'][1 if zh else 0].replace('{what}', f'#{n}')


def waits(k, zh=False):
    return f'{"草稿" if zh else "Draft"} · <span style="color: {tone(k.th, "amber", True)}">{w("needsReview", zh)}</span>'


# ---------------------------------------------------------------- the three kinds
def plan(k, state='waits', zh=False, **o):
    name = w('implementationPlan', zh)
    if state == 'waits':
        return k.card('doc', name, waits(k, zh), w('proceed', zh), solid=True, opens=True, **o)
    if state == 'busy':
        return k.card('doc', name, waits(k, zh), w('proceed', zh), solid=True, opens=True, busy=True, **o)
    sub = {'gone': f'v2 · {w("proceeded", zh)}', 'offline': P_['isOffline'][1 if zh else 0].replace('{what}', 'MacBook Pro'),
           'plain': 'v2 · 每个租户一个令牌桶' if zh else 'v2 · One bucket for each tenant'}[state]
    return k.card('doc', name, sub, w('open', zh), **o)


def walk(k, zh=False, **o):
    return k.card('doc', w('walkthroughFile', zh), 'v1 · 测试、压测和一段录屏' if zh else 'v1 · Tests, load test, a recording', w('open', zh), **o)


def web(k, zh=False, named=True, **o):
    return k.card('globe', ('延迟报告' if zh else 'Latency report') if named else 'dashboard.html', 'reports/latency.html' if named else w('htmlPage', zh), w('open', zh), **o)


def pull(k, name, state='open', zh=False, where='acme/pocketion #42', **o):
    """A pull request: its name; where it is, in the colour of its glyph, and whose it is. Not known yet: grey, and no word for it."""
    if not state:
        return k.card(('pr_open', k.t['sec']), name, where, w('open', zh), **o)
    tn, key = PR_TONE[state]
    grey = tn == 'neutral'
    word = w(key, zh) if grey else f'<span style="color: {tone(k.th, tn, True)}">{w(key, zh)}</span>'
    return k.card(('pr_' + state, k.t['sec'] if grey else tone(k.th, tn, True)), name, f'{word} · {where}', w('open', zh), **o)


def link(k, zh=False, state='open', **o):
    return pull(k, '按租户限流' if zh else 'Rate limits per tenant', state, zh, **o)


def more(k, n, zh=False):
    """Past the third: one line, and all of them in Artifacts."""
    h = 52 if k.plat == 'ios' else 56
    return k.box(f'<div style="display: flex; align-items: center; justify-content: space-between; height: {h}px; padding: 0 16px; font-size: {k.z["ws"]}px; font-weight: {600 if k.plat == "ios" else 500}; color: {k.t["ink"]}">{C_["more"][2 if zh else 1].replace("{n}", str(n))}{ic("chev_r", 12, k.t["muted"], 2.4)}</div>')


files = lambda k, zh=False, **o: X.card(k, zh=zh, **o)


# ---------------------------------------------------------------- in a conversation
def all_of_it(k):
    return (k.bubble('Limit requests per tenant, test it under load, open a PR') + k.work('Worked for 18m 5s · 21 edits, 14 commands')
            + flow(k.p('Each tenant has its own bucket now. Under 2,000 requests a second p99 stays at 3.1 ms. The pull request is open; CI is still running.'),
                   k.stack(walk(k), web(k), link(k), files(k))) + k.actions())


def a_plan(k):
    c = k.c
    return (k.bubble('I want limits per tenant. Plan it first') + k.work('Worked for 3m 10s · 11 files read')
            + flow(k.p('The plan is ready, nothing is changed yet. Two things I chose, tell me if you see them differently:'),
                   k.ul('When Redis is down, requests pass', f'Limits live in {c("config/limits.yaml")}, not in the database'), plan(k)) + k.actions('now'))


def screen(plat, th, what, title):
    x = what(Chat(th, plat))
    if plat == 'ios':
        return CT.ios_screen(th, x, title=title)
    with X.android(th):
        return CT.and_screen(x, title=title)


# ---------------------------------------------------------------- spec
def spec():
    i, a, il, al = Chat('light', 'ios'), Chat('dark', 'and'), Chat('dark', 'ios'), Chat('light', 'and')
    ic_ = lambda t_, s_, x, k=i, wd=390: X.cell(t_, s_, x, k, wd)
    ac = lambda t_, s_, x, k=a, wd=412: X.cell(t_, s_, x, k, wd)
    grid = lambda *c: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(c)}</div>'
    sec = lambda x, y='': f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">{x}</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">{y}</p></div>'
    said = lambda k, zh=False: k.p('每个租户现在有自己的令牌桶。' if zh else 'Each tenant has its own bucket now.') + gap(16)
    kinds = grid(ic_('A document', 'A plan, a walkthrough, a PDF. Name, then what Artifacts says under it.', walk(i)),
                 ic_('A plan that waits', 'The one solid button. The arrow says that the card opens the plan, the button doesn’t.', plan(i)),
                 ic_('A page', 'Its title and where it is. Without a title: its file, and “HTML page”.', web(i) + gap(8) + web(i, named=False)),
                 ic_('A link', 'A pull request says where it is. Any other link has the globe and its site.', link(i) + gap(8) + i.card('globe', 'Token bucket, explained', 'example.com')))
    order = grid(ic_('Everything at once', 'What waits for you, documents, pages, links. The changed files are always last.', said(i) + i.stack(plan(i), web(i), link(i), files(i)) + i.actions('now')),
                 ic_('The list open', 'Only the changed files open in place. The cards stay above it.', said(i) + i.stack(web(i), link(i), files(i, files=X.FILES)) + i.actions('now')),
                 ic_('More than three', 'Three, then the rest in Artifacts. What waits for you is never in the rest.', said(i) + i.stack(plan(i), walk(i), web(i), more(i, 2), files(i)) + i.actions('now')),
                 ic_('Dark', 'The only colours are the state and the numbers.', said(il) + il.stack(plan(il), web(il), link(il), files(il)) + il.actions('now'), il))
    states = grid(ic_('1 · It waits', 'Proceed starts the work at once. To change the plan you write in the composer.', plan(i)),
                  ic_('2 · On its way', 'From 300 ms on the ring takes the word’s place. The button keeps its size.', plan(i, 'busy')),
                  ic_('3 · After that', 'The card stays where it is. What the agent does now comes under it.', plan(i, 'gone')),
                  ic_('The computer is offline', 'You can read it. Proceed is back when the computer is.', plan(i, 'offline')))
    prs = grid(ic_('Open', 'Waits to be merged.', pull(i, 'Rate limits per tenant')), ic_('Merged', 'It is in. From here on nothing changes, and nobody asks again.', pull(i, 'Rate limits per tenant', 'merged')),
               ic_('Draft', 'The way in is still dotted.', pull(i, 'Rate limits per tenant', 'draft')), ic_('Closed', 'Closed without a merge.', pull(i, 'Rate limits per tenant', 'closed')))
    prs2 = grid(ic_('Not known yet', 'Offline, or a repository the phone can’t see. Grey, and no word: never green by guess.', pull(i, 'Rate limits per tenant', None)),
                ic_('Its name isn’t known', 'Then its number is the name, and stands there once.', pull(i, 'Pull request #42', where='acme/pocketion')),
                ic_('Dark', 'The same four.', gap(8).join(pull(il, n, st, where=f'acme/pocketion #{x}') for n, st, x in (('Rate limits per tenant', 'open', 42), ('Retry with a delay', 'merged', 41), ('Limits in the config', 'draft', 40), ('One bucket for all', 'closed', 38))), il),
                ic_('Chinese', '已提交, 已合入, 草稿, 已关闭.', gap(8).join(pull(i, n, st, True, f'acme/pocketion #{x}') for n, st, x in (('按租户限流', 'open', 42), ('失败后延迟重试', 'merged', 41), ('把限额写进配置', 'draft', 40), ('所有人共用一个桶', 'closed', 38)))))
    room = grid(ic_('320 wide', 'Less than 144 is left for the words: the button goes under them, beside the second line if both fit.', i.stack(plan(i, under='own'), web(i, under='sub'), link(i, under='own'), files(i, two=True)), i, 320),
                ic_('Long names, 390 wide', 'A name takes a second line, then it is cut. A path is shortened in the middle, any other second line at its end.',
                    i.stack(pull(i, 'feat(api): limit requests per tenant and tell clients when to retry'), i.card('globe', 'Latency report', 'services/…/2026-12-30.html'), i.card('doc', 'Implementation plan for limits per tenant, second round', waits(i), F['proceed'][0], solid=True, opens=True))),
                ic_('Text at 200 %', 'Always under the words. Three lines for a name, nothing else is cut.', i.stack(plan(i, under='own', big=True), link(i, under='own', big=True), files(i, big=True))),
                ic_('Chinese', 'The name of a file and of a site stays as it is.', said(i, True) + i.stack(plan(i, zh=True), web(i, zh=True), link(i, zh=True), files(i, zh=True)) + i.actions('刚刚')))
    droid = grid(ac('Android', 'The tonal surface, corner 12, rows of 64, button 40.', said(a) + a.stack(plan(a), web(a), link(a), files(a)) + a.actions('now')),
                 ac('Android, light', 'The surface is one step darker than the page.', said(al) + al.stack(plan(al), web(al), link(al), files(al)) + al.actions('now'), al),
                 ac('360 wide', 'A small Android phone. The words still have their 144, so every button stays at the right.', a.stack(plan(a), web(a), link(a), files(a)), a, 360),
                 ac('Text at 200 %', 'As on iPhone.', a.stack(plan(a, under='own', big=True), web(a, under='own', big=True), files(a, big=True))))
    tr = lambda c, h=False: '<div style="display: flex; gap: 24px; padding: 10px 0; border-top: 1px solid ' + D['hair'] + '; font-size: 13px; line-height: 19px">' + ''.join(f'<span style="{"width: 160px; flex: none; font-weight: 600" if not n else "width: 112px; flex: none; white-space: nowrap" if n < len(c) - 1 else "flex: 1"}; color: {D["sec"] if h else D["ink"] if not n else D["body"]}">{x}</span>' for n, x in enumerate(c)) + '</div>'
    tab = lambda t_, r: f'<div style="flex: 1 1 0; min-width: 0"><h2 style="margin: 0 0 10px; font-size: 20px; line-height: 26px; font-weight: 700">{t_}</h2>{"".join(tr(x, h=not x[0]) for x in r)}</div>'
    s = lambda g, n: ' · '.join(str(x) for x in UE['size'][g][n][1:3])
    sizes = [('', 'iPhone, Android', ''), ('Between', '16, 8, 8', 'Under the answer, between two cards (Cards.between), above the actions'),
             ('A card', '60 · 64', 'At least. The file row of a reply on its own surface, Corner.reply, no border. 16 at the sides, 10 above and below'),
             ('Glyph', '20', 'In 24, grey: document, globe. A pull request has a glyph for each state, in its colour, 2 thick. Else colour only for the state in the second line'),
             ('Words', '17, 13 · 16, 12', f'Name in ink, up to two lines. Second line muted, one line; a state in it is never cut. At least {UE["size"]["cards"]["words"][1]} wide beside the button (Cards.words), more with larger text'),
             ('Button', s('button', 'row'), 'Button.row, the tonal fill of Review. Proceed is the page’s solid button, ink with the canvas’s colour. To touch 44 · 48'),
             ('How many', '3', 'Limit.cards, then “2 more”. The changed files don’t count')]
    what = [('Gets a card', 'An artifact this turn wrote or changed that is meant for you (userFacing): a document, a page, a link. One card each, the newest version'),
            ('Gets none', 'What the answer shows already: a page that runs in it, a file row. A name or a link in a sentence doesn’t count. Pictures, videos and sounds stand in the answer, the to-do list opens with the work'),
            ('A file of the project', 'Is in the changed files, also when it is a page'),
            ('Order', 'What waits for you, documents, pages, links, each in the order they were made. Then the changed files'),
            ('Where a pull request is', 'GitHub is asked when the card comes into view and when you come back to the app, once for all cards of the same one. Until it answers: grey. Then glyph and word cross-fade in 200 ms. Artifacts has the same glyph, in its badge'),
            ('When', 'With the changed files: the turn has ended or stopped for your word. Not known, failed: nothing. A card that comes late takes its place and moves nothing that is being read')]
    taps = [('A card', 'Opens it: the plan’s page, the page over the whole screen, the document, the link where links open. The whole card is one button, “Open” is its sign'),
            ('Proceed', 'The agent starts, with the comments you left. No question before it. It fails like Allow: Proceed comes back, with the reason'),
            ('Who has Proceed', 'Only the newest version of a plan that waits. No panel over the composer for it. An older card says Open'),
            ('Read aloud', '“Latency report, reports/latency.html, button”. A plan has two stops: “Implementation plan, Draft, Needs review, button” and “Proceed, button”'),
            ('Motion', 'They come together with a fade of 200 ms. The plan’s second line and its button cross-fade in 200 ms. Nothing slides')]
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 32px"><div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">What a turn made</h1>'
            f'<span style="font-size: 15px; color: {D["sec"]}">A card for each thing it made for you, then the files it changed. One surface, one row, one button.</span></div>'
            f'{sec("Three kinds", "The glyph and the second line say what it is. The place of everything is the same.")}{kinds}{sec("Their order", "8 between them. What needs your word is first, what you can check later is last.")}{order}'
            f'{sec("A plan", "The only card with an answer of its own.")}{states}{sec("A pull request", "Where it is: a shape, a colour and a word. The shapes are those of git, the colours those of GitHub.")}{prs}{prs2}{sec("Less room")}{room}{sec("Android")}{droid}'
            f'<div style="display: flex">{tab("Sizes", sizes)}</div><div style="display: flex; gap: 48px">{tab("What gets a card", what)}{tab("What a tap does", taps)}</div></div>')


if __name__ == '__main__':
    for th in ('dark', 'light'):
        sx = '' if th == 'dark' else '-light'
        for name, title, what, bar in (('chat-cards', 'What a turn made', all_of_it, 'Limits per tenant'), ('chat-plan', 'A plan that waits', a_plan, 'Limits per tenant')):
            page(f'v2-ios-{name}{sx}', f'PocketIon · {title}', screen('ios', th, what, bar), W, H, th)
            page(f'v2-and-{name}{sx}', f'PocketIon · Android · {title}', screen('and', th, what, bar), AW, AH, th, family=A.ROBOTO, font_size=16)
    page('v2-ds-turn-cards', 'PocketIon · What a turn made', spec(), 1816, 4466, 'dark', bg='#0B0C0E')
    print('cards ok')
