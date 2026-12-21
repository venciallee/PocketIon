"""Apple Watch when the path breaks. The Watch has no network of its own: Watch ↔ iPhone (Bluetooth / Wi-Fi via
WatchConnectivity) ↔ internet ↔ host. Name the broken link, because each has a different fix:

  Host offline   iPhone fine, MacBook asleep        → chip "● MacBook" coral (unchanged); Cloud keeps working
  No network     iPhone near but has no internet    → chip "wifi.slash No network"; fix: iPhone's Wi-Fi / cellular
  No iPhone      Watch can't reach iPhone            → chip "iphone.slash No iPhone"; fix: bring iPhone nearby

Reading stays (cached, marked "Cached · 8m", rings grey and still). Approving never queues: the dock locks until the
whole path is up. Messages may queue, and say so ("Queued"), until they are sent or given up ("Not sent").
All values are synthetic placeholders (AGENTS.md)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_la_watch as WL

ring, SILVER, TRK, AMB, EMR = WL.ring, WL.SILVER, WL.TRK, WL.AMB, WL.EMR
WW, WH, WBG, PLAT, WSEC = WL.WW, WL.WH, WL.WBG, WL.PLAT, WL.WSEC
wpage, wtop, wglass_btn, wchip, wbtn, wbottom = WL.wpage, WL.wtop, WL.wglass_btn, WL.wchip, WL.wbtn, WL.wbottom
CORAL_G, MUTED, BODY = '#F48A81', '#808288', '#D4D6DA'


def svg(inner, size, color, sw=2.0):
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{sw}" '
            f'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" style="flex: none">{inner}</svg>')


def iphone_slash(size=14, color=CORAL_G):
    return svg('<path d="M9.5 2.5H14.5A2.5 2.5 0 0 1 17 5V13M17 18.5A2.5 2.5 0 0 1 14.5 21.5H9.5A2.5 2.5 0 0 1 7 19V7"/>'
               '<path d="M3.5 3.5 20.5 20.5"/>', size, color, 2.1)


def wifi_slash(size=14, color=CORAL_G):
    return svg('<path d="M2.5 9.2a14 14 0 0 1 19 0M5.6 12.6a9.5 9.5 0 0 1 12.8 0M9 16a4.5 4.5 0 0 1 6 0"/>'
               f'<circle cx="12" cy="19.3" r="1.1" fill="{color}" stroke="none"/>'
               '<path d="M3.5 3.5 20.5 20.5" stroke="#15171C" stroke-width="4.6"/><path d="M3.5 3.5 20.5 20.5"/>', size, color, 2.1)


def lock(size=11, color=MUTED):
    return fi('lock', size, color)


GREY_RING = lambda size=24, dot_c=None: ring(size, 4 / 7, MUTED, TRK, prompt_color=MUTED, dot_color=dot_c)


def chip_state(kind):
    """The 30pt status capsule, top-left. Tapping it opens Devices (W02) in every state."""
    if kind == 'no_iphone':
        inner = iphone_slash(14) + '<span style="white-space: nowrap">No iPhone</span>'
    elif kind == 'no_network':
        inner = wifi_slash(14) + '<span style="white-space: nowrap">No network</span>'
    elif kind == 'host_offline':
        inner = dot(CORAL_G, 7) + 'MacBook'
    else:
        inner = dot(EMR, 7) + 'MacBook'
    return wchip(inner, 'v2-watch-devices.dc.html')


def mic_btn():
    return wglass_btn(ic('mic', 16), 'New request by voice', 'v2-watch-voice.dc.html')


def row(lead, title, sub, href='v2-watch-chat.dc.html', title_c=None):
    tc = f' color: {title_c};' if title_c else ''
    return (f'<a href="{href}" style="display: flex; align-items: center; gap: 9px; min-height: 54px; padding: 0 10px; border-radius: 18px; background: {PLAT}; text-decoration: none; box-sizing: border-box">{lead}'
            f'<span style="flex: 1; min-width: 0; display: flex; flex-direction: column; line-height: 1.2"><span style="font-size: 14.5px; font-weight: 600; white-space: nowrap; overflow: hidden; text-overflow: ellipsis;{tc}">{title}</span>'
            f'<span style="display: flex; align-items: center; gap: 4px; font-size: 12.5px; color: {WSEC}; white-space: nowrap; overflow: hidden">{sub}</span></span></a>')


def queued(rest):
    return f'<span style="color: {AMB}; font-weight: 600">Queued</span><span>· {rest}</span>'


def home(kind):
    """W01 in each state. Same three rows, so the four boards compare one-to-one."""
    rows = []
    if kind in ('no_iphone', 'no_network'):
        why = 'for iPhone' if kind == 'no_iphone' else 'No network'
        age = '8m' if kind == 'no_iphone' else '4m'
        rows.append(row(GREY_RING(), 'Retry budget', queued(why), 'v2-watch-chat-queued.dc.html'))
        rows.append(row(GREY_RING(dot_c=AMB), 'Add rate limiter', f'{lock()}<span>Needs approval</span>', 'v2-watch-approve-blocked.dc.html'))
        rows.append(row(GREY_RING(), 'Dark mode settings', f'<span style="color: {MUTED}">Cached · {age} ago</span>'))
        rows.append(row(ring(24, 1, EMR, TRK, prompt_color=SILVER), 'Fix flaky test', 'Done · 12m'))
    elif kind == 'host_offline':
        rows.append(row(GREY_RING(dot_c=AMB), 'Add rate limiter', f'{lock()}<span>MacBook offline</span>', 'v2-watch-approve.dc.html'))
        rows.append(row(ring(24, 1 / 5, SILVER, TRK), 'Dark mode settings', 'Cloud · 2 of 5 done'))
        rows.append(row(ring(24, 1, EMR, TRK, prompt_color=SILVER), 'Fix flaky test', 'Done · 12m'))
    else:
        rows.append(row(ring(24, 4 / 7, SILVER, TRK, dot_color=AMB), 'Add rate limiter', f'<span style="color: {AMB}">Needs approval · 3m</span>', 'v2-watch-approve.dc.html'))
        rows.append(row(ring(24, 1 / 5, SILVER, TRK), 'Dark mode settings', 'Cloud · 2 of 5 done'))
        rows.append(row(ring(24, 1, EMR, TRK, prompt_color=SILVER), 'Fix flaky test', 'Done · 12m'))
    return (wtop(chip_state(kind), mic_btn())
            + f'<div style="position: absolute; left: 8px; right: 8px; top: 48px; display: flex; flex-direction: column; gap: 6px">{"".join(rows)}</div>')


# ---------------------------------------------------------------- W02 · Devices: say what broke, how to fix it
def back(href='v2-watch-home-no-iphone.dc.html'):
    return wglass_btn(ic('back', 16, sw=2.4), 'Back', href)


def dev(glyph, name, sub, sub_c, sel=False):
    chk = f'<span style="color: {SILVER}">{ic("check", 16, SILVER, 2.6)}</span>' if sel else ''
    return (f'<div aria-disabled="true" style="width: 100%; display: flex; align-items: center; gap: 9px; min-height: 52px; padding: 0 12px 0 8px; border-radius: 18px; background: {PLAT}; box-sizing: border-box">{glyph}'
            f'<span style="flex: 1; display: flex; flex-direction: column; line-height: 1.2"><span style="font-size: 14.5px; font-weight: 600">{name}</span><span style="font-size: 12.5px; color: {sub_c}">{sub}</span></span>{chk}</div>')


def diag(icon, title, body):
    return (f'<div role="status" style="border-radius: 16px; background: {PLAT}; padding: 10px 12px 11px; display: flex; flex-direction: column; gap: 4px">'
            f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13.5px; font-weight: 700; white-space: nowrap">{icon}{title}</span>'
            f'<span style="font-size: 12.5px; line-height: 1.3; color: {WSEC}">{body}</span></div>')


def devices(kind):
    head = wtop(back('v2-watch-home-no-iphone.dc.html' if kind == 'no_iphone' else 'v2-watch-home-no-network.dc.html'),
                '<span style="font-size: 15px; font-weight: 600; margin-right: auto; margin-left: 10px">Devices</span>')
    lap = lambda tn: badge('dark', tn, 'laptop', 30, 26, 14)
    cloud = lambda tn: badge('dark', tn, 'cloud', 30, 26, 14)
    if kind == 'no_iphone':
        d = diag(iphone_slash(15), 'iPhone not connected', 'Bring iPhone nearby to sync live status.')
        lst = (f'<span style="padding: 2px 4px 0; font-size: 12px; color: {MUTED}">Last synced 12m ago</span>'
               f'<div style="display: flex; flex-direction: column; gap: 6px; opacity: 0.45">'
               f'{dev(lap("neutral"), "MacBook Pro", "Online 12m ago", WSEC, True)}{dev(cloud("neutral"), "Cloud", "Always on", WSEC)}</div>')
    else:
        d = diag(wifi_slash(15), 'iPhone has no network', 'Connect iPhone to Wi-Fi or cellular.')
        lst = (f'<div style="display: flex; flex-direction: column; gap: 6px; opacity: 0.7">'
               f'{dev(lap("coral"), "MacBook Pro", "Can’t reach", CORAL_G, True)}{dev(cloud("coral"), "Cloud", "Can’t reach", CORAL_G)}</div>')
    return head + f'<div style="position: absolute; left: 8px; right: 8px; top: 48px; display: flex; flex-direction: column; gap: 6px">{d}{lst}</div>'


# ---------------------------------------------------------------- W08 · Approve: read it, but nothing to press
def approve_blocked(kind):
    icon = iphone_slash(13) if kind == 'no_iphone' else wifi_slash(13)
    why = 'Needs iPhone to approve' if kind == 'no_iphone' else 'iPhone has no network'
    top = f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 12px; display: flex; flex-direction: column; gap: 8px">
    <div style="display: flex; align-items: center; gap: 7px; font-size: 12.5px; color: {WSEC}">{app_icon('dark', 20, 6)}<span style="flex: 1">PocketIon</span><span>12m ago</span></div>
    <span style="font-size: 15px; font-weight: 700; line-height: 1.2">Allow load test?</span>
    <span style="{MONO}; font-size: 11.5px; line-height: 1.35; color: {BODY}; background: rgba(255,255,255,0.08); border-radius: 10px; padding: 6px 8px; white-space: pre">vegeta attack\n  -rate=2000/s</span>
  </div>'''
    reason = (f'<div role="status" style="height: 28px; display: flex; align-items: center; justify-content: center; gap: 6px; font-size: 12.5px; font-weight: 600; color: {WSEC}; white-space: nowrap">{icon}{why}</div>')
    locked = (f'<button disabled aria-disabled="true" aria-label="Hold to allow, unavailable: {why}" style="height: 40px; border-radius: 20px; background: rgba(255,255,255,0.08); '
              f'border: 1px solid rgba(255,255,255,0.08); box-sizing: border-box; color: {MUTED}; display: flex; align-items: center; justify-content: center; gap: 7px; font-size: 14px; font-weight: 600">'
              f'{lock(13)}Hold to allow</button>')
    return top + wbottom(reason + locked)


# ---------------------------------------------------------------- W07 · Voice without iPhone: Watch dictation, then it queues
def voice_offline(kind='no_iphone'):
    note = 'Sends when iPhone is back' if kind == 'no_iphone' else 'Sends when iPhone is online'
    icon = iphone_slash(13, WSEC) if kind == 'no_iphone' else wifi_slash(13, WSEC)
    return f'''
  <div style="position: absolute; left: 0; right: 0; top: 14px; display: flex; flex-direction: column; align-items: center; gap: 1px; text-align: center">
    <span style="font-size: 11.5px; color: {WSEC}">Reply to</span>
    <span style="display: flex; align-items: center; gap: 3px; font-size: 13.5px; font-weight: 600">Dark mode settings{ic('chev_d', 12, WSEC, 2.6)}</span></div>
  <div style="position: absolute; left: 12px; right: 12px; top: 66px; display: flex; flex-direction: column; align-items: center; gap: 12px">
    <span role="status" style="height: 26px; padding: 0 10px; border-radius: 13px; display: flex; align-items: center; gap: 6px; font-size: 12px; font-weight: 600; color: {WSEC}; white-space: nowrap; {WL.WGLASS}">{icon}{note}</span>
    <p style="margin: 0; text-align: center; font-size: 14px; line-height: 1.3; color: {BODY}">“Use the system accent color”</p>
  </div>
  <div style="position: absolute; left: 0; right: 0; bottom: 14px; display: flex; justify-content: center; gap: 18px">
    <button aria-label="Cancel" style="width: 42px; height: 42px; border-radius: 21px; background: {PLAT}; display: flex; align-items: center; justify-content: center">{ic('close', 17, SILVER, 2.4)}</button>
    <a href="v2-watch-chat-queued.dc.html" aria-label="Send, queues until iPhone is back" style="width: 42px; height: 42px; border-radius: 21px; background: #F4F5F6; color: #08090A; display: flex; align-items: center; justify-content: center">{ic('up', 19, '#08090A', 2.6)}</a>
  </div>'''


def toast(text):
    return (f'<div role="status" style="position: absolute; left: 50%; top: 12px; transform: translateX(-50%); z-index: 5; height: 30px; padding: 0 12px; border-radius: 15px; '
            f'display: flex; align-items: center; gap: 6px; font-size: 13px; font-weight: 600; white-space: nowrap; background: rgba(40,41,45,0.96); border: 1px solid rgba(255,255,255,0.14)">'
            f'{ic("clock", 13, AMB, 2.2)}{text}</div>')


# ---------------------------------------------------------------- W03 · Chat: the bubble says it hasn't gone yet
def chat_queued(state='queued', why='Waiting for iPhone'):
    top = wtop(back(), f'<span style="display: flex; align-items: center; gap: 6px; font-size: 13px; color: {MUTED}">{ring(18, 2 / 5, MUTED, TRK, prompt=False)}2/5</span>')
    if state == 'queued':
        tail = f'<span style="color: {AMB}; font-weight: 600">Queued</span><span style="color: {WSEC}">· {why}</span>'
    else:
        tail = (f'<span style="color: {CORAL_G}; font-weight: 600">Not sent</span><span style="color: {WSEC}">·</span>'
                f'<button style="font-size: 12px; font-weight: 600; color: {SILVER}; text-decoration: underline; text-underline-offset: 2px">Send again</button>')
    bubble = (f'<div style="align-self: flex-end; max-width: 150px; border-radius: 16px 16px 4px 16px; background: rgba(255,255,255,0.10); border: 1px dashed rgba(255,255,255,0.22); '
              f'padding: 7px 10px; font-size: 13.5px; line-height: 1.3; color: {BODY}">Use the system accent color</div>'
              f'<div style="align-self: flex-end; display: flex; align-items: center; gap: 4px; font-size: 12px; white-space: nowrap">{ic("clock", 11, AMB if state == "queued" else CORAL_G, 2.4)}{tail}</div>')
    return top + f'''
  <div style="position: absolute; left: 12px; right: 12px; top: 50px; display: flex; flex-direction: column; gap: 7px">
    <span style="font-size: 15px; font-weight: 700; line-height: 1.2">Dark mode settings</span>
    <p style="margin: 0; font-size: 13.5px; line-height: 1.3; color: {BODY}">Swapping hard-coded colors for tokens.</p>
    <span style="font-size: 12px; color: {MUTED}">Cached · 8m ago</span>
    {bubble}
  </div>'''


wpage('v2-watch-home-no-iphone', 'Watch v2 · Agents · No iPhone', home('no_iphone'))
wpage('v2-watch-home-no-network', 'Watch v2 · Agents · iPhone has no network', home('no_network'))
wpage('v2-watch-home-host-offline', 'Watch v2 · Agents · MacBook offline', home('host_offline'))
wpage('v2-watch-devices-no-iphone', 'Watch v2 · Devices · iPhone not connected', devices('no_iphone'))
wpage('v2-watch-devices-no-network', 'Watch v2 · Devices · iPhone has no network', devices('no_network'))
wpage('v2-watch-approve-blocked', 'Watch v2 · Approve · needs iPhone', approve_blocked('no_iphone'))
wpage('v2-watch-approve-blocked-network', 'Watch v2 · Approve · iPhone has no network', approve_blocked('no_network'))
wpage('v2-watch-voice-offline', 'Watch v2 · Voice · Watch dictation, queues', voice_offline())
wpage('v2-watch-chat-queued', 'Watch v2 · Conversation · Queued reply', chat_queued())


# ---------------------------------------------------------------- spec board
D = T['dark']
S_ = 1.15


def mini(n, title, see, body, bad=False):
    w, h = round(WW * S_), round(WH * S_)
    col = CORAL_G if bad else D['ink']
    return (f'<div style="width: {w}px; flex: none; display: flex; flex-direction: column; gap: 10px">'
            f'<div style="display: flex; flex-direction: column; gap: 4px; min-height: 92px"><span style="font-size: 13px; font-weight: 700; color: {col}">{n} · {title}</span>'
            f'<span style="font-size: 12px; line-height: 1.45; color: {D["sec"]}">{see}</span></div>'
            f'<div style="width: {w}px; height: {h}px; border-radius: 46px; overflow: hidden; border: 1px solid {D["hair2"]}; position: relative; background: {WBG}; color: {D["ink"]}">'
            f'<div style="position: absolute; left: 0; top: 0; width: {WW}px; height: {WH}px; transform: scale({S_}); transform-origin: 0 0; font-family: Inter, system-ui, -apple-system, sans-serif; font-size: 15px">{body}</div></div></div>')


GAP = '<div style="width: 28px; flex: none"></div>'


def note(title, items):
    li = ''.join(f'<li style="margin: 0 0 6px">{x}</li>' for x in items)
    return (f'<div style="flex: 1; min-width: 0; padding-left: 12px; display: flex; flex-direction: column; gap: 8px">'
            f'<span style="font-size: 14px; font-weight: 700">{title}</span><ol style="margin: 0; padding-left: 18px; font-size: 13px; line-height: 1.5; color: {D["body"]}">{li}</ol></div>')


row1 = (mini('Normal', 'Everything up', 'Live rows, spinning work, Hold to allow.', home('normal'))
        + GAP + mini('Host offline', 'MacBook asleep', 'Coral dot on the MacBook chip. Its asks lock; Cloud keeps working. Fix: wake the Mac or switch to Cloud.', home('host_offline'))
        + GAP + mini('No network', 'iPhone near, no internet', 'wifi.slash + “No network”. Rows cached, a reply waits on the iPhone. Fix: iPhone’s Wi-Fi or cellular.', home('no_network'), True)
        + GAP + mini('No iPhone', 'Watch can’t reach iPhone', 'iphone.slash + “No iPhone”. Rows cached, a new task waits on the Watch. Fix: bring iPhone nearby.', home('no_iphone'), True)
        + note('Name the broken link', [
            'Same 30pt chip, no banner: the list keeps three rows above the fold.',
            'Icon + two words say which link is down, so the fix is obvious.',
            'Tap the chip → Devices, which says what to do in one sentence.',
            'Rings turn grey and stop; subtitles say <b>Cached · 8m ago</b>.',
            'Asks keep their amber dot (still true) but show a lock: nothing to press now.']))
row2 = (mini('W02', 'iPhone not connected', 'One sentence, then the last known hosts, greyed, “Last synced 12m ago”. Nothing to switch to.', devices('no_iphone'), True)
        + GAP + mini('W02', 'iPhone has no network', 'MacBook and Cloud both “Can’t reach” — unlike Host offline, where Cloud is still one tap away.', devices('no_network'), True)
        + GAP + mini('W08', 'Ask, without iPhone', 'Read the command. The dock is a locked Hold to allow with the reason above it. No Deny either.', approve_blocked('no_iphone'), True)
        + GAP + mini('W08', 'Ask, iPhone has no network', 'Same lock, different reason and icon. It unlocks by itself when the path is back.', approve_blocked('no_network'), True)
        + note('Approving never waits in a queue', [
            'Allow, Deny, Proceed and Accept all need the whole path: Watch ↔ iPhone ↔ internet ↔ host.',
            'Missing any link → the dock is locked before the user touches it. No “Allowed” that never arrived, no approval landing 30 minutes later.',
            'The ask shows its age (“12m ago”), not “now”.',
            'No Retry button: the lock follows the connection by itself.']))
row3 = (mini('W07', 'Voice without iPhone', 'Watch dictation (system sheet) instead of iPhone transcription. A chip says it will wait.', voice_offline())
        + GAP + mini('W07 → W03', 'After Send', 'Toast “Queued for iPhone”, never “Sent”.', chat_queued() + toast('Queued for iPhone'))
        + GAP + mini('W03', 'Queued reply', 'Dashed bubble + “Queued · Waiting for iPhone”. Becomes a normal bubble once the host has it.', chat_queued())
        + GAP + mini('W03', 'Not sent', 'Given up (15 min on the Watch, or the iPhone stopped retrying): coral “Not sent · Send again”.', chat_queued('failed'), True)
        + note('Messages may wait, and say so', [
            'Replies and new tasks queue: on the Watch (No iPhone) or on the iPhone (No network / Host offline).',
            'States: <b>Queued</b> → normal bubble (the host accepted it) or <b>Not sent</b> (given up) with Send again.',
            'A reply older than 15 minutes is not delivered late: it turns Not sent.',
            'The new-task row shows on Agents with “Queued · for iPhone” until the conversation exists.']))

cols = ['', 'Normal', 'Host offline', 'iPhone · no network', 'No iPhone']
mrows = [('Top chip', 'Emerald dot · MacBook', 'Coral dot · MacBook (as today)', 'wifi.slash · No network', 'iphone.slash · No iPhone'),
         ('Agents list', 'Live; work spins', 'That host’s rows “MacBook offline”; Cloud live', 'All rows “Cached · 4m”, grey rings', 'All rows “Cached · 12m”, grey rings'),
         ('Approve (W08)', 'Hold to allow · Deny · On iPhone', 'That host’s asks locked: “MacBook is offline”', 'Locked: “iPhone has no network”', 'Locked: “Needs iPhone to approve”'),
         ('Devices (W02)', 'Switchable', 'MacBook “Offline”, Cloud switchable', '“iPhone has no network”, all hosts “Can’t reach”', '“iPhone not connected”, last known hosts greyed'),
         ('Voice', 'iPhone transcribes', 'iPhone transcribes', 'iPhone transcribes if it can, else Watch dictation', 'Watch dictation'),
         ('Send a reply', 'As today', 'Toast “Queued · MacBook offline”', 'Toast “Queued · No network”', 'Toast “Queued for iPhone”'),
         ('Bubble / row', 'As today', 'Queued · MacBook offline', 'Queued · No network', 'Queued · Waiting for iPhone')]
th_ = lambda s: f'<th style="text-align: left; padding: 8px 12px; font-size: 12px; font-weight: 600; color: {D["sec"]}; border-bottom: 1px solid {D["hair2"]}">{s}</th>'
td_ = lambda s, b=False: f'<td style="padding: 8px 12px; font-size: 13px; line-height: 1.4; vertical-align: top; border-bottom: 1px solid {D["hair"]}; {"font-weight: 600;" if b else "color: " + D["body"] + ";"}">{s}</td>'
matrix = (f'<table style="border-collapse: collapse; width: 100%"><tr>{"".join(th_(c) for c in cols)}</tr>'
          + ''.join('<tr>' + td_(r[0], True) + ''.join(td_(x) for x in r[1:]) + '</tr>' for r in mrows) + '</table>')

rules = [('Decide once', 'WatchLinkState = ok · hostOffline(host) · phoneNoNetwork · phoneUnreachable. Order: WCSession not reachable → phoneUnreachable (even if a cached snapshot says otherwise); else the snapshot’s phoneOnline == false → phoneNoNetwork; else the session’s host offline → hostOffline. One value drives the chip, the rows, the locks and the toasts.'),
         ('New snapshot field', 'WatchCompanionSnapshot gets phoneOnline (iPhone’s own internet, from its NWPathMonitor port). Without it the Watch would say “MacBook offline” when it’s the iPhone that has no network. Cached age = now − generatedAt.'),
         ('Today’s bug to fix', 'WatchAppStore.sendCommand falls back to transferUserInfo when iPhone isn’t reachable, for every command, including approveCommand. transferUserInfo delivers later, and the iPhone handler doesn’t check the command’s age, so an Allow can land much later on whatever is waiting. approveCommand also sets the row to running and toasts “Allowed” before anything is delivered.'),
         ('Approvals', 'approve / deny / proceedPlan / acceptAllChanges: sendMessage with a reply handler only. No transferUserInfo, no optimistic state; “Allowed” only after the iPhone replies. On error: haptic failure + “Not sent · Try again”. iPhone side: drop approval-class commands older than 30 s or whose stepIndex is no longer the pending step.'),
         ('Messages', 'sendVoiceReply / createVoiceTask may queue (transferUserInfo) with an id. The Watch keeps them as Queued until the snapshot shows the iPhone’s outbox state for that id: accepted → normal bubble, failed → Not sent. Older than 15 min and still on the Watch → cancel the transfer, Not sent.'),
         ('Voice', 'iPhone unreachable → Watch dictation (launchNativeWatchDictationFallback, as today) and the W07 chip. Never show “Thinking” while nothing is listening on the other side.'),
         ('Words', 'No iPhone · No network · Cached · 8m ago · Queued · for iPhone · Needs iPhone to approve · iPhone has no network · Not sent · Send again. No “WCSession”, “RPC”, “outbox”, “reachability”.'),
         ('Sizes', '208×248 pt, 12 pt bottom clearance. Chip 30 pt with a 14 pt glyph. Rows 54 pt / devices 52 pt, 6 pt gaps, 8 pt insets. Locked dock 40 pt (white 8%, ink muted, lock 13 pt) with a 28 pt reason line above it.')]
lst = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {D["hair"]}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {D["body"]}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 30px; color: {D["ink"]}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Watch · when the path breaks</h1>
  <span style="font-size: 15px; color: {D["sec"]}">The Watch reaches the agent only through the iPhone. Say which link is down, keep reading, never queue an approval, and let messages wait honestly.</span></div>
  <div style="display: flex; align-items: flex-start">{row1}</div>
  <div style="display: flex; align-items: flex-start">{row2}</div>
  <div style="display: flex; align-items: flex-start">{row3}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">State matrix</div>{matrix}</div>
  <div><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{lst}</div>
</div>'''
page('v2-ds-watch-offline', 'PocketIon v3 · Watch when the path breaks', body, 1720, 2170, 'dark', bg='#0B0C0E')
print('watch offline ok')
