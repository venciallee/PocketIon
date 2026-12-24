"""Apple Watch home before it knows any host: the first sync, no answer, and signed out on iPhone.

The left control always says what the Watch is connected to: Syncing… / Not synced / No iPhone / Not paired / a host.
"Hold to speak" appears only when there is a host to send a task to. The card says the one thing to do.
"Syncing…" is only shown while a sync is really running (isRefreshingFromPhone, the cold-wake retry, or the session
still activating); before this it stayed on for as long as the iPhone was reachable and nothing had arrived.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

WAIT = ('Waiting for iPhone', 'Open PocketIon on iPhone to sync.')
CHIP = {'syncing': lambda: chip(dot(BLUE_, 7) + word_('Syncing…')), 'idle': lambda: chip(dot('#808288', 7) + word_('Not synced')), 'unpaired': lambda: chip(dot(CORAL, 7) + word_('Not paired'))}
syncing = lambda: frame('PocketIon', CHIP['syncing'](), '', shapes(card(*WAIT, button('Sync now', off=True))))
no_answer = lambda: frame('PocketIon', CHIP['idle'](), '', shapes(card(*WAIT, button('Sync now'))))
sign_in = lambda: frame('PocketIon', CHIP['unpaired'](), '', shapes(card('Sign in on iPhone', 'Open PocketIon on iPhone to sign in or pair.', button('Sync now'))))
empty = lambda: frame('PocketIon', left_btn(), speak(), shapes(card('No active agents', 'Start one by voice.')))
ready = lambda: frame('PocketIon', left_btn(), speak(), shapes(row(ASK(), 'Add rate limiter', 'Needs approval · 3m', sub_c=AMBER) + row(SPIN(), 'Dark mode', 'Cloud · 2 of 5') + row(UNREAD(), 'Fix flaky test', 'Done · 12m')))


def before():
    """The first shipped version, for the spec only, at its own sizes."""
    btn = f'<button style="height: 34px; border-radius: 17px; background: {WHITE}; color: {ON_WHITE}; display: flex; align-items: center; justify-content: center; font-size: 14px; font-weight: 600; margin-top: 10px">Sync now</button>'
    g = f'height: 32px; box-sizing: border-box; border-radius: 16px; display: flex; align-items: center; {glass("dark")};'
    return (band('Agents', 10) + f'<div style="position: absolute; left: 14px; right: 14px; top: 34px; display: flex; justify-content: space-between"><span style="{g} gap: 7px; padding: 0 10px; font-size: 13px; font-weight: 600">{dot(BLUE_, 7)}Syncing…</span><span style="{g} width: 32px; justify-content: center">{ic("mic", 16)}</span></div>'
            f'<div style="position: absolute; left: 8px; right: 8px; top: 72px; border-radius: 18px; background: {PLAT}; padding: 10px 12px; box-sizing: border-box; display: flex; flex-direction: column">'
            f'<span style="display: flex; align-items: center; gap: 7px; font-size: 14.5px; font-weight: 600; white-space: nowrap">{app_icon("dark", 20, 6)}Waiting for iPhone</span>'
            f'<span style="margin-top: 6px; font-size: 12px; line-height: 15px; color: {SOFT}">Install the matching PocketIon app on iPhone to sync.</span>{btn}</div>')


if __name__ == '__main__':
    wpage('v2-watch-home-first-sync-busy', 'Watch v2 · Home · Syncing for the first time', syncing())
    wpage('v2-watch-home-first-sync', 'Watch v2 · Home · Nothing came back', no_answer())
    wpage('v2-watch-home-sign-in', 'Watch v2 · Home · Signed out on iPhone', sign_in())
    wpage('v2-watch-home-empty', 'Watch v2 · Home · A host, nothing running', empty())
    row1 = line(mini('Before', 'Crowded, and at odds', '“Syncing…” never ends, voice has nowhere to send, the card says install.', before(), True),
                mini('1', 'Syncing', 'Blue dot while a sync is really running. Sync now waits, dimmed. No voice yet.', syncing()),
                mini('2', 'Nothing came back', 'The control stops saying Syncing. One thing to do, one button.', no_answer()),
                mini('3', 'Signed out on iPhone', 'Synced, but no host. Same page, different sentence.', sign_in()),
                mini('4', 'A host, nothing running', 'Hold to speak appears with the first host: now it has somewhere to run.', empty()),
                mini('5', 'A host, with work', 'The list. Top row: v2-ds-watch-hosts.', ready()))
    states = table(['', 'Condition', 'Left control', 'Voice', 'Card', 'Button'], [
        ('Syncing', 'No snapshot yet, and: session activating, request in flight, or cold-wake retry pending', 'Blue dot · Syncing…', '—', 'Waiting for iPhone · Open PocketIon on iPhone to sync.', 'Sync now, dimmed'),
        ('Nothing came back', 'No snapshot yet, no sync running', 'Grey dot · Not synced; iphone.slash · No iPhone when it isn’t reachable', '—', 'Same words', 'Sync now'),
        ('Signed out', 'Snapshot arrived, devices is empty', 'Coral dot · Not paired', '—', 'Sign in on iPhone · Open PocketIon on iPhone to sign in or pair.', 'Sync now'),
        ('A host', 'Snapshot arrived, devices is not empty', 'Host circle (v2-ds-watch-hosts), or the broken link (v2-ds-watch-offline)', 'Shown', 'Rows; when empty: No active agents · Start one by voice.', '—')])
    rl = rules([('Title', 'PocketIon, not Agents. The iPhone and Android conversation list is already headed PocketIon, and on the phone “Agents” means custom agents in Settings.'),
                ('Syncing…', 'Tied to a real sync, and held for at least 600 ms so a fast failure doesn’t flicker. No toast: the control says it.'),
                ('Voice', 'Shown only when hasSyncedFromPhone && !snapshot.devices.isEmpty. Hidden, not greyed out. Before that a spoken task would queue as “iPhone offline” with nowhere to run.'),
                ('Words', '“Open PocketIon on iPhone to sync.” is right whether or not the app is installed. isCompanionAppInstalled may lag on Xcode installs, as the iPhone side already notes for isWatchAppInstalled. The unlock-after-restart sentence stays.'),
                ('Moves', 'Between states 1 and 2 nothing shifts: only the dot, the word and the button’s opacity change. When a host arrives, the card fades to the rows and voice fades in.'),
                ('Sizes', 'v2-ds-watch-standard: 16 pt under the control row, 12 pt padding, heading 17, text 15, button 40.')])
    spec('v2-ds-watch-first-sync', 'PocketIon v4 · Watch before it knows a host', 'Watch · before it knows a host', 'Left says what the Watch is connected to. Right appears when there is somewhere to send a task. The card says the one thing to do.', 1200,
         row1, sec('States', states), sec('Rules', rl))
    print('watch first sync ok')
