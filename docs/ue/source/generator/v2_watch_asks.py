"""Apple Watch · when it needs you: approvals and questions.

One rule for approvals: what you can see whole, you can allow. Titles are the ones on the iPhone's ask cards
(V233StepCards). One question with one answer is answered on the Watch, by tapping or by voice.
All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

NAME = 'Add rate limiter'
ON = lambda: pill('On iPhone', 'phone', True, '#')
ANSWER = lambda: pill('Hold to answer', href='v2-watch-voice.dc.html', aria='Answer by voice').replace('padding: 0 8px 0 14px', 'padding: 0 8px 0 12px; letter-spacing: -0.03em')
head_ = lambda s: f'<span style="{F17}; letter-spacing: -0.025em; {B}">{s}</span>'
why = lambda s: f'<span style="{F15}; color: {SOFT}; {clamp(3)}">{s}</span>'
ask = lambda f=0.0: approve(answers(f))
too_long = approve_long
amber = lambda s: status(dot(AMBER, 8), s, AMBER)
seen = lambda ask_, w, extra='', **k: ask_page(ask_, well(w), answers(), extra=extra, **k)
phone = lambda q, w: ask_page(q, why(w), hand_over())


def sizes():
    """The same two asks for every text size and every glass. What goes when room runs out: the name, then lines of the command."""
    def shot(title, sub, body, mm=46):
        w, h = GLASS[mm]
        return (f'<div style="width: {WW}px; flex: none; display: flex; flex-direction: column; gap: 8px"><div style="min-height: 34px; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
                f'<span style="font-size: 11.5px; line-height: 1.35; color: {D["sec"]}">{sub}</span></div>{thumb(on_glass(mm, body) if mm < 46 else body, 1, w, h)}</div>')
    one = [shot('46 mm', 'The usual text', risky()), shot('Text one step up', 'The question stays on one line', larger(risky(q=17.5), 1)), shot('Text two steps up', 'Nothing goes', larger(risky(q=17.5), 2)),
           shot('42 mm', 'Nothing goes', risky(q=15.4), 42), shot('41 mm', 'Nothing goes', risky(q=14.3), 41), shot('40 mm', 'The name goes', risky(name='', q=12.9), 40)]
    two = [shot('46 mm', 'Three lines, and how many more', approve_long()), shot('Text one step up', 'Two lines', larger(approve_long(lines=2, more=6), 1)), shot('Text two steps up', 'The name goes', larger(approve_long(lines=2, more=6, name=''), 2)),
           shot('42 mm', '', approve_long(lines=2, more=6, name=''), 42), shot('41 mm', '', approve_long(lines=2, more=6, name='', q=16), 41), shot('40 mm', 'One line', approve_long(lines=1, more=7, q=15.5), 40)]
    row_ = lambda x: f'<div style="display: flex; gap: 28px">{"".join(x)}</div>'
    return f'<div style="display: flex; flex-direction: column; gap: 24px">{row_(one)}{row_(two)}</div>'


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
risky = lambda **k: seen('Run on MacBook Pro?', 'rm -rf build/cache', warn('Deletes files'), **k)
agent = lambda: chat(NAME, REVIEW(), amber('1 subagent blocked · 2m'), 'The reviewer wants to run the load test.')
computer = lambda: frame(NAME, back(), REPLY(), words(amber('Needs you · 2m') + say('This one can only be answered on your computer.')))
past = lambda: frame(NAME, back(), REPLY(), words(step('run', 'You allowed go test · 5m') + say('48 tests pass.') + step('run', 'You denied git push · 2m') + say('I will keep the branch local.')))

if __name__ == '__main__':
    import v2_watch_offline as WO
    from v2_watch_render import shot_, grid
    IN = [shot_('Waiting', waiting(), 'Review opens the ask'), shot_('The ask', ask(), 'Whose, what, the answer'),
          shot_('It can do damage', risky(), 'One line in coral says how'), shot_('Too long to see', too_long(), 'The way on is the iPhone'),
          shot_('No iPhone', WO.approve_blocked('no_iphone'), 'Says what is missing, nothing to press'),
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
    rl = rules([('Three things', 'Whose and what, the command, one line of buttons. No control row: Close stands in the corner beside the clock, where the system puts it. It answers nothing, the ask goes on waiting.'),
                ('One look', 'One set of distances, no tighter one. The question gets a little smaller before it takes a second line, never under 12. When large text or a small Watch leaves too little room, the name goes first. Then lines of the command go, and with them Allow. What it can break never goes.'),
                ('Buttons', 'Always one line at the bottom, one of them white: Deny and Hold to allow, or Deny and On iPhone. While the way to the computer is broken they give way to one grey line, in Home’s words: No iPhone, No Network, MacBook Pro offline. It turns back by itself.'),
                ('Allow', 'Only when everything you would be allowing is on the screen, without scrolling. Commands, terminal input, a file or folder, a page to fetch, a download.'),
                ('On iPhone', 'When part of it is hidden: the end of a command, arguments, a script, a file’s content, what a click will do. The command’s last line says how much: “5 more lines”.'),
                ('Damage', 'A coral line under the command, in the iPhone’s words: Deletes files, Elevated privileges, Destructive Git action. The hold stays 0.85 s.'),
                ('Questions', 'One question, one answer, up to four choices: a tap sends it. Taps count 300 ms after the page opens, so a late tap can’t answer. Or hold and say it.'),
                ('Several', 'More than one answer or more than one question goes to the iPhone. The Watch shows the first one, so you know what it is about.'),
                ('Old asks', 'Answered elsewhere while you look: the page goes back and the line says so. Nothing late is ever sent.'),
                ('Afterwards', '“You allowed go test · 5m”, “You denied git push · 2m”: the iPhone’s words, one line, where it happened.')])
    spec('v2-ds-watch-asks', 'PocketIon v4 · Watch, when it needs you', 'Watch · when it needs you', 'What you can see whole, you can allow. One question, one tap.', 2640,
         sec('In the conversation', grid(IN)), sec('Every text size, every Watch', sizes()), sec('You can allow it here', grid(CAN)), sec('On iPhone', grid(CANT)), sec('Questions', grid(ASKQ)), sec('Rules', rl))
    wpage('v2-watch-question', 'Watch v2 · Question, one answer', question())
    wpage('v2-watch-question-answered', 'Watch v2 · Question, answered', answered())
    wpage('v2-watch-approve-risk', 'Watch v2 · Approve · can do damage', risky())
    print('watch asks ok')
