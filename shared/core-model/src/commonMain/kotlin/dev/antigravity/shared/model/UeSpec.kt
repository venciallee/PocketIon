// Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script.

package dev.antigravity.shared.model

/** Sizes, colours, waits and motion. One use, one value. Pick by use, not by number. Sizes are Android's, in dp. */
public object UeSpec {
    public object Distance {
        /** Screen edge to anything */
        public const val EDGE: Int = 16
        /** Edge of a box to what is in it, both sides */
        public const val INSET: Int = 16
        /** Icon to its text */
        public const val ICON_GAP: Int = 16
        /** Section title to its box, box to its note */
        public const val UNDER_TITLE: Int = 8
        /** Between sections */
        public const val SECTION: Int = 20
        /** Between things side by side */
        public const val INLINE: Int = 8
        /** Title to its second line */
        public const val LINES: Int = 0
    }

    public object Row {
        /** Room for a row’s icon */
        public const val SLOT: Int = 40
        /** Row, one line */
        public const val ONE: Int = 56
        /** Row, two lines */
        public const val TWO: Int = 72
        /** A permission and what it allows */
        public const val PERMISSION: Int = 72
        /** Height of the tinted badge in that room */
        public const val BADGE: Int = 40
        /** A conversation in the sidebar */
        public const val CONVERSATION: Int = 48
        /** The dot in front of a row’s second line */
        public const val DOT: Int = 7
    }

    public object NameStart {
        /** A name in the sidebar, under a section title */
        public const val SECTION: Int = 28
        /** A project in the sidebar, and a name under it */
        public const val PROJECT: Int = 64
    }

    public object Corner {
        /** A box */
        public const val BOX: Int = 20
        /** Between the rows of a box */
        public const val BETWEEN: Int = 4
        /** Picture, code block, anywhere but in a reply */
        public const val CONTENT: Int = 12
        /** What stands in a reply: code, a file, a picture, what a turn made, the changed files */
        public const val REPLY: Int = 12
        /** Code in a sentence */
        public const val IN_TEXT: Int = 4
        /** A sheet */
        public const val SHEET: Int = 28
    }

    public object Button {
        /** Full width, one per page */
        public const val FULL: Int = 56
        /** In a bar, a sheet’s header, on a page */
        public const val BAR: Int = 48
        /** In a row or a card */
        public const val ROW: Int = 40
        /** Next to a list’s title, chips */
        public const val CHIP: Int = 32
    }

    public object Bar {
        /** The bar with its buttons is at least as high as */
        public const val HEIGHT: Int = 64
        /** From a button to the title */
        public const val GAP: Int = 4
        /** From its buttons to the first thing on the page */
        public const val UNDER: Int = 16
        /** Its title gets smaller, down to this many % of its size, before it is cut */
        public const val TITLE_LEAST: Int = 80
        /** From a text size of this many % on, its title goes under it. On iPhone these are the accessibility sizes */
        public const val TITLE_UNDER: Int = 150
        /** Under the bar its title has at most this many lines */
        public const val TITLE_LINES: Int = 3
        /** Under the bar a conversation’s name has at most this many lines */
        public const val NAME_LINES: Int = 2
        /** Under the bar the second line has at most this many lines. On iPhone its size is limited instead */
        public const val SUBTITLE_LINES: Int = 2
    }

    public object Icon {
        /** In a line of text */
        public const val INLINE: Int = 16
        /** In a tinted badge */
        public const val BADGE: Int = 20
        /** In a row */
        public const val ROW: Int = 20
        /** In a bar, in the composer */
        public const val BAR: Int = 24
        /** The badge on a page with nothing to show, how high */
        public const val STATE: Int = 28
    }

    public object Ring {
        /** In a line of text */
        public const val INLINE: Int = 14
        /** In a button, in a row, at the end of a list */
        public const val ROW: Int = 16
        /** Alone on a page or in a box */
        public const val ALONE: Int = 22
    }

    public object Tile {
        /** The mark on its tile: Home, one list or none */
        public const val HOME: Int = 52
        /** The top of the sidebar */
        public const val SIDEBAR: Int = 30
        /** Welcome */
        public const val WELCOME: Int = 88
        /** About */
        public const val ABOUT: Int = 72
    }

    public object Composer {
        /** One line */
        public const val HEIGHT: Int = 56
        /** Its corner, with one line and with more */
        public const val CORNER: Int = 28
        /** Room for + and for send, stop and speak */
        public const val BUTTON: Int = 48
        /** The circle of send and stop in that room */
        public const val CIRCLE: Int = 40
        /** From that button to the sides and the bottom */
        public const val INSET: Int = 4
    }

    public object Alert {
        /** An alert. iPhone: the system’s */
        public const val WIDTH: Int = 312
        /** Its corner */
        public const val CORNER: Int = 28
        /** Its edge to what is in it */
        public const val INSET: Int = 24
    }

    public object Changes {
        /** The changed files of a turn, opened: at most this high. Four rows and a half */
        public const val LIST: Int = 292
        /** The end of that list that is cut fades over */
        public const val FADE: Int = 32
    }

    public object Cards {
        /** Between the cards at the end of a turn. The first is 16 under the answer, the last 8 above the actions */
        public const val BETWEEN: Int = 8
        /** The words beside a card’s button are at least this wide, more with larger text. Without that room the button goes under them */
        public const val WORDS: Int = 144
    }

    public object Suggestion {
        /** A row of the suggestions above the composer */
        public const val ROW: Int = 56
    }

    public object Attached {
        /** What is handed over, above the text: how high, and a picture or a video how wide */
        public const val TILE: Int = 56
        /** Pasted text, a quote, sound, a file from this phone: as wide as two pictures and the gap */
        public const val CARD: Int = 120
        /** The same from the text size largeText on. Then it is as high as its lines, and the pictures with it */
        public const val CARD_LARGE: Int = 200
        /** The circle of its ✕, 4 inside the corner */
        public const val REMOVE: Int = 20
        /** Room to touch it: up and into the gap, never over the next one */
        public const val REMOVE_TOUCH: Int = 40
        /** From the row to the text */
        public const val UNDER: Int = 8
    }

    public object Chip {
        /** Before the glyph of a file above the text. It is as high as Button.chip */
        public const val BEFORE: Int = 10
        /** Between glyph, name and ✕, and after the ✕ */
        public const val BETWEEN: Int = 6
        /** Its glyph, the only thing with a colour */
        public const val GLYPH: Int = 16
        /** Its ✕. The touch is 44, 48 on Android */
        public const val REMOVE: Int = 13
        /** The room the ✕ stands in the middle of */
        public const val REMOVE_ROOM: Int = 20
        /** The glyph of a name in the line of the text, in the composer and in a sent message. It grows with it */
        public const val IN_MESSAGE: Int = 15
        /** From that glyph to the name */
        public const val IN_MESSAGE_GAP: Int = 3
        /** The grey behind a name in the composer, how high. The line stays as high as the others */
        public const val IN_BOX: Int = 20
        /** From its edge to what is in it */
        public const val IN_BOX_SIDE: Int = 6
        /** Its corner */
        public const val IN_BOX_CORNER: Int = 6
    }

    public object Top {
        /** Room on top of a conversation, the same in every state */
        public const val PLACE: Int = 44
        /** Room at its end, for its computer, the same in every state. It ends 4 above the composer */
        public const val END: Int = 44
        /** What it says there about earlier messages */
        public const val CAPSULE: Int = 34
        /** The ring there, alone or before the words */
        public const val RING: Int = 14
        /** The ring of a list that is pulled, with what is around it */
        public const val REFRESH: Int = 40
        /** The page rests this much lower while it refreshes */
        public const val ROOM: Int = 0
    }

    public object SignIn {
        /** The mark on the cover, its ring across */
        public const val MARK: Int = 56
        /** The mark and its words sit this much above the middle */
        public const val HIGHER: Int = 65
        /** From the mark to the words, from the words to a button */
        public const val UNDER_MARK: Int = 20
        /** Between the two lines */
        public const val WORDS: Int = 4
        /** Words to the sides of the screen */
        public const val SIDES: Int = 32
        /** The note and the code, from the bottom edge */
        public const val BOTTOM: Int = 50
        /** Continue and Retry: the text and this on each side */
        public const val BUTTON_SIDES: Int = 28
        /** The box the triangle is drawn in, when Google can’t be reached */
        public const val WARNING: Int = 40
        /** The app’s usual ring, under a mark that stands still */
        public const val RING: Int = 26
        /** The lock before the address. It grows with the text */
        public const val LOCK: Int = 11
        /** How far the page has loaded, under the bar */
        public const val LINE: Int = 2
    }

    public object NewPage {
        /** The tile in the middle of a page nobody has written in yet. It doesn’t grow with the text */
        public const val TILE: Int = 56
        /** Its corner */
        public const val CORNER: Int = 16
        /** What stands on it */
        public const val GLYPH: Int = 28
        /** From the tile to the title */
        public const val UNDER_TILE: Int = 16
        /** From the title to the line under it */
        public const val UNDER_TITLE: Int = 8
        /** The words are at most this wide */
        public const val TEXT: Int = 310
        /** From the line to Retry */
        public const val ABOVE_BUTTON: Int = 16
        /** Between the two pills, and from them to the composer */
        public const val PILLS: Int = 8
    }

    public object Computer {
        /** Its capsule in the bar of Home */
        public const val HEIGHT: Int = 44
        /** Room for the dot or the ring */
        public const val MARK: Int = 14
        /** The dot */
        public const val DOT: Int = 8
    }

    public object Scanner {
        /** What the camera sees, how high */
        public const val PICTURE: Int = 300
        /** The same with text at 200 % */
        public const val PICTURE_LEAST: Int = 200
        /** The finder in it */
        public const val FINDER: Int = 200
        /** The finder’s line */
        public const val FINDER_LINE: Int = 4
        /** A row that says where the code is */
        public const val STEP: Int = 48
    }

    public object Table {
        /** Above and below a cell */
        public const val ROW: Int = 12
        /** Between columns */
        public const val COLUMN: Int = 16
        /** Above a name that stands for several rows */
        public const val NAME_ABOVE: Int = 14
        /** From that name to its first row */
        public const val NAME_BELOW: Int = 2
        /** Above and below a row with more than one line of its own: a list, or a text under its columns */
        public const val ITEM: Int = 14
        /** Above a long text with its head, in such a row */
        public const val TO_TEXT: Int = 6
    }

    public object Sheet {
        /** The search field in its header */
        public const val FIELD: Int = 56
        /** Header to what is under it */
        public const val UNDER_HEADER: Int = 16
        /** Above what stays at the bottom */
        public const val PINNED_TOP: Int = 8
        /** Under what stays at the bottom */
        public const val PINNED_BOTTOM: Int = 24
        /** The list fades out above it over */
        public const val PINNED_FADE: Int = 28
        /** A grey section title while a list comes, its length */
        public const val GREY_TITLE: Int = 92
        /** Tabs over its list: one track, on Android filter chips */
        public const val TABS: Int = 32
    }

    /** The only distances there are. */
    public val steps: List<Int> = listOf(2, 4, 6, 8, 12, 16, 20, 24, 32)

    /** From here on a list or a row looks different */
    public object Limit {
        /** Pinned conversations in the sidebar, then “9 more”. One more than this shows all */
        public const val PINNED: Int = 5
        /** Text size in per cent from which a name in the sidebar has two lines, its time or its number a line of its own, and the model a line of its own in the composer. With larger text than usual the model has it as soon as it would be cut. On iPhone the accessibility sizes */
        public const val LARGE_TEXT: Int = 150
        /** Grey rows while a list comes, each as high as the one it stands for */
        public const val SKELETON_ROWS: Int = 5
        /** Lines of a toast */
        public const val TOAST_LINES: Int = 2
        /** Lines of a toast in the accessibility text sizes, on Android from 150 % */
        public const val TOAST_LINES_LARGE_TEXT: Int = 3
        /** A long name on a chip is shortened in the middle and keeps at least this many characters */
        public const val CHIP_NAME: Int = 12
        /** Cards of what a turn made, above its changed files. Then “2 more”, which opens Artifacts */
        public const val CARDS: Int = 3
        /** Lines a cell may need in a table that doesn’t fit, at 62 % of the width. A column with a longer one is long text and has the whole width */
        public const val TABLE_CELL: Int = 2
        /** Lines of such a text before it is opened, then “Read more”. One more than this shows all */
        public const val TABLE_TEXT: Int = 3
        /** The same in the accessibility text sizes, on Android from 150 %: as many words as before */
        public const val TABLE_TEXT_LARGE_TEXT: Int = 6
        /** Old: lines of chips above the text. It goes when what is handed over is one row in the apps, size.attached */
        public const val CHIP_LINES: Int = 3
    }

    /** Grey bars, where a list will be. Heights in dp, widths and opacity as shares of 1 */
    public object Bars {
        /** The bar for a title, how high */
        public const val TITLE: Int = 12
        /** The bar for a second line, how high */
        public const val LINE: Int = 10
        /** Between the two */
        public const val GAP: Int = 8
        /** Ink at, in light */
        public const val LIGHT: Float = 0.08f
        /** Ink at, in dark */
        public const val DARK: Float = 0.1f
        /** Rows with one line: how wide, of the room for the text */
        public val oneWidths: List<Float> = listOf(0.24f, 0.46f, 0.58f, 0.4f, 0.66f)
        /** Rows with two lines: the title. Then from the first again */
        public val titleWidths: List<Float> = listOf(0.62f, 0.48f, 0.7f)
        /** and its second line */
        public val lineWidths: List<Float> = listOf(0.38f, 0.52f, 0.3f)
    }

    /** 0xAARRGGBB */
    public object Palette {
        /** The page */
        public const val CANVAS_LIGHT: Long = 0xFFF4F5F7
        public const val CANVAS_DARK: Long = 0xFF08090A
        /** A box */
        public const val CARD_LIGHT: Long = 0xFFFFFFFF
        public const val CARD_DARK: Long = 0xFF131416
        /** Your message */
        public const val BUBBLE_LIGHT: Long = 0xFFECEEF1
        public const val BUBBLE_DARK: Long = 0xFF18191B
        /** A field, a chip */
        public const val WELL_LIGHT: Long = 0xFFEEF0F3
        public const val WELL_DARK: Long = 0xFF1D1E20
        /** Code */
        public const val CODE_LIGHT: Long = 0xFFF6F7F9
        public const val CODE_DARK: Long = 0xFF0B0C0E
        /** Titles, reading */
        public const val INK_LIGHT: Long = 0xFF0C0D10
        public const val INK_DARK: Long = 0xFFF4F5F6
        /** Long text */
        public const val BODY_LIGHT: Long = 0xFF2A2C31
        public const val BODY_DARK: Long = 0xFFD4D6DA
        /** Second line, section title */
        public const val SECONDARY_LIGHT: Long = 0xFF55585F
        public const val SECONDARY_DARK: Long = 0xFF8B8D93
        /** Placeholder, arrow, disabled */
        public const val MUTED_LIGHT: Long = 0xFF686B72
        public const val MUTED_DARK: Long = 0xFF808288
        /** A button that can’t be used now, with a hairline round it. What is on it is muted */
        public const val OFF_LIGHT: Long = 0xFFEBECEE
        public const val OFF_DARK: Long = 0xFF141516
        /** Opens something, the cursor, progress */
        public const val BLUE_LIGHT: Long = 0xFF255CE6
        public const val BLUE_TEXT_LIGHT: Long = 0xFF255CE6
        public const val BLUE_DARK: Long = 0xFF8EB4FF
        public const val BLUE_TEXT_DARK: Long = 0xFF8EB4FF
        /** Needs you */
        public const val AMBER_LIGHT: Long = 0xFFC27A0E
        public const val AMBER_TEXT_LIGHT: Long = 0xFF8F5600
        public const val AMBER_DARK: Long = 0xFFF2B866
        public const val AMBER_TEXT_DARK: Long = 0xFFF2B866
        /** Unread, online, added */
        public const val EMERALD_LIGHT: Long = 0xFF198754
        public const val EMERALD_TEXT_LIGHT: Long = 0xFF157347
        public const val EMERALD_DARK: Long = 0xFF6FD8A6
        public const val EMERALD_TEXT_DARK: Long = 0xFF6FD8A6
        /** Failed, deletes */
        public const val CORAL_LIGHT: Long = 0xFFCF372E
        public const val CORAL_TEXT_LIGHT: Long = 0xFFC2352C
        public const val CORAL_DARK: Long = 0xFFF07167
        public const val CORAL_TEXT_DARK: Long = 0xFFF48A81
    }

    /** Milliseconds */
    public object Wait {
        /** It answers the finger. The press shows. Nothing else moves. */
        public const val PRESS: Long = 100L
        /** Quicker than this: show nothing. Then grey bars for a page, a ring for one thing. Content that is there stays. */
        public const val SHOW: Long = 300L
        /** Say what is going on. In words, with the name of the computer: Connecting to MacBook Pro. */
        public const val SAY: Long = 2000L
        /** Offer a way out. Cancel, or Retry. Leaving the page never stops the work. */
        public const val WAY_OUT: Long = 10000L
        /** A ring that shows stays this long. So it never flickers. */
        public const val HOLD: Long = 500L
        /** A sheet has come up. Only now is what it shows asked for again, so that nothing in it changes on the way. */
        public const val SETTLE: Long = 450L
        /** The last key, when the phone has what is searched. The list changes. */
        public const val TYPING_HERE: Long = 120L
        /** The last key, when the computer has to be asked. It is asked. */
        public const val TYPING: Long = 250L
        /** A tap on what can’t be used now has said why. It says so again only after this, or when the reason is another one. VoiceOver and TalkBack say it every time. */
        public const val HINT_AGAIN: Long = 30000L
    }

    /** Milliseconds a toast stays */
    public object Toast {
        public const val PLAIN: Long = 2000L
        public const val WITH_ACTION: Long = 3000L
        public const val NOTICE: Long = 6000L
    }

    /** The brand mark: a ring with a gap at the top right, >_ in it, and in the gap a dot for what needs a look */
    public object Mark {
        /** The square all of these are measured in */
        public const val GRID: Float = 24f
        /** The ring and the prompt */
        public const val LINE: Float = 2.2f
        /** The same on the Watch, where it is small and on black */
        public const val WATCH_LINE: Float = 2.3f
        /** The ring, around the middle of the square */
        public const val RADIUS: Float = 8.2f
        /** Where the ring starts, in degrees from the right, clockwise */
        public const val START: Float = -25f
        /** How far it goes; what is left is the gap for the dot */
        public const val SWEEP: Float = 305f
        /** The dot, across. No edge around it */
        public const val DOT: Float = 3.8f
        /** Its middle, from the left */
        public const val DOT_X: Float = 17.05f
        /** Its middle, from the top */
        public const val DOT_Y: Float = 5.54f
    }

    /** What moves, and how. Milliseconds, dp, shares of 1 and degrees. */
    public object Motion {
        /** For Compose: damping ratio and stiffness. Where Material has one for it, that one is named and wins. */
        public object Spring {
            /** A button goes in and out. Material: fastSpatial */
            public const val PRESS_DAMPING: Float = 1f
            public const val PRESS_STIFFNESS: Float = 987f
            /** Something opens in its place. Material: defaultSpatial */
            public const val OPEN_DAMPING: Float = 0.9f
            public const val OPEN_STIFFNESS: Float = 385.5f
            /** It closes again. Material: fastSpatial */
            public const val CLOSE_DAMPING: Float = 1f
            public const val CLOSE_STIFFNESS: Float = 685.4f
            /** The composer grows by a line. Material: fastSpatial */
            public const val COMPOSER_DAMPING: Float = 1f
            public const val COMPOSER_STIFFNESS: Float = 631.7f
            /** Home’s greeting and its lists move to their other place */
            public const val GREETING_DAMPING: Float = 1f
            public const val GREETING_STIFFNESS: Float = 246.7f
            /** A capsule gets wider or narrower */
            public const val WIDTH_DAMPING: Float = 0.9f
            public const val WIDTH_STIFFNESS: Float = 385.5f
            /** Home comes from 90 % to its size */
            public const val HOME_DAMPING: Float = 0.8f
            public const val HOME_STIFFNESS: Float = 109.7f
            /** An icon lands in its row */
            public const val ICON_DAMPING: Float = 0.55f
            public const val ICON_STIFFNESS: Float = 304.6f
            /** The dot lights up in the island */
            public const val DOT_DAMPING: Float = 0.5f
            public const val DOT_STIFFNESS: Float = 322.3f
        }

        /** Cubic curves: x1, y1, x2, y2 */
        public object Curve {
            /** The ring goes round once */
            public val turn: List<Float> = listOf(0.65f, 0f, 0.35f, 1f)
            /** The ring opens */
            public val widen: List<Float> = listOf(0.4f, 0.2f, 0.25f, 1f)
            /** It turns on while it opens */
            public val away: List<Float> = listOf(0.2f, 0.6f, 0.2f, 1f)
            /** The ring of the mark on Home finds its place */
            public val settle: List<Float> = listOf(0.2f, 0.6f, 0.1f, 1f)
        }

        public object Base {
            /** What was grey bars becomes content. Also everything under Reduce Motion */
            public const val FADE: Int = 200
            /** A toast and suggestions come up by */
            public const val RISE: Float = 8f
        }

        public object Ring {
            /** The ring of something that works goes round once, at an even pace */
            public const val TURN: Int = 1000
        }

        public object Word {
            /** The old word goes up by, the new one comes from below by */
            public const val RISE: Float = 6f
            /** The old one fades out */
            public const val LEAVE: Int = 120
            /** The new one starts */
            public const val AFTER: Int = 60
            /** The new one fades in */
            public const val ENTER: Int = 200
        }

        public object Greeting {
            /** Getting small: the logo and the big line fade */
            public const val OUT: Int = 100
            /** and this much after that began the rest starts to move */
            public const val MOVE_AFTER: Int = 60
            /** Getting large: this much after the rest began to move they come back */
            public const val IN_AFTER: Int = 200
            /** in */
            public const val IN: Int = 200
            /** The logo’s size when it isn’t there */
            public const val SCALE: Float = 0.9f
        }

        public object Computer {
            /** The dot from one colour to the next */
            public const val COLOUR: Int = 300
            /** The same when the computer is gone */
            public const val COLOUR_LOST: Int = 200
            /** The dot becomes a ring */
            public const val DOT_TO_RING: Int = 200
            /** The arc grows to a full circle and turns green */
            public const val RING_GROW: Int = 220
            /** Then it shrinks into the dot */
            public const val RING_SHRINK: Int = 180
            /** The halo breathes in */
            public const val HALO_IN: Int = 900
            /** The halo breathes out */
            public const val HALO_OUT: Int = 900
            /** It closes from where it is */
            public const val HALO_CLOSE: Int = 250
            /** The halo across, at its largest */
            public const val HALO: Float = 24f
            /** Its size at its smallest */
            public const val HALO_SCALE: Float = 0.6f
            /** Its opacity at its smallest */
            public const val HALO_LOW: Float = 0.25f
            /** Its opacity at its largest */
            public const val HALO_HIGH: Float = 0.95f
            /** Breaths, at least */
            public const val HALO_LEAST: Int = 1
            /** Breaths, at most. After that only the word stays */
            public const val HALO_MOST: Int = 10
            /** Its size when it comes and when it has closed */
            public const val HALO_AWAY: Float = 0.4f
            /** Its light is even up to this part of the way out */
            public const val HALO_INNER: Float = 0.3f
            /** as strong as */
            public const val HALO_INNER_LIGHT: Float = 0.6f
            /** and at this part of the way */
            public const val HALO_MIDDLE: Float = 0.55f
            /** as strong as */
            public const val HALO_MIDDLE_LIGHT: Float = 0.34f
            /** The line of the ring */
            public const val RING_LINE: Float = 1.8f
            /** How much of it is drawn while it turns */
            public const val RING_ARC: Float = 0.28f
            /** One round of the ring */
            public const val RING_ROUND: Int = 1000
            /** The dot grows to, as the ring comes */
            public const val DOT_AWAY: Float = 1.5f
            /** The dot comes back from, as the ring shrinks */
            public const val DOT_BACK: Float = 1.2f
        }

        public object Launch {
            /** The ring comes off, if the stored data is there */
            public const val GO: Int = 300
            /** It comes off in any case */
            public const val LATEST: Int = 800
            /** One more round while it waits */
            public const val ROUND: Int = 900
            /** iPhone: the ring starts to move, while the system’s own picture fades out over it */
            public const val RING_AFTER: Int = 80
            /** The first round ends this much after go */
            public const val TURN_AFTER: Int = 60
            /** The mark is pressed */
            public const val PRESS: Int = 240
            /** to */
            public const val PRESS_SCALE: Float = 0.9f
            /** The ring opens to past the corners */
            public const val WIDEN: Int = 700
            /** and turns on by */
            public const val TURN_MORE: Float = 200f
            /** It ends this far past a corner */
            public const val BEYOND: Float = 24f
            /** Its line ends at */
            public const val LINE: Float = 1.5f
            /** and gets thinner with the radius, to the power of */
            public const val LINE_THINS: Float = 0.8f
            /** Inside, Home is clear up to this part of the ring */
            public const val HOLE_CLEAR: Float = 0.84f
            /** The same when phone and app differ in light and dark */
            public const val HOLE_CLEAR_OTHER: Float = 0.975f
            /** The launch colour inside the ring starts to fade, from go */
            public const val COLOUR_FROM: Int = 160
            /** and is gone */
            public const val COLOUR_TO: Int = 320
            /** The prompt gets small and fades, from go */
            public const val PROMPT_OUT: Int = 120
            /** to */
            public const val PROMPT_SCALE: Float = 0.4f
            /** Android: the disc behind the mark gets small and fades, from go */
            public const val DISC_OUT: Int = 170
            /** to */
            public const val DISC_SCALE: Float = 0.55f
            /** The words fade, from go */
            public const val WORDS_OUT: Int = 140
            /** Home starts to grow, from go */
            public const val HOME_AFTER: Int = 100
            /** from */
            public const val HOME_SCALE: Float = 0.9f
            /** The ring of the mark on Home starts to turn, from go */
            public const val BADGE_AFTER: Int = 100
            /** and takes */
            public const val BADGE: Int = 800
            /** A dot that goes round on the ring, across */
            public const val ION: Float = 8f
            /** Dots at most */
            public const val ION_MOST: Int = 4
            /** The computer’s dot starts to grow */
            public const val ION_FROM: Int = 40
            /** and is there */
            public const val ION_TO: Int = 180
            /** The others grow, from go */
            public const val ION_IN: Int = 110
            /** The dot of the first row starts this far round the ring from its gap */
            public const val ION_FIRST: Float = 120f
            /** of the second row */
            public const val ION_SECOND: Float = 60f
            /** of the third row */
            public const val ION_THIRD: Float = 180f
            /** A dot gets slower on its way: what is left of the time, to the power of */
            public const val ION_SLOWS: Float = 1.6f
            /** A dot that has landed swells once, to */
            public const val SWELL: Float = 1.5f
            /** in */
            public const val SWELL_TIME: Int = 260
            /** An icon that lands springs up from */
            public const val ICON_SCALE: Float = 0.35f
            /** Home and all its marks stand still, from go */
            public const val DONE: Int = 1000
            /** Opened on another page, or Reduce Motion: the launch screen fades */
            public const val FADE: Int = 200
        }

        public object Composer {
            /** Send stays where it is while nothing can be sent, this strong */
            public const val BLOCKED: Float = 0.42f
        }

        public object SignIn {
            /** The cover comes and goes */
            public const val COVER: Int = 200
            /** The ring of the mark, one round */
            public const val ROUND: Int = 900
            /** Then it says Still opening */
            public const val STILL: Int = 5000
            /** On the relay page without cookies: show the page */
            public const val STUCK: Int = 3000
            /** Signed in and not through: Continue */
            public const val BUTTON: Int = 6000
        }

        public object Island {
            /** The old ring, dot and right side fade out */
            public const val LEAVE: Int = 120
            /** Pieces of the new ring */
            public const val PIECES: Int = 24
            /** Each reaches into the next by */
            public const val OVERLAP: Float = 0.6f
            /** Each is thinner than the ring by this many pixels */
            public const val THINNER: Float = 1.2f
            /** From one piece to the next */
            public const val STEP: Int = 30
            /** One piece fades in */
            public const val PIECE: Int = 160
            /** The whole ring comes over them */
            public const val WHOLE: Int = 800
            /** and fades in */
            public const val WHOLE_IN: Int = 200
            /** The dot and the right side come */
            public const val DOT: Int = 840
            /** The dot from */
            public const val DOT_SCALE: Float = 0.2f
            /** The right side fades in */
            public const val RIGHT_IN: Int = 200
            /** All of it */
            public const val ALL: Int = 1200
        }
    }
}

/** What a conversation says about itself, the same in lists, the mark, widgets and notifications. */
public enum class UeConversationState(
    /** The dot on the mark and in a list, the word, the count. null: no dot, no colour. */
    public val accent: Accent?,
) {
    NEEDS_YOU(Accent.AMBER),
    RUNNING(null),
    FAILED(Accent.CORAL),
    UNREAD(Accent.EMERALD),
    READ(null),
    NOT_CONNECTED(null);

    /** Same names as the accent slots of the design system. */
    public enum class Accent { AMBER, CORAL, EMERALD }

    /** What it says. null: nothing, or for running the step it is at. */
    public fun word(language: AppLanguage): String? = when (this) {
        NEEDS_YOU -> language.t("Needs approval", "需要确认")
        RUNNING -> null
        FAILED -> language.t("Failed", "失败")
        UNREAD -> language.t("New reply", "新回复")
        READ -> null
        NOT_CONNECTED -> language.t("Not live", "未实时同步")
    }

    /** What TalkBack says. */
    public fun voice(language: AppLanguage): String? = when (this) {
        NEEDS_YOU -> language.t("Needs approval", "需要确认")
        RUNNING -> language.t("Running", "运行中")
        FAILED -> language.t("Failed", "失败")
        UNREAD -> language.t("Unread", "未读")
        READ -> null
        NOT_CONNECTED -> language.t("Not live", "未实时同步")
    }

    public companion object {
        /** The first that is true. Not connected takes the place of needs you and running only: the others can't get old. */
        public fun of(needsYou: Boolean, running: Boolean, failed: Boolean, unread: Boolean, connected: Boolean = true): UeConversationState = when {
            (needsYou || running) && !connected -> NOT_CONNECTED
            needsYou -> NEEDS_YOU
            running -> RUNNING
            failed -> FAILED
            unread -> UNREAD
            else -> READ
        }
    }
}

/** Words that are the same everywhere. A new sentence takes its nouns from docs/ue/STANDARD.md. */
public object UeWords {
    /** The button that does it again. Not: Try again */
    public fun retry(language: AppLanguage): String = language.t("Retry", "重试")
    /** Lets the agent do this one thing. Not: Accept, Yes */
    public fun allow(language: AppLanguage): String = language.t("Allow", "允许")
    /** Lets it do all that waits in the list. Not: Allow all */
    public fun approveAll(language: AppLanguage): String = language.t("Approve all", "全部批准")
    /** Doesn’t let it. Not: Reject, Decline */
    public fun deny(language: AppLanguage): String = language.t("Deny", "拒绝")
    /** Ends what runs. Not: Cancel, Abort */
    public fun stop(language: AppLanguage): String = language.t("Stop", "停止")
    /** Closes, nothing has changed. Not: Dismiss, Never mind */
    public fun cancel(language: AppLanguage): String = language.t("Cancel", "取消")
    /** Closes, what you changed is kept. Not: OK, Finish */
    public fun done(language: AppLanguage): String = language.t("Done", "完成")
    /** Said by VoiceOver and TalkBack for ×, never shown. Not: Dismiss */
    public fun close(language: AppLanguage): String = language.t("Close", "关闭")
    /** Gone everywhere, for good. Not: Remove, Erase */
    public fun delete(language: AppLanguage): String = language.t("Delete", "删除")
    /** Gone from this app, still there on the computer. Not: Delete */
    public fun remove(language: AppLanguage): String = language.t("Remove", "移除")
    /** A file goes back to what it was before. For a conversation: 回退. Not: Undo, Discard, Reset */
    public fun revert(language: AppLanguage): String = language.t("Revert", "还原")
    /** Takes back what you just did. Not: Restore */
    public fun undo(language: AppLanguage): String = language.t("Undo", "撤销")
    /** The computer can be reached. Not: Connected */
    public fun online(language: AppLanguage): String = language.t("Online", "在线")
    /** It can’t. Not: Disconnected, Unavailable */
    public fun offline(language: AppLanguage): String = language.t("Offline", "离线")
    /** Reached, getting what is new, including the first messages, for more than 2 s. Not: Loading, Refreshing */
    public fun syncing(language: AppLanguage): String = language.t("Syncing", "正在同步")
    /** Behind for 10 s, and the last check failed. Not: Sync delayed, Degraded, Stale */
    public fun delayed(language: AppLanguage): String = language.t("Delayed", "同步延迟")
    /** Read aloud while the ring turns for the first time. Not: Loading */
    public fun connecting(language: AppLanguage): String = language.t("Connecting", "正在连接")
    /** It was there a moment ago, the app tries again. Not: Connecting again */
    public fun reconnecting(language: AppLanguage): String = language.t("Reconnecting", "正在重连")
    /** A list of conversations that has none. Not: No recent chats */
    public fun noConversations(language: AppLanguage): String = language.t("No conversations yet", "还没有对话")
    /** A conversation that belongs to none. Not: No Project, Outside of project */
    public fun noProject(language: AppLanguage): String = language.t("No project", "无项目")
    /** Makes one, pinned under the list. Not: New Project… */
    public fun newProject(language: AppLanguage): String = language.t("New project", "新建项目")
    /** The next conversation gets its own checkout. Not: Create worktree */
    public fun newWorktree(language: AppLanguage): String = language.t("New worktree", "新建 Worktree")
    /** What runs on your computers, over their projects. Not: Desktop */
    public fun local(language: AppLanguage): String = language.t("Local", "本地")
    /** Empties the search field: the button under “No matches for …”, and read aloud for the one in the field. Not: Reset, Clear */
    public fun clearSearch(language: AppLanguage): String = language.t("Clear search", "清除搜索")
    /** The button under a computer that can’t be reached. Not: Connect again, Retry */
    public fun reconnect(language: AppLanguage): String = language.t("Reconnect", "重新连接")
    /** An artifact that waits for you to read it, in amber. Not: Draft ready, Review needed */
    public fun needsReview(language: AppLanguage): String = language.t("Needs review", "待审查")
    /** Where a pull request is, in emerald. Waits to be merged. Not: Active, In review · 已打开 */
    public fun prOpen(language: AppLanguage): String = language.t("Open", "已提交")
    /** A document that waits for your word, and a pull request that isn’t ready, in grey. Not: WIP */
    public fun draft(language: AppLanguage): String = language.t("Draft", "草稿")
    /** The same, in violet. Not: Landed · 已合并 */
    public fun prMerged(language: AppLanguage): String = language.t("Merged", "已合入")
    /** The same, in coral. It was not merged. Not: Rejected, Declined */
    public fun prClosed(language: AppLanguage): String = language.t("Closed", "已关闭")
    /** The field of Search. Not: Search */
    public fun searchEverything(language: AppLanguage): String = language.t("Search conversations & projects", "搜索对话与项目")
    /** Under “No matches for …”, in Search. Not: Try another word */
    public fun searchLooksAt(language: AppLanguage): String = language.t("Search looks at titles and project names.", "只搜索标题和项目名。")
    /** The field of Branch, while nobody has counted them. Not: Search */
    public fun searchBranchNames(language: AppLanguage): String = language.t("Search branches", "搜索分支")
    /** The field of Project, while there is none. Not: Search 0 projects */
    public fun searchProjectNames(language: AppLanguage): String = language.t("Search projects", "搜索项目")
    /** Under a branch that another worktree has checked out, before its path. Not: Checked out elsewhere, Unavailable */
    public fun inAnotherWorktree(language: AppLanguage): String = language.t("In another worktree", "在另一个 worktree 中")
    /** Under New worktree. Not: Creates an isolated workspace */
    public fun keepsCheckout(language: AppLanguage): String = language.t("Keeps your checkout untouched", "保持当前工作区不变")
    /** Under the models. Not: Applies to this session · 本会话 */
    public fun modelFromNextMessage(language: AppLanguage): String = language.t("Applies from your next message, in this conversation.", "从这个对话的下一条消息开始生效。")
    /** Over the models, while no computer has sent its own list. Not: Default catalog */
    public fun defaultModels(language: AppLanguage): String = language.t("Showing the default list · Connect a computer and tap Refresh to see your models", "当前为默认列表 · 连接电脑后点击刷新以同步账号模型")
    /** The second button of a model that isn’t in your plan. Not: Refresh */
    public fun alreadySubscribed(language: AppLanguage): String = language.t("Already subscribed? Refresh models", "已购买？刷新模型列表")
    /** The title over what waits for you: on Home, in its sheet, in Background tasks. Not: Waiting, Pending approvals · 待你处理 */
    public fun needsYou(language: AppLanguage): String = language.t("Needs you", "需要确认")
    /** The title over which Antigravity and which PocketIon go together, when nothing has to be updated. Not: Version compatibility */
    public fun versions(language: AppLanguage): String = language.t("Versions", "版本")
    /** The title over what is new in a version of this app that can be had. Not: Update Available, New version */
    public fun updateAvailable(language: AppLanguage): String = language.t("Update available", "发现新版本")
    /** The title over where this app can be rated. Not: Rate us */
    public fun enjoying(language: AppLanguage): String = language.t("Enjoying PocketIon?", "喜欢 PocketIon 吗？")
    /** The title over the permissions of a conversation in Cloud. Not: Remote Permissions */
    public fun cloudPermissions(language: AppLanguage): String = language.t("Cloud permissions", "云端权限")
    /** Under the permissions of one conversation. Not: Applies to this conversation */
    public fun permissionHere(language: AppLanguage): String = language.t("This conversation only. Default for new conversations: Settings › Permissions.", "只对当前对话生效。新对话的默认值在「设置 › 权限」。")
    /** Under the permissions new conversations start with. Not: The default for this computer */
    public fun permissionDefault(language: AppLanguage): String = language.t("Default for new conversations. Syncs with Settings › Permissions.", "新对话的默认值，与「设置 › 权限」同步。")
    /** The same for Cloud. Not: Remote */
    public fun permissionCloudDefault(language: AppLanguage): String = language.t("Default for new Cloud conversations. Syncs with Settings › Permissions.", "新云端对话的默认值，与「设置 › 权限」同步。")
    /** After each of these three. In Chinese with the names that the rows have. Not: Auto 仅限本机 */
    public fun autoIsLocal(language: AppLanguage): String = language.t("Auto is local-only: Cloud offers Request Review or Turbo.", "「自动」只在你自己的电脑上可用：云端提供「请求审核」或「极速」。")
    /** In amber in place of the note, while Turbo is on for one conversation. Not:  */
    public fun turboHere(language: AppLanguage): String = language.t("Turbo skips command confirmations for this conversation only. The settings on your computer stay unchanged.", "「极速」只跳过当前对话的命令确认，电脑上的设置不变。")
    /** The same while Turbo is what new conversations start with. Not:  */
    public fun turboDefault(language: AppLanguage): String = language.t("Turbo skips command confirmations everywhere on this computer.", "「极速」会跳过这台电脑上的所有命令确认。")
    /** The same for Cloud. Not:  */
    public fun turboCloudDefault(language: AppLanguage): String = language.t("Turbo skips command confirmations for new Cloud conversations.", "「极速」会跳过新云端对话的所有命令确认。")
    /** The computer refused another permission. With Retry. Not: What the computer wrote, Failed to sync */
    public fun couldntSavePermissions(language: AppLanguage): String = language.t("Couldn’t save the permissions on the computer.", "无法把权限保存到电脑上。")
    /** Another permission was picked while the computer can’t be reached. Not: Paired Mac/PC is offline */
    public fun permissionsNeedComputer(language: AppLanguage): String = language.t("Your computer is offline. Connect it to change the permissions.", "电脑已离线，连接后才能修改权限。")
    /** The phone itself has no network. In place of the name. Not: No internet, Offline */
    public fun noNetwork(language: AppLanguage): String = language.t("No Network", "无网络")
    /** The computer is there, but the sign-in for it has ended. Not: Session expired, Unauthorized */
    public fun signInNeeded(language: AppLanguage): String = language.t("Sign in needed", "需要重新登录")
    /** What a tap on “9 more” does, read aloud. Not: Expand, Load more */
    public fun showAll(language: AppLanguage): String = language.t("Show them all", "全部显示")
    /** The name of the computer in the cloud, and what runs without one of yours. Not: Antigravity Cloud, Remote, VM */
    public fun cloud(language: AppLanguage): String = language.t("Cloud", "云端")
    /** Alone, in a list or as a title: a computer whose name isn’t known. Not: Desktop, This Mac/PC, Host */
    public fun thisComputer(language: AppLanguage): String = language.t("This computer", "这台电脑")
    /** In a sentence about a computer without a name. Inside the sentence without its capital. Not: The computer, The host */
    public fun theComputer(language: AppLanguage): String = language.t("Your computer", "你的电脑")
    /** The choice that shows every computer. Not: All hosts */
    public fun allComputers(language: AppLanguage): String = language.t("All computers", "全部电脑")
    /** The computer is reached through Google, and the sign-in on this phone ran out. Not: Sign in again on the computer */
    public fun googleSignInExpired(language: AppLanguage): String = language.t("Your Google sign-in has expired. Sign in again, then retry.", "Google 登录已过期。请重新登录，然后重试。")
    /** Under the path in Choose folder, when the Antigravity on the computer is too old to list folders. Not: This computer can’t show its folders yet */
    public fun cantBrowseFolders(language: AppLanguage): String = language.t("This version of Antigravity can’t browse folders. Enter a path above.", "这个版本的 Antigravity 暂不支持浏览文件夹，请在上方输入路径。")
    /** The Antigravity on the computer is too old for it. Not: Needs PC update */
    public fun needsUpdate(language: AppLanguage): String = language.t("Needs an update", "需要更新")
    /** Shows how to update Antigravity or this app. In the title it stands before the name of what is behind: Update Antigravity, and under it the computer; Update PocketIon. Not: Update PC, Upgrade · 更新电脑端 */
    public fun update(language: AppLanguage): String = language.t("Update", "更新")
    /** The one button under that sentence. Not: Retry, Sign in with Google Again */
    public fun signInToGoogle(language: AppLanguage): String = language.t("Sign in to Google", "重新登录 Google")
    /** Only read aloud, for a row that can’t be picked. Its second line says why. Not: Disabled */
    public fun notAvailable(language: AppLanguage): String = language.t("Not available", "不可用")
    /** Puts a message back into the box. Not: Modify, Re-edit */
    public fun edit(language: AppLanguage): String = language.t("Edit", "编辑")
    /** Only read aloud: the button you tapped is at it, the ring says it to the eye. Not: Loading, Processing, Please wait */
    public fun working(language: AppLanguage): String = language.t("Working", "正在处理")
    /** On top of a conversation, the button that gets more. Not: Load earlier messages */
    public fun earlierMessages(language: AppLanguage): String = language.t("Earlier messages", "更早消息")
    /** On top of a conversation, while they come, for more than 2 s. Not: Loading earlier messages */
    public fun gettingEarlier(language: AppLanguage): String = language.t("Getting earlier messages", "正在获取更早消息")
    /** On top of a conversation after 10 s with stored messages and a delayed read. Keep Retry available while online. Not: Slow network */
    public fun slowConnection(language: AppLanguage): String = language.t("Slow connection", "网络较慢")
    /** On top of a conversation, when they didn’t come. With Retry. Not: Retry loading earlier messages */
    public fun couldntLoadEarlier(language: AppLanguage): String = language.t("Couldn’t load earlier messages", "无法加载更早消息")
    /** On top of a conversation, while its computer can’t be reached and the phone has no more. Plain, nothing to tap. Not: Offline, Load failed */
    public fun earlierNotHere(language: AppLanguage): String = language.t("Earlier messages aren’t on this phone", "更早的消息不在这部手机上")
    /** On top of a conversation, between two lines, when nothing is older. Not: Reached earliest message */
    public fun beginning(language: AppLanguage): String = language.t("Beginning", "最早的消息")
    /** Only read aloud, for the ring of a list that was pulled. Not: Loading */
    public fun refreshing(language: AppLanguage): String = language.t("Refreshing", "正在刷新")
    /** Only read aloud, for the ring of a list while the finger pulls it. Not: Release to refresh */
    public fun pullToRefresh(language: AppLanguage): String = language.t("Pull to refresh", "下拉刷新")
    /** A list that was pulled got nothing. With Retry. Not: Refresh failed */
    public fun couldntRefresh(language: AppLanguage): String = language.t("Couldn’t refresh", "无法刷新")
    /** The bar over an automation that wasn’t sent yet. Not: New Automation, Create automation */
    public fun newAutomation(language: AppLanguage): String = language.t("New automation", "新建自动化")
    /** The title over the form of an automation, and the button that opens it. Not: Edit Automation */
    public fun editAutomation(language: AppLanguage): String = language.t("Edit automation", "编辑自动化")
    /** Starts an automation without waiting for its time. Not: Run Now, Trigger */
    public fun runNow(language: AppLanguage): String = language.t("Run now", "立即运行")
    /** When an automation runs. Not: Timing, Cron · 定时计划 */
    public fun schedule(language: AppLanguage): String = language.t("Schedule", "时间安排")
    /** An automation that waits for something to happen instead of a time. Not: Always On, Event-driven · 持续运行 */
    public fun alwaysOn(language: AppLanguage): String = language.t("Always on", "常驻运行")
    /** The bar over a conversation that wasn’t sent yet. Not: New chat, New session */
    public fun newConversation(language: AppLanguage): String = language.t("New conversation", "新建对话")
    /** The middle of a new automation. Not: Create Automation with Prompt */
    public fun whatToRun(language: AppLanguage): String = language.t("Say what should run, and when", "说说要做什么、什么时候做")
    /** The line under it. Not: Review or edit the prompt below, then tap Send */
    public fun agentSetsItUp(language: AppLanguage): String = language.t("The agent sets up the schedule with you.", "Agent 会和你一起定好计划。")
    /** The middle of a new conversation, without a line under it. Not: Conversation Ready */
    public fun whatToBuild(language: AppLanguage): String = language.t("What should we build?", "要做点什么？")
    /** The title when the phone itself has no internet. Not: Offline, You are offline */
    public fun noInternet(language: AppLanguage): String = language.t("No internet connection", "无网络连接")
    /** The computer can’t be reached and there is no other one. Not: Cannot send */
    public fun sendWhenItIsBack(language: AppLanguage): String = language.t("Your text is kept. Send it when the computer is back.", "文字会保留。等电脑恢复后发送。")
    /** The same with another computer to pick. Not: Switch to an online device below to continue */
    public fun sendWhenItIsBackOrPick(language: AppLanguage): String = language.t("Your text is kept. Send it when the computer is back, or pick another one below.", "文字会保留。等电脑恢复后发送，或在下方换一台。")
    /** Under No internet connection. Not: Connect to the internet before sending */
    public fun sendWhenOnline(language: AppLanguage): String = language.t("Your text is kept. Send it when you are back online.", "文字会保留，联网后再发送。")
    /** Only read aloud, for what a tap on the project above the composer does. Not: Select project */
    public fun pickAnotherProject(language: AppLanguage): String = language.t("Pick another project", "换一个项目")
    /** Only read aloud, for what a tap on the computer above the composer does. Not: Target Device, Switch host */
    public fun pickAnotherComputer(language: AppLanguage): String = language.t("Pick another computer", "换一台电脑")
    /** The Watch’s pill for a new task. Held, it records. Not: New task, Dictate */
    public fun holdToSpeak(language: AppLanguage): String = language.t("Hold to speak", "按住说话")
    /** The same in a conversation. Not: Reply by voice */
    public fun holdToReply(language: AppLanguage): String = language.t("Hold to reply", "按住回复")
    /** The same on a question. Not: Dictate your answer */
    public fun holdToAnswer(language: AppLanguage): String = language.t("Hold to answer", "按住回答")
    /** The same pill on a Watch too small for the sentence. Not: Voice */
    public fun speak(language: AppLanguage): String = language.t("Speak", "说话")
    /** The name of the page while you speak, and of its row until it has a title. Not: New conversation */
    public fun newTask(language: AppLanguage): String = language.t("New task", "新任务")
    /** The name of the page while you speak to a conversation. Not: Respond */
    public fun reply(language: AppLanguage): String = language.t("Reply", "回复")
    /** The name of the page while you answer a question. Not: Respond */
    public fun answer(language: AppLanguage): String = language.t("Answer", "回答")
    /** Who an answer goes to, after To. Not: question */
    public fun theQuestion(language: AppLanguage): String = language.t("the question", "这个问题")
    /** While the finger is on the pill. Not: Recording, Listening */
    public fun releaseToSend(language: AppLanguage): String = language.t("Release to send", "松开发送")
    /** The line under it. Not: Drag away to cancel */
    public fun slideOffToCancel(language: AppLanguage): String = language.t("Slide off to cancel.", "滑出取消。")
    /** While the finger is off the pill. Not: Cancelled */
    public fun releaseToCancel(language: AppLanguage): String = language.t("Release to cancel", "松开取消")
    /** The line under it. Not: Drag back to continue */
    public fun slideBackToGoOn(language: AppLanguage): String = language.t("Slide back to go on.", "滑回继续。")
    /** After a tap on the pill: hands free, until the next tap. Not: Stop */
    public fun tapToSend(language: AppLanguage): String = language.t("Tap to send", "轻点发送")
    /** The line under it. Not: Listening */
    public fun takeYourTime(language: AppLanguage): String = language.t("Take your time.", "慢慢说。")
    /** iPhone has the recording and writes it down. Not: Processing, Thinking */
    public fun transcribing(language: AppLanguage): String = language.t("Transcribing…", "正在转写…")
    /** The computer has the task and hasn’t begun. Not: Sending */
    public fun starting(language: AppLanguage): String = language.t("Starting…", "正在启动…")
    /** iPhone heard no words. Not: No speech detected, Transcription failed */
    public fun didntCatchThat(language: AppLanguage): String = language.t("Didn’t catch that", "没听清")
    /** A message from the Watch that didn’t arrive. With Send again. Not: Failed to send */
    public fun notSent(language: AppLanguage): String = language.t("Not sent", "未发送")
    /** Next to Not sent. Not: Retry, Try again */
    public fun sendAgain(language: AppLanguage): String = language.t("Send again", "重新发送")
    /** A message that waits. With what it waits for, in the sidebar alone at the right. Not: Pending */
    public fun queued(language: AppLanguage): String = language.t("Queued", "已排队")
    /** It is on its way. Not: Submitting */
    public fun sending(language: AppLanguage): String = language.t("Sending", "正在发送")
    /** What a queued message waits for, after Queued. Not: Waiting for iPhone */
    public fun forIPhone(language: AppLanguage): String = language.t("for iPhone", "等待 iPhone")
    /** The Watch doesn’t reach the iPhone. In place of the name. Not: iPhone not connected, Disconnected */
    public fun noIPhone(language: AppLanguage): String = language.t("No iPhone", "无 iPhone")
    /** What the Watch shows is from before. With how long ago. Not: Stale, Offline copy */
    public fun cached(language: AppLanguage): String = language.t("Cached", "缓存")
    /** The Watch’s page to pick one. Not: Devices, Hosts */
    public fun computers(language: AppLanguage): String = language.t("Computers", "电脑")
    /** Cloud, while the Watch can’t ask. Not: Online */
    public fun cloudAlwaysOn(language: AppLanguage): String = language.t("Always on", "始终在线")
    /** A computer while the iPhone has no network. Not: Unreachable, Offline */
    public fun cantReach(language: AppLanguage): String = language.t("Can’t reach", "无法连接")
    /** The Watch asks the iPhone again. Not: Refresh */
    public fun syncNow(language: AppLanguage): String = language.t("Sync now", "立即同步")
    /** The Watch has nothing yet. Heading. Not: Connecting to iPhone */
    public fun waitingForIPhone(language: AppLanguage): String = language.t("Waiting for iPhone", "等待 iPhone")
    /** The line under it. Not: Launch the app on your phone */
    public fun openIPhoneToSync(language: AppLanguage): String = language.t("Open PocketIon on iPhone to sync.", "在 iPhone 上打开 PocketIon 以同步。")
    /** No computer and no sign-in yet. Heading. Not: Not signed in */
    public fun signInOnIPhone(language: AppLanguage): String = language.t("Sign in on iPhone", "在 iPhone 上登录")
    /** The line under it. Not: Pair a host */
    public fun openIPhoneToSignIn(language: AppLanguage): String = language.t("Open PocketIon on iPhone to sign in or pair.", "在 iPhone 上打开 PocketIon 登录或配对。")
    /** In place of the name, before the first sync. Not: No data */
    public fun notSynced(language: AppLanguage): String = language.t("Not synced", "未同步")
    /** In place of the name, without a computer. Not: No host */
    public fun notPaired(language: AppLanguage): String = language.t("Not paired", "未配对")
    /** Home on the Watch when nothing runs or waits. Heading. Not: No sessions, Empty */
    public fun noActiveAgents(language: AppLanguage): String = language.t("No active agents", "没有活跃的 Agent")
    /** The line under it. Not: Tap Speak */
    public fun startOneByVoice(language: AppLanguage): String = language.t("Start one by voice.", "用语音开始一个。")
    /** The Watch doesn’t reach the iPhone, on Computers. Not: iPhone not connected */
    public fun bringIPhoneNearby(language: AppLanguage): String = language.t("Bring iPhone nearby.", "把 iPhone 拿近一点。")
    /** The iPhone has no network, on Computers. Not: Check your connection */
    public fun connectIPhone(language: AppLanguage): String = language.t("Connect iPhone to Wi-Fi or cellular.", "让 iPhone 连上 Wi-Fi 或蜂窝网络。")
    /** Over a locked Hold to allow. Not: Unavailable */
    public fun needsIPhoneToApprove(language: AppLanguage): String = language.t("Needs iPhone to approve", "需要 iPhone 才能允许")
    /** Over a locked Hold to answer. Not: Unavailable */
    public fun needsIPhoneToAnswer(language: AppLanguage): String = language.t("Needs iPhone to answer", "需要 iPhone 才能回答")
    /** Over a locked button. Not: Offline */
    public fun iPhoneNoNetwork(language: AppLanguage): String = language.t("iPhone has no network", "iPhone 无网络")
    /** The Watch allows only what is held. Not: Allow, Tap to approve */
    public fun holdToAllow(language: AppLanguage): String = language.t("Hold to allow", "按住允许")
    /** The question over a command. Not: Approve command */
    public fun runThisCommand(language: AppLanguage): String = language.t("Run this command?", "运行此命令？")
    /** The question over a file. Not: Approve file access */
    public fun allowPath(language: AppLanguage): String = language.t("Allow access to this path?", "允许访问此路径？")
    /** The question over a folder. Not: Approve folder access */
    public fun allowFolder(language: AppLanguage): String = language.t("Allow access to this folder?", "允许访问此文件夹？")
    /** The question over a page the agent wants to read. Not: Approve request */
    public fun allowWebPage(language: AppLanguage): String = language.t("Allow fetching this URL?", "允许读取此网页？")
    /** The question over what goes to a running command. Not: Approve input */
    public fun allowInput(language: AppLanguage): String = language.t("Allow sending terminal input?", "允许发送终端输入？")
    /** The question over a tool. Not: Approve tool call */
    public fun allowTool(language: AppLanguage): String = language.t("Allow this MCP tool?", "允许使用此 MCP 工具？")
    /** The question over files that leave the computer. Not: Approve upload */
    public fun allowUpload(language: AppLanguage): String = language.t("Allow uploading files?", "允许上传文件？")
    /** The question over a workflow. Not: Approve workflow */
    public fun allowWorkflow(language: AppLanguage): String = language.t("Allow running workflow script?", "允许运行动态工作流脚本？")
    /** The question over a deployment. Not: Approve deployment */
    public fun allowDeployment(language: AppLanguage): String = language.t("Allow this deployment?", "允许执行部署？")
    /** The question over what an extension does. Not: Approve extension */
    public fun allowExtension(language: AppLanguage): String = language.t("Allow extension action?", "允许执行扩展操作？")
    /** A row that waits, where the computer’s name stands behind it. Not: Approve command */
    public fun approve(language: AppLanguage): String = language.t("Approve", "需要确认")
    /** The agent asks something. Not: Input needed */
    public fun question(language: AppLanguage): String = language.t("Question", "问题")
    /** The agent waits for a word on its plan. Not: Plan review */
    public fun planToReview(language: AppLanguage): String = language.t("Plan to review", "待审阅的计划")
    /** A question after the answer. Not: Resolved */
    public fun answered(language: AppLanguage): String = language.t("Answered", "已回答")
    /** The answer the agent would take. Not: Default */
    public fun recommended(language: AppLanguage): String = language.t("Recommended", "推荐")
    /** The agent works and hasn’t said on what. Not: Running, Thinking */
    public fun agentWorking(language: AppLanguage): String = language.t("Working…", "正在工作…")
    /** At the end of the last line of a long text in a table. Opens it where it is. Not: More, Expand, Show all */
    public fun readMore(language: AppLanguage): String = language.t("Read more", "全文")
    /** Under that text when it is open. Not: Less, Collapse, Show less */
    public fun readLess(language: AppLanguage): String = language.t("Read less", "收起")
    /** The rest of a long answer. Not: Show more, Read more */
    public fun fullReply(language: AppLanguage): String = language.t("Full reply", "完整回复")
    /** Opens it there. Not: Open on phone, Continue on iPhone */
    public fun onIPhone(language: AppLanguage): String = language.t("On iPhone", "在 iPhone 上看")
    /** The same pill on a Watch too small for the sentence. Not: Phone */
    public fun onIPhoneShort(language: AppLanguage): String = language.t("On iPhone", "去 iPhone")
    /** Where the Watch can’t show it. Not: Not supported */
    public fun onIPhoneOrMac(language: AppLanguage): String = language.t("On iPhone or Mac", "在 iPhone 或 Mac 上看")
    /** The name of the page before its title is there. Not: Chat, Session */
    public fun conversation(language: AppLanguage): String = language.t("Conversation", "对话")
    /** The iPhone doesn’t have it. Heading. Not: Session unavailable */
    public fun cantShowThis(language: AppLanguage): String = language.t("Can’t show this one", "无法显示这个对话")
    /** The line under it, with Retry. Not: Something went wrong */
    public fun openIPhoneThenRetry(language: AppLanguage): String = language.t("Open PocketIon on iPhone, then try again.", "在 iPhone 上打开 PocketIon，然后重试。")
    /** What was asked for didn’t come. With Retry. Not: Failed to load */
    public fun couldntLoad(language: AppLanguage): String = language.t("Couldn’t load", "无法加载")
    /** Code in an answer, before it is opened. Not: Snippet */
    public fun codeBlock(language: AppLanguage): String = language.t("Code block", "代码块")
    /** A question the iPhone can’t answer either. Not: Unsupported */
    public fun onlyOnComputer(language: AppLanguage): String = language.t("This one can only be answered on your computer.", "这个只能在电脑上回答。")
    /** Over the system’s dictation, without an iPhone. Not: Dictate a prompt */
    public fun sayWhat(language: AppLanguage): String = language.t("Say what the agent should do.", "说说要让 Agent 做什么。")
    /** PocketIon may not record. Not: Permission denied */
    public fun microphoneOff(language: AppLanguage): String = language.t("Microphone is off", "麦克风已关闭")
    /** The line under it. Not: Grant access */
    public fun turnOnMicrophone(language: AppLanguage): String = language.t("Turn it on in the Watch’s Settings.", "在手表的“设置”中打开。")
    /** The iPhone may not write it down. Not: Not authorized */
    public fun speechOffOnIPhone(language: AppLanguage): String = language.t("Speech is off on iPhone", "iPhone 未开启语音识别")
    /** The iPhone was restarted and not unlocked since. Not: Unlock your paired iPhone */
    public fun unlockIPhoneOnce(language: AppLanguage): String = language.t("Unlock iPhone once to reconnect.", "解锁一次 iPhone 即可重新连接。")
    /** The button that sends what was said or typed. Not: Submit */
    public fun send(language: AppLanguage): String = language.t("Send", "发送")
    /** The button that goes back one page. Not: Return */
    public fun back(language: AppLanguage): String = language.t("Back", "返回")
    /** What VoiceOver says for the mic on the Watch’s Home. Not: Speak, new voice task */
    public fun newTaskByVoice(language: AppLanguage): String = language.t("New task by voice", "用语音新建任务")
    /** What VoiceOver says for the mic in a conversation on the Watch. Not: Dictate */
    public fun replyByVoice(language: AppLanguage): String = language.t("Reply by voice", "用语音回复")
    /** A recording that waits and has no words yet. Not: Audio */
    public fun voiceMessage(language: AppLanguage): String = language.t("Voice message", "语音消息")
    /** The Watch’s microphone didn’t start. Not: Recording failed */
    public fun couldntRecord(language: AppLanguage): String = language.t("Couldn’t record", "无法录音")
    /** The system’s dictation didn’t come up, without an iPhone. Not: Dictation unavailable */
    public fun couldntDictate(language: AppLanguage): String = language.t("Couldn’t open dictation", "无法打开听写")
    /** What VoiceOver adds to Hold to allow. Not: Long press */
    public fun doubleTapAndHold(language: AppLanguage): String = language.t("Double-tap and hold", "双击并按住")
    /** The computer has the Allow. Not: Approved */
    public fun allowed(language: AppLanguage): String = language.t("Allowed", "已允许")
    /** The computer has the Deny. Not: Rejected */
    public fun denied(language: AppLanguage): String = language.t("Denied", "已拒绝")
    /** A command that isn’t wholly readable on the Watch. Not: Open on iPhone to approve */
    public fun approveOnIPhone(language: AppLanguage): String = language.t("Approve it on iPhone", "在 iPhone 上允许")
    /** The Watch is locked or not on the wrist. Not: Wrist not verified */
    public fun unlockWatch(language: AppLanguage): String = language.t("Unlock your Watch to allow", "解锁手表后才能允许")
    /** The complication opened an approval that is gone. Not: No pending approvals */
    public fun nothingToApprove(language: AppLanguage): String = language.t("Nothing to approve", "没有需要确认的操作")
    /** What a command can do that has no way back. Not: Destructive, High risk */
    public fun deletesFiles(language: AppLanguage): String = language.t("Deletes files", "删除文件")
    /** The same: git reset --hard, git push --force. Not: Dangerous */
    public fun destructiveGit(language: AppLanguage): String = language.t("Destructive Git action", "破坏性 Git 操作")
    /** The same: sudo, chmod. Not: Root access */
    public fun elevatedPrivileges(language: AppLanguage): String = language.t("Elevated privileges", "高权限操作")
    /** An Allow, a Deny or an answer that came after another one. Not: Request is no longer pending */
    public fun alreadyAnswered(language: AppLanguage): String = language.t("Already answered", "已处理")
    /** Said out loud after the name of where it went. Not: Dispatched */
    public fun sent(language: AppLanguage): String = language.t("Sent", "已发送")
    /** The switch at the end of Computers. On, the Watch says what was sent and which conversation is done. Not: Voice feedback, Mute */
    public fun speakStatus(language: AppLanguage): String = language.t("Speak status", "朗读状态")
    /** It may have arrived, and nobody knows yet. Not: Unconfirmed, Checking */
    public fun notConfirmed(language: AppLanguage): String = language.t("Sent, not confirmed yet", "已发送，尚未确认")
    /** A conversation on the Watch before its first message. Not: Empty, Nothing here */
    public fun noMessages(language: AppLanguage): String = language.t("No messages yet", "还没有消息")
    /** The Watch has no more and doesn’t reach the iPhone. Not: Load failed */
    public fun earlierNeedIPhone(language: AppLanguage): String = language.t("Earlier ones need iPhone", "更早的消息需要 iPhone")
    /** A turn that was ended and that nobody timed. Not: Cancelled, Aborted */
    public fun stopped(language: AppLanguage): String = language.t("Stopped", "已停止")
    /** What a long message of your own is, on its card. Not: Message */
    public fun text(language: AppLanguage): String = language.t("Text", "文本")
    /** The kind of a file, under its name. Not: Webpage, .html */
    public fun htmlPage(language: AppLanguage): String = language.t("HTML page", "HTML 网页")
    /** The same. Not: Jupyter, .ipynb */
    public fun notebook(language: AppLanguage): String = language.t("Notebook", "笔记本")
    /** The same. Not: Picture, PNG */
    public fun image(language: AppLanguage): String = language.t("Image", "图片")
    /** The same. Not: Movie, MP4 */
    public fun video(language: AppLanguage): String = language.t("Video", "视频")
    /** The same. Not: Sound, MP3 */
    public fun audio(language: AppLanguage): String = language.t("Audio", "音频")
    /** A page that runs, with its site under it. Not: URL, Link */
    public fun preview(language: AppLanguage): String = language.t("Preview", "预览")
    /** The plan of the agent, as a card on the Watch. Not: implementation_plan.md */
    public fun planFile(language: AppLanguage): String = language.t("Plan", "计划")
    /** The same on the phone: its card in a conversation, its page. Not: Implementation Plan, implementation_plan.md */
    public fun implementationPlan(language: AppLanguage): String = language.t("Implementation plan", "实施计划")
    /** What the agent says it did, as a card. Not: walkthrough.md */
    public fun walkthroughFile(language: AppLanguage): String = language.t("Walkthrough", "变更说明")
    /** Opens the card it stands on: a page, a document, a link. Not: View, Launch, Preview · 查看 */
    public fun open(language: AppLanguage): String = language.t("Open", "打开")
    /** The plan is fine, the agent starts on it. Antigravity’s own word, on the plan’s card and on its page. Not: Approve plan, Continue · 批准计划, 继续 */
    public fun proceed(language: AppLanguage): String = language.t("Proceed", "开始执行")
    /** Under the plan’s name after that. Not: Approved · 已批准 */
    public fun proceeded(language: AppLanguage): String = language.t("Proceeded", "已开始执行")
    /** Title of the review page, opened from one turn. Not: Conversation changes, Turn diff */
    public fun turnChanges(language: AppLanguage): String = language.t("Changes in this turn", "这一轮的改动")
    /** Google’s name for the app, in one place. Since July 2026 Google says Gemini Notebook. Not: Google NotebookLM */
    public fun notebookApp(language: AppLanguage): String = language.t("NotebookLM", "NotebookLM")
    /** The one button before the first sync. Not: Sign in with Google, Authorize */
    public fun connectGoogle(language: AppLanguage): String = language.t("Connect Google", "连接 Google 账号")
    /** The title over it. Not: Link account */
    public fun connectGoogleTitle(language: AppLanguage): String = language.t("Connect your Google account", "连接你的 Google 账号")
    /** The line under it. Not: Get started */
    public fun connectGoogleWhy(language: AppLanguage): String = language.t("Once. After that a conversation becomes notes in your notebook.", "只需一次。之后就能把对话变成笔记本里的笔记。")
    /** What Google is asked for. Not: Permissions, Scopes */
    public fun onlyNotebooks(language: AppLanguage): String = language.t("Only your notebooks", "只涉及你的笔记本")
    /** The line under it. Not: Read and write access */
    public fun onlyNotebooksWhy(language: AppLanguage): String = language.t("PocketIon can see them and add to them. Nothing else in your account.", "PocketIon 可以查看并添加内容，碰不到账号里的其他东西。")
    /** Where the token is. Not: Encrypted token */
    public fun signInStaysHere(language: AppLanguage): String = language.t("The sign-in stays on this phone", "登录信息只保存在这部手机上")
    /** The line under it. Not: Zero servers */
    public fun signInStaysHereWhy(language: AppLanguage): String = language.t("It goes to Google and nowhere else.", "只会发给 Google，不经过其他服务器。")
    /** Said before the sign-in, so nobody fails there. Not: Consumer account */
    public fun personalAccount(language: AppLanguage): String = language.t("A personal account", "需要个人账号")
    /** The line under it. Not: Workspace not supported */
    public fun personalAccountWhy(language: AppLanguage): String = language.t("Google doesn’t let work and school accounts in yet.", "Google 暂不支持工作和学校账号。")
    /** Under the button, because the next page is Google’s and says the new name. Not: formerly */
    public fun notebookRenamed(language: AppLanguage): String = language.t("NotebookLM is now called Gemini Notebook.", "NotebookLM 现已更名为 Gemini Notebook。")
    /** The way without an account. Not: Export PDF */
    public fun sharePdfInstead(language: AppLanguage): String = language.t("Share as PDF instead", "改为分享 PDF")
    /** The title over the four. Not: Output type */
    public fun syncFormat(language: AppLanguage): String = language.t("Format", "格式")
    /** The first format, picked the first time. Not: Notes, Study guide */
    public fun studyNotes(language: AppLanguage): String = language.t("Study notes", "学习笔记")
    /** Under Format while it is picked, and in the menu. Not: For flashcards and quizzes */
    public fun studyNotesWhy(language: AppLanguage): String = language.t("Glossary, deep dive, Q&A", "术语表、深入讲解、问答")
    /** The second. Not: TL;DR */
    public fun summaryFormat(language: AppLanguage): String = language.t("Summary", "精炼总结")
    /** The same for it. Not: Short version */
    public fun summaryWhy(language: AppLanguage): String = language.t("The gist, on one page", "一页纸的要点")
    /** The third. Not: Doc, Reference */
    public fun documentFormat(language: AppLanguage): String = language.t("Document", "技术文档")
    /** The same for it. Not: Timeless */
    public fun documentWhy(language: AppLanguage): String = language.t("A reference for later", "留作以后参考")
    /** The fourth. Not: Article */
    public fun blogPost(language: AppLanguage): String = language.t("Blog post", "博客文章")
    /** The same for it. Not: Narrative */
    public fun blogPostWhy(language: AppLanguage): String = language.t("For readers who weren’t there", "写给没参与的人看")
    /** Over the four formats the agent writes. Not: AI mode, Smart */
    public fun aiDistill(language: AppLanguage): String = language.t("AI distill", "AI 提炼")
    /** Under the card, while one of the four is picked. Not: Best quality */
    public fun aiDistillWhy(language: AppLanguage): String = language.t("Your agent writes it in about a minute. Uses quota.", "由 Agent 撰写，约一分钟，会消耗额度。")
    /** The last format: the phone takes out the noise, no agent. Not: Raw, Fast mode */
    public fun quickClean(language: AppLanguage): String = language.t("Quick clean", "直接清洗")
    /** The same as under the others. Not: 0 tokens */
    public fun quickCleanWhy(language: AppLanguage): String = language.t("At once, nothing rewritten", "立即完成，不改写")
    /** The title over what goes in. Not: Content, Scope */
    public fun include(language: AppLanguage): String = language.t("Include", "包含内容")
    /** The first row. Off when an artifact was opened. Not: Chat, Session · 当前会话 */
    public fun thisConversation(language: AppLanguage): String = language.t("This conversation", "当前对话")
    /** Under This conversation, after its turns. Not: Noise filtered */
    public fun toolOutputLeftOut(language: AppLanguage): String = language.t("Tool output left out", "不含工具输出")
    /** The addresses in it, each a source. Not: Primary URLs, References */
    public fun webLinks(language: AppLanguage): String = language.t("Web links", "网页链接")
    /** Goes all the way, without a stop. Not: Start, Submit */
    public fun distillAndSync(language: AppLanguage): String = language.t("Distill & sync", "整理并同步")
    /** The same button while Preview every time is on: it stops there. Not: Next, Continue */
    public fun distillAndPreview(language: AppLanguage): String = language.t("Distill & preview", "整理并预览")
    /** On until you turn it off. Not: Skip preview, Don’t show again */
    public fun previewEveryTime(language: AppLanguage): String = language.t("Preview every time", "每次都先预览")
    /** Under Preview. Not: Review draft, Edit mode */
    public fun tapToEdit(language: AppLanguage): String = language.t("Tap the text to edit", "点文字即可修改")
    /** Read aloud: the first button over the keyboard. It shows what the block is. Not: Style, Format */
    public fun turnInto(language: AppLanguage): String = language.t("Turn into", "转换为")
    /** A kind of block. Not: Title, H1 */
    public fun heading(language: AppLanguage): String = language.t("Heading", "标题")
    /** The same. Not: Unordered list */
    public fun bulletedList(language: AppLanguage): String = language.t("Bulleted list", "项目列表")
    /** The same. Not: Ordered list */
    public fun numberedList(language: AppLanguage): String = language.t("Numbered list", "编号列表")
    /** The same. Not: To-do list, Tasks */
    public fun checklist(language: AppLanguage): String = language.t("Checklist", "清单")
    /** Read aloud, over the keyboard. Not: Strong */
    public fun bold(language: AppLanguage): String = language.t("Bold", "加粗")
    /** The same. Not: Repeat */
    public fun redo(language: AppLanguage): String = language.t("Redo", "重做")
    /** The same, at the end of the row. Not: Done, Close */
    public fun hideKeyboard(language: AppLanguage): String = language.t("Hide keyboard", "收起键盘")
    /** Under the name of a note that was changed after its sync. Not: Unsaved changes */
    public fun editedNotSynced(language: AppLanguage): String = language.t("Edited, not synced", "已修改，未同步")
    /** Over the button, after such a change. Not: Overwrite */
    public fun cantReplace(language: AppLanguage): String = language.t("NotebookLM can’t replace a source. This goes there as a new one; remove the old one there.", "NotebookLM 不支持替换来源。这份会作为新来源添加，旧的请在那边移除。")
    /** The button then. Not: Update, Push changes */
    public fun syncAsNew(language: AppLanguage): String = language.t("Sync as a new source", "作为新来源同步")
    /** In the sheet, once something was synced. Opens the text of it. Not: History */
    public fun lastNote(language: AppLanguage): String = language.t("Last note", "上次的笔记")
    /** Read aloud before the title of the note. Stands there while it is empty. Not: Source name */
    public fun sourceTitle(language: AppLanguage): String = language.t("Title in NotebookLM", "在 NotebookLM 中的标题")
    /** The files and pages beside the note. Not: Attachments */
    public fun goesWithIt(language: AppLanguage): String = language.t("Goes with it", "一起同步")
    /** The field over the list. Not: Find */
    public fun searchNotebooks(language: AppLanguage): String = language.t("Search notebooks", "搜索笔记本")
    /** Pinned under the list. Not: Create notebook, Add */
    public fun newNotebook(language: AppLanguage): String = language.t("New notebook", "新建笔记本")
    /** The notebooks this phone has synced to, newest first. Not: Recent, Frequent */
    public fun usedHere(language: AppLanguage): String = language.t("Used here", "用过的")
    /** The rest. Not: Other */
    public fun allNotebooks(language: AppLanguage): String = language.t("All notebooks", "全部笔记本")
    /** In place of the name while none is picked. Not: Select notebook */
    public fun chooseNotebook(language: AppLanguage): String = language.t("Choose", "选择")
    /** Under a Markdown file or a picture in the list of artifacts. Not: Goes into the note */
    public fun intoTheNote(language: AppLanguage): String = language.t("Merged into note", "合并入笔记")
    /** The other choice for those two. Not: Standalone */
    public fun ownSource(language: AppLanguage): String = language.t("Separate source", "单独作为来源")
    /** The first line of that list, with the menu for the two. Not: Text and media */
    public fun markdownAndImages(language: AppLanguage): String = language.t("Markdown, images", "Markdown、图片")
    /** Under a sound. NotebookLM keeps the words, not the sound. Not: Audio file */
    public fun audioTranscribed(language: AppLanguage): String = language.t("Audio · Auto-transcribed (speech only)", "音频 · 自动转写（需含人声）")
    /** Under a saved address, YouTube too. Not: Bookmark */
    public fun linkAsSource(language: AppLanguage): String = language.t("Web link · Added as source", "网页链接 · 作为独立来源")
    /** Under an HTML page. The phone opens it and makes the PDF. Not: Converted, Exported */
    public fun asPdf(language: AppLanguage): String = language.t("HTML · Converts to PDF", "HTML · 自动转 PDF")
    /** The same for a drawing. Not: Rasterized */
    public fun asPng(language: AppLanguage): String = language.t("SVG · Converts to PNG", "SVG · 自动转 PNG")
    /** The same for .ipynb. Not: Jupyter */
    public fun notebookAsMarkdown(language: AppLanguage): String = language.t("Notebook · Converts to Markdown", "Notebook · 自动转 Markdown")
    /** The same for code, JSON, YAML and a diff. Not: Plain text */
    public fun codeAsMarkdown(language: AppLanguage): String = language.t("Code · Sent as Markdown", "代码 · 转为 Markdown 同步")
    /** The title over what can’t be picked, at the end. Not: Unsupported */
    public fun cantSyncYet(language: AppLanguage): String = language.t("Can’t sync yet", "暂不支持同步")
    /** Why: a video file. Not: Unsupported MIME type */
    public fun videoNotTaken(language: AppLanguage): String = language.t("Local video isn’t supported by the API", "API 暂不支持本地视频")
    /** Why: Excel, Pages, Numbers, old Word and PowerPoint. Not: The same */
    public fun formatNotTaken(language: AppLanguage): String = language.t("Format isn’t supported. Export as PDF first", "暂不支持此格式，建议先转 PDF")
    /** Why: a Google Drive address or one of this network. Not: Invalid URL */
    public fun linkNotTaken(language: AppLanguage): String = language.t("Drive & local links can’t be imported via API", "API 暂不支持 Drive 或本地链接")
    /** Why: too big. Not: File too large */
    public fun overLimit(language: AppLanguage): String = language.t("Over NotebookLM’s 200 MB limit", "超过 200 MB 上限")
    /** Why: anything else, an archive or a program. Not: Unsupported MIME type */
    public fun kindNotTaken(language: AppLanguage): String = language.t("NotebookLM doesn’t take this kind of file", "NotebookLM 不支持这种文件")
    /** Under the ring, while the agent writes. Not: Please wait, Processing */
    public fun aboutAMinute(language: AppLanguage): String = language.t("About a minute.", "约一分钟。")
    /** After it, and under the sources on their way. Not: Running in background */
    public fun goesOnWithoutYou(language: AppLanguage): String = language.t("You can close this, it goes on.", "可以先关掉，会继续进行。")
    /** Under the note, before it is sent. Not: Generating */
    public fun sourceWriting(language: AppLanguage): String = language.t("Your agent is writing", "Agent 正在撰写")
    /** A source on its way. Not: Uploading */
    public fun sourceSending(language: AppLanguage): String = language.t("Sending", "正在发送")
    /** It has arrived and isn’t ready. Not: Processing, Indexing */
    public fun sourceReading(language: AppLanguage): String = language.t("NotebookLM is reading", "NotebookLM 正在读取")
    /** You can ask about it there. Not: Active, Synced */
    public fun sourceReady(language: AppLanguage): String = language.t("Ready", "已就绪")
    /** NotebookLM got the address and could not read it. Under it, with Retry. Not: Source failed */
    public fun sourcePageFailed(language: AppLanguage): String = language.t("Couldn’t open this page", "无法打开这个网页")
    /** The same for a file, as a recording without speech. Not: Processing failed */
    public fun sourceFailed(language: AppLanguage): String = language.t("NotebookLM couldn’t read this", "NotebookLM 无法读取")
    /** A work or school account. Not: 403, Workspace not supported */
    public fun accountNotTaken(language: AppLanguage): String = language.t("This account can’t be used yet", "这个账号暂时不能用")
    /** The line under it. Not: API preview */
    public fun accountNotTakenWhy(language: AppLanguage): String = language.t("NotebookLM lets other apps in only with a personal Google account for now.", "NotebookLM 目前只允许个人 Google 账号连接其他应用。")
    /** Google’s page again, with the list of accounts. Not: Switch account */
    public fun useAnotherAccount(language: AppLanguage): String = language.t("Use another account", "换一个账号")
    /** The token is gone. Not: Session expired, 401 */
    public fun googleSignedOut(language: AppLanguage): String = language.t("Google signed you out", "Google 登录已过期")
    /** The line under it. Not: Draft saved */
    public fun noteIsKept(language: AppLanguage): String = language.t("Your note is kept. Connect again and it goes on.", "笔记已保留，重新连接后继续。")
    /** After the reason, when nothing went there. Not: Draft saved */
    public fun noteKept(language: AppLanguage): String = language.t("Your note is kept.", "笔记已保留。")
    /** Something is there, something failed. Not: Completed with errors */
    public fun partlySynced(language: AppLanguage): String = language.t("Partly synced", "部分已同步")
    /** The button for it. Not: Reconnect, Reauthorize */
    public fun connectAgain(language: AppLanguage): String = language.t("Connect again", "重新连接")
    /** The account has never been there. Not: Account not found */
    public fun openItOnce(language: AppLanguage): String = language.t("Open NotebookLM once with this account", "先用这个账号打开一次 NotebookLM")
    /** The line under it. Not: Initialize */
    public fun openItOnceWhy(language: AppLanguage): String = language.t("It sets itself up. Then come back, it goes on by itself.", "它会完成初始化，回来后会自动继续。")
    /** No more sources fit. Not: Quota exceeded, 429 */
    public fun notebookFull(language: AppLanguage): String = language.t("This notebook is full", "这个笔记本已满")
    /** The line under it. Not: Limit reached */
    public fun notebookFullWhy(language: AppLanguage): String = language.t("Take another one, or remove sources in NotebookLM.", "换一个，或在 NotebookLM 里删掉一些来源。")
    /** The button for it. Not: Pick another */
    public fun anotherNotebook(language: AppLanguage): String = language.t("Another notebook", "换一个笔记本")
    /** The way without the computer. Not: Switch */
    public fun useQuickClean(language: AppLanguage): String = language.t("Use quick clean", "改用直接清洗")
    /** A conversation that was synced before. Picked then. Not: Incremental */
    public fun onlyNew(language: AppLanguage): String = language.t("Only what’s new", "只同步新内容")
    /** The other choice. NotebookLM keeps the older note, too. Not: Full */
    public fun allOfIt(language: AppLanguage): String = language.t("All of it", "全部内容")
    /** In Settings, before the first time. Not: Disconnected */
    public fun notConnected(language: AppLanguage): String = language.t("Not connected", "未连接")
    /** In Settings. Not: Preferred */
    public fun defaultNotebook(language: AppLanguage): String = language.t("Default notebook", "默认笔记本")
    /** In Settings, in coral. Not: Unlink, Log out */
    public fun disconnect(language: AppLanguage): String = language.t("Disconnect", "断开连接")
    /** Under it. Not: Revoke token */
    public fun disconnectGoogleWhy(language: AppLanguage): String = language.t("Forgets the sign-in on this phone. To take it back everywhere, remove PocketIon in your Google Account.", "删除这部手机上的登录信息。如需彻底撤销，请在 Google 账号中移除 PocketIon。")
    /** Under No notebooks yet. Not: Get started */
    public fun firstNotebook(language: AppLanguage): String = language.t("The first one is made in your Google account.", "第一个会创建在你的 Google 账号里。")
    /** The agent’s list, as a card. Not: task.md, Todo */
    public fun tasksFile(language: AppLanguage): String = language.t("Tasks", "任务")
    /** A table in an answer, before it is opened. Not: Data */
    public fun table(language: AppLanguage): String = language.t("Table", "表格")
    /** A drawing in an answer, before it is opened. Not: Chart, Mermaid */
    public fun diagram(language: AppLanguage): String = language.t("Diagram", "图表")
    /** A formula on its own line, before it is opened. Not: Equation, Math */
    public fun formula(language: AppLanguage): String = language.t("Formula", "公式")
    /** Pictures to swipe through, before they are opened. Not: Carousel */
    public fun slides(language: AppLanguage): String = language.t("Slides", "幻灯片")
    /** Something to use in an answer, before it is opened. Not: Embed */
    public fun widget(language: AppLanguage): String = language.t("Widget", "组件")
    /** The line under a widget. Not: HTML */
    public fun interactive(language: AppLanguage): String = language.t("Interactive", "可交互")
    /** A plugin that offers itself and has no name. Not: Extension */
    public fun pluginCard(language: AppLanguage): String = language.t("Plugin", "插件")
    /** The agent needs an account for something. Not: Credentials, Authenticate */
    public fun signInCard(language: AppLanguage): String = language.t("Sign in", "登录")
    /** Only the computer can show it. Not: Not supported */
    public fun onYourComputer(language: AppLanguage): String = language.t("On your computer", "在电脑上看")
    /** The iPhone sent something this Watch doesn’t know. Not: Unknown, Unsupported */
    public fun newKind(language: AppLanguage): String = language.t("New kind of item", "新类型的内容")
    /** The line under it. Not: Please upgrade the app */
    public fun updatePocketIon(language: AppLanguage): String = language.t("Update PocketIon", "更新 PocketIon")
    /** Only read aloud, for Retry while it works. Not: Loading Retry */
    public fun retrying(language: AppLanguage): String = language.t("Retrying", "正在重试")
    /** The line under No conversations yet, in Search. Not: The title alone */
    public fun newConversationsShowHere(language: AppLanguage): String = language.t("New conversations show up here.", "新对话会显示在这里。")
    /** The line under This folder is empty. Not: The title alone */
    public fun pickAnotherFolderAbove(language: AppLanguage): String = language.t("Pick another folder above.", "可以在上方换一个文件夹。")
    /** Lets the agent do the same again, only in this conversation. Beside Always allow it gets the width it needs, and wraps before it is cut. Not: Allow for this chat, Always allow in this conversation */
    public fun allowHere(language: AppLanguage): String = language.t("Allow in this conversation", "本对话内允许")
    /** Under a message that didn’t go out, and on its conversation in a list. With Retry. Not: Send failed · 发送失败 */
    public fun couldntSend(language: AppLanguage): String = language.t("Couldn’t send", "无法发送")
    /** The same message after Retry. Not: Retrying send · 正在重试发送 */
    public fun sendingAgain(language: AppLanguage): String = language.t("Sending again", "正在重新发送")
    /** Shows your computers, to work on another one. Not: Switch host · 切换主机 */
    public fun switchComputer(language: AppLanguage): String = language.t("Switch computer", "切换电脑")
    /** Adds a computer to this phone. Not: Pair host, Connect to Remote Host */
    public fun pairComputer(language: AppLanguage): String = language.t("Pair a computer", "配对电脑")
    /** The title while no computer is connected. Not: Connect to Remote Host, Connect host */
    public fun connectComputer(language: AppLanguage): String = language.t("Connect to a computer", "连接电脑")
    /** Connects to the computer that the page or the question names. Not: Pair, OK */
    public fun connect(language: AppLanguage): String = language.t("Connect", "连接")
    /** Under that question, when the link says no name. Not: Untrusted link */
    public fun linkAsksToConnect(language: AppLanguage): String = language.t("A link you opened asks for this. Your messages and files will go to that address.", "你打开的链接要求连接。连接后，你的消息和文件会发到这个地址。")
    /** The line under it on the first page. Not: Desktop, session */
    public fun welcomeLine(language: AppLanguage): String = language.t("Connect to Antigravity on your computer to go on with your conversations.", "连接电脑上的 Antigravity，继续你的对话。")
    /** Under the last message while the agent is at it and nothing better is known. Not: Processing, Running… · 处理中, 执行中 */
    public fun nowWorking(language: AppLanguage): String = language.t("Working…", "正在处理…")
    /** The same while it thinks. Not: 思考中 */
    public fun nowThinking(language: AppLanguage): String = language.t("Thinking…", "正在思考…")
    /** Opens what waits for you, when it can’t be answered right there. Not: Check, View · 审批 */
    public fun review(language: AppLanguage): String = language.t("Review", "查看")
    /** Only read aloud, for ⋯ and ⋮. Not: Actions, More · 更多选项 */
    public fun moreOptions(language: AppLanguage): String = language.t("More options", "更多操作")
    /** The magnifier on Home and in the sidebar. Not: Search chats · 搜索会话 */
    public fun searchConversations(language: AppLanguage): String = language.t("Search conversations", "搜索对话")
    /** In its menu, and the title of the question for the name. Not: Rename session · 重命名会话 */
    public fun renameConversation(language: AppLanguage): String = language.t("Rename conversation", "重命名对话")
    /** The field in that question. Not: Title, Session name · 会话名称 */
    public fun conversationName(language: AppLanguage): String = language.t("Conversation name", "对话名称")
    /** The state of what is over: a step, a run, a conversation on a widget. The button Done is 完成. Not: Completed, Finished · 任务已完成 */
    public fun finished(language: AppLanguage): String = language.t("Done", "已完成")
    /** Under a computer in Settings that can’t be reached. Not: Paired · Connect to sync */
    public fun offlineConnect(language: AppLanguage): String = language.t("Offline · Connect to sync", "离线 · 连接后同步")
    /** Only read aloud, for what a tap on the running tasks does. Not: Opens Tasks */
    public fun openTasks(language: AppLanguage): String = language.t("Open tasks", "打开任务")
    /** Only read aloud, for what a tap on a plan does. Not: Opens plan review · 打开计划详情 */
    public fun openPlan(language: AppLanguage): String = language.t("Open plan", "打开计划")
    /** The question, when the computer sent none. Not: Agent needs your input to continue · 需要你的确认才能继续 */
    public fun agentNeedsInput(language: AppLanguage): String = language.t("The agent needs your input", "Agent 需要你的回复")
    /** Under a question without answers to pick from. Not: In the composer below */
    public fun answerBelow(language: AppLanguage): String = language.t("Type your answer in the field below.", "请在下方输入框中直接回复。")
    /** Pairing stopped because nobody has signed in on this phone yet. Not: Sign-in expired */
    public fun signInToConnect(language: AppLanguage): String = language.t("Sign in to Google to connect", "登录 Google 后才能连接")
    /** After Couldn’t connect to …, when a computer that isn’t paired yet refused or didn’t answer in time. Not: Connection interrupted · 正在自动重试 */
    public fun pairingNoAnswer(language: AppLanguage): String = language.t("It didn’t answer. Check that Remote Control is on, then retry.", "它没有回应。请确认已开启 Remote Control，然后重试。")
    /** After Couldn’t connect to …, when Google doesn’t know the computer. Not: Not registered */
    public fun pairingOffline(language: AppLanguage): String = language.t("It is offline, or Remote Control is off", "它已离线，或未开启 Remote Control")
    /** After Couldn’t connect to …, when the code has expired. Not: 401, Invalid token */
    public fun pairingRefused(language: AppLanguage): String = language.t("It refused this phone. Scan a new QR code.", "它拒绝了这部手机。请扫描新的配对二维码。")
    /** After Couldn’t connect to …, when Google’s side is down. Not: 502, 503 */
    public fun relayUnavailable(language: AppLanguage): String = language.t("The relay isn’t available right now", "中继服务暂时不可用")
    /** After Couldn’t answer the request. Not: Approval changed on Desktop */
    public fun requestChanged(language: AppLanguage): String = language.t("The request has changed. Look at it again, then decide.", "请求已变化，请查看后再决定。")
    /** After Couldn’t answer the request. Not: No longer waiting */
    public fun requestIsOver(language: AppLanguage): String = language.t("It no longer waits for an answer", "它已不再等待回应")
    /** After Couldn’t answer the request, while the computer isn’t connected. Not: Review it on Desktop */
    public fun reconnectToAnswer(language: AppLanguage): String = language.t("Reconnect, then answer it", "请重新连接后再回应")
    /** After Couldn’t send, while nobody knows whether the first one came through. Not: Waiting to verify delivery on server */
    public fun checkingArrival(language: AppLanguage): String = language.t("Checking whether it arrived before it is sent again", "正在确认是否已送达，然后再重新发送")
    /** The title over what a Cloud project starts from. Not: 资源 */
    public fun sourceOptional(language: AppLanguage): String = language.t("Source · optional", "来源 · 可选")
    /** Under it, when GitHub gave none. Not: No GitHub repos · 暂未连接 */
    public fun noRepositories(language: AppLanguage): String = language.t("No GitHub repositories connected", "还没有连接 GitHub 仓库")
    /** The line under Google Drive there. Not: Mount a Drive folder */
    public fun mountDrive(language: AppLanguage): String = language.t("Mount a Drive folder in Cloud", "把 Drive 文件夹挂载到云端")
    /** The big field of Feedback. Not: Description */
    public fun whatHappened(language: AppLanguage): String = language.t("What happened (optional)", "详细说明（可选）")
    /** Under Auto pin, in Display options. Not: Pin when you send a message */
    public fun autoPinLine(language: AppLanguage): String = language.t("Pin a conversation when you message it", "发送消息后自动置顶该对话")
    /** A switch in Display options. The others go away while it is on. Not: Show archived · 仅看已归档 */
    public fun archivedOnly(language: AppLanguage): String = language.t("Archived only", "仅显示已归档")
    /** The list while that switch is on, and nothing is archived. Not: 暂无已归档对话 */
    public fun noArchived(language: AppLanguage): String = language.t("No archived conversations", "没有已归档的对话")
    /** The list when the filters let nothing through. Not: 暂无符合条件的对话 */
    public fun noMatching(language: AppLanguage): String = language.t("No matching conversations", "没有符合条件的对话")
    /** A conversation that came, but has nothing to show. Not: 暂无可显示的消息 */
    public fun nothingToShow(language: AppLanguage): String = language.t("No visible messages in this conversation", "这个对话里没有可显示的消息")
    /** The page of a command that is over and wrote nothing. Not: 暂无捕获输出 */
    public fun noOutput(language: AppLanguage): String = language.t("No output captured", "没有捕获到输出")
    /** Connection diagnostics, when nothing went wrong. Not: 暂无近期连接事件 */
    public fun noConnectionEvents(language: AppLanguage): String = language.t("No recent connection events", "最近没有连接事件")
    /** Leaves the sample project. Not: Exit demo & pair */
    public fun exitDemo(language: AppLanguage): String = language.t("Exit demo", "退出演示")
    /** A step of one, when it says nothing itself. Not: Browser subagent activity */
    public fun browserSubagent(language: AppLanguage): String = language.t("Browser subagent", "浏览器子 Agent")
    /** Why a command is worth a look. Not: Runs container command */
    public fun runsContainer(language: AppLanguage): String = language.t("Runs a container", "运行容器")
    /** The line under it. Not: Docker on the host */
    public fun runsContainerLine(language: AppLanguage): String = language.t("Runs a command in a container on your computer", "在电脑上的容器中运行命令")
    /** On a request that asks to leave the sandbox. Not: Unsandboxed */
    public fun outsideSandbox(language: AppLanguage): String = language.t("Runs outside the sandbox with full network and disk access", "将在沙箱外运行，并拥有完整的网络与磁盘访问权限")
    /** After the name of a project, over its rules and skills. Not: Read-only · 仅查看 */
    public fun viewAndSwitch(language: AppLanguage): String = language.t("view and switch only", "仅支持查看与开关")
    /** Speaking didn’t start. Not: Recognizer unavailable */
    public fun speechUnavailable(language: AppLanguage): String = language.t("Speech recognition is temporarily unavailable on this phone.", "这部手机的语音识别服务暂不可用。")
    /** The same, when there is no sound. Not: Microphone audio input */
    public fun microphoneUnavailable(language: AppLanguage): String = language.t("The microphone is temporarily unavailable. Retry in a moment.", "麦克风暂不可用，请稍后重试。")
    /** In Settings, when this app is behind the computer. Not: 更新 App */
    public fun updateApp(language: AppLanguage): String = language.t("Update app", "更新应用")
    /** Quotes a reply above the composer. Not: Quote in reply · 引用回复 */
    public fun quote(language: AppLanguage): String = language.t("Quote", "引用")
    /** Opens a message full screen to scroll and pick part of it. Not: Select · Free select · 自由选择 */
    public fun selectText(language: AppLanguage): String = language.t("Select text", "选择文本")
    /** In Settings › Permissions, before any computer is paired. Not: Paired Mac/PC is offline */
    public fun permissionsNeedPairing(language: AppLanguage): String = language.t("Pair a computer to sync and change default permissions.", "配对电脑后即可同步并修改默认权限。")
    /** In Settings › Versions, before any computer is paired. Not: No computer connected */
    public fun versionsNeedPairing(language: AppLanguage): String = language.t("Pair a computer to check Antigravity version compatibility.", "配对电脑后即可检查 Antigravity 版本兼容性。")
    /** Opens the QR scanner to pair a computer. Not: Scan QR Code, Pair via QR */
    public fun scanQrCode(language: AppLanguage): String = language.t("Scan QR code", "扫描二维码")
    public fun needYou(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count needs you" else "$count need you", "$count 项等你处理")
    public fun unread(count: Int, language: AppLanguage): String = language.t("$count unread", "$count 项未读")
    public fun running(count: Int, language: AppLanguage): String = language.t("$count running", "$count 项运行中")
    public fun searchBranches(count: Int, language: AppLanguage): String = language.t(if (count == 1) "Search $count branch" else "Search $count branches", "搜索 $count 个分支")
    public fun searchProjects(count: Int, language: AppLanguage): String = language.t(if (count == 1) "Search $count project" else "Search $count projects", "搜索 $count 个项目")
    public fun allBranches(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count branch" else "All $count branches", "共 $count 个分支")
    public fun more(count: Int, language: AppLanguage): String = language.t("$count more", "还有 $count 条")
    public fun morePinned(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count more pinned conversation" else "$count more pinned conversations", "还有 $count 条已置顶对话")
    public fun conversationsNeedYou(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count needs you" else "$count need you", "$count 条等你处理")
    public fun conversationsFailed(count: Int, language: AppLanguage): String = language.t("$count failed", "$count 条失败")
    public fun conversationsRunning(count: Int, language: AppLanguage): String = language.t("$count running", "$count 条运行中")
    public fun conversationsUnread(count: Int, language: AppLanguage): String = language.t("$count unread", "$count 条未读")
    public fun subagentsNeedApproval(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count subagent needs approval" else "$count subagents need approval", "$count 个子 Agent 需要确认")
    public fun addToMessage(count: Int, language: AppLanguage): String = language.t("Add $count to message", "添加 $count 项到消息")
    public fun finishedCount(count: Int, language: AppLanguage): String = language.t("$count done", "$count 项已完成")
    public fun moreLines(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count more line" else "$count more lines", "还有 $count 行")
    public fun words(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count word" else "$count words", "$count 字")
    public fun moreOnIPhone(count: Int, language: AppLanguage): String = language.t("$count more on iPhone", "iPhone 上还有 $count 条")
    public fun computersOffline(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count computer is offline" else "$count computers are offline", "$count 台电脑已离线")
    public fun waitingOffline(count: Int, language: AppLanguage): String = language.t("$count offline", "$count 项离线")
    public fun moreOffline(count: Int, language: AppLanguage): String = language.t("$count more offline", "还有 $count 个离线")
    public fun moreLater(count: Int, language: AppLanguage): String = language.t("$count more when connected again", "连上后还有 $count 项")
    public fun moreWaiting(count: Int, language: AppLanguage): String = language.t("$count more waiting", "还有 $count 个等待确认")
    public fun newMessages(count: Int, language: AppLanguage): String = language.t("$count new", "$count 条新消息")
    public fun commandsFailed(count: Int, language: AppLanguage): String = language.t("$count failed", "$count 个失败")
    public fun edits(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count edit" else "$count edits", "$count 处编辑")
    public fun filesChanged(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count file changed" else "$count files changed", "已更改 $count 个文件")
    public fun turns(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count turn" else "$count turns", "$count 轮")
    public fun sources(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count source" else "$count sources", "$count 个来源")
    public fun sourcesReady(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count source ready" else "$count sources ready", "$count 个来源已就绪")
    public fun webPages(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count web page" else "$count web pages", "$count 个网页")
    public fun selected(count: Int, language: AppLanguage): String = language.t("$count selected", "已选 $count 个")
    public fun newTurns(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count new turn" else "$count new turns", "$count 轮新对话")
    public fun questions(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count question" else "$count questions", "$count 个问题")
    public fun pickAnyOf(count: Int, language: AppLanguage): String = language.t("Pick any of $count", "$count 项中任选")
    public fun subagentsBlocked(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count subagent blocked" else "$count subagents blocked", "$count 个子 Agent 受阻")
    public fun pickOneOf(count: Int, language: AppLanguage): String = language.t("Pick one of $count", "$count 项中选一项")
    public fun steps(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count step" else "$count steps", "$count 步")
    public fun commands(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count command" else "$count commands", "$count 条命令")
    public fun filesRead(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count file read" else "$count files read", "读取 $count 个文件")
    public fun searches(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count search" else "$count searches", "$count 次搜索")
    public fun subagents(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count subagent" else "$count subagents", "$count 个子 Agent")
    public fun lines(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count line" else "$count lines", "$count 行")
    public fun columns(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count column" else "$count columns", "$count 列")
    public fun rows(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count row" else "$count rows", "$count 行")
    public fun slides(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count slide" else "$count slides", "$count 张")
    public fun images(count: Int, language: AppLanguage): String = language.t(if (count == 1) "$count image" else "$count images", "$count 张图片")
    /** Something failed. what: open the conversation · 打开对话. Not: Failed to, Unable to, Could not */
    public fun couldnt(what: String, language: AppLanguage): String = language.t("Couldn’t ${what}", "无法${spaced(what, before = true, after = false)}")
    /** The computer can’t be reached. what: its name. Not: Host offline */
    public fun isOffline(what: String, language: AppLanguage): String = language.t("${what} is offline", "${what} 已离线")
    /** A search without results. Not: No results */
    public fun noMatches(what: String, language: AppLanguage): String = language.t("No matches for “${what}”", "没有找到“${what}”")
    /** The second line when it is there but nothing came back. In an empty chat show the failed read with Retry. what: its name. Not: Host didn’t answer, Request timed out */
    public fun didntAnswer(what: String, language: AppLanguage): String = language.t("${what} didn’t answer.", "${what} 没有回应。")
    /** The second line when something came back that the app can’t use. what: its name. Not: HTTP 500, what the computer wrote */
    public fun answeredWithError(what: String, language: AppLanguage): String = language.t("${what} answered with an error.", "${what} 返回了错误。")
    /** The title when the computer said no to this phone. what: its name. Not: Host rejected access, 401, 403 */
    public fun refusedAccess(what: String, language: AppLanguage): String = language.t("${what} refused access", "${what} 拒绝了访问")
    /** The computer rejected this phone. what: its name. Not: Unauthorized, HTTP 401 */
    public fun signInAgain(what: String, language: AppLanguage): String = language.t("Sign in again on ${what}, then retry.", "请在 ${what} 上重新登录，然后重试。")
    /** Only read aloud, for grey bars and for a ring that stands alone. what: artifacts · 产物. Not: Loading… */
    public fun loading(what: String, language: AppLanguage): String = language.t("Loading ${what}", "正在加载${spaced(what, before = true, after = false)}")
    /** After why the branches didn’t load. what: the default branch. Not: Use {what} for now */
    public fun startOn(what: String, language: AppLanguage): String = language.t("You can start on ${what}.", "可以先从 ${what} 开始。")
    /** After Offline, when we know it. what: a time in a line with other words, 2h ago · 2 小时前. Not: Last online, Last active */
    public fun lastSeen(what: String, language: AppLanguage): String = language.t("Last seen ${what}", "${spaced(what, before = false, after = true)}在线")
    /** The toast after a tap that copies. what: Path · 路径. Not: Copied to clipboard */
    public fun copied(what: String, language: AppLanguage): String = language.t("${what} copied", "已复制${spaced(what, before = true, after = false)}")
    /** Under grey bars or a ring, after 2 s. In chat only while connecting. what: the computer’s name. Not: Loading, Please wait */
    public fun connectingTo(what: String, language: AppLanguage): String = language.t("Connecting to ${what}", "正在连接 ${what}")
    /** The question before a pairing link that was opened outside the app connects. what: the real address in the link, never the name it gives itself. Not: Pair with this host? */
    public fun connectToAddress(what: String, language: AppLanguage): String = language.t("Connect to ${what}?", "连接 ${what}？")
    /** The same with the name from the link, which anybody can write. what: that name. Not: Connect to {what}? */
    public fun linkAsksToConnectNamed(what: String, language: AppLanguage): String = language.t("A link you opened asks for this and calls the computer “${what}”. Your messages and files will go to that address.", "你打开的链接要求连接，并把这台电脑叫作“${what}”。连接后，你的消息和文件会发到这个地址。")
    /** The title where a list will be. what: automations · 自动化. Not: Nothing here · 暂无 */
    public fun noneYet(what: String, language: AppLanguage): String = language.t("No ${what} yet", "还没有${spaced(what, before = true, after = false)}")
    /** The computer doesn’t know a skill any more, under the message that asked for it. what: its name. Not: Unknown skill, Skill not found */
    public fun couldntFind(what: String, language: AppLanguage): String = language.t("Couldn’t find ${what}", "没有找到 ${what}")
    /** The ✕ of a chip, only read aloud. what: /automation. Not: Remove workflow, Tap to remove */
    public fun removeWhat(what: String, language: AppLanguage): String = language.t("Remove ${what}", "移除 ${what}")
    /** A chip, only read aloud. what: /automation. Not: Workflow */
    public fun command(what: String, language: AppLanguage): String = language.t("${what}, command", "${what}，命令")
    /** A chip, only read aloud. what: its name. Not: Workflow */
    public fun skill(what: String, language: AppLanguage): String = language.t("${what}, skill", "${what}，技能")
    /** A chip, only read aloud. what: its name. Not: Extension */
    public fun plugin(what: String, language: AppLanguage): String = language.t("${what}, plugin", "${what}，插件")
    /** A chip, only read aloud. what: its name. Not: Document */
    public fun file(what: String, language: AppLanguage): String = language.t("${what}, file", "${what}，文件")
    /** A chip, only read aloud. what: its name. Not: Directory */
    public fun folder(what: String, language: AppLanguage): String = language.t("${what}, folder", "${what}，文件夹")
    /** Only read aloud, for the project above the composer. what: its name, or No project · 无项目. Not: The name alone */
    public fun targetProject(what: String, language: AppLanguage): String = language.t("Project, ${what}", "项目，${what}")
    /** Only read aloud, for the computer above the composer. what: its name. Not: The name alone */
    public fun targetComputer(what: String, language: AppLanguage): String = language.t("Computer, ${what}", "电脑，${what}")
    /** What the agent thought, folded. what: how long, 12s · 12 秒. Not: Thinking took · 思考过程 */
    public fun thoughtFor(what: String, language: AppLanguage): String = language.t("Thought for ${what}", "思考了 ${what}")
    /** Over the box, while the computer of this conversation can’t be reached and the app tries again. what: its name. Not: Reconnecting to host */
    public fun reconnectingTo(what: String, language: AppLanguage): String = language.t("Reconnecting to ${what}", "正在重连 ${what}")
    /** Over a message that waits for its computer. what: its name. Not: Sends when host is back · 主机恢复连接后发送 */
    public fun sendsWhenBack(what: String, language: AppLanguage): String = language.t("Sends when ${what} is back", "${what} 恢复连接后发送")
    /** Pairing didn’t work, with why after it. what: its name. Not: Connection interrupted, Handshake failed */
    public fun couldntConnectTo(what: String, language: AppLanguage): String = language.t("Couldn’t connect to ${what}", "无法连接 ${what}")
    /** A request this app doesn’t know yet. what: the computer’s name. Not: Newer Antigravity Desktop schema */
    public fun onlyAnsweredOn(what: String, language: AppLanguage): String = language.t("This request can only be answered on ${what}", "这条请求只能在 ${what} 上回应")
    /** A step that failed without saying why. what: the computer’s name, or Cloud · 云端. Not: Internal error */
    public fun ranIntoProblem(what: String, language: AppLanguage): String = language.t("Antigravity ran into a problem on ${what}", "${what} 上的 Antigravity 出现了问题")
    /** The list of projects to pick from. what: the computer’s name. Not: 暂无仓库 */
    public fun noRepositoriesOn(what: String, language: AppLanguage): String = language.t("No repositories on ${what}", "${what} 上还没有仓库")
    /** The posts of one subagent. what: @ and its name. Not: 暂无涉及 … 的讨论记录 */
    public fun noPostsAbout(what: String, language: AppLanguage): String = language.t("No board posts mentioning ${what} yet", "还没有提到 ${what} 的讨论")
    /** What a turn took, on the Watch. what: 2m. Not: Finished in, Duration */
    public fun worked(what: String, language: AppLanguage): String = language.t("Worked ${what}", "工作了 ${what}")
    /** The step it is at. what: load test · 压测. Not: Executing */
    public fun runningWhat(what: String, language: AppLanguage): String = language.t("Running ${what}…", "正在运行${spaced(what, before = true, after = false)}…")
    /** Who hears it, while you speak. what: the conversation’s title. Not: Recipient, Target */
    public fun to(what: String, language: AppLanguage): String = language.t("To ${what}", "发给 ${what}")
    /** Where a new task runs, while you speak. what: the computer’s name. Not: Host */
    public fun on(what: String, language: AppLanguage): String = language.t("On ${what}", "在 ${what} 上")
    /** At the end of a conversation, behind Reconnecting to or is offline. what: 1h ago. Not: showing state as of last sync, Last update */
    public fun lastSyncedPart(what: String, language: AppLanguage): String = language.t("last synced ${what}", "上次同步 ${what}")
    /** The work line of a turn that hadn’t ended when the phone last heard of it. what: 36m. Not: Worked for */
    public fun workedSoFar(what: String, language: AppLanguage): String = language.t("Worked for ${what} so far", "已工作 ${what}")
    /** A tap on the grey Approve. what: the reason, MacBook Pro is offline, 2 computers are offline, No internet connection, Sign in needed. Not: Can’t approve, Try again later */
    public fun approveLater(what: String, language: AppLanguage): String = language.t("${what}. Approve when connected again.", "${what}，连上后再批准。")
    /** When the Watch last got something. what: 12m ago. Not: Updated */
    public fun lastSynced(what: String, language: AppLanguage): String = language.t("Last synced ${what}.", "上次同步：${what}。")
    /** The same as is offline, in the second line of a row. what: its name. Not: Host offline */
    public fun whatOffline(what: String, language: AppLanguage): String = language.t("${what} offline", "${what} 离线")
    /** A computer while the Watch can’t ask. what: 12m ago. Not: Last seen */
    public fun onlineAgo(what: String, language: AppLanguage): String = language.t("Online ${what}", "${spaced(what, before = false, after = true)}在线")
    /** What you did, in the conversation. what: the command. Not: Approved */
    public fun youAllowed(what: String, language: AppLanguage): String = language.t("You allowed ${what}", "你允许了 ${what}")
    /** What you did, in the conversation. what: the command. Not: Rejected */
    public fun youDenied(what: String, language: AppLanguage): String = language.t("You denied ${what}", "你拒绝了 ${what}")
    /** The question over a command on the Watch. what: the computer’s name. Not: Approve command, Allow execution */
    public fun runOn(what: String, language: AppLanguage): String = language.t("Run on ${what}?", "在 ${what} 上运行？")
    /** The question over a download. what: the file’s name. Not: Approve download */
    public fun allowDownload(what: String, language: AppLanguage): String = language.t("Allow downloading ${what}?", "允许下载 ${what}？")
    /** The question over what the agent does in the browser. what: the site. Not: Approve browser action */
    public fun allowBrowser(what: String, language: AppLanguage): String = language.t("Allow browser action on ${what}?", "允许在 ${what} 执行浏览器操作？")
    /** Between two numbers, 1 of 3. what: the second. Not: Step 1 / 3 */
    public fun outOf(what: String, language: AppLanguage): String = language.t(" of ${what}", "/${what}")
    /** How far the plan is. what: 1 of 3. Not: Step 1 of 3, Progress */
    public fun partDone(what: String, language: AppLanguage): String = language.t("${what} done", "已完成 ${what}")
    /** A turn that was ended. what: 12s. Not: Cancelled, Aborted */
    public fun stoppedAfter(what: String, language: AppLanguage): String = language.t("Stopped after ${what}", "工作 ${what} 后停止")
    /** A turn that ended with an error. what: 12s. Not: Error */
    public fun failedAfter(what: String, language: AppLanguage): String = language.t("Failed after ${what}", "工作 ${what} 后失败")
    /** The name of a pull request while its own isn’t known. what: #42. Not: PR, Merge request */
    public fun pullRequest(what: String, language: AppLanguage): String = language.t("Pull request ${what}", "拉取请求 ${what}")
    /** The menu, the sheet, its button. what: NotebookLM. Not: Export to, Send to */
    public fun syncTo(what: String, language: AppLanguage): String = language.t("Sync to ${what}", "同步到 ${what}")
    /** It is there and ready. what: the notebook. Not: Success, Completed */
    public fun syncedTo(what: String, language: AppLanguage): String = language.t("Synced to ${what}", "已同步到 ${what}")
    /** While the sources go there. what: the notebook. Not: Uploading, Pushing */
    public fun syncingTo(what: String, language: AppLanguage): String = language.t("Adding to ${what}", "正在添加到 ${what}")
    /** what: NotebookLM. Not: Launch, Go to */
    public fun openWhat(what: String, language: AppLanguage): String = language.t("Open ${what}", "打开 ${what}")
    /** what: NotebookLM. Not: Launch, View */
    public fun openIn(what: String, language: AppLanguage): String = language.t("Open in ${what}", "在 ${what} 中打开")
    /** While the agent writes. what: study notes · 学习笔记. Not: Generating, Processing */
    public fun distilling(what: String, language: AppLanguage): String = language.t("Distilling ${what}", "正在提炼${spaced(what, before = true, after = false)}")
    /** Under a notebook this phone hasn’t used. Google tells no more. what: Dec 3. Not: Updated */
    public fun createdOn(what: String, language: AppLanguage): String = language.t("Created ${what}", "创建于 ${what}")
    /** Under a notebook it has. what: 2h ago. Not: Last sync */
    public fun syncedAgo(what: String, language: AppLanguage): String = language.t("Synced ${what}", "${spaced(what, before = false, after = true)}同步过")
    /** Under the two ways. what: the computer. Not: Host offline */
    public fun distillNeeds(what: String, language: AppLanguage): String = language.t("${what} is offline. AI distill needs it.", "${what} 已离线，AI 提炼需要它。")
    /** Too many at once. It waits by itself. what: 15s. Not: Rate limit, Too many requests */
    public fun googleBusy(what: String, language: AppLanguage): String = language.t("Google is busy. Trying again in ${what}", "Google 正忙，${spaced(what, before = false, after = true)}后重试")
    /** The kind of a file, under its name. what: Word. Not: .docx */
    public fun whatDocument(what: String, language: AppLanguage): String = language.t("${what} document", "${what} 文档")
    /** A plugin the agent offers, as a card. what: its name. Not: Extension */
    public fun whatPlugin(what: String, language: AppLanguage): String = language.t("${what} plugin", "${what} 插件")
    /** The line under No plugins yet, No skills yet, No rules yet, No custom agents yet. what: the computer’s name. Not: The title alone */
    public fun addInAntigravity(what: String, language: AppLanguage): String = language.t("Add them in Antigravity on ${what}.", "请在 ${what} 的 Antigravity 中添加。")
    /** In Chinese a space stands between a Chinese word and a Latin letter or a number. */
    private fun spaced(what: String, before: Boolean, after: Boolean): String {
        fun isLatin(character: Char?) = character != null && character.code < 128 && character.isLetterOrDigit()
        return (if (before && isLatin(what.firstOrNull())) " " else "") + what + (if (after && isLatin(what.lastOrNull())) " " else "")
    }
    /** 7, 99+ */
    public fun short(count: Int): String = if (count > 99) "99+" else "$count"
}

/** Every time the app shows. Made when it is shown, from the time itself, so it never gets old. */
public object UeTime {
    public enum class Style {
        /** Alone at the right of a row: 5m */
        ROW,

        /** In a line with other words: 5m ago */
        LINE,

        /** For TalkBack: 5 minutes ago */
        VOICE,
    }

    /** A page that shows times makes them again this often while it is on the screen. */
    public const val EVERY_MS: Long = 60_000L

    /** Two clocks are never quite the same: up to this far ahead of the phone’s is now, more isn’t shown. */
    public const val AHEAD_MS: Long = 60_000L

    /** [ago] for a time that may be missing. `null`, so no text and no space for it, when there is none or it is in the future. */
    public fun agoOrNull(thenMs: Long?, nowMs: Long, utcOffsetSeconds: Int, language: AppLanguage, style: Style = Style.ROW): String? =
        if (thenMs != null && isKnown(thenMs, nowMs)) ago(thenMs, nowMs, utcOffsetSeconds, language, style) else null

    /** False for a time that is missing (`null`, 1970 or before) or in the future. */
    public fun isKnown(thenMs: Long?, nowMs: Long): Boolean =
        thenMs != null && thenMs > 0L && thenMs.floorDiv(1_000L) <= (nowMs + AHEAD_MS).floorDiv(1_000L)

    /** [utcOffsetSeconds] is the phone's own, at [nowMs]: `TimeZone.getDefault().getOffset(nowMs) / 1000`. */
    public fun ago(thenMs: Long, nowMs: Long, utcOffsetSeconds: Int, language: AppLanguage, style: Style = Style.ROW): String {
        val then = thenMs.floorDiv(1_000L)
        val now = nowMs.floorDiv(1_000L)
        val gone = (now - then).coerceAtLeast(0L)
        val dayThen = (then + utcOffsetSeconds).floorDiv(86_400L)
        val dayNow = (now + utcOffsetSeconds).floorDiv(86_400L)
        val days = (dayNow - dayThen).coerceAtLeast(0L)
        fun unit(n: Long, short: String, long: String, han: String): String {
            val english = when (style) {
                Style.ROW -> "$n$short"
                Style.LINE -> "$n$short ago"
                Style.VOICE -> "$n $long${if (n == 1L) "" else "s"} ago"
            }
            return language.t(english, "$n ${han}前")
        }
        return when {
            gone < 60L -> language.t(if (style == Style.ROW) "now" else "just now", "刚刚")
            gone < 3_600L -> unit(gone / 60L, "m", "minute", "分钟")
            days == 0L || gone < 43_200L -> unit(gone / 3_600L, "h", "hour", "小时")
            days == 1L -> language.t(if (style == Style.ROW) "Yesterday" else "yesterday", "昨天")
            days < 7L -> unit(days, "d", "day", "天")
            else -> {
                val (year, month, day) = civil(dayThen)
                val sameYear = year == civil(dayNow).first
                val name = (if (style == Style.VOICE) monthsFull else months)[month - 1]
                language.t(
                    if (sameYear) "$name $day" else "$name $day, $year",
                    if (sameYear) "${month}月${day}日" else "${year}年${month}月${day}日",
                )
            }
        }
    }

    /** While it runs: 0:42, 6:12, 1:04:09 */
    public fun clock(seconds: Long): String {
        val s = seconds.coerceAtLeast(0L)
        fun two(n: Long): String = n.toString().padStart(2, '0')
        return if (s >= 3_600L) "${s / 3_600L}:${two(s / 60L % 60L)}:${two(s % 60L)}" else "${s / 60L}:${two(s % 60L)}"
    }

    /** How long it took: 42s, 6m, 1h 4m. [Style.VOICE] says it in full: 1 hour 4 minutes */
    public fun took(seconds: Long, language: AppLanguage, style: Style = Style.ROW): String {
        fun unit(n: Long, short: String, long: String, han: String): String =
            language.t(if (style == Style.VOICE) "$n $long${if (n == 1L) "" else "s"}" else "$n$short", "$n $han")
        val s = seconds.coerceAtLeast(0L)
        if (s < 60L) return unit(s, "s", "second", "秒")
        val h = s / 3_600L
        val m = s / 60L % 60L
        val minutes = unit(m, "m", "minute", "分钟")
        if (h == 0L) return minutes
        val hours = unit(h, "h", "hour", "小时")
        return if (m == 0L) hours else "$hours $minutes"
    }

    /** [took] for milliseconds: whole seconds, at least one. `null` when nobody measured it. */
    public fun tookOrNull(milliseconds: Long?, language: AppLanguage, style: Style = Style.ROW): String? =
        milliseconds?.takeIf { it > 0L }?.let { took((it / 1_000L).coerceAtLeast(1L), language, style) }

    internal val months: List<String> = listOf("Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec")
    private val monthsFull = listOf(
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    )

    /** Year, month and day of a day counted from 1970-01-01. */
    internal fun civil(days: Long): Triple<Int, Int, Int> {
        val z = days + 719_468L
        val era = z.floorDiv(146_097L)
        val doe = z - era * 146_097L
        val yoe = (doe - doe / 1_460L + doe / 36_524L - doe / 146_096L) / 365L
        val doy = doe - (365L * yoe + yoe / 4L - yoe / 100L)
        val mp = (5L * doy + 2L) / 153L
        val month = if (mp < 10L) mp + 3L else mp - 9L
        val year = yoe + era * 400L + (if (month <= 2L) 1L else 0L)
        return Triple(year.toInt(), month.toInt(), (doy - (153L * mp + 2L) / 5L + 1L).toInt())
    }
}
