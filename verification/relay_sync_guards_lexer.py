#!/usr/bin/env python3
'''Comment/string/regex lexer and bracket-balance helpers for relay sync guards.

Supports Kotlin, Java, and Swift comments (single-line `//` and nested `/* ... */`
for Kotlin/Swift), double-quoted strings, triple-quoted multiline strings, Kotlin/Java
character literals, Swift raw strings with any number of `#` delimiters (`#"..."#`,
`##"..."##`, `#"""..."""#`), and Swift extended regex literals (`#/.../#`).

Bare Swift regex literals (`/.../`) are intentionally not disambiguated from division;
callers check `brackets_balanced(masked)` and fall back to `strip_line_comments_only`
whenever brackets do not balance.
'''

from __future__ import annotations

import re

_PLAIN_TOP_RE = re.compile(r"[^/\"'#]+")
_PLAIN_NESTED_RE = re.compile(r"[^/\"'#(){}]+")
_LINE_COMMENT_RE = re.compile(r"[^\n]*")
_BLOCK_COMMENT_CHUNK_RE = re.compile(r"[^/*\n]+")
_STR_CHUNK_RE = re.compile(r"[^\"\\\n$]+")
_RAW_STR_CHUNK_RE = re.compile(r"[^\"\\$]+")
_LINE_COMMENT_STRIP_RE = re.compile(r"(?<!:)//[^\n]*")

_BRACKET_PAIRS = {")": "(", "]": "[", "}": "{"}


def _blank_preserve_newlines(chunk: str) -> str:
    return re.sub(r"[^\n]", " ", chunk)


class _Lexer:
    """Single-pass source lexer that blanks comments and optionally string/regex bodies."""

    def __init__(self, source: str, *, lang: str, mask_strings: bool) -> None:
        self.source = source
        self.n = len(source)
        self.lang = lang  # "kt" | "java" | "swift"
        self.is_swift = lang == "swift"
        self.is_kotlin = lang == "kt"
        self.nested_block_comments = lang in ("kt", "swift")
        self.mask_strings = mask_strings
        self.out: list[str] = []
        self.i = 0

    def _emit_masked(self, chunk: str) -> None:
        self.out.append(_blank_preserve_newlines(chunk) if self.mask_strings else chunk)

    def _emit_char_masked(self, ch: str) -> None:
        if self.mask_strings:
            self.out.append("\n" if ch == "\n" else " ")
        else:
            self.out.append(ch)

    def run(self) -> str:
        self._scan_code(stop_char=None, open_char=None)
        return "".join(self.out)

    def _scan_code(self, stop_char: str | None, open_char: str | None) -> None:
        plain_re = _PLAIN_TOP_RE if stop_char is None else _PLAIN_NESTED_RE
        nested_depth = 0
        while self.i < self.n:
            m = plain_re.match(self.source, self.i)
            if m is not None:
                self.out.append(m.group(0))
                self.i = m.end()
                if self.i >= self.n:
                    break
            ch = self.source[self.i]
            if stop_char is not None and self._handle_interp_delimiter(ch, stop_char, open_char, nested_depth):
                if ch == open_char:
                    nested_depth += 1
                elif nested_depth == 0:
                    return
                else:
                    nested_depth -= 1
                continue
            self._dispatch_special(ch)

    def _handle_interp_delimiter(
        self,
        ch: str,
        stop_char: str,
        open_char: str | None,
        nested_depth: int,
    ) -> bool:
        if open_char is not None and ch == open_char:
            self.out.append(ch)
            self.i += 1
            return True
        if ch == stop_char:
            self.out.append(ch)
            self.i += 1
            return True
        return False

    def _dispatch_special(self, ch: str) -> None:
        nxt = self.source[self.i + 1] if self.i + 1 < self.n else ""
        if ch == "/" and nxt == "/":
            self._consume_line_comment()
        elif ch == "/" and nxt == "*":
            self._consume_block_comment()
        elif self.is_swift and ch == "#":
            self._consume_swift_hash_literal()
        elif ch == '"' and self.source[self.i : self.i + 3] == '"""':
            self._consume_triple_quoted_string()
        elif ch == '"':
            self._consume_quoted_string()
        elif not self.is_swift and ch == "'":
            self._consume_char_literal()
        else:
            self.out.append(ch)
            self.i += 1

    def _consume_line_comment(self) -> None:
        m = _LINE_COMMENT_RE.match(self.source, self.i)
        assert m is not None
        self.out.append(" " * (m.end() - self.i))
        self.i = m.end()

    def _consume_block_comment(self) -> None:
        self.out.append("  ")
        self.i += 2
        depth = 1
        while self.i < self.n and depth > 0:
            bm = _BLOCK_COMMENT_CHUNK_RE.match(self.source, self.i)
            if bm is not None:
                self.out.append(" " * (bm.end() - self.i))
                self.i = bm.end()
                continue
            c = self.source[self.i]
            c2 = self.source[self.i + 1] if self.i + 1 < self.n else ""
            if self.nested_block_comments and c == "/" and c2 == "*":
                self.out.append("  ")
                depth += 1
                self.i += 2
            elif c == "*" and c2 == "/":
                self.out.append("  ")
                depth -= 1
                self.i += 2
            else:
                self.out.append("\n" if c == "\n" else " ")
                self.i += 1

    def _consume_swift_hash_literal(self) -> None:
        j = self.i
        while j < self.n and self.source[j] == "#":
            j += 1
        pounds = j - self.i
        if j < self.n and self.source[j : j + 3] == '"""':
            self._consume_swift_raw_string(pounds, multiline=True)
        elif j < self.n and self.source[j] == '"':
            self._consume_swift_raw_string(pounds, multiline=False)
        elif j < self.n and self.source[j] == "/":
            self._consume_swift_extended_regex(pounds)
        else:
            self.out.append(self.source[self.i : j])
            self.i = j

    def _consume_swift_raw_string(self, pounds: int, *, multiline: bool) -> None:
        quote = '"""' if multiline else '"'
        open_delim = ("#" * pounds) + quote
        close_delim = quote + ("#" * pounds)
        esc_prefix = "\\" + ("#" * pounds)
        self.out.append(open_delim)
        self.i += len(open_delim)
        while self.i < self.n:
            if not multiline and self.source[self.i] == "\n":
                return
            if self.source.startswith(close_delim, self.i):
                self.out.append(close_delim)
                self.i += len(close_delim)
                return
            if self.source.startswith(esc_prefix, self.i):
                after = self.i + len(esc_prefix)
                if after < self.n and self.source[after] == "(" and self.mask_strings:
                    self.out.append((" " * len(esc_prefix)) + "(")
                    self.i = after + 1
                    self._scan_code(stop_char=")", open_char="(")
                    continue
                end_esc = min(self.n, after + 1)
                self._emit_masked(self.source[self.i : end_esc])
                self.i = end_esc
                continue
            self._emit_char_masked(self.source[self.i])
            self.i += 1

    def _consume_swift_extended_regex(self, pounds: int) -> None:
        open_delim = ("#" * pounds) + "/"
        close_delim = "/" + ("#" * pounds)
        self.out.append(open_delim)
        self.i += len(open_delim)
        while self.i < self.n:
            if self.source.startswith(close_delim, self.i):
                self.out.append(close_delim)
                self.i += len(close_delim)
                return
            self._emit_char_masked(self.source[self.i])
            self.i += 1

    def _consume_triple_quoted_string(self) -> None:
        self.out.append('"""')
        self.i += 3
        while self.i < self.n:
            rm = _RAW_STR_CHUNK_RE.match(self.source, self.i)
            if rm is not None:
                self._emit_masked(rm.group(0))
                self.i = rm.end()
                continue
            if not self.is_kotlin and self.source[self.i] == "\\" and self.i + 1 < self.n:
                if self.is_swift and self.mask_strings and self.source[self.i + 1] == "(":
                    self.out.append(" (")
                    self.i += 2
                    self._scan_code(stop_char=")", open_char="(")
                    continue
                self._emit_masked(self.source[self.i : self.i + 2])
                self.i += 2
                continue
            if self.is_kotlin and self.mask_strings and self.source[self.i : self.i + 2] == "${":
                self.out.append(" {")
                self.i += 2
                self._scan_code(stop_char="}", open_char="{")
                continue
            if self.source[self.i : self.i + 3] == '"""':
                if self.is_kotlin and self.i + 3 < self.n and self.source[self.i + 3] == '"':
                    self._emit_char_masked('"')
                    self.i += 1
                    continue
                self.out.append('"""')
                self.i += 3
                return
            self._emit_char_masked(self.source[self.i])
            self.i += 1

    def _consume_quoted_string(self) -> None:
        self.out.append('"')
        self.i += 1
        while self.i < self.n and self.source[self.i] != "\n":
            sm = _STR_CHUNK_RE.match(self.source, self.i)
            if sm is not None:
                self._emit_masked(sm.group(0))
                self.i = sm.end()
                continue
            c = self.source[self.i]
            if c == "\\" and self.i + 1 < self.n:
                if self.is_swift and self.mask_strings and self.source[self.i + 1] == "(":
                    self.out.append(" (")
                    self.i += 2
                    self._scan_code(stop_char=")", open_char="(")
                    continue
                self._emit_masked(self.source[self.i : self.i + 2])
                self.i += 2
                continue
            if self.is_kotlin and self.mask_strings and self.source[self.i : self.i + 2] == "${":
                self.out.append(" {")
                self.i += 2
                self._scan_code(stop_char="}", open_char="{")
                continue
            if c == '"':
                self.out.append('"')
                self.i += 1
                return
            self._emit_char_masked(c)
            self.i += 1

    def _consume_char_literal(self) -> None:
        self.out.append("'")
        self.i += 1
        while self.i < self.n and self.source[self.i] != "\n":
            c = self.source[self.i]
            if c == "\\" and self.i + 1 < self.n:
                self._emit_masked(self.source[self.i : self.i + 2])
                self.i += 2
                continue
            if c == "'":
                self.out.append("'")
                self.i += 1
                return
            self._emit_char_masked(c)
            self.i += 1


def strip_comments(source: str, *, lang: str, mask_strings: bool = False) -> str:
    """Replace comments (and optionally string/regex interiors) with spaces, keeping line numbers."""
    return _Lexer(source, lang=lang, mask_strings=mask_strings).run()


def strip_line_comments_only(source: str) -> str:
    """Conservative line-based strip removing only `//` line comments (keeps line numbers)."""
    return _LINE_COMMENT_STRIP_RE.sub(lambda m: " " * len(m.group(0)), source)


def brackets_balanced(text: str) -> bool:
    """Return True iff round (), square [], and curly {} brackets balance cleanly."""
    stack: list[str] = []
    for ch in text:
        if ch in "([{":
            stack.append(ch)
        elif ch in ")]}":
            if not stack or stack[-1] != _BRACKET_PAIRS[ch]:
                return False
            stack.pop()
    return not stack


def extract_balanced(text: str, open_idx: int, open_ch: str, close_ch: str) -> tuple[str, int] | None:
    """Return `(inner_text, close_idx)` for balanced `open_ch..close_ch`, skipping quoted strings."""
    depth = 0
    idx = open_idx
    n = len(text)
    while idx < n:
        c = text[idx]
        if c == '"':
            idx += 1
            while idx < n and text[idx] != "\n":
                if text[idx] == "\\" and idx + 1 < n:
                    idx += 2
                    continue
                if text[idx] == '"':
                    idx += 1
                    break
                idx += 1
            continue
        if c == open_ch:
            depth += 1
        elif c == close_ch:
            depth -= 1
            if depth == 0:
                return text[open_idx + 1 : idx], idx
        idx += 1
    return None
