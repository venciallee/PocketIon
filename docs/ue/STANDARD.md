<!-- Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script. -->
<!-- doc-hygiene-allow-long: generated from ue-spec.json, one place to look up every value and rule -->

# The design standard

For everyone who draws or builds PocketIon, people and agents. Read this before any change to what the app shows. The pictures are in `docs/ue/system`: `v2-ds-standard` (sizes, colours, states), `v2-ds-parts` (parts), `v2-ds-interaction` (how it behaves, words), `v2-ds-sheets` (popups), `v2-ds-composer-model` (the composer), `v2-ds-chat-render` (what a reply can hold).

## What wins

In this order, when two disagree:

1. **The platform.** What iOS, Android or watchOS has, we use as it is: bars, menus, sheets, alerts, gestures, text sizes, haptics. It wins on how things work and on access.
2. **This standard.** Words, colours, states, sizes, and which part is for what. It wins on what things say and mean.
3. **The page.** Puts parts together. It brings no size, no colour, no word and no part of its own.

iPhone, Android and Watch say and mean the same. They don’t have to look the same.

|  | iPhone | Android | Apple Watch |
|---|---|---|---|
| Material | Liquid Glass for bars and what floats. Content is plain | Material 3 Expressive, tonal surfaces, no glass | Black, one grey for shapes |
| Back | 44 circle on the left, swipe from the edge | Arrow, and the system’s back gesture | The system’s |
| Menu, sheet, alert | Menu, .sheet, .alert | DropdownMenu, PocketIonModalSheet (in-window), AlertDialog | A full page |
| Least you can touch | 44 | 48 | 44, never under 28 |
| Large text | Dynamic Type, up to 200 % | sp, up to 200 % | Up to 140 % |
| The main action | One solid button; in a bar on the right | One filled button | Double tap does it |
| Motion | The system’s springs | Material’s motion scheme | The system’s |

[Apple, Human Interface Guidelines](https://developer.apple.com/design/human-interface-guidelines) · [Apple, Designing for watchOS](https://developer.apple.com/design/human-interface-guidelines/designing-for-watchos) · [Android, Material 3 in Compose](https://developer.android.com/develop/ui/compose/designsystems/material3) · [Android, haptics](https://developer.android.com/develop/ui/views/haptics/haptics-principles)

## When the design changes

| What changes | Where it is changed | What follows by itself | What is left to do |
|---|---|---|---|
| A colour, a size, a word, a time, how long something waits | One line in ue-spec.json | Swift, Kotlin, their tests, this text, the boards | Look at the pictures |
| How a part looks or behaves | Its one component on each platform | Every page that uses it | Look at the pictures |
| A new state of a conversation | states in ue-spec.json | Its colour and word. The compiler names every place that has to know it | Those places |
| What a page does | The page, from a board and a prompt | Nothing | Write it. It is made of the parts that are there |
| A part that doesn’t exist yet | Here first, then one component on each platform | Nothing | Only if no part fits, and it is used in two places or more |

`python3 scripts/render-ue-spec.py` after a change to `specs/ue/ue-spec.json`. CI runs it with `--check`, and `verification/verify_ui_standard.py` counts what is still made by hand: the count only goes down.

### From a picture to the app

`docs/ue` holds the newest design and nothing else: one board for one thing, always under the same name. A new drawing replaces the old one, git keeps it.

1. **One design PR**, `docs(ue): …`: boards, ue-spec.json and what the script makes from it. Merged, its commit is the version: `git log --oneline -- docs/ue/source` lists them all.
2. **What changed is never written by hand.** `python3 scripts/ue-diff.py <commit>^..<commit>` lists the values with old and new, and the boards that are new, changed or gone, with both pictures side by side. Whoever builds it starts there, not from all boards.
3. **One issue for each change that needs code**: what people see, the boards, what to do, when it is done. A changed value needs none.
4. **One PR for one issue.** It shows the app: a screenshot for each board it names, named after the board, in the same state. `python3 scripts/ue-diff.py --app <folder>` puts them next to the design.
5. **Somebody compares**, design left, app right: places, sizes, words, states, what a tap does. What differs is fixed in the same PR, or the board was wrong and changes.

An older design: `git show <commit>:docs/ue/ios/v2-ios-home.png`.

Before a design or a change goes out:

- Which rule of the platform is it? Say it, with the link
- Which parts is it made of? A new one needs its reason
- iPhone, Android and, if it is there, the Watch. Light and dark
- Nothing stored, much stored, failed, the computer offline
- Text at 200 %, read aloud, Reduce Motion
- English and Chinese, with the longest words
- Changed a rule? Then ue-spec.json is in the same change

## Parts

A page is made of these. Each has one component on each platform; a second one for the same use is a mistake.

### Page

Everything that fills the screen. Top bar, content 16 from the edges, one thing pinned at the bottom.

- The content runs under the bars, never under a control
- On open it shows what the phone has stored, then what is new
- A conversation opens with a full screen. If the phone has too little for that, it gets earlier messages by itself, also when the computer comes back later
- What the computer of a conversation is doing is said once, at the end of it. The bar has the project and the branch, never a state
- One solid button per page
- A number is said once, beside the name of what it counts. No line above adds them up

iPhone `NavigationStack with PocketIonPageBar` · Android `Scaffold with PocketIonTopAppBar` · Watch NavigationStack

### Top bar

Where you are, and the way back. Left: back, or the sidebar on Home. Title. Right: at most two, the last one is ••• if there is more.

- The title is in the bar, one line, 28 bold on iPhone, 22 on Android
- Without room the title gets smaller, down to 80%, then it is cut. With very large text it goes under the bar and has up to 3 lines, a conversation’s name up to 2: the messages need the room
- The first thing on the page starts 16 under its buttons
- It is the same bar on Home and in a conversation: the computer’s capsule or the two lines take the title’s place. Two lines don’t get smaller. The capsule stays in the bar
- The button that opens the sidebar always shows the sidebar’s icon. The logo is never a button and never next to one: it is over the large greeting and at the top of the sidebar
- An automation’s name can be long: it stands below the bar, 16 from the edge
- Never a word that says Back or Close
- A state of the page belongs in a banner, not in the bar. The computer’s capsule is the one exception

iPhone `PocketIonPageBar` · Android `PocketIonTopAppBar` · Watch navigationTitle

### Computer

Which computer, and how it is. Mark, name, state, arrow. Tap to pick another.

- A dot is how it is, a ring is trying, a halo is connected and catching up
- What is over in 2 s isn’t shown. After that it says Syncing, after 10 s and a failed check Delayed
- Delayed never goes back to Syncing. A word goes when it has been Online for 2 s
- Offline and the ring don’t wait
- The name stays in its place, only the word changes. Without room the name gets shorter, the state never

iPhone `PocketIonGlassHostPillLabel` · Android `PocketIonHostPill` · Watch A line under the title, after the same waits

### Composer

Saying something to the agent, on Home and in a conversation. Text, + and the model on the left, send on the right. What waits for you docks on top of it.

- One line when empty, grows to 6, then scrolls
- Send, stop and speak are one button in one place, always inside the box
- The + and that button never move: the text goes up a line, the model’s capsule takes its place
- The microphone is as big, as heavy and as dark as the +
- What you name, a command, a skill, a file on the computer, is a word of the sentence, where the cursor was. What you hand over, a picture, pasted text, a quote, a file from this phone, lies above the text with its ✕, in one row that scrolls sideways: the box is as high with seven as with one
- What you typed is never lost: not when sending fails, not when you leave

iPhone `PocketIonComposerChromeContainer` · Android `PocketIonComposerChrome` · Watch Hold to speak

### Chip

A name in a message: a command, a skill, a plugin, a file, a rule, a conversation. Glyph and name, in the line of the text. In the composer on light grey, in a sent message without it.

- Only the glyph has a colour. The name is ink, there is no border
- It stands where the cursor was, and it is sent in that place: in a message, in the queue, in a draft that comes back
- It is like one letter. The cursor is never inside, one Backspace takes it, a tap selects it. It is never broken over two lines, a long name is shortened in the middle
- Blue is only what is being typed after / or @. A known name and a space make the same as picking it, an unknown one stays text
- A file from this phone has no place in the sentence: it is a card above the text, like pasted text

iPhone `PromptCapsulePillView` · Android `PromptCapsuleChip` · Watch none

### Row and box

Lists, settings, anything you pick from. Icon, title, second line, one thing on the right.

- The whole row can be tapped
- One thing on the right: a time, a value, a switch or an arrow
- The state is said in the second line, first
- In the sidebar a name starts where the words it belongs to start: 16 under a section title, 62 under a project
- Nothing there is indented and there are no lines: a computer has a badge, a project a line folder that is open or closed, a conversation no icon

iPhone `PocketIonListRow in PocketIonGroupedCard` · Android `PocketIonListRow in PocketIonGroupedCard` · Watch WatchTheme’s shapes

### Table

A table in an answer: what the agent wrote, in its order. Columns beside each other if they fit. If not, a list, or with four short columns or more one thing that swipes.

- Rows and columns keep their order, every column keeps its head, and Copy gives the table as it was written
- Long text is never a column: it has the whole width under its row. A table with such a text becomes a list, unless it is the only one, the last, and the columns before it fit
- In a list the first column is the name, the others follow one under the other, each beside or under its head. Heads are all there, or all in the head row, never in both places
- A long text shows three lines and Read more, which opens it in place. Only the text is folded, never a row
- No frame. Lines between the rows, numbers at the right

iPhone `MarkdownTableCardView, MarkdownTableLayoutPolicy` · Android `PocketIonMarkdownTableCard, MarkdownTableLayoutPolicy` · Watch One line with its size

### Button

Doing something. One or two words that say what happens, or a glyph everyone knows.

- One solid button per page, never for something that deletes
- Works on it: the ring takes the place of the words or the glyph, the button keeps its size
- Can’t be used now: say why on the page, don’t only grey it out. It stays where it is, in the colour off, and a tap on it says why
- It is hidden only if it could never do anything here

iPhone `PocketIonCapsuleButton, AntigravityGlassIconButton` · Android `PocketIonPrimaryButton, PocketIonSecondaryButton, PocketIonTextActionButton, PocketIonTopBarIconButton` · Watch WatchTheme’s shapes

### Popup

Something on top of the page. Which one is for what: v2-ds-sheets. Eight kinds, one frame each, every number in PocketIonPopupSpec.

- The mildest kind that does the job
- A sheet never opens another sheet
- On the Watch an approval has no control row: Close in the corner beside the clock, whose and what, the command, one line of buttons. One set of distances: without room the name goes first, then lines of the command and with them Allow

iPhone `PocketIonModalSheet and the seven others` · Android `The same names` · Watch A full page

### Loading

It isn’t here yet. Grey bars, a ring, or a bar with a share. One of them.

- Something stored: show it. After 2 s the computer’s capsule says Syncing
- Nothing stored, from the network: grey bars in the shape of what comes
- One thing works: a ring in its place
- A ring always turns. What waits, or isn’t known, has no ring: a grey dot and the words for it, Queued or Not live. In the sidebar the word or the time alone
- A share is known: a bar with the number
- Never two at once, never over the whole screen, never the word Loading. VoiceOver and TalkBack keep one
- Under 300 ms nothing shows. After 2 s it says Connecting to MacBook Pro, after 10 s there is a way out

iPhone `PocketIonSkeletonRow in PocketIonLoadingContent, PocketIonRingSpinner` · Android `PocketIonSkeletonListCard in PocketIonLoadingContent, PocketIonBrandRingSpinner` · Watch The text itself says it

### Nothing here, or it failed

A page or a box with nothing to show. Icon, one line that says it, one line that says what to do, one button.

- Empty: say what will be here and how it gets here
- Search: No matches for “…”, and the way back to everything
- Failed: what, why, and Retry. Next to what failed, not in an alert
- If a part is there, show the part and one line about the rest
- The computer refused access: say that, with Retry. Never an empty page
- On a page with its icon and in a box. In a sheet without both, in the middle of the free room

iPhone `PocketIonStateCard` · Android `PocketIonStateCard` · Watch Two lines and one button

### The mark

PocketIon, and the state of a conversation. Ring, prompt, one dot.

- Always blue and gold. The dot says the state

iPhone `AntigravityBrandMark, on its tile AntigravityBrandVectorBadge` · Android `PocketIonBrandMark, on its tile PocketIonBrandTile` · Watch WatchPocketIonMark

## Sizes

| Distance | iPhone | Android | Name |
|---|---|---|---|
| Screen edge to anything | 16 | 16 | `Distance.edge` |
| Edge of a box to what is in it, both sides | 16 | 16 | `Distance.inset` |
| Icon to its text | 12 | 16 | `Distance.iconGap` |
| Section title to its box, box to its note | 8 | 8 | `Distance.underTitle` |
| Between sections | 20 | 20 | `Distance.section` |
| Between things side by side | 8 | 8 | `Distance.inline` |
| Title to its second line | 2 | 0 | `Distance.lines` |

| Row | iPhone | Android | Name |
|---|---|---|---|
| Room for a row’s icon | 34 | 40 | `Row.slot` |
| Row, one line | 52 | 56 | `Row.one` |
| Row, two lines | 60 | 72 | `Row.two` |
| A permission and what it allows | 70 | 72 | `Row.permission` |
| Height of the tinted badge in that room | 28 | 40 | `Row.badge` |
| A conversation in the sidebar | 44 | 48 | `Row.conversation` |
| The dot in front of a row’s second line | 7 | 7 | `Row.dot` |

| NameStart | iPhone | Android | Name |
|---|---|---|---|
| A name in the sidebar, under a section title | 16 | 28 | `NameStart.section` |
| A project in the sidebar, and a name under it | 62 | 64 | `NameStart.project` |

| Corner | iPhone | Android | Name |
|---|---|---|---|
| A box | 22 | 20 | `Corner.box` |
| Between the rows of a box | 0 | 4 | `Corner.between` |
| Picture, code block, anywhere but in a reply | 12 | 12 | `Corner.content` |
| What stands in a reply: code, a file, a picture, what a turn made, the changed files | 16 | 12 | `Corner.reply` |
| Code in a sentence | 5 | 4 | `Corner.inText` |
| A sheet | 44 | 28 | `Corner.sheet` |

| Button | iPhone | Android | Name |
|---|---|---|---|
| Full width, one per page | 50 | 56 | `Button.full` |
| In a bar, a sheet’s header, on a page | 44 | 48 | `Button.bar` |
| In a row or a card | 36 | 40 | `Button.row` |
| Next to a list’s title, chips | 32 | 32 | `Button.chip` |

| Bar | iPhone | Android | Name |
|---|---|---|---|
| The bar with its buttons is at least as high as | 56 | 64 | `Bar.height` |
| From a button to the title | 12 | 4 | `Bar.gap` |
| From its buttons to the first thing on the page | 16 | 16 | `Bar.under` |
| Its title gets smaller, down to this many % of its size, before it is cut | 80 | 80 | `Bar.titleLeast` |
| From a text size of this many % on, its title goes under it. On iPhone these are the accessibility sizes | 165 | 150 | `Bar.titleUnder` |
| Under the bar its title has at most this many lines | 3 | 3 | `Bar.titleLines` |
| Under the bar a conversation’s name has at most this many lines | 2 | 2 | `Bar.nameLines` |
| Under the bar the second line has at most this many lines. On iPhone its size is limited instead | 1 | 2 | `Bar.subtitleLines` |

| Icon | iPhone | Android | Name |
|---|---|---|---|
| In a line of text | 13 | 16 | `Icon.inline` |
| In a tinted badge | 15 | 20 | `Icon.badge` |
| In a row | 18 | 20 | `Icon.row` |
| In a bar, in the composer | 20 | 24 | `Icon.bar` |
| The badge on a page with nothing to show, how high | 28 | 28 | `Icon.state` |

| Ring | iPhone | Android | Name |
|---|---|---|---|
| In a line of text | 14 | 14 | `Ring.inline` |
| In a button, in a row, at the end of a list | 16 | 16 | `Ring.row` |
| Alone on a page or in a box | 22 | 22 | `Ring.alone` |

| Tile | iPhone | Android | Name |
|---|---|---|---|
| The mark on its tile: Home, one list or none | 52 | 52 | `Tile.home` |
| The top of the sidebar | 30 | 30 | `Tile.sidebar` |
| Welcome | 88 | 88 | `Tile.welcome` |
| About | 72 | 72 | `Tile.about` |

| Composer | iPhone | Android | Name |
|---|---|---|---|
| One line | 50 | 56 | `Composer.height` |
| Its corner, with one line and with more | 25 | 28 | `Composer.corner` |
| Room for + and for send, stop and speak | 36 | 48 | `Composer.button` |
| The circle of send and stop in that room | 36 | 40 | `Composer.circle` |
| From that button to the sides and the bottom | 7 | 4 | `Composer.inset` |

| Alert | iPhone | Android | Name |
|---|---|---|---|
| An alert. iPhone: the system’s | the system’s | 312 | `Alert.width` |
| Its corner | the system’s | 28 | `Alert.corner` |
| Its edge to what is in it | the system’s | 24 | `Alert.inset` |

| Changes | iPhone | Android | Name |
|---|---|---|---|
| The changed files of a turn, opened: at most this high. Four rows and a half | 274 | 292 | `Changes.list` |
| The end of that list that is cut fades over | 32 | 32 | `Changes.fade` |

| Cards | iPhone | Android | Name |
|---|---|---|---|
| Between the cards at the end of a turn. The first is 16 under the answer, the last 8 above the actions | 8 | 8 | `Cards.between` |
| The words beside a card’s button are at least this wide, more with larger text. Without that room the button goes under them | 144 | 144 | `Cards.words` |

| Suggestion | iPhone | Android | Name |
|---|---|---|---|
| A row of the suggestions above the composer | 50 | 56 | `Suggestion.row` |

| Attached | iPhone | Android | Name |
|---|---|---|---|
| What is handed over, above the text: how high, and a picture or a video how wide | 56 | 56 | `Attached.tile` |
| Pasted text, a quote, sound, a file from this phone: as wide as two pictures and the gap | 120 | 120 | `Attached.card` |
| The same from the text size largeText on. Then it is as high as its lines, and the pictures with it | 200 | 200 | `Attached.cardLarge` |
| The circle of its ✕, 4 inside the corner | 20 | 20 | `Attached.remove` |
| Room to touch it: up and into the gap, never over the next one | 36 | 40 | `Attached.removeTouch` |
| From the row to the text | 8 | 8 | `Attached.under` |

| Chip | iPhone | Android | Name |
|---|---|---|---|
| Before the glyph of a file above the text. It is as high as Button.chip | 10 | 10 | `Chip.before` |
| Between glyph, name and ✕, and after the ✕ | 6 | 6 | `Chip.between` |
| Its glyph, the only thing with a colour | 16 | 16 | `Chip.glyph` |
| Its ✕. The touch is 44, 48 on Android | 13 | 13 | `Chip.remove` |
| The room the ✕ stands in the middle of | 20 | 20 | `Chip.removeRoom` |
| The glyph of a name in the line of the text, in the composer and in a sent message. It grows with it | 15 | 15 | `Chip.inMessage` |
| From that glyph to the name | 3 | 3 | `Chip.inMessageGap` |
| The grey behind a name in the composer, how high. The line stays as high as the others | 20 | 20 | `Chip.inBox` |
| From its edge to what is in it | 6 | 6 | `Chip.inBoxSide` |
| Its corner | 10 | 6 | `Chip.inBoxCorner` |

| Top | iPhone | Android | Name |
|---|---|---|---|
| Room on top of a conversation, the same in every state | 44 | 44 | `Top.place` |
| Room at its end, for its computer, the same in every state. It ends 4 above the composer | 44 | 44 | `Top.end` |
| What it says there about earlier messages | 30 | 34 | `Top.capsule` |
| The ring there, alone or before the words | 14 | 14 | `Top.ring` |
| The ring of a list that is pulled, with what is around it | 40 | 40 | `Top.refresh` |
| That ring without what is around it, its line included. Android: Material’s | 22 | the system’s | `Top.arc` |
| Its line, while it is pulled and while it turns | 2.2 | the system’s | `Top.line` |
| The page rests this much lower while it refreshes | 60 | 0 | `Top.room` |

| SignIn | iPhone | Android | Name |
|---|---|---|---|
| The mark on the cover, its ring across | 56 | 56 | `SignIn.mark` |
| The mark and its words sit this much above the middle | 65 | 65 | `SignIn.higher` |
| From the mark to the words, from the words to a button | 20 | 20 | `SignIn.underMark` |
| Between the two lines | 4 | 4 | `SignIn.words` |
| Words to the sides of the screen | 32 | 32 | `SignIn.sides` |
| The note and the code, from the bottom edge | 50 | 50 | `SignIn.bottom` |
| Continue and Retry: the text and this on each side | 28 | 28 | `SignIn.buttonSides` |
| The box the triangle is drawn in, when Google can’t be reached | 40 | 40 | `SignIn.warning` |
| The app’s usual ring, under a mark that stands still | 26 | 26 | `SignIn.ring` |
| The lock before the address. It grows with the text | 11 | 11 | `SignIn.lock` |
| How far the page has loaded, under the bar | 2 | 2 | `SignIn.line` |

| NewPage | iPhone | Android | Name |
|---|---|---|---|
| The tile in the middle of a page nobody has written in yet. It doesn’t grow with the text | 56 | 56 | `NewPage.tile` |
| Its corner | 16 | 16 | `NewPage.corner` |
| What stands on it | 28 | 28 | `NewPage.glyph` |
| From the tile to the title | 16 | 16 | `NewPage.underTile` |
| From the title to the line under it | 8 | 8 | `NewPage.underTitle` |
| The words are at most this wide | 310 | 310 | `NewPage.text` |
| From the line to Retry | 16 | 16 | `NewPage.aboveButton` |
| Between the two pills, and from them to the composer | 8 | 8 | `NewPage.pills` |

| Computer | iPhone | Android | Name |
|---|---|---|---|
| Its capsule in the bar of Home | 44 | 44 | `Computer.height` |
| Room for the dot or the ring | 14 | 14 | `Computer.mark` |
| The dot | 8 | 8 | `Computer.dot` |

| Scanner | iPhone | Android | Name |
|---|---|---|---|
| What the camera sees, how high | 300 | 300 | `Scanner.picture` |
| The same with text at 200 % | 200 | 200 | `Scanner.pictureLeast` |
| The finder in it | 200 | 200 | `Scanner.finder` |
| The finder’s line | 4 | 4 | `Scanner.finderLine` |
| A row that says where the code is | 44 | 48 | `Scanner.step` |

| Table | iPhone | Android | Name |
|---|---|---|---|
| Above and below a cell | 10 | 12 | `Table.row` |
| Between columns | 16 | 16 | `Table.column` |
| Above a name that stands for several rows | 14 | 14 | `Table.nameAbove` |
| From that name to its first row | 2 | 2 | `Table.nameBelow` |
| Above and below a row with more than one line of its own: a list, or a text under its columns | 14 | 14 | `Table.item` |
| Above a long text with its head, in such a row | 6 | 6 | `Table.toText` |

| Sheet | iPhone | Android | Name |
|---|---|---|---|
| The search field in its header | 44 | 56 | `Sheet.field` |
| Header to what is under it | 16 | 16 | `Sheet.underHeader` |
| Above what stays at the bottom | 8 | 8 | `Sheet.pinnedTop` |
| Under what stays at the bottom | 16 | 24 | `Sheet.pinnedBottom` |
| The list fades out above it over | 28 | 28 | `Sheet.pinnedFade` |
| A grey section title while a list comes, its length | 92 | 92 | `Sheet.greyTitle` |
| Tabs over its list: one track, on Android filter chips | 36 | 32 | `Sheet.tabs` |

Allowed distances: 2, 4, 6, 8, 12, 16, 20, 24, 32.

Pinned conversations in the sidebar, then “9 more”. One more than this shows all: 5 (`Limit.pinned`).
Text size in per cent from which a name in the sidebar has two lines, its time or its number a line of its own, and the model a line of its own in the composer. With larger text than usual the model has it as soon as it would be cut. On iPhone the accessibility sizes: 150 (`Limit.largeText`).
Grey rows while a list comes, each as high as the one it stands for: 5 (`Limit.skeletonRows`).
Lines of a toast: 2 (`Limit.toastLines`).
Lines of a toast in the accessibility text sizes, on Android from 150 %: 3 (`Limit.toastLinesLargeText`).
A long name on a chip is shortened in the middle and keeps at least this many characters: 12 (`Limit.chipName`).
Cards of what a turn made, above its changed files. Then “2 more”, which opens Artifacts: 3 (`Limit.cards`).
Lines a cell may need in a table that doesn’t fit, at 62 % of the width. A column with a longer one is long text and has the whole width: 2 (`Limit.tableCell`).
Lines of such a text before it is opened, then “Read more”. One more than this shows all: 3 (`Limit.tableText`).
The same in the accessibility text sizes, on Android from 150 %: as many words as before: 6 (`Limit.tableTextLargeText`).
Old: lines of chips above the text. It goes when what is handed over is one row in the apps, size.attached: 3 (`Limit.chipLines`).

| Grey bars |  | Name |
|---|---|---|
| The bar for a title, how high | 12 | `Bars.title` |
| The bar for a second line, how high | 10 | `Bars.line` |
| Between the two | 8 | `Bars.gap` |
| Ink at, in light | 8 % | `Bars.light` |
| Ink at, in dark | 10 % | `Bars.dark` |
| Rows with one line: how wide, of the room for the text | 24 %, 46 %, 58 %, 40 %, 66 % | `Bars.oneWidths` |
| Rows with two lines: the title. Then from the first again | 62 %, 48 %, 70 % | `Bars.titleWidths` |
| and its second line | 38 %, 52 %, 30 % | `Bars.lineWidths` |

## Colours

| Name | For | Light | Dark |
|---|---|---|---|
| canvas | The page | #F4F5F7 | #08090A |
| card | A box | #FFFFFF | #131416 |
| bubble | Your message | #ECEEF1 | #18191B |
| well | A field, a chip | #EEF0F3 | #1D1E20 |
| code | Code | #F6F7F9 | #0B0C0E |
| ink | Titles, reading | #0C0D10 | #F4F5F6 |
| body | Long text | #2A2C31 | #D4D6DA |
| secondary | Second line, section title | #55585F | #8B8D93 |
| muted | Placeholder, arrow, disabled | #686B72 | #808288 |
| off | A button that can’t be used now, with a hairline round it. What is on it is muted | #EBECEE | #141516 |
| blue | Opens something, the cursor, progress | #255CE6 | #8EB4FF |
| amber | Needs you | #C27A0E text #8F5600 | #F2B866 |
| emerald | Unread, online, added | #198754 text #157347 | #6FD8A6 |
| coral | Failed, deletes | #CF372E text #C2352C | #F07167 text #F48A81 |

Colour only with a reason from the last four. What is normal has none.

## States of a conversation

The first that is true. The same in lists, on the mark, in the island, on the Lock Screen, in widgets, on the Watch and in notifications.

| State | Colour | Dot | Word |
|---|---|---|---|
| Needs you | amber | yes | Needs approval · 需要确认 |
| Running | none | no | the step it is at |
| Failed | coral | yes | Failed · 失败 |
| Unread | emerald | yes | New reply · 新回复 |
| Read | none | no | none |
| Not connected | none | no | Not live · 未实时同步 |

Not connected takes the place of Needs you and Running only, and makes the whole mark grey. Outside the app it is the last thing known and how long ago, in one line: Not live · 4 of 7, 9m ago. Without a button, a clock or a bar, because nobody knows if they are still true. A number alone in the island is how many cards are inside, live or not. The dot goes out when you open the conversation or mark it as read. Finished is not a state: it is unread, then read.

The mark is always the blue and gold ring with `>_`, only the dot says the state. A ring without `>_` is progress. One colour only where the system gives it, and in grey when it is not connected.

| The mark |  | Name |
|---|---|---|
| The square all of these are measured in | 24 | `Mark.grid` |
| The ring and the prompt | 2.2 | `Mark.line` |
| The same on the Watch, where it is small and on black | 2.3 | `Mark.watchLine` |
| The ring, around the middle of the square | 8.2 | `Mark.radius` |
| Where the ring starts, in degrees from the right, clockwise | -25 | `Mark.start` |
| How far it goes; what is left is the gap for the dot | 305 | `Mark.sweep` |
| The dot, across. No edge around it | 3.8 | `Mark.dot` |
| Its middle, from the left | 17.05 | `Mark.dotX` |
| Its middle, from the top | 5.54 | `Mark.dotY` |

## Where a pull request is

The same on its card under a reply and in Artifacts. The colours are the ones people know from GitHub; as a state, violet says merged and nothing else.

| State | Colour | Glyph | Word |
|---|---|---|---|
| Open | emerald | Two ways, one turns into the other | Open · 已提交 |
| Merged | violet | One way goes into the other | Merged · 已合入 |
| Draft | none | The way in is dotted | Draft · 草稿 |
| Closed | coral | A cross on the way in | Closed · 已关闭 |
| Not known | none | As open | none |

Not known until GitHub has answered, and when it can’t: never open by guess.

## From a tap to its result

| After |  | What happens |
|---|---|---|
| 100 ms | It answers the finger | The press shows. Nothing else moves. |
| 300 ms | Quicker than this: show nothing | Then grey bars for a page, a ring for one thing. Content that is there stays. |
| 2000 ms | Say what is going on | In words, with the name of the computer: Connecting to MacBook Pro. |
| 10000 ms | Offer a way out | Cancel, or Retry. Leaving the page never stops the work. |
| 500 ms | A ring that shows stays this long | So it never flickers. |
| 450 ms | A sheet has come up | Only now is what it shows asked for again, so that nothing in it changes on the way. |
| 120 ms | The last key, when the phone has what is searched | The list changes. |
| 250 ms | The last key, when the computer has to be asked | It is asked. |
| 30000 ms | A tap on what can’t be used now has said why | It says so again only after this, or when the reason is another one. VoiceOver and TalkBack say it every time. |

| What happened | What you see | What you feel |
|---|---|---|
| It worked, and you can see it | The thing itself changes. Nothing else | Nothing |
| It worked, and you can’t see it | A toast, one line: Archived. With Undo if there is one | Nothing |
| It worked, after you waited | The thing changes, or a toast | Success |
| It failed | What it was before comes back. One line where you are, with Retry | Error |
| It is still on its way | It counts as done here. If it fails later, it comes back and says so | Nothing |
| The computer isn’t there | What is stored stays. What needs the computer says so in place. A message waits and is sent later | Nothing |

A toast stays 2 s, with a button 3 s, one that explains in sentences what went wrong 6 s. With VoiceOver or TalkBack one with a button stays until it is closed.

### Ask first, or undo

| When | What | For example |
|---|---|---|
| You can undo it | Do it at once. A toast with Undo | Archive, Pin, Mark as read |
| You can’t undo it, and you may not expect it | Ask first, with the system’s alert. The button names the act: Delete | Delete a conversation, remove a computer, revert a file |
| You asked for just that | Don’t ask again | Stop, Sign out with nothing unsent |
| It wants your word on its plan | Proceed, on the plan’s card. No panel: what you want changed you write in the composer | An implementation plan |
| The agent wants to do it | The panel on the composer: Allow or Deny. Risky ones say why | Commands, files outside the project |

### Under the finger

| When | iPhone | Android | Apple Watch |
|---|---|---|---|
| A tap on a button, a row, a link | none | none | none |
| Another value: a switch, a segment, a step of a slider | selection | SEGMENT_TICK, TOGGLE_ON, TOGGLE_OFF | click |
| Send, stop, speaking starts or ends | impact, light | VIRTUAL_KEY | start, stop |
| It worked, after you waited | success | CONFIRM | success |
| It failed | error | REJECT | failure |
| Something needs you while the app is open | warning | none, the notification does it | notification |

One per act. The system adds its own for a long press and the edge of a list. Off when the phone’s haptics are off.

| Press | Scale | Opacity |
|---|---|---|
| A button | 0.97 | 0.88 |
| A row, a box | 1 | 0.88 |

That is iPhone. Android has the ripple.

### Gestures

|  |  |
|---|---|
| Tap | Opens it, or does what the button says |
| Touch and hold | The same menu as •••. In text: select |
| Swipe from the edge | Back. Never anything else |
| Pull down | Asks the computer again. Only in lists that come from it |
| Swipe down on a sheet | Closes it. Not once something is typed |
| Pinch, two taps | Pictures and diagrams only |
| The rule | Nothing can be done by a gesture alone. There is always something to tap |

## For everyone

|  |  |
|---|---|
| Large text | Every page works at 200 %: rows grow, two columns become one, nothing is cut off that isn’t cut off at 100 % |
| Read aloud | Say the thing, its state, then what a tap does. A picture without meaning is silent. Times are said in full: 5 minutes ago |
| Colour | Never alone: a word, a glyph or a number says the same. Text 4.5 : 1 |
| Reduce Motion | Fades of 200 ms, or nothing. Nothing flies. Only a ring that says something works goes on turning |
| Touch | 44 on iPhone and Watch, 48 on Android, also when the picture is smaller |

## Motion

|  |  |
|---|---|
| The system first | Pages, sheets, menus and alerts move the way the platform moves them. The springs here are for what we draw |
| What moves | Position, size and opacity. No blur, no shadow, no colour that runs |
| How long | 500 ms at most. Launch is the one exception: 1 s, once |
| Nothing waits for it | What moves can be tapped, and the next change starts from where it is |
| Reduce Motion | On iPhone and Watch, and with animations off on Android: a fade of 200 ms, or nothing. Nothing flies, no halo, grey bars stand still. A ring that says something works goes on turning |

| Spring | Response | Damping | Android | Name |
|---|---|---|---|---|
| A button goes in and out | 0.2 s | 1 | fastSpatial | `Motion.Spring.press` |
| Something opens in its place | 0.32 s | 0.9 | defaultSpatial | `Motion.Spring.open` |
| It closes again | 0.24 s | 1 | fastSpatial | `Motion.Spring.close` |
| The composer grows by a line | 0.25 s | 1 | fastSpatial | `Motion.Spring.composer` |
| Home’s greeting and its lists move to their other place | 0.4 s | 1 | the same | `Motion.Spring.greeting` |
| A capsule gets wider or narrower | 0.32 s | 0.9 | the same | `Motion.Spring.width` |
| Home comes from 90 % to its size | 0.6 s | 0.8 | the same | `Motion.Spring.home` |
| An icon lands in its row | 0.36 s | 0.55 | the same | `Motion.Spring.icon` |
| The dot lights up in the island | 0.35 s | 0.5 | the same | `Motion.Spring.dot` |

| Curve | x1, y1, x2, y2 | Name |
|---|---|---|
| The ring goes round once | 0.65, 0, 0.35, 1 | `Motion.Curve.turn` |
| The ring opens | 0.4, 0.2, 0.25, 1 | `Motion.Curve.widen` |
| It turns on while it opens | 0.2, 0.6, 0.2, 1 | `Motion.Curve.away` |
| The ring of the mark on Home finds its place | 0.2, 0.6, 0.1, 1 | `Motion.Curve.settle` |

| Base |  | Name |
|---|---|---|
| What was grey bars becomes content. Also everything under Reduce Motion | 200 ms | `Motion.Base.fade` |
| A toast and suggestions come up by | 8 | `Motion.Base.rise` |

| Ring |  | Name |
|---|---|---|
| The ring of something that works goes round once, at an even pace | 1000 ms | `Motion.Ring.turn` |

| Word |  | Name |
|---|---|---|
| The old word goes up by, the new one comes from below by | 6 | `Motion.Word.rise` |
| The old one fades out | 120 ms | `Motion.Word.leave` |
| The new one starts | 60 ms | `Motion.Word.after` |
| The new one fades in | 200 ms | `Motion.Word.enter` |

| Greeting |  | Name |
|---|---|---|
| Getting small: the logo and the big line fade | 100 ms | `Motion.Greeting.out` |
| and this much after that began the rest starts to move | 60 ms | `Motion.Greeting.moveAfter` |
| Getting large: this much after the rest began to move they come back | 200 ms | `Motion.Greeting.inAfter` |
| in | 200 ms | `Motion.Greeting.in` |
| The logo’s size when it isn’t there | 90 % | `Motion.Greeting.scale` |

| Computer |  | Name |
|---|---|---|
| The dot from one colour to the next | 300 ms | `Motion.Computer.colour` |
| The same when the computer is gone | 200 ms | `Motion.Computer.colourLost` |
| The dot becomes a ring | 200 ms | `Motion.Computer.dotToRing` |
| The arc grows to a full circle and turns green | 220 ms | `Motion.Computer.ringGrow` |
| Then it shrinks into the dot | 180 ms | `Motion.Computer.ringShrink` |
| The halo breathes in | 900 ms | `Motion.Computer.haloIn` |
| The halo breathes out | 900 ms | `Motion.Computer.haloOut` |
| It closes from where it is | 250 ms | `Motion.Computer.haloClose` |
| The halo across, at its largest | 24 | `Motion.Computer.halo` |
| Its size at its smallest | 60 % | `Motion.Computer.haloScale` |
| Its opacity at its smallest | 25 % | `Motion.Computer.haloLow` |
| Its opacity at its largest | 95 % | `Motion.Computer.haloHigh` |
| Breaths, at least | 1 | `Motion.Computer.haloLeast` |
| Breaths, at most. After that only the word stays | 10 | `Motion.Computer.haloMost` |
| Its size when it comes and when it has closed | 40 % | `Motion.Computer.haloAway` |
| Its light is even up to this part of the way out | 30 % | `Motion.Computer.haloInner` |
| as strong as | 60 % | `Motion.Computer.haloInnerLight` |
| and at this part of the way | 55 % | `Motion.Computer.haloMiddle` |
| as strong as | 34 % | `Motion.Computer.haloMiddleLight` |
| The line of the ring | 1.8 | `Motion.Computer.ringLine` |
| How much of it is drawn while it turns | 28 % | `Motion.Computer.ringArc` |
| One round of the ring | 1000 ms | `Motion.Computer.ringRound` |
| The dot grows to, as the ring comes | 1.5 × | `Motion.Computer.dotAway` |
| The dot comes back from, as the ring shrinks | 1.2 × | `Motion.Computer.dotBack` |

| Launch |  | Name |
|---|---|---|
| The ring comes off, if the stored data is there | 300 ms | `Motion.Launch.go` |
| It comes off in any case | 800 ms | `Motion.Launch.latest` |
| One more round while it waits | 900 ms | `Motion.Launch.round` |
| iPhone: the ring starts to move, while the system’s own picture fades out over it | 80 ms | `Motion.Launch.ringAfter` |
| The first round ends this much after go | 60 ms | `Motion.Launch.turnAfter` |
| The mark is pressed | 240 ms | `Motion.Launch.press` |
| to | 90 % | `Motion.Launch.pressScale` |
| The ring opens to past the corners | 700 ms | `Motion.Launch.widen` |
| and turns on by | 200° | `Motion.Launch.turnMore` |
| It ends this far past a corner | 24 | `Motion.Launch.beyond` |
| Its line ends at | 1.5 | `Motion.Launch.line` |
| and gets thinner with the radius, to the power of | 0.8 | `Motion.Launch.lineThins` |
| Inside, Home is clear up to this part of the ring | 84 % | `Motion.Launch.holeClear` |
| The same when phone and app differ in light and dark | 97.5 % | `Motion.Launch.holeClearOther` |
| The launch colour inside the ring starts to fade, from go | 160 ms | `Motion.Launch.colourFrom` |
| and is gone | 320 ms | `Motion.Launch.colourTo` |
| The prompt gets small and fades, from go | 120 ms | `Motion.Launch.promptOut` |
| to | 40 % | `Motion.Launch.promptScale` |
| Android: the disc behind the mark gets small and fades, from go | 170 ms | `Motion.Launch.discOut` |
| to | 55 % | `Motion.Launch.discScale` |
| The words fade, from go | 140 ms | `Motion.Launch.wordsOut` |
| Home starts to grow, from go | 100 ms | `Motion.Launch.homeAfter` |
| from | 90 % | `Motion.Launch.homeScale` |
| The ring of the mark on Home starts to turn, from go | 100 ms | `Motion.Launch.badgeAfter` |
| and takes | 800 ms | `Motion.Launch.badge` |
| A dot that goes round on the ring, across | 8 | `Motion.Launch.ion` |
| Dots at most | 4 | `Motion.Launch.ionMost` |
| The computer’s dot starts to grow | 40 ms | `Motion.Launch.ionFrom` |
| and is there | 180 ms | `Motion.Launch.ionTo` |
| The others grow, from go | 110 ms | `Motion.Launch.ionIn` |
| The dot of the first row starts this far round the ring from its gap | 120° | `Motion.Launch.ionFirst` |
| of the second row | 60° | `Motion.Launch.ionSecond` |
| of the third row | 180° | `Motion.Launch.ionThird` |
| A dot gets slower on its way: what is left of the time, to the power of | 1.6 | `Motion.Launch.ionSlows` |
| A dot that has landed swells once, to | 1.5 × | `Motion.Launch.swell` |
| in | 260 ms | `Motion.Launch.swellTime` |
| An icon that lands springs up from | 35 % | `Motion.Launch.iconScale` |
| Home and all its marks stand still, from go | 1000 ms | `Motion.Launch.done` |
| Opened on another page, or Reduce Motion: the launch screen fades | 200 ms | `Motion.Launch.fade` |

| Composer |  | Name |
|---|---|---|
| Send stays where it is while nothing can be sent, this strong | 42 % | `Motion.Composer.blocked` |

| SignIn |  | Name |
|---|---|---|
| The cover comes and goes | 200 ms | `Motion.SignIn.cover` |
| The ring of the mark, one round | 900 ms | `Motion.SignIn.round` |
| Then it says Still opening | 5000 ms | `Motion.SignIn.still` |
| On the relay page without cookies: show the page | 3000 ms | `Motion.SignIn.stuck` |
| Signed in and not through: Continue | 6000 ms | `Motion.SignIn.button` |

| Island |  | Name |
|---|---|---|
| The old ring, dot and right side fade out | 120 ms | `Motion.Island.leave` |
| Pieces of the new ring | 24 | `Motion.Island.pieces` |
| Each reaches into the next by | 0.6° | `Motion.Island.overlap` |
| Each is thinner than the ring by this many pixels | 1.2 px | `Motion.Island.thinner` |
| From one piece to the next | 30 ms | `Motion.Island.step` |
| One piece fades in | 160 ms | `Motion.Island.piece` |
| The whole ring comes over them | 800 ms | `Motion.Island.whole` |
| and fades in | 200 ms | `Motion.Island.wholeIn` |
| The dot and the right side come | 840 ms | `Motion.Island.dot` |
| The dot from | 20 % | `Motion.Island.dotScale` |
| The right side fades in | 200 ms | `Motion.Island.rightIn` |
| All of it | 1200 ms | `Motion.Island.all` |

## Words

|  |  |
|---|---|
| Buttons | One or two words, the act itself: Retry, Delete. Not OK, not Yes |
| Sentences | Short. The thing first, then what is with it. No full stop in one line |
| Failed | Couldn’t + what + why, then what you can do. No code, no HTTP |
| Capitals | The first word only. Names keep theirs: Remote Control, MacBook Pro |
| Chinese | A space between Chinese and Latin letters or numbers. Names from Antigravity stay English |
| Names | The computer, project and conversation by their own name when there is one |

| Say | 说 | It is | Not |
|---|---|---|---|
| computer | 电脑 | What Antigravity runs on. The cloud one is called Cloud, 云端 | host, PC, desktop, machine · 主机, 桌面端, 宿主 |
| conversation | 对话 | You and the agent, from the first message on | chat, session, thread · 会话, 聊天 |
| agent, subagent | Agent、子 Agent | Who works for you | worker, assistant · 代理, 智能体 |
| project | 项目 | The folder or repository it works in | workspace · 工作区 |
| artifact | 产物 | What the agent made for you to look at | output, deliverable |
| automation | 自动化 | A prompt that runs on a schedule | scheduled task · 定时任务 |

| Button, state |  | When | Not |
|---|---|---|---|
| Retry | 重试 | The button that does it again | Try again |
| Allow | 允许 | Lets the agent do this one thing | Accept, Yes |
| Approve all | 全部批准 | Lets it do all that waits in the list | Allow all |
| Deny | 拒绝 | Doesn’t let it | Reject, Decline |
| Stop | 停止 | Ends what runs | Cancel, Abort |
| Cancel | 取消 | Closes, nothing has changed | Dismiss, Never mind |
| Done | 完成 | Closes, what you changed is kept | OK, Finish |
| Close | 关闭 | Said by VoiceOver and TalkBack for ×, never shown | Dismiss |
| Delete | 删除 | Gone everywhere, for good | Remove, Erase |
| Remove | 移除 | Gone from this app, still there on the computer | Delete |
| Revert | 还原 | A file goes back to what it was before. For a conversation: 回退 | Undo, Discard, Reset |
| Undo | 撤销 | Takes back what you just did | Restore |
| Online | 在线 | The computer can be reached | Connected |
| Offline | 离线 | It can’t | Disconnected, Unavailable |
| Syncing | 正在同步 | Reached, getting what is new, including the first messages, for more than 2 s | Loading, Refreshing |
| Delayed | 同步延迟 | Behind for 10 s, and the last check failed | Sync delayed, Degraded, Stale |
| Connecting | 正在连接 | Read aloud while the ring turns for the first time | Loading |
| Reconnecting | 正在重连 | It was there a moment ago, the app tries again | Connecting again |
| No conversations yet | 还没有对话 | A list of conversations that has none | No recent chats |
| No project | 无项目 | A conversation that belongs to none | No Project, Outside of project |
| New project | 新建项目 | Makes one, pinned under the list | New Project… |
| New worktree | 新建 Worktree | The next conversation gets its own checkout | Create worktree |
| Local | 本地 | What runs on your computers, over their projects | Desktop |
| Clear search | 清除搜索 | Empties the search field: the button under “No matches for …”, and read aloud for the one in the field | Reset, Clear |
| Reconnect | 重新连接 | The button under a computer that can’t be reached | Connect again, Retry |
| Needs review | 待审查 | An artifact that waits for you to read it, in amber | Draft ready, Review needed |
| Open | 已提交 | Where a pull request is, in emerald. Waits to be merged | Active, In review · 已打开 |
| Draft | 草稿 | A document that waits for your word, and a pull request that isn’t ready, in grey | WIP |
| Merged | 已合入 | The same, in violet | Landed · 已合并 |
| Closed | 已关闭 | The same, in coral. It was not merged | Rejected, Declined |
| Search conversations & projects | 搜索对话与项目 | The field of Search | Search |
| Search looks at titles and project names. | 只搜索标题和项目名。 | Under “No matches for …”, in Search | Try another word |
| Search branches | 搜索分支 | The field of Branch, while nobody has counted them | Search |
| Search projects | 搜索项目 | The field of Project, while there is none | Search 0 projects |
| In another worktree | 在另一个 worktree 中 | Under a branch that another worktree has checked out, before its path | Checked out elsewhere, Unavailable |
| Keeps your checkout untouched | 保持当前工作区不变 | Under New worktree | Creates an isolated workspace |
| Applies from your next message, in this conversation. | 从这个对话的下一条消息开始生效。 | Under the models | Applies to this session · 本会话 |
| Showing the default list · Connect a computer and tap Refresh to see your models | 当前为默认列表 · 连接电脑后点击刷新以同步账号模型 | Over the models, while no computer has sent its own list | Default catalog |
| Already subscribed? Refresh models | 已购买？刷新模型列表 | The second button of a model that isn’t in your plan | Refresh |
| Needs you | 需要确认 | The title over what waits for you: on Home, in its sheet, in Background tasks | Waiting, Pending approvals · 待你处理 |
| Versions | 版本 | The title over which Antigravity and which PocketIon go together, when nothing has to be updated | Version compatibility |
| Update available | 发现新版本 | The title over what is new in a version of this app that can be had | Update Available, New version |
| Enjoying PocketIon? | 喜欢 PocketIon 吗？ | The title over where this app can be rated | Rate us |
| Cloud permissions | 云端权限 | The title over the permissions of a conversation in Cloud | Remote Permissions |
| This conversation only. Default for new conversations: Settings › Permissions. | 只对当前对话生效。新对话的默认值在「设置 › 权限」。 | Under the permissions of one conversation | Applies to this conversation |
| Default for new conversations. Syncs with Settings › Permissions. | 新对话的默认值，与「设置 › 权限」同步。 | Under the permissions new conversations start with | The default for this computer |
| Default for new Cloud conversations. Syncs with Settings › Permissions. | 新云端对话的默认值，与「设置 › 权限」同步。 | The same for Cloud | Remote |
| Auto is local-only: Cloud offers Request Review or Turbo. | 「自动」只在你自己的电脑上可用：云端提供「请求审核」或「极速」。 | After each of these three. In Chinese with the names that the rows have | Auto 仅限本机 |
| Turbo skips command confirmations for this conversation only. The settings on your computer stay unchanged. | 「极速」只跳过当前对话的命令确认，电脑上的设置不变。 | In amber in place of the note, while Turbo is on for one conversation |  |
| Turbo skips command confirmations everywhere on this computer. | 「极速」会跳过这台电脑上的所有命令确认。 | The same while Turbo is what new conversations start with |  |
| Turbo skips command confirmations for new Cloud conversations. | 「极速」会跳过新云端对话的所有命令确认。 | The same for Cloud |  |
| Couldn’t save the permissions on the computer. | 无法把权限保存到电脑上。 | The computer refused another permission. With Retry | What the computer wrote, Failed to sync |
| Your computer is offline. Connect it to change the permissions. | 电脑已离线，连接后才能修改权限。 | Another permission was picked while the computer can’t be reached | Paired Mac/PC is offline |
| No Network | 无网络 | The phone itself has no network. In place of the name | No internet, Offline |
| Sign in needed | 需要重新登录 | The computer is there, but the sign-in for it has ended | Session expired, Unauthorized |
| Show them all | 全部显示 | What a tap on “9 more” does, read aloud | Expand, Load more |
| Cloud | 云端 | The name of the computer in the cloud, and what runs without one of yours | Antigravity Cloud, Remote, VM |
| This computer | 这台电脑 | Alone, in a list or as a title: a computer whose name isn’t known | Desktop, This Mac/PC, Host |
| Your computer | 你的电脑 | In a sentence about a computer without a name. Inside the sentence without its capital | The computer, The host |
| All computers | 全部电脑 | The choice that shows every computer | All hosts |
| Your Google sign-in has expired. Sign in again, then retry. | Google 登录已过期。请重新登录，然后重试。 | The computer is reached through Google, and the sign-in on this phone ran out | Sign in again on the computer |
| This version of Antigravity can’t browse folders. Enter a path above. | 这个版本的 Antigravity 暂不支持浏览文件夹，请在上方输入路径。 | Under the path in Choose folder, when the Antigravity on the computer is too old to list folders | This computer can’t show its folders yet |
| Needs an update | 需要更新 | The Antigravity on the computer is too old for it | Needs PC update |
| Update | 更新 | Shows how to update Antigravity or this app. In the title it stands before the name of what is behind: Update Antigravity, and under it the computer; Update PocketIon | Update PC, Upgrade · 更新电脑端 |
| Sign in to Google | 重新登录 Google | The one button under that sentence | Retry, Sign in with Google Again |
| Not available | 不可用 | Only read aloud, for a row that can’t be picked. Its second line says why | Disabled |
| Edit | 编辑 | Puts a message back into the box | Modify, Re-edit |
| Working | 正在处理 | Only read aloud: the button you tapped is at it, the ring says it to the eye | Loading, Processing, Please wait |
| Earlier messages | 更早消息 | On top of a conversation, the button that gets more | Load earlier messages |
| Getting earlier messages | 正在获取更早消息 | On top of a conversation, while they come, for more than 2 s | Loading earlier messages |
| Slow connection | 网络较慢 | On top of a conversation after 10 s with stored messages and a delayed read. Keep Retry available while online | Slow network |
| Couldn’t load earlier messages | 无法加载更早消息 | On top of a conversation, when they didn’t come. With Retry | Retry loading earlier messages |
| Earlier messages aren’t on this phone | 更早的消息不在这部手机上 | On top of a conversation, while its computer can’t be reached and the phone has no more. Plain, nothing to tap | Offline, Load failed |
| Beginning | 最早的消息 | On top of a conversation, between two lines, when nothing is older | Reached earliest message |
| Refreshing | 正在刷新 | Only read aloud, for the ring of a list that was pulled | Loading |
| Pull to refresh | 下拉刷新 | Only read aloud, for the ring of a list while the finger pulls it | Release to refresh |
| Couldn’t refresh | 无法刷新 | A list that was pulled got nothing. With Retry | Refresh failed |
| New automation | 新建自动化 | The bar over an automation that wasn’t sent yet | New Automation, Create automation |
| Edit automation | 编辑自动化 | The title over the form of an automation, and the button that opens it | Edit Automation |
| Run now | 立即运行 | Starts an automation without waiting for its time | Run Now, Trigger |
| Schedule | 时间安排 | When an automation runs | Timing, Cron · 定时计划 |
| Always on | 常驻运行 | An automation that waits for something to happen instead of a time | Always On, Event-driven · 持续运行 |
| New conversation | 新建对话 | The bar over a conversation that wasn’t sent yet | New chat, New session |
| Say what should run, and when | 说说要做什么、什么时候做 | The middle of a new automation | Create Automation with Prompt |
| The agent sets up the schedule with you. | Agent 会和你一起定好计划。 | The line under it | Review or edit the prompt below, then tap Send |
| What should we build? | 要做点什么？ | The middle of a new conversation, without a line under it | Conversation Ready |
| No internet connection | 无网络连接 | The title when the phone itself has no internet | Offline, You are offline |
| Your text is kept. Send it when the computer is back. | 文字会保留。等电脑恢复后发送。 | The computer can’t be reached and there is no other one | Cannot send |
| Your text is kept. Send it when the computer is back, or pick another one below. | 文字会保留。等电脑恢复后发送，或在下方换一台。 | The same with another computer to pick | Switch to an online device below to continue |
| Your text is kept. Send it when you are back online. | 文字会保留，联网后再发送。 | Under No internet connection | Connect to the internet before sending |
| Pick another project | 换一个项目 | Only read aloud, for what a tap on the project above the composer does | Select project |
| Pick another computer | 换一台电脑 | Only read aloud, for what a tap on the computer above the composer does | Target Device, Switch host |
| Hold to speak | 按住说话 | The Watch’s pill for a new task. Held, it records | New task, Dictate |
| Hold to reply | 按住回复 | The same in a conversation | Reply by voice |
| Hold to answer | 按住回答 | The same on a question | Dictate your answer |
| Speak | 说话 | The same pill on a Watch too small for the sentence | Voice |
| New task | 新任务 | The name of the page while you speak, and of its row until it has a title | New conversation |
| Reply | 回复 | The name of the page while you speak to a conversation | Respond |
| Answer | 回答 | The name of the page while you answer a question | Respond |
| the question | 这个问题 | Who an answer goes to, after To | question |
| Release to send | 松开发送 | While the finger is on the pill | Recording, Listening |
| Slide off to cancel. | 滑出取消。 | The line under it | Drag away to cancel |
| Release to cancel | 松开取消 | While the finger is off the pill | Cancelled |
| Slide back to go on. | 滑回继续。 | The line under it | Drag back to continue |
| Tap to send | 轻点发送 | After a tap on the pill: hands free, until the next tap | Stop |
| Take your time. | 慢慢说。 | The line under it | Listening |
| Transcribing… | 正在转写… | iPhone has the recording and writes it down | Processing, Thinking |
| Starting… | 正在启动… | The computer has the task and hasn’t begun | Sending |
| Didn’t catch that | 没听清 | iPhone heard no words | No speech detected, Transcription failed |
| Not sent | 未发送 | A message from the Watch that didn’t arrive. With Send again | Failed to send |
| Send again | 重新发送 | Next to Not sent | Retry, Try again |
| Queued | 已排队 | A message that waits. With what it waits for, in the sidebar alone at the right | Pending |
| Sending | 正在发送 | It is on its way | Submitting |
| for iPhone | 等待 iPhone | What a queued message waits for, after Queued | Waiting for iPhone |
| No iPhone | 无 iPhone | The Watch doesn’t reach the iPhone. In place of the name | iPhone not connected, Disconnected |
| Cached | 缓存 | What the Watch shows is from before. With how long ago | Stale, Offline copy |
| Computers | 电脑 | The Watch’s page to pick one | Devices, Hosts |
| Always on | 始终在线 | Cloud, while the Watch can’t ask | Online |
| Can’t reach | 无法连接 | A computer while the iPhone has no network | Unreachable, Offline |
| Sync now | 立即同步 | The Watch asks the iPhone again | Refresh |
| Waiting for iPhone | 等待 iPhone | The Watch has nothing yet. Heading | Connecting to iPhone |
| Open PocketIon on iPhone to sync. | 在 iPhone 上打开 PocketIon 以同步。 | The line under it | Launch the app on your phone |
| Sign in on iPhone | 在 iPhone 上登录 | No computer and no sign-in yet. Heading | Not signed in |
| Open PocketIon on iPhone to sign in or pair. | 在 iPhone 上打开 PocketIon 登录或配对。 | The line under it | Pair a host |
| Not synced | 未同步 | In place of the name, before the first sync | No data |
| Not paired | 未配对 | In place of the name, without a computer | No host |
| No active agents | 没有活跃的 Agent | Home on the Watch when nothing runs or waits. Heading | No sessions, Empty |
| Start one by voice. | 用语音开始一个。 | The line under it | Tap Speak |
| Bring iPhone nearby. | 把 iPhone 拿近一点。 | The Watch doesn’t reach the iPhone, on Computers | iPhone not connected |
| Connect iPhone to Wi-Fi or cellular. | 让 iPhone 连上 Wi-Fi 或蜂窝网络。 | The iPhone has no network, on Computers | Check your connection |
| Needs iPhone to approve | 需要 iPhone 才能允许 | Over a locked Hold to allow | Unavailable |
| Needs iPhone to answer | 需要 iPhone 才能回答 | Over a locked Hold to answer | Unavailable |
| iPhone has no network | iPhone 无网络 | Over a locked button | Offline |
| Hold to allow | 按住允许 | The Watch allows only what is held | Allow, Tap to approve |
| Run this command? | 运行此命令？ | The question over a command | Approve command |
| Allow access to this path? | 允许访问此路径？ | The question over a file | Approve file access |
| Allow access to this folder? | 允许访问此文件夹？ | The question over a folder | Approve folder access |
| Allow fetching this URL? | 允许读取此网页？ | The question over a page the agent wants to read | Approve request |
| Allow sending terminal input? | 允许发送终端输入？ | The question over what goes to a running command | Approve input |
| Allow this MCP tool? | 允许使用此 MCP 工具？ | The question over a tool | Approve tool call |
| Allow uploading files? | 允许上传文件？ | The question over files that leave the computer | Approve upload |
| Allow running workflow script? | 允许运行动态工作流脚本？ | The question over a workflow | Approve workflow |
| Allow this deployment? | 允许执行部署？ | The question over a deployment | Approve deployment |
| Allow extension action? | 允许执行扩展操作？ | The question over what an extension does | Approve extension |
| Approve | 需要确认 | A row that waits, where the computer’s name stands behind it | Approve command |
| Question | 问题 | The agent asks something | Input needed |
| Plan to review | 待审阅的计划 | The agent waits for a word on its plan | Plan review |
| Answered | 已回答 | A question after the answer | Resolved |
| Recommended | 推荐 | The answer the agent would take | Default |
| Working… | 正在工作… | The agent works and hasn’t said on what | Running, Thinking |
| Read more | 全文 | At the end of the last line of a long text in a table. Opens it where it is | More, Expand, Show all |
| Read less | 收起 | Under that text when it is open | Less, Collapse, Show less |
| Full reply | 完整回复 | The rest of a long answer | Show more, Read more |
| On iPhone | 在 iPhone 上看 | Opens it there | Open on phone, Continue on iPhone |
| On iPhone | 去 iPhone | The same pill on a Watch too small for the sentence | Phone |
| On iPhone or Mac | 在 iPhone 或 Mac 上看 | Where the Watch can’t show it | Not supported |
| Conversation | 对话 | The name of the page before its title is there | Chat, Session |
| Can’t show this one | 无法显示这个对话 | The iPhone doesn’t have it. Heading | Session unavailable |
| Open PocketIon on iPhone, then try again. | 在 iPhone 上打开 PocketIon，然后重试。 | The line under it, with Retry | Something went wrong |
| Couldn’t load | 无法加载 | What was asked for didn’t come. With Retry | Failed to load |
| Code block | 代码块 | Code in an answer, before it is opened | Snippet |
| This one can only be answered on your computer. | 这个只能在电脑上回答。 | A question the iPhone can’t answer either | Unsupported |
| Say what the agent should do. | 说说要让 Agent 做什么。 | Over the system’s dictation, without an iPhone | Dictate a prompt |
| Microphone is off | 麦克风已关闭 | PocketIon may not record | Permission denied |
| Turn it on in the Watch’s Settings. | 在手表的“设置”中打开。 | The line under it | Grant access |
| Speech is off on iPhone | iPhone 未开启语音识别 | The iPhone may not write it down | Not authorized |
| Unlock iPhone once to reconnect. | 解锁一次 iPhone 即可重新连接。 | The iPhone was restarted and not unlocked since | Unlock your paired iPhone |
| Send | 发送 | The button that sends what was said or typed | Submit |
| Back | 返回 | The button that goes back one page | Return |
| New task by voice | 用语音新建任务 | What VoiceOver says for the mic on the Watch’s Home | Speak, new voice task |
| Reply by voice | 用语音回复 | What VoiceOver says for the mic in a conversation on the Watch | Dictate |
| Voice message | 语音消息 | A recording that waits and has no words yet | Audio |
| Couldn’t record | 无法录音 | The Watch’s microphone didn’t start | Recording failed |
| Couldn’t open dictation | 无法打开听写 | The system’s dictation didn’t come up, without an iPhone | Dictation unavailable |
| Double-tap and hold | 双击并按住 | What VoiceOver adds to Hold to allow | Long press |
| Allowed | 已允许 | The computer has the Allow | Approved |
| Denied | 已拒绝 | The computer has the Deny | Rejected |
| Approve it on iPhone | 在 iPhone 上允许 | A command that isn’t wholly readable on the Watch | Open on iPhone to approve |
| Unlock your Watch to allow | 解锁手表后才能允许 | The Watch is locked or not on the wrist | Wrist not verified |
| Nothing to approve | 没有需要确认的操作 | The complication opened an approval that is gone | No pending approvals |
| Deletes files | 删除文件 | What a command can do that has no way back | Destructive, High risk |
| Destructive Git action | 破坏性 Git 操作 | The same: git reset --hard, git push --force | Dangerous |
| Elevated privileges | 高权限操作 | The same: sudo, chmod | Root access |
| Already answered | 已处理 | An Allow, a Deny or an answer that came after another one | Request is no longer pending |
| Sent | 已发送 | Said out loud after the name of where it went | Dispatched |
| Speak status | 朗读状态 | The switch at the end of Computers. On, the Watch says what was sent and which conversation is done | Voice feedback, Mute |
| Sent, not confirmed yet | 已发送，尚未确认 | It may have arrived, and nobody knows yet | Unconfirmed, Checking |
| No messages yet | 还没有消息 | A conversation on the Watch before its first message | Empty, Nothing here |
| Earlier ones need iPhone | 更早的消息需要 iPhone | The Watch has no more and doesn’t reach the iPhone | Load failed |
| Stopped | 已停止 | A turn that was ended and that nobody timed | Cancelled, Aborted |
| Text | 文本 | What a long message of your own is, on its card | Message |
| HTML page | HTML 网页 | The kind of a file, under its name | Webpage, .html |
| Notebook | 笔记本 | The same | Jupyter, .ipynb |
| Image | 图片 | The same | Picture, PNG |
| Video | 视频 | The same | Movie, MP4 |
| Audio | 音频 | The same | Sound, MP3 |
| Preview | 预览 | A page that runs, with its site under it | URL, Link |
| Plan | 计划 | The plan of the agent, as a card on the Watch | implementation_plan.md |
| Implementation plan | 实施计划 | The same on the phone: its card in a conversation, its page | Implementation Plan, implementation_plan.md |
| Walkthrough | 变更说明 | What the agent says it did, as a card | walkthrough.md |
| Open | 打开 | Opens the card it stands on: a page, a document, a link | View, Launch, Preview · 查看 |
| Proceed | 开始执行 | The plan is fine, the agent starts on it. Antigravity’s own word, on the plan’s card and on its page | Approve plan, Continue · 批准计划, 继续 |
| Proceeded | 已开始执行 | Under the plan’s name after that | Approved · 已批准 |
| Changes in this turn | 这一轮的改动 | Title of the review page, opened from one turn | Conversation changes, Turn diff |
| NotebookLM | NotebookLM | Google’s name for the app, in one place. Since July 2026 Google says Gemini Notebook | Google NotebookLM |
| Connect Google | 连接 Google 账号 | The one button before the first sync | Sign in with Google, Authorize |
| Connect your Google account | 连接你的 Google 账号 | The title over it | Link account |
| Once. After that a conversation becomes notes in your notebook. | 只需一次。之后就能把对话变成笔记本里的笔记。 | The line under it | Get started |
| Only your notebooks | 只涉及你的笔记本 | What Google is asked for | Permissions, Scopes |
| PocketIon can see them and add to them. Nothing else in your account. | PocketIon 可以查看并添加内容，碰不到账号里的其他东西。 | The line under it | Read and write access |
| The sign-in stays on this phone | 登录信息只保存在这部手机上 | Where the token is | Encrypted token |
| It goes to Google and nowhere else. | 只会发给 Google，不经过其他服务器。 | The line under it | Zero servers |
| A personal account | 需要个人账号 | Said before the sign-in, so nobody fails there | Consumer account |
| Google doesn’t let work and school accounts in yet. | Google 暂不支持工作和学校账号。 | The line under it | Workspace not supported |
| NotebookLM is now called Gemini Notebook. | NotebookLM 现已更名为 Gemini Notebook。 | Under the button, because the next page is Google’s and says the new name | formerly |
| Share as PDF instead | 改为分享 PDF | The way without an account | Export PDF |
| Format | 格式 | The title over the four | Output type |
| Study notes | 学习笔记 | The first format, picked the first time | Notes, Study guide |
| Glossary, deep dive, Q&A | 术语表、深入讲解、问答 | Under Format while it is picked, and in the menu | For flashcards and quizzes |
| Summary | 精炼总结 | The second | TL;DR |
| The gist, on one page | 一页纸的要点 | The same for it | Short version |
| Document | 技术文档 | The third | Doc, Reference |
| A reference for later | 留作以后参考 | The same for it | Timeless |
| Blog post | 博客文章 | The fourth | Article |
| For readers who weren’t there | 写给没参与的人看 | The same for it | Narrative |
| AI distill | AI 提炼 | Over the four formats the agent writes | AI mode, Smart |
| Your agent writes it in about a minute. Uses quota. | 由 Agent 撰写，约一分钟，会消耗额度。 | Under the card, while one of the four is picked | Best quality |
| Quick clean | 直接清洗 | The last format: the phone takes out the noise, no agent | Raw, Fast mode |
| At once, nothing rewritten | 立即完成，不改写 | The same as under the others | 0 tokens |
| Include | 包含内容 | The title over what goes in | Content, Scope |
| This conversation | 当前对话 | The first row. Off when an artifact was opened | Chat, Session · 当前会话 |
| Tool output left out | 不含工具输出 | Under This conversation, after its turns | Noise filtered |
| Web links | 网页链接 | The addresses in it, each a source | Primary URLs, References |
| Distill & sync | 整理并同步 | Goes all the way, without a stop | Start, Submit |
| Distill & preview | 整理并预览 | The same button while Preview every time is on: it stops there | Next, Continue |
| Preview every time | 每次都先预览 | On until you turn it off | Skip preview, Don’t show again |
| Tap the text to edit | 点文字即可修改 | Under Preview | Review draft, Edit mode |
| Turn into | 转换为 | Read aloud: the first button over the keyboard. It shows what the block is | Style, Format |
| Heading | 标题 | A kind of block | Title, H1 |
| Bulleted list | 项目列表 | The same | Unordered list |
| Numbered list | 编号列表 | The same | Ordered list |
| Checklist | 清单 | The same | To-do list, Tasks |
| Bold | 加粗 | Read aloud, over the keyboard | Strong |
| Redo | 重做 | The same | Repeat |
| Hide keyboard | 收起键盘 | The same, at the end of the row | Done, Close |
| Edited, not synced | 已修改，未同步 | Under the name of a note that was changed after its sync | Unsaved changes |
| NotebookLM can’t replace a source. This goes there as a new one; remove the old one there. | NotebookLM 不支持替换来源。这份会作为新来源添加，旧的请在那边移除。 | Over the button, after such a change | Overwrite |
| Sync as a new source | 作为新来源同步 | The button then | Update, Push changes |
| Last note | 上次的笔记 | In the sheet, once something was synced. Opens the text of it | History |
| Title in NotebookLM | 在 NotebookLM 中的标题 | Read aloud before the title of the note. Stands there while it is empty | Source name |
| Goes with it | 一起同步 | The files and pages beside the note | Attachments |
| Search notebooks | 搜索笔记本 | The field over the list | Find |
| New notebook | 新建笔记本 | Pinned under the list | Create notebook, Add |
| Used here | 用过的 | The notebooks this phone has synced to, newest first | Recent, Frequent |
| All notebooks | 全部笔记本 | The rest | Other |
| Choose | 选择 | In place of the name while none is picked | Select notebook |
| Merged into note | 合并入笔记 | Under a Markdown file or a picture in the list of artifacts | Goes into the note |
| Separate source | 单独作为来源 | The other choice for those two | Standalone |
| Markdown, images | Markdown、图片 | The first line of that list, with the menu for the two | Text and media |
| Audio · Auto-transcribed (speech only) | 音频 · 自动转写（需含人声） | Under a sound. NotebookLM keeps the words, not the sound | Audio file |
| Web link · Added as source | 网页链接 · 作为独立来源 | Under a saved address, YouTube too | Bookmark |
| HTML · Converts to PDF | HTML · 自动转 PDF | Under an HTML page. The phone opens it and makes the PDF | Converted, Exported |
| SVG · Converts to PNG | SVG · 自动转 PNG | The same for a drawing | Rasterized |
| Notebook · Converts to Markdown | Notebook · 自动转 Markdown | The same for .ipynb | Jupyter |
| Code · Sent as Markdown | 代码 · 转为 Markdown 同步 | The same for code, JSON, YAML and a diff | Plain text |
| Can’t sync yet | 暂不支持同步 | The title over what can’t be picked, at the end | Unsupported |
| Local video isn’t supported by the API | API 暂不支持本地视频 | Why: a video file | Unsupported MIME type |
| Format isn’t supported. Export as PDF first | 暂不支持此格式，建议先转 PDF | Why: Excel, Pages, Numbers, old Word and PowerPoint | The same |
| Drive & local links can’t be imported via API | API 暂不支持 Drive 或本地链接 | Why: a Google Drive address or one of this network | Invalid URL |
| Over NotebookLM’s 200 MB limit | 超过 200 MB 上限 | Why: too big | File too large |
| NotebookLM doesn’t take this kind of file | NotebookLM 不支持这种文件 | Why: anything else, an archive or a program | Unsupported MIME type |
| About a minute. | 约一分钟。 | Under the ring, while the agent writes | Please wait, Processing |
| You can close this, it goes on. | 可以先关掉，会继续进行。 | After it, and under the sources on their way | Running in background |
| Your agent is writing | Agent 正在撰写 | Under the note, before it is sent | Generating |
| Sending | 正在发送 | A source on its way | Uploading |
| NotebookLM is reading | NotebookLM 正在读取 | It has arrived and isn’t ready | Processing, Indexing |
| Ready | 已就绪 | You can ask about it there | Active, Synced |
| Couldn’t open this page | 无法打开这个网页 | NotebookLM got the address and could not read it. Under it, with Retry | Source failed |
| NotebookLM couldn’t read this | NotebookLM 无法读取 | The same for a file, as a recording without speech | Processing failed |
| This account can’t be used yet | 这个账号暂时不能用 | A work or school account | 403, Workspace not supported |
| NotebookLM lets other apps in only with a personal Google account for now. | NotebookLM 目前只允许个人 Google 账号连接其他应用。 | The line under it | API preview |
| Use another account | 换一个账号 | Google’s page again, with the list of accounts | Switch account |
| Google signed you out | Google 登录已过期 | The token is gone | Session expired, 401 |
| Your note is kept. Connect again and it goes on. | 笔记已保留，重新连接后继续。 | The line under it | Draft saved |
| Your note is kept. | 笔记已保留。 | After the reason, when nothing went there | Draft saved |
| Partly synced | 部分已同步 | Something is there, something failed | Completed with errors |
| Connect again | 重新连接 | The button for it | Reconnect, Reauthorize |
| Open NotebookLM once with this account | 先用这个账号打开一次 NotebookLM | The account has never been there | Account not found |
| It sets itself up. Then come back, it goes on by itself. | 它会完成初始化，回来后会自动继续。 | The line under it | Initialize |
| This notebook is full | 这个笔记本已满 | No more sources fit | Quota exceeded, 429 |
| Take another one, or remove sources in NotebookLM. | 换一个，或在 NotebookLM 里删掉一些来源。 | The line under it | Limit reached |
| Another notebook | 换一个笔记本 | The button for it | Pick another |
| Use quick clean | 改用直接清洗 | The way without the computer | Switch |
| Only what’s new | 只同步新内容 | A conversation that was synced before. Picked then | Incremental |
| All of it | 全部内容 | The other choice. NotebookLM keeps the older note, too | Full |
| Not connected | 未连接 | In Settings, before the first time | Disconnected |
| Default notebook | 默认笔记本 | In Settings | Preferred |
| Disconnect | 断开连接 | In Settings, in coral | Unlink, Log out |
| Forgets the sign-in on this phone. To take it back everywhere, remove PocketIon in your Google Account. | 删除这部手机上的登录信息。如需彻底撤销，请在 Google 账号中移除 PocketIon。 | Under it | Revoke token |
| The first one is made in your Google account. | 第一个会创建在你的 Google 账号里。 | Under No notebooks yet | Get started |
| Tasks | 任务 | The agent’s list, as a card | task.md, Todo |
| Table | 表格 | A table in an answer, before it is opened | Data |
| Diagram | 图表 | A drawing in an answer, before it is opened | Chart, Mermaid |
| Formula | 公式 | A formula on its own line, before it is opened | Equation, Math |
| Slides | 幻灯片 | Pictures to swipe through, before they are opened | Carousel |
| Widget | 组件 | Something to use in an answer, before it is opened | Embed |
| Interactive | 可交互 | The line under a widget | HTML |
| Plugin | 插件 | A plugin that offers itself and has no name | Extension |
| Sign in | 登录 | The agent needs an account for something | Credentials, Authenticate |
| On your computer | 在电脑上看 | Only the computer can show it | Not supported |
| New kind of item | 新类型的内容 | The iPhone sent something this Watch doesn’t know | Unknown, Unsupported |
| Update PocketIon | 更新 PocketIon | The line under it | Please upgrade the app |
| Retrying | 正在重试 | Only read aloud, for Retry while it works | Loading Retry |
| New conversations show up here. | 新对话会显示在这里。 | The line under No conversations yet, in Search | The title alone |
| Pick another folder above. | 可以在上方换一个文件夹。 | The line under This folder is empty | The title alone |
| Allow in this conversation | 本对话内允许 | Lets the agent do the same again, only in this conversation. Beside Always allow it gets the width it needs, and wraps before it is cut | Allow for this chat, Always allow in this conversation |
| Couldn’t send | 无法发送 | Under a message that didn’t go out, and on its conversation in a list. With Retry | Send failed · 发送失败 |
| Sending again | 正在重新发送 | The same message after Retry | Retrying send · 正在重试发送 |
| Switch computer | 切换电脑 | Shows your computers, to work on another one | Switch host · 切换主机 |
| Pair a computer | 配对电脑 | Adds a computer to this phone | Pair host, Connect to Remote Host |
| Connect to a computer | 连接电脑 | The title while no computer is connected | Connect to Remote Host, Connect host |
| Connect | 连接 | Connects to the computer that the page or the question names | Pair, OK |
| A link you opened asks for this. Your messages and files will go to that address. | 你打开的链接要求连接。连接后，你的消息和文件会发到这个地址。 | Under that question, when the link says no name | Untrusted link |
| Connect to Antigravity on your computer to go on with your conversations. | 连接电脑上的 Antigravity，继续你的对话。 | The line under it on the first page | Desktop, session |
| Working… | 正在处理… | Under the last message while the agent is at it and nothing better is known | Processing, Running… · 处理中, 执行中 |
| Thinking… | 正在思考… | The same while it thinks | 思考中 |
| Review | 查看 | Opens what waits for you, when it can’t be answered right there | Check, View · 审批 |
| More options | 更多操作 | Only read aloud, for ⋯ and ⋮ | Actions, More · 更多选项 |
| Search conversations | 搜索对话 | The magnifier on Home and in the sidebar | Search chats · 搜索会话 |
| Rename conversation | 重命名对话 | In its menu, and the title of the question for the name | Rename session · 重命名会话 |
| Conversation name | 对话名称 | The field in that question | Title, Session name · 会话名称 |
| Done | 已完成 | The state of what is over: a step, a run, a conversation on a widget. The button Done is 完成 | Completed, Finished · 任务已完成 |
| Offline · Connect to sync | 离线 · 连接后同步 | Under a computer in Settings that can’t be reached | Paired · Connect to sync |
| Open tasks | 打开任务 | Only read aloud, for what a tap on the running tasks does | Opens Tasks |
| Open plan | 打开计划 | Only read aloud, for what a tap on a plan does | Opens plan review · 打开计划详情 |
| The agent needs your input | Agent 需要你的回复 | The question, when the computer sent none | Agent needs your input to continue · 需要你的确认才能继续 |
| Type your answer in the field below. | 请在下方输入框中直接回复。 | Under a question without answers to pick from | In the composer below |
| Sign in to Google to connect | 登录 Google 后才能连接 | Pairing stopped because nobody has signed in on this phone yet | Sign-in expired |
| It didn’t answer. Check that Remote Control is on, then retry. | 它没有回应。请确认已开启 Remote Control，然后重试。 | After Couldn’t connect to …, when a computer that isn’t paired yet refused or didn’t answer in time | Connection interrupted · 正在自动重试 |
| It is offline, or Remote Control is off | 它已离线，或未开启 Remote Control | After Couldn’t connect to …, when Google doesn’t know the computer | Not registered |
| It refused this phone. Scan a new QR code. | 它拒绝了这部手机。请扫描新的配对二维码。 | After Couldn’t connect to …, when the code has expired | 401, Invalid token |
| The relay isn’t available right now | 中继服务暂时不可用 | After Couldn’t connect to …, when Google’s side is down | 502, 503 |
| The request has changed. Look at it again, then decide. | 请求已变化，请查看后再决定。 | After Couldn’t answer the request | Approval changed on Desktop |
| It no longer waits for an answer | 它已不再等待回应 | After Couldn’t answer the request | No longer waiting |
| Reconnect, then answer it | 请重新连接后再回应 | After Couldn’t answer the request, while the computer isn’t connected | Review it on Desktop |
| Checking whether it arrived before it is sent again | 正在确认是否已送达，然后再重新发送 | After Couldn’t send, while nobody knows whether the first one came through | Waiting to verify delivery on server |
| Source · optional | 来源 · 可选 | The title over what a Cloud project starts from | 资源 |
| No GitHub repositories connected | 还没有连接 GitHub 仓库 | Under it, when GitHub gave none | No GitHub repos · 暂未连接 |
| Mount a Drive folder in Cloud | 把 Drive 文件夹挂载到云端 | The line under Google Drive there | Mount a Drive folder |
| What happened (optional) | 详细说明（可选） | The big field of Feedback | Description |
| Pin a conversation when you message it | 发送消息后自动置顶该对话 | Under Auto pin, in Display options | Pin when you send a message |
| Archived only | 仅显示已归档 | A switch in Display options. The others go away while it is on | Show archived · 仅看已归档 |
| No archived conversations | 没有已归档的对话 | The list while that switch is on, and nothing is archived | 暂无已归档对话 |
| No matching conversations | 没有符合条件的对话 | The list when the filters let nothing through | 暂无符合条件的对话 |
| No visible messages in this conversation | 这个对话里没有可显示的消息 | A conversation that came, but has nothing to show | 暂无可显示的消息 |
| No output captured | 没有捕获到输出 | The page of a command that is over and wrote nothing | 暂无捕获输出 |
| No recent connection events | 最近没有连接事件 | Connection diagnostics, when nothing went wrong | 暂无近期连接事件 |
| Exit demo | 退出演示 | Leaves the sample project | Exit demo & pair |
| Browser subagent | 浏览器子 Agent | A step of one, when it says nothing itself | Browser subagent activity |
| Runs a container | 运行容器 | Why a command is worth a look | Runs container command |
| Runs a command in a container on your computer | 在电脑上的容器中运行命令 | The line under it | Docker on the host |
| Runs outside the sandbox with full network and disk access | 将在沙箱外运行，并拥有完整的网络与磁盘访问权限 | On a request that asks to leave the sandbox | Unsandboxed |
| view and switch only | 仅支持查看与开关 | After the name of a project, over its rules and skills | Read-only · 仅查看 |
| Speech recognition is temporarily unavailable on this phone. | 这部手机的语音识别服务暂不可用。 | Speaking didn’t start | Recognizer unavailable |
| The microphone is temporarily unavailable. Retry in a moment. | 麦克风暂不可用，请稍后重试。 | The same, when there is no sound | Microphone audio input |
| Update app | 更新应用 | In Settings, when this app is behind the computer | 更新 App |
| Quote | 引用 | Quotes a reply above the composer | Quote in reply · 引用回复 |
| Select text | 选择文本 | Opens a message full screen to scroll and pick part of it | Select · Free select · 自由选择 |
| Pair a computer to sync and change default permissions. | 配对电脑后即可同步并修改默认权限。 | In Settings › Permissions, before any computer is paired | Paired Mac/PC is offline |
| Pair a computer to check Antigravity version compatibility. | 配对电脑后即可检查 Antigravity 版本兼容性。 | In Settings › Versions, before any computer is paired | No computer connected |
| Scan QR code | 扫描二维码 | Opens the QR scanner to pair a computer | Scan QR Code, Pair via QR |
| Couldn’t {what} | 无法{what} | Something failed. what: open the conversation · 打开对话 | Failed to, Unable to, Could not |
| {what} is offline | {what} 已离线 | The computer can’t be reached. what: its name | Host offline |
| No matches for “{what}” | 没有找到“{what}” | A search without results | No results |
| {what} didn’t answer. | {what} 没有回应。 | The second line when it is there but nothing came back. In an empty chat show the failed read with Retry. what: its name | Host didn’t answer, Request timed out |
| {what} answered with an error. | {what} 返回了错误。 | The second line when something came back that the app can’t use. what: its name | HTTP 500, what the computer wrote |
| {what} refused access | {what} 拒绝了访问 | The title when the computer said no to this phone. what: its name | Host rejected access, 401, 403 |
| Sign in again on {what}, then retry. | 请在 {what} 上重新登录，然后重试。 | The computer rejected this phone. what: its name | Unauthorized, HTTP 401 |
| Loading {what} | 正在加载{what} | Only read aloud, for grey bars and for a ring that stands alone. what: artifacts · 产物 | Loading… |
| You can start on {what}. | 可以先从 {what} 开始。 | After why the branches didn’t load. what: the default branch | Use {what} for now |
| Last seen {what} | {what}在线 | After Offline, when we know it. what: a time in a line with other words, 2h ago · 2 小时前 | Last online, Last active |
| {what} copied | 已复制{what} | The toast after a tap that copies. what: Path · 路径 | Copied to clipboard |
| Connecting to {what} | 正在连接 {what} | Under grey bars or a ring, after 2 s. In chat only while connecting. what: the computer’s name | Loading, Please wait |
| Connect to {what}? | 连接 {what}？ | The question before a pairing link that was opened outside the app connects. what: the real address in the link, never the name it gives itself | Pair with this host? |
| A link you opened asks for this and calls the computer “{what}”. Your messages and files will go to that address. | 你打开的链接要求连接，并把这台电脑叫作“{what}”。连接后，你的消息和文件会发到这个地址。 | The same with the name from the link, which anybody can write. what: that name | Connect to {what}? |
| No {what} yet | 还没有{what} | The title where a list will be. what: automations · 自动化 | Nothing here · 暂无 |
| Couldn’t find {what} | 没有找到 {what} | The computer doesn’t know a skill any more, under the message that asked for it. what: its name | Unknown skill, Skill not found |
| Remove {what} | 移除 {what} | The ✕ of a chip, only read aloud. what: /automation | Remove workflow, Tap to remove |
| {what}, command | {what}，命令 | A chip, only read aloud. what: /automation | Workflow |
| {what}, skill | {what}，技能 | A chip, only read aloud. what: its name | Workflow |
| {what}, plugin | {what}，插件 | A chip, only read aloud. what: its name | Extension |
| {what}, file | {what}，文件 | A chip, only read aloud. what: its name | Document |
| {what}, folder | {what}，文件夹 | A chip, only read aloud. what: its name | Directory |
| Project, {what} | 项目，{what} | Only read aloud, for the project above the composer. what: its name, or No project · 无项目 | The name alone |
| Computer, {what} | 电脑，{what} | Only read aloud, for the computer above the composer. what: its name | The name alone |
| Thought for {what} | 思考了 {what} | What the agent thought, folded. what: how long, 12s · 12 秒 | Thinking took · 思考过程 |
| Reconnecting to {what} | 正在重连 {what} | Over the box, while the computer of this conversation can’t be reached and the app tries again. what: its name | Reconnecting to host |
| Sends when {what} is back | {what} 恢复连接后发送 | Over a message that waits for its computer. what: its name | Sends when host is back · 主机恢复连接后发送 |
| Couldn’t connect to {what} | 无法连接 {what} | Pairing didn’t work, with why after it. what: its name | Connection interrupted, Handshake failed |
| This request can only be answered on {what} | 这条请求只能在 {what} 上回应 | A request this app doesn’t know yet. what: the computer’s name | Newer Antigravity Desktop schema |
| Antigravity ran into a problem on {what} | {what} 上的 Antigravity 出现了问题 | A step that failed without saying why. what: the computer’s name, or Cloud · 云端 | Internal error |
| No repositories on {what} | {what} 上还没有仓库 | The list of projects to pick from. what: the computer’s name | 暂无仓库 |
| No board posts mentioning {what} yet | 还没有提到 {what} 的讨论 | The posts of one subagent. what: @ and its name | 暂无涉及 … 的讨论记录 |
| Worked {what} | 工作了 {what} | What a turn took, on the Watch. what: 2m | Finished in, Duration |
| Running {what}… | 正在运行{what}… | The step it is at. what: load test · 压测 | Executing |
| To {what} | 发给 {what} | Who hears it, while you speak. what: the conversation’s title | Recipient, Target |
| On {what} | 在 {what} 上 | Where a new task runs, while you speak. what: the computer’s name | Host |
| last synced {what} | 上次同步 {what} | At the end of a conversation, behind Reconnecting to or is offline. what: 1h ago | showing state as of last sync, Last update |
| Worked for {what} so far | 已工作 {what} | The work line of a turn that hadn’t ended when the phone last heard of it. what: 36m | Worked for |
| {what}. Approve when connected again. | {what}，连上后再批准。 | A tap on the grey Approve. what: the reason, MacBook Pro is offline, 2 computers are offline, No internet connection, Sign in needed | Can’t approve, Try again later |
| Last synced {what}. | 上次同步：{what}。 | When the Watch last got something. what: 12m ago | Updated |
| {what} offline | {what} 离线 | The same as is offline, in the second line of a row. what: its name | Host offline |
| Online {what} | {what}在线 | A computer while the Watch can’t ask. what: 12m ago | Last seen |
| You allowed {what} | 你允许了 {what} | What you did, in the conversation. what: the command | Approved |
| You denied {what} | 你拒绝了 {what} | What you did, in the conversation. what: the command | Rejected |
| Run on {what}? | 在 {what} 上运行？ | The question over a command on the Watch. what: the computer’s name | Approve command, Allow execution |
| Allow downloading {what}? | 允许下载 {what}？ | The question over a download. what: the file’s name | Approve download |
| Allow browser action on {what}? | 允许在 {what} 执行浏览器操作？ | The question over what the agent does in the browser. what: the site | Approve browser action |
|  of {what} | /{what} | Between two numbers, 1 of 3. what: the second | Step 1 / 3 |
| {what} done | 已完成 {what} | How far the plan is. what: 1 of 3 | Step 1 of 3, Progress |
| Stopped after {what} | 工作 {what} 后停止 | A turn that was ended. what: 12s | Cancelled, Aborted |
| Failed after {what} | 工作 {what} 后失败 | A turn that ended with an error. what: 12s | Error |
| Pull request {what} | 拉取请求 {what} | The name of a pull request while its own isn’t known. what: #42 | PR, Merge request |
| Sync to {what} | 同步到 {what} | The menu, the sheet, its button. what: NotebookLM | Export to, Send to |
| Synced to {what} | 已同步到 {what} | It is there and ready. what: the notebook | Success, Completed |
| Adding to {what} | 正在添加到 {what} | While the sources go there. what: the notebook | Uploading, Pushing |
| Open {what} | 打开 {what} | what: NotebookLM | Launch, Go to |
| Open in {what} | 在 {what} 中打开 | what: NotebookLM | Launch, View |
| Distilling {what} | 正在提炼{what} | While the agent writes. what: study notes · 学习笔记 | Generating, Processing |
| Created {what} | 创建于 {what} | Under a notebook this phone hasn’t used. Google tells no more. what: Dec 3 | Updated |
| Synced {what} | {what}同步过 | Under a notebook it has. what: 2h ago | Last sync |
| {what} is offline. AI distill needs it. | {what} 已离线，AI 提炼需要它。 | Under the two ways. what: the computer | Host offline |
| Google is busy. Trying again in {what} | Google 正忙，{what}后重试 | Too many at once. It waits by itself. what: 15s | Rate limit, Too many requests |
| {what} document | {what} 文档 | The kind of a file, under its name. what: Word | .docx |
| {what} plugin | {what} 插件 | A plugin the agent offers, as a card. what: its name | Extension |
| Add them in Antigravity on {what}. | 请在 {what} 的 Antigravity 中添加。 | The line under No plugins yet, No skills yet, No rules yet, No custom agents yet. what: the computer’s name | The title alone |

## Time and numbers

| Where | English | 中文 |
|---|---|---|
| Alone, at the right of a row | now · 5m · 3h · Yesterday · 4d · Dec 19 | 刚刚 · 5 分钟前 · 3 小时前 · 昨天 · 4 天前 · 12月19日 |
| In a line with other words | just now · 5m ago · 3h ago · yesterday · 4d ago · Dec 19 | the same |
| Read aloud | just now · 5 minutes ago · 3 hours ago · yesterday · 4 days ago · December 19 | the same |
| While it runs | 0:42 · 6:12 · 1:04:09 | the same |
| How long it took | 42s · 6m · 1h 4m | 42 秒 · 6 分钟 · 1 小时 4 分钟 |
| Both of these, read aloud | 42 seconds · 6 minutes · 1 hour 4 minutes | the same |
| Counts | 4/7 · 99+ · +128 −14 | the same |

Hours while it is the same day or less than 12 hours ago. Yesterday is the day before today, not 24 hours. From the 7th day on it is a date, with the year if it isn’t this one. Made when it is shown, from the time itself, so it never gets old.

A page that shows times makes them again every minute while it is on the screen, not in the background. A time that is missing, or more than a minute ahead of the phone’s clock, isn’t shown and takes no space.
