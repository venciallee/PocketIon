"""Apple Watch · when it needs you: approvals and questions.

One rule for approvals: what you can see whole, you can allow. Titles are the ones on the iPhone's ask cards
(V233StepCards). One question with one answer is answered on the Watch, by tapping or by voice.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

NAME = 'Add rate limiter'
ON = lambda: pill('On iPhone', 'phone', True, '#')
SEE = lambda: pill('On iPhone', 'phone', href='#')
ANSWER = lambda: pill('Hold to answer', href='v2-watch-voice.dc.html', aria='Answer by voice').replace('padding: 0 8px 0 14px', 'padding: 0 8px 0 12px; letter-spacing: -0.03em')
WIDE = lambda t='Deny': f'<button style="flex: 1; height: 40px; border-radius: 20px; display: flex; align-items: center; justify-content: center; color: {INK}; {glass("dark")}; {F15}; {B}">{t}</button>'
head_ = lambda s: f'<span style="{F17}; letter-spacing: -0.025em; {B}">{s}</span>'
why = lambda s: f'<span style="{F15}; color: {SOFT}; {clamp(3)}">{s}</span>'
ask = lambda f=0.0: approve(hold(f))
too_long = lambda: (frame('Upgrade Go', back(), pill('On iPhone', 'phone', True, '#'), words(f'<span style="{F17}; letter-spacing: -0.03em; {B}; white-space: nowrap">Run on Mac mini?</span>{well(LONG, 2)}{soft("6 more lines. Too long here.")}')) + dock(WIDE(), deny=False))
amber = lambda s: status(dot(AMBER, 8), s, AMBER)
warn = lambda s: f'<span style="display: flex; align-items: center; gap: 5px; {F13}; {B}; color: {CORAL}">{svg("<path d=&quot;M12 4 2.800 20h18.400zM12 10v4.500M12 17.300v.2&quot;/>".replace("&quot;", chr(34)), 13, CORAL, 2.4)}{s}</span>'
seen = lambda q, w, n=2, extra='': frame(NAME, back(), SEE(), words(head_(q) + well(w, n) + extra)) + dock(hold())
phone = lambda q, w, deny=True: frame(NAME, back(), ON(), words(head_(q) + why(w))) + (dock(WIDE(), deny=False) if deny else '')


def opt(t, sub='', on=False, off=False):
    """An answer. A tap sends it."""
    s = f'<span style="{F13}; color: {SOFT}">{sub}</span>' if sub else ''
    tick = ic('check', 15, EMERALD, 3) if on else ''
    return (f'<button {"disabled" if off else ""} style="display: flex; align-items: center; gap: 8px; min-height: 44px; padding: 6px 14px; box-sizing: border-box; border-radius: 18px; background: {"rgba(255,255,255,0.16)" if on else PLAT}; color: {INK}; text-align: left; opacity: {0.4 if off else 1}">'
            f'<span style="flex: 1; display: flex; flex-direction: column"><span style="{F15}; {B}; {clamp(2)}">{t}</span>{s}</span>{tick}</button>')


opts = lambda *x: f'<div style="align-self: stretch; margin: 0 -6px; display: flex; flex-direction: column; gap: {SIB}px">{"".join(x)}</div>'
Q = 'Which limit for staging?'
question = lambda: frame(NAME, back(), ANSWER(), words(amber('Question · 1m') + head_(Q) + opts(opt('1,000 a second', 'Recommended'), opt('200 a second'), opt('No limit'))))
answered = lambda: frame(NAME, back(), REPLY(), words(status(OK_(), 'Answered', EMERALD) + head_(Q) + opts(opt('1,000 a second', on=True)) + step('run', 'Working…', live=True)))
spoken = lambda: voice_page('the question', title='Answer', word='To') + finger()
free = lambda: frame(NAME, back(), ANSWER(), words(amber('Question · 1m') + head_('What should the error say?')))
several = lambda: frame(NAME, back(), ON(), words(amber('Question · 1m') + head_('Which services need a limit?') + why('Pick any of 6')))
more_q = lambda: frame(NAME, back(), ON(), words(amber('3 questions · 1m') + head_(Q) + why('1 of 3')))
no_phone = lambda: frame(NAME, back(), circle(iphone_slash(16), 'No iPhone'), words(status(iphone_slash(13), 'Needs iPhone to answer') + head_(Q) + opts(opt('1,000 a second', off=True), opt('200 a second', off=True))))

waiting = lambda: chat(NAME, REVIEW(), amber('Needs approval · 3m'), 'Tests pass. The load test needs your OK.')
risky = lambda: seen('Run on MacBook Pro?', 'rm -rf build/cache', 3, warn('Deletes files'))
agent = lambda: chat(NAME, REVIEW(), amber('1 subagent blocked · 2m'), 'The reviewer wants to run the load test.')
computer = lambda: frame(NAME, back(), REPLY(), words(amber('Needs you · 2m') + say('This one can only be answered on your computer.')))
past = lambda: frame(NAME, back(), REPLY(), words(step('run', 'You allowed go test · 5m') + say('48 tests pass.') + step('run', 'You denied git push · 2m') + say('I will keep the branch local.')))

if __name__ == '__main__':
    import v2_watch_offline as WO
    from v2_watch_render import shot_, grid
    IN = [shot_('Waiting', waiting(), 'Review opens the ask'), shot_('The ask', ask(), 'All of it is on the screen'),
          shot_('It can do damage', risky(), 'One line in coral says how'), shot_('Too long to see', too_long(), 'No Allow here'),
          shot_('No iPhone', WO.approve_blocked('no_iphone'), 'Locked, and says why'),
          shot_('A subagent waits', agent(), 'Same button, its ask'), shot_('Computer only', computer(), 'Nothing to tap')]
    CAN = [shot_('File', seen('Allow access to this path?', '~/.config/app.yaml')), shot_('Folder', seen('Allow access to this folder?', '~/code/shared-lib')),
           shot_('Web page', seen('Allow fetching this URL?', 'docs.github.com/rest')), shot_('Terminal input', seen('Allow sending terminal input?', 'yes')),
           shot_('Download', seen('Allow downloading trace.zip?', 'staging.test\n→ ~/Downloads')), shot_('While you hold', ask(0.58), 'Let go early and nothing happens'), shot_('Afterwards', past(), 'One quiet line each')]
    CANT = [shot_('MCP tool', phone('Allow this MCP tool?', 'create_issue')), shot_('Upload', phone('Allow uploading files?', 'report.pdf to staging.test')),
            shot_('Browser', phone('Allow browser action on staging.test?', 'Click “Submit”')), shot_('Workflow', phone('Allow running workflow script?', 'Release')),
            shot_('Deployment', phone('Allow this deployment?', 'ledger-svc to staging')), shot_('Extension', phone('Allow extension action?', 'Format on save')),
            shot_('Other permission', phone('Grant permission', 'Use the network'))]
    ASKQ = [shot_('One answer', question(), 'Tap it: sent'), shot_('Tapped', answered(), 'Tick, and the work goes on'), shot_('In your own words', spoken(), 'Hold to answer, let go to send'),
            shot_('No choices', free(), 'Only by voice'), shot_('Pick several', several(), 'On iPhone'), shot_('Several questions', more_q(), 'On iPhone'), shot_('No iPhone', no_phone(), 'Readable, not tappable')]
    rl = rules([('Allow', 'Only when everything you would be allowing is on the screen, without scrolling. Commands, terminal input, a file or folder, a page to fetch, a download.'),
                ('On iPhone', 'When part of it is hidden: arguments, a script, a file’s content, what a click will do. Deny is always here.'),
                ('Damage', 'A coral line under the command, in the iPhone’s words: Deletes files, Elevated privileges, Destructive Git action. The hold stays 0.85 s.'),
                ('Questions', 'One question, one answer, up to four choices: a tap sends it. Taps count 300 ms after the page opens, so a late tap can’t answer. Or hold and say it.'),
                ('Several', 'More than one answer or more than one question goes to the iPhone. The Watch shows the first one, so you know what it is about.'),
                ('Old asks', 'Answered elsewhere while you look: the page goes back and the line says so. Nothing late is ever sent.'),
                ('Afterwards', '“You allowed go test · 5m”, “You denied git push · 2m”: the iPhone’s words, one line, where it happened.')])
    spec('v2-ds-watch-asks', 'PocketIon v4 · Watch, when it needs you', 'Watch · when it needs you', 'What you can see whole, you can allow. One question, one tap.', 1870,
         sec('In the conversation', grid(IN)), sec('You can allow it here', grid(CAN)), sec('On iPhone', grid(CANT)), sec('Questions', grid(ASKQ)), sec('Rules', rl))
    wpage('v2-watch-question', 'Watch v2 · Question, one answer', question())
    wpage('v2-watch-question-answered', 'Watch v2 · Question, answered', answered())
    wpage('v2-watch-approve-risk', 'Watch v2 · Approve · can do damage', risky())
    print('watch asks ok')
