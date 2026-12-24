"""Apple Watch home, control row: which host, and a new task by voice.

The name speaks when there is news, then steps back. When a host connects, is switched to, or comes back, its name
shows for 3 s; then the left control settles to a circle and the voice button grows into a pill, Hold to speak.
A tap on the circle brings the name back for 3 s; a tap on the name opens Devices. The two controls swap widths
(32 ↔ 148), and their icons are pinned to the edges, so neither moves under a finger.
Several hosts: Devices starts with All hosts. Picking one goes back, filters the list and shows the new name for 3 s.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *
from v2_watch_offline import titled, lock
import v2_watch_first_sync as FS

R_LIMIT = lambda sub, c=AMBER: row(ASK(), 'Add rate limiter', sub, 'v2-watch-chat-ask.dc.html', sub_c=c)
R_DARK = lambda sub: row(ring(24, 2 / 5, INK, TRK), 'Dark mode', sub)
R_GO = lambda sub: row(SPIN(), 'Upgrade Go', sub)
R_FLAKY = lambda sub: row(UNREAD(), 'Fix flaky test', sub, 'v2-watch-chat-done.dc.html')
MACBOOK = R_LIMIT('Needs approval · 3m') + R_FLAKY('Done · 12m')
ALL = R_LIMIT(f'Approve<span style="color: {SOFT}"> · MacBook Pro</span>') + R_GO('Mac mini · 1 of 3') + R_DARK('Cloud · 2 of 5')
MINI = R_GO('1 of 3 done') + row(READ(), 'Ledger metrics', 'Done · 40m')
home = lambda l, r, rows: frame('PocketIon', l, r, shapes(rows))
connected = lambda: home(left_btn('laptop', 'MacBook Pro', more=True), mic_btn(), MACBOOK)
settled = lambda: home(left_btn(), speak(), MACBOOK)
all_hosts = lambda: home(left_btn('stack', dot_c=None), speak(), ALL)
switched = lambda: home(left_btn('desktop', 'Mac mini', more=True), mic_btn(), MINI)
broken = lambda: home(left_btn('laptop', 'MacBook Pro', CORAL), mic_btn(), row(GREY(dot_c=AMBER), 'Add rate limiter', lock() + 'MacBook offline') + R_FLAKY('Done · 12m'))


def devices():
    pick = 'v2-watch-home-switched.dc.html'
    rows = (row(tile('stack'), 'All hosts', '2 running', pick, ic('check', 16, INK, 2.8)) + row(tile('laptop'), 'MacBook Pro', 'Online', pick, sub_c=EMERALD)
            + row(tile('desktop'), 'Mac mini', '1 running', pick, sub_c=EMERALD) + row(tile('cloud'), 'Cloud', '1 running', pick))
    return frame('PocketIon', back(), titled('Devices'), shapes(rows))


def motion():
    """13 s loop: connect → name 3 s → settle → tap the circle → name 3 s → settle. Still image = the settled state."""
    L = Loop('wh', 13)
    a1, b1, t, b2, z = 1.6, 4.6, 7.0, 10.45, 12.7     # name out · settle · tap · settle · reset
    m = .35
    w = lambda lo, hi: [(0, lo), (1.2, lo), (a1, hi), (b1, hi), (b1 + m, 32), (t + .1, 32), (t + .1 + m, hi), (b2, hi), (b2 + m, 32), (z, 32), (13, lo)]
    lw = L.an('width: $px', w(106, 148), 'width: 32px;')
    rw = L.an('width: $px', [(0, 32), (b1, 32), (b1 + m, 148), (t + .1, 148), (t + .1 + m, 32), (b2, 32), (b2 + m, 148), (z + .2, 148), (13, 32)], 'width: 148px;')
    on = lambda *s, base=0, up=.2, down=.12: L.an('opacity: $', [(0, 0)] + sum([[(x, 0), (x + up, 1), (y, 1), (y + down, 0)] for x, y in s], []) + [(13, 0)], f'opacity: {base};', 'linear')
    name = on((a1 - .2, b1), (t + .25, b2))
    lab = on((b1 + .2, t + .05), (b2 + .2, z), base=1)
    sync = L.an('opacity: $', [(0, 1), (1.2, 1), (1.35, 0), (12.8, 0), (13, 1)], 'opacity: 0;', 'linear')
    live = on((1.25, z), base=1)
    return (band('PocketIon') + L.tap(26, ROW_Y + 16, t)
            + f'<div class="{lw}" style="{SHELL} left: {EDGE}px; overflow: hidden">{lay(sync, dot(BLUE_, 7) + "Syncing…", TXT + "; left: 9px; gap: 7px")}{lay(live, host_icon("laptop"), "left: 6px; top: 6.5px")}{lay(name, "MacBook Pro" + CHEV, TXT + "; left: 31px; gap: 7px")}</div>'
            + f'<div class="{live}"><div class="{rw}" style="{SHELL} right: {EDGE}px; overflow: hidden">{lay(lab, "Hold to speak", TXT + "; left: 13px")}<span style="position: absolute; right: 7px; top: 7px; display: flex">{ic("mic", 16)}</span></div></div>'
            + f'<div class="{live}">{shapes(MACBOOK)}</div><div class="{sync}">{shapes(card(*FS.WAIT, button("Sync now", off=True)))}</div>' + L.style())


if __name__ == '__main__':
    wpage('v2-watch-home', 'Watch v2 · Home', settled())
    wpage('v2-watch-home-connected', 'Watch v2 · Home · Just connected, name for 3 s', connected())
    wpage('v2-watch-home-motion', 'Watch v2 · Home · Connect, name, settle, tap (13 s loop)', motion())
    wpage('v2-watch-home-all-hosts', 'Watch v2 · Home · All hosts', all_hosts())
    wpage('v2-watch-home-switched', 'Watch v2 · Home · Switched to Mac mini', switched())
    wpage('v2-watch-devices', 'Watch v2 · Devices', devices())
    row1 = line(mini('0 s', 'Connected, or tapped', 'The name says which host. Voice is ready, as a circle.', connected()),
                mini('3 s', 'Settled', 'The name steps back, Hold to speak takes its room. Neither icon moves.', settled()),
                mini('Live', 'The whole change', 'Plays on the canvas: connect, settle, tap the circle, settle again.', motion()),
                mini('Any time', 'A link breaks', 'The name comes back and stays: it is the news. Voice returns to a circle.', broken(), True),
                note('The name speaks when there is news', ['Shown for 3 s when a host connects, is switched to, or comes back — and whenever you tap the circle.', 'Not on every wrist raise: same host, still healthy → open settled.',
                                                            'Icons are pinned to the edges, so a finger already on its way still lands on the right button.', 'For 300 ms after the change, the strip that changed owner ignores taps: a late tap on the name can’t start a recording.']))
    row2 = line(mini('1', 'Tap circle, tap name', 'Devices. All hosts first, then each host with its state.', devices()),
                mini('2', 'Pick Mac mini', 'Back at once, list filtered, name for 3 s. That is the confirmation.', switched()),
                mini('All', 'All hosts', 'Everything that needs you, from any host. Rows say which one.', all_hosts()),
                mini('Voice', 'New task', 'While you hold, it says where the task will run. See v2-ds-watch-voice.', voice_page('Mac mini') + finger()),
                note('Switching is one choice, shared with the iPhone', ['Pick on the Watch and the iPhone follows, and the other way round, as today.', 'One host only: no chevron and nothing to open. A second tap folds the name away.',
                                                                         'In All hosts, a new task goes to the host you used last, if it is online. The voice page always says which.', 'Starting a task never changes the choice.']))
    rl = rules([('Left control', '32 pt high. Settled: a circle with the host icon (laptop, desktop, cloud, stacked for All hosts) and a 6 pt status dot, emerald. With its name: up to 148 pt, truncates at the end, chevron when there is another host. Tap the circle → name for 3 s. Tap the name → Devices. While a link is broken the first tap opens Devices, which says how to fix it.'),
                ('Speak', 'Circle 32 pt → pill 148 × 32 pt with “Hold to speak” on the left and the mic on the right, where it already was. The two controls swap widths, 8 pt apart.'),
                ('Timing', '3 s, counted from when the name is fully out. The change is the standard Swap (v2-ds-watch-standard): widths move in 0.35 s, the old words fade in 0.12 s, the new ones over the last 0.2 s. If a finger is down, wait until it lifts.'),
                ('VoiceOver', 'Labels don’t change with the shape: “MacBook Pro, online” and “New task by voice”. With VoiceOver on, one activation opens Devices: the name has already been read. No announcement when it settles.'),
                ('Filter', 'The Watch list follows the choice. Before, it showed every host’s conversations whatever the control said. Approvals from other hosts still arrive as notifications.'),
                ('Rows in All hosts', 'Name first: “Mac mini · 1 of 3”. An ask: “Approve · MacBook Pro”. With a single host chosen, no host name.'),
                ('Offline host', 'Stays in Devices with a coral “Offline”; picking it says so and changes nothing. If the chosen host goes offline, its name comes back with a coral dot and stays.')])
    spec('v2-ds-watch-hosts', 'PocketIon v4 · Watch hosts and a new task', 'Watch · hosts and a new task', 'The host’s name shows for 3 s, then makes room for Hold to speak. Tap the circle to see it again, tap the name to switch.', 1320,
         row1, row2, sec('Rules', rl))
    print('watch hosts ok')
