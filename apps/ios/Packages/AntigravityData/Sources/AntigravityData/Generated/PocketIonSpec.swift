// Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script.

import CoreGraphics
import Foundation

/// Sizes, colours, waits and motion. One use, one value. Pick by use, not by number.
public enum PocketIonSpec {
    public enum Distance {
        /// Screen edge to anything
        public static let edge: CGFloat = 16
        /// Edge of a box to what is in it, both sides
        public static let inset: CGFloat = 16
        /// Icon to its text
        public static let iconGap: CGFloat = 12
        /// Section title to its box, box to its note
        public static let underTitle: CGFloat = 8
        /// Between sections
        public static let section: CGFloat = 20
        /// Between things side by side
        public static let inline: CGFloat = 8
        /// Title to its second line
        public static let lines: CGFloat = 2
    }

    public enum Row {
        /// Room for a row’s icon
        public static let slot: CGFloat = 34
        /// Row, one line
        public static let one: CGFloat = 52
        /// Row, two lines
        public static let two: CGFloat = 60
        /// A permission and what it allows
        public static let permission: CGFloat = 70
        /// Height of the tinted badge in that room
        public static let badge: CGFloat = 28
        /// A conversation in the sidebar
        public static let conversation: CGFloat = 44
        /// The dot in front of a row’s second line
        public static let dot: CGFloat = 7
    }

    public enum NameStart {
        /// A name in the sidebar, under a section title
        public static let section: CGFloat = 16
        /// A project in the sidebar, and a name under it
        public static let project: CGFloat = 62
    }

    public enum Corner {
        /// A box
        public static let box: CGFloat = 22
        /// Between the rows of a box
        public static let between: CGFloat = 0
        /// Picture, code block, anywhere but in a reply
        public static let content: CGFloat = 12
        /// What stands in a reply: code, a file, a picture, what a turn made, the changed files
        public static let reply: CGFloat = 16
        /// Code in a sentence
        public static let inText: CGFloat = 5
        /// A sheet
        public static let sheet: CGFloat = 44
    }

    public enum Button {
        /// Full width, one per page
        public static let full: CGFloat = 50
        /// In a bar, a sheet’s header, on a page
        public static let bar: CGFloat = 44
        /// In a row or a card
        public static let row: CGFloat = 36
        /// Next to a list’s title, chips
        public static let chip: CGFloat = 32
    }

    public enum Bar {
        /// The bar with its buttons is at least as high as
        public static let height: CGFloat = 56
        /// From a button to the title
        public static let gap: CGFloat = 12
        /// From its buttons to the first thing on the page
        public static let under: CGFloat = 16
        /// Its title gets smaller, down to this many % of its size, before it is cut
        public static let titleLeast: CGFloat = 80
        /// From a text size of this many % on, its title goes under it. On iPhone these are the accessibility sizes
        public static let titleUnder: CGFloat = 165
        /// Under the bar its title has at most this many lines
        public static let titleLines: CGFloat = 3
        /// Under the bar a conversation’s name has at most this many lines
        public static let nameLines: CGFloat = 2
        /// Under the bar the second line has at most this many lines. On iPhone its size is limited instead
        public static let subtitleLines: CGFloat = 1
    }

    public enum Icon {
        /// In a line of text
        public static let inline: CGFloat = 13
        /// In a tinted badge
        public static let badge: CGFloat = 15
        /// In a row
        public static let row: CGFloat = 18
        /// In a bar, in the composer
        public static let bar: CGFloat = 20
        /// The badge on a page with nothing to show, how high
        public static let state: CGFloat = 28
    }

    public enum Ring {
        /// In a line of text
        public static let inline: CGFloat = 14
        /// In a button, in a row, at the end of a list
        public static let row: CGFloat = 16
        /// Alone on a page or in a box
        public static let alone: CGFloat = 22
    }

    public enum Tile {
        /// The mark on its tile: Home, one list or none
        public static let home: CGFloat = 52
        /// The top of the sidebar
        public static let sidebar: CGFloat = 30
        /// Welcome
        public static let welcome: CGFloat = 88
        /// About
        public static let about: CGFloat = 72
    }

    public enum Composer {
        /// One line
        public static let height: CGFloat = 50
        /// Its corner, with one line and with more
        public static let corner: CGFloat = 25
        /// Room for + and for send, stop and speak
        public static let button: CGFloat = 36
        /// The circle of send and stop in that room
        public static let circle: CGFloat = 36
        /// From that button to the sides and the bottom
        public static let inset: CGFloat = 7
    }

    public enum Changes {
        /// The changed files of a turn, opened: at most this high. Four rows and a half
        public static let list: CGFloat = 274
        /// The end of that list that is cut fades over
        public static let fade: CGFloat = 32
    }

    public enum Cards {
        /// Between the cards at the end of a turn. The first is 16 under the answer, the last 8 above the actions
        public static let between: CGFloat = 8
        /// The words beside a card’s button are at least this wide, more with larger text. Without that room the button goes under them
        public static let words: CGFloat = 144
    }

    public enum Suggestion {
        /// A row of the suggestions above the composer
        public static let row: CGFloat = 50
    }

    public enum Attached {
        /// What is handed over, above the text: how high, and a picture or a video how wide
        public static let tile: CGFloat = 56
        /// Pasted text, a quote, sound, a file from this phone: as wide as two pictures and the gap
        public static let card: CGFloat = 120
        /// The same from the text size largeText on. Then it is as high as its lines, and the pictures with it
        public static let cardLarge: CGFloat = 200
        /// The circle of its ✕, 4 inside the corner
        public static let remove: CGFloat = 20
        /// Room to touch it: up and into the gap, never over the next one
        public static let removeTouch: CGFloat = 36
        /// From the row to the text
        public static let under: CGFloat = 8
    }

    public enum Chip {
        /// Before the glyph of a file above the text. It is as high as Button.chip
        public static let before: CGFloat = 10
        /// Between glyph, name and ✕, and after the ✕
        public static let between: CGFloat = 6
        /// Its glyph, the only thing with a colour
        public static let glyph: CGFloat = 16
        /// Its ✕. The touch is 44, 48 on Android
        public static let remove: CGFloat = 13
        /// The room the ✕ stands in the middle of
        public static let removeRoom: CGFloat = 20
        /// The glyph of a name in the line of the text, in the composer and in a sent message. It grows with it
        public static let inMessage: CGFloat = 15
        /// From that glyph to the name
        public static let inMessageGap: CGFloat = 3
        /// The grey behind a name in the composer, how high. The line stays as high as the others
        public static let inBox: CGFloat = 20
        /// From its edge to what is in it
        public static let inBoxSide: CGFloat = 6
        /// Its corner
        public static let inBoxCorner: CGFloat = 10
    }

    public enum Top {
        /// Room on top of a conversation, the same in every state
        public static let place: CGFloat = 44
        /// Room at its end, for its computer, the same in every state. It ends 4 above the composer
        public static let end: CGFloat = 44
        /// What it says there about earlier messages
        public static let capsule: CGFloat = 30
        /// The ring there, alone or before the words
        public static let ring: CGFloat = 14
        /// The ring of a list that is pulled, with what is around it
        public static let refresh: CGFloat = 40
        /// That ring without what is around it, its line included. Android: Material’s
        public static let arc: CGFloat = 22
        /// Its line, while it is pulled and while it turns
        public static let line: CGFloat = 2.2
        /// The page rests this much lower while it refreshes
        public static let room: CGFloat = 60
    }

    public enum SignIn {
        /// The mark on the cover, its ring across
        public static let mark: CGFloat = 56
        /// The mark and its words sit this much above the middle
        public static let higher: CGFloat = 65
        /// From the mark to the words, from the words to a button
        public static let underMark: CGFloat = 20
        /// Between the two lines
        public static let words: CGFloat = 4
        /// Words to the sides of the screen
        public static let sides: CGFloat = 32
        /// The note and the code, from the bottom edge
        public static let bottom: CGFloat = 50
        /// Continue and Retry: the text and this on each side
        public static let buttonSides: CGFloat = 28
        /// The box the triangle is drawn in, when Google can’t be reached
        public static let warning: CGFloat = 40
        /// The app’s usual ring, under a mark that stands still
        public static let ring: CGFloat = 26
        /// The lock before the address. It grows with the text
        public static let lock: CGFloat = 11
        /// How far the page has loaded, under the bar
        public static let line: CGFloat = 2
    }

    public enum NewPage {
        /// The tile in the middle of a page nobody has written in yet. It doesn’t grow with the text
        public static let tile: CGFloat = 56
        /// Its corner
        public static let corner: CGFloat = 16
        /// What stands on it
        public static let glyph: CGFloat = 28
        /// From the tile to the title
        public static let underTile: CGFloat = 16
        /// From the title to the line under it
        public static let underTitle: CGFloat = 8
        /// The words are at most this wide
        public static let text: CGFloat = 310
        /// From the line to Retry
        public static let aboveButton: CGFloat = 16
        /// Between the two pills, and from them to the composer
        public static let pills: CGFloat = 8
    }

    public enum Computer {
        /// Its capsule in the bar of Home
        public static let height: CGFloat = 44
        /// Room for the dot or the ring
        public static let mark: CGFloat = 14
        /// The dot
        public static let dot: CGFloat = 8
    }

    public enum Scanner {
        /// What the camera sees, how high
        public static let picture: CGFloat = 300
        /// The same with text at 200 %
        public static let pictureLeast: CGFloat = 200
        /// The finder in it
        public static let finder: CGFloat = 200
        /// The finder’s line
        public static let finderLine: CGFloat = 4
        /// A row that says where the code is
        public static let step: CGFloat = 44
    }

    public enum Table {
        /// Above and below a cell
        public static let row: CGFloat = 10
        /// Between columns
        public static let column: CGFloat = 16
        /// Above a name that stands for several rows
        public static let nameAbove: CGFloat = 14
        /// From that name to its first row
        public static let nameBelow: CGFloat = 2
        /// Above and below a row with more than one line of its own: a list, or a text under its columns
        public static let item: CGFloat = 14
        /// Above a long text with its head, in such a row
        public static let toText: CGFloat = 6
    }

    public enum Sheet {
        /// The search field in its header
        public static let field: CGFloat = 44
        /// Header to what is under it
        public static let underHeader: CGFloat = 16
        /// Above what stays at the bottom
        public static let pinnedTop: CGFloat = 8
        /// Under what stays at the bottom
        public static let pinnedBottom: CGFloat = 16
        /// The list fades out above it over
        public static let pinnedFade: CGFloat = 28
        /// A grey section title while a list comes, its length
        public static let greyTitle: CGFloat = 92
        /// Tabs over its list: one track, on Android filter chips
        public static let tabs: CGFloat = 36
    }

    /// The only distances there are.
    public static let steps: [CGFloat] = [2, 4, 6, 8, 12, 16, 20, 24, 32]

    /// From here on a list or a row looks different
    public enum Limit {
        /// Pinned conversations in the sidebar, then “9 more”. One more than this shows all
        public static let pinned: Int = 5
        /// Text size in per cent from which a name in the sidebar has two lines, its time or its number a line of its own, and the model a line of its own in the composer. With larger text than usual the model has it as soon as it would be cut. On iPhone the accessibility sizes
        public static let largeText: Int = 150
        /// Grey rows while a list comes, each as high as the one it stands for
        public static let skeletonRows: Int = 5
        /// Lines of a toast
        public static let toastLines: Int = 2
        /// Lines of a toast in the accessibility text sizes, on Android from 150 %
        public static let toastLinesLargeText: Int = 3
        /// A long name on a chip is shortened in the middle and keeps at least this many characters
        public static let chipName: Int = 12
        /// Cards of what a turn made, above its changed files. Then “2 more”, which opens Artifacts
        public static let cards: Int = 3
        /// Lines a cell may need in a table that doesn’t fit, at 62 % of the width. A column with a longer one is long text and has the whole width
        public static let tableCell: Int = 2
        /// Lines of such a text before it is opened, then “Read more”. One more than this shows all
        public static let tableText: Int = 3
        /// The same in the accessibility text sizes, on Android from 150 %: as many words as before
        public static let tableTextLargeText: Int = 6
        /// Old: lines of chips above the text. It goes when what is handed over is one row in the apps, size.attached
        public static let chipLines: Int = 3
    }

    /// Grey bars, where a list will be. Heights in points, widths and opacity as shares of 1
    public enum Bars {
        /// The bar for a title, how high
        public static let title: CGFloat = 12
        /// The bar for a second line, how high
        public static let line: CGFloat = 10
        /// Between the two
        public static let gap: CGFloat = 8
        /// Ink at, in light
        public static let light: Double = 0.08
        /// Ink at, in dark
        public static let dark: Double = 0.1
        /// Rows with one line: how wide, of the room for the text
        public static let oneWidths: [CGFloat] = [0.24, 0.46, 0.58, 0.4, 0.66]
        /// Rows with two lines: the title. Then from the first again
        public static let titleWidths: [CGFloat] = [0.62, 0.48, 0.7]
        /// and its second line
        public static let lineWidths: [CGFloat] = [0.38, 0.52, 0.3]
    }

    /// 0xRRGGBB
    public enum Palette {
        /// The page
        public static let canvasLight: UInt32 = 0xF4F5F7
        public static let canvasDark: UInt32 = 0x08090A
        /// A box
        public static let cardLight: UInt32 = 0xFFFFFF
        public static let cardDark: UInt32 = 0x131416
        /// Your message
        public static let bubbleLight: UInt32 = 0xECEEF1
        public static let bubbleDark: UInt32 = 0x18191B
        /// A field, a chip
        public static let wellLight: UInt32 = 0xEEF0F3
        public static let wellDark: UInt32 = 0x1D1E20
        /// Code
        public static let codeLight: UInt32 = 0xF6F7F9
        public static let codeDark: UInt32 = 0x0B0C0E
        /// Titles, reading
        public static let inkLight: UInt32 = 0x0C0D10
        public static let inkDark: UInt32 = 0xF4F5F6
        /// Long text
        public static let bodyLight: UInt32 = 0x2A2C31
        public static let bodyDark: UInt32 = 0xD4D6DA
        /// Second line, section title
        public static let secondaryLight: UInt32 = 0x55585F
        public static let secondaryDark: UInt32 = 0x8B8D93
        /// Placeholder, arrow, disabled
        public static let mutedLight: UInt32 = 0x686B72
        public static let mutedDark: UInt32 = 0x808288
        /// A button that can’t be used now, with a hairline round it. What is on it is muted
        public static let offLight: UInt32 = 0xEBECEE
        public static let offDark: UInt32 = 0x141516
        /// Opens something, the cursor, progress
        public static let blueLight: UInt32 = 0x255CE6
        public static let blueTextLight: UInt32 = 0x255CE6
        public static let blueDark: UInt32 = 0x8EB4FF
        public static let blueTextDark: UInt32 = 0x8EB4FF
        /// Needs you
        public static let amberLight: UInt32 = 0xC27A0E
        public static let amberTextLight: UInt32 = 0x8F5600
        public static let amberDark: UInt32 = 0xF2B866
        public static let amberTextDark: UInt32 = 0xF2B866
        /// Unread, online, added
        public static let emeraldLight: UInt32 = 0x198754
        public static let emeraldTextLight: UInt32 = 0x157347
        public static let emeraldDark: UInt32 = 0x6FD8A6
        public static let emeraldTextDark: UInt32 = 0x6FD8A6
        /// Failed, deletes
        public static let coralLight: UInt32 = 0xCF372E
        public static let coralTextLight: UInt32 = 0xC2352C
        public static let coralDark: UInt32 = 0xF07167
        public static let coralTextDark: UInt32 = 0xF48A81
    }

    /// Seconds
    public enum Wait {
        /// It answers the finger. The press shows. Nothing else moves.
        public static let press: Double = 0.1
        /// Quicker than this: show nothing. Then grey bars for a page, a ring for one thing. Content that is there stays.
        public static let show: Double = 0.3
        /// Say what is going on. In words, with the name of the computer: Connecting to MacBook Pro.
        public static let say: Double = 2
        /// Offer a way out. Cancel, or Retry. Leaving the page never stops the work.
        public static let wayOut: Double = 10
        /// A ring that shows stays this long. So it never flickers.
        public static let hold: Double = 0.5
        /// A sheet has come up. Only now is what it shows asked for again, so that nothing in it changes on the way.
        public static let settle: Double = 0.45
        /// The last key, when the phone has what is searched. The list changes.
        public static let typingHere: Double = 0.12
        /// The last key, when the computer has to be asked. It is asked.
        public static let typing: Double = 0.25
        /// A tap on what can’t be used now has said why. It says so again only after this, or when the reason is another one. VoiceOver and TalkBack say it every time.
        public static let hintAgain: Double = 30
    }

    /// Milliseconds a toast stays
    public enum Toast {
        public static let plain: UInt64 = 2000
        public static let withAction: UInt64 = 3000
        public static let notice: UInt64 = 6000
    }

    /// What a finger on it does
    public enum Press {
        /// A button
        public static let buttonScale: CGFloat = 0.97
        public static let buttonOpacity: Double = 0.88
        /// A row, a box
        public static let rowScale: CGFloat = 1
        public static let rowOpacity: Double = 0.88
    }

    /// The brand mark: a ring with a gap at the top right, >_ in it, and in the gap a dot for what needs a look
    public enum Mark {
        /// The square all of these are measured in
        public static let grid: CGFloat = 24
        /// The ring and the prompt
        public static let line: CGFloat = 2.2
        /// The same on the Watch, where it is small and on black
        public static let watchLine: CGFloat = 2.3
        /// The ring, around the middle of the square
        public static let radius: CGFloat = 8.2
        /// Where the ring starts, in degrees from the right, clockwise
        public static let start: CGFloat = -25
        /// How far it goes; what is left is the gap for the dot
        public static let sweep: CGFloat = 305
        /// The dot, across. No edge around it
        public static let dot: CGFloat = 3.8
        /// Its middle, from the left
        public static let dotX: CGFloat = 17.05
        /// Its middle, from the top
        public static let dotY: CGFloat = 5.54
    }

    /// What moves, and how. Seconds, points, shares of 1 and degrees.
    public enum Motion {
        public enum Spring {
            /// A button goes in and out
            public static let pressResponse: Double = 0.2
            public static let pressDamping: Double = 1
            /// Something opens in its place
            public static let openResponse: Double = 0.32
            public static let openDamping: Double = 0.9
            /// It closes again
            public static let closeResponse: Double = 0.24
            public static let closeDamping: Double = 1
            /// The composer grows by a line
            public static let composerResponse: Double = 0.25
            public static let composerDamping: Double = 1
            /// Home’s greeting and its lists move to their other place
            public static let greetingResponse: Double = 0.4
            public static let greetingDamping: Double = 1
            /// A capsule gets wider or narrower
            public static let widthResponse: Double = 0.32
            public static let widthDamping: Double = 0.9
            /// Home comes from 90 % to its size
            public static let homeResponse: Double = 0.6
            public static let homeDamping: Double = 0.8
            /// An icon lands in its row
            public static let iconResponse: Double = 0.36
            public static let iconDamping: Double = 0.55
            /// The dot lights up in the island
            public static let dotResponse: Double = 0.35
            public static let dotDamping: Double = 0.5
        }

        /// Cubic curves: x1, y1, x2, y2
        public enum Curve {
            /// The ring goes round once
            public static let turn: [Double] = [0.65, 0, 0.35, 1]
            /// The ring opens
            public static let widen: [Double] = [0.4, 0.2, 0.25, 1]
            /// It turns on while it opens
            public static let away: [Double] = [0.2, 0.6, 0.2, 1]
            /// The ring of the mark on Home finds its place
            public static let settle: [Double] = [0.2, 0.6, 0.1, 1]
        }

        public enum Base {
            /// What was grey bars becomes content. Also everything under Reduce Motion
            public static let fade: Double = 0.2
            /// A toast and suggestions come up by
            public static let rise: CGFloat = 8
        }

        public enum Ring {
            /// The ring of something that works goes round once, at an even pace
            public static let turn: Double = 1
        }

        public enum Word {
            /// The old word goes up by, the new one comes from below by
            public static let rise: CGFloat = 6
            /// The old one fades out
            public static let leave: Double = 0.12
            /// The new one starts
            public static let after: Double = 0.06
            /// The new one fades in
            public static let enter: Double = 0.2
        }

        public enum Greeting {
            /// Getting small: the logo and the big line fade
            public static let out: Double = 0.1
            /// and this much after that began the rest starts to move
            public static let moveAfter: Double = 0.06
            /// Getting large: this much after the rest began to move they come back
            public static let inAfter: Double = 0.2
            /// in
            public static let `in`: Double = 0.2
            /// The logo’s size when it isn’t there
            public static let scale: CGFloat = 0.9
        }

        public enum Computer {
            /// The dot from one colour to the next
            public static let colour: Double = 0.3
            /// The same when the computer is gone
            public static let colourLost: Double = 0.2
            /// The dot becomes a ring
            public static let dotToRing: Double = 0.2
            /// The arc grows to a full circle and turns green
            public static let ringGrow: Double = 0.22
            /// Then it shrinks into the dot
            public static let ringShrink: Double = 0.18
            /// The halo breathes in
            public static let haloIn: Double = 0.9
            /// The halo breathes out
            public static let haloOut: Double = 0.9
            /// It closes from where it is
            public static let haloClose: Double = 0.25
            /// The halo across, at its largest
            public static let halo: CGFloat = 24
            /// Its size at its smallest
            public static let haloScale: CGFloat = 0.6
            /// Its opacity at its smallest
            public static let haloLow: CGFloat = 0.25
            /// Its opacity at its largest
            public static let haloHigh: CGFloat = 0.95
            /// Breaths, at least
            public static let haloLeast: Int = 1
            /// Breaths, at most. After that only the word stays
            public static let haloMost: Int = 10
            /// Its size when it comes and when it has closed
            public static let haloAway: CGFloat = 0.4
            /// Its light is even up to this part of the way out
            public static let haloInner: CGFloat = 0.3
            /// as strong as
            public static let haloInnerLight: CGFloat = 0.6
            /// and at this part of the way
            public static let haloMiddle: CGFloat = 0.55
            /// as strong as
            public static let haloMiddleLight: CGFloat = 0.34
            /// The line of the ring
            public static let ringLine: CGFloat = 1.8
            /// How much of it is drawn while it turns
            public static let ringArc: CGFloat = 0.28
            /// One round of the ring
            public static let ringRound: Double = 1
            /// The dot grows to, as the ring comes
            public static let dotAway: CGFloat = 1.5
            /// The dot comes back from, as the ring shrinks
            public static let dotBack: CGFloat = 1.2
        }

        public enum Launch {
            /// The ring comes off, if the stored data is there
            public static let go: Double = 0.3
            /// It comes off in any case
            public static let latest: Double = 0.8
            /// One more round while it waits
            public static let round: Double = 0.9
            /// iPhone: the ring starts to move, while the system’s own picture fades out over it
            public static let ringAfter: Double = 0.08
            /// The first round ends this much after go
            public static let turnAfter: Double = 0.06
            /// The mark is pressed
            public static let press: Double = 0.24
            /// to
            public static let pressScale: CGFloat = 0.9
            /// The ring opens to past the corners
            public static let widen: Double = 0.7
            /// and turns on by
            public static let turnMore: Double = 200
            /// It ends this far past a corner
            public static let beyond: CGFloat = 24
            /// Its line ends at
            public static let line: CGFloat = 1.5
            /// and gets thinner with the radius, to the power of
            public static let lineThins: Double = 0.8
            /// Inside, Home is clear up to this part of the ring
            public static let holeClear: CGFloat = 0.84
            /// The same when phone and app differ in light and dark
            public static let holeClearOther: CGFloat = 0.975
            /// The launch colour inside the ring starts to fade, from go
            public static let colourFrom: Double = 0.16
            /// and is gone
            public static let colourTo: Double = 0.32
            /// The prompt gets small and fades, from go
            public static let promptOut: Double = 0.12
            /// to
            public static let promptScale: CGFloat = 0.4
            /// Android: the disc behind the mark gets small and fades, from go
            public static let discOut: Double = 0.17
            /// to
            public static let discScale: CGFloat = 0.55
            /// The words fade, from go
            public static let wordsOut: Double = 0.14
            /// Home starts to grow, from go
            public static let homeAfter: Double = 0.1
            /// from
            public static let homeScale: CGFloat = 0.9
            /// The ring of the mark on Home starts to turn, from go
            public static let badgeAfter: Double = 0.1
            /// and takes
            public static let badge: Double = 0.8
            /// A dot that goes round on the ring, across
            public static let ion: CGFloat = 8
            /// Dots at most
            public static let ionMost: Int = 4
            /// The computer’s dot starts to grow
            public static let ionFrom: Double = 0.04
            /// and is there
            public static let ionTo: Double = 0.18
            /// The others grow, from go
            public static let ionIn: Double = 0.11
            /// The dot of the first row starts this far round the ring from its gap
            public static let ionFirst: Double = 120
            /// of the second row
            public static let ionSecond: Double = 60
            /// of the third row
            public static let ionThird: Double = 180
            /// A dot gets slower on its way: what is left of the time, to the power of
            public static let ionSlows: Double = 1.6
            /// A dot that has landed swells once, to
            public static let swell: CGFloat = 1.5
            /// in
            public static let swellTime: Double = 0.26
            /// An icon that lands springs up from
            public static let iconScale: CGFloat = 0.35
            /// Home and all its marks stand still, from go
            public static let done: Double = 1
            /// Opened on another page, or Reduce Motion: the launch screen fades
            public static let fade: Double = 0.2
        }

        public enum Composer {
            /// Send stays where it is while nothing can be sent, this strong
            public static let blocked: CGFloat = 0.42
        }

        public enum SignIn {
            /// The cover comes and goes
            public static let cover: Double = 0.2
            /// The ring of the mark, one round
            public static let round: Double = 0.9
            /// Then it says Still opening
            public static let still: Double = 5
            /// On the relay page without cookies: show the page
            public static let stuck: Double = 3
            /// Signed in and not through: Continue
            public static let button: Double = 6
        }

        public enum Island {
            /// The old ring, dot and right side fade out
            public static let leave: Double = 0.12
            /// Pieces of the new ring
            public static let pieces: Int = 24
            /// Each reaches into the next by
            public static let overlap: Double = 0.6
            /// Each is thinner than the ring by this many pixels
            public static let thinner: CGFloat = 1.2
            /// From one piece to the next
            public static let step: Double = 0.03
            /// One piece fades in
            public static let piece: Double = 0.16
            /// The whole ring comes over them
            public static let whole: Double = 0.8
            /// and fades in
            public static let wholeIn: Double = 0.2
            /// The dot and the right side come
            public static let dot: Double = 0.84
            /// The dot from
            public static let dotScale: CGFloat = 0.2
            /// The right side fades in
            public static let rightIn: Double = 0.2
            /// All of it
            public static let all: Double = 1.2
        }
    }
}

/// What a conversation says about itself, the same in lists, the mark, the island, widgets, the Watch and notifications.
public enum PocketIonConversationState: String, CaseIterable, Sendable {
    case needsYou
    case running
    case failed
    case unread
    case read
    case notConnected

    /// Same names as the accent slots of the design system.
    public enum Accent: String, CaseIterable, Sendable {
        case amber
        case coral
        case emerald
    }

    /// The first that is true. Not connected takes the place of needs you and running only: the others can't get old.
    public static func of(needsYou: Bool, running: Bool, failed: Bool, unread: Bool, connected: Bool = true) -> Self {
        if needsYou || running { return connected ? (needsYou ? .needsYou : .running) : .notConnected }
        return failed ? .failed : unread ? .unread : .read
    }

    /// The dot on the mark and in a list, the word, the count. nil: no dot, no colour.
    public var accent: Accent? {
        switch self {
        case .needsYou: return .amber
        case .running: return nil
        case .failed: return .coral
        case .unread: return .emerald
        case .read: return nil
        case .notConnected: return nil
        }
    }

    /// What it says. nil: nothing, or for running the step it is at.
    public func word(_ language: AppLanguage) -> String? {
        switch self {
        case .needsYou: return language.t("Needs approval", "需要确认")
        case .running: return nil
        case .failed: return language.t("Failed", "失败")
        case .unread: return language.t("New reply", "新回复")
        case .read: return nil
        case .notConnected: return language.t("Not live", "未实时同步")
        }
    }

    /// What VoiceOver says.
    public func voice(_ language: AppLanguage) -> String? {
        switch self {
        case .needsYou: return language.t("Needs approval", "需要确认")
        case .running: return language.t("Running", "运行中")
        case .failed: return language.t("Failed", "失败")
        case .unread: return language.t("Unread", "未读")
        case .read: return nil
        case .notConnected: return language.t("Not live", "未实时同步")
        }
    }
}

/// Words that are the same everywhere. A new sentence takes its nouns from docs/ue/STANDARD.md.
public enum PocketIonWords {
    /// The button that does it again. Not: Try again
    public static func retry(_ language: AppLanguage) -> String { language.t("Retry", "重试") }
    /// Lets the agent do this one thing. Not: Accept, Yes
    public static func allow(_ language: AppLanguage) -> String { language.t("Allow", "允许") }
    /// Lets it do all that waits in the list. Not: Allow all
    public static func approveAll(_ language: AppLanguage) -> String { language.t("Approve all", "全部批准") }
    /// Doesn’t let it. Not: Reject, Decline
    public static func deny(_ language: AppLanguage) -> String { language.t("Deny", "拒绝") }
    /// Ends what runs. Not: Cancel, Abort
    public static func stop(_ language: AppLanguage) -> String { language.t("Stop", "停止") }
    /// Closes, nothing has changed. Not: Dismiss, Never mind
    public static func cancel(_ language: AppLanguage) -> String { language.t("Cancel", "取消") }
    /// Closes, what you changed is kept. Not: OK, Finish
    public static func done(_ language: AppLanguage) -> String { language.t("Done", "完成") }
    /// Said by VoiceOver and TalkBack for ×, never shown. Not: Dismiss
    public static func close(_ language: AppLanguage) -> String { language.t("Close", "关闭") }
    /// Gone everywhere, for good. Not: Remove, Erase
    public static func delete(_ language: AppLanguage) -> String { language.t("Delete", "删除") }
    /// Gone from this app, still there on the computer. Not: Delete
    public static func remove(_ language: AppLanguage) -> String { language.t("Remove", "移除") }
    /// A file goes back to what it was before. For a conversation: 回退. Not: Undo, Discard, Reset
    public static func revert(_ language: AppLanguage) -> String { language.t("Revert", "还原") }
    /// Takes back what you just did. Not: Restore
    public static func undo(_ language: AppLanguage) -> String { language.t("Undo", "撤销") }
    /// The computer can be reached. Not: Connected
    public static func online(_ language: AppLanguage) -> String { language.t("Online", "在线") }
    /// It can’t. Not: Disconnected, Unavailable
    public static func offline(_ language: AppLanguage) -> String { language.t("Offline", "离线") }
    /// Reached, getting what is new, including the first messages, for more than 2 s. Not: Loading, Refreshing
    public static func syncing(_ language: AppLanguage) -> String { language.t("Syncing", "正在同步") }
    /// Behind for 10 s, and the last check failed. Not: Sync delayed, Degraded, Stale
    public static func delayed(_ language: AppLanguage) -> String { language.t("Delayed", "同步延迟") }
    /// Read aloud while the ring turns for the first time. Not: Loading
    public static func connecting(_ language: AppLanguage) -> String { language.t("Connecting", "正在连接") }
    /// It was there a moment ago, the app tries again. Not: Connecting again
    public static func reconnecting(_ language: AppLanguage) -> String { language.t("Reconnecting", "正在重连") }
    /// A list of conversations that has none. Not: No recent chats
    public static func noConversations(_ language: AppLanguage) -> String { language.t("No conversations yet", "还没有对话") }
    /// A conversation that belongs to none. Not: No Project, Outside of project
    public static func noProject(_ language: AppLanguage) -> String { language.t("No project", "无项目") }
    /// Makes one, pinned under the list. Not: New Project…
    public static func newProject(_ language: AppLanguage) -> String { language.t("New project", "新建项目") }
    /// The next conversation gets its own checkout. Not: Create worktree
    public static func newWorktree(_ language: AppLanguage) -> String { language.t("New worktree", "新建 Worktree") }
    /// What runs on your computers, over their projects. Not: Desktop
    public static func local(_ language: AppLanguage) -> String { language.t("Local", "本地") }
    /// Empties the search field: the button under “No matches for …”, and read aloud for the one in the field. Not: Reset, Clear
    public static func clearSearch(_ language: AppLanguage) -> String { language.t("Clear search", "清除搜索") }
    /// The button under a computer that can’t be reached. Not: Connect again, Retry
    public static func reconnect(_ language: AppLanguage) -> String { language.t("Reconnect", "重新连接") }
    /// An artifact that waits for you to read it, in amber. Not: Draft ready, Review needed
    public static func needsReview(_ language: AppLanguage) -> String { language.t("Needs review", "待审查") }
    /// Where a pull request is, in emerald. Waits to be merged. Not: Active, In review · 已打开
    public static func prOpen(_ language: AppLanguage) -> String { language.t("Open", "已提交") }
    /// A document that waits for your word, and a pull request that isn’t ready, in grey. Not: WIP
    public static func draft(_ language: AppLanguage) -> String { language.t("Draft", "草稿") }
    /// The same, in violet. Not: Landed · 已合并
    public static func prMerged(_ language: AppLanguage) -> String { language.t("Merged", "已合入") }
    /// The same, in coral. It was not merged. Not: Rejected, Declined
    public static func prClosed(_ language: AppLanguage) -> String { language.t("Closed", "已关闭") }
    /// The field of Search. Not: Search
    public static func searchEverything(_ language: AppLanguage) -> String { language.t("Search conversations & projects", "搜索对话与项目") }
    /// Under “No matches for …”, in Search. Not: Try another word
    public static func searchLooksAt(_ language: AppLanguage) -> String { language.t("Search looks at titles and project names.", "只搜索标题和项目名。") }
    /// The field of Branch, while nobody has counted them. Not: Search
    public static func searchBranchNames(_ language: AppLanguage) -> String { language.t("Search branches", "搜索分支") }
    /// The field of Project, while there is none. Not: Search 0 projects
    public static func searchProjectNames(_ language: AppLanguage) -> String { language.t("Search projects", "搜索项目") }
    /// Under a branch that another worktree has checked out, before its path. Not: Checked out elsewhere, Unavailable
    public static func inAnotherWorktree(_ language: AppLanguage) -> String { language.t("In another worktree", "在另一个 worktree 中") }
    /// Under New worktree. Not: Creates an isolated workspace
    public static func keepsCheckout(_ language: AppLanguage) -> String { language.t("Keeps your checkout untouched", "保持当前工作区不变") }
    /// Under the models. Not: Applies to this session · 本会话
    public static func modelFromNextMessage(_ language: AppLanguage) -> String { language.t("Applies from your next message, in this conversation.", "从这个对话的下一条消息开始生效。") }
    /// Over the models, while no computer has sent its own list. Not: Default catalog
    public static func defaultModels(_ language: AppLanguage) -> String { language.t("Showing the default list · Connect a computer and tap Refresh to see your models", "当前为默认列表 · 连接电脑后点击刷新以同步账号模型") }
    /// The second button of a model that isn’t in your plan. Not: Refresh
    public static func alreadySubscribed(_ language: AppLanguage) -> String { language.t("Already subscribed? Refresh models", "已购买？刷新模型列表") }
    /// The title over what waits for you: on Home, in its sheet, in Background tasks. Not: Waiting, Pending approvals · 待你处理
    public static func needsYou(_ language: AppLanguage) -> String { language.t("Needs you", "需要确认") }
    /// The title over which Antigravity and which PocketIon go together, when nothing has to be updated. Not: Version compatibility
    public static func versions(_ language: AppLanguage) -> String { language.t("Versions", "版本") }
    /// The title over what is new in a version of this app that can be had. Not: Update Available, New version
    public static func updateAvailable(_ language: AppLanguage) -> String { language.t("Update available", "发现新版本") }
    /// The title over where this app can be rated. Not: Rate us
    public static func enjoying(_ language: AppLanguage) -> String { language.t("Enjoying PocketIon?", "喜欢 PocketIon 吗？") }
    /// The title over the permissions of a conversation in Cloud. Not: Remote Permissions
    public static func cloudPermissions(_ language: AppLanguage) -> String { language.t("Cloud permissions", "云端权限") }
    /// Under the permissions of one conversation. Not: Applies to this conversation
    public static func permissionHere(_ language: AppLanguage) -> String { language.t("This conversation only. Default for new conversations: Settings › Permissions.", "只对当前对话生效。新对话的默认值在「设置 › 权限」。") }
    /// Under the permissions new conversations start with. Not: The default for this computer
    public static func permissionDefault(_ language: AppLanguage) -> String { language.t("Default for new conversations. Syncs with Settings › Permissions.", "新对话的默认值，与「设置 › 权限」同步。") }
    /// The same for Cloud. Not: Remote
    public static func permissionCloudDefault(_ language: AppLanguage) -> String { language.t("Default for new Cloud conversations. Syncs with Settings › Permissions.", "新云端对话的默认值，与「设置 › 权限」同步。") }
    /// After each of these three. In Chinese with the names that the rows have. Not: Auto 仅限本机
    public static func autoIsLocal(_ language: AppLanguage) -> String { language.t("Auto is local-only: Cloud offers Request Review or Turbo.", "「自动」只在你自己的电脑上可用：云端提供「请求审核」或「极速」。") }
    /// In amber in place of the note, while Turbo is on for one conversation. Not: 
    public static func turboHere(_ language: AppLanguage) -> String { language.t("Turbo skips command confirmations for this conversation only. The settings on your computer stay unchanged.", "「极速」只跳过当前对话的命令确认，电脑上的设置不变。") }
    /// The same while Turbo is what new conversations start with. Not: 
    public static func turboDefault(_ language: AppLanguage) -> String { language.t("Turbo skips command confirmations everywhere on this computer.", "「极速」会跳过这台电脑上的所有命令确认。") }
    /// The same for Cloud. Not: 
    public static func turboCloudDefault(_ language: AppLanguage) -> String { language.t("Turbo skips command confirmations for new Cloud conversations.", "「极速」会跳过新云端对话的所有命令确认。") }
    /// The computer refused another permission. With Retry. Not: What the computer wrote, Failed to sync
    public static func couldntSavePermissions(_ language: AppLanguage) -> String { language.t("Couldn’t save the permissions on the computer.", "无法把权限保存到电脑上。") }
    /// Another permission was picked while the computer can’t be reached. Not: Paired Mac/PC is offline
    public static func permissionsNeedComputer(_ language: AppLanguage) -> String { language.t("Your computer is offline. Connect it to change the permissions.", "电脑已离线，连接后才能修改权限。") }
    /// The phone itself has no network. In place of the name. Not: No internet, Offline
    public static func noNetwork(_ language: AppLanguage) -> String { language.t("No Network", "无网络") }
    /// The computer is there, but the sign-in for it has ended. Not: Session expired, Unauthorized
    public static func signInNeeded(_ language: AppLanguage) -> String { language.t("Sign in needed", "需要重新登录") }
    /// What a tap on “9 more” does, read aloud. Not: Expand, Load more
    public static func showAll(_ language: AppLanguage) -> String { language.t("Show them all", "全部显示") }
    /// The name of the computer in the cloud, and what runs without one of yours. Not: Antigravity Cloud, Remote, VM
    public static func cloud(_ language: AppLanguage) -> String { language.t("Cloud", "云端") }
    /// Alone, in a list or as a title: a computer whose name isn’t known. Not: Desktop, This Mac/PC, Host
    public static func thisComputer(_ language: AppLanguage) -> String { language.t("This computer", "这台电脑") }
    /// In a sentence about a computer without a name. Inside the sentence without its capital. Not: The computer, The host
    public static func theComputer(_ language: AppLanguage) -> String { language.t("Your computer", "你的电脑") }
    /// The choice that shows every computer. Not: All hosts
    public static func allComputers(_ language: AppLanguage) -> String { language.t("All computers", "全部电脑") }
    /// The computer is reached through Google, and the sign-in on this phone ran out. Not: Sign in again on the computer
    public static func googleSignInExpired(_ language: AppLanguage) -> String { language.t("Your Google sign-in has expired. Sign in again, then retry.", "Google 登录已过期。请重新登录，然后重试。") }
    /// Under the path in Choose folder, when the Antigravity on the computer is too old to list folders. Not: This computer can’t show its folders yet
    public static func cantBrowseFolders(_ language: AppLanguage) -> String { language.t("This version of Antigravity can’t browse folders. Enter a path above.", "这个版本的 Antigravity 暂不支持浏览文件夹，请在上方输入路径。") }
    /// The Antigravity on the computer is too old for it. Not: Needs PC update
    public static func needsUpdate(_ language: AppLanguage) -> String { language.t("Needs an update", "需要更新") }
    /// Shows how to update Antigravity or this app. In the title it stands before the name of what is behind: Update Antigravity, and under it the computer; Update PocketIon. Not: Update PC, Upgrade · 更新电脑端
    public static func update(_ language: AppLanguage) -> String { language.t("Update", "更新") }
    /// The one button under that sentence. Not: Retry, Sign in with Google Again
    public static func signInToGoogle(_ language: AppLanguage) -> String { language.t("Sign in to Google", "重新登录 Google") }
    /// Only read aloud, for a row that can’t be picked. Its second line says why. Not: Disabled
    public static func notAvailable(_ language: AppLanguage) -> String { language.t("Not available", "不可用") }
    /// Puts a message back into the box. Not: Modify, Re-edit
    public static func edit(_ language: AppLanguage) -> String { language.t("Edit", "编辑") }
    /// Only read aloud: the button you tapped is at it, the ring says it to the eye. Not: Loading, Processing, Please wait
    public static func working(_ language: AppLanguage) -> String { language.t("Working", "正在处理") }
    /// On top of a conversation, the button that gets more. Not: Load earlier messages
    public static func earlierMessages(_ language: AppLanguage) -> String { language.t("Earlier messages", "更早消息") }
    /// On top of a conversation, while they come, for more than 2 s. Not: Loading earlier messages
    public static func gettingEarlier(_ language: AppLanguage) -> String { language.t("Getting earlier messages", "正在获取更早消息") }
    /// On top of a conversation after 10 s with stored messages and a delayed read. Keep Retry available while online. Not: Slow network
    public static func slowConnection(_ language: AppLanguage) -> String { language.t("Slow connection", "网络较慢") }
    /// On top of a conversation, when they didn’t come. With Retry. Not: Retry loading earlier messages
    public static func couldntLoadEarlier(_ language: AppLanguage) -> String { language.t("Couldn’t load earlier messages", "无法加载更早消息") }
    /// On top of a conversation, while its computer can’t be reached and the phone has no more. Plain, nothing to tap. Not: Offline, Load failed
    public static func earlierNotHere(_ language: AppLanguage) -> String { language.t("Earlier messages aren’t on this phone", "更早的消息不在这部手机上") }
    /// On top of a conversation, between two lines, when nothing is older. Not: Reached earliest message
    public static func beginning(_ language: AppLanguage) -> String { language.t("Beginning", "最早的消息") }
    /// Only read aloud, for the ring of a list that was pulled. Not: Loading
    public static func refreshing(_ language: AppLanguage) -> String { language.t("Refreshing", "正在刷新") }
    /// Only read aloud, for the ring of a list while the finger pulls it. Not: Release to refresh
    public static func pullToRefresh(_ language: AppLanguage) -> String { language.t("Pull to refresh", "下拉刷新") }
    /// A list that was pulled got nothing. With Retry. Not: Refresh failed
    public static func couldntRefresh(_ language: AppLanguage) -> String { language.t("Couldn’t refresh", "无法刷新") }
    /// The bar over an automation that wasn’t sent yet. Not: New Automation, Create automation
    public static func newAutomation(_ language: AppLanguage) -> String { language.t("New automation", "新建自动化") }
    /// The title over the form of an automation, and the button that opens it. Not: Edit Automation
    public static func editAutomation(_ language: AppLanguage) -> String { language.t("Edit automation", "编辑自动化") }
    /// Starts an automation without waiting for its time. Not: Run Now, Trigger
    public static func runNow(_ language: AppLanguage) -> String { language.t("Run now", "立即运行") }
    /// When an automation runs. Not: Timing, Cron · 定时计划
    public static func schedule(_ language: AppLanguage) -> String { language.t("Schedule", "时间安排") }
    /// An automation that waits for something to happen instead of a time. Not: Always On, Event-driven · 持续运行
    public static func alwaysOn(_ language: AppLanguage) -> String { language.t("Always on", "常驻运行") }
    /// The bar over a conversation that wasn’t sent yet. Not: New chat, New session
    public static func newConversation(_ language: AppLanguage) -> String { language.t("New conversation", "新建对话") }
    /// The middle of a new automation. Not: Create Automation with Prompt
    public static func whatToRun(_ language: AppLanguage) -> String { language.t("Say what should run, and when", "说说要做什么、什么时候做") }
    /// The line under it. Not: Review or edit the prompt below, then tap Send
    public static func agentSetsItUp(_ language: AppLanguage) -> String { language.t("The agent sets up the schedule with you.", "Agent 会和你一起定好计划。") }
    /// The middle of a new conversation, without a line under it. Not: Conversation Ready
    public static func whatToBuild(_ language: AppLanguage) -> String { language.t("What should we build?", "要做点什么？") }
    /// The title when the phone itself has no internet. Not: Offline, You are offline
    public static func noInternet(_ language: AppLanguage) -> String { language.t("No internet connection", "无网络连接") }
    /// The computer can’t be reached and there is no other one. Not: Cannot send
    public static func sendWhenItIsBack(_ language: AppLanguage) -> String { language.t("Your text is kept. Send it when the computer is back.", "文字会保留。等电脑恢复后发送。") }
    /// The same with another computer to pick. Not: Switch to an online device below to continue
    public static func sendWhenItIsBackOrPick(_ language: AppLanguage) -> String { language.t("Your text is kept. Send it when the computer is back, or pick another one below.", "文字会保留。等电脑恢复后发送，或在下方换一台。") }
    /// Under No internet connection. Not: Connect to the internet before sending
    public static func sendWhenOnline(_ language: AppLanguage) -> String { language.t("Your text is kept. Send it when you are back online.", "文字会保留，联网后再发送。") }
    /// Only read aloud, for what a tap on the project above the composer does. Not: Select project
    public static func pickAnotherProject(_ language: AppLanguage) -> String { language.t("Pick another project", "换一个项目") }
    /// Only read aloud, for what a tap on the computer above the composer does. Not: Target Device, Switch host
    public static func pickAnotherComputer(_ language: AppLanguage) -> String { language.t("Pick another computer", "换一台电脑") }
    /// The Watch’s pill for a new task. Held, it records. Not: New task, Dictate
    public static func holdToSpeak(_ language: AppLanguage) -> String { language.t("Hold to speak", "按住说话") }
    /// The same in a conversation. Not: Reply by voice
    public static func holdToReply(_ language: AppLanguage) -> String { language.t("Hold to reply", "按住回复") }
    /// The same on a question. Not: Dictate your answer
    public static func holdToAnswer(_ language: AppLanguage) -> String { language.t("Hold to answer", "按住回答") }
    /// The same pill on a Watch too small for the sentence. Not: Voice
    public static func speak(_ language: AppLanguage) -> String { language.t("Speak", "说话") }
    /// The name of the page while you speak, and of its row until it has a title. Not: New conversation
    public static func newTask(_ language: AppLanguage) -> String { language.t("New task", "新任务") }
    /// The name of the page while you speak to a conversation. Not: Respond
    public static func reply(_ language: AppLanguage) -> String { language.t("Reply", "回复") }
    /// The name of the page while you answer a question. Not: Respond
    public static func answer(_ language: AppLanguage) -> String { language.t("Answer", "回答") }
    /// Who an answer goes to, after To. Not: question
    public static func theQuestion(_ language: AppLanguage) -> String { language.t("the question", "这个问题") }
    /// While the finger is on the pill. Not: Recording, Listening
    public static func releaseToSend(_ language: AppLanguage) -> String { language.t("Release to send", "松开发送") }
    /// The line under it. Not: Drag away to cancel
    public static func slideOffToCancel(_ language: AppLanguage) -> String { language.t("Slide off to cancel.", "滑出取消。") }
    /// While the finger is off the pill. Not: Cancelled
    public static func releaseToCancel(_ language: AppLanguage) -> String { language.t("Release to cancel", "松开取消") }
    /// The line under it. Not: Drag back to continue
    public static func slideBackToGoOn(_ language: AppLanguage) -> String { language.t("Slide back to go on.", "滑回继续。") }
    /// After a tap on the pill: hands free, until the next tap. Not: Stop
    public static func tapToSend(_ language: AppLanguage) -> String { language.t("Tap to send", "轻点发送") }
    /// The line under it. Not: Listening
    public static func takeYourTime(_ language: AppLanguage) -> String { language.t("Take your time.", "慢慢说。") }
    /// iPhone has the recording and writes it down. Not: Processing, Thinking
    public static func transcribing(_ language: AppLanguage) -> String { language.t("Transcribing…", "正在转写…") }
    /// The computer has the task and hasn’t begun. Not: Sending
    public static func starting(_ language: AppLanguage) -> String { language.t("Starting…", "正在启动…") }
    /// iPhone heard no words. Not: No speech detected, Transcription failed
    public static func didntCatchThat(_ language: AppLanguage) -> String { language.t("Didn’t catch that", "没听清") }
    /// A message from the Watch that didn’t arrive. With Send again. Not: Failed to send
    public static func notSent(_ language: AppLanguage) -> String { language.t("Not sent", "未发送") }
    /// Next to Not sent. Not: Retry, Try again
    public static func sendAgain(_ language: AppLanguage) -> String { language.t("Send again", "重新发送") }
    /// A message that waits. With what it waits for, in the sidebar alone at the right. Not: Pending
    public static func queued(_ language: AppLanguage) -> String { language.t("Queued", "已排队") }
    /// It is on its way. Not: Submitting
    public static func sending(_ language: AppLanguage) -> String { language.t("Sending", "正在发送") }
    /// What a queued message waits for, after Queued. Not: Waiting for iPhone
    public static func forIPhone(_ language: AppLanguage) -> String { language.t("for iPhone", "等待 iPhone") }
    /// The Watch doesn’t reach the iPhone. In place of the name. Not: iPhone not connected, Disconnected
    public static func noIPhone(_ language: AppLanguage) -> String { language.t("No iPhone", "无 iPhone") }
    /// What the Watch shows is from before. With how long ago. Not: Stale, Offline copy
    public static func cached(_ language: AppLanguage) -> String { language.t("Cached", "缓存") }
    /// The Watch’s page to pick one. Not: Devices, Hosts
    public static func computers(_ language: AppLanguage) -> String { language.t("Computers", "电脑") }
    /// Cloud, while the Watch can’t ask. Not: Online
    public static func cloudAlwaysOn(_ language: AppLanguage) -> String { language.t("Always on", "始终在线") }
    /// A computer while the iPhone has no network. Not: Unreachable, Offline
    public static func cantReach(_ language: AppLanguage) -> String { language.t("Can’t reach", "无法连接") }
    /// The Watch asks the iPhone again. Not: Refresh
    public static func syncNow(_ language: AppLanguage) -> String { language.t("Sync now", "立即同步") }
    /// The Watch has nothing yet. Heading. Not: Connecting to iPhone
    public static func waitingForIPhone(_ language: AppLanguage) -> String { language.t("Waiting for iPhone", "等待 iPhone") }
    /// The line under it. Not: Launch the app on your phone
    public static func openIPhoneToSync(_ language: AppLanguage) -> String { language.t("Open PocketIon on iPhone to sync.", "在 iPhone 上打开 PocketIon 以同步。") }
    /// No computer and no sign-in yet. Heading. Not: Not signed in
    public static func signInOnIPhone(_ language: AppLanguage) -> String { language.t("Sign in on iPhone", "在 iPhone 上登录") }
    /// The line under it. Not: Pair a host
    public static func openIPhoneToSignIn(_ language: AppLanguage) -> String { language.t("Open PocketIon on iPhone to sign in or pair.", "在 iPhone 上打开 PocketIon 登录或配对。") }
    /// In place of the name, before the first sync. Not: No data
    public static func notSynced(_ language: AppLanguage) -> String { language.t("Not synced", "未同步") }
    /// In place of the name, without a computer. Not: No host
    public static func notPaired(_ language: AppLanguage) -> String { language.t("Not paired", "未配对") }
    /// Home on the Watch when nothing runs or waits. Heading. Not: No sessions, Empty
    public static func noActiveAgents(_ language: AppLanguage) -> String { language.t("No active agents", "没有活跃的 Agent") }
    /// The line under it. Not: Tap Speak
    public static func startOneByVoice(_ language: AppLanguage) -> String { language.t("Start one by voice.", "用语音开始一个。") }
    /// The Watch doesn’t reach the iPhone, on Computers. Not: iPhone not connected
    public static func bringIPhoneNearby(_ language: AppLanguage) -> String { language.t("Bring iPhone nearby.", "把 iPhone 拿近一点。") }
    /// The iPhone has no network, on Computers. Not: Check your connection
    public static func connectIPhone(_ language: AppLanguage) -> String { language.t("Connect iPhone to Wi-Fi or cellular.", "让 iPhone 连上 Wi-Fi 或蜂窝网络。") }
    /// Over a locked Hold to allow. Not: Unavailable
    public static func needsIPhoneToApprove(_ language: AppLanguage) -> String { language.t("Needs iPhone to approve", "需要 iPhone 才能允许") }
    /// Over a locked Hold to answer. Not: Unavailable
    public static func needsIPhoneToAnswer(_ language: AppLanguage) -> String { language.t("Needs iPhone to answer", "需要 iPhone 才能回答") }
    /// Over a locked button. Not: Offline
    public static func iPhoneNoNetwork(_ language: AppLanguage) -> String { language.t("iPhone has no network", "iPhone 无网络") }
    /// The Watch allows only what is held. Not: Allow, Tap to approve
    public static func holdToAllow(_ language: AppLanguage) -> String { language.t("Hold to allow", "按住允许") }
    /// The question over a command. Not: Approve command
    public static func runThisCommand(_ language: AppLanguage) -> String { language.t("Run this command?", "运行此命令？") }
    /// The question over a file. Not: Approve file access
    public static func allowPath(_ language: AppLanguage) -> String { language.t("Allow access to this path?", "允许访问此路径？") }
    /// The question over a folder. Not: Approve folder access
    public static func allowFolder(_ language: AppLanguage) -> String { language.t("Allow access to this folder?", "允许访问此文件夹？") }
    /// The question over a page the agent wants to read. Not: Approve request
    public static func allowWebPage(_ language: AppLanguage) -> String { language.t("Allow fetching this URL?", "允许读取此网页？") }
    /// The question over what goes to a running command. Not: Approve input
    public static func allowInput(_ language: AppLanguage) -> String { language.t("Allow sending terminal input?", "允许发送终端输入？") }
    /// The question over a tool. Not: Approve tool call
    public static func allowTool(_ language: AppLanguage) -> String { language.t("Allow this MCP tool?", "允许使用此 MCP 工具？") }
    /// The question over files that leave the computer. Not: Approve upload
    public static func allowUpload(_ language: AppLanguage) -> String { language.t("Allow uploading files?", "允许上传文件？") }
    /// The question over a workflow. Not: Approve workflow
    public static func allowWorkflow(_ language: AppLanguage) -> String { language.t("Allow running workflow script?", "允许运行动态工作流脚本？") }
    /// The question over a deployment. Not: Approve deployment
    public static func allowDeployment(_ language: AppLanguage) -> String { language.t("Allow this deployment?", "允许执行部署？") }
    /// The question over what an extension does. Not: Approve extension
    public static func allowExtension(_ language: AppLanguage) -> String { language.t("Allow extension action?", "允许执行扩展操作？") }
    /// A row that waits, where the computer’s name stands behind it. Not: Approve command
    public static func approve(_ language: AppLanguage) -> String { language.t("Approve", "需要确认") }
    /// The agent asks something. Not: Input needed
    public static func question(_ language: AppLanguage) -> String { language.t("Question", "问题") }
    /// The agent waits for a word on its plan. Not: Plan review
    public static func planToReview(_ language: AppLanguage) -> String { language.t("Plan to review", "待审阅的计划") }
    /// A question after the answer. Not: Resolved
    public static func answered(_ language: AppLanguage) -> String { language.t("Answered", "已回答") }
    /// The answer the agent would take. Not: Default
    public static func recommended(_ language: AppLanguage) -> String { language.t("Recommended", "推荐") }
    /// The agent works and hasn’t said on what. Not: Running, Thinking
    public static func agentWorking(_ language: AppLanguage) -> String { language.t("Working…", "正在工作…") }
    /// At the end of the last line of a long text in a table. Opens it where it is. Not: More, Expand, Show all
    public static func readMore(_ language: AppLanguage) -> String { language.t("Read more", "全文") }
    /// Under that text when it is open. Not: Less, Collapse, Show less
    public static func readLess(_ language: AppLanguage) -> String { language.t("Read less", "收起") }
    /// The rest of a long answer. Not: Show more, Read more
    public static func fullReply(_ language: AppLanguage) -> String { language.t("Full reply", "完整回复") }
    /// Opens it there. Not: Open on phone, Continue on iPhone
    public static func onIPhone(_ language: AppLanguage) -> String { language.t("On iPhone", "在 iPhone 上看") }
    /// The same pill on a Watch too small for the sentence. Not: Phone
    public static func onIPhoneShort(_ language: AppLanguage) -> String { language.t("On iPhone", "去 iPhone") }
    /// Where the Watch can’t show it. Not: Not supported
    public static func onIPhoneOrMac(_ language: AppLanguage) -> String { language.t("On iPhone or Mac", "在 iPhone 或 Mac 上看") }
    /// The name of the page before its title is there. Not: Chat, Session
    public static func conversation(_ language: AppLanguage) -> String { language.t("Conversation", "对话") }
    /// The iPhone doesn’t have it. Heading. Not: Session unavailable
    public static func cantShowThis(_ language: AppLanguage) -> String { language.t("Can’t show this one", "无法显示这个对话") }
    /// The line under it, with Retry. Not: Something went wrong
    public static func openIPhoneThenRetry(_ language: AppLanguage) -> String { language.t("Open PocketIon on iPhone, then try again.", "在 iPhone 上打开 PocketIon，然后重试。") }
    /// What was asked for didn’t come. With Retry. Not: Failed to load
    public static func couldntLoad(_ language: AppLanguage) -> String { language.t("Couldn’t load", "无法加载") }
    /// Code in an answer, before it is opened. Not: Snippet
    public static func codeBlock(_ language: AppLanguage) -> String { language.t("Code block", "代码块") }
    /// A question the iPhone can’t answer either. Not: Unsupported
    public static func onlyOnComputer(_ language: AppLanguage) -> String { language.t("This one can only be answered on your computer.", "这个只能在电脑上回答。") }
    /// Over the system’s dictation, without an iPhone. Not: Dictate a prompt
    public static func sayWhat(_ language: AppLanguage) -> String { language.t("Say what the agent should do.", "说说要让 Agent 做什么。") }
    /// PocketIon may not record. Not: Permission denied
    public static func microphoneOff(_ language: AppLanguage) -> String { language.t("Microphone is off", "麦克风已关闭") }
    /// The line under it. Not: Grant access
    public static func turnOnMicrophone(_ language: AppLanguage) -> String { language.t("Turn it on in the Watch’s Settings.", "在手表的“设置”中打开。") }
    /// The iPhone may not write it down. Not: Not authorized
    public static func speechOffOnIPhone(_ language: AppLanguage) -> String { language.t("Speech is off on iPhone", "iPhone 未开启语音识别") }
    /// The iPhone was restarted and not unlocked since. Not: Unlock your paired iPhone
    public static func unlockIPhoneOnce(_ language: AppLanguage) -> String { language.t("Unlock iPhone once to reconnect.", "解锁一次 iPhone 即可重新连接。") }
    /// The button that sends what was said or typed. Not: Submit
    public static func send(_ language: AppLanguage) -> String { language.t("Send", "发送") }
    /// The button that goes back one page. Not: Return
    public static func back(_ language: AppLanguage) -> String { language.t("Back", "返回") }
    /// What VoiceOver says for the mic on the Watch’s Home. Not: Speak, new voice task
    public static func newTaskByVoice(_ language: AppLanguage) -> String { language.t("New task by voice", "用语音新建任务") }
    /// What VoiceOver says for the mic in a conversation on the Watch. Not: Dictate
    public static func replyByVoice(_ language: AppLanguage) -> String { language.t("Reply by voice", "用语音回复") }
    /// A recording that waits and has no words yet. Not: Audio
    public static func voiceMessage(_ language: AppLanguage) -> String { language.t("Voice message", "语音消息") }
    /// The Watch’s microphone didn’t start. Not: Recording failed
    public static func couldntRecord(_ language: AppLanguage) -> String { language.t("Couldn’t record", "无法录音") }
    /// The system’s dictation didn’t come up, without an iPhone. Not: Dictation unavailable
    public static func couldntDictate(_ language: AppLanguage) -> String { language.t("Couldn’t open dictation", "无法打开听写") }
    /// What VoiceOver adds to Hold to allow. Not: Long press
    public static func doubleTapAndHold(_ language: AppLanguage) -> String { language.t("Double-tap and hold", "双击并按住") }
    /// The computer has the Allow. Not: Approved
    public static func allowed(_ language: AppLanguage) -> String { language.t("Allowed", "已允许") }
    /// The computer has the Deny. Not: Rejected
    public static func denied(_ language: AppLanguage) -> String { language.t("Denied", "已拒绝") }
    /// A command that isn’t wholly readable on the Watch. Not: Open on iPhone to approve
    public static func approveOnIPhone(_ language: AppLanguage) -> String { language.t("Approve it on iPhone", "在 iPhone 上允许") }
    /// The Watch is locked or not on the wrist. Not: Wrist not verified
    public static func unlockWatch(_ language: AppLanguage) -> String { language.t("Unlock your Watch to allow", "解锁手表后才能允许") }
    /// The complication opened an approval that is gone. Not: No pending approvals
    public static func nothingToApprove(_ language: AppLanguage) -> String { language.t("Nothing to approve", "没有需要确认的操作") }
    /// What a command can do that has no way back. Not: Destructive, High risk
    public static func deletesFiles(_ language: AppLanguage) -> String { language.t("Deletes files", "删除文件") }
    /// The same: git reset --hard, git push --force. Not: Dangerous
    public static func destructiveGit(_ language: AppLanguage) -> String { language.t("Destructive Git action", "破坏性 Git 操作") }
    /// The same: sudo, chmod. Not: Root access
    public static func elevatedPrivileges(_ language: AppLanguage) -> String { language.t("Elevated privileges", "高权限操作") }
    /// An Allow, a Deny or an answer that came after another one. Not: Request is no longer pending
    public static func alreadyAnswered(_ language: AppLanguage) -> String { language.t("Already answered", "已处理") }
    /// Said out loud after the name of where it went. Not: Dispatched
    public static func sent(_ language: AppLanguage) -> String { language.t("Sent", "已发送") }
    /// The switch at the end of Computers. On, the Watch says what was sent and which conversation is done. Not: Voice feedback, Mute
    public static func speakStatus(_ language: AppLanguage) -> String { language.t("Speak status", "朗读状态") }
    /// It may have arrived, and nobody knows yet. Not: Unconfirmed, Checking
    public static func notConfirmed(_ language: AppLanguage) -> String { language.t("Sent, not confirmed yet", "已发送，尚未确认") }
    /// A conversation on the Watch before its first message. Not: Empty, Nothing here
    public static func noMessages(_ language: AppLanguage) -> String { language.t("No messages yet", "还没有消息") }
    /// The Watch has no more and doesn’t reach the iPhone. Not: Load failed
    public static func earlierNeedIPhone(_ language: AppLanguage) -> String { language.t("Earlier ones need iPhone", "更早的消息需要 iPhone") }
    /// A turn that was ended and that nobody timed. Not: Cancelled, Aborted
    public static func stopped(_ language: AppLanguage) -> String { language.t("Stopped", "已停止") }
    /// What a long message of your own is, on its card. Not: Message
    public static func text(_ language: AppLanguage) -> String { language.t("Text", "文本") }
    /// The kind of a file, under its name. Not: Webpage, .html
    public static func htmlPage(_ language: AppLanguage) -> String { language.t("HTML page", "HTML 网页") }
    /// The same. Not: Jupyter, .ipynb
    public static func notebook(_ language: AppLanguage) -> String { language.t("Notebook", "笔记本") }
    /// The same. Not: Picture, PNG
    public static func image(_ language: AppLanguage) -> String { language.t("Image", "图片") }
    /// The same. Not: Movie, MP4
    public static func video(_ language: AppLanguage) -> String { language.t("Video", "视频") }
    /// The same. Not: Sound, MP3
    public static func audio(_ language: AppLanguage) -> String { language.t("Audio", "音频") }
    /// A page that runs, with its site under it. Not: URL, Link
    public static func preview(_ language: AppLanguage) -> String { language.t("Preview", "预览") }
    /// The plan of the agent, as a card on the Watch. Not: implementation_plan.md
    public static func planFile(_ language: AppLanguage) -> String { language.t("Plan", "计划") }
    /// The same on the phone: its card in a conversation, its page. Not: Implementation Plan, implementation_plan.md
    public static func implementationPlan(_ language: AppLanguage) -> String { language.t("Implementation plan", "实施计划") }
    /// What the agent says it did, as a card. Not: walkthrough.md
    public static func walkthroughFile(_ language: AppLanguage) -> String { language.t("Walkthrough", "变更说明") }
    /// Opens the card it stands on: a page, a document, a link. Not: View, Launch, Preview · 查看
    public static func open(_ language: AppLanguage) -> String { language.t("Open", "打开") }
    /// The plan is fine, the agent starts on it. Antigravity’s own word, on the plan’s card and on its page. Not: Approve plan, Continue · 批准计划, 继续
    public static func proceed(_ language: AppLanguage) -> String { language.t("Proceed", "开始执行") }
    /// Under the plan’s name after that. Not: Approved · 已批准
    public static func proceeded(_ language: AppLanguage) -> String { language.t("Proceeded", "已开始执行") }
    /// Title of the review page, opened from one turn. Not: Conversation changes, Turn diff
    public static func turnChanges(_ language: AppLanguage) -> String { language.t("Changes in this turn", "这一轮的改动") }
    /// Google’s name for the app, in one place. Since July 2026 Google says Gemini Notebook. Not: Google NotebookLM
    public static func notebookApp(_ language: AppLanguage) -> String { language.t("NotebookLM", "NotebookLM") }
    /// The one button before the first sync. Not: Sign in with Google, Authorize
    public static func connectGoogle(_ language: AppLanguage) -> String { language.t("Connect Google", "连接 Google 账号") }
    /// The title over it. Not: Link account
    public static func connectGoogleTitle(_ language: AppLanguage) -> String { language.t("Connect your Google account", "连接你的 Google 账号") }
    /// The line under it. Not: Get started
    public static func connectGoogleWhy(_ language: AppLanguage) -> String { language.t("Once. After that a conversation becomes notes in your notebook.", "只需一次。之后就能把对话变成笔记本里的笔记。") }
    /// What Google is asked for. Not: Permissions, Scopes
    public static func onlyNotebooks(_ language: AppLanguage) -> String { language.t("Only your notebooks", "只涉及你的笔记本") }
    /// The line under it. Not: Read and write access
    public static func onlyNotebooksWhy(_ language: AppLanguage) -> String { language.t("PocketIon can see them and add to them. Nothing else in your account.", "PocketIon 可以查看并添加内容，碰不到账号里的其他东西。") }
    /// Where the token is. Not: Encrypted token
    public static func signInStaysHere(_ language: AppLanguage) -> String { language.t("The sign-in stays on this phone", "登录信息只保存在这部手机上") }
    /// The line under it. Not: Zero servers
    public static func signInStaysHereWhy(_ language: AppLanguage) -> String { language.t("It goes to Google and nowhere else.", "只会发给 Google，不经过其他服务器。") }
    /// Said before the sign-in, so nobody fails there. Not: Consumer account
    public static func personalAccount(_ language: AppLanguage) -> String { language.t("A personal account", "需要个人账号") }
    /// The line under it. Not: Workspace not supported
    public static func personalAccountWhy(_ language: AppLanguage) -> String { language.t("Google doesn’t let work and school accounts in yet.", "Google 暂不支持工作和学校账号。") }
    /// Under the button, because the next page is Google’s and says the new name. Not: formerly
    public static func notebookRenamed(_ language: AppLanguage) -> String { language.t("NotebookLM is now called Gemini Notebook.", "NotebookLM 现已更名为 Gemini Notebook。") }
    /// The way without an account. Not: Export PDF
    public static func sharePdfInstead(_ language: AppLanguage) -> String { language.t("Share as PDF instead", "改为分享 PDF") }
    /// The title over the four. Not: Output type
    public static func syncFormat(_ language: AppLanguage) -> String { language.t("Format", "格式") }
    /// The first format, picked the first time. Not: Notes, Study guide
    public static func studyNotes(_ language: AppLanguage) -> String { language.t("Study notes", "学习笔记") }
    /// Under Format while it is picked, and in the menu. Not: For flashcards and quizzes
    public static func studyNotesWhy(_ language: AppLanguage) -> String { language.t("Glossary, deep dive, Q&A", "术语表、深入讲解、问答") }
    /// The second. Not: TL;DR
    public static func summaryFormat(_ language: AppLanguage) -> String { language.t("Summary", "精炼总结") }
    /// The same for it. Not: Short version
    public static func summaryWhy(_ language: AppLanguage) -> String { language.t("The gist, on one page", "一页纸的要点") }
    /// The third. Not: Doc, Reference
    public static func documentFormat(_ language: AppLanguage) -> String { language.t("Document", "技术文档") }
    /// The same for it. Not: Timeless
    public static func documentWhy(_ language: AppLanguage) -> String { language.t("A reference for later", "留作以后参考") }
    /// The fourth. Not: Article
    public static func blogPost(_ language: AppLanguage) -> String { language.t("Blog post", "博客文章") }
    /// The same for it. Not: Narrative
    public static func blogPostWhy(_ language: AppLanguage) -> String { language.t("For readers who weren’t there", "写给没参与的人看") }
    /// Over the four formats the agent writes. Not: AI mode, Smart
    public static func aiDistill(_ language: AppLanguage) -> String { language.t("AI distill", "AI 提炼") }
    /// Under the card, while one of the four is picked. Not: Best quality
    public static func aiDistillWhy(_ language: AppLanguage) -> String { language.t("Your agent writes it in about a minute. Uses quota.", "由 Agent 撰写，约一分钟，会消耗额度。") }
    /// The last format: the phone takes out the noise, no agent. Not: Raw, Fast mode
    public static func quickClean(_ language: AppLanguage) -> String { language.t("Quick clean", "直接清洗") }
    /// The same as under the others. Not: 0 tokens
    public static func quickCleanWhy(_ language: AppLanguage) -> String { language.t("At once, nothing rewritten", "立即完成，不改写") }
    /// The title over what goes in. Not: Content, Scope
    public static func include(_ language: AppLanguage) -> String { language.t("Include", "包含内容") }
    /// The first row. Off when an artifact was opened. Not: Chat, Session · 当前会话
    public static func thisConversation(_ language: AppLanguage) -> String { language.t("This conversation", "当前对话") }
    /// Under This conversation, after its turns. Not: Noise filtered
    public static func toolOutputLeftOut(_ language: AppLanguage) -> String { language.t("Tool output left out", "不含工具输出") }
    /// The addresses in it, each a source. Not: Primary URLs, References
    public static func webLinks(_ language: AppLanguage) -> String { language.t("Web links", "网页链接") }
    /// Goes all the way, without a stop. Not: Start, Submit
    public static func distillAndSync(_ language: AppLanguage) -> String { language.t("Distill & sync", "整理并同步") }
    /// The same button while Preview every time is on: it stops there. Not: Next, Continue
    public static func distillAndPreview(_ language: AppLanguage) -> String { language.t("Distill & preview", "整理并预览") }
    /// On until you turn it off. Not: Skip preview, Don’t show again
    public static func previewEveryTime(_ language: AppLanguage) -> String { language.t("Preview every time", "每次都先预览") }
    /// Under Preview. Not: Review draft, Edit mode
    public static func tapToEdit(_ language: AppLanguage) -> String { language.t("Tap the text to edit", "点文字即可修改") }
    /// Read aloud: the first button over the keyboard. It shows what the block is. Not: Style, Format
    public static func turnInto(_ language: AppLanguage) -> String { language.t("Turn into", "转换为") }
    /// A kind of block. Not: Title, H1
    public static func heading(_ language: AppLanguage) -> String { language.t("Heading", "标题") }
    /// The same. Not: Unordered list
    public static func bulletedList(_ language: AppLanguage) -> String { language.t("Bulleted list", "项目列表") }
    /// The same. Not: Ordered list
    public static func numberedList(_ language: AppLanguage) -> String { language.t("Numbered list", "编号列表") }
    /// The same. Not: To-do list, Tasks
    public static func checklist(_ language: AppLanguage) -> String { language.t("Checklist", "清单") }
    /// Read aloud, over the keyboard. Not: Strong
    public static func bold(_ language: AppLanguage) -> String { language.t("Bold", "加粗") }
    /// The same. Not: Repeat
    public static func redo(_ language: AppLanguage) -> String { language.t("Redo", "重做") }
    /// The same, at the end of the row. Not: Done, Close
    public static func hideKeyboard(_ language: AppLanguage) -> String { language.t("Hide keyboard", "收起键盘") }
    /// Under the name of a note that was changed after its sync. Not: Unsaved changes
    public static func editedNotSynced(_ language: AppLanguage) -> String { language.t("Edited, not synced", "已修改，未同步") }
    /// Over the button, after such a change. Not: Overwrite
    public static func cantReplace(_ language: AppLanguage) -> String { language.t("NotebookLM can’t replace a source. This goes there as a new one; remove the old one there.", "NotebookLM 不支持替换来源。这份会作为新来源添加，旧的请在那边移除。") }
    /// The button then. Not: Update, Push changes
    public static func syncAsNew(_ language: AppLanguage) -> String { language.t("Sync as a new source", "作为新来源同步") }
    /// In the sheet, once something was synced. Opens the text of it. Not: History
    public static func lastNote(_ language: AppLanguage) -> String { language.t("Last note", "上次的笔记") }
    /// Read aloud before the title of the note. Stands there while it is empty. Not: Source name
    public static func sourceTitle(_ language: AppLanguage) -> String { language.t("Title in NotebookLM", "在 NotebookLM 中的标题") }
    /// The files and pages beside the note. Not: Attachments
    public static func goesWithIt(_ language: AppLanguage) -> String { language.t("Goes with it", "一起同步") }
    /// The field over the list. Not: Find
    public static func searchNotebooks(_ language: AppLanguage) -> String { language.t("Search notebooks", "搜索笔记本") }
    /// Pinned under the list. Not: Create notebook, Add
    public static func newNotebook(_ language: AppLanguage) -> String { language.t("New notebook", "新建笔记本") }
    /// The notebooks this phone has synced to, newest first. Not: Recent, Frequent
    public static func usedHere(_ language: AppLanguage) -> String { language.t("Used here", "用过的") }
    /// The rest. Not: Other
    public static func allNotebooks(_ language: AppLanguage) -> String { language.t("All notebooks", "全部笔记本") }
    /// In place of the name while none is picked. Not: Select notebook
    public static func chooseNotebook(_ language: AppLanguage) -> String { language.t("Choose", "选择") }
    /// Under a Markdown file or a picture in the list of artifacts. Not: Goes into the note
    public static func intoTheNote(_ language: AppLanguage) -> String { language.t("Merged into note", "合并入笔记") }
    /// The other choice for those two. Not: Standalone
    public static func ownSource(_ language: AppLanguage) -> String { language.t("Separate source", "单独作为来源") }
    /// The first line of that list, with the menu for the two. Not: Text and media
    public static func markdownAndImages(_ language: AppLanguage) -> String { language.t("Markdown, images", "Markdown、图片") }
    /// Under a sound. NotebookLM keeps the words, not the sound. Not: Audio file
    public static func audioTranscribed(_ language: AppLanguage) -> String { language.t("Audio · Auto-transcribed (speech only)", "音频 · 自动转写（需含人声）") }
    /// Under a saved address, YouTube too. Not: Bookmark
    public static func linkAsSource(_ language: AppLanguage) -> String { language.t("Web link · Added as source", "网页链接 · 作为独立来源") }
    /// Under an HTML page. The phone opens it and makes the PDF. Not: Converted, Exported
    public static func asPdf(_ language: AppLanguage) -> String { language.t("HTML · Converts to PDF", "HTML · 自动转 PDF") }
    /// The same for a drawing. Not: Rasterized
    public static func asPng(_ language: AppLanguage) -> String { language.t("SVG · Converts to PNG", "SVG · 自动转 PNG") }
    /// The same for .ipynb. Not: Jupyter
    public static func notebookAsMarkdown(_ language: AppLanguage) -> String { language.t("Notebook · Converts to Markdown", "Notebook · 自动转 Markdown") }
    /// The same for code, JSON, YAML and a diff. Not: Plain text
    public static func codeAsMarkdown(_ language: AppLanguage) -> String { language.t("Code · Sent as Markdown", "代码 · 转为 Markdown 同步") }
    /// The title over what can’t be picked, at the end. Not: Unsupported
    public static func cantSyncYet(_ language: AppLanguage) -> String { language.t("Can’t sync yet", "暂不支持同步") }
    /// Why: a video file. Not: Unsupported MIME type
    public static func videoNotTaken(_ language: AppLanguage) -> String { language.t("Local video isn’t supported by the API", "API 暂不支持本地视频") }
    /// Why: Excel, Pages, Numbers, old Word and PowerPoint. Not: The same
    public static func formatNotTaken(_ language: AppLanguage) -> String { language.t("Format isn’t supported. Export as PDF first", "暂不支持此格式，建议先转 PDF") }
    /// Why: a Google Drive address or one of this network. Not: Invalid URL
    public static func linkNotTaken(_ language: AppLanguage) -> String { language.t("Drive & local links can’t be imported via API", "API 暂不支持 Drive 或本地链接") }
    /// Why: too big. Not: File too large
    public static func overLimit(_ language: AppLanguage) -> String { language.t("Over NotebookLM’s 200 MB limit", "超过 200 MB 上限") }
    /// Why: anything else, an archive or a program. Not: Unsupported MIME type
    public static func kindNotTaken(_ language: AppLanguage) -> String { language.t("NotebookLM doesn’t take this kind of file", "NotebookLM 不支持这种文件") }
    /// Under the ring, while the agent writes. Not: Please wait, Processing
    public static func aboutAMinute(_ language: AppLanguage) -> String { language.t("About a minute.", "约一分钟。") }
    /// After it, and under the sources on their way. Not: Running in background
    public static func goesOnWithoutYou(_ language: AppLanguage) -> String { language.t("You can close this, it goes on.", "可以先关掉，会继续进行。") }
    /// Under the note, before it is sent. Not: Generating
    public static func sourceWriting(_ language: AppLanguage) -> String { language.t("Your agent is writing", "Agent 正在撰写") }
    /// A source on its way. Not: Uploading
    public static func sourceSending(_ language: AppLanguage) -> String { language.t("Sending", "正在发送") }
    /// It has arrived and isn’t ready. Not: Processing, Indexing
    public static func sourceReading(_ language: AppLanguage) -> String { language.t("NotebookLM is reading", "NotebookLM 正在读取") }
    /// You can ask about it there. Not: Active, Synced
    public static func sourceReady(_ language: AppLanguage) -> String { language.t("Ready", "已就绪") }
    /// NotebookLM got the address and could not read it. Under it, with Retry. Not: Source failed
    public static func sourcePageFailed(_ language: AppLanguage) -> String { language.t("Couldn’t open this page", "无法打开这个网页") }
    /// The same for a file, as a recording without speech. Not: Processing failed
    public static func sourceFailed(_ language: AppLanguage) -> String { language.t("NotebookLM couldn’t read this", "NotebookLM 无法读取") }
    /// A work or school account. Not: 403, Workspace not supported
    public static func accountNotTaken(_ language: AppLanguage) -> String { language.t("This account can’t be used yet", "这个账号暂时不能用") }
    /// The line under it. Not: API preview
    public static func accountNotTakenWhy(_ language: AppLanguage) -> String { language.t("NotebookLM lets other apps in only with a personal Google account for now.", "NotebookLM 目前只允许个人 Google 账号连接其他应用。") }
    /// Google’s page again, with the list of accounts. Not: Switch account
    public static func useAnotherAccount(_ language: AppLanguage) -> String { language.t("Use another account", "换一个账号") }
    /// The token is gone. Not: Session expired, 401
    public static func googleSignedOut(_ language: AppLanguage) -> String { language.t("Google signed you out", "Google 登录已过期") }
    /// The line under it. Not: Draft saved
    public static func noteIsKept(_ language: AppLanguage) -> String { language.t("Your note is kept. Connect again and it goes on.", "笔记已保留，重新连接后继续。") }
    /// After the reason, when nothing went there. Not: Draft saved
    public static func noteKept(_ language: AppLanguage) -> String { language.t("Your note is kept.", "笔记已保留。") }
    /// Something is there, something failed. Not: Completed with errors
    public static func partlySynced(_ language: AppLanguage) -> String { language.t("Partly synced", "部分已同步") }
    /// The button for it. Not: Reconnect, Reauthorize
    public static func connectAgain(_ language: AppLanguage) -> String { language.t("Connect again", "重新连接") }
    /// The account has never been there. Not: Account not found
    public static func openItOnce(_ language: AppLanguage) -> String { language.t("Open NotebookLM once with this account", "先用这个账号打开一次 NotebookLM") }
    /// The line under it. Not: Initialize
    public static func openItOnceWhy(_ language: AppLanguage) -> String { language.t("It sets itself up. Then come back, it goes on by itself.", "它会完成初始化，回来后会自动继续。") }
    /// No more sources fit. Not: Quota exceeded, 429
    public static func notebookFull(_ language: AppLanguage) -> String { language.t("This notebook is full", "这个笔记本已满") }
    /// The line under it. Not: Limit reached
    public static func notebookFullWhy(_ language: AppLanguage) -> String { language.t("Take another one, or remove sources in NotebookLM.", "换一个，或在 NotebookLM 里删掉一些来源。") }
    /// The button for it. Not: Pick another
    public static func anotherNotebook(_ language: AppLanguage) -> String { language.t("Another notebook", "换一个笔记本") }
    /// The way without the computer. Not: Switch
    public static func useQuickClean(_ language: AppLanguage) -> String { language.t("Use quick clean", "改用直接清洗") }
    /// A conversation that was synced before. Picked then. Not: Incremental
    public static func onlyNew(_ language: AppLanguage) -> String { language.t("Only what’s new", "只同步新内容") }
    /// The other choice. NotebookLM keeps the older note, too. Not: Full
    public static func allOfIt(_ language: AppLanguage) -> String { language.t("All of it", "全部内容") }
    /// In Settings, before the first time. Not: Disconnected
    public static func notConnected(_ language: AppLanguage) -> String { language.t("Not connected", "未连接") }
    /// In Settings. Not: Preferred
    public static func defaultNotebook(_ language: AppLanguage) -> String { language.t("Default notebook", "默认笔记本") }
    /// In Settings, in coral. Not: Unlink, Log out
    public static func disconnect(_ language: AppLanguage) -> String { language.t("Disconnect", "断开连接") }
    /// Under it. Not: Revoke token
    public static func disconnectGoogleWhy(_ language: AppLanguage) -> String { language.t("Forgets the sign-in on this phone. To take it back everywhere, remove PocketIon in your Google Account.", "删除这部手机上的登录信息。如需彻底撤销，请在 Google 账号中移除 PocketIon。") }
    /// Under No notebooks yet. Not: Get started
    public static func firstNotebook(_ language: AppLanguage) -> String { language.t("The first one is made in your Google account.", "第一个会创建在你的 Google 账号里。") }
    /// The agent’s list, as a card. Not: task.md, Todo
    public static func tasksFile(_ language: AppLanguage) -> String { language.t("Tasks", "任务") }
    /// A table in an answer, before it is opened. Not: Data
    public static func table(_ language: AppLanguage) -> String { language.t("Table", "表格") }
    /// A drawing in an answer, before it is opened. Not: Chart, Mermaid
    public static func diagram(_ language: AppLanguage) -> String { language.t("Diagram", "图表") }
    /// A formula on its own line, before it is opened. Not: Equation, Math
    public static func formula(_ language: AppLanguage) -> String { language.t("Formula", "公式") }
    /// Pictures to swipe through, before they are opened. Not: Carousel
    public static func slides(_ language: AppLanguage) -> String { language.t("Slides", "幻灯片") }
    /// Something to use in an answer, before it is opened. Not: Embed
    public static func widget(_ language: AppLanguage) -> String { language.t("Widget", "组件") }
    /// The line under a widget. Not: HTML
    public static func interactive(_ language: AppLanguage) -> String { language.t("Interactive", "可交互") }
    /// A plugin that offers itself and has no name. Not: Extension
    public static func pluginCard(_ language: AppLanguage) -> String { language.t("Plugin", "插件") }
    /// The agent needs an account for something. Not: Credentials, Authenticate
    public static func signInCard(_ language: AppLanguage) -> String { language.t("Sign in", "登录") }
    /// Only the computer can show it. Not: Not supported
    public static func onYourComputer(_ language: AppLanguage) -> String { language.t("On your computer", "在电脑上看") }
    /// The iPhone sent something this Watch doesn’t know. Not: Unknown, Unsupported
    public static func newKind(_ language: AppLanguage) -> String { language.t("New kind of item", "新类型的内容") }
    /// The line under it. Not: Please upgrade the app
    public static func updatePocketIon(_ language: AppLanguage) -> String { language.t("Update PocketIon", "更新 PocketIon") }
    /// Only read aloud, for Retry while it works. Not: Loading Retry
    public static func retrying(_ language: AppLanguage) -> String { language.t("Retrying", "正在重试") }
    /// The line under No conversations yet, in Search. Not: The title alone
    public static func newConversationsShowHere(_ language: AppLanguage) -> String { language.t("New conversations show up here.", "新对话会显示在这里。") }
    /// The line under This folder is empty. Not: The title alone
    public static func pickAnotherFolderAbove(_ language: AppLanguage) -> String { language.t("Pick another folder above.", "可以在上方换一个文件夹。") }
    /// Lets the agent do the same again, only in this conversation. Beside Always allow it gets the width it needs, and wraps before it is cut. Not: Allow for this chat, Always allow in this conversation
    public static func allowHere(_ language: AppLanguage) -> String { language.t("Allow in this conversation", "本对话内允许") }
    /// Under a message that didn’t go out, and on its conversation in a list. With Retry. Not: Send failed · 发送失败
    public static func couldntSend(_ language: AppLanguage) -> String { language.t("Couldn’t send", "无法发送") }
    /// The same message after Retry. Not: Retrying send · 正在重试发送
    public static func sendingAgain(_ language: AppLanguage) -> String { language.t("Sending again", "正在重新发送") }
    /// Shows your computers, to work on another one. Not: Switch host · 切换主机
    public static func switchComputer(_ language: AppLanguage) -> String { language.t("Switch computer", "切换电脑") }
    /// Adds a computer to this phone. Not: Pair host, Connect to Remote Host
    public static func pairComputer(_ language: AppLanguage) -> String { language.t("Pair a computer", "配对电脑") }
    /// The title while no computer is connected. Not: Connect to Remote Host, Connect host
    public static func connectComputer(_ language: AppLanguage) -> String { language.t("Connect to a computer", "连接电脑") }
    /// Connects to the computer that the page or the question names. Not: Pair, OK
    public static func connect(_ language: AppLanguage) -> String { language.t("Connect", "连接") }
    /// Under that question, when the link says no name. Not: Untrusted link
    public static func linkAsksToConnect(_ language: AppLanguage) -> String { language.t("A link you opened asks for this. Your messages and files will go to that address.", "你打开的链接要求连接。连接后，你的消息和文件会发到这个地址。") }
    /// The line under it on the first page. Not: Desktop, session
    public static func welcomeLine(_ language: AppLanguage) -> String { language.t("Connect to Antigravity on your computer to go on with your conversations.", "连接电脑上的 Antigravity，继续你的对话。") }
    /// Under the last message while the agent is at it and nothing better is known. Not: Processing, Running… · 处理中, 执行中
    public static func nowWorking(_ language: AppLanguage) -> String { language.t("Working…", "正在处理…") }
    /// The same while it thinks. Not: 思考中
    public static func nowThinking(_ language: AppLanguage) -> String { language.t("Thinking…", "正在思考…") }
    /// Opens what waits for you, when it can’t be answered right there. Not: Check, View · 审批
    public static func review(_ language: AppLanguage) -> String { language.t("Review", "查看") }
    /// Only read aloud, for ⋯ and ⋮. Not: Actions, More · 更多选项
    public static func moreOptions(_ language: AppLanguage) -> String { language.t("More options", "更多操作") }
    /// The magnifier on Home and in the sidebar. Not: Search chats · 搜索会话
    public static func searchConversations(_ language: AppLanguage) -> String { language.t("Search conversations", "搜索对话") }
    /// In its menu, and the title of the question for the name. Not: Rename session · 重命名会话
    public static func renameConversation(_ language: AppLanguage) -> String { language.t("Rename conversation", "重命名对话") }
    /// The field in that question. Not: Title, Session name · 会话名称
    public static func conversationName(_ language: AppLanguage) -> String { language.t("Conversation name", "对话名称") }
    /// The state of what is over: a step, a run, a conversation on a widget. The button Done is 完成. Not: Completed, Finished · 任务已完成
    public static func finished(_ language: AppLanguage) -> String { language.t("Done", "已完成") }
    /// Under a computer in Settings that can’t be reached. Not: Paired · Connect to sync
    public static func offlineConnect(_ language: AppLanguage) -> String { language.t("Offline · Connect to sync", "离线 · 连接后同步") }
    /// Only read aloud, for what a tap on the running tasks does. Not: Opens Tasks
    public static func openTasks(_ language: AppLanguage) -> String { language.t("Open tasks", "打开任务") }
    /// Only read aloud, for what a tap on a plan does. Not: Opens plan review · 打开计划详情
    public static func openPlan(_ language: AppLanguage) -> String { language.t("Open plan", "打开计划") }
    /// The question, when the computer sent none. Not: Agent needs your input to continue · 需要你的确认才能继续
    public static func agentNeedsInput(_ language: AppLanguage) -> String { language.t("The agent needs your input", "Agent 需要你的回复") }
    /// Under a question without answers to pick from. Not: In the composer below
    public static func answerBelow(_ language: AppLanguage) -> String { language.t("Type your answer in the field below.", "请在下方输入框中直接回复。") }
    /// Pairing stopped because nobody has signed in on this phone yet. Not: Sign-in expired
    public static func signInToConnect(_ language: AppLanguage) -> String { language.t("Sign in to Google to connect", "登录 Google 后才能连接") }
    /// After Couldn’t connect to …, when a computer that isn’t paired yet refused or didn’t answer in time. Not: Connection interrupted · 正在自动重试
    public static func pairingNoAnswer(_ language: AppLanguage) -> String { language.t("It didn’t answer. Check that Remote Control is on, then retry.", "它没有回应。请确认已开启 Remote Control，然后重试。") }
    /// After Couldn’t connect to …, when Google doesn’t know the computer. Not: Not registered
    public static func pairingOffline(_ language: AppLanguage) -> String { language.t("It is offline, or Remote Control is off", "它已离线，或未开启 Remote Control") }
    /// After Couldn’t connect to …, when the code has expired. Not: 401, Invalid token
    public static func pairingRefused(_ language: AppLanguage) -> String { language.t("It refused this phone. Scan a new QR code.", "它拒绝了这部手机。请扫描新的配对二维码。") }
    /// After Couldn’t connect to …, when Google’s side is down. Not: 502, 503
    public static func relayUnavailable(_ language: AppLanguage) -> String { language.t("The relay isn’t available right now", "中继服务暂时不可用") }
    /// After Couldn’t answer the request. Not: Approval changed on Desktop
    public static func requestChanged(_ language: AppLanguage) -> String { language.t("The request has changed. Look at it again, then decide.", "请求已变化，请查看后再决定。") }
    /// After Couldn’t answer the request. Not: No longer waiting
    public static func requestIsOver(_ language: AppLanguage) -> String { language.t("It no longer waits for an answer", "它已不再等待回应") }
    /// After Couldn’t answer the request, while the computer isn’t connected. Not: Review it on Desktop
    public static func reconnectToAnswer(_ language: AppLanguage) -> String { language.t("Reconnect, then answer it", "请重新连接后再回应") }
    /// After Couldn’t send, while nobody knows whether the first one came through. Not: Waiting to verify delivery on server
    public static func checkingArrival(_ language: AppLanguage) -> String { language.t("Checking whether it arrived before it is sent again", "正在确认是否已送达，然后再重新发送") }
    /// The title over what a Cloud project starts from. Not: 资源
    public static func sourceOptional(_ language: AppLanguage) -> String { language.t("Source · optional", "来源 · 可选") }
    /// Under it, when GitHub gave none. Not: No GitHub repos · 暂未连接
    public static func noRepositories(_ language: AppLanguage) -> String { language.t("No GitHub repositories connected", "还没有连接 GitHub 仓库") }
    /// The line under Google Drive there. Not: Mount a Drive folder
    public static func mountDrive(_ language: AppLanguage) -> String { language.t("Mount a Drive folder in Cloud", "把 Drive 文件夹挂载到云端") }
    /// The big field of Feedback. Not: Description
    public static func whatHappened(_ language: AppLanguage) -> String { language.t("What happened (optional)", "详细说明（可选）") }
    /// Under Auto pin, in Display options. Not: Pin when you send a message
    public static func autoPinLine(_ language: AppLanguage) -> String { language.t("Pin a conversation when you message it", "发送消息后自动置顶该对话") }
    /// A switch in Display options. The others go away while it is on. Not: Show archived · 仅看已归档
    public static func archivedOnly(_ language: AppLanguage) -> String { language.t("Archived only", "仅显示已归档") }
    /// The list while that switch is on, and nothing is archived. Not: 暂无已归档对话
    public static func noArchived(_ language: AppLanguage) -> String { language.t("No archived conversations", "没有已归档的对话") }
    /// The list when the filters let nothing through. Not: 暂无符合条件的对话
    public static func noMatching(_ language: AppLanguage) -> String { language.t("No matching conversations", "没有符合条件的对话") }
    /// A conversation that came, but has nothing to show. Not: 暂无可显示的消息
    public static func nothingToShow(_ language: AppLanguage) -> String { language.t("No visible messages in this conversation", "这个对话里没有可显示的消息") }
    /// The page of a command that is over and wrote nothing. Not: 暂无捕获输出
    public static func noOutput(_ language: AppLanguage) -> String { language.t("No output captured", "没有捕获到输出") }
    /// Connection diagnostics, when nothing went wrong. Not: 暂无近期连接事件
    public static func noConnectionEvents(_ language: AppLanguage) -> String { language.t("No recent connection events", "最近没有连接事件") }
    /// Leaves the sample project. Not: Exit demo & pair
    public static func exitDemo(_ language: AppLanguage) -> String { language.t("Exit demo", "退出演示") }
    /// A step of one, when it says nothing itself. Not: Browser subagent activity
    public static func browserSubagent(_ language: AppLanguage) -> String { language.t("Browser subagent", "浏览器子 Agent") }
    /// Why a command is worth a look. Not: Runs container command
    public static func runsContainer(_ language: AppLanguage) -> String { language.t("Runs a container", "运行容器") }
    /// The line under it. Not: Docker on the host
    public static func runsContainerLine(_ language: AppLanguage) -> String { language.t("Runs a command in a container on your computer", "在电脑上的容器中运行命令") }
    /// On a request that asks to leave the sandbox. Not: Unsandboxed
    public static func outsideSandbox(_ language: AppLanguage) -> String { language.t("Runs outside the sandbox with full network and disk access", "将在沙箱外运行，并拥有完整的网络与磁盘访问权限") }
    /// After the name of a project, over its rules and skills. Not: Read-only · 仅查看
    public static func viewAndSwitch(_ language: AppLanguage) -> String { language.t("view and switch only", "仅支持查看与开关") }
    /// Speaking didn’t start. Not: Recognizer unavailable
    public static func speechUnavailable(_ language: AppLanguage) -> String { language.t("Speech recognition is temporarily unavailable on this phone.", "这部手机的语音识别服务暂不可用。") }
    /// The same, when there is no sound. Not: Microphone audio input
    public static func microphoneUnavailable(_ language: AppLanguage) -> String { language.t("The microphone is temporarily unavailable. Retry in a moment.", "麦克风暂不可用，请稍后重试。") }
    /// In Settings, when this app is behind the computer. Not: 更新 App
    public static func updateApp(_ language: AppLanguage) -> String { language.t("Update app", "更新应用") }
    /// Quotes a reply above the composer. Not: Quote in reply · 引用回复
    public static func quote(_ language: AppLanguage) -> String { language.t("Quote", "引用") }
    /// Opens a message full screen to scroll and pick part of it. Not: Select · Free select · 自由选择
    public static func selectText(_ language: AppLanguage) -> String { language.t("Select text", "选择文本") }
    /// In Settings › Permissions, before any computer is paired. Not: Paired Mac/PC is offline
    public static func permissionsNeedPairing(_ language: AppLanguage) -> String { language.t("Pair a computer to sync and change default permissions.", "配对电脑后即可同步并修改默认权限。") }
    /// In Settings › Versions, before any computer is paired. Not: No computer connected
    public static func versionsNeedPairing(_ language: AppLanguage) -> String { language.t("Pair a computer to check Antigravity version compatibility.", "配对电脑后即可检查 Antigravity 版本兼容性。") }
    /// Opens the QR scanner to pair a computer. Not: Scan QR Code, Pair via QR
    public static func scanQrCode(_ language: AppLanguage) -> String { language.t("Scan QR code", "扫描二维码") }
    public static func needYou(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) needs you" : "\(count) need you", "\(count) 项等你处理") }
    public static func unread(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) unread", "\(count) 项未读") }
    public static func running(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) running", "\(count) 项运行中") }
    public static func searchBranches(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "Search \(count) branch" : "Search \(count) branches", "搜索 \(count) 个分支") }
    public static func searchProjects(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "Search \(count) project" : "Search \(count) projects", "搜索 \(count) 个项目") }
    public static func allBranches(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) branch" : "All \(count) branches", "共 \(count) 个分支") }
    public static func more(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) more", "还有 \(count) 条") }
    public static func morePinned(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) more pinned conversation" : "\(count) more pinned conversations", "还有 \(count) 条已置顶对话") }
    public static func conversationsNeedYou(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) needs you" : "\(count) need you", "\(count) 条等你处理") }
    public static func conversationsFailed(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) failed", "\(count) 条失败") }
    public static func conversationsRunning(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) running", "\(count) 条运行中") }
    public static func conversationsUnread(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) unread", "\(count) 条未读") }
    public static func subagentsNeedApproval(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) subagent needs approval" : "\(count) subagents need approval", "\(count) 个子 Agent 需要确认") }
    public static func addToMessage(_ count: Int, _ language: AppLanguage) -> String { language.t("Add \(count) to message", "添加 \(count) 项到消息") }
    public static func finishedCount(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) done", "\(count) 项已完成") }
    public static func moreLines(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) more line" : "\(count) more lines", "还有 \(count) 行") }
    public static func words(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) word" : "\(count) words", "\(count) 字") }
    public static func moreOnIPhone(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) more on iPhone", "iPhone 上还有 \(count) 条") }
    public static func computersOffline(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) computer is offline" : "\(count) computers are offline", "\(count) 台电脑已离线") }
    public static func waitingOffline(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) offline", "\(count) 项离线") }
    public static func moreOffline(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) more offline", "还有 \(count) 个离线") }
    public static func moreLater(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) more when connected again", "连上后还有 \(count) 项") }
    public static func moreWaiting(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) more waiting", "还有 \(count) 个等待确认") }
    public static func newMessages(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) new", "\(count) 条新消息") }
    public static func commandsFailed(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) failed", "\(count) 个失败") }
    public static func edits(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) edit" : "\(count) edits", "\(count) 处编辑") }
    public static func filesChanged(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) file changed" : "\(count) files changed", "已更改 \(count) 个文件") }
    public static func turns(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) turn" : "\(count) turns", "\(count) 轮") }
    public static func sources(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) source" : "\(count) sources", "\(count) 个来源") }
    public static func sourcesReady(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) source ready" : "\(count) sources ready", "\(count) 个来源已就绪") }
    public static func webPages(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) web page" : "\(count) web pages", "\(count) 个网页") }
    public static func selected(_ count: Int, _ language: AppLanguage) -> String { language.t("\(count) selected", "已选 \(count) 个") }
    public static func newTurns(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) new turn" : "\(count) new turns", "\(count) 轮新对话") }
    public static func questions(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) question" : "\(count) questions", "\(count) 个问题") }
    public static func pickAnyOf(_ count: Int, _ language: AppLanguage) -> String { language.t("Pick any of \(count)", "\(count) 项中任选") }
    public static func subagentsBlocked(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) subagent blocked" : "\(count) subagents blocked", "\(count) 个子 Agent 受阻") }
    public static func pickOneOf(_ count: Int, _ language: AppLanguage) -> String { language.t("Pick one of \(count)", "\(count) 项中选一项") }
    public static func steps(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) step" : "\(count) steps", "\(count) 步") }
    public static func commands(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) command" : "\(count) commands", "\(count) 条命令") }
    public static func filesRead(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) file read" : "\(count) files read", "读取 \(count) 个文件") }
    public static func searches(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) search" : "\(count) searches", "\(count) 次搜索") }
    public static func subagents(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) subagent" : "\(count) subagents", "\(count) 个子 Agent") }
    public static func lines(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) line" : "\(count) lines", "\(count) 行") }
    public static func columns(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) column" : "\(count) columns", "\(count) 列") }
    public static func rows(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) row" : "\(count) rows", "\(count) 行") }
    public static func slides(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) slide" : "\(count) slides", "\(count) 张") }
    public static func images(_ count: Int, _ language: AppLanguage) -> String { language.t(count == 1 ? "\(count) image" : "\(count) images", "\(count) 张图片") }
    /// Something failed. what: open the conversation · 打开对话. Not: Failed to, Unable to, Could not
    public static func couldnt(_ what: String, _ language: AppLanguage) -> String { language.t("Couldn’t \(what)", "无法\(spaced(what, before: true, after: false))") }
    /// The computer can’t be reached. what: its name. Not: Host offline
    public static func isOffline(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) is offline", "\(what) 已离线") }
    /// A search without results. Not: No results
    public static func noMatches(_ what: String, _ language: AppLanguage) -> String { language.t("No matches for “\(what)”", "没有找到“\(what)”") }
    /// The second line when it is there but nothing came back. In an empty chat show the failed read with Retry. what: its name. Not: Host didn’t answer, Request timed out
    public static func didntAnswer(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) didn’t answer.", "\(what) 没有回应。") }
    /// The second line when something came back that the app can’t use. what: its name. Not: HTTP 500, what the computer wrote
    public static func answeredWithError(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) answered with an error.", "\(what) 返回了错误。") }
    /// The title when the computer said no to this phone. what: its name. Not: Host rejected access, 401, 403
    public static func refusedAccess(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) refused access", "\(what) 拒绝了访问") }
    /// The computer rejected this phone. what: its name. Not: Unauthorized, HTTP 401
    public static func signInAgain(_ what: String, _ language: AppLanguage) -> String { language.t("Sign in again on \(what), then retry.", "请在 \(what) 上重新登录，然后重试。") }
    /// Only read aloud, for grey bars and for a ring that stands alone. what: artifacts · 产物. Not: Loading…
    public static func loading(_ what: String, _ language: AppLanguage) -> String { language.t("Loading \(what)", "正在加载\(spaced(what, before: true, after: false))") }
    /// After why the branches didn’t load. what: the default branch. Not: Use {what} for now
    public static func startOn(_ what: String, _ language: AppLanguage) -> String { language.t("You can start on \(what).", "可以先从 \(what) 开始。") }
    /// After Offline, when we know it. what: a time in a line with other words, 2h ago · 2 小时前. Not: Last online, Last active
    public static func lastSeen(_ what: String, _ language: AppLanguage) -> String { language.t("Last seen \(what)", "\(spaced(what, before: false, after: true))在线") }
    /// The toast after a tap that copies. what: Path · 路径. Not: Copied to clipboard
    public static func copied(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) copied", "已复制\(spaced(what, before: true, after: false))") }
    /// Under grey bars or a ring, after 2 s. In chat only while connecting. what: the computer’s name. Not: Loading, Please wait
    public static func connectingTo(_ what: String, _ language: AppLanguage) -> String { language.t("Connecting to \(what)", "正在连接 \(what)") }
    /// The question before a pairing link that was opened outside the app connects. what: the real address in the link, never the name it gives itself. Not: Pair with this host?
    public static func connectToAddress(_ what: String, _ language: AppLanguage) -> String { language.t("Connect to \(what)?", "连接 \(what)？") }
    /// The same with the name from the link, which anybody can write. what: that name. Not: Connect to {what}?
    public static func linkAsksToConnectNamed(_ what: String, _ language: AppLanguage) -> String { language.t("A link you opened asks for this and calls the computer “\(what)”. Your messages and files will go to that address.", "你打开的链接要求连接，并把这台电脑叫作“\(what)”。连接后，你的消息和文件会发到这个地址。") }
    /// The title where a list will be. what: automations · 自动化. Not: Nothing here · 暂无
    public static func noneYet(_ what: String, _ language: AppLanguage) -> String { language.t("No \(what) yet", "还没有\(spaced(what, before: true, after: false))") }
    /// The computer doesn’t know a skill any more, under the message that asked for it. what: its name. Not: Unknown skill, Skill not found
    public static func couldntFind(_ what: String, _ language: AppLanguage) -> String { language.t("Couldn’t find \(what)", "没有找到 \(what)") }
    /// The ✕ of a chip, only read aloud. what: /automation. Not: Remove workflow, Tap to remove
    public static func removeWhat(_ what: String, _ language: AppLanguage) -> String { language.t("Remove \(what)", "移除 \(what)") }
    /// A chip, only read aloud. what: /automation. Not: Workflow
    public static func command(_ what: String, _ language: AppLanguage) -> String { language.t("\(what), command", "\(what)，命令") }
    /// A chip, only read aloud. what: its name. Not: Workflow
    public static func skill(_ what: String, _ language: AppLanguage) -> String { language.t("\(what), skill", "\(what)，技能") }
    /// A chip, only read aloud. what: its name. Not: Extension
    public static func plugin(_ what: String, _ language: AppLanguage) -> String { language.t("\(what), plugin", "\(what)，插件") }
    /// A chip, only read aloud. what: its name. Not: Document
    public static func file(_ what: String, _ language: AppLanguage) -> String { language.t("\(what), file", "\(what)，文件") }
    /// A chip, only read aloud. what: its name. Not: Directory
    public static func folder(_ what: String, _ language: AppLanguage) -> String { language.t("\(what), folder", "\(what)，文件夹") }
    /// Only read aloud, for the project above the composer. what: its name, or No project · 无项目. Not: The name alone
    public static func targetProject(_ what: String, _ language: AppLanguage) -> String { language.t("Project, \(what)", "项目，\(what)") }
    /// Only read aloud, for the computer above the composer. what: its name. Not: The name alone
    public static func targetComputer(_ what: String, _ language: AppLanguage) -> String { language.t("Computer, \(what)", "电脑，\(what)") }
    /// What the agent thought, folded. what: how long, 12s · 12 秒. Not: Thinking took · 思考过程
    public static func thoughtFor(_ what: String, _ language: AppLanguage) -> String { language.t("Thought for \(what)", "思考了 \(what)") }
    /// Over the box, while the computer of this conversation can’t be reached and the app tries again. what: its name. Not: Reconnecting to host
    public static func reconnectingTo(_ what: String, _ language: AppLanguage) -> String { language.t("Reconnecting to \(what)", "正在重连 \(what)") }
    /// Over a message that waits for its computer. what: its name. Not: Sends when host is back · 主机恢复连接后发送
    public static func sendsWhenBack(_ what: String, _ language: AppLanguage) -> String { language.t("Sends when \(what) is back", "\(what) 恢复连接后发送") }
    /// Pairing didn’t work, with why after it. what: its name. Not: Connection interrupted, Handshake failed
    public static func couldntConnectTo(_ what: String, _ language: AppLanguage) -> String { language.t("Couldn’t connect to \(what)", "无法连接 \(what)") }
    /// A request this app doesn’t know yet. what: the computer’s name. Not: Newer Antigravity Desktop schema
    public static func onlyAnsweredOn(_ what: String, _ language: AppLanguage) -> String { language.t("This request can only be answered on \(what)", "这条请求只能在 \(what) 上回应") }
    /// A step that failed without saying why. what: the computer’s name, or Cloud · 云端. Not: Internal error
    public static func ranIntoProblem(_ what: String, _ language: AppLanguage) -> String { language.t("Antigravity ran into a problem on \(what)", "\(what) 上的 Antigravity 出现了问题") }
    /// The list of projects to pick from. what: the computer’s name. Not: 暂无仓库
    public static func noRepositoriesOn(_ what: String, _ language: AppLanguage) -> String { language.t("No repositories on \(what)", "\(what) 上还没有仓库") }
    /// The posts of one subagent. what: @ and its name. Not: 暂无涉及 … 的讨论记录
    public static func noPostsAbout(_ what: String, _ language: AppLanguage) -> String { language.t("No board posts mentioning \(what) yet", "还没有提到 \(what) 的讨论") }
    /// What a turn took, on the Watch. what: 2m. Not: Finished in, Duration
    public static func worked(_ what: String, _ language: AppLanguage) -> String { language.t("Worked \(what)", "工作了 \(what)") }
    /// The step it is at. what: load test · 压测. Not: Executing
    public static func runningWhat(_ what: String, _ language: AppLanguage) -> String { language.t("Running \(what)…", "正在运行\(spaced(what, before: true, after: false))…") }
    /// Who hears it, while you speak. what: the conversation’s title. Not: Recipient, Target
    public static func to(_ what: String, _ language: AppLanguage) -> String { language.t("To \(what)", "发给 \(what)") }
    /// Where a new task runs, while you speak. what: the computer’s name. Not: Host
    public static func on(_ what: String, _ language: AppLanguage) -> String { language.t("On \(what)", "在 \(what) 上") }
    /// At the end of a conversation, behind Reconnecting to or is offline. what: 1h ago. Not: showing state as of last sync, Last update
    public static func lastSyncedPart(_ what: String, _ language: AppLanguage) -> String { language.t("last synced \(what)", "上次同步 \(what)") }
    /// The work line of a turn that hadn’t ended when the phone last heard of it. what: 36m. Not: Worked for
    public static func workedSoFar(_ what: String, _ language: AppLanguage) -> String { language.t("Worked for \(what) so far", "已工作 \(what)") }
    /// A tap on the grey Approve. what: the reason, MacBook Pro is offline, 2 computers are offline, No internet connection, Sign in needed. Not: Can’t approve, Try again later
    public static func approveLater(_ what: String, _ language: AppLanguage) -> String { language.t("\(what). Approve when connected again.", "\(what)，连上后再批准。") }
    /// When the Watch last got something. what: 12m ago. Not: Updated
    public static func lastSynced(_ what: String, _ language: AppLanguage) -> String { language.t("Last synced \(what).", "上次同步：\(what)。") }
    /// The same as is offline, in the second line of a row. what: its name. Not: Host offline
    public static func whatOffline(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) offline", "\(what) 离线") }
    /// A computer while the Watch can’t ask. what: 12m ago. Not: Last seen
    public static func onlineAgo(_ what: String, _ language: AppLanguage) -> String { language.t("Online \(what)", "\(spaced(what, before: false, after: true))在线") }
    /// What you did, in the conversation. what: the command. Not: Approved
    public static func youAllowed(_ what: String, _ language: AppLanguage) -> String { language.t("You allowed \(what)", "你允许了 \(what)") }
    /// What you did, in the conversation. what: the command. Not: Rejected
    public static func youDenied(_ what: String, _ language: AppLanguage) -> String { language.t("You denied \(what)", "你拒绝了 \(what)") }
    /// The question over a command on the Watch. what: the computer’s name. Not: Approve command, Allow execution
    public static func runOn(_ what: String, _ language: AppLanguage) -> String { language.t("Run on \(what)?", "在 \(what) 上运行？") }
    /// The question over a download. what: the file’s name. Not: Approve download
    public static func allowDownload(_ what: String, _ language: AppLanguage) -> String { language.t("Allow downloading \(what)?", "允许下载 \(what)？") }
    /// The question over what the agent does in the browser. what: the site. Not: Approve browser action
    public static func allowBrowser(_ what: String, _ language: AppLanguage) -> String { language.t("Allow browser action on \(what)?", "允许在 \(what) 执行浏览器操作？") }
    /// Between two numbers, 1 of 3. what: the second. Not: Step 1 / 3
    public static func outOf(_ what: String, _ language: AppLanguage) -> String { language.t(" of \(what)", "/\(what)") }
    /// How far the plan is. what: 1 of 3. Not: Step 1 of 3, Progress
    public static func partDone(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) done", "已完成 \(what)") }
    /// A turn that was ended. what: 12s. Not: Cancelled, Aborted
    public static func stoppedAfter(_ what: String, _ language: AppLanguage) -> String { language.t("Stopped after \(what)", "工作 \(what) 后停止") }
    /// A turn that ended with an error. what: 12s. Not: Error
    public static func failedAfter(_ what: String, _ language: AppLanguage) -> String { language.t("Failed after \(what)", "工作 \(what) 后失败") }
    /// The name of a pull request while its own isn’t known. what: #42. Not: PR, Merge request
    public static func pullRequest(_ what: String, _ language: AppLanguage) -> String { language.t("Pull request \(what)", "拉取请求 \(what)") }
    /// The menu, the sheet, its button. what: NotebookLM. Not: Export to, Send to
    public static func syncTo(_ what: String, _ language: AppLanguage) -> String { language.t("Sync to \(what)", "同步到 \(what)") }
    /// It is there and ready. what: the notebook. Not: Success, Completed
    public static func syncedTo(_ what: String, _ language: AppLanguage) -> String { language.t("Synced to \(what)", "已同步到 \(what)") }
    /// While the sources go there. what: the notebook. Not: Uploading, Pushing
    public static func syncingTo(_ what: String, _ language: AppLanguage) -> String { language.t("Adding to \(what)", "正在添加到 \(what)") }
    /// what: NotebookLM. Not: Launch, Go to
    public static func openWhat(_ what: String, _ language: AppLanguage) -> String { language.t("Open \(what)", "打开 \(what)") }
    /// what: NotebookLM. Not: Launch, View
    public static func openIn(_ what: String, _ language: AppLanguage) -> String { language.t("Open in \(what)", "在 \(what) 中打开") }
    /// While the agent writes. what: study notes · 学习笔记. Not: Generating, Processing
    public static func distilling(_ what: String, _ language: AppLanguage) -> String { language.t("Distilling \(what)", "正在提炼\(spaced(what, before: true, after: false))") }
    /// Under a notebook this phone hasn’t used. Google tells no more. what: Dec 3. Not: Updated
    public static func createdOn(_ what: String, _ language: AppLanguage) -> String { language.t("Created \(what)", "创建于 \(what)") }
    /// Under a notebook it has. what: 2h ago. Not: Last sync
    public static func syncedAgo(_ what: String, _ language: AppLanguage) -> String { language.t("Synced \(what)", "\(spaced(what, before: false, after: true))同步过") }
    /// Under the two ways. what: the computer. Not: Host offline
    public static func distillNeeds(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) is offline. AI distill needs it.", "\(what) 已离线，AI 提炼需要它。") }
    /// Too many at once. It waits by itself. what: 15s. Not: Rate limit, Too many requests
    public static func googleBusy(_ what: String, _ language: AppLanguage) -> String { language.t("Google is busy. Trying again in \(what)", "Google 正忙，\(spaced(what, before: false, after: true))后重试") }
    /// The kind of a file, under its name. what: Word. Not: .docx
    public static func whatDocument(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) document", "\(what) 文档") }
    /// A plugin the agent offers, as a card. what: its name. Not: Extension
    public static func whatPlugin(_ what: String, _ language: AppLanguage) -> String { language.t("\(what) plugin", "\(what) 插件") }
    /// The line under No plugins yet, No skills yet, No rules yet, No custom agents yet. what: the computer’s name. Not: The title alone
    public static func addInAntigravity(_ what: String, _ language: AppLanguage) -> String { language.t("Add them in Antigravity on \(what).", "请在 \(what) 的 Antigravity 中添加。") }
    /// In Chinese a space stands between a Chinese word and a Latin letter or a number.
    private static func spaced(_ what: String, before: Bool, after: Bool) -> String {
        func isLatin(_ character: Character?) -> Bool { character.map { $0.isASCII && ($0.isLetter || $0.isNumber) } ?? false }
        return (before && isLatin(what.first) ? " " : "") + what + (after && isLatin(what.last) ? " " : "")
    }
    /// 7, 99+
    public static func short(_ count: Int) -> String { count > 99 ? "99+" : "\(count)" }
}

/// Every time the app shows. Made when it is shown, from the time itself, so it never gets old.
public enum PocketIonTime {
    public enum Style: Sendable {
        /// Alone at the right of a row: 5m
        case row
        /// In a line with other words: 5m ago
        case line
        /// For VoiceOver: 5 minutes ago
        case voice
    }

    /// Seconds. A page that shows times makes them again this often while it is on the screen.
    public static let every: Double = 60
    /// Seconds. Two clocks are never quite the same: up to this far ahead of the phone’s is now, more isn’t shown.
    public static let ahead: Int = 60

    /// `ago` for a time that may be missing. nil, so no text and no space for it, when there is none or it is in the future.
    public static func agoOrNil(
        _ then: Date?, now: Date = Date(), timeZone: TimeZone = .current, style: Style = .row, _ language: AppLanguage
    ) -> String? {
        guard let then, isKnown(then, now: now) else { return nil }
        return ago(then, now: now, timeZone: timeZone, style: style, language)
    }

    /// False for a time that is missing (nil, 1970 or before) or in the future.
    public static func isKnown(_ then: Date?, now: Date = Date()) -> Bool {
        guard let then else { return false }
        let at = then.timeIntervalSince1970.rounded(.down)
        return at > 0 && at <= now.timeIntervalSince1970.rounded(.down) + Double(ahead)
    }

    public static func ago(
        _ then: Date, now: Date = Date(), timeZone: TimeZone = .current, style: Style = .row, _ language: AppLanguage
    ) -> String {
        ago(
            thenSeconds: Int(then.timeIntervalSince1970.rounded(.down)),
            nowSeconds: Int(now.timeIntervalSince1970.rounded(.down)),
            utcOffsetSeconds: timeZone.secondsFromGMT(for: now),
            style: style, language
        )
    }

    static func ago(thenSeconds: Int, nowSeconds: Int, utcOffsetSeconds: Int, style: Style, _ language: AppLanguage) -> String {
        let gone = max(0, nowSeconds - thenSeconds)
        let dayThen = floorDiv(thenSeconds + utcOffsetSeconds, 86_400)
        let dayNow = floorDiv(nowSeconds + utcOffsetSeconds, 86_400)
        let days = max(0, dayNow - dayThen)
        func unit(_ n: Int, _ short: String, _ long: String, _ han: String) -> String {
            let english: String
            switch style {
            case .row: english = "\(n)\(short)"
            case .line: english = "\(n)\(short) ago"
            case .voice: english = "\(n) \(long)\(n == 1 ? "" : "s") ago"
            }
            return language.t(english, "\(n) \(han)前")
        }
        if gone < 60 { return language.t(style == .row ? "now" : "just now", "刚刚") }
        if gone < 3_600 { return unit(gone / 60, "m", "minute", "分钟") }
        if days == 0 || gone < 43_200 { return unit(gone / 3_600, "h", "hour", "小时") }
        if days == 1 { return language.t(style == .row ? "Yesterday" : "yesterday", "昨天") }
        if days < 7 { return unit(days, "d", "day", "天") }
        let (year, month, day) = civil(dayThen)
        let sameYear = year == civil(dayNow).year
        let name = (style == .voice ? monthsFull : months)[month - 1]
        return language.t(
            sameYear ? "\(name) \(day)" : "\(name) \(day), \(year)",
            sameYear ? "\(month)月\(day)日" : "\(year)年\(month)月\(day)日"
        )
    }

    /// While it runs: 0:42, 6:12, 1:04:09
    public static func clock(_ seconds: Int) -> String {
        let s = max(0, seconds)
        let two = { (n: Int) in n < 10 ? "0\(n)" : "\(n)" }
        return s >= 3_600 ? "\(s / 3_600):\(two(s / 60 % 60)):\(two(s % 60))" : "\(s / 60):\(two(s % 60))"
    }

    /// How long it took: 42s, 6m, 1h 4m. `.voice` says it in full: 1 hour 4 minutes
    public static func took(_ seconds: Int, style: Style = .row, _ language: AppLanguage) -> String {
        func unit(_ n: Int, _ short: String, _ long: String, _ han: String) -> String {
            language.t(style == .voice ? "\(n) \(long)\(n == 1 ? "" : "s")" : "\(n)\(short)", "\(n) \(han)")
        }
        let s = max(0, seconds)
        if s < 60 { return unit(s, "s", "second", "秒") }
        let h = s / 3_600, m = s / 60 % 60
        let minutes = unit(m, "m", "minute", "分钟")
        if h == 0 { return minutes }
        let hours = unit(h, "h", "hour", "小时")
        return m == 0 ? hours : "\(hours) \(minutes)"
    }

    /// `took` for milliseconds: whole seconds, at least one. nil when nobody measured it.
    public static func tookOrNil(milliseconds: Int?, style: Style = .row, _ language: AppLanguage) -> String? {
        guard let milliseconds, milliseconds > 0 else { return nil }
        return took(max(1, milliseconds / 1_000), style: style, language)
    }

    private static let months = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
    private static let monthsFull = [
        "January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December",
    ]

    private static func floorDiv(_ a: Int, _ b: Int) -> Int { a >= 0 ? a / b : (a - b + 1) / b }

    /// Year, month and day of a day counted from 1970-01-01.
    private static func civil(_ days: Int) -> (year: Int, month: Int, day: Int) {
        let z = days + 719_468
        let era = floorDiv(z, 146_097)
        let doe = z - era * 146_097
        let yoe = (doe - doe / 1_460 + doe / 36_524 - doe / 146_096) / 365
        let doy = doe - (365 * yoe + yoe / 4 - yoe / 100)
        let mp = (5 * doy + 2) / 153
        let month = mp < 10 ? mp + 3 : mp - 9
        return (yoe + era * 400 + (month <= 2 ? 1 : 0), month, doy - (153 * mp + 2) / 5 + 1)
    }
}
