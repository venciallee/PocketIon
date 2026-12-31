"""Menus: one interaction everywhere.

One trigger (the same glass ••• circle as every other top-bar button; long-press on a row; ⋮ on Android), one native
menu (it grows out of the trigger — no arrow, no pressed disc), one list of conversation actions in a fixed order by
intent, and one way to say what happened (the toast in v2_menu_feedback). Chat ••• and the Home row menu show the same
actions in the same order; each shows only what applies there.

Looked at: a system-style menu (grows from a glass button, groups split by hairlines, a red destructive action alone at the
end, long labels wrap) and quiet monochrome line icons with muted counts. Drawn in PocketIon's tokens.
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_steps_rail as SR
    import v2_menu_feedback as MF

W, H, AW, AH = 390, 844, 412, 915


def ln(inner, size, color, sw=1.8):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{sw}" stroke-linecap="round" '
            f'stroke-linejoin="round" aria-hidden="true" style="flex: none">{inner}</svg>')


S.setdefault('notebook', '<path d="M7.5 3.5h9A1.5 1.5 0 0 1 18 5v14a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19V5a1.5 1.5 0 0 1 1.5-1.5zM4 8h3.5M4 12h3.5M4 16h3.5M11 8h3.5M11 11.5h3.5"/>')
GLYPH = {
    'stop': S['stop_o'],
    'overview': S['diff'],
    'pin': S['pushpin'],
    'unread': S['unread'],
    'rename': S['edit'], 'fork': S['branch'], 'export': S['share'], 'sync': S['refresh'],
    'tasks': S['tasks'],
    'copy': S['copy'],
    'archive': S['archive'],
    'notebook': S['notebook'],
    'delete': S['trash'],
}

# The one list. (group, id, label, zh, icon, where: c = chat •••, l = Home row, note)
ACTIONS = [
    ('Now', 'stop', 'Stop', '停止', 'stop', 'l', 'Only while it runs. In chat, Stop is the composer’s button.'),
    ('Look', 'overview', 'Artifacts', '产物', 'overview', 'c', 'Opens the Artifacts sheet; subtitle = the +/− lines when there are any.'),
    ('Look', 'tasks', 'Background tasks', '后台任务', 'tasks', 'c', 'Opens the Tasks sheet (subagents inside).'),
    ('Look', 'notebook', 'Sync to NotebookLM', '同步到 NotebookLM', 'notebook', 'c', 'Opens the sheet (v2-ds-notebooklm). Always there, connected or not. While it works, how far it is stands under it.'),
    ('Change', 'pin', 'Pin / Unpin', '置顶 / 取消置顶', 'pin', 'cl', 'Toast “Pinned to the top” / “Unpinned”.'),
    ('Change', 'unread', 'Mark as unread / read', '标为未读 / 已读', 'unread', 'l', 'The row’s dot changes in place — no toast.'),
    ('Change', 'rename', 'Rename', '重命名', 'rename', 'cl', 'System alert with a text field; the title changes in place.'),
    ('Change', 'fork', 'Fork ›', '分叉对话 ›', 'fork', 'c', 'Submenu: Current folder / New Git worktree. Opens the new conversation.'),
    ('Change', 'copy', 'Copy ID', '复制 ID', 'copy', 'cl', 'Toast “ID copied”.'),
    ('Put away', 'archive', 'Archive / Unarchive', '归档 / 取消归档', 'archive', 'cl', 'Toast “Archived” + Undo.'),
    ('Put away', 'delete', 'Delete', '删除', 'delete', 'cl', 'Red, always last, confirm dialog (exists). Leaves the chat after.'),
]


def rows_for(where, running=False, pinned=False):
    groups, order = {}, []
    for g, id_, label, zh, icon, w_, note in ACTIONS:
        if where not in w_:
            continue
        if id_ == 'stop' and not running:
            continue
        lab = label.split(' / ')[0] if id_ != 'pin' else ('Unpin' if pinned else 'Pin')
        if id_ == 'unread':
            lab = 'Mark as unread'
        if g not in groups:
            groups[g] = []
            order.append(g)
        groups[g].append((id_, lab))
    return [groups[g] for g in order]


# ---------------------------------------------------------------- iOS: native menu (draws like iOS 26 Liquid Glass)
def ios_menu_panel(th, groups, width=262, sub=None):
    t = T[th]
    red = tone(th, 'coral', True)
    html = ''
    for gi, grp in enumerate(groups):
        if gi:
            html += f'<div style="height: 1px; background: {t["hair2"]}; margin: 6px 18px"></div>'
        for id_, lab in grp:
            c = red if id_ == 'delete' else t['ink']
            chev = ic('chev_r', 14, t['sec'], 2.2) if id_ == 'fork' else ''
            label = lab.replace(' ›', '')
            subtitle = ''
            if id_ == 'overview' and sub:
                subtitle = f'<span style="font-size: 13px; color: {t["sec"]}; {MONO}">{sub}</span>'
            h = 56 if subtitle else 46
            html += (f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 14px; min-height: {h}px; padding: 0 18px; box-sizing: border-box; color: {c}">'
                     f'{ln(GLYPH[id_], 21, c)}<span style="flex: 1; display: flex; flex-direction: column; text-align: left; line-height: 1.25">'
                     f'<span style="font-size: 17px">{label}</span>{subtitle}</span>{chev}</button>')
    return (f'<section role="menu" style="width: {width}px; border-radius: 30px; padding: 8px 0; box-sizing: border-box; {glass(th, True)}">{html}</section>')


def ios_chat_menu(th):
    """Tap ••• → the menu grows out of the button (top-right); the page behind dims slightly."""
    t = T[th]
    panel = ios_menu_panel(th, rows_for('c'), sub='+128 −14')
    dim = f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {rgba("#000000", 0.12 if th == "dark" else 0.04)}; z-index: 4"></div>'
    return MF.ios_chat(th) + dim + f'<div style="position: absolute; right: 12px; top: 56px; z-index: 5">{panel}</div>'


def ios_before(th='light'):
    """Today: the ••• circle turns into a grey disc and a popover with an arrow hangs off it; long labels truncate."""
    t = T[th]
    rows = [('overview', 'Artifacts', True), None, ('rename', 'Rename', False), ('fork', 'Fork', True), ('pin', 'Unpin', False), ('archive', 'Archive', False), None,
            ('sync', 'Sync latest messages', False), ('tasks', 'Background Tasks & Swar…', False), ('copy', 'Copy ID', False)]
    html = ''
    for r in rows:
        if r is None:
            html += f'<div style="height: 1px; background: {t["hair"]}; margin: 2px 0"></div>'
            continue
        id_, lab, ch = r
        html += (f'<div style="display: flex; align-items: center; gap: 12px; height: 44px; padding: 0 14px; font-size: 16px; white-space: nowrap; overflow: hidden">{ln(GLYPH[id_], 20, t["ink"], 2)}'
                 f'<span style="flex: 1">{lab}</span>' + (ic('chev_r', 14, t['sec'], 2.2) if ch else '') + '</div>')
    pop = (f'<div style="position: absolute; right: 12px; top: 112px; width: 262px; z-index: 5; border-radius: 26px; background: {t["card"]}; '
           f'box-shadow: 0 12px 40px rgba(12,13,16,0.16); padding: 4px 0">{html}</div>'
           f'<span aria-hidden="true" style="position: absolute; right: 26px; top: 102px; width: 18px; height: 18px; background: {t["card"]}; transform: rotate(45deg); z-index: 5"></span>'
           f'<span aria-hidden="true" style="position: absolute; right: 12px; top: 56px; width: 44px; height: 44px; border-radius: 22px; background: {rgba(t["ink"], 0.16)}; z-index: 5"></span>')
    return MF.ios_chat(th) + pop


# ---------------------------------------------------------------- iOS: long-press a row on Home → same list
def ios_home_bg(th, pressed=1):
    t = T[th]
    rows = [('amber', 'Add rate limiter', 'Run a command · 3m'), ('blue', 'Dark mode settings', 'Swapping colours for tokens'), ('emerald', 'Fix flaky test', 'Done · 12m')]
    out = ''
    for i, (tn, a, b) in enumerate(rows):
        out += (f'<div style="display: flex; align-items: center; gap: 12px; min-height: 62px; padding: 0 16px; border-radius: 20px; background: {t["card"]}; border: 1px solid {t["hair"]}; '
                f'{"opacity: 0;" if i == pressed else ""}">{dot(tone(th, tn), 8)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{a}</span>'
                f'<span style="font-size: 13px; color: {t["sec"]}">{b}</span></span></div>')
    head = (f'<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between; z-index: 2">'
            f'{gbtn(th, ic("sidebar", 21), "Open sidebar")}{gpill(th, dot(tone(th, "emerald"), 8) + "MacBook Pro", "Host", h=44, pad="0 16px", fs=15, extra="gap: 8px;")}{gbtn(th, ic("search", 20), "Search")}</div>')
    return margins(mist(th, 150) + head + f'<div style="position: absolute; left: 16px; right: 16px; top: 132px; display: flex; flex-direction: column; gap: 8px">'
            f'<span style="font-size: 13px; font-weight: 600; color: {t["sec"]}">Running</span>{out}</div>')


def ios_home_menu(th):
    t = T[th]
    blur = (f'<div aria-hidden="true" style="position: absolute; inset: 0; z-index: 4; backdrop-filter: blur(14px); -webkit-backdrop-filter: blur(14px); '
            f'background: {rgba("#000000", 0.25) if th == "dark" else rgba("#F4F5F7", 0.45)}"></div>')
    preview = (f'<div style="width: 100%; border-radius: 22px; background: {t["card"]}; padding: 14px 16px; box-sizing: border-box; display: flex; flex-direction: column; gap: 6px; '
               f'box-shadow: 0 16px 40px rgba(0,0,0,{0.4 if th == "dark" else 0.14})">'
               f'<span style="display: flex; align-items: center; gap: 8px; font-size: 16px; font-weight: 600">{arc(th, 13, 1.8, t["sec"])}Dark mode settings</span>'
               f'<span style="font-size: 13px; color: {t["sec"]}">Cloud · Running · 2 of 5</span>'
               f'<span style="font-size: 14px; line-height: 1.4; color: {t["body"]}">Swapping hard-coded colors for tokens in the settings screens.</span></div>')
    panel = ios_menu_panel(th, rows_for('l', running=True), width=250)
    return (ios_home_bg(th) + blur
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 190px; z-index: 5; display: flex; flex-direction: column; align-items: flex-start; gap: 10px">{preview}{panel}</div>')


# ---------------------------------------------------------------- Android: M3 dropdown, same list
def and_menu_panel(groups, width=264, sub=None):
    t = T['dark']
    red = tone('dark', 'coral', True)
    html = ''
    for gi, grp in enumerate(groups):
        if gi:
            html += f'<div style="height: 1px; background: rgba(255,255,255,0.10); margin: 8px 0"></div>'
        for id_, lab in grp:
            c = red if id_ == 'delete' else t['ink']
            label = lab.replace(' ›', '')
            trail = ''
            if id_ == 'fork':
                trail = ic('chev_r', 20, t['sec'], 2.2)
            if id_ == 'overview' and sub:
                trail = f'<span style="{MONO}; font-size: 13px; color: {t["sec"]}">{sub}</span>'
            html += (f'<button role="menuitem" style="width: 100%; display: flex; align-items: center; gap: 12px; height: 48px; padding: 0 12px 0 16px; box-sizing: border-box; color: {c}">'
                     f'{ln(S["share_and"] if id_ == "export" else GLYPH[id_], 22, c if id_ == "delete" else t["sec"], 1.9)}<span style="flex: 1; text-align: left; font-size: 16px">{label}</span>{trail}</button>')
    return f'<section role="menu" style="width: {width}px; border-radius: 16px; padding: 8px 0; background: #2B2C2F; box-shadow: 0 6px 24px rgba(0,0,0,0.5)">{html}</section>'


def and_chat_menu():
    return MF.and_chat() + f'<div style="position: absolute; right: 12px; top: 96px; z-index: 5">{and_menu_panel(rows_for("c"), sub="+128 −14")}</div>'


def and_home_menu():
    t = T['dark']
    rows = [('amber', 'Add rate limiter', 'Run a command · 3m', False), ('blue', 'Dark mode settings', 'Swapping colours for tokens', True), ('emerald', 'Fix flaky test', 'Done · 12m', False)]
    out = ''
    for tn, a, b, pr in rows:
        out += (f'<div style="display: flex; align-items: center; gap: 16px; min-height: 72px; padding: 0 16px; border-radius: {20 if pr else 4}px; '
                f'background: {"#2E3545" if pr else "#1B1C1E"}">{dot(tone("dark", tn), 9)}<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px">{a}</span>'
                f'<span style="font-size: 14px; color: {t["sec"]}">{b}</span></span></div>')
    hdr = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">{A.icon_btn(ic("menu", 24, sw=2), "Menu")}'
           f'<span style="flex: 1; font-size: 22px">MacBook Pro</span>{A.icon_btn(ic("search", 22), "Search")}</div>')
    lst = f'<div style="position: absolute; left: 12px; right: 12px; top: 128px; display: flex; flex-direction: column; gap: 2px"><span style="font-size: 14px; font-weight: 500; color: {t["sec"]}; padding: 0 0 8px">Running</span>{out}</div>'
    return bars(hdr + lst) + f'<div style="position: absolute; left: 56px; top: 286px; z-index: 5">{and_menu_panel(rows_for("l", running=True), width=250)}</div>'


AND = dict(family="Roboto, Inter, system-ui, sans-serif", font_size=16)
page('v2-ios-chat-menu-light', 'PocketIon v4 · ••• menu grows from the button (light)', ios_chat_menu('light'), W, H, 'light')
page('v2-ios-chat-menu', 'PocketIon v4 · ••• menu grows from the button', ios_chat_menu('dark'), W, H, 'dark')
page('v2-ios-context-menu-light', 'PocketIon · Long-press a row → the same menu (light)', ios_home_menu('light'), W, H, 'light')
page('v2-ios-context-menu', 'PocketIon · Long-press a row → the same menu', ios_home_menu('dark'), W, H, 'dark')
page('v2-and-chat-menu', 'PocketIon v4 · Android · ⋮ menu', and_chat_menu(), AW, AH, 'dark', **AND)
page('v2-and-context-menu', 'PocketIon v4 · Android · Long-press a row → the same menu', and_home_menu(), AW, AH, 'dark', **AND)


# ---------------------------------------------------------------- spec board
D = T['dark']


def mini(n, title, see, body, th='dark', S=0.5, w0=W, h0=H, fam='Inter, system-ui, -apple-system, sans-serif', fs=15, bad=False):
    t = T[th]
    w, h = round(w0 * S), round(h0 * S)
    col = tone('dark', 'coral', True) if bad else D['ink']
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 80px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 26px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {t["canvas"]}; color: {t["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w0}px; height: {h0}px; transform: scale({S}); transform-origin: 0 0; font-family: {fam}; font-size: {fs}px; color: {t["ink"]}">{body}</div></div></div>')


ARROW = (f'<div aria-hidden="true" style="flex: none; width: 22px; align-self: center; margin-top: 90px; color: {D["muted"]}">'
         f'<svg width="22" height="16" viewBox="0 0 24 16" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"><path d="M2 8h18M14 2l6 6-6 6"/></svg></div>')
GAP = '<div style="width: 22px; flex: none"></div>'
AM = dict(S=0.475, w0=AW, h0=AH, fam='Roboto, Inter, system-ui, sans-serif', fs=16)

row1 = (mini('Before', 'Today', 'The ••• turns into a grey disc, a popover with an arrow hangs off it, “Background Tasks & Swar…” is cut.', ios_before('light'), 'light', bad=True)
        + GAP + mini('1', 'Tap •••', 'The menu grows out of the button. Same glass circle as the left button; no disc, no arrow.', ios_chat_menu('light'), 'light')
        + ARROW + mini('2', 'Tap Pin', 'The menu closes, then one toast says the result.', MF.ios_pinned('light'), 'light')
        + GAP + mini('1', 'Dark', '', ios_chat_menu('dark'))
        + GAP + mini('3', 'Long-press a row on Home', 'The same list, minus what only makes sense in chat. Stop leads while it runs.', ios_home_menu('light'), 'light')
        + GAP + mini('✕', 'When it fails', 'Same toast slot: the reason and Try again.', MF.ios_failed('light'), 'light', bad=True))
row2 = (mini('A', '⋮ menu', 'M3 dropdown anchored to ⋮. Same groups, same order; the count is trailing text.', and_chat_menu(), **AM)
        + GAP + mini('A', 'Long-press a row', 'The same dropdown at the row, replacing the bottom sheet.', and_home_menu(), **AM)
        + GAP + mini('A', 'Result', 'M3 snackbar; Undo only for Archive.', MF.and_chat() + MF.snackbar('Archived', 'Undo'), **AM))

th_ = lambda s: f'<th style="text-align: left; padding: 7px 10px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
td_ = lambda s, b=False: f'<td style="padding: 7px 10px; font-size: 12.5px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600;" if b else "color: " + D["body"] + ";"}">{s}</td>'
yes = lambda b: '●' if b else '—'
def act_cell(ic_, lab):
    return f'<span style="display: inline-flex; align-items: center; gap: 8px">{ln(GLYPH[ic_], 15, D["sec"])}{lab}</span>'


table = (f'<table style="border-collapse: collapse; width: 100%"><tr>{th_("Group")}{th_("Action")}{th_("中文")}{th_("Chat •••")}{th_("Home row")}{th_("After the tap")}</tr>'
         + ''.join('<tr>' + td_(g, True) + td_(act_cell(ic_, lab)) + td_(zh) + td_(yes('c' in w_)) + td_(yes('l' in w_)) + td_(note) + '</tr>'
                   for g, id_, lab, zh, ic_, w_, note in ACTIONS) + '</table>')

take = [('Seen elsewhere', 'The menu grows out of the glass button; groups split by thin lines; the one destructive action is red and alone at the end; long labels wrap.'),
        ('Seen elsewhere', 'Quiet monochrome line icons; counts and extra facts in muted text, never as badges.'),
        ('PocketIon', 'Native menus on both platforms, our tokens, one list of actions in a fixed order, and one toast for results.')]
take_html = ''.join(f'<div style="display: flex; gap: 12px; padding: 7px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 80px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in take)

rules = [('Trigger', 'iOS: the 44 pt Liquid Glass circle with “ellipsis” 17 pt medium — identical to the left button, no fill while open. Rows: long-press. Android: the 48 dp ⋮ icon button; rows: long-press.'),
         ('Presentation', 'iOS: native Menu / contextMenu — it grows from the trigger, no arrow. Android: M3 DropdownMenu anchored to the trigger (or the pressed row). No custom popovers: chat ••• is the only one today (.popover arrowEdge .top + attachmentChipFill overlay).'),
         ('One list', 'Conversation actions live in one shared model (ConversationMenuModel, KMP core-model): groups → items with id, en/zh labels per state, icon key, subtitle, isDestructive, needsConfirm, submenu, surfaces. iOS and Android render it; a parity test keeps them equal.'),
         ('Order', 'Now (Stop) · Look (Artifacts, Background tasks, Sync to NotebookLM) · Change (Pin, Mark as unread, Rename, Fork, Copy ID) · Put away (Archive, Delete). Three groups in chat, none with a single action. A surface shows only what applies; empty groups vanish.'),
         ('Rows', 'Leading 21 pt line icon, 17 pt label in sentence case, 46 pt rows. A subtitle only for a count (Artifacts: +128 −14). A chevron only for a submenu (Fork). Labels wrap, never truncate.'),
         ('Toggles', 'The label says what the tap will do: Pin ↔ Unpin, Mark as unread ↔ Mark as read, Archive ↔ Unarchive; the icon follows.'),
         ('Red', 'Only when data is lost (Delete), always last, with the confirm dialog that exists. Archive is not red.'),
         ('Then', 'The menu closes, then the action runs (drop the 140 ms sleeps). If the result isn’t on screen, one toast says it (v2-ios-menu-pinned / -archived / -failed): one place for the whole app — iOS overlay in the shell, Android SnackbarHost in the root scaffold — fed by store.postActionFeedback(…), so Home, chat and sheets behave the same.'),
         ('Everywhere', 'Automation, artifact, project and queued-message ••• menus use the same trigger, presentation and toast host; their own actions follow the same group idea (look · change · put away).'),
         ('Merged away', 'Android Home’s bottom sheet becomes the dropdown at the row. Its “Copy ›” (name / ID / project) becomes Copy ID; “Pin entire project” lives on the project header menu, as on iOS. “Background Tasks & Swarm” → Background tasks. Export summary and Sync latest messages are gone: the app has neither.'),
         ('Not added', 'No arrows, no pressed discs, no icon-only rows, no header pin glyph, no confirmation for Pin or Archive.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 120px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 28px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Menus · one interaction everywhere</h1>
  <span style="font-size: 15px; color: {D["sec"]}">One trigger, one native menu, one list of actions in a fixed order, one way to say what happened — the same in chat, on Home and in sheets.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 40px; align-items: flex-start">
    <div style="display: flex; align-items: flex-start; flex: none">{row2}</div>
    <div style="flex: 1; min-width: 0"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">What we take</div>{take_html}</div>
  </div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">The one list of conversation actions</div>{table}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-menus', 'PocketIon v4 · Menus, one interaction everywhere', body, 1720, 2330, 'dark', bg='#0B0C0E')
print('menus ok')
