"""Apple Watch when the path breaks. The Watch has no network of its own: Watch ↔ iPhone (Bluetooth / Wi-Fi via
WatchConnectivity) ↔ internet ↔ host. Name the broken link, because each has a different fix:

  Host offline   iPhone fine, MacBook asleep        → name with a coral dot; Cloud keeps working
  No network     iPhone near but has no internet    → wifi.slash "No network"; fix: iPhone's Wi-Fi / cellular
  No iPhone      Watch can't reach iPhone            → iphone.slash "No iPhone"; fix: bring iPhone nearby

Reading stays (cached, grey rings). Approving never queues: the ask locks until the whole path is up. Messages may
queue, and say so ("Queued"), until they are sent or given up ("Not sent").
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

lock = lambda: fi('lock', 11, SOFT)
queued = lambda rest: f'<span><span style="color: {AMBER}; {B}">Queued</span> · {rest}</span>'
BROKEN = {'no_iphone': lambda: chip(iphone_slash() + word_('No iPhone')), 'no_network': lambda: chip(wifi_slash() + word_('No network')),
          'host_offline': lambda: left_btn('laptop', 'MacBook', CORAL)}


def home(kind):
    """The same rows in each state, so the boards compare one-to-one."""
    if kind in BROKEN:
        top = (BROKEN[kind](), mic_btn())
    else:
        top = (left_btn(), speak())
    if kind in ('no_iphone', 'no_network'):
        why, age = ('for iPhone', '8m') if kind == 'no_iphone' else ('No network', '4m')
        rows = (row(GREY(), 'Retry budget', queued(why), 'v2-watch-chat-queued.dc.html')
                + row(GREY(dot_c=AMBER), 'Add rate limiter', lock() + 'Needs approval', 'v2-watch-approve-blocked.dc.html')
                + row(GREY(), 'Dark mode', f'Cached · {age} ago'))
    elif kind == 'host_offline':
        rows = (row(GREY(dot_c=AMBER), 'Add rate limiter', lock() + 'MacBook offline') + row(SPIN(), 'Dark mode', 'Cloud · 2 of 5') + row(UNREAD(), 'Fix flaky test', 'Done · 12m'))
    else:
        rows = (row(ASK(), 'Add rate limiter', 'Needs approval · 3m', sub_c=AMBER) + row(SPIN(), 'Dark mode', 'Cloud · 2 of 5') + row(UNREAD(), 'Fix flaky test', 'Done · 12m'))
    return frame('PocketIon', *top, shapes(rows))


def notice(icon, title, body):
    return (f'<div role="status" style="border-radius: 18px; background: {PLAT}; padding: {PAD}px; display: flex; flex-direction: column; gap: {PAIR}px"><span style="display: flex; align-items: center; gap: 7px; {F15}; {B}; white-space: nowrap">{icon}{title}</span>'
            f'<span style="{F13}; color: {SOFT}">{body}</span></div>')


def devices(kind):
    if kind == 'no_iphone':
        d = notice(iphone_slash(15), 'No iPhone', 'Bring iPhone nearby. Last synced 12m ago.')
        rows, op = row(tile('laptop'), 'MacBook Pro', 'Online 12m ago') + row(tile('cloud'), 'Cloud', 'Always on'), .45
    else:
        d = notice(wifi_slash(15), 'No network', 'Connect iPhone to Wi-Fi or cellular.')
        rows, op = row(tile('laptop'), 'MacBook Pro', 'Can’t reach', sub_c=CORAL) + row(tile('cloud'), 'Cloud', 'Can’t reach', sub_c=CORAL), .7
    return frame('PocketIon', back('v2-watch-home-no-iphone.dc.html'), titled('Devices'), shapes(d + f'<div style="display: flex; flex-direction: column; gap: {SIB}px; opacity: {op}">{rows}</div>'))


titled = lambda s: f'<span style="flex: 1; padding-left: {SIB + 2}px; {F15}; {B}">{s}</span>'


def approve_blocked(kind):
    ic_, why = (iphone_slash(13), 'Needs iPhone to approve') if kind == 'no_iphone' else (wifi_slash(13), 'iPhone has no network')
    return approve(bottom=locked(status(ic_, why)))


def chat_queued(state='queued'):
    if state == 'queued':
        tail = f'<span style="display: flex; align-items: center; gap: 4px; {F13}; color: {SOFT}">{ic("clock", 11, AMBER, 2.4)}{queued("for iPhone")}</span>'
    else:
        tail = f'<span style="display: flex; align-items: center; gap: 4px; {F13}; color: {SOFT}">{ic("clock", 11, CORAL, 2.4)}<span style="color: {CORAL}; {B}">Not sent</span>·<span style="color: {INK}; {B}">Send again</span></span>'
    mine = bubble('Use the system accent color', True) + f'<span style="align-self: flex-end">{tail}</span>'
    return frame('Dark mode', back(), REPLY(), words(status(ring(14, 2 / 5, '#808288', TRK, prompt=False), 'Cached · 8m ago') + say('Swapping hard-coded colors for tokens.') + mine))


if __name__ == '__main__':
    wpage('v2-watch-home-no-iphone', 'Watch v2 · Home · No iPhone', home('no_iphone'))
    wpage('v2-watch-home-no-network', 'Watch v2 · Home · iPhone has no network', home('no_network'))
    wpage('v2-watch-home-host-offline', 'Watch v2 · Home · MacBook offline', home('host_offline'))
    wpage('v2-watch-devices-no-iphone', 'Watch v2 · Devices · No iPhone', devices('no_iphone'))
    wpage('v2-watch-devices-no-network', 'Watch v2 · Devices · iPhone has no network', devices('no_network'))
    wpage('v2-watch-approve-blocked', 'Watch v2 · Approve · needs iPhone', approve_blocked('no_iphone'))
    wpage('v2-watch-approve-blocked-network', 'Watch v2 · Approve · iPhone has no network', approve_blocked('no_network'))
    wpage('v2-watch-chat-queued', 'Watch v2 · Conversation · Queued reply', chat_queued())

    row1 = line(mini('Normal', 'Everything up', 'Host circle, Hold to speak, live rows.', home('normal')),
                mini('Host offline', 'MacBook asleep', 'The name comes back with a coral dot. Its asks lock; Cloud keeps working. Fix: wake the Mac or switch.', home('host_offline')),
                mini('No network', 'iPhone near, no internet', 'Rows cached; a reply waits on the iPhone. Fix: iPhone’s Wi-Fi or cellular.', home('no_network'), True),
                mini('No iPhone', 'Watch can’t reach iPhone', 'Rows cached; a new task waits on the Watch. Fix: bring iPhone nearby.', home('no_iphone'), True),
                note('Name the broken link', ['Same place as the host circle, no banner.', 'Icon + two words say which link is down, so the fix is obvious.', 'Tap it → Devices, which says what to do in one sentence.',
                                              'Rings turn grey and stop; subtitles say <b>Cached · 8m ago</b>.', 'Asks keep their amber dot (still true) but show a lock: nothing to press now.']))
    row2 = line(mini('Devices', 'No iPhone', 'One sentence, then the last known hosts, greyed.', devices('no_iphone'), True),
                mini('Devices', 'No network', 'Both “Can’t reach” — unlike Host offline, where Cloud is one tap away.', devices('no_network'), True),
                mini('Approve', 'Without iPhone', 'Read the command. The button is locked, with the reason above it. No Deny either.', approve_blocked('no_iphone'), True),
                mini('Approve', 'iPhone has no network', 'Same lock, different reason. It unlocks by itself when the path is back.', approve_blocked('no_network'), True),
                note('Approving never waits in a queue', ['Allow and Deny need the whole path: Watch ↔ iPhone ↔ internet ↔ host.', 'Missing any link → locked before the user touches it. No “Allowed” that never arrived, no approval landing 30 minutes later.',
                                                          'No Retry button: the lock follows the connection by itself.']))
    row3 = line(mini('New task', 'Without iPhone', 'The mic opens Watch dictation, the system’s own page. Its Done sends: the row says “Queued · for iPhone”.', home('no_iphone')),
                mini('Reply', 'Queued', 'Dashed bubble + “Queued · for iPhone”. A normal bubble once the host has it.', chat_queued()),
                mini('Reply', 'Not sent', 'Given up (15 min on the Watch, or the iPhone stopped retrying): coral, with Send again.', chat_queued('failed'), True),
                note('Messages may wait, and say so', ['Replies and new tasks queue: on the Watch (No iPhone) or on the iPhone (No network / Host offline).', 'States: <b>Queued</b> → normal bubble (the host accepted it) or <b>Not sent</b> (given up) with Send again.',
                                                       'A reply older than 15 minutes is not delivered late: it turns Not sent.', 'A new task shows on the home screen with “Queued · for iPhone” until the conversation exists.']))
    matrix = table(['', 'Normal', 'Host offline', 'iPhone · no network', 'No iPhone'], [
        ('Left control', 'Host icon; the name hides after 3 s (v2-ds-watch-hosts)', 'Coral dot · MacBook, the name stays', 'wifi.slash · No network', 'iphone.slash · No iPhone'),
        ('Home', 'Live; work spins', 'That host’s rows “MacBook offline”; Cloud live', 'All rows “Cached · 4m ago”, grey rings', 'All rows “Cached · 8m ago”, grey rings'),
        ('Approve', 'Deny · Hold to allow', 'That host’s asks locked: “MacBook is offline”', 'Locked: “iPhone has no network”', 'Locked: “Needs iPhone to approve”'),
        ('Devices', 'Switchable', 'MacBook “Offline”, Cloud switchable', 'All hosts “Can’t reach”', 'Last known hosts, greyed'),
        ('Speak', 'Hold, release', 'Hold, release', 'Hold, release if the iPhone can transcribe, else Watch dictation', 'Watch dictation'),
        ('Send', 'Bubble or row appears', 'It says “Queued · MacBook offline”', 'It says “Queued · No network”', 'It says “Queued · for iPhone”')])
    rl = rules([('Decide once', 'WatchLinkState = ok · hostOffline(host) · phoneNoNetwork · phoneUnreachable. Order: WCSession not reachable → phoneUnreachable (even if a cached snapshot says otherwise); else the snapshot’s phoneOnline == false → phoneNoNetwork; else the session’s host offline → hostOffline. One value drives the control, the rows, the locks and the toasts.'),
                ('Approvals', 'sendMessage with a reply handler only. No transferUserInfo, no optimistic state; “Allowed” only after the iPhone replies. On error: failure haptic + “Not sent · Try again”. iPhone side: drop approval commands older than 30 s or whose stepIndex is no longer the pending step.'),
                ('Messages', 'sendVoiceReply / createVoiceTask may queue (transferUserInfo) with an id. The Watch keeps them as Queued until the snapshot shows the iPhone’s outbox state for that id: accepted → normal bubble, failed → Not sent. Older than 15 min and still on the Watch → cancel the transfer, Not sent.'),
                ('Voice', 'iPhone unreachable → a tap on the mic opens Watch dictation. Never show “Transcribing” while nothing is listening on the other side.'),
                ('Words', 'No iPhone · No network · Cached · 8m ago · Queued · for iPhone · Needs iPhone to approve · iPhone has no network · Not sent · Send again. No “WCSession”, “RPC”, “outbox”, “reachability”.')], 170)
    spec('v2-ds-watch-offline', 'PocketIon v3 · Watch when the path breaks', 'Watch · when the path breaks', 'The Watch reaches the agent only through the iPhone. Say which link is down, keep reading, never queue an approval, and let messages wait honestly.', 2060,
         row1, row2, row3, sec('State matrix', matrix), sec('Rules', rl))
    print('watch offline ok')
