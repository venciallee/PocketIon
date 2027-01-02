#!/usr/bin/env python3
"""The design standard, from one file to both apps.

Edit only specs/ue/ue-spec.json, then run

    python3 scripts/render-ue-spec.py            write everything below
    python3 scripts/render-ue-spec.py --check    CI: nothing below differs from the JSON

It writes
  - PocketIonSpec.swift and its tests   sizes, colours, waits, motion, words, time and states for every Apple target
  - UeSpec.kt and its tests             the same for Android and shared code
  - docs/ue/STANDARD.md                 the standard to read, for people and agents

The boards in docs/ue/source read the same JSON, and verification/verify_ui_standard.py takes its words and parts from it.
"""
from __future__ import annotations

import argparse
import json
import math
import re
import sys
from datetime import datetime, timezone
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SPEC = ROOT / "specs/ue/ue-spec.json"
ICON_SPEC = ROOT / "assets/brand/icon-spec.json"
SWIFT = "apps/ios/Packages/AntigravityData/Sources/AntigravityData/Generated/PocketIonSpec.swift"
SWIFT_TEST = "apps/ios/Packages/AntigravityData/Tests/AntigravityDataTests/PocketIonSpecTests.swift"
KOTLIN = "shared/core-model/src/commonMain/kotlin/dev/antigravity/shared/model/UeSpec.kt"
KOTLIN_TEST = "shared/core-model/src/commonTest/kotlin/dev/antigravity/shared/model/UeSpecTest.kt"
TEXT = "docs/ue/STANDARD.md"
HEAD = "Made from specs/ue/ue-spec.json by scripts/render-ue-spec.py. Don't edit: change the JSON and run the script."

MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"]
MONTHS_FULL = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"]


# ------------------------------------------------------------------ time, as both platforms do it
def ago(then: int, now: int, offset: int, style: str, zh: bool) -> str:
    """Seconds since 1970, the phone's offset from UTC in seconds. style: row, line or voice."""
    gone = max(0, now - then)
    day_then, day_now = (then + offset) // 86400, (now + offset) // 86400
    days = max(0, day_now - day_then)

    def unit(n: int, short: str, long: str, han: str) -> str:
        if zh:
            return f"{n} {han}前"
        if style == "voice":
            return f"{n} {long}{'' if n == 1 else 's'} ago"
        return f"{n}{short}" + (" ago" if style == "line" else "")

    if gone < 60:
        return "刚刚" if zh else "now" if style == "row" else "just now"
    if gone < 3600:
        return unit(gone // 60, "m", "minute", "分钟")
    if days == 0 or gone < 12 * 3600:
        return unit(gone // 3600, "h", "hour", "小时")
    if days == 1:
        return "昨天" if zh else "Yesterday" if style == "row" else "yesterday"
    if days < 7:
        return unit(days, "d", "day", "天")
    a, b = datetime.fromtimestamp(then + offset, timezone.utc), datetime.fromtimestamp(now + offset, timezone.utc)
    if zh:
        return f"{a.month}月{a.day}日" if a.year == b.year else f"{a.year}年{a.month}月{a.day}日"
    month = (MONTHS_FULL if style == "voice" else MONTHS)[a.month - 1]
    return f"{month} {a.day}" if a.year == b.year else f"{month} {a.day}, {a.year}"


def known(then: int, now: int, ahead: int) -> bool:
    """A time that is missing (0) or in the future shows nothing. Two clocks are never quite the same: a little ahead is now."""
    return 0 < then <= now + ahead


def took_ms(ms: int | None, zh: bool) -> str | None:
    return None if ms is None or ms <= 0 else took(max(1, ms // 1000), zh)


def clock(seconds: int) -> str:
    s = max(0, seconds)
    return f"{s // 3600}:{s // 60 % 60:02}:{s % 60:02}" if s >= 3600 else f"{s // 60}:{s % 60:02}"


def took(seconds: int, zh: bool, style: str = "row") -> str:
    def unit(n: int, short: str, long: str, han: str) -> str:
        if zh:
            return f"{n} {han}"
        return f"{n} {long}{'' if n == 1 else 's'}" if style == "voice" else f"{n}{short}"

    s = max(0, seconds)
    if s < 60:
        return unit(s, "s", "second", "秒")
    h, m = s // 3600, s // 60 % 60
    minutes = unit(m, "m", "minute", "分钟")
    if h == 0:
        return minutes
    hours = unit(h, "h", "hour", "小时")
    return hours if m == 0 else f"{hours} {minutes}"


def at(text: str) -> int:
    return int(datetime.fromisoformat(text + "+00:00").timestamp())


NOW = "2026-03-10 09:30:00"
# then, now, offset in hours
AGO_CASES = [
    ("2026-03-10 09:29:30", NOW, 0), ("2026-03-10 09:31:00", NOW, 0), ("2026-03-10 09:29:00", NOW, 0), ("2026-03-10 09:25:00", NOW, 0),
    ("2026-03-10 08:30:00", NOW, 0), ("2026-03-10 00:10:00", NOW, 0), ("2026-03-09 23:50:00", NOW, 0), ("2026-03-09 21:00:00", NOW, 0),
    ("2026-03-09 08:00:00", NOW, 0), ("2026-03-09 23:50:00", "2026-03-10 00:10:00", 0), ("2026-03-08 23:00:00", NOW, 0), ("2026-03-04 10:00:00", NOW, 0),
    ("2026-03-03 10:00:00", NOW, 0), ("2026-01-05 10:00:00", NOW, 0), ("2025-12-19 10:00:00", NOW, 0), ("2024-02-29 12:00:00", NOW, 0),
    ("2026-03-08 17:00:00", NOW, 8), ("2026-03-08 15:00:00", NOW, 8), ("2026-03-09 03:00:00", NOW, -7),
]
CLOCK_CASES = [0, 42, 372, 3599, 3849]
TOOK_CASES = [0, 1, 42, 60, 372, 3600, 3849, 7200]
TOOK_MS_CASES = [None, -1, 0, 450, 2400, 59999, 372000]
# then: missing, 1970, one minute ahead, a second more, yesterday 23:50 at 00:10, a row that said now, a minute later
KNOWN_CASES = [(0, NOW), (-86400, NOW), ("2026-03-10 09:31:00", NOW), ("2026-03-10 09:31:01", NOW), ("2026-03-09 23:50:00", "2026-03-10 00:10:00"),
               ("2026-03-10 09:29:30", NOW), ("2026-03-10 09:29:30", "2026-03-10 09:31:00")]


# ------------------------------------------------------------------ helpers
def up(key: str) -> str:
    return re.sub(r"(?<=[a-z0-9])(?=[A-Z])", "_", key).upper()


def cap(key: str) -> str:
    return key[0].upper() + key[1:]


def q(text: str) -> str:
    return '"' + text.replace("\\", "\\\\").replace('"', '\\"').replace("$", "\\$") + '"'


def sq(text: str) -> str:
    return '"' + text.replace("\\", "\\\\").replace('"', '\\"') + '"'


def beside(zh: str, call: str) -> str:
    """How {what} is written into a Chinese sentence: with `call` where it touches a Chinese character."""
    before, after = zh.split("{what}")
    is_han = [bool(re.search(p, s)) for p, s in ((r"[\u4e00-\u9fff]$", before), (r"^[\u4e00-\u9fff]", after))]
    return call.format(*(str(x).lower() for x in is_han)) if any(is_han) else "what"


def num(value: float | None) -> str:
    """None: this platform's own part decides, so it has no number of ours."""
    return "the system’s" if value is None else f"{value:g}"


def timed(template: str, d: dict) -> str:
    return template.strip("\n").replace("@EVERY@", str(d["time"]["every"])).replace("@AHEAD@", str(d["time"]["ahead"]))


# ------------------------------------------------------------------ Swift
def swift(d: dict) -> str:
    o = [f"// {HEAD}", "", "import CoreGraphics", "import Foundation", "", "/// Sizes, colours, waits and motion. One use, one value. Pick by use, not by number.",
         "public enum PocketIonSpec {"]
    for group, items in d["size"].items():
        if all(ios is None for _, ios, _ in items.values()):
            continue
        o.append(f"    public enum {cap(group)} {{")
        for k, (use, ios, _) in items.items():
            o += [f"        /// {use}", f"        public static let {k}: CGFloat = {num(ios)}"] if ios is not None else []
        o += ["    }", ""]
    o += ["    /// The only distances there are.", f"    public static let steps: [CGFloat] = {d['steps']}", "", "    /// From here on a list or a row looks different", "    public enum Limit {"]
    for k, (use, n) in d["limit"].items():
        o += [f"        /// {use}", f"        public static let {k}: Int = {n}"]
    o += ["    }", "", "    /// Grey bars, where a list will be. Heights in points, widths and opacity as shares of 1", "    public enum Bars {"]
    for k, (use, v, unit) in d["bars"].items():
        kind = "[CGFloat]" if isinstance(v, list) else "Int" if unit == "n" else "CGFloat" if unit == "pt" else "Double"
        o += [f"        /// {use}", f"        public static let {k}: {kind} = {'[' + ', '.join(map(num, v)) + ']' if isinstance(v, list) else num(v)}"]
    o += ["    }", "", "    /// 0xRRGGBB", "    public enum Palette {"]
    for k, (use, light, dark) in d["color"].items():
        o += [f"        /// {use}", f"        public static let {k}Light: UInt32 = 0x{light[1:]}", f"        public static let {k}Dark: UInt32 = 0x{dark[1:]}"]
    for k, (use, light, dark) in d["accent"].items():
        o.append(f"        /// {use}")
        for name, pair in (("Light", light), ("Dark", dark)):
            o += [f"        public static let {k}{name}: UInt32 = 0x{pair[0][1:]}", f"        public static let {k}Text{name}: UInt32 = 0x{pair[1][1:]}"]
    o += ["    }", "", "    /// Seconds", "    public enum Wait {"]
    for k, (ms, _, use, what) in d["wait"].items():
        o += [f"        /// {use}. {what}", f"        public static let {k}: Double = {num(ms / 1000)}"]
    o += ["    }", "", "    /// Milliseconds a toast stays", "    public enum Toast {"]
    o += [f"        public static let {k}: UInt64 = {v}" for k, v in d["toast"].items()]
    o += ["    }", "", "    /// What a finger on it does", "    public enum Press {"]
    for k, (use, scale, opacity) in d["press"].items():
        o += [f"        /// {use}", f"        public static let {k}Scale: CGFloat = {num(scale)}", f"        public static let {k}Opacity: Double = {num(opacity)}"]
    o += ["    }", "", "    /// The brand mark: a ring with a gap at the top right, >_ in it, and in the gap a dot for what needs a look", "    public enum Mark {"]
    for k, (use, value) in d["mark"].items():
        o += [f"        /// {use}", f"        public static let {k}: CGFloat = {num(value)}"]
    o += ["    }", ""] + swift_motion(d["motion"]) + ["}", ""]

    states = d["states"]
    o += ["/// What a conversation says about itself, the same in lists, the mark, the island, widgets, the Watch and notifications.",
          "public enum PocketIonConversationState: String, CaseIterable, Sendable {"]
    o += [f"    case {s['key']}" for s in states]
    o += ["", "    /// Same names as the accent slots of the design system.", "    public enum Accent: String, CaseIterable, Sendable {"]
    o += [f"        case {a}" for a in dict.fromkeys(s["accent"] for s in states if s["accent"])]
    o += ["    }", "", "    /// The first that is true. Not connected takes the place of needs you and running only: the others can't get old.",
          "    public static func of(needsYou: Bool, running: Bool, failed: Bool, unread: Bool, connected: Bool = true) -> Self {",
          "        if needsYou || running { return connected ? (needsYou ? .needsYou : .running) : .notConnected }",
          "        return failed ? .failed : unread ? .unread : .read", "    }", "",
          "    /// The dot on the mark and in a list, the word, the count. nil: no dot, no colour.", "    public var accent: Accent? {", "        switch self {"]
    o += [f"        case .{s['key']}: return {'.' + s['accent'] if s['accent'] else 'nil'}" for s in states]
    o += ["        }", "    }"]
    for name, doc in (("word", "What it says. nil: nothing, or for running the step it is at."), ("voice", "What VoiceOver says.")):
        o += ["", f"    /// {doc}", f"    public func {name}(_ language: AppLanguage) -> String? {{", "        switch self {"]
        o += [f"        case .{s['key']}: return " + (f"language.t({sq(s[name][0])}, {sq(s[name][1])})" if s[name] else "nil") for s in states]
        o += ["        }", "    }"]
    o += ["}", "", "/// Words that are the same everywhere. A new sentence takes its nouns from docs/ue/STANDARD.md.", "public enum PocketIonWords {"]
    for k, (en, zh, use, never) in d["words"]["fixed"].items():
        o += [f"    /// {use}. Not: {never}", f"    public static func {k}(_ language: AppLanguage) -> String {{ language.t({sq(en)}, {sq(zh)}) }}"]
    for k, (one, many, zh) in d["words"]["counts"].items():
        f = lambda s: sq(s).replace("{n}", "\\(count)")
        o.append(f"    public static func {k}(_ count: Int, _ language: AppLanguage) -> String {{ language.t(" + (f(one) if one == many else f"count == 1 ? {f(one)} : {f(many)}") + f", {f(zh)}) }}")
    for k, (en, zh, use, never) in d["words"]["patterns"].items():
        f = lambda s, call="what": sq(s).replace("{what}", f"\\({call})")
        o += [f"    /// {use}. Not: {never}", f"    public static func {k}(_ what: String, _ language: AppLanguage) -> String {{ language.t({f(en)}, {f(zh, beside(zh, 'spaced(what, before: {}, after: {})'))}) }}"]
    o += ["    /// In Chinese a space stands between a Chinese word and a Latin letter or a number.", "    private static func spaced(_ what: String, before: Bool, after: Bool) -> String {",
          "        func isLatin(_ character: Character?) -> Bool { character.map { $0.isASCII && ($0.isLetter || $0.isNumber) } ?? false }",
          "        return (before && isLatin(what.first) ? \" \" : \"\") + what + (after && isLatin(what.last) ? \" \" : \"\")", "    }"]
    o += ["    /// 7, 99+", "    public static func short(_ count: Int) -> String { count > 99 ? \"99+\" : \"\\(count)\" }", "}", "", timed(SWIFT_TIME, d), ""]
    return "\n".join(o)


SWIFT_KEYWORDS = frozenset({
    "associatedtype", "class", "deinit", "enum", "extension", "fileprivate", "func", "import",
    "init", "inout", "internal", "let", "open", "operator", "private", "precedencegroup",
    "protocol", "public", "rethrows", "static", "struct", "subscript", "typealias", "var",
    "break", "case", "catch", "continue", "default", "defer", "do", "else", "fallthrough",
    "for", "guard", "if", "in", "repeat", "return", "throw", "switch", "where", "while",
    "as", "false", "is", "nil", "self", "Self", "super", "throws", "true", "try",
})


def swift_ident(name: str) -> str:
    return f"`{name}`" if name in SWIFT_KEYWORDS else name


def swift_motion(m: dict) -> list[str]:
    o = ["    /// What moves, and how. Seconds, points, shares of 1 and degrees.", "    public enum Motion {", "        public enum Spring {"]
    for k, (use, response, damping, _) in m["spring"].items():
        o += [f"            /// {use}", f"            public static let {k}Response: Double = {num(response)}", f"            public static let {k}Damping: Double = {num(damping)}"]
    o += ["        }", "", "        /// Cubic curves: x1, y1, x2, y2", "        public enum Curve {"]
    for k, (use, *c) in m["curve"].items():
        o += [f"            /// {use}", f"            public static let {swift_ident(k)}: [Double] = [{', '.join(map(num, c))}]"]
    for group, items in m["value"].items():
        o += ["        }", "", f"        public enum {cap(group)} {{"]
        for k, (use, v, unit) in items.items():
            value = f"Int = {v}" if unit == "n" else f"CGFloat = {num(v)}" if unit in ("pt", "px", "x") else f"Double = {num(v / 1000 if unit == 'ms' else v)}"
            o += [f"            /// {use}", f"            public static let {swift_ident(k)}: {value}"]
    return o + ["        }", "    }"]


SWIFT_TIME = r'''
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
    public static let every: Double = @EVERY@
    /// Seconds. Two clocks are never quite the same: up to this far ahead of the phone’s is now, more isn’t shown.
    public static let ahead: Int = @AHEAD@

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
'''


# ------------------------------------------------------------------ Kotlin
def kotlin(d: dict) -> str:
    o = [f"// {HEAD}", "", "package dev.antigravity.shared.model", "", "/** Sizes, colours, waits and motion. One use, one value. Pick by use, not by number. Sizes are Android's, in dp. */",
         "public object UeSpec {"]
    for group, items in d["size"].items():
        o.append(f"    public object {cap(group)} {{")
        for k, (use, _, android) in items.items():
            o += [f"        /** {use} */", f"        public const val {up(k)}: Int = {num(android)}"] if android is not None else []
        o += ["    }", ""]
    o += ["    /** The only distances there are. */", f"    public val steps: List<Int> = listOf({', '.join(map(str, d['steps']))})", "", "    /** From here on a list or a row looks different */", "    public object Limit {"]
    for k, (use, n) in d["limit"].items():
        o += [f"        /** {use} */", f"        public const val {up(k)}: Int = {n}"]
    o += ["    }", "", "    /** Grey bars, where a list will be. Heights in dp, widths and opacity as shares of 1 */", "    public object Bars {"]
    for k, (use, v, unit) in d["bars"].items():
        o += [f"        /** {use} */", f"        public val {k}: List<Float> = listOf({', '.join(num(x) + 'f' for x in v)})" if isinstance(v, list)
              else f"        public const val {up(k)}: " + (f"Float = {num(v)}f" if unit == "x" else f"Int = {num(v)}")]
    o += ["    }", "", "    /** 0xAARRGGBB */", "    public object Palette {"]
    for k, (use, light, dark) in d["color"].items():
        o += [f"        /** {use} */", f"        public const val {up(k)}_LIGHT: Long = 0xFF{light[1:]}", f"        public const val {up(k)}_DARK: Long = 0xFF{dark[1:]}"]
    for k, (use, light, dark) in d["accent"].items():
        o.append(f"        /** {use} */")
        for name, pair in (("LIGHT", light), ("DARK", dark)):
            o += [f"        public const val {up(k)}_{name}: Long = 0xFF{pair[0][1:]}", f"        public const val {up(k)}_TEXT_{name}: Long = 0xFF{pair[1][1:]}"]
    o += ["    }", "", "    /** Milliseconds */", "    public object Wait {"]
    for k, (ms, _, use, what) in d["wait"].items():
        o += [f"        /** {use}. {what} */", f"        public const val {up(k)}: Long = {ms}L"]
    o += ["    }", "", "    /** Milliseconds a toast stays */", "    public object Toast {"]
    o += [f"        public const val {up(k)}: Long = {v}L" for k, v in d["toast"].items()]
    o += ["    }", "", "    /** The brand mark: a ring with a gap at the top right, >_ in it, and in the gap a dot for what needs a look */", "    public object Mark {"]
    for k, (use, value) in d["mark"].items():
        o += [f"        /** {use} */", f"        public const val {up(k)}: Float = {num(value)}f"]
    o += ["    }", ""] + kotlin_motion(d["motion"]) + ["}", ""]

    states = d["states"]
    accents = list(dict.fromkeys(s["accent"] for s in states if s["accent"]))
    o += ["/** What a conversation says about itself, the same in lists, the mark, widgets and notifications. */", "public enum class UeConversationState(", "    /** The dot on the mark and in a list, the word, the count. null: no dot, no colour. */", "    public val accent: Accent?,", ") {"]
    o += [f"    {up(s['key'])}({'Accent.' + up(s['accent']) if s['accent'] else 'null'}){';' if s is states[-1] else ','}" for s in states]
    o += ["", "    /** Same names as the accent slots of the design system. */", f"    public enum class Accent {{ {', '.join(up(a) for a in accents)} }}"]
    for name, doc in (("word", "What it says. null: nothing, or for running the step it is at."), ("voice", "What TalkBack says.")):
        o += ["", f"    /** {doc} */", f"    public fun {name}(language: AppLanguage): String? = when (this) {{"]
        o += [f"        {up(s['key'])} -> " + (f"language.t({q(s[name][0])}, {q(s[name][1])})" if s[name] else "null") for s in states]
        o += ["    }"]
    o += ["", "    public companion object {", "        /** The first that is true. Not connected takes the place of needs you and running only: the others can't get old. */",
          "        public fun of(needsYou: Boolean, running: Boolean, failed: Boolean, unread: Boolean, connected: Boolean = true): UeConversationState = when {",
          "            (needsYou || running) && !connected -> NOT_CONNECTED", "            needsYou -> NEEDS_YOU", "            running -> RUNNING", "            failed -> FAILED", "            unread -> UNREAD", "            else -> READ",
          "        }", "    }", "}", "", "/** Words that are the same everywhere. A new sentence takes its nouns from docs/ue/STANDARD.md. */", "public object UeWords {"]
    for k, (en, zh, use, never) in d["words"]["fixed"].items():
        o += [f"    /** {use}. Not: {never} */", f"    public fun {k}(language: AppLanguage): String = language.t({q(en)}, {q(zh)})"]
    for k, (one, many, zh) in d["words"]["counts"].items():
        f = lambda s: q(s).replace("{n}", "$count")
        o.append(f"    public fun {k}(count: Int, language: AppLanguage): String = language.t(" + (f(one) if one == many else f"if (count == 1) {f(one)} else {f(many)}") + f", {f(zh)})")
    for k, (en, zh, use, never) in d["words"]["patterns"].items():
        f = lambda s, call="what": q(s).replace("{what}", "${" + call + "}")
        o += [f"    /** {use}. Not: {never} */", f"    public fun {k}(what: String, language: AppLanguage): String = language.t({f(en)}, {f(zh, beside(zh, 'spaced(what, before = {}, after = {})'))})"]
    o += ["    /** In Chinese a space stands between a Chinese word and a Latin letter or a number. */", "    private fun spaced(what: String, before: Boolean, after: Boolean): String {",
          "        fun isLatin(character: Char?) = character != null && character.code < 128 && character.isLetterOrDigit()",
          "        return (if (before && isLatin(what.firstOrNull())) \" \" else \"\") + what + (if (after && isLatin(what.lastOrNull())) \" \" else \"\")", "    }"]
    o += ["    /** 7, 99+ */", "    public fun short(count: Int): String = if (count > 99) \"99+\" else \"$count\"", "}", "", timed(KOTLIN_TIME, d), ""]
    return "\n".join(o)


def kotlin_motion(m: dict) -> list[str]:
    o = ["    /** What moves, and how. Milliseconds, dp, shares of 1 and degrees. */", "    public object Motion {",
         "        /** For Compose: damping ratio and stiffness. Where Material has one for it, that one is named and wins. */", "        public object Spring {"]
    for k, (use, response, damping, material) in m["spring"].items():
        o += [f"            /** {use}{'. Material: ' + material if material else ''} */", f"            public const val {up(k)}_DAMPING: Float = {num(damping)}f",
              f"            public const val {up(k)}_STIFFNESS: Float = {num(round((6.283185307 / response) ** 2, 1))}f"]
    o += ["        }", "", "        /** Cubic curves: x1, y1, x2, y2 */", "        public object Curve {"]
    for k, (use, *c) in m["curve"].items():
        o += [f"            /** {use} */", f"            public val {k}: List<Float> = listOf({', '.join(num(x) + 'f' for x in c)})"]
    for group, items in m["value"].items():
        o += ["        }", "", f"        public object {cap(group)} {{"]
        for k, (use, v, unit) in items.items():
            o += [f"            /** {use} */", f"            public const val {up(k)}: " + (f"Int = {v}" if unit in ("ms", "n") else f"Float = {num(v)}f")]
    return o + ["        }", "    }"]


KOTLIN_TIME = r'''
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
    public const val EVERY_MS: Long = @EVERY@_000L

    /** Two clocks are never quite the same: up to this far ahead of the phone’s is now, more isn’t shown. */
    public const val AHEAD_MS: Long = @AHEAD@_000L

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
'''


# ------------------------------------------------------------------ the same tests on both sides
def cases() -> list[tuple[int, int, int, str, bool, str]]:
    return [(at(a), at(b), h * 3600, style, zh, ago(at(a), at(b), h * 3600, style, zh)) for a, b, h in AGO_CASES for style in ("row", "line", "voice") for zh in (False, True)]


def known_cases(d: dict) -> list[tuple[int, int, str | None]]:
    seconds = [(a if isinstance(a, int) else at(a), at(b)) for a, b in KNOWN_CASES]
    return [(a, b, ago(a, b, 0, "line", False) if known(a, b, d["time"]["ahead"]) else None) for a, b in seconds]


def swift_test(d: dict) -> str:
    o = [f"// {HEAD}", "", "import Foundation", "import XCTest", "@testable import AntigravityData", "", "final class PocketIonSpecTests: XCTestCase {", "    func testAgo() {",
         "        let cases: [(Int, Int, Int, PocketIonTime.Style, AppLanguage, String)] = ["]
    o += [f"            ({a}, {b}, {h}, .{s}, .{'zhHans' if zh else 'english'}, {sq(x)})," for a, b, h, s, zh, x in cases()]
    o += ["        ]", "        for (then, now, offset, style, language, expected) in cases {",
          "            XCTAssertEqual(PocketIonTime.ago(thenSeconds: then, nowSeconds: now, utcOffsetSeconds: offset, style: style, language), expected)", "        }", "    }", "", "    func testClockAndTook() {"]
    o += [f"        XCTAssertEqual(PocketIonTime.clock({s}), {sq(clock(s))})" for s in CLOCK_CASES]
    for s in TOOK_CASES:
        o += [f"        XCTAssertEqual(PocketIonTime.took({s}, .english), {sq(took(s, False))})", f"        XCTAssertEqual(PocketIonTime.took({s}, .zhHans), {sq(took(s, True))})"]
        o += [f"        XCTAssertEqual(PocketIonTime.took({s}, style: .voice, .{lang}), {sq(took(s, zh, 'voice'))})" for lang, zh in (("english", False), ("zhHans", True))]
    o += ["    }", "", "    func testATimeThatIsMissingOrInTheFutureShowsNothing() {",
          "        func shown(_ then: Int, _ now: Int, _ style: PocketIonTime.Style) -> String? {",
          "            PocketIonTime.agoOrNil(Date(timeIntervalSince1970: Double(then)), now: Date(timeIntervalSince1970: Double(now)), timeZone: TimeZone(secondsFromGMT: 0)!, style: style, .english)",
          "        }", "        XCTAssertNil(PocketIonTime.agoOrNil(nil, .english))", "        XCTAssertNil(PocketIonTime.agoOrNil(.distantPast, .english))", "        XCTAssertNil(PocketIonTime.agoOrNil(.distantFuture, .english))"]
    for a, b, want in known_cases(d):
        o.append(f"        XCTAssertEqual(shown({a}, {b}, .line), {sq(want) if want else 'nil'})")
    for ms in TOOK_MS_CASES:
        for lang, zh in ((".english", False), (".zhHans", True)):
            o.append(f"        XCTAssertEqual(PocketIonTime.tookOrNil(milliseconds: {'nil' if ms is None else ms}, {lang}), {sq(took_ms(ms, zh)) if took_ms(ms, zh) else 'nil'})")
    o += ["    }", "", "    func testTheFirstStateThatIsTrue() {"]
    for args, want in STATE_CASES:
        o.append("        XCTAssertEqual(PocketIonConversationState.of(" + ", ".join(f"{k}: {str(v).lower()}" for k, v in args.items()) + f"), .{want})")
    o += [f"        XCTAssertEqual(PocketIonConversationState.{s['key']}.accent, {'.' + s['accent'] if s['accent'] else 'nil'})" for s in d["states"]]
    return "\n".join(o + ["    }", "}", ""])


STATE_CASES = [
    (dict(needsYou=True, running=True, failed=True, unread=True, connected=True), "needsYou"), (dict(needsYou=False, running=True, failed=True, unread=True, connected=True), "running"),
    (dict(needsYou=False, running=False, failed=True, unread=True, connected=True), "failed"), (dict(needsYou=False, running=False, failed=False, unread=True, connected=True), "unread"),
    (dict(needsYou=False, running=False, failed=False, unread=False, connected=True), "read"), (dict(needsYou=True, running=False, failed=False, unread=False, connected=False), "notConnected"),
    (dict(needsYou=False, running=False, failed=False, unread=True, connected=False), "unread"),
]


def kotlin_test(d: dict) -> str:
    o = [f"// {HEAD}", "", "package dev.antigravity.shared.model", "", "import kotlin.test.Test", "import kotlin.test.assertEquals", "", "class UeSpecTest {",
         "    private class Case(val then: Long, val now: Long, val offset: Int, val style: UeTime.Style, val language: AppLanguage, val expected: String)", "", "    @Test", "    fun ago() {", "        listOf("]
    o += [f"            Case({a}L, {b}L, {h}, UeTime.Style.{s.upper()}, AppLanguage.{'ZH_HANS' if zh else 'ENGLISH'}, {q(x)})," for a, b, h, s, zh, x in cases()]
    o += ["        ).forEach { assertEquals(it.expected, UeTime.ago(it.then * 1_000L, it.now * 1_000L, it.offset, it.language, it.style)) }", "    }", "", "    @Test", "    fun clockAndTook() {"]
    o += [f"        assertEquals({q(clock(s))}, UeTime.clock({s}L))" for s in CLOCK_CASES]
    for s in TOOK_CASES:
        o += [f"        assertEquals({q(took(s, False))}, UeTime.took({s}L, AppLanguage.ENGLISH))", f"        assertEquals({q(took(s, True))}, UeTime.took({s}L, AppLanguage.ZH_HANS))"]
        o += [f"        assertEquals({q(took(s, zh, 'voice'))}, UeTime.took({s}L, AppLanguage.{lang}, UeTime.Style.VOICE))" for lang, zh in (("ENGLISH", False), ("ZH_HANS", True))]
    o += ["    }", "", "    @Test", "    fun aTimeThatIsMissingOrInTheFutureShowsNothing() {",
          "        fun shown(then: Long, now: Long): String? = UeTime.agoOrNull(then * 1_000L, now * 1_000L, 0, AppLanguage.ENGLISH, UeTime.Style.LINE)",
          "        assertEquals(null, UeTime.agoOrNull(null, 1L, 0, AppLanguage.ENGLISH))"]
    for a, b, want in known_cases(d):
        o.append(f"        assertEquals({q(want) if want else 'null'}, shown({a}L, {b}L))")
    for ms in TOOK_MS_CASES:
        for lang, zh in (("ENGLISH", False), ("ZH_HANS", True)):
            o.append(f"        assertEquals({q(took_ms(ms, zh)) if took_ms(ms, zh) else 'null'}, UeTime.tookOrNull({'null' if ms is None else f'{ms}L'}, AppLanguage.{lang}))")
    o += ["    }", "", "    @Test", "    fun theFirstStateThatIsTrue() {"]
    for args, want in STATE_CASES:
        o.append(f"        assertEquals(UeConversationState.{up(want)}, UeConversationState.of(" + ", ".join(f"{k} = {str(v).lower()}" for k, v in args.items()) + "))")
    o += [f"        assertEquals({'UeConversationState.Accent.' + up(s['accent']) if s['accent'] else 'null'}, UeConversationState.{up(s['key'])}.accent)" for s in d["states"]]
    return "\n".join(o + ["    }", "}", ""])


# ------------------------------------------------------------------ the text
def table(head: list[str], rows: list[list]) -> list[str]:
    esc = lambda x: str("" if x is None else x).replace("|", "\\|")
    return ["| " + " | ".join(map(esc, head)) + " |", "|" + "---|" * len(head)] + ["| " + " | ".join(map(esc, r)) + " |" for r in rows] + [""]


def text(d: dict) -> str:
    o = [f"<!-- {HEAD} -->", "<!-- doc-hygiene-allow-long: generated from ue-spec.json, one place to look up every value and rule -->", "", "# The design standard", "",
         "For everyone who draws or builds PocketIon, people and agents. Read this before any change to what the app shows. The pictures are in `docs/ue/system`: `v2-ds-standard` (sizes, colours, states), `v2-ds-parts` (parts), `v2-ds-interaction` (how it behaves, words), `v2-ds-sheets` (popups), `v2-ds-composer-model` (the composer), `v2-ds-chat-render` (what a reply can hold).", "",
         "## What wins", "", "In this order, when two disagree:", ""]
    o += [f"{i}. **{a}.** {b}" for i, (a, b) in enumerate(d["order"], 1)] + ["", d["sameness"], ""]
    p = d["platforms"]
    o += table(p["columns"], p["rows"]) + [" · ".join(f"[{a}]({b})" for a, b in p["links"]), ""]
    o += ["## When the design changes", ""] + table(d["change"]["columns"], d["change"]["rows"])
    o += ["`python3 scripts/render-ue-spec.py` after a change to `specs/ue/ue-spec.json`. CI runs it with `--check`, and `verification/verify_ui_standard.py` counts what is still made by hand: the count only goes down.", ""]
    o += ["### From a picture to the app", "",
          "`docs/ue` holds the newest design and nothing else: one board for one thing, always under the same name. A new drawing replaces the old one, git keeps it.", "",
          "1. **One design PR**, `docs(ue): …`: boards, ue-spec.json and what the script makes from it. Merged, its commit is the version: `git log --oneline -- docs/ue/source` lists them all.",
          "2. **What changed is never written by hand.** `python3 scripts/ue-diff.py <commit>^..<commit>` lists the values with old and new, and the boards that are new, changed or gone, with both pictures side by side. Whoever builds it starts there, not from all boards.",
          "3. **One issue for each change that needs code**: what people see, the boards, what to do, when it is done. A changed value needs none.",
          "4. **One PR for one issue.** It shows the app: a screenshot for each board it names, named after the board, in the same state. `python3 scripts/ue-diff.py --app <folder>` puts them next to the design.",
          "5. **Somebody compares**, design left, app right: places, sizes, words, states, what a tap does. What differs is fixed in the same PR, or the board was wrong and changes.", "",
          "An older design: `git show <commit>:docs/ue/ios/v2-ios-home.png`.", ""]
    o += ["Before a design or a change goes out:", ""] + [f"- {x}" for x in d["check"]] + [""]

    o += ["## Parts", "", "A page is made of these. Each has one component on each platform; a second one for the same use is a mistake.", ""]
    for x in d["parts"]:
        o += [f"### {x['name']}", "", f"{x['use']}. {x['holds']}.", ""] + [f"- {r}" for r in x["rules"]] + ["", f"iPhone `{x['ios']}` · Android `{x['android']}` · Watch {x['watch']}", ""]

    o += ["## Sizes", ""]
    for group, items in d["size"].items():
        o += table([cap(group), "iPhone", "Android", "Name"], [[use, num(i), num(a), f"`{cap(group)}.{k}`"] for k, (use, i, a) in items.items()])
    o += [f"Allowed distances: {', '.join(map(str, d['steps']))}.", ""] + [f"{use}: {n} (`Limit.{k}`)." for k, (use, n) in d["limit"].items()] + [""]
    share = lambda v, u: f"{num(v * 100)} %" if u == "x" else num(v)
    o += table(["Grey bars", "", "Name"], [[use, ", ".join(share(x, u) for x in (v if isinstance(v, list) else [v])), f"`Bars.{k}`"] for k, (use, v, u) in d["bars"].items()]) + ["## Colours", ""]
    o += table(["Name", "For", "Light", "Dark"], [[k, u, a, b] for k, (u, a, b) in d["color"].items()] + [[k, u, " text ".join(dict.fromkeys(a)), " text ".join(dict.fromkeys(b))] for k, (u, a, b) in d["accent"].items()])
    o += ["Colour only with a reason from the last four. What is normal has none.", "", "## States of a conversation", "", "The first that is true. The same in lists, on the mark, in the island, on the Lock Screen, in widgets, on the Watch and in notifications.", ""]
    o += table(["State", "Colour", "Dot", "Word"], [[s["name"], s["accent"] or "none", "yes" if s["dot"] else "no", " · ".join(s["word"]) if s["word"] else ("the step it is at" if s["key"] == "running" else "none")] for s in d["states"]])
    o += ["Not connected takes the place of Needs you and Running only, and makes the whole mark grey. Outside the app it is the last thing known and how long ago, in one line: Not live · 4 of 7, 9m ago. Without a button, a clock or a bar, because nobody knows if they are still true. A number alone in the island is how many cards are inside, live or not. The dot goes out when you open the conversation or mark it as read. Finished is not a state: it is unread, then read.", ""]
    o += ["The mark is always the blue and gold ring with `>_`, only the dot says the state. A ring without `>_` is progress. One colour only where the system gives it, and in grey when it is not connected.", ""]
    o += table(["The mark", "", "Name"], [[use, num(v), f"`Mark.{k}`"] for k, (use, v) in d["mark"].items()])

    o += ["## Where a pull request is", "", "The same on its card under a reply and in Artifacts. The colours are the ones people know from GitHub; as a state, violet says merged and nothing else.", ""]
    o += table(["State", "Colour", "Glyph", "Word"], [[p["name"], p["accent"] or "none", p["glyph"], " · ".join(d["words"]["fixed"][p["word"]][:2]) if p["word"] else "none"] for p in d["pullRequest"]])
    o += ["Not known until GitHub has answered, and when it can’t: never open by guess.", ""]
    o += ["## From a tap to its result", ""] + table(["After", "", "What happens"], [[f"{ms} ms", a, b] for ms, _, a, b in d["wait"].values()])
    o += table(d["result"]["columns"], d["result"]["rows"]) + [f"A toast stays {num(d['toast']['plain'] / 1000)} s, with a button {num(d['toast']['withAction'] / 1000)} s, one that explains in sentences what went wrong {num(d['toast']['notice'] / 1000)} s. With VoiceOver or TalkBack one with a button stays until it is closed.", "", "### Ask first, or undo", ""]
    o += table(["When", "What", "For example"], d["ask"]) + ["### Under the finger", ""] + table(d["touch"]["columns"], d["touch"]["rows"]) + [d["touch"]["note"], ""]
    o += table(["Press", "Scale", "Opacity"], [[u, num(a), num(b)] for u, a, b in d["press"].values()]) + ["That is iPhone. Android has the ripple.", "", "### Gestures", ""] + table(["", ""], d["gesture"])
    o += ["## For everyone", ""] + table(["", ""], d["access"])

    m = d["motion"]
    o += ["## Motion", ""] + table(["", ""], m["rules"])
    o += table(["Spring", "Response", "Damping", "Android", "Name"], [[u, f"{num(a)} s", num(b), t or "the same", f"`Motion.Spring.{k}`"] for k, (u, a, b, t) in m["spring"].items()])
    o += table(["Curve", "x1, y1, x2, y2", "Name"], [[u, ", ".join(map(num, c)), f"`Motion.Curve.{k}`"] for k, (u, *c) in m["curve"].items()])
    unit = lambda v, u: f"{num(v * 100)} %" if u == "x" and v < 1 else f"{num(v)} ×" if u == "x" else f"{num(v)}{' ' + u if u in ('ms', 'px') else '°' if u == 'deg' else ''}"
    for group, items in m["value"].items():
        o += table([cap(group), "", "Name"], [[u, unit(v, n), f"`Motion.{cap(group)}.{k}`"] for k, (u, v, n) in items.items()])

    w = d["words"]
    o += ["## Words", ""] + table(["", ""], w["rules"]) + table(["Say", "说", "It is", "Not"], [[x["en"], x["zh"], x["is"], x["not"]] for x in w["things"]])
    o += table(["Button, state", "", "When", "Not"], [[en, zh, use, never] for en, zh, use, never in w["fixed"].values()] + [[en, zh, use, never] for en, zh, use, never in w["patterns"].values()])
    o += ["## Time and numbers", ""] + table(["Where", "English", "中文"], d["time"]["rules"]) + [d["time"]["note"], "", d["time"]["missing"], ""]
    return "\n".join(o)


# ------------------------------------------------------------------ run
def mark_errors(d: dict) -> list[str]:
    """The app icons are drawn from icon-spec.json, so the mark in the app has to be that one."""
    icon = json.loads(ICON_SPEC.read_text(encoding="utf-8"))["mark"]
    x1, y1, radius, x2, y2 = map(float, re.fullmatch(r"M([\d.]+) ([\d.]+)A([\d.]+) [\d.]+ 0 1 1 ([\d.]+) ([\d.]+)", icon["ringPath"]).groups())
    middle = icon["viewBox"] / 2
    start, end = (math.degrees(math.atan2(y - middle, x - middle)) for x, y in ((x1, y1), (x2, y2)))
    dot = icon["statusDot"]
    drawn = {"grid": icon["viewBox"], "line": icon["strokeWidthDefault"], "watchLine": icon["strokeWidthWatch"], "radius": radius,
             "start": round(start), "sweep": round((end - start) % 360), "dot": dot["r"] * 2, "dotX": dot["cx"], "dotY": dot["cy"]}
    return [f"mark.{k} is {num(v)}, icon-spec.json draws {num(drawn[k])}" for k, (_, v) in d["mark"].items() if num(v) != num(drawn[k])]


def outputs(d: dict) -> dict[str, str]:
    return {SWIFT: swift(d), SWIFT_TEST: swift_test(d), KOTLIN: kotlin(d), KOTLIN_TEST: kotlin_test(d), TEXT: text(d)}


def main() -> int:
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--check", action="store_true")
    args = ap.parse_args()
    d = json.loads(SPEC.read_text(encoding="utf-8"))
    if wrong := mark_errors(d):
        print("✗ The mark is not the one of assets/brand/icon-spec.json\n  " + "\n  ".join(wrong))
        return 1
    stale = []
    for name, body in outputs(d).items():
        path = ROOT / name
        if path.exists() and path.read_text(encoding="utf-8") == body:
            continue
        stale.append(name)
        if not args.check:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(body, encoding="utf-8")
    if args.check and stale:
        print("✗ These don't match specs/ue/ue-spec.json. Run python3 scripts/render-ue-spec.py\n  " + "\n  ".join(stale))
        return 1
    print("✓ The design standard: " + ("everything matches" if args.check or not stale else f"{len(stale)} files written"))
    return 0


if __name__ == "__main__":
    sys.exit(main())
