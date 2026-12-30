"""Sync to NotebookLM: a conversation becomes a source in your notebook. One sheet, out of the way in three taps.

Everything is a part we have: the sheet (v2_popups), its rows, the system's menu, the text of a reply (v2_chat_kit).
The words come from ue-spec.json. What Google's API can and can't do is on the spec board, with the pages it was read on.
The boards with several phones show what happens once or goes by; what is seen every day has a board for each theme.
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
from v2spec import UE
import contextlib, io, re
with contextlib.redirect_stdout(io.StringIO()):
    import v2_android as A
    import v2_changes as X
    import v2_chat_type as CT
    import v2_ios as I
    import v2_menus as M
    import v2_pages as P
    import v2_popups as Q
from v2_chat_kit import Chat, flow, gap

W, H, AW, AH = X.W, X.H, X.AW, X.AH
D = T['dark']
FX, PT, CN = UE['words']['fixed'], UE['words']['patterns'], UE['words']['counts']
w = lambda k, zh=False: FX[k][1 if zh else 0]
wp = lambda k, what, zh=False: PT[k][1 if zh else 0].replace('{what}', what)
wc = lambda k, n, zh=False: CN[k][2 if zh else 0 if n == 1 else 1].replace('{n}', str(n))
APP = w('notebookApp')
TURNS = lambda zh: f'{wc("turns", 24, zh)} · {w("toolOutputLeftOut", zh)}'
BOOK = {False: 'AI Systems Study', True: 'AI 系统学习'}
S.setdefault('chev_ud', '<path d="m8 9.5 4-4 4 4M8 14.5l4 4 4-4"/>')
go = 'v2-ios-notebooklm-%s.dc.html'


# ================================================================ the conversation behind it
def talk(k):
    return (k.bubble('Why does a KV cache make a model answer faster?') + k.work('Worked for 48s · 3 searches')
            + flow(k.p('Each new token needs the keys and values of all tokens before it. Without a cache they are computed again at every step.'),
                   k.ul('The work for a step grows with the length, not with its square', 'The price is memory: it grows with every token'),
                   k.stack(k.card('doc', 'KV cache, step by step', 'v2 · With a worked example'), k.card('globe', 'Attention, explained', 'example.com'))) + k.actions())


def ios_talk(th, toast=''):
    return CT.ios_screen(th, talk(Chat(th, 'ios')), title='KV cache, explained').replace('ledger-svc', 'ml-notes') + toast


def and_talk(th):
    with X.android(th):
        return CT.and_screen(talk(Chat(th, 'and')), title='KV cache, explained').replace('ledger-svc', 'ml-notes')


# ================================================================ iPhone
def sheet(th, head, body, at='fit', foot='', h=0):
    x = Q.sheet(th, head, body, at, foot, bg='chat', label=wp('syncTo', APP), h=h)
    b = P.chat(th, False)
    assert b in x
    return x.replace(b, ios_talk(th))


solid = lambda th, s, off=False: cta(th, s, 'mono', h=50, fs=17, full=True, extra='opacity: .38;' if off else '')
quiet = lambda th, s: cta(th, s, 'text', h=44, fs=15, full=True, extra=f'color: {T[th]["sec"]};')
tonal = lambda th, s, h=50, full=True: (f'<button style="{"width: 100%;" if full else ""} height: {h}px; padding: 0 16px; border-radius: {h // 2}px; display: flex; align-items: center; justify-content: center; gap: 8px; flex: none; font-size: {17 if h > 40 else 15}px; font-weight: 600; white-space: nowrap; '
                                    f'color: {T[th]["ink"]}; background: {rgba(T[th]["ink"], 0.08 if th == "light" else 0.12)}">{s}</button>')
foot2 = lambda a, b: f'<div style="display: flex; flex-direction: column; gap: 4px">{a}{b}</div>'
say = lambda th, x: P.note(th, x)
sp = lambda x, n=20: f'<div style="padding-top: {n}px">{x}</div>'
sw = lambda th, on, i: ios_switch(on, i)


def state(th, glyph, tn, title, why, btn='', plat='ios'):
    """Why it stands still, where it stands still: a mark, what is, what to do. One box, no red surface."""
    t, ios = T[th], plat == 'ios'
    fs, f2 = (17, 15) if ios else (16, 14)
    face = (lg_card(th) + '; border-radius: 22px') if ios else f'background: {Q.A_SEG}; border-radius: 20px'
    return (f'<div role="alert" style="{face}; padding: 16px; box-sizing: border-box; display: flex; gap: 12px"><span style="flex: none; width: 24px; height: 22px; display: flex; align-items: center; justify-content: center">{fi(glyph, 20, tone(th, tn))}</span>'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 4px"><span style="font-size: {fs}px; line-height: 22px; font-weight: {600 if ios else 500}">{title}</span><span style="font-size: {f2}px; line-height: 20px; color: {t["sec"]}">{why}</span>{btn}</span></div>')


# ---------------------------------------------------------------- 1 the first time
def facts(th, zh=False, plat='ios'):
    t, ios = T[th], plat == 'ios'
    one = lambda g, a, b: (f'<div style="display: flex; align-items: flex-start; gap: {12 if ios else 16}px; padding: 12px 16px{"" if ios else "; background: " + Q.A_SEG}"><span style="flex: none; width: 24px; height: 22px; display: flex; align-items: center; justify-content: center">{fi(g, 20, t["sec"])}</span>'
                           f'<span style="flex: 1; min-width: 0"><span style="display: block; font-size: 16px; line-height: {21 if ios else 24}px; font-weight: {600 if ios else 400}">{w(a, zh)}</span><span style="display: block; font-size: {13 if ios else 14}px; line-height: {18 if ios else 20}px; color: {t["sec"]}">{w(b, zh)}</span></span></div>')
    rows = [one('eye', 'onlyNotebooks', 'onlyNotebooksWhy'), one('lock', 'signInStaysHere', 'signInStaysHereWhy'), one('people', 'personalAccount', 'personalAccountWhy')]
    return P.box(th, rows, inset=52, glassy=True) if ios else P.a_card(rows)


def hello(th, zh=False, plat='ios'):
    t, ios = T[th], plat == 'ios'
    a, b = (('font-size: 22px; line-height: 28px; font-weight: 700', 'font-size: 15px; line-height: 20px') if ios else ('font-size: 24px; line-height: 32px; font-weight: 400', 'font-size: 14px; line-height: 20px'))
    return f'<div style="display: flex; flex-direction: column; gap: 8px; padding-bottom: 20px; text-align: {"center" if ios else "left"}"><span style="{a}">{w("connectGoogleTitle", zh)}</span><span style="{b}; color: {t["sec"]}">{w("connectGoogleWhy", zh)}</span></div>'


def connect(th, zh=False):
    foot = f'<div style="display: flex; flex-direction: column; gap: 4px">{solid(th, w("connectGoogle", zh))}{quiet(th, w("sharePdfInstead", zh))}</div>'
    name = f'<p style="margin: 12px 0 0; text-align: center; font-size: 13px; line-height: 18px; color: {T[th]["sec"]}">{w("notebookRenamed", zh)}</p>'
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), hello(th, zh) + facts(th, zh) + name, 'fit', foot, h=572)


# ---------------------------------------------------------------- 2 the sheet
KINDS = [('studyNotes', 'studyNotesWhy'), ('summaryFormat', 'summaryWhy'), ('documentFormat', 'documentWhy'), ('blogPost', 'blogPostWhy')]
UPDOWN = lambda th, n=16: f'<span style="display: flex; color: {T[th]["muted"]}">{ic("chev_ud", n, T[th]["muted"], 2.2)}</span>'


def choice(th, title, why, value):
    """A row that opens the system's menu in place: its value and two small arrows."""
    v = f'<span style="display: flex; align-items: center; gap: 6px; font-size: 16px; color: {T[th]["sec"]}; white-space: nowrap">{value}{UPDOWN(th)}</span>'
    return f'<button aria-haspopup="menu" style="display: block; width: 100%; text-align: left">{P.row(th, "", title, why, arrow=False, trail=v)}</button>'


PAGES_ = {False: 'kv-cache.md, architecture.png, latency.html', True: 'kv-cache.md, architecture.png, latency.html'}


def include(th, zh, again=False):
    first = (P.row(th, '', w('thisConversation', zh), TURNS(zh), arrow=False, trail=sw(th, True, 'c')))
    rows = [first]
    if again:
        rows.append(P.row(th, '', w('onlyNew', zh), wc('newTurns', 6, zh), arrow=False, trail=UPDOWN(th)))
    rows += [f'<a href="#" style="display: block; text-decoration: none; color: inherit">{P.row(th, "", "产物" if zh else "Artifacts", PAGES_[zh], value=str(3))}</a>',
             P.row(th, '', w('webLinks', zh), wc('webPages', 2, zh), arrow=False, trail=sw(th, True, 'l'))]
    return P.part(P.sec(th, w('include', zh)), P.box(th, rows, inset=16, glassy=True))


link = lambda to, x: f'<a href="{go % to}" style="display: block; text-decoration: none; color: inherit">{x}</a>'


def main(th, zh=False, mode='ai', offline=False, again=False, preview=False, none=False, menu=False):
    """What comes out and where it goes; what goes in; one button. Nothing else to understand."""
    t, ai = T[th], mode == 'ai'
    kind, why = ('studyNotes', 'studyNotesWhy') if ai else ('quickClean', 'quickCleanWhy')
    rows = [choice(th, w('syncFormat', zh), w(why, zh), w(kind, zh)), link('picker', P.row(th, '', w('notebook', zh), value=w('chooseNotebook', zh) if none else BOOK[zh]))]
    if again:
        rows.append(link('progress-done', P.row(th, '', w('lastNote', zh), f'{w("studyNotes", zh)} · {wp("syncedAgo", "2 小时前" if zh else "2h ago", zh)}')))
    top = P.box(th, rows, inset=16, glassy=True)
    if offline:
        under = (f'<div role="status" style="display: flex; align-items: center; gap: 8px">{fi("warn", 16, tone(th, "amber"))}<span style="flex: 1; min-width: 0; font-size: 13px; line-height: 18px; color: {tone(th, "amber", True)}">{wp("distillNeeds", "MacBook Pro", zh)}</span>'
                 f'{tonal(th, w("useQuickClean", zh), 36, False)}</div>')
    else:
        under = say(th, w('aiDistillWhy', zh)) if ai else ''
    label = w('distillAndPreview' if preview else 'distillAndSync', zh) if ai else w('preview', zh) if preview else wp('syncTo', APP, zh)
    foot = link('preview' if preview else 'progress-done', solid(th, label, offline))
    h = MH + (120 if again else 0) + (18 if offline else 0) - (26 if not ai else 0)
    x = sheet(th, Q.titled(th, wp('syncTo', APP, zh)), (P.part(top, under) if under else top) + sp(include(th, zh, again)), 'fit', foot, h=h)
    return x + formats(th, zh) if menu else x


MH = 556


def formats(th, zh=False):
    """The system's menu over the row it came from. Four the agent writes under one title, the quick one by itself."""
    t = T[th]
    def one(k, y, on=False):
        mark = ic('check', 17, t['ink'], 2.6) if on else ''
        return (f'<button role="menuitemradio" aria-checked="{str(on).lower()}" style="width: 100%; display: flex; align-items: center; gap: 10px; min-height: 56px; padding: 6px 18px 6px 14px; box-sizing: border-box"><span style="width: 20px; flex: none; display: flex; justify-content: center">{mark}</span>'
                f'<span style="flex: 1; min-width: 0; text-align: left; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 17px; line-height: 22px">{w(k, zh)}</span><span style="font-size: 13px; line-height: 18px; color: {t["sec"]}">{w(y, zh)}</span></span></button>')
    title = f'<div style="padding: 8px 18px 4px 44px; font-size: 13px; line-height: 18px; font-weight: 600; color: {t["sec"]}">{w("aiDistill", zh)}</div>'
    rule = f'<div style="height: 1px; background: {t["hair2"]}; margin: 6px 18px"></div>'
    body = title + ''.join(one(k, y, not i) for i, (k, y) in enumerate(KINDS)) + rule + one('quickClean', 'quickCleanWhy')
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {rgba("#000000", 0.12 if th == "dark" else 0.04)}; z-index: 6"></div>'
            f'<section role="menu" aria-label="{w("syncFormat", zh)}" style="position: absolute; right: 24px; top: {H - 8 - MH + 84}px; width: 280px; z-index: 7; border-radius: 30px; padding: 8px 0; box-sizing: border-box; {glass(th, True)}">{body}</section>')


# ---------------------------------------------------------------- 3 the notebooks
HERE = [('AI Systems Study', 14, '2h ago', True), ('Go, the hard parts', 31, 'Dec 12', False)]
REST = [('Distributed systems', 'Dec 3'), ('Papers to read', 'Nov 21'), ('Databases from the inside', 'Nov 2'), ('Interview questions', 'Oct 18'), ('Networking basics', 'Sep 30')]


def headfield(th, text, query=''):
    """In a pushed step the way back stands before the field."""
    return f'<div style="display: flex; align-items: center; gap: 8px">{gbtn(th, ic("back", 20, sw=2.2), "Back", go % "sheet", nested=True)}<div style="flex: 1; min-width: 0">{Q.field(th, text, query, bool(query))}</div></div>'.replace(gbtn(th, ic('close', 17, sw=2.4), 'Close', nested=True), '')


def picker(th, zh=False, what='list'):
    new = tonal(th, ic('plus', 20, T[th]['ink'], 2.2) + w('newNotebook', zh))
    if what == 'loading':
        rows = [Q.bone_row(th, a, b) for a, b in (('46%', '34%'), ('58%', '30%'), ('40%', '36%'), ('62%', '28%'), ('50%', '32%'))]
        return sheet(th, headfield(th, w('searchNotebooks', zh)), P.box(th, rows, inset=16), 'full', new)
    if what == 'none':
        return sheet(th, headfield(th, w('searchNotebooks', zh)), Q.middle(th, '还没有笔记本' if zh else 'No notebooks yet', w('firstNotebook', zh), '', pad=40), 'full', new)
    here = [f'<a href="{go % "sheet"}" style="display: block; text-decoration: none; color: inherit">{Q.item(th, a, f"{wc("sources", n, zh)} · {wp("syncedAgo", ago, zh)}", Q.check(th) if on else "", strong=on)}</a>' for a, n, ago, on in HERE]
    return sheet(th, headfield(th, w('searchNotebooks', zh)), Q.group(th, here, w('usedHere', zh), glassy=False) + Q.group(th, [Q.item(th, a, wp('createdOn', d, zh)) for a, d in REST], w('allNotebooks', zh), first=False, glassy=False), 'full', new)


# ---------------------------------------------------------------- 4 what it gets
NOTE = {'title': '[2026-12-30] KV cache, explained: study notes'}


def figure(k):
    """architecture.png, where the text speaks of it, and a sentence that says what it shows."""
    b = lambda x, y, wd, n, on=False: f'<rect x="{x}" y="{y}" width="{wd}" height="34" rx="9" fill="{"#255CE6" if on else "#FFFFFF"}" stroke="{"#255CE6" if on else "#C9D1E0"}"/><text x="{x + wd / 2}" y="{y + 21.5}" text-anchor="middle" font-size="12.5" font-weight="600" fill="{"#FFFFFF" if on else "#0C0D10"}">{n}</text>'
    a = lambda d: f'<path d="{d}" fill="none" stroke="#5E6066" stroke-width="1.4" marker-end="url(#h)"/>'
    pic = (f'<svg viewBox="0 0 350 132" width="100%" role="img" aria-label="architecture.png" style="display: block; border-radius: {k.z["r"]}px; background: #E9EDF5; font-family: Inter, sans-serif"><defs><marker id="h" viewBox="0 0 8 8" refX="7" refY="4" markerWidth="7" markerHeight="7" orient="auto"><path d="M0 0.500 7 4 0 7.500z" fill="#5E6066"/></marker></defs>'
           f'{b(16, 18, 70, "Prompt")}{b(120, 18, 70, "Prefill")}{b(120, 80, 70, "Decode")}{b(248, 49, 86, "KV cache", True)}{b(16, 80, 70, "Words")}{a("M86 35H118")}{a("M190 35H219V60H246")}{a("M246 72H219V92H192")}{a("M120 97H88")}</svg>')
    return pic + gap(8) + f'<span style="font-size: {k.z["foot"]}px; line-height: 20px; color: {k.t["sec"]}">Prefill fills the cache once. Decode reads it for every word and adds one entry.</span>'


def told(k, q, a):
    return k.p(f'{k.b(q)}<br>{a}')


def note(k, at=''):
    """Study notes, the whole text. at: the cursor, at the end of the first paragraph."""
    b = k.b
    return flow(k.h('Abstract'), k.p(f'A KV cache keeps the keys and values of every token a model has read. Each step then computes only the new token’s. Answers come faster, and the price is memory.{at}'),
                k.h('Glossary'), k.ul(f'{b("Key, value")}: what a token offers to those after it', f'{b("Query")}: what the new token looks for in them', f'{b("Prefill")}: the first pass, over the whole prompt', f'{b("Decode")}: one new token at a time, each reading the cache', f'{b("Eviction")}: dropping old entries when memory is short'),
                k.h('Deep dive'), k.p('Without the cache a model computes the keys and values of all earlier tokens again for each word it writes. For a text twice as long, the attention of one step is four times the work. With the cache it is twice the work.'), figure(k),
                k.p('The cache has a size. For each token it is 2 × layers × heads × head size × bytes. With 32 layers, 32 heads of 128 and 16-bit numbers that is 512 KB, so 2 GB for 4,096 tokens.'),
                k.h('Questions and answers'), told(k, 'Does the cache change the answer?', 'No. The numbers are the same. They are kept instead of computed again.'),
                told(k, 'Why does the first word take longest?', 'The whole prompt is read before it. After that each word needs one short step.'),
                told(k, 'A common mistake', '“The cache keeps the text.” It keeps keys and values for each layer, not words.'),
                k.h('Links'), k.ul('Attention, explained: example.com/attention', 'KV cache, step by step: kv-cache.md'))


def gist(k):
    return flow(k.h('The gist'), k.p('A model that writes word by word needs the keys and values of everything before. A KV cache keeps them, so each step computes only the new ones. Speed is paid for with memory.'),
                k.h('What to remember'), k.ul('With a cache, a step grows with the length. Without one, with its square', 'The first word waits until the whole prompt is read', '4,096 tokens can take 2 GB'),
                k.h('Checklist'), k.tasks(('todo', 'Work out the memory of one token for your model'), ('todo', 'Set the longest text you allow'), ('todo', 'Decide what to drop when memory is short')))


def paper(k):
    b = k.b
    return flow(k.h('Purpose'), k.p('What a KV cache is, what it costs, and where it stops helping.'),
                k.h('How it works'), k.ol(f'{b("Prefill")}: the model reads the whole prompt once and stores a key and a value for each token in each layer', f'{b("Decode")}: for a new token it computes one query, one key and one value', 'The query is compared with all stored keys. The new key and value join the store'), figure(k),
                k.h('Details'), k.ul(f'{b("Memory of a token")}: 2 × layers × heads × head size × bytes', f'{b("Example")}: 32 layers, 32 heads of 128, 16 bits: 512 KB', f'{b("Growth")}: in line with the length, for each running text by itself'),
                k.h('Limits'), k.ul('It makes the writing faster, not the first pass', 'It belongs to one model and to one exact beginning of the text', 'What was dropped has to be computed again when it is needed'),
                k.h('See also'), k.ul('KV cache, step by step: kv-cache.md', 'Attention, explained: example.com/attention'))


def post(k):
    return flow(k.p('Ask a model a long question and watch. Nothing, nothing, then the words run. The pause isn’t thinking. It is reading.'),
                k.h('Reading once'), k.p('Before the first word, the model goes through everything you wrote. For each token it notes a key, what this token is about, and a value, what it has to say.'),
                k.h('And never again'), k.p('A simple program would do all of that again for each new word. A KV cache keeps the notes instead. The next word only has to look them up.'),
                k.h('What it costs'), k.p('Notes take room. A model of middle size can need 2 GB for a few pages of text. That is why long conversations are expensive, and why old notes are sometimes thrown away.'),
                k.h('What to take with you'), k.p('If the first word is slow, shorten the question. If everything is slow, look at the memory.'))


def tidy(k):
    """Quick clean: what was said, in its order. The messages are the headings."""
    return flow(k.h('Why does a KV cache make a model answer faster?'), k.p('Each new token needs the keys and values of all tokens before it. Without a cache they are computed again at every step.'),
                k.ul('The work for a step grows with the length, not with its square', 'The price is memory: it grows with every token'),
                k.h('How much memory is that?'), k.p('For each token 2 × layers × heads × head size × bytes. With 32 layers, 32 heads of 128 and 16-bit numbers that is 512 KB.'),
                k.h('And when it is full?'), k.p('Old entries are dropped, or moved to slower memory and brought back.'),
                k.h('Does it change the answer?'), k.p('No. The numbers are the same.'))


def titled_(th, plat='ios'):
    """The title is text of the page, as in Notion: large, and changed where it stands."""
    return f'<h2 style="margin: 0; font-size: {22 if plat == "ios" else 24}px; line-height: {28 if plat == "ios" else 32}px; font-weight: {700 if plat == "ios" else 500}; overflow-wrap: anywhere">{NOTE["title"]}</h2>'


def goes(th, zh, plat='ios'):
    ios = plat == 'ios'
    sub = f'latency.html · {wc("webPages", 2, zh)}'
    if ios:
        return P.box(th, [P.row(th, '', w('goesWithIt', zh), sub, arrow=False), P.row(th, '', w('previewEveryTime', zh), arrow=False, trail=sw(th, True, 'p'))], inset=16)
    return P.a_card([P.a_row('', w('goesWithIt', zh), sub, arrow=False), P.a_row('', w('previewEveryTime', zh), arrow=False, trail=m3_switch(th, True, 'p'))])


text = lambda k, at='': f'<div style="display: flex; flex-direction: column">{note(k, at)}</div>'


def preview(th, zh=False, signed_out=False):
    """The page is the text. Tap it and write; there is no other mode (Notion)."""
    head = sheet_top(th, 'ios', w('preview', zh), sub=w('tapToEdit', zh), left='back')
    b = f'<a href="{go % "progress-done"}" style="display: block; text-decoration: none">{solid(th, wp("syncTo", APP, zh))}</a>'
    if signed_out:
        b = f'<div style="display: flex; flex-direction: column; gap: 12px">{state(th, "lock", "coral", w("googleSignedOut", zh), w("noteIsKept", zh))}{solid(th, w("connectAgain", zh))}</div>'
    return sheet(th, head, titled_(th) + sp(goes(th, zh), 16) + sp(text(Chat(th, 'ios'))), 'full', b)


# ---------------------------------------------------------------- writing in it
S.setdefault('redo', '<path d="M15 6l4.500 4.500L15 15"/><path d="M19.500 10.500H9a4.500 4.500 0 0 0 0 9h3"/>')
S.setdefault('kb_down', '<rect x="3" y="4" width="18" height="11.500" rx="2.500"/><path d="M7 8h.01M10.300 8h.01M13.700 8h.01M17 8h.01M8 11.800h8M9.500 18.500l2.500 2.500 2.500-2.500"/>')
BLOCKS = ['text', 'heading', 'bulletedList', 'numberedList', 'checklist', 'codeBlock']
caret = lambda th: f'<span style="display: inline-block; width: 2px; height: 20px; margin-right: -2px; background: {tone(th, "blue")}; vertical-align: -4px"></span>'


def tools(th, zh=False, plat='ios'):
    """Over the keyboard: what the block is, bold, delete it. Then back and forth, and the way out."""
    t, ios = T[th], plat == 'ios'
    n = 44 if ios else 48
    b = lambda g, lab, off=False: f'<button aria-label="{lab}" style="width: {n}px; height: {n}px; flex: none; display: flex; align-items: center; justify-content: center; {"opacity: .38" if off else ""}">{g}</button>'
    i = lambda g: ic(g, 21 if ios else 24, t['ink'], 1.8)
    kind = f'<button aria-label="{w("turnInto", zh)}" aria-haspopup="menu" style="height: {n}px; padding: 0 {8 if ios else 12}px 0 {16 if ios else 12}px; flex: none; display: flex; align-items: center; gap: 4px; font-size: {16 if ios else 14}px; font-weight: 500">{w("text", zh)}{UPDOWN(th, 14)}</button>'
    bold = f'<span style="font-size: {18 if ios else 20}px; font-weight: 700">B</span>'
    row = kind + b(bold, w('bold', zh)) + b(i('trash'), w('delete', zh)) + '<span style="flex: 1"></span>' + b(i('undo'), w('undo', zh)) + b(i('redo'), w('redo', zh), True) + b(i('kb_down'), w('hideKeyboard', zh))
    if ios:
        return f'<div role="toolbar" style="position: absolute; left: 16px; right: 16px; bottom: {Q.KEYS + 8}px; height: 48px; z-index: 7; border-radius: 24px; padding: 0 4px 0 0; box-sizing: border-box; display: flex; align-items: center; {glass(th, True)}">{row}</div>'
    return f'<div role="toolbar" style="position: absolute; left: 0; right: 0; bottom: {Q.KEYS}px; height: 56px; z-index: 7; padding: 0 4px; box-sizing: border-box; display: flex; align-items: center; background: {"#232427" if th == "dark" else "#ECEEF1"}">{row}</div>'


def writing(th, zh=False, menu=False):
    head = sheet_top(th, 'ios', w('studyNotes', zh), sub=wp('syncedTo', BOOK[zh], zh), left='back')
    x = sheet(th, head, titled_(th) + sp(text(Chat(th, 'ios'), caret(th)), 16), 'full', '<div style="height: 22px"></div>').replace('bottom: 0px; border-radius: 38px 38px 0 0', f'bottom: {Q.KEYS}px; border-radius: 38px 38px 0 0') + tools(th, zh) + Q.keys(th, Q.KEYS)
    if not menu:
        return x
    t = T[th]
    one = lambda k, on: (f'<button role="menuitemradio" aria-checked="{str(on).lower()}" style="width: 100%; display: flex; align-items: center; gap: 10px; min-height: 44px; padding: 0 18px 0 14px; box-sizing: border-box; font-size: 17px"><span style="width: 20px; flex: none; display: flex; justify-content: center">{ic("check", 17, t["ink"], 2.6) if on else ""}</span>{w(k, zh)}</button>')
    return x + f'<section role="menu" aria-label="{w("turnInto", zh)}" style="position: absolute; left: 16px; bottom: {Q.KEYS + 64}px; width: 232px; z-index: 8; border-radius: 30px; padding: 8px 0; box-sizing: border-box; {glass(th, True)}">{"".join(one(k, not i) for i, k in enumerate(BLOCKS))}</section>'


def edited(th, zh=False):
    """Changed after its sync. Google can add a source and nothing else, so it says so and asks."""
    head = sheet_top(th, 'ios', w('studyNotes', zh), sub=w('editedNotSynced', zh), left='back', action=gbtn(th, ic('share', 20), '分享' if zh else 'Share', nested=True))
    foot = f'<div style="display: flex; flex-direction: column; gap: 12px">{say(th, w("cantReplace", zh))}{solid(th, w("syncAsNew", zh))}</div>'
    return sheet(th, head, titled_(th) + sp(text(Chat(th, 'ios')), 16), 'full', foot)


# ---------------------------------------------------------------- 5 on its way, there
def source(th, name, st, zh=False, plat='ios', glyph='doc', btn='', opens=False):
    t, ios = T[th], plat == 'ios'
    words = {'write': 'sourceWriting', 'wait': 'queued', 'send': 'sourceSending', 'read': 'sourceReading', 'ok': 'sourceReady', 'bad': 'sourcePageFailed'}[st]
    right = ic('check', 18, tone(th, 'emerald'), 2.6) if st == 'ok' else btn if st == 'bad' else '' if st == 'wait' else arc(th, 16, 1.8, t['sec'])
    lead = f'<span style="width: 24px; display: flex; justify-content: center; flex: none">{lang("html", 22, th) if glyph == "html" else fi(glyph, 20, t["sec"])}</span>'
    c = tone(th, 'coral', True) if st == 'bad' else t['sec']
    sub = f'<span style="color: {c}">{w(words, zh)}</span>'
    return P.row(th, lead, name, sub, arrow=opens, trail=right, lines=1) if ios else P.a_row(lead, name, sub, arrow=opens, trail=right)


def sources(th, st, zh=False, plat='ios'):
    """The note can be read as soon as it is written."""
    redo = tonal(th, w('retry', zh), 36, False) if plat == 'ios' else f'<button style="height: 40px; padding: 0 16px; border-radius: 20px; flex: none; font-size: 14px; font-weight: 500; background: {rgba(T[th]["ink"], 0.08 if th == "light" else 0.12)}">{w("retry", zh)}</button>'
    third = 'example.com/kv' if st[2] == 'bad' else wc('webPages', 2, zh)
    rows = [source(th, w('studyNotes', zh), st[0], zh, plat, opens=st[0] == 'ok'), source(th, 'latency.html', st[1], zh, plat, 'html'), source(th, third, st[2], zh, plat, 'globe', redo)]
    return P.box(th, rows, inset=52, glassy=True) if plat == 'ios' else P.a_card(rows)


def centre(th, top, big, small, plat='ios', pad='28px 16px'):
    t, ios = T[th], plat == 'ios'
    a, b = ('20px; line-height: 25px; font-weight: 600', '15px; line-height: 20px') if ios else ('22px; line-height: 28px; font-weight: 400', '14px; line-height: 20px')
    return (f'<div role="status" style="display: flex; flex-direction: column; align-items: center; gap: 12px; text-align: center; padding: {pad}">{top}'
            f'<span style="display: flex; flex-direction: column; gap: 4px"><span style="font-size: {a}">{big}</span><span style="font-size: {b}; color: {t["sec"]}; text-wrap: balance">{small}</span></span></div>')


okay = lambda th, n=48: f'<span style="width: {n}px; height: {n}px; border-radius: {n // 2}px; background: {rgba(tone(th, "emerald"), .16)}; display: flex; align-items: center; justify-content: center">{ic("check", round(n * .5), tone(th, "emerald"), 2.6)}</span>'
PH = MH    # from the tap on the button to the end the sheet keeps one height
WAIT = lambda zh: w('aboutAMinute', zh) + ('' if zh else ' ') + w('goesOnWithoutYou', zh)
kind_ = lambda zh=False: w('studyNotes', zh) if zh else w('studyNotes').lower()


HEADP = '8px 16px 20px'
mark = lambda th, g, tn, n=48: f'<span style="width: {n}px; height: {n}px; border-radius: {n // 2}px; background: {rgba(tone(th, tn), .16)}; display: flex; align-items: center; justify-content: center">{fi(g, round(n * .5), tone(th, tn))}</span>'
ringed = lambda th: f'<span style="width: 48px; height: 48px; display: flex; align-items: center; justify-content: center">{arc(th, 28, 2.2, T[th]["sec"])}</span>'


def told_(th, st, zh=False, plat='ios'):
    """One page from the tap to the end: a mark, what is, and a line for each source. Only they change."""
    top, big, small, rows = {
        'write': (ringed(th), wp('distilling', kind_(zh), zh), WAIT(zh), ('write', 'wait', 'wait')),
        'send': (ringed(th), wp('syncingTo', BOOK[zh], zh), w('goesOnWithoutYou', zh), ('ok', 'send', 'read')),
        'busy': (ringed(th), wp('syncingTo', BOOK[zh], zh), wp('googleBusy', '15 秒' if zh else '15s', zh), ('ok', 'ok', 'send')),
        'done': (okay(th), wp('syncedTo', BOOK[zh], zh), wc('sourcesReady', 4, zh), ('ok', 'ok', 'ok')),
        'partly': (mark(th, 'warn', 'amber'), w('partlySynced', zh), f'{BOOK[zh]} · {wc("sourcesReady", 3, zh)}', ('ok', 'ok', 'bad'))}[st]
    return centre(th, top, big, small, plat, HEADP) + sources(th, rows, zh, plat)


def ends(th, zh=False):
    return f'<div style="display: flex; flex-direction: column; gap: 8px">{tonal(th, wp("openIn", APP, zh))}{solid(th, w("done", zh))}</div>'


def distilling(th, zh=False):
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), told_(th, 'write', zh), 'fit', tonal(th, w('cancel', zh)), h=PH)


def sending(th, zh=False, st='send'):
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), told_(th, st, zh), 'fit', '', h=PH)


def done(th, zh=False, st='done'):
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), told_(th, st, zh), 'fit', ends(th, zh), h=PH)


def reading(th, zh=False, up=0):
    """The note itself, in the app. Only talking to it, listening and quizzes need NotebookLM."""
    k = Chat(th, 'ios')
    head = sheet_top(th, 'ios', w('studyNotes', zh), sub=wp('syncedTo', BOOK[zh], zh), left='back', action=gbtn(th, ic('share', 20), '分享' if zh else 'Share', nested=True))
    return sheet(th, head, f'<div style="margin-top: {-up}px">{titled_(th)}{sp(text(k), 16)}</div>', 'full', solid(th, wp('openIn', APP, zh)))


def refused(th, zh=False):
    foot = foot2(solid(th, w('useAnotherAccount', zh)), quiet(th, w('sharePdfInstead', zh)))
    who = P.box(th, [P.row(th, '', 'alex@school.example', wp('notConnected', '') if 'notConnected' in PT else w('notConnected', zh), arrow=False)], inset=16, glassy=True)
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), state(th, 'people', 'coral', w('accountNotTaken', zh), w('accountNotTakenWhy', zh)) + sp(who, 12), 'fit', foot, h=420)


def simple(th, st, zh=False):
    """The other reasons, on the same sheet."""
    what = wp('couldnt', '同步' if zh else 'sync', zh)
    why = wp('didntAnswer', APP, zh) + ('' if zh else ' ') + w('noteKept', zh)
    a = {'once': ('notebook', 'openItOnce', 'openItOnceWhy', wp('openWhat', APP, zh), w('retry', zh)), 'full': ('notebook', 'notebookFull', 'notebookFullWhy', w('anotherNotebook', zh), wp('openIn', APP, zh)),
         'nothing': ('warn', '', '', w('retry', zh), w('sharePdfInstead', zh))}[st]
    F.setdefault('notebook', '<path fill-rule="evenodd" d="M7.5 3h9A2 2 0 0 1 18.500 5v14a2 2 0 0 1-2 2h-9a2 2 0 0 1-2-2v-1.800H4v-2h1.500v-2.200H4v-2h1.500V8.800H4v-2h1.500V5a2 2 0 0 1 2-2zM10.500 7v2h5V7zm0 3.600v2h5v-2z"/>')
    return sheet(th, Q.titled(th, wp('syncTo', APP, zh)), state(th, a[0], 'coral', w(a[1], zh) if a[1] else what, w(a[2], zh) if a[2] else why), 'fit', foot2(solid(th, a[3]), quiet(th, a[4])), h=352)


# ================================================================ Android
def a_wrap(th, f):
    """Draws an Android sheet in one theme; the page behind it is this conversation."""
    Q.android(th)
    x = f()
    b = Q.a_back('chat')
    assert b in x
    x = x.replace(b, and_talk(th))
    Q.android('dark')
    return x


a_solid = lambda th, s, off=False: f'<button style="width: 100%; height: 56px; border-radius: 28px; display: flex; align-items: center; justify-content: center; font-size: 16px; font-weight: 500; background: {T[th]["cta_bg"]}; color: {T[th]["cta_fg"]}; {"opacity: .38" if off else ""}">{s}</button>'
a_tonal = lambda th, s: f'<button style="width: 100%; height: 56px; border-radius: 28px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: 16px; font-weight: 500; background: {rgba(T[th]["ink"], 0.07 if th == "light" else 0.11)}">{s}</button>'
a_text = lambda th, s: f'<button style="width: 100%; height: 48px; display: flex; align-items: center; justify-content: center; font-size: 14px; font-weight: 500; color: {T[th]["sec"]}">{s}</button>'
a_note = lambda th, x: f'<p style="margin: 0; font-size: 14px; line-height: 20px; color: {T[th]["sec"]}">{x}</p>'


def a_connect(th, zh=False):
    foot = foot2(a_solid(th, w('connectGoogle', zh)), a_text(th, w('sharePdfInstead', zh)))
    return a_wrap(th, lambda: Q.a_sheet(Q.a_title(wp('syncTo', APP, zh)), hello(th, zh, 'and').replace('font-size: 24px; line-height: 32px', 'font-size: 16px; line-height: 24px').replace('font-weight: 400', 'font-weight: 500', 1) + facts(th, zh, 'and') + sp(a_note(th, w('notebookRenamed', zh)), 12), 'fit', foot, bg='chat', h=616))


def a_main(th, zh=False, menu=False):
    def f():
        pick_ = f'<span style="display: flex; align-items: center; gap: 4px; font-size: 14px; color: {Q.TD["sec"]}; white-space: nowrap">{w("studyNotes", zh)}{UPDOWN(th, 20)}</span>'
        top = P.a_card([P.a_row('', w('syncFormat', zh), w('studyNotesWhy', zh), arrow=False, trail=pick_), P.a_row('', w('notebook', zh), value=BOOK[zh])])
        rows = [P.a_row('', w('thisConversation', zh), TURNS(zh), arrow=False, trail=m3_switch(th, True, 'c')),
                P.a_row('', '产物' if zh else 'Artifacts', PAGES_[zh], value='3'), P.a_row('', w('webLinks', zh), wc('webPages', 2, zh), arrow=False, trail=m3_switch(th, True, 'l'))]
        body = P.part(top, a_note(th, w('aiDistillWhy', zh))) + sp(P.part(P.a_sec(w('include', zh)), P.a_card(rows)))
        return Q.a_sheet(Q.a_title(wp('syncTo', APP, zh)), body, 'fit', a_solid(th, w('distillAndSync', zh)), bg='chat', h=AMH) + (a_formats(th, zh) if menu else '')
    return a_wrap(th, f)


AMH = 620


def a_formats(th, zh=False):
    """Material's menu, over the row. The picked one is filled."""
    one = lambda k, y, on=False: (f'<button role="menuitemradio" aria-checked="{str(on).lower()}" style="width: 100%; display: flex; align-items: center; gap: 12px; min-height: 64px; padding: 8px 16px 8px 12px; box-sizing: border-box; {"background: " + Q.AND_ON + "; border-radius: 12px" if on else ""}">'
                                  f'<span style="width: 24px; flex: none; display: flex">{ic("check", 20, Q.TD["ink"], 2.2) if on else ""}</span><span style="flex: 1; min-width: 0; text-align: left"><span style="display: block; font-size: 16px; line-height: 24px">{w(k, zh)}</span><span style="display: block; font-size: 14px; line-height: 20px; color: {Q.TD["sec"]}">{w(y, zh)}</span></span></button>')
    title = f'<div style="padding: 8px 16px 8px 48px; font-size: 14px; line-height: 20px; font-weight: 500; color: {Q.TD["sec"]}">{w("aiDistill", zh)}</div>'
    face = '#2B2C30' if th == 'dark' else '#FFFFFF'
    return (f'<section role="menu" aria-label="{w("syncFormat", zh)}" style="position: absolute; right: 24px; top: {AH - AMH + 84}px; width: 288px; z-index: 7; border-radius: 16px; padding: 4px; box-sizing: border-box; background: {face}; box-shadow: 0 4px 8px 3px rgba(0,0,0,.15), 0 1px 3px rgba(0,0,0,.3)">'
            f'{title}{"".join(one(k, y, not i) for i, (k, y) in enumerate(KINDS))}<div style="height: 1px; background: {Q.TD["hair2"]}; margin: 4px 12px"></div>{one("quickClean", "quickCleanWhy")}</section>')


a_step = lambda th, title, sub='': sheet_top(th, 'and', title, sub=sub, left='back')


def a_picker(th, zh=False):
    def f():
        fld = f'<div style="display: flex; align-items: center; gap: 4px"><button aria-label="Back" style="width: 48px; height: 48px; margin-left: -12px; display: flex; align-items: center; justify-content: center; flex: none">{ic("arrow_back", 24, sw=2)}</button><div style="flex: 1; min-width: 0">{Q.a_field_(w("searchNotebooks", zh))}</div></div>'
        here = [Q.a_item(a, f'{wc("sources", n, zh)} · {wp("syncedAgo", ago, zh)}', ic('check', 24, Q.TD['ink'], 2) if on else '', strong=on) for a, n, ago, on in HERE]
        body = Q.a_group(here, w('usedHere', zh)) + Q.a_group([Q.a_item(a, wp('createdOn', d, zh)) for a, d in REST], w('allNotebooks', zh), first=False)
        return Q.a_sheet(fld, body, 'full', a_tonal(th, ic('plus', 20, Q.TD['ink'], 2) + w('newNotebook', zh)), bg='chat')
    return a_wrap(th, f)


def a_preview(th, zh=False):
    def f():
        body = titled_(th, 'and') + sp(goes(th, zh, 'and'), 16) + sp(text(Chat(th, 'and')))
        return Q.a_sheet(a_step(th, w('preview', zh), w('tapToEdit', zh)), body, 'full', a_solid(th, wp('syncTo', APP, zh)), bg='chat')
    return a_wrap(th, f)


def a_writing(th, zh=False):
    def f():
        body = titled_(th, 'and') + sp(text(Chat(th, 'and'), caret(th)), 16)
        return Q.a_sheet(a_step(th, w('studyNotes', zh), wp('syncedTo', BOOK[zh], zh)), body, 'full', '', bg='chat', keyboard=True) + tools(th, zh, 'and')
    return a_wrap(th, f)


def a_edited(th, zh=False):
    def f():
        foot = f'<div style="display: flex; flex-direction: column; gap: 12px">{a_note(th, w("cantReplace", zh))}{a_solid(th, w("syncAsNew", zh))}</div>'
        return Q.a_sheet(a_step(th, w('studyNotes', zh), w('editedNotSynced', zh)), titled_(th, 'and') + sp(text(Chat(th, 'and')), 16), 'full', foot, bg='chat')
    return a_wrap(th, f)


APH = AMH


def a_stage(th, st, zh=False):
    def f():
        two = f'<div style="display: flex; flex-direction: column; gap: 8px">{a_tonal(th, wp("openIn", APP, zh))}{a_solid(th, w("done", zh))}</div>'
        body, foot = told_(th, st, zh, 'and'), {'write': a_tonal(th, w('cancel', zh)), 'send': ''}.get(st, two)
        return Q.a_sheet(Q.a_title(wp('syncTo', APP, zh)), body, 'fit', foot, bg='chat', h=APH)
    return a_wrap(th, f)


# ================================================================ less common states, drawn for the spec board
def naming(th, zh=False):
    """New notebook: the field takes the place of the search, with a name in it. Done makes it and goes back with it picked."""
    t = T[th]
    caret_ = f'<span style="display: inline-block; width: 2px; height: 20px; background: {tone(th, "blue")}; vertical-align: -4px"></span>'
    fld = f'<div style="height: 52px; border-radius: 22px; background: {t["card"]}; border: 1px solid {t["hair"]}; display: flex; align-items: center; padding: 0 16px; font-size: 17px">KV cache, explained{caret_}</div>'
    return sheet(th, sheet_top(th, 'ios', w('newNotebook', zh), left='back'), fld, 'full', solid(th, w('done', zh))).replace(f'bottom: 0px; border-radius: 38px 38px 0 0', f'bottom: {Q.KEYS}px; border-radius: 38px 38px 0 0') + Q.keys(th, Q.KEYS)


F.setdefault('wave', '<rect x="3" y="9.500" width="2.200" height="5" rx="1.100"/><rect x="7" y="6" width="2.200" height="12" rx="1.100"/><rect x="11" y="3" width="2.200" height="18" rx="1.100"/><rect x="15" y="7" width="2.200" height="10" rx="1.100"/><rect x="19" y="10" width="2.200" height="4" rx="1.100"/>')
# (glyph, name, the word under it or a text, picked). Every kind the app knows (ArtifactModels.embedFileTypes) has its line here.
AS_IS = [('md', 'kv-cache.md', 'intoTheNote', True), ('=photo', 'architecture.png', 'intoTheNote', True), ('pdf', 'attention-survey.pdf', '=PDF · 1.4 MB', False), ('=wave', 'lecture-3.m4a', 'audioTranscribed', False), ('=globe', 'Attention, explained', 'linkAsSource', False)]
MADE = [('html', 'latency.html', 'asPdf', True), ('svg', 'cache-flow.svg', 'asPng', False), ('jupyter', 'benchmark.ipynb', 'notebookAsMarkdown', False), ('json', 'kv-config.json', 'codeAsMarkdown', False)]
NOT_YET = [('=play', 'demo.mp4', 'videoNotTaken', None), ('=doc', 'results.xlsx', 'formatNotTaken', None), ('=globe', 'localhost:5173', 'linkNotTaken', None), ('=doc', 'traces.pdf', 'overLimit', None)]


def kind_row(th, x, zh=False, plat='ios'):
    """One artifact. Its line says how it goes; one that can't has the reason there and nothing to tap."""
    t, ios, (g, name, sub, on) = T[th], plat == 'ios', x
    no = on is None
    icon = fi(g[1:], 20, t['sec']) if g[0] == '=' else lang(g, 22, th)
    n = 24 if ios else 20
    tick = f'<span role="checkbox" aria-checked="{str(bool(on)).lower()}" style="width: {n}px; height: {n}px; flex: none; border-radius: {12 if ios else 3}px; box-sizing: border-box; display: flex; align-items: center; justify-content: center; {f"background: {t["ink"]}" if on else f"border: {1.6 if ios else 2}px solid {t["muted"]}"}">{ic("check", 14 if ios else 16, t["canvas"], 3) if on else ""}</span>'
    lead = f'<span style="width: 24px; display: flex; justify-content: center; flex: none; {"opacity: .4" if no else ""}">{icon}</span>'
    title = f'<span style="color: {t["muted"]}">{name}</span>' if no else name
    text_ = sub[1:] if sub[0] == '=' else w(sub, zh)
    return (P.row if ios else P.a_row)(*((th,) if ios else ()), lead, title, text_, arrow=False, trail='' if no else tick)


def pick(th, zh=False, up=0, plat='ios'):
    """The artifacts of the conversation. The picked ones first, what can't go at the end. Tap a row to pick it."""
    ios = plat == 'ios'
    first = [x for x in AS_IS + MADE if x[3]] + [x for x in AS_IS + MADE if not x[3]]
    if ios:
        how = P.box(th, [choice(th, w('markdownAndImages', zh), '', w('intoTheNote', zh))], inset=16)
        body = how + sp(P.box(th, [kind_row(th, x, zh) for x in first], inset=52)) + sp(P.part(P.sec(th, w('cantSyncYet', zh)), P.box(th, [kind_row(th, x, zh) for x in NOT_YET], inset=52)))
        return sheet(th, sheet_top(th, 'ios', '产物' if zh else 'Artifacts', sub=wc('selected', 3, zh), left='back'), f'<div style="margin-top: {-up}px">{body}</div>', 'full')
    def f():
        v = f'<span style="display: flex; align-items: center; gap: 4px; font-size: 14px; color: {Q.TD["sec"]}; white-space: nowrap">{w("intoTheNote", zh)}{UPDOWN(th, 20)}</span>'
        body = P.a_card([P.a_row('', w('markdownAndImages', zh), arrow=False, trail=v)]) + sp(P.a_card([kind_row(th, x, zh, 'and') for x in first])) + sp(P.part(P.a_sec(w('cantSyncYet', zh)), P.a_card([kind_row(th, x, zh, 'and') for x in NOT_YET])))
        return Q.a_sheet(a_step(th, '产物' if zh else 'Artifacts', wc('selected', 3, zh)), f'<div style="margin-top: {-up}px">{body}</div>', 'full', '', bg='chat')
    return a_wrap(th, f)


def prefs(th, zh=False):
    """Settings › NotebookLM."""
    t = T[th]
    red = f'<div style="display: flex; align-items: center; min-height: 52px; padding: 0 16px; font-size: 16px; font-weight: 600; color: {tone(th, "coral", True)}">{w("disconnect", zh)}</div>'
    a = P.box(th, [P.row(th, '', 'alex@example.com', arrow=False)], inset=16)
    b = P.box(th, [P.row(th, '', w('defaultNotebook', zh), value=BOOK[zh]), P.row(th, '', w('previewEveryTime', zh), arrow=False, trail=sw(th, False, 'pp'))], inset=16)
    c = P.part(P.box(th, [red], inset=16), say(th, w('disconnectGoogleWhy', zh)))
    return P.bar(th, False, ic('back', 20, sw=2.2), APP) + P.column(128, a + b + c, gap=20)


def from_artifact(th):
    """The artifact’s own menu. The sheet that opens has only this artifact in it."""
    import v2_screens_b as B_
    panel = M.ios_menu_panel(th, [[('export', 'Share'), ('copy', 'Copy'), ('notebook', wp('syncTo', APP))]])
    return B_.artifact_viewer('ios') + f'<div aria-hidden="true" style="position: absolute; inset: 0; background: rgba(0,0,0,.12); z-index: 4"></div><div style="position: absolute; right: 16px; top: 56px; z-index: 5">{panel}</div>'


def large(th):
    """Text at 200 %: what stood side by side stands in a list, and the page scrolls. The button stays."""
    t = T[th]
    r = lambda a, b='', x='', c=t['ink']: f'<div style="display: flex; align-items: center; gap: 12px; padding: 12px 16px"><span style="flex: 1; min-width: 0"><span style="display: block; font-size: 32px; line-height: 40px; font-weight: 600; color: {c}">{a}</span>' + (f'<span style="display: block; font-size: 26px; line-height: 34px; color: {t["sec"]}">{b}</span>' if b else '') + f'</span>{x}</div>'
    ck = ic('check', 32, t['ink'], 2.6)
    s_ = lambda x: f'<span style="font-size: 26px; line-height: 34px; font-weight: 600; color: {t["sec"]}">{x}</span>'
    top = f'<div style="display: flex; flex-direction: column; gap: 12px; align-items: flex-start">{gbtn(th, ic("close", 17, sw=2.4), "Close", nested=True)}<h2 style="margin: 0; font-size: 34px; line-height: 41px; font-weight: 700">{wp("syncTo", APP)}</h2></div>'
    val_ = lambda x, g: f'<span style="display: flex; align-items: center; gap: 8px; font-size: 32px; line-height: 40px; color: {t["sec"]}">{x}</span>'
    body = P.box(th, [r(w('syncFormat'), w('studyNotes'), UPDOWN(th, 30)), r(w('notebook'), BOOK[False], ic('chev_r', 26, t['muted'], 2.2))], inset=16) + sp(P.part(s_(w('include')), P.box(th, [r(w('thisConversation'), TURNS(False))], inset=16)))
    b = f'<button style="width: 100%; min-height: 64px; border-radius: 32px; font-size: 32px; font-weight: 600; text-align: center; {glass_prominent(th)}">{w("distillAndSync")}</button>'
    return sheet(th, top, body, 'full', b)


# ================================================================ the spec
SPEC_H = 5830


def spec():
    import v2_menu_feedback as MF
    Z = .62
    def mini(cap, see, html, th='light', plat='ios'):
        a, b = (W, H) if plat == 'ios' else (AW, AH)
        t = T[th]
        return (f'<div style="width: {round(a * Z)}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="min-height: 78px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{cap}</div><div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}">{see}</div></div>'
                f'<div style="width: {round(a * Z)}px; height: {round(b * Z)}px; border-radius: 30px; overflow: hidden; position: relative; background: {t["canvas"]}; box-shadow: 0 0 0 1px {D["hair2"]}"><div style="position: absolute; left: 0; top: 0; width: {a}px; height: {b}px; transform: scale({Z}); transform-origin: 0 0; color: {t["ink"]}; font-family: {X.FAM[plat]}; font-size: 15px">{bars(html) if plat == "ios" else html}</div></div></div>')
    sec_ = lambda a, b='': f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">{a}</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">{b}</p></div>'
    line = lambda *c: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(c)}</div>'
    google = (f'<div style="width: {round(W * Z)}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="min-height: 78px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">2 · Google’s page</div><div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}">In the system’s sign-in window. Its look is Google’s, so it isn’t drawn here.</div></div>'
              f'<div style="height: {round(H * Z)}px; border-radius: 30px; box-sizing: border-box; border: 1.5px dashed {D["hair2"]}; display: flex; align-items: center; justify-content: center; text-align: center; font-size: 13px; line-height: 19px; color: {D["sec"]}; padding: 24px">Google asks which account, and whether PocketIon may see and change notebooks</div></div>')
    toast = MF.ios_toast('light', ic('check', 18, tone('light', 'emerald'), 2.6), wp('syncedTo', BOOK[False]), w('open'), bottom=100)
    daily = line(mini('1, 2 · •••, Sync to NotebookLM', 'The only way in, connected or not. Nothing in the bar.', entry_menu('light')), mini('3 · Distill & sync', 'Format and notebook are those of the last time. Nothing to choose.', main('light')),
                 mini('It goes on alone', 'Close the sheet, read on, leave the app. How far it is stands in the menu.', entry_menu('light', True)), mini('It says when it is there', 'One line. Open shows the note, here in the app.', ios_talk('light', toast=toast)),
                 mini('Or stay and watch', 'One page to the end. Only its lines change.', sending('light')), mini('Ready', 'Tap the note to read it.', done('light')))
    first = line(mini('1 · Connect', 'What Google is asked for, where the sign-in is kept, and which accounts work, before anybody tries.', connect('light')), google, mini('3 · Nothing is picked yet', 'The sheet asks only for a notebook. If there is none, a new one named after the conversation stands there.', main('light', none=True, preview=True)),
                 mini('4 · The agent writes', 'The same page as later. The way out from the start.', distilling('light')), mini('5 · Preview', 'On until you turn it off. Tap the text to change it.', preview('light')), mini('6 · Ready', '', done('light')))
    form = line(mini('The formats', 'The system’s menu. Four the agent writes, and one that is done at once.', main('light', menu=True)), mini('Quick clean', 'No agent, no quota. The button says what it does.', main('light', mode='quick')),
                mini('The computer is offline', 'Why, and the way without it, in one tap.', main('light', offline=True)), mini('Synced before', 'The last note stands there. Only what’s new is picked: NotebookLM has no way to replace a source.', main('light', again=True)),
                mini('From an artifact', 'Its own menu. This conversation is off, the artifact is picked.', from_artifact('dark'), 'dark'), mini('Settings', 'A row under Computers opens this.', prefs('light')))
    ends_ = line(mini('All of it', 'Every line has its check.', done('light')), mini('A part', 'What is there stays. Only the failed one is tried again.', done('light', st='partly')), mini('Nothing', 'The reason, Retry, and the note is kept.', simple('light', 'nothing')),
                 mini('The note, in the app', 'From the line, from the message, from Last note. No need to leave.', reading('light')), mini('The notebook is full', 'Only when the sources were counted.', simple('light', 'full')), mini('Never been there', '404: Google sets the account up on the first visit.', simple('light', 'once')))
    more = line(mini('Artifacts', 'Every line says how it goes. What can’t is at the end, and why.', pick('light')), mini('A new notebook', 'Named after the conversation. Done makes it and picks it.', naming('light')),
                mini('The list comes', 'From 300 ms on: five rows, no word.', picker('light', what='loading')), mini('No notebooks yet', '', picker('light', what='none')),
                mini('Too many at once', 'It waits and goes on by itself. Nothing to tap.', sending('light', st='busy')), mini('Text at 200 %', 'A value stands under its name. The page scrolls, the button stays.', large('light')))
    lang_ = line(mini('Chinese', '', main('light', zh=True)), mini('Chinese, the formats', '', main('light', zh=True, menu=True)), mini('Chinese, first time', '', connect('light', zh=True)), mini('Chinese, a part', '', done('light', zh=True, st='partly')),
                 mini('Android', 'Material’s list and menu.', a_main('light', menu=True), 'light', 'and'), mini('Android, Chinese', '', a_main('light', zh=True), 'light', 'and'))
    tr = lambda c, h=False, ws=(): '<div style="display: flex; gap: 24px; padding: 9px 0; border-top: 1px solid ' + D['hair'] + '; font-size: 13px; line-height: 19px">' + ''.join(f'<span style="{"width: %dpx; flex: none" % ws[n] if n < len(ws) and ws[n] else "flex: 1; min-width: 0"}; {"font-weight: 600; " if not n else ""}color: {D["sec"] if h else D["ink"] if not n else D["body"]}">{x}</span>' for n, x in enumerate(c)) + '</div>'
    tab = lambda t_, r, ws=(180,), head=False: f'<div style="flex: 1 1 0; min-width: 0"><h2 style="margin: 0 0 10px; font-size: 20px; line-height: 26px; font-weight: 700">{t_}</h2>{"".join(tr(x, head and not i, ws) for i, x in enumerate(r))}</div>'
    crit = [('In the brief', 'Here', 'Why'),
            ('Four formats and two modes', 'One choice. Quick clean is the last line of the menu', 'Quick clean rewrites nothing, so a format meant nothing there. And four words side by side were too full'),
            ('Distill & sync, then Push', 'Two words: “Distill & sync” goes all the way, “Distill & preview” stops once', 'A button that says sync and then asks again breaks its word. An ordinary sync is 3 taps instead of 5'),
            ('A shortcut in the top bar', 'No. The menu of a conversation and the menu of an artifact', 'It is done now and then. The bar is for what is needed all the time'),
            ('Files as they are', 'Pictures stand in the note, which then goes as a PDF. HTML becomes a PDF, too', 'Google takes no HTML, and a text can’t carry a picture. It understands those in a PDF'),
            ('Preview, then a way to skip it', 'The switch “Preview every time” is on the preview and in Settings. On at first', 'You learn there whether the notes are good, and can change them. After that it is only in the way'),
            ('A page while it works', 'You can close it. The menu says how far it is, a line when it is there', 'A minute is long. The conversation is still there to read'),
            ('Done: Open in NotebookLM', 'The note opens in the app. NotebookLM is one tap further', 'To read it nobody should have to leave. To ask it, to listen or for a quiz one does'),
            ('Only the title can be changed', 'The whole text, where it stands. No second mode', 'As in Notion. What an agent writes nearly fits; one word should not need a new minute of waiting'),
            ('Sync again', '“Only what’s new” is picked for a conversation that was synced', 'Google can’t delete or replace sources yet. A free notebook holds 50'),
            ('14 / 50 sources · Updated 2h ago', 'Used here: count and last sync. The others: when they were made', 'The list has a name and a date of creation, nothing else. The limit is 50 to 600 by plan and isn’t told'),
            ('+ New notebook on top', 'Pinned at the bottom, as New project', 'One place for “new” in every list that slides up'),
            ('A blue solid button', 'Ink, as on every page', 'Blue is what can be tapped in a text, the cursor and progress. One solid button per page is black or white'),
            ('403 after the sign-in', 'Which accounts work stands on the first page, too', 'The best error is the one nobody meets'),
            ('PROCESSING, ACTIVE', 'Sending, NotebookLM is reading, Ready', 'What it means for you, not what the interface calls it')]
    goes = [('The note', 'One source: Markdown, or a PDF when there is a picture in it. AI distill: written by the agent in a conversation of its own, so this one doesn’t change and can go on. Quick clean: your messages and the answers, without steps, tool output and thoughts, from what the phone has'),
            ('Artifacts', 'Markdown and pictures go into the note, a tap makes one a source of its own. HTML is made into a PDF. PDF, Word, slides, CSV and sound are sources of their own'),
            ('Web links', 'Public https pages the conversation used, each a source. Never localhost, private addresses, or pages behind a sign-in'),
            ('Never', 'What looks like a key or a password, paths of your computer, names of computers. They are taken out before the preview, so the preview shows what goes'),
            ('Remembered', 'Format, notebook, preview. By phone, not by conversation. This conversation, Artifacts and Web links start fresh. The note itself is kept with the conversation, on this phone')]
    api = [('It can', 'List, make and rename notebooks. Add web pages, YouTube, text up to 1 MB, files up to 200 MB. Say how far a source is'),
           ('It can’t yet', 'Delete or replace a source, tell the plan or the limit, take work accounts, ask a notebook a question'),
           ('Limits', '20 sources a minute for each person. 100 reads and 100 writes a minute for all of PocketIon together: one question for all sources of a notebook, not one for each. Sources in a notebook: 50, 100, 300, 600 by plan'),
           ('Too much, 429', 'Doesn’t say which limit. Count the sources first: at the limit it is “full”, else “busy”'),
           ('Read on Dec 30, 2026', 'developers.google.com/notebook/docs: sources, notebooks, rate-limits, authentication, roadmap. It is a preview and may change')]
    acc = [('Read aloud', '“Format, Study notes, menu”. A source: “latency.html, NotebookLM is reading”. The line in the menu: “Sync to NotebookLM, your agent is writing”. Ready and failed are announced once'),
           ('Large text', 'From the accessibility sizes on a value stands under its name. The line with what a format holds is only in the menu then'),
           ('Motion', 'Steps push inside the sheet with the system’s own move. From the tap on the button to the end the sheet keeps its height: the ring becomes the check in its place. Reduce Motion: they fade'),
           ('Leaving', 'A started sync goes on. Cancel stops before anything was sent. A note that wasn’t sent stays with the conversation until it is')]
    two = lambda a, b: f'<div style="display: flex; gap: 48px">{a}{b}</div>'
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 36px"><div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Sync to NotebookLM</h1>'
            f'<span style="font-size: 15px; color: {D["sec"]}">A conversation becomes a source in your notebook, written to be learned from. One sheet, out of the way in three taps.</span></div>'
            f'{sec_("Every day", "•••, Sync to NotebookLM, Distill & sync.")}{daily}{sec_("The first time", "One sign-in and one look at the result.")}{first}{sec_("How it ends", "Three ends, on one page. What was written is never lost.")}{ends_}{sec_("The formats, and other starts")}{form}{sec_("Lists and large text")}{more}{sec_("Chinese, Android")}{lang_}'
            f'<div style="display: flex">{tab("What is different from the brief", crit, (260, 420, 0), True)}</div>{two(tab("What goes there", goes), tab("What Google’s interface can do", api))}<div style="display: flex">{tab("For everyone", acc)}</div></div>')


NEW = set("""notebookApp connectGoogle connectGoogleTitle connectGoogleWhy onlyNotebooks onlyNotebooksWhy signInStaysHere signInStaysHereWhy personalAccount personalAccountWhy notebookRenamed sharePdfInstead syncFormat studyNotes studyNotesWhy
summaryFormat summaryWhy documentFormat documentWhy blogPost blogPostWhy aiDistill aiDistillWhy quickClean quickCleanWhy include thisConversation webLinks distillAndSync distillAndPreview previewEveryTime tapToEdit goesWithIt searchNotebooks
newNotebook usedHere allNotebooks chooseNotebook intoTheNote ownSource markdownAndImages audioTranscribed linkAsSource asPng notebookAsMarkdown codeAsMarkdown cantSyncYet videoNotTaken formatNotTaken linkNotTaken overLimit kindNotTaken aboutAMinute goesOnWithoutYou toolOutputLeftOut sourceTitle disconnect disconnectGoogleWhy firstNotebook openWhat sourceSending sourceReading sourceReady sourcePageFailed accountNotTaken accountNotTakenWhy useAnotherAccount googleSignedOut noteIsKept
connectAgain openItOnce openItOnceWhy notebookFull notebookFullWhy anotherNotebook useQuickClean onlyNew allOfIt notConnected defaultNotebook asPdf syncTo syncedTo syncingTo openIn distilling createdOn syncedAgo distillNeeds googleBusy
turns sources sourcesReady webPages selected newTurns noteKept partlySynced sourceWriting sourceFailed lastNote turnInto heading bulletedList numberedList checklist bold redo hideKeyboard editedNotSynced cantReplace syncAsNew""".split())


# ================================================================ what comes out
NW, NH = 2180, 6084


def small(cap, see, html, th='light', plat='ios', z=.62):
    a, b, t = (W, H, T[th]) if plat == 'ios' else (AW, AH, T[th])
    return (f'<div style="width: {round(a * z)}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div style="min-height: 78px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{cap}</div><div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}">{see}</div></div>'
            f'<div style="width: {round(a * z)}px; height: {round(b * z)}px; border-radius: 30px; overflow: hidden; position: relative; background: {t["canvas"]}; box-shadow: 0 0 0 1px {D["hair2"]}"><div style="position: absolute; left: 0; top: 0; width: {a}px; height: {b}px; transform: scale({z}); transform-origin: 0 0; color: {t["ink"]}; font-family: {X.FAM[plat]}; font-size: 15px">{bars(html) if plat == "ios" else html}</div></div></div>')


def words_():
    """Every new word, both languages, in three columns."""
    names = [k for k in FX if k in NEW] + [k for k in PT if k in NEW] + [k for k in CN if k in NEW]
    get = lambda k: FX[k][:2] if k in FX else PT[k][:2] if k in PT else CN[k][1:3]
    line_ = lambda k: (f'<div style="display: flex; gap: 20px; padding: 9px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 19px"><span style="width: 150px; flex: none; {MONO}; font-size: 11.5px; color: {D["sec"]}">{k}</span>'
                       + ''.join(f'<span style="flex: 1; min-width: 0; color: {D["body"]}">{x}</span>' for x in get(k)) + '</div>')
    n = -(-len(names) // 3)
    return f'<div style="display: flex; gap: 48px">{"".join(f"<div style={chr(34)}flex: 1 1 0; min-width: 0{chr(34)}>{chr(10).join(line_(k) for k in names[i:i + n])}</div>" for i in range(0, len(names), n))}</div>'


def notes_board():
    """The same conversation, five times, to the last line. Drawn with the text of a reply, as the app shows it."""
    k, t, cw = Chat('light', 'ios'), T['light'], 390
    name = lambda x: f'[2026-12-30] {x}'
    cols = [('studyNotes', name('KV cache, explained: study notes'), note(k)), ('summaryFormat', name('KV cache, explained: summary'), gist(k)), ('documentFormat', name('KV cache: how it works'), paper(k)),
            ('blogPost', name('Why the second word comes faster than the first'), post(k)), ('quickClean', name('KV cache, explained'), tidy(k))]
    whys = dict(KINDS, quickClean='quickCleanWhy')
    col = lambda key, title, text: (f'<div style="width: {cw}px; flex: none; display: flex; flex-direction: column; gap: 12px"><div><div style="font-size: 17px; line-height: 22px; font-weight: 700">{w(key)} <span style="font-weight: 500; color: {D["sec"]}">{w(key, True)}</span></div><div style="font-size: 13px; line-height: 19px; color: {D["sec"]}">{w(whys[key])}</div></div>'
                                    f'<article style="border-radius: 22px; background: {t["card"]}; color: {t["ink"]}; padding: 24px 20px 28px; box-sizing: border-box; font-family: {X.FAM["ios"]}"><h2 style="margin: 0 0 16px; font-size: 22px; line-height: 28px; font-weight: 700; overflow-wrap: anywhere">{title}</h2><div style="display: flex; flex-direction: column">{text}</div></article></div>')
    row = lambda a, b: f'<div style="display: flex; gap: 24px; padding: 9px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 19px"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="flex: 1; min-width: 0; color: {D["body"]}">{b}</span></div>'
    tab = lambda a, rows: f'<div style="flex: 1 1 0; min-width: 0"><h2 style="margin: 0 0 10px; font-size: 20px; line-height: 26px; font-weight: 700">{a}</h2>{"".join(row(*r) for r in rows)}</div>'
    how = [('Every part by itself', 'NotebookLM answers with quotes from a source. A paragraph has to make sense without the one before it: name things, no “as said above”'),
           ('Only plain Markdown', 'Headings, lists, bold, short code. No tables, no formulas in LaTeX: Google doesn’t say what becomes of them. A formula is a sentence'),
           ('Nothing made up', 'Only what the conversation says or what goes with it. What was tried and given up is left out, or named as a mistake'),
           ('Left out', 'Steps, tool output, approvals, thanks. Keys, passwords, paths and names of computers'),
           ('Language', 'That of the conversation. Names of functions, files and terms stay as they are')]
    where = [('In PocketIon', 'The whole text, as here. After a sync: tap the note, or Open in the message. Later: •••, Sync to NotebookLM, Last note. Share makes a PDF'),
             ('In NotebookLM', 'A source with this title. Opening it shows Google’s own summary above the text'),
             ('When to go there', 'To ask questions about it, to listen to it, for quizzes and flashcards. PocketIon can’t start those: Google’s interface has no way yet'),
             ('Beside it', 'HTML, PDF, tables and web pages are sources of their own')]
    pics = [('Pictures in the note', 'A picture the agent made or a diagram stands where the text speaks of it, with a sentence that says what it shows. The note then goes as a PDF: a text can’t carry it, and Google reads pictures and charts in a PDF. A screenshot you sent isn’t picked by itself'),
            ('HTML', 'The phone opens the page and prints it. Text stays text, charts stay. Folded parts are opened first; buttons, tabs and animations are gone'),
            ('SVG, Notebook, code', 'A drawing becomes a picture of 2,048. A Notebook its texts, code and results. Code, JSON, YAML and a diff one block with the name of the file over it; keys are taken out'),
            ('Audio, YouTube, pages', 'Google keeps the words: speech of a recording, captions of a video, the text of a page. Without speech or captions it fails, and its line says so'),
            ('Picked at first', 'Documents, pages and pictures the agent made. Not by themselves: code, recordings, links, your own files')]
    kinds = lambda a, see, rows: (f'<div style="flex: 1 1 0; min-width: 0"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{a}</div><div style="font-size: 12.5px; line-height: 18px; color: {D["sec"]}; margin-bottom: 12px">{see}</div>'
                                  f'<div style="font-family: {X.FAM["ios"]}; color: {t["ink"]}">{P.box("light", [kind_row("light", r) for r in rows], inset=52)}</div></div>')
    every = f'<div style="display: flex; gap: 32px; align-items: flex-start">{kinds("Goes as it is", "Word, slides, CSV, EPUB, RTF and ODT look like the PDF: kind and size.", AS_IS)}{kinds("Made ready on the phone", "The line says into what, before it is picked.", MADE)}{kinds("Can’t sync yet", "At the end of the list. Never grey without a reason.", NOT_YET)}</div>'
    bars_ = lambda hh: ''.join(f'<span style="flex: 1; height: {v}%; border-radius: 3px 3px 0 0; background: {"#255CE6" if i % 2 else "#B8C6E8"}"></span>' for i, v in enumerate((22, 12, 38, 18, 58, 24, 92, 31)))
    chart = lambda hh: f'<div style="height: {hh}px; display: flex; align-items: flex-end; gap: 6px; border-bottom: 1px solid #C9D1E0">{bars_(hh)}</div>'
    ln_ = lambda *ws: ''.join(f'<span style="display: block; height: 5px; border-radius: 2.5px; width: {x}%; background: #D5D7DC; margin-top: 7px"></span>' for x in ws)
    html_ = (f'<div style="width: 300px; flex: none; border-radius: 16px; background: #FFFFFF; color: #0C0D10; padding: 18px; box-sizing: border-box"><b style="font-size: 16px">Latency by length</b><div style="display: flex; gap: 6px; margin: 12px 0"><span style="height: 26px; padding: 0 12px; border-radius: 13px; background: #0C0D10; color: #FFFFFF; font-size: 12px; font-weight: 600; display: flex; align-items: center">Both</span><span style="height: 26px; padding: 0 12px; border-radius: 13px; background: #ECEEF1; font-size: 12px; font-weight: 600; display: flex; align-items: center">With cache</span></div>{chart(120)}{ln_(96, 88, 60)}<div style="margin-top: 14px; font-size: 12px; font-weight: 600; color: #5E6066">› How it was measured</div></div>')
    leaf = lambda x: f'<div style="width: 196px; height: 268px; flex: none; border-radius: 6px; background: #FFFFFF; color: #0C0D10; padding: 18px 16px; box-sizing: border-box; box-shadow: 0 0 0 1px {D["hair2"]}">{x}</div>'
    arrow_ = f'<span style="flex: none; color: {D["sec"]}"><svg width="34" height="16" viewBox="0 0 34 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 8h29M25 2l6 6-6 6"/></svg></span>'
    cap_ = lambda a, x: f'<div style="flex: none; display: flex; flex-direction: column; gap: 12px"><div style="font-size: 14px; line-height: 20px; font-weight: 700">{a}</div>{x}</div>'
    pdf_ = cap_('latency.pdf, two pages', f'<div style="display: flex; gap: 16px">{leaf(f"<b style=font-size:11px>Latency by length</b><div style=height:12px></div>{chart(110)}{ln_(96, 88, 92, 60)}")}{leaf(f"<b style=font-size:10px>How it was measured</b>{ln_(96, 90, 84, 95, 70)}<div style=height:10px></div>{ln_(92, 88, 40)}")}</div>')
    shots = (f'<div style="display: flex; gap: 48px; align-items: flex-start">{small("The picture in the note", "Where the text speaks of it.", reading("light", up=500))}{small("What is picked", "Where each one goes.", pick("light"))}'
             f'<div style="flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 28px"><div style="display: flex; gap: 32px; align-items: flex-start">{cap_("latency.html", html_)}<span style="align-self: center">{arrow_}</span>{pdf_}</div><div>{"".join(row(*r) for r in pics)}</div></div></div>')
    edit = [('Where', 'In the text itself. There is no Edit button and no second mode, as in Notion: tap, and the cursor stands there'),
            ('Title', 'The first line of the page. Tapped and changed the same way'),
            ('Over the keyboard', 'What the block is, with the menu to turn it into another. Bold. Delete the block. Undo, Redo. Hide the keyboard'),
            ('Saved', 'By itself, with every pause. No Save, no Cancel; Undo goes back to what the agent wrote'),
            ('After a sync', 'It says “Edited, not synced”. Google’s interface can only add: the new text goes there as a new source, the old one is removed by hand'),
            ('Not taken from Notion', 'Moving blocks, colours, comments, adding pictures. A note is read and corrected here, not built. A picture can be deleted, the line under it changed')]
    phones = [small('Before the sync', 'The preview is the page to write on.', preview('light')), small('Tap the text', 'The cursor, the keyboard, one row of tools.', writing('light')), small('Turn into', 'Six kinds, those a note has.', writing('light', menu=True)),
              small('Changed after its sync', 'What will happen stands over the button.', edited('light')), small('Chinese', '', edited('light', True)), small('Dark', '', writing('dark'), 'dark'), small('Android', 'The row is docked, as Material does it.', a_writing('light'), 'light', 'and')]
    return (f'<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 36px"><div><h1 style="margin: 0; font-size: 30px; line-height: 38px; font-weight: 700">What comes out, what goes in, and how to change it</h1><p style="margin: 6px 0 0; font-size: 15px; color: {D["sec"]}">The same conversation in each format, to the last line. 24 turns, a few minutes to read.</p></div>'
            f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(col(*c) for c in cols)}</div><div style="display: flex; gap: 48px">{tab("How it is written", how)}{tab("Where to read it", where)}</div>'
            f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">Every kind of artifact</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">One line under each name says what happens to it.</p></div>{every}{shots}'
            f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">Changing it</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">Tap and write.</p></div><div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(phones)}</div><div style="display: flex">{tab("How", edit)}</div>'
            f'<div><h2 style="margin: 0; font-size: 20px; line-height: 26px; font-weight: 700">Words</h2><p style="margin: 2px 0 0; font-size: 13px; line-height: 19px; color: {D["sec"]}">All of them are in ue-spec.json, both languages.</p></div>{words_()}</div>')


# ================================================================ boards with several phones
def phone(html, th, plat='ios', cap=''):
    ios = plat == 'ios'
    a, b, r = (W, H, 52) if ios else (AW, AH, 36)
    t = T[th]
    return (f'<div style="flex: none; display: flex; flex-direction: column; gap: 12px"><span style="font-size: 15px; line-height: 20px; font-weight: 600; color: {D["ink"]}">{cap}</span>'
            f'<div style="width: {a}px; height: {b}px; position: relative; overflow: hidden; border-radius: {r}px; background: {t["canvas"]}; color: {t["ink"]}; font-family: {X.FAM[plat]}; font-size: {15 if ios else 16}px; box-shadow: 0 0 0 1px {D["hair2"]}">{bars(html) if ios else html}</div></div>')


def many(name, title, rows, plat='ios'):
    """rows of (html, theme, caption). 40 around and between."""
    a, b = (W, H) if plat == 'ios' else (AW, AH)
    n = max(len(r) for r in rows)
    body = ''.join(f'<div style="display: flex; gap: 40px">{"".join(phone(h, th, plat, c) for h, th, c in r)}</div>' for r in rows)
    page(name, title, f'<div style="position: absolute; inset: 0; padding: 40px; box-sizing: border-box; display: flex; flex-direction: column; gap: 40px">{body}</div>', n * a + (n + 1) * 40, len(rows) * (b + 32) + (len(rows) + 1) * 40, 'dark', bg='#0B0C0E')


def entry_menu(th, busy=False):
    x = M.ios_chat_menu(th)
    b = M.MF.ios_chat(th)
    assert b in x
    x = x.replace(b, ios_talk(th))
    if busy:    # how far it is stands in its own line. The system's menu shows a second line, but no ring
        lab = f'<span style="font-size: 17px">{wp("syncTo", APP)}</span></span>'
        assert x.count(lab) == 1
        x = x.replace(lab, lab.replace('</span></span>', f'</span><span style="font-size: 13px; color: {T[th]["sec"]}">{w("sourceWriting")}</span></span>'))
    return x


if __name__ == '__main__':
    both = ('dark', 'light')
    for th in both:
        sx = '' if th == 'dark' else '-light'
        for name, title, f, g in (('sheet', 'Sync to NotebookLM', main, a_main), ('preview', 'Sync to NotebookLM, preview', preview, a_preview)):
            page(f'v2-ios-notebooklm-{name}{sx}', f'PocketIon · {title}', f(th), W, H, th)
            page(f'v2-and-notebooklm-{name}{sx}', f'PocketIon · Android · {title}', g(th), AW, AH, th, family=A.ROBOTO, font_size=16)
    page('v2-ds-notebooklm', 'PocketIon · Sync to NotebookLM', spec(), 1816, SPEC_H, 'dark', bg='#0B0C0E')
    page('v2-ds-notebooklm-notes', 'PocketIon · Sync to NotebookLM, what comes out', notes_board(), NW, NH, 'dark', bg='#0B0C0E')
    many('v2-ios-notebooklm-entry', 'PocketIon · Sync to NotebookLM, where it starts and the formats', [[(f(th), th, c) for f, c in ((entry_menu, 'In the menu of the conversation'), (lambda x: entry_menu(x, True), 'While it works'), (lambda x: main(x, menu=True), 'Tap Format'))] for th in both])
    many('v2-ios-notebooklm-picker', 'PocketIon · Sync to NotebookLM, the notebooks and the artifacts', [[(picker(th), th, 'A · The notebook'), (pick(th), th, 'B · The artifacts'), (pick(th, up=330), th, 'B · Further down'), (pick(th, zh=True, up=330), th, 'B · Chinese')] for th in both])
    many('v2-ios-notebooklm-connect', 'PocketIon · Sync to NotebookLM, the first time', [[(connect(th), th, 'The first time') for th in both]])
    many('v2-ios-notebooklm-progress-done', 'PocketIon · Sync to NotebookLM, on its way and there', [[(distilling(th), th, '1 · The agent writes'), (sending(th), th, '2 · The sources go there'), (done(th), th, '3 · Ready'), (reading(th), th, '4 · Tap the note: the whole text'), (writing(th), th, '5 · Tap the text: write'), (writing(th, menu=True), th, 'Tap Text: another kind of block'), (edited(th), th, 'Changed after its sync')] for th in both])
    many('v2-ios-notebooklm-errors', 'PocketIon · Sync to NotebookLM, when it stands still', [[(refused(th), th, 'A work or school account · 403'), (preview(th, signed_out=True), th, 'Signed out · 401'), (main(th, offline=True), th, 'The computer is offline'), (done(th, st='partly'), th, 'A part failed'), (simple(th, 'nothing'), th, 'Nothing went there')] for th in both])
    many('v2-and-notebooklm-picker', 'PocketIon · Android · Sync to NotebookLM, the notebooks and the artifacts', [[(a_picker(th), th, 'A · The notebook'), (pick(th, plat='and'), th, 'B · The artifacts'), (pick(th, up=330, plat='and'), th, 'B · Further down')] for th in both], 'and')
    many('v2-and-notebooklm-connect', 'PocketIon · Android · Sync to NotebookLM, the first time', [[(a_connect(th), th, 'The first time'), (a_main(th, menu=True), th, 'Tap Format')] for th in both], 'and')
    many('v2-and-notebooklm-progress-done', 'PocketIon · Android · Sync to NotebookLM, on its way and there', [[(a_stage(th, s), th, c) for s, c in (('write', '1 · The agent writes'), ('send', '2 · The sources go there'), ('done', '3 · Ready'), ('partly', 'A part failed'))] + [(a_writing(th), th, 'Tap the note, then the text: write'), (a_edited(th), th, 'Changed after its sync')] for th in both], 'and')
    print('notebook ok')
