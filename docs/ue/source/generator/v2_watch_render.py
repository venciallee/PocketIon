"""Apple Watch · everything a conversation can hold, drawn once at 1:1, in the seven groups of the iPhone's inventory.

The lists follow the code: UserInputItem and PromptCapsuleKind, CortexStepType with StepDisplayPathFormatter.stepSentence,
TrailingLiveStatus, MarkdownBlock and MarkdownInline, ArtifactKind and EmbedFileCategory, WatchLinkState.
Approvals and questions are in v2_watch_asks. All values are synthetic placeholders (AGENTS.md)."""
from v2_watch_kit import *

BUL = '<span style="color: #9A9CA2">•</span> '
C = code_
NAME = 'Add rate limiter'
CAP = ''
rows = lambda *x: f'<div style="align-self: stretch; margin: 0 -6px; display: flex; flex-direction: column; gap: {SIB}px">{"".join(x)}</div>'
T_ = lambda k: '<span style="display: inline-block; vertical-align: -1px; margin-right: 6px">' + svg({'done': '<path d="m5 12.500 4.500 4.500L19 7"/>', 'now': '<circle cx="12" cy="12" r="8.500"/><path d="M12 3.500a8.500 8.500 0 0 1 0 17z" fill="#F4F5F6"/>', 'todo': '<circle cx="12" cy="12" r="8.500"/>'}[k], 14, INK, 2.4) + '</span>'


def shot_(title, page_, sub=''):
    """One screen at 1:1, with what it is above it."""
    s = f'<span style="font-size: 11.5px; line-height: 1.35; color: {D["sec"]}">{sub}</span>' if sub else ''
    return (f'<div style="width: {WW}px; flex: none; display: flex; flex-direction: column; gap: 8px"><div style="min-height: 34px; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 13px; font-weight: 700">{title}</span>{s}</div>{thumb(page_, 1)}</div>')


shot = lambda t, body, sub='', act=None, name=NAME: shot_(t, frame(name, back(), act if act is not None else REPLY(), body), sub)
grid = lambda items, gap=28: f'<div style="display: flex; flex-wrap: wrap; gap: 24px {gap}px">{"".join(items)}</div>'


def strip(t, inner, sub='', h=62):
    s = f'<span style="color: {D["sec"]}; font-weight: 500"> · {sub}</span>' if sub else ''
    return (f'<div style="width: 300px; flex: none; display: flex; flex-direction: column; gap: 8px"><span style="font-size: 13px; font-weight: 700; {CUT}">{t}{s}</span>'
            f'<div style="height: {h}px; border-radius: 16px; background: {WBG}; border: 1px solid {D["hair2"]}; box-sizing: border-box; overflow: hidden; position: relative"><div style="position: absolute; left: 16px; top: 50%; width: 208px; transform: translateY(-50%) scale(1.15); transform-origin: 0 50%; font-family: Inter, system-ui, sans-serif">{inner}</div></div></div>')


def tall(title, sub, inner, h=430):
    import v2_watch_chat as CH
    return (f'<div style="width: {WW}px; flex: none; display: flex; flex-direction: column; gap: 8px"><div style="min-height: 50px; display: flex; flex-direction: column; gap: 1px"><span style="font-size: 13px; font-weight: 700">{title}</span>'
            f'<span style="font-size: 11.5px; line-height: 1.35; color: {D["sec"]}">{sub}</span></div>{CH.unrolled(inner, h)}</div>')


one = lambda *a, **k: f'<div style="display: flex">{step(*a, **k)}</div>'
TEST = 'Ran go test ./ratelimit'
right = lambda icon, t: f'<span style="align-self: flex-end; display: flex; align-items: center; gap: 5px; {F13}; color: {SOFT}">{svg(GLYPH[icon], 13, SOFT, 2.2)}{t}</span>'
tail = lambda icon, a, c, b='': f'<span style="align-self: flex-end; display: flex; align-items: center; gap: 4px; {F13}; color: {SOFT}">{ic(icon, 11, c, 2.4) if icon else ""}<span><span style="color: {c}; {B}">{a}</span>{b}</span></span>'
bad_ = lambda s: f'<span style="{F13}; {B}; color: {CORAL}">{s}</span>'


def lengths():
    import v2_watch_chat as CH
    wk = worked('Worked 39s', ('run', TEST), '1 failed')
    return [tall('A short reply', 'One screen. The dashed line is the edge of the screen', wk + say('The limiter is merged. 48 tests pass.')),
            tall('Up to 10 lines', 'Whole. Scroll down to read on', wk + say(CH.P_LAST)), tall('Longer than 10 lines', 'The first 10, then a card for the rest', CH.long_()),
            tall('Card tapped', 'It doesn’t open here. It says where, for 3 s', CH.long_(True)),
            tall('With a code block', 'A row in its place. The text goes on after it', wk + say(['The handler asks the bucket first.', 'Add this to the router:']) + rows(product('code', 'Code block', 'Go · 24 lines')) + say(f'Then run {C("make test")} and check the new header.')),
            tall('With what it made', 'After the reply, three at most', wk + say('Done. The report and the changes are ready to read.') + rows(product('doc', 'Walkthrough', 'Markdown'), product('web', 'coverage.html', 'HTML page'), product('files', '3 files changed', '+40 −6'))),
            tall('A long text of yours', 'A card from the start. What you typed is a bubble', ref('Limiter notes', 'Text · 214 lines') + bubble('Turn this into a plan') + step('read', 'Reading Limiter notes', live=True))]


YOU = [
    shot('Words', words(bubble('Use one thousand per second') + step('run', 'Working…', live=True)), 'Typed or spoken look the same'),
    shot('Command, mentions', words(bubble('<b>/plan</b> move <b>@limiter.go</b> into <b>@ratelimit/</b>')), 'Semibold, names not paths'),
    shot('Pictures, files', words(bubble('Make it look like this') + right('image', '2 images') + right('doc', 'brand.pdf')), 'One quiet line per kind'),
    shot('Long text', words(ref('Limiter notes', 'Text · 214 lines', True) + bubble('Turn this into a plan')), 'Tapped: says where to read it'),
    shot('Spoken, on its way', words(bubble('Transcribing…', True))),
    shot('Queued', words(bubble('Use the system accent color', True) + tail('clock', 'Queued', AMBER, ' · for iPhone')), 'Or: No network, MacBook offline', name='Dark mode'),
    shot('Not sent', words(bubble('Use the system accent color', True) + tail('clock', 'Not sent', CORAL, f' · <span style="color: {INK}; {B}">Send again</span>')), 'Tap Send again', name='Dark mode'),
]
STEPS = [
    strip('Command', worked('Worked 39s · 4 commands', ('run', TEST))), strip('Edit', worked('Worked 18s · 2 edits', ('edit', 'Edited limiter.go'))),
    strip('Read a file', worked('Worked 6s · 3 files read', ('read', 'Read bucket.go'))), strip('Look in a folder', worked('Worked 4s', ('folder', 'Explored ratelimit/'))),
    strip('Search', worked('Worked 9s · 2 searches', ('find', 'Searched for “burst”'))), strip('Read a web page', worked('Worked 7s', ('web', 'Read docs.github.com'))),
    strip('Use the browser', one('web', 'Explored staging.test')), strip('Any other tool', worked('Worked 5s', ('tool', 'List open issues'))),
    strip('Made a picture', one('image', 'Generated a picture')), strip('Thought', one('think', 'Thought for 8s')),
    strip('The last step failed', worked('Worked 12s', ('run', TEST, True), '1 failed')), strip('The last step was skipped', worked('Worked 12s', ('run', f'<s>{TEST}</s>'))),
    strip('You stopped it', worked('Stopped after 12s', ('run', TEST))), strip('The turn failed', worked('Failed after 12s', ('run', 'Ran go build ./…', True))),
    strip('A plan, or a task', worked('3 of 5 done', ('run', 'Running load test…', False, True)), 'where it is'),
    strip('Right now', one('run', 'Running load test…', live=True), 'the step'), strip('Sending', one('run', 'Sending…', live=True)),
    strip('Working', one('run', 'Working…', live=True), 'before the first step'), strip('Thinking', one('run', 'Thinking…', live=True)),
    strip('Afterwards', one('run', 'You allowed go test · 5m'), 'an ask you answered'),
]
MULTI = [
    strip('Subagents', worked('3 agents · 1 done', ('run', 'Subagents running…', False, True))), strip('Swarm', worked('Load test swarm', ('agent', '6 agents · 4 done')), 'its title'),
    strip('Workflow, running', worked('Release · 3 of 6 agents', ('run', 'Phase 2: Verify', False, True))), strip('Workflow, done', one('flow', 'Ran the release workflow')),
    strip('In the background', one('run', 'Background tasks running…', live=True), 'the reply is there'),
    strip('MCP tool', worked('Worked 5s', ('tool', 'github · list_issues')), 'server · tool'), strip('Subagents, done', worked('3 agents · 3 done', ('agent', 'Ran reviewer'))),
]
txt = lambda t, s, sub='': shot(t, words(say(s)), sub)
TEXT = [
    txt('Bold, italic', '<b>Merged.</b> Nothing else in <i>ratelimit</i> has changed.'), txt('Heading', '<b>What changed</b><br>One bucket per client, refilled every second.', 'Its own line, no #'),
    txt('List', f'{BUL}Bucket per client<br>{BUL}Refills each second<br>{BUL}Bursts up to 2×'), txt('Numbered', '1. Add the bucket<br>2. Wire the config<br>3. Run the load test'),
    txt('Tasks', f'{T_("done")}Add the bucket<br>{T_("now")}Run the load test<br>{T_("todo")}Write the docs', 'Done, doing, to do'), txt('Paragraphs', ['The limiter is merged.', 'The load test is next.'], 'A gap of 8 between them'),
    txt('Code, files, paths', f'{C("limiter.go:42")} reads {C("config.yaml")}. Try {C("make test")}.', 'Names only, never a path'),
    txt('Web links', 'See the rate limit guide, or docs.github.com.', 'Their words. A bare address: the host'), txt('Other links', 'Same as in Retry budget and PR #12. The plan is in Limits.', 'Chat, pull request, Drive: their words'),
    txt('Keys, short formulas', f'Press {C("⌃C")} to stop. Cost: {C("O(log n)")}.', 'Set like code'), txt('Struck out', 'The limit is <s>2000</s> 1000 per second.', 'Kept: it changes the meaning'),
    txt('Underline, highlight, @', 'Ask @dana before you raise the limit.', 'Plain words'), txt('Quote', '“Keep the old limit for one more week.”', 'In quotation marks'),
    txt('Collapsed section', 'Why not a sliding window', 'Its title only'),
]


def alert(kind, icon, s):
    return f'<div style="{F15}; color: {INK}; width: 220px"><span style="display: flex; align-items: center; gap: 5px; {B}">{svg(icon, 13, SOFT, 2.3)}{kind}</span><span style="display: block; margin-top: 2px; {CUT}">{s}</span></div>'


ALERT = [
    strip('Note', alert('Note', '<circle cx="12" cy="12" r="9"/><path d="M12 11v5.500M12 7.500v.2"/>', 'Buckets live in memory.')),
    strip('Tip', alert('Tip', '<path d="M9 18h6M10 21h4M12 3a6 6 0 0 0-3.500 10.900V15.500h7v-1.600A6 6 0 0 0 12 3z"/>', 'Try it on staging first.')),
    strip('Important', alert('Important', '<path d="M5 4h14v12h-6l-4 4v-4H5zM12 7.500v3.500M12 13.300v.2"/>', 'Clients must retry.')),
    strip('Warning', alert('Warning', '<path d="M12 4 2.800 20h18.400zM12 10v4.500M12 17.300v.2"/>', 'Never on production.')),
    strip('Caution', alert('Caution', '<path d="M8.200 3h7.600L21 8.200v7.600L15.800 21H8.200L3 15.800V8.200zM12 7.500v5.500M12 16v.2"/>', 'This drops the table.')),
]
rw = lambda t, *a, sub='': strip(t, f'<div style="width: 188px; margin-left: -4px">{product(*a)}</div>', sub, 84)
INSIDE = [
    rw('Code block', 'code', 'Code block', 'Go · 24 lines'), rw('Table', 'table', 'Table', '3 columns · 8 rows'), rw('Diagram', 'graph', 'Diagram', 'Mermaid'),
    rw('Picture', 'image', 'settings.png', 'Image'), rw('Formula', 'sigma', 'Formula', 'LaTeX'), rw('Carousel', 'slides', 'Slides', '3 slides'),
    rw('Widget', 'web', 'Widget', 'Interactive'), rw('Panel', 'plug', 'Swarm UI', 'On your computer', sub='computer only'), rw('Plugin card', 'plug', 'Plugin', 'On iPhone'),
    rw('Sign-in card', 'key', 'Sign in', 'On iPhone', sub='never typed here'), rw('Automation, off', 'clock_', 'Nightly report', 'Off'), rw('Automation, on', 'clock_', 'Nightly report', 'Next run 9:00'),
    rw('Automation, running', 'clock_', 'Nightly report', 'Running'), rw('Automation, failed', 'clock_', 'Nightly report', 'Failed'), rw('Voice call', 'wave', 'Voice call', 'Limits agreed for staging'),
]
made = lambda t, s, kind, name, sort: shot(t, words(say(s) + rows(product(kind, name, sort))))
FILES = [
    made('Plan', 'Here is how I would add it.', 'doc', 'Plan', 'Markdown'), made('Walkthrough', 'Done. This is what changed.', 'doc', 'Walkthrough', 'Markdown'), made('Task list', 'I split it into six tasks.', 'tasks', 'Tasks', 'Markdown'),
    made('HTML page', 'The coverage report is ready.', 'web', 'coverage.html', 'HTML page'), made('Link', 'The preview is up.', 'link', 'Preview', 'staging.test'), made('PDF', 'The report is ready to send.', 'pdf', 'report.pdf', 'PDF'),
    made('Notebook', 'The analysis is in a notebook.', 'book', 'latency.ipynb', 'Notebook'), made('Image, SVG', 'The new sign-in page.', 'image', 'login.png', 'Image'), made('Video', 'I recorded the flow.', 'play', 'checkout.mp4', 'Video'),
    made('Audio', 'The summary as audio.', 'wave', 'summary.m4a', 'Audio'), made('Document, sheet, slides', 'The spec is written up.', 'office', 'spec.docx', 'Word document'), made('Code file', 'The batch job is its own file.', 'code', 'batch.go', 'Go'),
    made('Changed files', 'All three are updated.', 'files', '3 files changed', '+40 −6'), made('Anything else', 'The export is ready.', 'other', 'data.parquet', 'PARQUET'),
]
retry = f'<button style="align-self: stretch; margin: 4px -6px 0; height: 40px; border-radius: 20px; display: flex; align-items: center; justify-content: center; color: {INK}; {glass("dark")}; {F15}; {B}">Retry</button>'
old_ = lambda mark_: words(mark_ + say('Burst limits are in and the unit tests pass.'))
link_ = lambda icon, s: f'<span style="display: flex; align-items: center; gap: 6px; {F13}; {B}; color: {SOFT}; white-space: nowrap">{icon}{s}</span>'


def states():
    import v2_watch_chat as CH
    top = lambda s: page_(scrolled(f'<span style="align-self: center">{s}</span>' + CH.TURN() + CH.mid() + CH.TURN() + CH.last(), 14))
    page_ = CH.page_
    MIC = lambda: circle(ic('mic', 16), 'Reply by dictation')
    return [shot('New task, just sent', words(bubble('Run a health check on staging') + step('run', 'Sending…', live=True)), name='New task'),
            shot('Something went wrong', words(bad_('Stopped') + say('The model is busy. Try again in a minute.') + retry), 'Its message, then Retry'),
            shot('Host offline', old_(link_(dot(CORAL, 7), 'MacBook offline · 8m ago')), 'What it had stays readable'),
            shot('iPhone has no network', old_(link_(wifi_slash(13), 'No network · 4m ago'))),
            shot('No iPhone', old_(link_(iphone_slash(13), 'No iPhone · 8m ago')), 'The mic opens Watch dictation', act=MIC()),
            shot_('Loading earlier', CH.loading(), 'By itself, as you scroll up'), shot_('Couldn’t load', top(quiet(f'Couldn’t load · <span style="color: {INK}">Try again</span>'))),
            shot_('Earlier needs iPhone', top(soft('Earlier ones need iPhone'))), shot_('Something new below', CH.newer(), 'Tap to go down'), shot_('Not on this Watch', CH.missing(), 'Never another conversation'),
            shot('Nothing yet', words(soft('No messages yet')), 'Hold to reply starts it'), shot('From a newer version', words(say('I made something new.') + rows(product('other', 'New kind of item', 'Update PocketIon'))), 'Shown, never dropped'),
            shot('End of a long reply', scrolled(CH.long_(), CH.END), 'A card for the rest'), shot('A plan to review', words(status(dot(AMBER, 8), 'Plan to review', AMBER) + say('A budget per client, then backoff.') + rows(product('doc', 'Plan', 'Markdown'))), name='Retry budget')]


if __name__ == '__main__':
    rl = rules([('Words', 'Any message shows whole up to 10 lines. Longer replies: the first 10, then the card “Full reply”. A longer text of yours is a card from the start.'),
                ('Everything else', 'A card: tile, name, type. No previews, so nothing is half readable. One inside a reply stays where the thing was, and the text goes on after it.'),
                ('Tap a card', 'It doesn’t open here. Its second line says “On iPhone or Mac” for 3 s, and the iPhone goes there. Automations, plugins and sign-in are handled there too.'),
                ('Work', 'Two lines at most: how long or how far, and the last step. Skipped steps are struck out, failed ones coral.'),
                ('Alerts', 'Its icon and name, then the text. No colour: amber and coral mean “you” and “broken” here.'),
                ('Not shown', 'Footnotes, dividers, front matter, and the steps the iPhone hides too: checkpoints, history, status polls. Side questions (/btw) stay on the iPhone.')])
    spec('v2-ds-watch-render', 'PocketIon v4 · Watch, every type', 'Watch · every type, drawn once', 'Everything a conversation can hold, at 1:1 on 46 mm. When it needs you: v2-ds-watch-asks.', 4690,
         sec('Length · the whole page, unrolled', grid(lengths())), sec('1 · You · 7', grid(YOU)), sec('2 · Work · 20', grid(STEPS, 31)), sec('3 · When it needs you · 28, in v2-ds-watch-asks', ''),
         sec('4 · Its reply · 14 kinds of text', grid(TEXT)), sec('Alerts · 5', grid(ALERT, 31)), sec('Rows inside a reply · 15', grid(INSIDE, 31)), sec('5 · Several agents, background · 7', grid(MULTI, 31)),
         sec('6 · What it made · 14', grid(FILES)), sec('7 · Trouble and edges · 14', grid(states())), sec('Rules', rl))
    print('watch render ok')
