"""Which popup, and what it is made of. Eight kinds, in the order they interrupt; one frame for every sheet; one part in the
code for each kind. Runs after the other generators: the phones are boards that already exist."""
import os
from v2common import *
from v2spec import UE
from v2spec import normalize
import v2_pages as P
import v2_popups as U
from v2_standard import sp, at, B, code
from v2_pages import D, BLU, W, H, AW, AH, AF

OUT = os.environ.get('OUT', '.')
SEC, INK, BODY, L = D['sec'], D['ink'], D['body'], 'light'


def board(name):
    s = open(os.path.join(OUT, name + '.dc.html')).read()
    return s[s.index('</helmet>') + 9:s.rindex('</x-dc>')].strip()


h2 = lambda x, s='': f'<div style="display: flex; flex-direction: column; gap: 4px; padding-bottom: 20px"><h2 style="margin: 0; font-size: 22px; font-weight: 700">{x}</h2>' + (f'<span style="font-size: 14px; color: {SEC}">{s}</span>' if s else '') + '</div>'
rowf = lambda *a: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(a)}</div>'
cap = lambda k, s, m=64: f'<span style="display: flex; flex-direction: column; gap: 4px; min-height: {m}px"><span style="font-size: 15px; font-weight: 700">{k}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{s}</span></span>'


def ph(body, k, s, sc=0.6, w=W, h=H, marks=(), m=84, th=L):
    return f'<div style="width: {round(w * sc)}px; display: flex; flex-direction: column; gap: 12px">{cap(k, s, m)}{P.phone(normalize(body, "v2-ios-"), marks, BLU, sc, th, w, h)}</div>'


ap = lambda body, k, s, sc=0.62: f'<div style="width: {round(AW * sc)}px; display: flex; flex-direction: column; gap: 12px">{cap(k, s, 44)}{P.phone(normalize(body, "v2-and-"), [], BLU, sc, "dark", AW, AH, AF, 16)}</div>'

EIGHT = [('It stays true for a while', 'Banner', 'v2-ios-compat-banner-light', 'On the page, not over it. Gone when it is no longer true.'),
         ('Something is done', 'Toast', 'v2-ios-menu-pinned-light', 'What happened, in one line. Undo or Retry if there is one.'),
         ('You are typing @ or /', 'Suggestions', 'v2-ios-composer-mention-light', 'Over the composer. Goes when you go on typing.'),
         ('A few actions on this thing', 'Menu', 'v2-ios-menu-chat-light', 'The system’s menu, next to what you tapped.'),
         ('The agent needs an answer', 'Panel', 'v2-ios-chat-light', 'On the composer. You can still read the chat.'),
         ('Pick, look up or fill in', 'Sheet', None, 'Half the screen first. The page stays behind it.'),
         ('It can’t be undone', 'Alert', 'v2-ios-alert-light', 'The system’s alert, two buttons. Also for one short line, like a new name.'),
         ('Look at one thing closely', 'Full screen', 'v2-ios-longtext-page-light', 'A picture, table, diagram, page or long text.')]


def eight():
    out = ''
    for i, (q, name, b, s) in enumerate(EIGHT):
        w, h = (W, H) if b in (None, 'v2-ios-alert-light', 'v2-ios-menu-chat-light') else (390, 844)
        sc = 190 / w
        body = U.search(L) if b is None else board(b)
        out += (f'<div style="width: 190px; display: flex; flex-direction: column; gap: 12px"><span style="display: flex; flex-direction: column; gap: 4px; min-height: 124px"><span style="font-size: 13px; line-height: 18px; color: {SEC}">{q}</span><span style="font-size: 17px; line-height: 22px; font-weight: 700">{name}</span>'
                f'<span style="font-size: 13px; line-height: 18px; color: {BODY}">{s}</span></span>{P.phone(normalize(body, "v2-ios-"), [], BLU, sc, L, w, h)}</div>')
    return rowf(out)


def frame():
    """The frame with its spaces filled in, and the names of its six places."""
    t = T[L]
    y0, n = 0, lambda i: f'<span style="width: 20px; height: 20px; border-radius: 10px; background: {BLU}; color: #FFFFFF; font-size: 12px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">{i}</span>'
    act = f'<span style="height: 44px; padding: 0 16px; border-radius: 22px; background: {rgba(t["ink"], 0.08)}; font-size: 16px; font-weight: 600; display: flex; align-items: center">Action</span>'
    rows = [U.item(L, 'Row title', 'Second line, the state goes here', '4m', badge(L, 'violet', 'doc'), True), U.item(L, 'Row title', 'Second line', '9m', badge(L, 'violet', 'doc'), True)]
    body = (at(16, 16, U.titled(L, 'Title', act), 354) + at(16, 76, U.group(L, rows, 'Section', '3', inset=62), 354) + at(16, 243, U.group(L, [U.item(L, 'Row without an icon', '', U.check(L), '', True)], 'Section'), 354)
            + at(16, 342, f'<button style="width: 354px; height: 50px; border-radius: 25px; background: {rgba(t["ink"], 0.08)}; font-size: 17px; font-weight: 600; text-align: center">Pinned action</button>'))
    m = (sp(0, 16, 16, 44, 16) + sp(370, 16, 16, 44, 16) + sp(16, 60, 354, 16, 16) + sp(16, 94, 354, 8, 8, 9) + sp(17, 103, 16, 59, 16) + sp(67, 103, 12, 59, 12) + sp(353, 103, 16, 59, 16) + sp(16, 224, 354, 19, 20) + sp(16, 261, 354, 8, 8, 9) + sp(17, 270, 16, 52, 16) + sp(16, 392, 354, 16, 16))
    m += ''.join(f'<span style="position: absolute; left: {x}px; top: {y}px; z-index: 9">{n(i)}</span>' for i, x, y in ((1, 50, 10), (2, 222, 28), (3, 276, 10), (4, 344, 92), (5, 24, 334)))
    box = f'<div style="position: relative; width: 386px; height: 408px; border-radius: 44px; overflow: hidden; background: #F1F2F4; border: 1px solid {D["hair2"]}; box-sizing: border-box; color: {t["ink"]}; font-family: Inter, system-ui, sans-serif; font-size: 15px; line-height: 1.38; flex: none">{U.grip(L)}{body}{m}</div>'
    leg = lambda i, a, b: f'<div style="display: flex; gap: 12px">{n(i)}<span style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 15px; line-height: 20px; font-weight: 700">{a}</span><span style="font-size: 13px; line-height: 19px; color: {BODY}">{b}</span></span></div>'
    legend = ''.join(leg(*x) for x in ((1, 'Way out', 'Left: Close, Back or Cancel. Android has none, back and the handle do it.'), (2, 'Title or field', '17 semibold in the middle. A list you can search has the field instead.'), (3, 'One action', 'Right, or nothing. Never Done: a choice applies when you tap it.'),
                                       (4, 'Sections of rows', 'The same rows as on a page, in the same box. One state instead: loading, empty, failed.'), (5, 'One thing pinned', 'A button or a switch. The list fades out above it.'), (6, 'Nothing else', 'A sheet doesn’t open a sheet. It goes deeper inside, with Back.')))
    mini = lambda f, k: f'<div style="width: 201px; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 13px; font-weight: 600; color: {SEC}">{k}</span>{P.phone(normalize(f(L), "v2-ios-"), [], BLU, 0.5, L)}</div>'
    return (f'<div style="display: flex; gap: 40px; align-items: flex-start">{box}<div style="width: 330px; display: flex; flex-direction: column; gap: 16px">{legend}</div>'
            f'<div style="flex: 1; display: flex; justify-content: space-between">{mini(U.branch, "Branch")}{mini(U.project, "Project")}{mini(U.tasks, "Background tasks")}{mini(U.artifacts, "Artifacts")}</div></div>')


def spec():
    T_ = P.table
    three = rowf(ph(U.search(L), 'List, opened', 'Half the screen, or less when there is less in it.', marks=[(24, 400, 866, '24'), (378, 400, 866, '378', 'l')]), ph(U.search(L, 'full'), 'List, grown', 'Scroll, pull the grabber or tap the field. Close joins the field.', marks=[(16, 62, 866, '16'), (386, 62, 866, '386', 'l')]),
                 ph(U.location(L), 'Short', 'As tall as its content. It doesn’t grow, so it has no grabber.'), ph(P.context(L), 'Short, with more in it', 'The same rule: it ends where its content ends.'), ph(P.new_auto(L), 'Form', 'Full from the start. Once you typed something, a swipe can’t close it.'))
    states = rowf(ph(U.artifacts(L, loading=True), 'Loading', 'Only for the network, and only when nothing is stored. As high as the rows.'), ph(U.artifacts(L), 'Content', 'Fades in where the bars were, 200 ms. The sheet keeps its height.'), ph(U.empty(L), 'Empty', 'What will be here, in one line.'), ph(U.art_error(L), 'Failed', 'What failed, why, one button.'),
                  ph(U.tasks(L), 'Already on the phone', 'No bars: search, projects, tasks, model, Add Context.'))
    andr = rowf(*(ap(f(), k, x) for f, k, x in ((U.and_search, 'Search', 'Material’s sheet, half open.'), (lambda: U.and_branch(True), 'Branch, loading', 'New worktree already works.'), (U.and_branch, 'Branch', 'Rows in Material’s segments.'), (U.and_tasks, 'Background tasks', 'Title on the left, no close button.'), (U.and_art, 'Artifacts', 'Material’s filter chips.'))))
    rules = T_(['', 'Closes', 'The page behind', 'Lasts'], [
        ('Banner', 'When it is no longer true, or ×', 'Works', 'Until then'), ('Toast', 'By itself, or a swipe down', 'Works', f'{UE["toast"]["plain"] // 1000} s, {UE["toast"]["withAction"] // 1000} s with an action'), ('Suggestions', 'Go on typing, tap outside', 'Works', '–'), ('Menu', 'Tap an action or outside', 'Waits', '–'),
        ('Panel', 'Answer it', 'Scrolls', 'Until answered'), ('Sheet', 'Swipe, outside, Close', 'Waits, dimmed by the system', '–'), ('Alert', 'Only its buttons', 'Waits', '–'), ('Full screen', 'Close, or a swipe down', 'Hidden', '–')], ['18%', '34%', '27%', '21%'])
    look = T_(['', 'Banner, toast, suggestions, panel', 'Sheet, full screen', 'Menu, alert'], [
        ('Drawn by', 'Us, one part each', 'The system’s container, our content', 'The system, all of it'), ('Surface', 'Glass on iPhone, a raised surface on Android', 'The system’s', 'The system’s'), ('Edge', '16 from the screen', 'Content 16 from the sheet, 16 more in a box', 'The system’s'),
        ('Corners', '22, a toast is a capsule', 'The system’s; boxes 22 and 20', 'The system’s'), ('Text', '17, 15 and 13; Android 16 and 14', 'Title 17, rows 16 and 13; Android 22, 16, 14', 'The system’s'), ('Buttons', 'Toast and banner 36, panel 50', 'Header 44, pinned 50, in a row 36', 'Two at most'),
        ('Colour', 'Amber needs you, coral failed, blue opens', 'The same', 'Coral for what can’t be undone'), ('Motion', 'Up 8 and fade, 200 ms', 'The system’s; rows fade 200 ms', 'The system’s'), ('Reduce Motion', 'Fade', 'The system’s', 'The system’s')], ['14%', '31%', '32%', '23%'])
    c2 = lambda a, b: f'<span style="display: flex; flex-direction: column; gap: 2px"><span style="{MONO}; font-size: 12px; color: {INK}">{a}</span><span style="font-size: 13px; line-height: 18px; color: {SEC}">{b}</span></span>'
    parts = T_(['', 'iPhone', 'Android'], [
        ('Sheet', c2('PocketIonModalSheet', '46 places set a height, 6 sheets use the frame'), c2('PocketIonModalSheet', '27 sheets, 16 use the frame. Drawn by hand')),
        ('Alert', c2('.alert', '14 use it, 3 are drawn by hand'), c2('PocketIonConfirmDialog, PocketIonModalDialog', '15 use them, 2 don’t. Drawn by hand')),
        ('Menu', c2('Menu', 'A drawn one nobody uses goes away'), c2('DropdownMenu', 'A drawn one goes away with the popover')),
        ('Banner', c2('PocketIonStatusBanner', 'Five banners, each its own frame'), c2('PocketIonStatusBanner', 'Most use it, five don’t')),
        ('Toast', c2('PocketIonToast', 'One already'), c2('The app’s Snackbar', 'A second Snackbar and 2 system toasts go away')),
        ('Suggestions', c2('PocketIonSuggestionPanel', 'Two lists, each its own frame'), c2('PocketIonSuggestionPanel', 'Three')),
        ('Full screen', c2('PocketIonFullScreenFrame', 'Three share a frame, pictures and text don’t'), c2('PocketIonFullScreenFrame', 'Two different bars')),
        ('Every number', c2('PocketIonPopupSpec', 'Change it once, every popup follows'), c2('PocketIonPopupSpec', 'The same names'))], ['16%', '42%', '42%'])
    say = T_(['', ''], [
        ('One at a time', 'A new sheet replaces the old one. An alert may stand over a sheet. A toast waits until the sheet is closed; inside it, the row itself changes.'),
        ('Menu or sheet', 'Fixed actions, eight at most: menu. Things people made, or more than fit: sheet. So Project becomes a sheet and ••• stays a menu.'),
        ('Alert or nothing', 'If it can be undone, do it and offer Undo in the toast. Ask only when it can’t.'),
        ('Words of an alert', 'A question that names the thing: “Delete conversation?”. One sentence on what is lost. The button repeats the verb: Delete.'),
        ('Panel or sheet', 'The agent asks: panel, the chat has to stay readable. You ask: sheet.'),
        ('Not over a page', 'If it says how things are, it is part of the page: a banner or a row.')], ['20%', '80%'])
    two = lambda a, b: f'<div style="display: flex; justify-content: space-between; align-items: flex-start"><div style="width: 786px">{a}</div><div style="width: 786px">{b}</div></div>'
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 64px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Popups</h1>
  <span style="font-size: 15px; color: {SEC}">Which one to use, and what it is made of.</span></div>
  <div>{h2("Which one", "Take the first that fits. From left to right they interrupt more.")}{eight()}</div>
  <div>{h2("One frame for every sheet", "Six places. A new sheet fills them in and draws nothing itself.")}{frame()}</div>
  <div>{h2("Three sizes")}{three}</div>
  <div>{h2("States", "The frame draws them, not the sheet.")}{states}</div>
  {two(h2("How they behave") + rules, h2("When two could fit") + say)}
  {two(h2("How they look") + look, h2("One part each", "Under each name: what is there today.") + parts)}
  <div>{h2("Android", "The same frame in Material’s own sheet.")}{andr}</div>
</div>"""


if __name__ == '__main__':
    page('v2-ds-sheets', 'PocketIon v5 · Popups', spec(), 1720, 4794, 'dark', bg='#0B0C0E')
    print('which ok')
