"""Apple Watch voice: hold the pill and speak, let go and it's sent, slide off and it isn't.

There is no page to check the words on and no Send to tap: letting go is the send. While the finger is down the
control row stays where it is and changes in place, and the page says the two ways out. On release the page is gone at
once; the new row (or your bubble, in a conversation) carries on: Transcribing… → the words.
A quick tap works too, for anyone who can't hold: tap, speak, tap again. Same page, same place.
Walkie-Talkie on Apple Watch works the same way: hold to talk, or tap once and tap again.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

HOST = 'Mac mini'
holding = lambda: voice_page(HOST) + finger()
sliding = lambda: voice_page(HOST, 'off') + finger(112, 156)
hands_free = lambda: voice_page(HOST, 'tap')
replying = lambda: voice_page('Add rate limiter', title='Reply', word='To') + finger()
R_WAIT = row(ring(24, 1 / 12, INK, TRK), 'New task', 'Transcribing…')
R_NEW = row(ring(24, 1 / 12, INK, TRK), 'Health check', 'Starting…')
R_GO, R_MET = row(SPIN(), 'Upgrade Go', '1 of 3 done'), row(DONE(), 'Ledger metrics', 'Done · 40m')
home = lambda *r, top=None: frame('PocketIon', *(top or (left_btn('desktop'), speak())), shapes(''.join(r)))
ready, sent, landed = (lambda: home(R_GO, R_MET)), (lambda: home(R_WAIT, R_GO, R_MET)), (lambda: home(R_NEW, R_GO, R_MET))
replied = lambda: frame('Add rate limiter', back(), REPLY(), words(worked('Worked 39s', ('run', 'Ran go test ./ratelimit')) + say('Tests pass. The load test needs your OK.') + bubble('Use one thousand per second') + step('edit', 'Editing config.yaml', live=True)))


def motion():
    """14 s loop: hold → speak → let go → the row carries on; then hold → slide off → let go → nothing sent."""
    A, R, W, A2, OFF, R2, Z = 1.4, 4.4, 5.9, 8.2, 9.9, 11.2, 14
    L = Loop('wv', Z)
    m = .35
    at_home, at_voice = L.show((0, A), (R + .1, A2), (R2 + .1, Z)), L.show((A + .05, R), (A2 + .05, R2))
    on_, off_ = L.show((A + .12, R), (A2 + .12, OFF)), L.show((OFF + .05, R2))
    bars_c = L.show((OFF + .05, R2), up=.12)
    T0, T1 = 'none', 'translateY(8px) scale(.97)'
    lst = L.an('transform: $', [(0, T0), (A, T0), (A + m, T1), (R, T1), (R + m, T0), (A2, T0), (A2 + m, T1), (R2, T1), (R2 + m, T0), (Z, T0)])
    down = L.an('transform: translateY($px)', [(0, 0), (R + .1, 0), (R + .1 + m, 62), (13.4, 62), (13.75, 0), (Z, 0)])
    gone = 'opacity: 0; transform: translateY(-12px) scale(.96)'
    new = L.an('$', [(0, gone), (R + .1, gone), (R + .1 + m, 'opacity: 1; transform: none'), (13.4, 'opacity: 1; transform: none'), (13.6, 'opacity: 0; transform: none'), (Z, gone)], 'opacity: 0;')
    w0, w1 = L.show((0, W), (13.8, Z)), L.show((W + .05, 13.8))
    sm, ok = 'opacity: 0; transform: scale(.4)', 'opacity: 1; transform: none'
    arrow = L.an('$', [(0, sm), (A + .1, sm), (A + m, ok), (R, ok), (R + .15, sm), (A2 + .1, sm), (A2 + m, ok), (OFF, ok), (OFF + .15, sm), (Z, sm)], 'opacity: 0;')
    hollow = L.show((OFF + .05, R2), up=.12)
    off = 'opacity: 0; transform: rotate(-60deg) scale(.5)'
    x_in = L.an('$', [(0, off), (A, off), (A + .3, ok), (R, ok), (R + .2, off), (A2, off), (A2 + .3, ok), (R2, ok), (R2 + .2, off), (Z, off)], 'opacity: 0;')
    bars = ''
    for i, h in enumerate(BARS):
        d = (len(BARS) - 1 - i) * .016
        k = L.an('transform: scaleY($)', [(0, 0), (A + .02 + d, 0), (A + m + d, 1), (R, 1), (R + .15, 0), (A2 + .02 + d, 0), (A2 + m + d, 1), (OFF, 1), (OFF + .15, .22), (R2, .22), (R2 + .12, 0), (Z, 0)], 'transform: scaleY(0);')
        bars += (f'<span class="{k}" style="position: relative; display: flex; align-items: center; height: 22px"><span class="wvlive" style="width: 3px; height: {h}px; border-radius: 2px; background: {INK}; '
                 f'animation-duration: {[.46, .62, .53, .71, .58, .49, .66][i % 7]}s; animation-delay: -{i * .13:.2f}s"></span><span class="{bars_c}" style="position: absolute; left: 0; top: 0; width: 3px; height: 22px; border-radius: 2px; background: {CORAL}"></span></span>')
    L.css.append('.wvlive{animation: wvl .5s ease-in-out infinite alternate}@keyframes wvl{from{transform: scaleY(.45)}to{transform: scaleY(1.1)}}.wvspin{animation: wvs 1s linear infinite}@keyframes wvs{to{transform: rotate(360deg)}}')
    touch = 'opacity: $'.replace('$', '')
    F0, FP = 'opacity: 0; transform: scale(1.5)', 'opacity: 1; transform: none'
    slid = 'opacity: 1; transform: translate(-66px, 100px)'
    fg = L.an('$', [(0, F0), (A - .3, F0), (A, FP), (R, FP), (R + .25, F0), (A2 - .3, F0), (A2, FP), (OFF - .3, FP), (OFF + .15, slid), (R2, slid), (R2 + .25, 'opacity: 0; transform: translate(-66px, 100px) scale(1.5)'), (R2 + .3, F0), (Z, F0)], 'opacity: 0;')
    press = L.an('transform: scale($)', [(0, 1), (A - .02, 1), (A + .12, .965), (R, .965), (R + .15, 1), (A2 - .02, 1), (A2 + .12, .965), (OFF, .965), (OFF + .15, 1), (Z, 1)])
    pill_ = (f'<div class="{press}" style="{SHELL} right: {EDGE}px; width: {PILL_W}px">' + lay(hollow, '', f'inset: -1px; border-radius: 16px; border: 1px solid {CORAL}')
             + lay(at_home, 'Hold to speak', TXT + '; left: 13px') + f'<span style="position: absolute; left: 13px; top: 4px; display: flex; gap: 3.6px">{bars}</span>'
             + lay(at_home, ic('mic', 16), 'right: 7px; top: 7px; display: flex')
             + lay(arrow, ic('up', 15, ON_WHITE, 2.8), f'right: 2px; top: 2px; width: 26px; height: 26px; border-radius: 13px; background: {WHITE}; display: flex; align-items: center; justify-content: center')
             + lay(hollow, '', f'right: 2px; top: 2px; width: 26px; height: 26px; box-sizing: border-box; border-radius: 13px; border: 1.5px solid {CORAL}') + '</div>')
    circle_ = (f'<div style="{SHELL} left: {EDGE}px; width: {CTRL}px">' + lay(hollow, '', f'inset: -1px; border-radius: 16px; background: {CORAL}') + lay(at_home, host_icon('desktop'), 'left: 6px; top: 6.5px')
               + lay(x_in, ic('close', 15, INK, 2.4), 'left: 7.5px; top: 7.5px; display: flex') + lay(hollow, ic('close', 15, ON_WHITE, 2.8), 'left: 7.5px; top: 7.5px; display: flex') + '</div>')
    p = f'left: {WORD}px; right: {WORD}px'
    where = f'<span style="{F13}; color: {SOFT}; white-space: nowrap">On <span style="color: {INK}; {B}">{HOST}</span></span>'
    two = lambda a, b, c=INK: f'<span style="display: block; {F17}; {B}; color: {c}">{a}</span><span style="display: block; margin-top: 8px">{soft(b)}</span>'
    body = (lay(at_voice, where, f'{p}; top: {BODY_Y - 2}px') + lay(on_, two('Release to send', 'Slide off to cancel.'), f'{p}; top: {BODY_Y + 22}px') + lay(off_, two('Release to cancel', 'Slide back to go on.', CORAL), f'{p}; top: {BODY_Y + 22}px'))
    at = f'position: absolute; left: {EDGE}px; right: {EDGE}px; top: {BODY_Y}px'
    first = f'<div style="position: relative; height: 54px"><div class="{w0}" style="position: absolute; inset: 0">{R_WAIT}</div><div class="{w1}" style="position: absolute; inset: 0">{R_NEW}</div></div>'
    rows = (f'<div class="{at_home}" style="position: absolute; inset: 0"><div class="{lst}" style="position: absolute; inset: 0"><div class="{new}" style="{at}">{first}</div>'
            f'<div class="{down}" style="{at}; display: flex; flex-direction: column; gap: {SIB}px">{R_GO}{R_MET}</div></div></div>')
    names = band('').replace('></span><span', f'><span class="{at_home}" style="position: absolute; white-space: nowrap">PocketIon</span><span class="{at_voice}" style="white-space: nowrap">New task</span></span><span', 1).replace('overflow: hidden; ', '', 1)
    return rows + names + circle_ + pill_ + body + f'<span class="{fg}" style="position: absolute; inset: 0">{finger()}</span>' + L.style()


if __name__ == '__main__':
    wpage('v2-watch-voice-listening', 'Watch v2 · Speak · Holding: let go to send', voice_page(HOST))
    wpage('v2-watch-voice-cancel', 'Watch v2 · Speak · Slid off: let go to cancel', voice_page(HOST, 'off'))
    wpage('v2-watch-voice-tap', 'Watch v2 · Speak · Hands free, after a quick tap', hands_free())
    wpage('v2-watch-voice', 'Watch v2 · Speak · Reply', voice_page('Add rate limiter', title='Reply', word='To'))
    wpage('v2-watch-home-sent', 'Watch v2 · Home · Sent, being transcribed', sent())
    wpage('v2-watch-voice-motion', 'Watch v2 · Speak · Hold, let go; hold, slide off (14 s loop)', motion())
    row1 = line(mini('1', 'Hold', 'Recording starts as the finger lands.', ready() + finger()),
                mini('2', 'Speak', 'The row changes in place. The page says the two ways out.', holding()),
                mini('3', 'Let go: sent', 'Home at once. The new row carries on by itself.', sent()),
                mini('4', 'The words', 'What it heard becomes the title. Tap to read it all.', landed()),
                mini('Or', 'Slide off: cancelled', 'Coral, with a tick on the wrist. Slide back and it goes on. Let go and nothing is sent.', sliding(), True),
                mini('Live', 'Both ways', 'Plays on the canvas: v2-watch-voice-motion.', motion()))
    row2 = line(mini('Tap', 'Hands free', 'A quick tap keeps listening. Tap again to send, or the circle to cancel.', hands_free()),
                mini('Reply', 'Hold to reply', 'The same, from a conversation.', replying()),
                mini('Reply', 'Let go: sent', 'Your words land as a bubble under the last reply.', replied()),
                note('Letting go is the send', ['Before: tap, speak, wait, read, tap Send. Now: hold, speak, let go.', 'The words are no longer checked before they go. You see them right after, and anything risky still stops for your approval.',
                                                'Every pill with a mic is held; every other pill is tapped.', 'Walkie-Talkie on the Watch works the same way, with a tap-to-talk option for people who can’t keep a finger down. Here a quick tap is that option: no setting to find.']))
    tl = table(['When', 'What', 'How'], [
        ('Finger lands', 'Recording and Swap start together', 'Start haptic. The mic becomes a white arrow; bars grow out of its side, right to left, 16 ms apart. They stay flat until the microphone delivers sound, so moving bars mean it is hearing you.'),
        ('0–350 ms', 'The page changes', 'Host → ✕. The list fades, moves down 8 pt, scales to 97%. “On Mac mini”, “Release to send” rise 8 pt. Move curve.'),
        ('Lifted within 0.3 s', 'That was a tap', 'Keep listening, hands free. Only the words change: “Tap to send”.'),
        ('16 pt off the pill', 'Cancel is armed', 'Click. The circle fills coral, the bars drop flat, the words change. Back inside 8 pt disarms it, with another click. Recording goes on throughout.'),
        ('Let go on the pill', 'Sent', 'Stop haptic. The page returns in 0.24 s while the new row settles in on top. Success only when the iPhone has it.'),
        ('Let go off the pill', 'Cancelled', 'The same way back, without the row. The recording is thrown away. No haptic, no toast.')])
    rl = rules([('Words', '“Hold to speak” / 按住说话 on Home, “Hold to reply” / 按住回复 in a conversation. While holding: Release to send / 松开发送, Slide off to cancel / 滑出取消, Release to cancel / 松开取消. On screens under 190 pt wide (40–42 mm) the pill says “Speak” / 说话.'),
                ('Where it goes', 'A new task runs on the chosen host; in All hosts, on the one used last. The page says which. To run it elsewhere, switch host first.'),
                ('Pauses', 'Silence no longer ends the recording: the finger decides. The limit goes from 10 to 30 s. At the limit recording stops with a stop haptic and waits for the finger.'),
                ('After letting go', 'The iPhone turns it into words and sends them itself, so the Watch may go dark at once. Today the words come back first and the Watch sends them. It never touches the draft or the page open on the iPhone.'),
                ('First time', 'watchOS asks for the microphone, and that takes the finger off the pill. Nothing is recorded. After Allow the pill is there to hold again.'),
                ('Under half a second', 'Nothing usable was said: same as cancel.'),
                ('Not understood', 'The row says “Didn’t catch that” for 4 s and leaves. Lost on the way: “Not sent · Try again”, as in v2-ds-watch-offline.'),
                ('No iPhone', 'The Watch can’t transcribe by itself. The mic is a circle then, and a tap opens the system’s dictation. Its Done sends.'),
                ('Interrupted', 'A call, or the wrist goes down: stop, keep what was said, and go hands free: “Tap to send”. Never send by itself.'),
                ('VoiceOver', 'A double tap starts hands free, the next one sends. The Double Tap gesture does the same.'),
                ('Gone', 'Check and send, Add more, the target picker, Stop, Mute and the phase badge.')])
    spec('v2-ds-watch-voice', 'PocketIon v4 · Watch, hold to speak', 'Watch · hold to speak', 'Hold and speak. Let go: sent. Slide off: cancelled. No page to check, no Send to tap.', 1760,
         row1, row2, sec('Step by step', tl), sec('Rules', rl))
    print('watch voice ok')
