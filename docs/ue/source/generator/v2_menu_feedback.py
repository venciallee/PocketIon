"""Toasts for menu actions (used by v2_menus, which holds the spec board v2-ds-menus).

••• menu actions say what happened. Today Pin / Unpin, Archive, Sync latest messages and Copy ID close the menu with
a selection haptic and nothing else: the result happens somewhere the user can't see (the Home list, the host, the
clipboard). Rule: an action whose result isn't visible on this screen shows one short toast with the result; an action
whose result is visible (Rename, Fork, Artifacts, Background tasks) shows nothing extra.

iOS reuses the capsule toast Home already has for "Copied …" (AgentsHomeViewController, drawer-copy-toast), promoted to
a shared component and drawn in Liquid Glass. Android uses the M3 Snackbar. All values are synthetic (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_ios as I
    import v2_android as A
    import v2_steps_rail as SR

W, H, AW, AH = 390, 844, 412, 915


def pin_glyph(size, color):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="{color}" aria-hidden="true" style="flex: none">'
            '<path d="M8.5 2.8h7l-1.2 6.1 3.9 3.6v1.6h-5.3V21L12 22.2 11.1 21v-6.9H5.8v-1.6l3.9-3.6z"/></svg>')


def archive_glyph(size, color):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="2.1" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style="flex: none">'
            '<rect x="3" y="4" width="18" height="5" rx="1.5"/><path d="M5 9v9.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V9M10 13h4"/></svg>')


# ---------------------------------------------------------------- iOS chat behind the toast
def ios_chat(th):
    t = T[th]
    items = [SR.bubble(th, 'Add a token-bucket limiter to POST /transfers.'),
             SR.fold_line(th, 'Worked for 1h 30m · 6 edits, 12 commands'),
             SR.P(th, 'All checks on PR #42 passed. Merged it into main and synced the local branch.')]
    return (mist(th, 150) + I.nav_chat(th)
            + f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 184px; display: flex; flex-direction: column; justify-content: flex-end; gap: 10px; overflow: hidden">{"".join(items)}</div>'
            + f'<div style="position: absolute; left: 12px; right: 12px; bottom: 28px; z-index: 3">{composer_idle(th, placeholder="Reply…")}</div>')


def ios_toast(th, glyph, text, action=None, tone_=None, bottom=132):
    """Liquid Glass capsule above the composer: glyph + result; an action only when the result can be undone or retried."""
    t = T[th]
    act = ''
    if action:
        act = (f'<span aria-hidden="true" style="width: 1px; height: 18px; background: {t["hair2"]}; margin: 0 2px 0 4px"></span>'
               f'<button style="height: 36px; padding: 0 4px 0 6px; font-size: 14px; font-weight: 600; color: {t["ink"]}">{action}</button>')
    return (f'<div role="status" aria-live="polite" style="position: absolute; left: 50%; bottom: {bottom}px; transform: translateX(-50%); z-index: 6; height: 40px; '
            f'padding: 0 {10 if action else 16}px 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; white-space: nowrap; box-sizing: border-box; {glass(th, True)}">'
            f'{glyph}<span style="font-size: 14px; font-weight: 600; color: {t["ink"]}">{text}</span>{act}</div>')


def ok_pin(th):
    return pin_glyph(15, T[th]['ink'])


def ios_pinned(th):
    return ios_chat(th) + ios_toast(th, ok_pin(th), 'Pinned to the top')


def ios_archived(th):
    return ios_chat(th) + ios_toast(th, archive_glyph(15, T[th]['ink']), 'Archived', 'Undo')


def ios_failed(th):
    t = T[th]
    g = fi('warn', 15, tone(th, 'coral'))
    return ios_chat(th) + ios_toast(th, g, 'Couldn’t pin · MacBook is offline', 'Try again')


def ios_syncing(th):
    return ios_chat(th) + ios_toast(th, arc(th, 14, 1.8, T[th]['sec']), 'Syncing…')


def ios_synced(th):
    return ios_chat(th) + ios_toast(th, ic('check', 15, tone(th, 'emerald', True), 2.6), 'Up to date')


def ios_copied(th):
    return ios_chat(th) + ios_toast(th, ic('copy', 15, T[th]['ink'], 2.1), 'ID copied')


def ios_before(th):
    """Today: the menu closes, a haptic tick, nothing on screen."""
    t = T[th]
    tap = (f'<span aria-hidden="true" style="position: absolute; right: 12px; top: 56px; width: 44px; height: 44px; border-radius: 22px; '
           f'border: 2px dashed {tone(th, "coral")}; box-sizing: border-box; z-index: 5"></span>'
           f'<span style="position: absolute; right: 64px; top: 66px; z-index: 5; font-size: 12px; font-weight: 600; color: {tone(th, "coral", True)}">Pin → ?</span>')
    return ios_chat(th) + tap


# ---------------------------------------------------------------- Android: M3 snackbar
def and_chat():
    t = T['dark']
    items = [f'<div style="align-self: flex-end; max-width: 300px; border-radius: 20px 20px 4px 20px; background: #222326; padding: 12px 16px; font-size: 16px">Add a token-bucket limiter to POST /transfers.</div>',
             SR.fold_line('dark', 'Worked for 1h 30m · 6 edits, 12 commands', plat='and'),
             f'<p style="margin: 0; font-size: 16px; line-height: 1.45; color: {t["ink"]}">All checks on PR #42 passed. Merged it into main and synced the local branch.</p>']
    hdr = (f'<div style="position: absolute; left: 4px; right: 4px; top: 40px; height: 64px; display: flex; align-items: center; gap: 4px">'
           f'{A.icon_btn(ic("arrow_back", 24, sw=2), "Back")}<div style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 22px">Add rate limiter</span>'
           f'<span style="font-size: 14px; color: {t["sec"]}">ledger-svc · main</span></div>{A.icon_btn(ic("more_v", 22), "More options")}</div>')
    return hdr + (f'<div style="position: absolute; left: 16px; right: 16px; top: 112px; bottom: 200px; display: flex; flex-direction: column; justify-content: flex-end; gap: 12px; overflow: hidden">{"".join(items)}</div>'
                  + A.input_bar_idle(placeholder='Reply…'))


def snackbar(text, action=None):
    """M3 Snackbar: inverse surface, one line, 48dp, above the input bar; action in the inverse primary."""
    act = f'<button style="height: 40px; padding: 0 12px; font-size: 14px; font-weight: 500; color: #255CE6">{action}</button>' if action else ''
    return (f'<div role="status" aria-live="polite" style="position: absolute; left: 12px; right: 12px; bottom: 140px; z-index: 6; min-height: 48px; border-radius: 8px; background: #E6E7EA; '
            f'color: #1A1B1E; display: flex; align-items: center; justify-content: space-between; padding: 0 4px 0 16px; box-sizing: border-box; box-shadow: 0 4px 12px rgba(0,0,0,0.35)">'
            f'<span style="font-size: 14px">{text}</span>{act}</div>')


AND = dict(family="Inter, Roboto, system-ui, sans-serif", font_size=16)
page('v2-ios-menu-pinned-light', 'PocketIon v4 · ••• Pin → “Pinned to the top” (light)', ios_pinned('light'), W, H, 'light')
page('v2-ios-menu-pinned', 'PocketIon v4 · ••• Pin → “Pinned to the top”', ios_pinned('dark'), W, H, 'dark')
page('v2-ios-menu-archived-light', 'PocketIon v4 · ••• Archive → “Archived · Undo” (light)', ios_archived('light'), W, H, 'light')
page('v2-ios-menu-failed-light', 'PocketIon v4 · ••• Pin failed → reason + Try again (light)', ios_failed('light'), W, H, 'light')
page('v2-and-menu-pinned', 'PocketIon v4 · Android · Pin → snackbar', and_chat() + snackbar('Pinned to the top'), AW, AH, 'dark', **AND)
page('v2-and-menu-archived', 'PocketIon v4 · Android · Archive → snackbar with Undo', and_chat() + snackbar('Archived', 'Undo'), AW, AH, 'dark', **AND)


print('menu feedback ok')
