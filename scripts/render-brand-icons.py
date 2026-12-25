#!/usr/bin/env python3
"""Single-Source-of-Truth Brand Icon Sync Engine for PocketIon.

Copyright (c) 2026 PocketIon Contributors. All rights reserved.

Edit ONLY the master files in `assets/brand/`:
  - `assets/brand/icon-spec.json`          (palette, gradients, bloom, splash hex)
  - `assets/brand/app-icon.svg`            (1024x1024 color vector master; or drop `app-icon.png`)
  - `assets/brand/app-icon-monochrome.svg` (1024x1024 monochrome silhouette master)
  - `assets/brand/launch-wordmark.svg`     (200x80 name and line at the bottom of the launch screen)

Then run:
  python3 scripts/render-brand-icons.py

This single command synchronizes EVERY brand icon surface across:
  - iOS AppIcon (Default, Dark, Tinted 1024x1024 opaque sRGB)
  - iOS LaunchScreen assets (`LaunchIcon.imageset` 96pt and `LaunchWordmark.imageset` 200x80pt @2x/@3x + `LaunchBackground.colorset` Any/Dark)
  - iOS in-app preview badge (`AntigravityAppIconPreview@{2x,3x}.png`)
  - Shared Apple SwiftUI vector brand mark (`apps/ios/SharedUI/Brand/AntigravityBrandMark.swift`)
    compiled into iOS App, Live Activity / Dynamic Island, Share Extension, Watch & WatchWidgets
  - Apple Watch AppIcon (1024x1024 opaque sRGB)
  - Android Adaptive Icon (`ic_launcher_background.xml`, `ic_launcher_foreground.xml`, `ic_launcher_monochrome.xml`)
  - Android core-splashscreen foreground, wordmark & day/night colors (`drawable{,-night}/ic_splash_foreground.xml`,
    `launch_wordmark.xml`, `values{,-night}/colors.xml`)
  - Android 24dp status-bar / Live Update notification icon (`core-platform/.../ic_stat_brand.xml`)
  - Android legacy mipmaps (`mipmap-{mdpi..xxxhdpi}/ic_launcher{,_round}.png`) & Google Play 512x512 icon

Use `--check` in CI to verify deterministic generated files have zero drift from `assets/brand/`. It also reads what is
kept by hand and has to agree with them: `LaunchScreen.storyboard` and the ring's colours on the website.
"""
from __future__ import annotations

import argparse
import base64
import io
import json
import math
import platform
import re
import shutil
import socket
import subprocess
import sys
import tempfile
import time
import urllib.request
import xml.etree.ElementTree as ET
from dataclasses import dataclass
from pathlib import Path
from typing import Any
from urllib.parse import urlparse


SVG_NS = "http://www.w3.org/2000/svg"
TAG_RE = re.compile(r"^\{[^}]+\}")
NUM_RE = re.compile(r"[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
TOKEN_RE = re.compile(r"[MmZzLlHhVvCcSsQqTtAa]|[+-]?(?:\d+\.?\d*|\.\d+)(?:[eE][+-]?\d+)?")
URL_REF_RE = re.compile(r"url\(#([^)]+)\)")


def strip_ns(tag: str) -> str:
    return TAG_RE.sub("", tag)


def hex_to_argb(color: str, alpha: float = 1.0) -> str:
    raw = color.strip().lstrip("#")
    if len(raw) == 3:
        raw = "".join(c * 2 for c in raw)
    if len(raw) == 6:
        a = max(0, min(255, round(alpha * 255)))
        return f"#{a:02X}{raw.upper()}"
    if len(raw) == 8:
        return f"#{raw.upper()}"
    return "#FFFFFFFF"


def hex_to_rgb_floats(color: str) -> tuple[float, float, float]:
    raw = color.strip().lstrip("#")
    if len(raw) == 3:
        raw = "".join(c * 2 for c in raw)
    r = int(raw[0:2], 16) / 255.0
    g = int(raw[2:4], 16) / 255.0
    b = int(raw[4:6], 16) / 255.0
    return r, g, b


def parse_viewbox(root: ET.Element) -> tuple[float, float, float, float]:
    vb = root.attrib.get("viewBox")
    if vb:
        nums = [float(x) for x in NUM_RE.findall(vb)]
        if len(nums) == 4:
            return nums[0], nums[1], nums[2], nums[3]
    w = float(NUM_RE.findall(root.attrib.get("width", "1024"))[0])
    h = float(NUM_RE.findall(root.attrib.get("height", "1024"))[0])
    return 0.0, 0.0, w, h


@dataclass
class GradientDef:
    kind: str  # "linear" | "radial"
    attrs: dict[str, float]
    stops: list[tuple[float, str, float]]  # (offset, hex, opacity)


def parse_gradients(root: ET.Element) -> dict[str, GradientDef]:
    grads: dict[str, GradientDef] = {}
    for elem in root.iter():
        tag = strip_ns(elem.tag)
        if tag not in ("linearGradient", "radialGradient"):
            continue
        gid = elem.attrib.get("id")
        if not gid:
            continue
        stops: list[tuple[float, str, float]] = []
        for child in elem:
            if strip_ns(child.tag) != "stop":
                continue
            off_s = child.attrib.get("offset", "0").strip()
            off = float(off_s[:-1]) / 100.0 if off_s.endswith("%") else float(off_s)
            col = child.attrib.get("stop-color", "#FFFFFF")
            opa = float(child.attrib.get("stop-opacity", "1.0"))
            stops.append((off, col, opa))
        if tag == "linearGradient":
            attrs = {
                "x1": float(elem.attrib.get("x1", "0")),
                "y1": float(elem.attrib.get("y1", "0")),
                "x2": float(elem.attrib.get("x2", "1024")),
                "y2": float(elem.attrib.get("y2", "0")),
            }
            grads[gid] = GradientDef("linear", attrs, stops)
        else:
            attrs = {
                "cx": float(elem.attrib.get("cx", "512")),
                "cy": float(elem.attrib.get("cy", "512")),
                "r": float(elem.attrib.get("r", "512")),
            }
            grads[gid] = GradientDef("radial", attrs, stops)
    return grads


@dataclass
class SvgShape:
    tag: str
    d: str
    fill: str
    stroke: str
    stroke_width: float
    stroke_linecap: str
    stroke_linejoin: str
    opacity: float
    role: str


def shape_to_path_d(elem: ET.Element) -> str | None:
    tag = strip_ns(elem.tag)
    if tag == "path":
        return elem.attrib.get("d", "").strip() or None
    if tag == "line":
        x1 = float(elem.attrib.get("x1", "0"))
        y1 = float(elem.attrib.get("y1", "0"))
        x2 = float(elem.attrib.get("x2", "0"))
        y2 = float(elem.attrib.get("y2", "0"))
        return f"M{x1:g} {y1:g} L{x2:g} {y2:g}"
    if tag == "circle":
        cx = float(elem.attrib.get("cx", "0"))
        cy = float(elem.attrib.get("cy", "0"))
        r = float(elem.attrib.get("r", "0"))
        return f"M{cx:g} {cy - r:g} A{r:g} {r:g} 0 1 1 {cx:g} {cy + r:g} A{r:g} {r:g} 0 1 1 {cx:g} {cy - r:g} Z"
    if tag == "rect":
        x = float(elem.attrib.get("x", "0"))
        y = float(elem.attrib.get("y", "0"))
        w = float(elem.attrib.get("width", "0"))
        h = float(elem.attrib.get("height", "0"))
        rx = min(float(elem.attrib.get("rx", elem.attrib.get("ry", "0"))), w / 2.0)
        ry = min(float(elem.attrib.get("ry", elem.attrib.get("rx", "0"))), h / 2.0)
        if rx <= 0 or ry <= 0:
            return f"M{x:g} {y:g} L{x + w:g} {y:g} L{x + w:g} {y + h:g} L{x:g} {y + h:g} Z"
        return (
            f"M{x + rx:g} {y:g} L{x + w - rx:g} {y:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + w:g} {y + ry:g} L{x + w:g} {y + h - ry:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + w - rx:g} {y + h:g} L{x + rx:g} {y + h:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x:g} {y + h - ry:g} L{x:g} {y + ry:g} "
            f"A{rx:g} {ry:g} 0 0 1 {x + rx:g} {y:g} Z"
        )
    if tag in ("polygon", "polyline"):
        nums = [float(v) for v in NUM_RE.findall(elem.attrib.get("points", ""))]
        if len(nums) < 4:
            return None
        parts = [f"M{nums[0]:g} {nums[1]:g}"]
        for idx in range(2, len(nums) - 1, 2):
            parts.append(f"L{nums[idx]:g} {nums[idx + 1]:g}")
        if tag == "polygon":
            parts.append("Z")
        return " ".join(parts)
    return None


def collect_shapes(root: ET.Element) -> list[SvgShape]:
    shapes: list[SvgShape] = []

    def walk(node: ET.Element, parent_opacity: float, parent_role: str) -> None:
        tag = strip_ns(node.tag)
        if tag in ("defs", "title", "desc", "metadata"):
            return
        opa = parent_opacity * float(node.attrib.get("opacity", "1.0"))
        role = node.attrib.get("data-role", parent_role)
        if tag in ("path", "line", "circle", "rect", "polygon", "polyline"):
            d = shape_to_path_d(node)
            if d:
                shapes.append(
                    SvgShape(
                        tag=tag,
                        d=d,
                        fill=node.attrib.get("fill", "none"),
                        stroke=node.attrib.get("stroke", "none"),
                        stroke_width=float(node.attrib.get("stroke-width", "0")),
                        stroke_linecap=node.attrib.get("stroke-linecap", "butt"),
                        stroke_linejoin=node.attrib.get("stroke-linejoin", "miter"),
                        opacity=opa,
                        role=role,
                    )
                )
            return
        for child in node:
            walk(child, opa, role)

    walk(root, 1.0, "")
    return shapes


# ---------------------------------------------------------------------------
# SVG Path Parser + Affine Transform + W3C Arc-to-Cubic-Bezier Conversion
# ---------------------------------------------------------------------------

def _arc_to_cubics(
    x1: float,
    y1: float,
    rx: float,
    ry: float,
    phi_deg: float,
    large_arc: int,
    sweep: int,
    x2: float,
    y2: float,
) -> list[tuple[float, float, float, float, float, float]]:
    """Convert an SVG elliptical arc into 1..4 cubic Bezier segments (W3C SVG F.6.5/F.6.6)."""
    if abs(x1 - x2) < 1e-9 and abs(y1 - y2) < 1e-9:
        return []
    rx, ry = abs(rx), abs(ry)
    if rx < 1e-9 or ry < 1e-9:
        return [(x1, y1, x2, y2, x2, y2)]

    phi = math.radians(phi_deg % 360.0)
    cos_p, sin_p = math.cos(phi), math.sin(phi)
    dx2 = (x1 - x2) / 2.0
    dy2 = (y1 - y2) / 2.0
    x1p = cos_p * dx2 + sin_p * dy2
    y1p = -sin_p * dx2 + cos_p * dy2

    lam = (x1p * x1p) / (rx * rx) + (y1p * y1p) / (ry * ry)
    if lam > 1.0:
        s = math.sqrt(lam)
        rx *= s
        ry *= s

    num = max(0.0, rx * rx * ry * ry - rx * rx * y1p * y1p - ry * ry * x1p * x1p)
    den = rx * rx * y1p * y1p + ry * ry * x1p * x1p
    coef = math.sqrt(num / den) if den > 1e-12 else 0.0
    if large_arc == sweep:
        coef = -coef
    cxp = coef * (rx * y1p / ry)
    cyp = coef * (-ry * x1p / rx)

    cx = cos_p * cxp - sin_p * cyp + (x1 + x2) / 2.0
    cy = sin_p * cxp + cos_p * cyp + (y1 + y2) / 2.0

    def vec_angle(ux: float, uy: float, vx: float, vy: float) -> float:
        dot = ux * vx + uy * vy
        mag = math.hypot(ux, uy) * math.hypot(vx, vy)
        ang = math.acos(max(-1.0, min(1.0, dot / max(1e-12, mag))))
        if ux * vy - uy * vx < 0:
            ang = -ang
        return ang

    ux, uy = (x1p - cxp) / rx, (y1p - cyp) / ry
    vx, vy = (-x1p - cxp) / rx, (-y1p - cyp) / ry
    theta1 = vec_angle(1.0, 0.0, ux, uy)
    dtheta = vec_angle(ux, uy, vx, vy)
    if sweep == 0 and dtheta > 0:
        dtheta -= 2.0 * math.pi
    elif sweep == 1 and dtheta < 0:
        dtheta += 2.0 * math.pi

    segs = max(1, int(math.ceil(abs(dtheta) / (math.pi / 2.0))))
    delta = dtheta / segs
    alpha = (4.0 / 3.0) * math.tan(delta / 4.0)

    def map_pt(px: float, py: float) -> tuple[float, float]:
        return (
            cx + cos_p * (rx * px) - sin_p * (ry * py),
            cy + sin_p * (rx * px) + cos_p * (ry * py),
        )

    cubics: list[tuple[float, float, float, float, float, float]] = []
    for i in range(segs):
        t0 = theta1 + i * delta
        t1 = t0 + delta
        c0, s0 = math.cos(t0), math.sin(t0)
        c1, s1 = math.cos(t1), math.sin(t1)
        p1 = map_pt(c0 - alpha * s0, s0 + alpha * c0)
        p2 = map_pt(c1 + alpha * s1, s1 - alpha * c1)
        pe = map_pt(c1, s1)
        cubics.append((p1[0], p1[1], p2[0], p2[1], pe[0], pe[1]))
    return cubics


def parse_svg_path_commands(d: str) -> list[tuple[str, list[float]]]:
    """Parse an SVG path string into absolute primitives: M, L, C, Q, A, Z."""
    tokens = TOKEN_RE.findall(d)
    idx = 0
    cmd = ""
    cx = cy = sx = sy = 0.0
    out: list[tuple[str, list[float]]] = []

    def next_f() -> float:
        nonlocal idx
        v = float(tokens[idx])
        idx += 1
        return v

    while idx < len(tokens):
        if tokens[idx].isalpha():
            cmd = tokens[idx]
            idx += 1
        if cmd in ("Z", "z"):
            out.append(("Z", []))
            cx, cy = sx, sy
            cmd = ""
        elif cmd in ("M", "m"):
            x, y = next_f(), next_f()
            if cmd == "m":
                x += cx
                y += cy
            cx, cy = x, y
            sx, sy = x, y
            out.append(("M", [cx, cy]))
            cmd = "L" if cmd == "M" else "l"
        elif cmd in ("L", "l"):
            x, y = next_f(), next_f()
            if cmd == "l":
                x += cx
                y += cy
            cx, cy = x, y
            out.append(("L", [cx, cy]))
        elif cmd in ("H", "h"):
            x = next_f()
            cx = cx + x if cmd == "h" else x
            out.append(("L", [cx, cy]))
        elif cmd in ("V", "v"):
            y = next_f()
            cy = cy + y if cmd == "v" else y
            out.append(("L", [cx, cy]))
        elif cmd in ("C", "c"):
            x1, y1, x2, y2, x, y = [next_f() for _ in range(6)]
            if cmd == "c":
                x1 += cx; y1 += cy; x2 += cx; y2 += cy; x += cx; y += cy
            cx, cy = x, y
            out.append(("C", [x1, y1, x2, y2, x, y]))
        elif cmd in ("Q", "q"):
            x1, y1, x, y = [next_f() for _ in range(4)]
            if cmd == "q":
                x1 += cx; y1 += cy; x += cx; y += cy
            cx, cy = x, y
            out.append(("Q", [x1, y1, x, y]))
        elif cmd in ("A", "a"):
            rx, ry, rot, la, sw, x, y = [next_f() for _ in range(7)]
            if cmd == "a":
                x += cx
                y += cy
            out.append(("A", [rx, ry, rot, la, sw, x, y]))
            cx, cy = x, y
        else:
            raise ValueError(f"Unsupported SVG path command: {cmd!r} in {d!r}")
    return out


def transform_path_for_android(d: str, scale: float, tx: float, ty: float) -> str:
    cmds = parse_svg_path_commands(d)
    parts: list[str] = []
    for op, vals in cmds:
        if op == "Z":
            parts.append("Z")
        elif op in ("M", "L"):
            parts.append(f"{op}{vals[0] * scale + tx:.2f},{vals[1] * scale + ty:.2f}")
        elif op == "C":
            p = [vals[i] * scale + (tx if i % 2 == 0 else ty) for i in range(6)]
            parts.append(f"C{p[0]:.2f},{p[1]:.2f} {p[2]:.2f},{p[3]:.2f} {p[4]:.2f},{p[5]:.2f}")
        elif op == "Q":
            p = [vals[i] * scale + (tx if i % 2 == 0 else ty) for i in range(4)]
            parts.append(f"Q{p[0]:.2f},{p[1]:.2f} {p[2]:.2f},{p[3]:.2f}")
        elif op == "A":
            rx, ry, rot, la, sw, x, y = vals
            parts.append(
                f"A{rx * scale:.2f},{ry * scale:.2f} {rot:g} {int(la)},{int(sw)} "
                f"{x * scale + tx:.2f},{y * scale + ty:.2f}"
            )
    return " ".join(parts)


def compute_shapes_bbox(shapes: list[SvgShape]) -> tuple[float, float, float, float]:
    xs: list[float] = []
    ys: list[float] = []

    def sample_cubic(x0: float, y0: float, x1: float, y1: float, x2: float, y2: float, x3: float, y3: float, pad: float) -> None:
        steps = 32
        for k in range(steps + 1):
            t = k / steps
            mt = 1.0 - t
            px = (mt ** 3) * x0 + 3 * (mt ** 2) * t * x1 + 3 * mt * (t ** 2) * x2 + (t ** 3) * x3
            py = (mt ** 3) * y0 + 3 * (mt ** 2) * t * y1 + 3 * mt * (t ** 2) * y2 + (t ** 3) * y3
            xs.extend([px - pad, px + pad])
            ys.extend([py - pad, py + pad])

    def sample_quad(x0: float, y0: float, x1: float, y1: float, x2: float, y2: float, pad: float) -> None:
        steps = 24
        for k in range(steps + 1):
            t = k / steps
            mt = 1.0 - t
            px = (mt ** 2) * x0 + 2 * mt * t * x1 + (t ** 2) * x2
            py = (mt ** 2) * y0 + 2 * mt * t * y1 + (t ** 2) * y2
            xs.extend([px - pad, px + pad])
            ys.extend([py - pad, py + pad])

    for sh in shapes:
        pad = sh.stroke_width / 2.0
        cx = cy = 0.0
        for op, vals in parse_svg_path_commands(sh.d):
            if op in ("M", "L"):
                cx, cy = vals[0], vals[1]
                xs.extend([cx - pad, cx + pad])
                ys.extend([cy - pad, cy + pad])
            elif op == "C":
                sample_cubic(cx, cy, vals[0], vals[1], vals[2], vals[3], vals[4], vals[5], pad)
                cx, cy = vals[4], vals[5]
            elif op == "Q":
                sample_quad(cx, cy, vals[0], vals[1], vals[2], vals[3], pad)
                cx, cy = vals[2], vals[3]
            elif op == "A":
                px, py = cx, cy
                for c in _arc_to_cubics(cx, cy, vals[0], vals[1], vals[2], int(vals[3]), int(vals[4]), vals[5], vals[6]):
                    sample_cubic(px, py, c[0], c[1], c[2], c[3], c[4], c[5], pad)
                    px, py = c[4], c[5]
                cx, cy = vals[5], vals[6]
    if not xs:
        return 0.0, 0.0, 1024.0, 1024.0
    return min(xs), min(ys), max(xs), max(ys)


# ---------------------------------------------------------------------------
# Deterministic Generators: Android XMLs + Android Splash + Apple SwiftUI BrandMark
# ---------------------------------------------------------------------------

def generate_android_background_xml(spec: dict[str, Any]) -> str:
    adaptive = spec["canvas"].get("androidAdaptive")
    if adaptive and adaptive.get("backgroundColor"):
        bg = hex_to_argb(adaptive["backgroundColor"])
        return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/icon-spec.json by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path
        android:fillColor="{bg}"
        android:pathData="M0,0 L108,0 L108,108 L0,108 Z" />
</vector>
"""

    c = spec["canvas"]["default"]
    top = hex_to_argb(c["gradientTop"])
    mid = hex_to_argb(c["gradientMid"])
    bot = hex_to_argb(c["gradientBottom"])
    aura = hex_to_argb(c["auraColor"], c["auraAlpha"])
    aura_mid = hex_to_argb(c["auraMidColor"], c["auraMidAlpha"])
    aura_end = hex_to_argb(c["gradientBottom"], 0.0)
    aura_cy = round(108.0 * float(c.get("auraCenterY", 0.476)), 2)

    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/icon-spec.json by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:aapt="http://schemas.android.com/aapt"
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

    <path android:pathData="M0,0 L108,0 L108,108 L0,108 Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:endX="54"
                android:endY="108"
                android:startX="54"
                android:startY="0"
                android:type="linear">
                <item
                    android:color="{top}"
                    android:offset="0.0" />
                <item
                    android:color="{mid}"
                    android:offset="0.52" />
                <item
                    android:color="{bot}"
                    android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>

    <path android:pathData="M0,0 L108,0 L108,108 L0,108 Z">
        <aapt:attr name="android:fillColor">
            <gradient
                android:centerX="54"
                android:centerY="{aura_cy:g}"
                android:gradientRadius="56"
                android:type="radial">
                <item
                    android:color="{aura}"
                    android:offset="0.0" />
                <item
                    android:color="{aura_mid}"
                    android:offset="0.55" />
                <item
                    android:color="{aura_end}"
                    android:offset="1.0" />
            </gradient>
        </aapt:attr>
    </path>
</vector>
"""


def _render_android_gradient_attr(attr_name: str, grad: GradientDef, scale: float, tx: float, ty: float) -> str:
    items = "\n".join(
        f'                <item\n'
        f'                    android:color="{hex_to_argb(col, opa)}"\n'
        f'                    android:offset="{off:g}" />'
        for off, col, opa in grad.stops
    )
    if grad.kind == "linear":
        sx = grad.attrs["x1"] * scale + tx
        sy = grad.attrs["y1"] * scale + ty
        ex = grad.attrs["x2"] * scale + tx
        ey = grad.attrs["y2"] * scale + ty
        return (
            f'        <aapt:attr name="android:{attr_name}">\n'
            f'            <gradient\n'
            f'                android:endX="{ex:.2f}"\n'
            f'                android:endY="{ey:.2f}"\n'
            f'                android:startX="{sx:.2f}"\n'
            f'                android:startY="{sy:.2f}"\n'
            f'                android:type="linear">\n'
            f'{items}\n'
            f'            </gradient>\n'
            f'        </aapt:attr>'
        )
    cx = grad.attrs["cx"] * scale + tx
    cy = grad.attrs["cy"] * scale + ty
    r = grad.attrs["r"] * scale
    return (
        f'        <aapt:attr name="android:{attr_name}">\n'
        f'            <gradient\n'
        f'                android:centerX="{cx:.2f}"\n'
        f'                android:centerY="{cy:.2f}"\n'
        f'                android:gradientRadius="{r:.2f}"\n'
        f'                android:type="radial">\n'
        f'{items}\n'
        f'            </gradient>\n'
        f'        </aapt:attr>'
    )


def generate_android_foreground_xml(
    color_svg_path: Path,
    mono_svg_path: Path,
    spec: dict[str, Any],
) -> str:
    root = ET.fromstring(color_svg_path.read_text(encoding="utf-8"))
    vx, vy, vw, vh = parse_viewbox(root)
    grads = parse_gradients(root)
    shapes = collect_shapes(root)

    safe_scale = float(spec["canvas"].get("androidAdaptiveSafeScale", 0.7373))
    target_box = 102.4 * safe_scale  # ~75.5dp box centered in 108dp -> keeps 342px radius well inside 66dp safe circle
    scale = target_box / max(vw, vh)
    tx = 54.0 - (vx + vw / 2.0) * scale
    ty = 54.0 - (vy + vh / 2.0) * scale

    blocks: list[str] = []

    # Optional subtle optical bloom halo derived from monochrome `data-role="ring"` path
    outer_a = float(spec["canvas"].get("androidForegroundHaloOuterAlpha", 0.0))
    inner_a = float(spec["canvas"].get("androidForegroundHaloInnerAlpha", 0.0))
    if outer_a > 0 or inner_a > 0:
        mono_root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
        mvx, mvy, mvw, mvh = parse_viewbox(mono_root)
        m_scale = target_box / max(mvw, mvh)
        m_tx = 54.0 - (mvx + mvw / 2.0) * m_scale
        m_ty = 54.0 - (mvy + mvh / 2.0) * m_scale
        for msh in collect_shapes(mono_root):
            if msh.role != "ring" or msh.stroke_width <= 0:
                continue
            md = transform_path_for_android(msh.d, m_scale, m_tx, m_ty)
            msw = msh.stroke_width * m_scale
            if outer_a > 0:
                blocks.append(
                    f'    <path\n'
                    f'        android:fillColor="#00000000"\n'
                    f'        android:pathData="{md}"\n'
                    f'        android:strokeAlpha="{outer_a:.2f}"\n'
                    f'        android:strokeColor="{hex_to_argb(spec["canvas"]["androidForegroundHaloOuterColor"])}"\n'
                    f'        android:strokeLineCap="{msh.stroke_linecap}"\n'
                    f'        android:strokeWidth="{msw * 1.95:.2f}" />'
                )
            if inner_a > 0:
                blocks.append(
                    f'    <path\n'
                    f'        android:fillColor="#00000000"\n'
                    f'        android:pathData="{md}"\n'
                    f'        android:strokeAlpha="{inner_a:.2f}"\n'
                    f'        android:strokeColor="{hex_to_argb(spec["canvas"]["androidForegroundHaloInnerColor"])}"\n'
                    f'        android:strokeLineCap="{msh.stroke_linecap}"\n'
                    f'        android:strokeWidth="{msw * 1.38:.2f}" />'
                )

    for sh in shapes:
        d_and = transform_path_for_android(sh.d, scale, tx, ty)
        attrs: list[str] = []
        aapt_children: list[str] = []

        if sh.fill and sh.fill != "none":
            m = URL_REF_RE.match(sh.fill)
            if m and m.group(1) in grads:
                aapt_children.append(_render_android_gradient_attr("fillColor", grads[m.group(1)], scale, tx, ty))
            else:
                attrs.append(f'android:fillColor="{hex_to_argb(sh.fill)}"')
        else:
            attrs.append('android:fillColor="#00000000"')

        attrs.append(f'android:pathData="{d_and}"')

        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            m = URL_REF_RE.match(sh.stroke)
            if m and m.group(1) in grads:
                aapt_children.append(_render_android_gradient_attr("strokeColor", grads[m.group(1)], scale, tx, ty))
            else:
                attrs.append(f'android:strokeColor="{hex_to_argb(sh.stroke)}"')
            if sh.stroke_linecap in ("butt", "round", "square"):
                attrs.append(f'android:strokeLineCap="{sh.stroke_linecap}"')
            if sh.stroke_linejoin in ("miter", "round", "bevel") and sh.stroke_linejoin != "miter":
                attrs.append(f'android:strokeLineJoin="{sh.stroke_linejoin}"')
            attrs.append(f'android:strokeWidth="{sh.stroke_width * scale:.2f}"')
            if sh.opacity < 0.999:
                attrs.append(f'android:strokeAlpha="{sh.opacity:.2f}"')
        elif sh.opacity < 0.999:
            attrs.append(f'android:fillAlpha="{sh.opacity:.2f}"')

        attr_str = "\n".join(f"        {a}" for a in attrs)
        if aapt_children:
            inner = "\n".join(aapt_children)
            blocks.append(f"    <path\n{attr_str}>\n{inner}\n    </path>")
        else:
            blocks.append(f"    <path\n{attr_str} />")

    uses_aapt = any("<aapt:attr" in b for b in blocks)
    aapt_ns = '\n    xmlns:aapt="http://schemas.android.com/aapt"' if uses_aapt else ""
    src_name = color_svg_path.name
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/{src_name} by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"{aapt_ns}
    android:width="108dp"
    android:height="108dp"
    android:viewportWidth="108"
    android:viewportHeight="108">

{chr(10).join(blocks)}
</vector>
"""


def generate_android_monochrome_xml(
    mono_svg_path: Path,
    viewport_dp: int,
    safe_box_dp: float,
    min_stroke_dp: float,
    header_comment: str,
) -> str:
    root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
    vx, vy, vw, vh = parse_viewbox(root)
    shapes = collect_shapes(root)

    if viewport_dp <= 24:
        # Fit actual artwork bbox crisply inside [2..22] for maximum 24dp status-bar clarity
        x0, y0, x1, y1 = compute_shapes_bbox(shapes)
        bw, bh = max(1.0, x1 - x0), max(1.0, y1 - y0)
        scale = safe_box_dp / max(bw, bh)
        tx = (viewport_dp / 2.0) - ((x0 + x1) / 2.0) * scale
        ty = (viewport_dp / 2.0) - ((y0 + y1) / 2.0) * scale
    else:
        scale = safe_box_dp / max(vw, vh)
        tx = (viewport_dp / 2.0) - (vx + vw / 2.0) * scale
        ty = (viewport_dp / 2.0) - (vy + vh / 2.0) * scale

    blocks: list[str] = []
    for sh in shapes:
        d_and = transform_path_for_android(sh.d, scale, tx, ty)
        attrs: list[str] = []
        if sh.fill and sh.fill != "none":
            attrs.append('android:fillColor="#FFFFFFFF"')
        else:
            attrs.append('android:fillColor="#00000000"')
        attrs.append(f'android:pathData="{d_and}"')
        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            attrs.append('android:strokeColor="#FFFFFFFF"')
            if sh.stroke_linecap in ("butt", "round", "square"):
                attrs.append(f'android:strokeLineCap="{sh.stroke_linecap}"')
            if sh.stroke_linejoin in ("round", "bevel"):
                attrs.append(f'android:strokeLineJoin="{sh.stroke_linejoin}"')
            sw = max(min_stroke_dp, sh.stroke_width * scale)
            attrs.append(f'android:strokeWidth="{sw:.2f}"')
        attr_str = "\n".join(f"        {a}" for a in attrs)
        blocks.append(f"    <path\n{attr_str} />")

    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- {header_comment} -->
<!-- Auto-generated from assets/brand/app-icon-monochrome.svg by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{viewport_dp}dp"
    android:height="{viewport_dp}dp"
    android:viewportWidth="{viewport_dp}"
    android:viewportHeight="{viewport_dp}">

{chr(10).join(blocks)}
</vector>
"""


def _emit_swift_path_statements(
    shapes: list[SvgShape],
    norm_x0: float,
    norm_y0: float,
    norm_span: float,
    min_line_width: float,
) -> list[str]:
    """Emit SwiftUI Path drawing statements for normalized 0..1 coordinates."""
    lines: list[str] = []
    for idx, sh in enumerate(shapes):
        cmds = parse_svg_path_commands(sh.d)
        body: list[str] = []
        cx = cy = 0.0
        for op, vals in cmds:
            if op == "M":
                cx, cy = vals[0], vals[1]
                nx, ny = (cx - norm_x0) / norm_span, (cy - norm_y0) / norm_span
                body.append(f"                path.move(to: CGPoint(x: size * {nx:.5f}, y: size * {ny:.5f}))")
            elif op == "L":
                cx, cy = vals[0], vals[1]
                nx, ny = (cx - norm_x0) / norm_span, (cy - norm_y0) / norm_span
                body.append(f"                path.addLine(to: CGPoint(x: size * {nx:.5f}, y: size * {ny:.5f}))")
            elif op == "C":
                p = [
                    (vals[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                    for i in range(6)
                ]
                body.append(
                    f"                path.addCurve(\n"
                    f"                    to: CGPoint(x: size * {p[4]:.5f}, y: size * {p[5]:.5f}),\n"
                    f"                    control1: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f}),\n"
                    f"                    control2: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f})\n"
                    f"                )"
                )
                cx, cy = vals[4], vals[5]
            elif op == "Q":
                p = [
                    (vals[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                    for i in range(4)
                ]
                body.append(
                    f"                path.addQuadCurve(\n"
                    f"                    to: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f}),\n"
                    f"                    control: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f})\n"
                    f"                )"
                )
                cx, cy = vals[2], vals[3]
            elif op == "A":
                for c in _arc_to_cubics(cx, cy, vals[0], vals[1], vals[2], int(vals[3]), int(vals[4]), vals[5], vals[6]):
                    p = [
                        (c[i] - (norm_x0 if i % 2 == 0 else norm_y0)) / norm_span
                        for i in range(6)
                    ]
                    body.append(
                        f"                path.addCurve(\n"
                        f"                    to: CGPoint(x: size * {p[4]:.5f}, y: size * {p[5]:.5f}),\n"
                        f"                    control1: CGPoint(x: size * {p[0]:.5f}, y: size * {p[1]:.5f}),\n"
                        f"                    control2: CGPoint(x: size * {p[2]:.5f}, y: size * {p[3]:.5f})\n"
                        f"                )"
                    )
                cx, cy = vals[5], vals[6]
            elif op == "Z":
                body.append("                path.closeSubpath()")

        path_expr = "            Path { path in\n" + "\n".join(body) + "\n            }"
        if sh.stroke and sh.stroke != "none" and sh.stroke_width > 0:
            w_ratio = sh.stroke_width / norm_span
            cap = {"round": ".round", "square": ".square"}.get(sh.stroke_linecap, ".butt")
            join = {"round": ".round", "bevel": ".bevel"}.get(sh.stroke_linejoin, ".miter")
            lines.append(
                f"{path_expr}\n"
                f"            .stroke(\n"
                f"                tint,\n"
                f"                style: StrokeStyle(\n"
                f"                    lineWidth: max({min_line_width:.2f}, size * {w_ratio:.5f}),\n"
                f"                    lineCap: {cap},\n"
                f"                    lineJoin: {join}\n"
                f"                )\n"
                f"            )"
            )
        else:
            lines.append(f"{path_expr}\n            .fill(tint)")
    return lines


def generate_apple_swift_brand_mark(mono_svg_path: Path, spec: dict[str, Any]) -> str:
    root = ET.fromstring(mono_svg_path.read_text(encoding="utf-8"))
    _, _, vw, vh = parse_viewbox(root)
    shapes = collect_shapes(root)

    # Full monochrome mark normalized tightly to its own artwork bbox
    fx0, fy0, fx1, fy1 = compute_shapes_bbox(shapes)
    f_span = max(1.0, max(fx1 - fx0, fy1 - fy0))
    f_ox = (fx0 + fx1) / 2.0 - f_span / 2.0
    f_oy = (fy0 + fy1) / 2.0 - f_span / 2.0

    # Core-only mark (elements tagged data-role="core", fallback to full shapes if untagged)
    core_shapes = [s for s in shapes if s.role == "core"] or shapes
    cx0, cy0, cx1, cy1 = compute_shapes_bbox(core_shapes)
    c_span = max(1.0, max(cx1 - cx0, cy1 - cy0))
    c_ox = (cx0 + cx1) / 2.0 - c_span / 2.0
    c_oy = (cy0 + cy1) / 2.0 - c_span / 2.0
    core_layers = _emit_swift_path_statements(core_shapes, c_ox, c_oy, c_span, min_line_width=1.25)

    # Optional status dot inside the top-right ring opening (Board 003 Complication / conversation badge)
    mark_cfg = spec.get("mark", {})
    dot_cfg = mark_cfg.get("statusDot", {"cx": 17.05, "cy": 5.54, "r": 1.9})
    vb = float(mark_cfg.get("viewBox", 24.0))
    ios_scale = float(mark_cfg.get("iosMarkScale", 0.5625))
    canvas_dim = max(vw, vh)
    mark_px = canvas_dim * ios_scale
    mark_off = (canvas_dim - mark_px) / 2.0
    dot_cx_1024 = mark_off + (float(dot_cfg["cx"]) / vb) * mark_px
    dot_cy_1024 = mark_off + (float(dot_cfg["cy"]) / vb) * mark_px
    dot_d_1024 = (2.0 * float(dot_cfg["r"]) / vb) * mark_px
    dot_nx = (dot_cx_1024 - f_ox) / f_span
    dot_ny = (dot_cy_1024 - f_oy) / f_span
    dot_nd = dot_d_1024 / f_span

    # The ring in its colors: the same path, its gradient given in points of the square the mark is drawn in
    ring_cfg = mark_cfg["ring"]
    ring_width = next(s for s in shapes if s.role == "ring").stroke_width / f_span
    ring_radius = 8.2 / vb * mark_px / f_span
    ring_cx, ring_cy = ((mark_off + 12.0 / vb * mark_px - o) / f_span for o in (f_ox, f_oy))
    core_layers_full = _emit_swift_path_statements(core_shapes, f_ox, f_oy, f_span, min_line_width=1.25)
    prompt_path = [line for layer in core_layers_full for line in layer.splitlines() if line.startswith(" " * 16 + "path.")]

    def unit_point(x: float, y: float) -> str:
        nx = (mark_off + x / vb * mark_px - f_ox) / f_span
        ny = (mark_off + y / vb * mark_px - f_oy) / f_span
        return f"UnitPoint(x: {nx:.5f}, y: {ny:.5f})"

    def swift_stops(appearance: str) -> str:
        rows = []
        for off, color in zip(ring_cfg["offsets"], ring_cfg[appearance]):
            r, g, b = hex_to_rgb_floats(color)
            rows.append(f"        .init(color: Color(red: {r:.4f}, green: {g:.4f}, blue: {b:.4f}), location: {float(off):g}),")
        return chr(10).join(rows)

    # Ratio of tight mark bbox to full icon tile (Board 003: 54px SVG in 96px tile -> 0.43594)
    tile_mark_ratio = f_span / canvas_dim

    dark_cfg = spec["canvas"]["dark"]
    light_cfg = spec["canvas"]["default"]
    dark_top = hex_to_rgb_floats(dark_cfg["gradientTop"])
    dark_bot = hex_to_rgb_floats(dark_cfg["gradientBottom"])
    dark_glyph = hex_to_rgb_floats(dark_cfg.get("glyphColor", "#F4F5F6"))
    dark_border_alpha = float(dark_cfg.get("borderAlpha", 0.12))
    dark_top_rim_alpha = float(dark_cfg.get("topRimAlpha", 0.14))

    light_bg = hex_to_rgb_floats(light_cfg["gradientTop"])
    light_glyph = hex_to_rgb_floats(light_cfg.get("glyphColor", "#0C0D10"))
    light_border = hex_to_rgb_floats(light_cfg.get("borderColor", "#0C0D10"))
    light_border_alpha = float(light_cfg.get("borderAlpha", 0.06))

    return f"""// Auto-generated from assets/brand/app-icon-monochrome.svg & assets/brand/icon-spec.json
// by scripts/render-brand-icons.py. Do not edit manually.

import SwiftUI
#if canImport(UIKit)
import UIKit
#endif

// MARK: - Single-Source-of-Truth Brand Icon Primitives (iOS, Live Activity, Share, Watch & Complications)

/// Pure-vector monochrome PocketIon brand mark derived directly from `assets/brand/app-icon-monochrome.svg`.
/// Safe for all Apple targets (iOS App, WidgetKit Live Activity, Share Extension, watchOS App & Complications)
/// with zero raster memory overhead and zero `UIApplication.shared` usage.
/// Only where the system gives the color (tinted and clear icons, Lock Screen widgets, watch faces with one color) and
/// for "not connected". Everywhere else the mark has its colors: `AntigravityBrandMark`.
/// Pass an optional `statusDotColor` to place the status dot in the ring's gap.
public struct AntigravityBrandMonochromeMark: View {{
    public let tint: Color
    public let size: CGFloat
    public let statusDotColor: Color?

    public init(tint: Color, size: CGFloat, statusDotColor: Color? = nil) {{
        self.tint = tint
        self.size = size
        self.statusDotColor = statusDotColor
    }}

    public var body: some View {{
        ZStack {{
            AntigravityBrandRing()
                .stroke(tint, style: AntigravityBrandRing.style(size: size))
{chr(10).join(core_layers_full)}
            if let statusDotColor {{
                Circle()
                    .fill(statusDotColor)
                    .frame(width: size * {dot_nd:.5f}, height: size * {dot_nd:.5f})
                    .position(x: size * {dot_nx:.5f}, y: size * {dot_ny:.5f})
            }}
        }}
        .frame(width: size, height: size)
    }}
}}

/// The open ring of the mark. The status dot fits in its gap, so nothing has to be cut out round the dot
/// and it works on any background.
public struct AntigravityBrandRing: Shape {{
    public init() {{}}

    public static func style(size: CGFloat) -> StrokeStyle {{
        StrokeStyle(lineWidth: max(1.25, size * {ring_width:.5f}), lineCap: .round, lineJoin: .round)
    }}

    public func path(in rect: CGRect) -> Path {{
        let size = min(rect.width, rect.height)
        return Path {{ path in
            path.addArc(
                center: CGPoint(x: rect.minX + size * {ring_cx:.5f}, y: rect.minY + size * {ring_cy:.5f}),
                radius: size * {ring_radius:.5f},
                startAngle: .degrees(-25),
                endAngle: .degrees(280),
                clockwise: false
            )
        }}
    }}
}}

/// The prompt inside the ring, `>_`, drawn with the ring's own line. The launch moves it without the ring.
public struct AntigravityBrandPrompt: Shape {{
    public init() {{}}

    public static func tint(isDark: Bool) -> Color {{
        isDark
            ? Color(red: {dark_glyph[0]:.4f}, green: {dark_glyph[1]:.4f}, blue: {dark_glyph[2]:.4f})
            : Color(red: {light_glyph[0]:.4f}, green: {light_glyph[1]:.4f}, blue: {light_glyph[2]:.4f})
    }}

    public func path(in rect: CGRect) -> Path {{
        let size = min(rect.width, rect.height)
        return Path {{ path in
{chr(10).join(line[4:] for line in prompt_path)}
        }}
        .offsetBy(dx: rect.minX, dy: rect.minY)
    }}
}}

/// The mark in its colors: the ring blue, and gold on both sides of its gap; the prompt in ink.
/// The ring never changes its color for a state. What is going on is said by `statusDotColor` alone: amber needs you,
/// emerald unread, coral failed. None while it runs and once it is read.
/// `appearance` is for surfaces that are always dark (Live Activity, widgets). `ringRotation` turns the ring and its
/// gradient, never the prompt.
public struct AntigravityBrandMark: View {{
    @Environment(\\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let statusDotColor: Color?
    public let ringRotation: Angle
    public let appearance: ColorScheme?

    public static let ringStart = {unit_point(*ring_cfg["from"])}
    public static let ringEnd = {unit_point(*ring_cfg["to"])}
    public static let ringStopsLight: [Gradient.Stop] = [
{swift_stops("light")}
    ]
    public static let ringStopsDark: [Gradient.Stop] = [
{swift_stops("dark")}
    ]

    public init(
        size: CGFloat,
        statusDotColor: Color? = nil,
        ringRotation: Angle = .zero,
        appearance: ColorScheme? = nil
    ) {{
        self.size = size
        self.statusDotColor = statusDotColor
        self.ringRotation = ringRotation
        self.appearance = appearance
    }}

    public var body: some View {{
        let isDark = (appearance ?? colorScheme) == .dark
        ZStack {{
            LinearGradient(
                stops: isDark ? Self.ringStopsDark : Self.ringStopsLight,
                startPoint: Self.ringStart,
                endPoint: Self.ringEnd
            )
            .mask(
                AntigravityBrandRing()
                    .stroke(Color.black, style: AntigravityBrandRing.style(size: size))
            )
            .rotationEffect(ringRotation, anchor: {unit_point(12, 12)})
            AntigravityBrandPrompt()
                .stroke(AntigravityBrandPrompt.tint(isDark: isDark), style: AntigravityBrandRing.style(size: size))
            if let statusDotColor {{
                Circle()
                    .fill(statusDotColor)
                    .frame(width: size * {dot_nd:.5f}, height: size * {dot_nd:.5f})
                    .position(x: size * {dot_nx:.5f}, y: size * {dot_ny:.5f})
            }}
        }}
        .frame(width: size, height: size)
    }}
}}

/// Ultra-compact inner core glyph (`data-role="core"` in `assets/brand/app-icon-monochrome.svg`)
/// for tiny 9–14pt slots such as inside Dynamic Island's determinate progress ring.
public struct AntigravityBrandCoreGlyph: View {{
    public let tint: Color
    public let size: CGFloat

    public init(tint: Color, size: CGFloat) {{
        self.tint = tint
        self.size = size
    }}

    public var body: some View {{
        ZStack {{
{chr(10).join(core_layers)}
        }}
        .frame(width: size, height: size)
    }}
}}

/// Self-contained adaptive vector brand icon tile using the canonical `assets/brand/icon-spec.json` palette
/// (Board 003 iOS Dark `#1A1B1D -> #0E0F11` with 1px top rim in Dark Mode; iOS Light `#FFFFFF` in Light Mode).
/// Works seamlessly inside extensions (Share, Watch, Complications) without duplicating PNG catalogs.
public struct AntigravityBrandVectorBadge: View {{
    @Environment(\\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let cornerRadius: CGFloat
    public let ringRotation: Angle

    private static let darkBgTop = Color(red: {dark_top[0]:.4f}, green: {dark_top[1]:.4f}, blue: {dark_top[2]:.4f})
    private static let darkBgBottom = Color(red: {dark_bot[0]:.4f}, green: {dark_bot[1]:.4f}, blue: {dark_bot[2]:.4f})
    private static let lightBg = Color(red: {light_bg[0]:.4f}, green: {light_bg[1]:.4f}, blue: {light_bg[2]:.4f})
    private static let lightBorder = Color(red: {light_border[0]:.4f}, green: {light_border[1]:.4f}, blue: {light_border[2]:.4f})

    public init(size: CGFloat, cornerRadius: CGFloat? = nil, ringRotation: Angle = .zero) {{
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
        self.ringRotation = ringRotation
    }}

    public var body: some View {{
        let isDark = colorScheme == .dark
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        ZStack {{
            if isDark {{
                LinearGradient(
                    colors: [Self.darkBgTop, Self.darkBgBottom],
                    startPoint: .top,
                    endPoint: .bottom
                )
            }} else {{
                Self.lightBg
            }}
            AntigravityBrandMark(size: size * {tile_mark_ratio:.5f}, ringRotation: ringRotation)
        }}
        .frame(width: size, height: size)
        .overlay(alignment: .top) {{
            if isDark {{
                LinearGradient(
                    colors: [Color.white.opacity({dark_top_rim_alpha:.2f}), Color.clear],
                    startPoint: .top,
                    endPoint: .bottom
                )
                .frame(height: max(1.0, size * 0.015))
            }}
        }}
        .clipShape(shape)
        .overlay(
            shape.strokeBorder(
                isDark ? Color.white.opacity({dark_border_alpha:.2f}) : Self.lightBorder.opacity({light_border_alpha:.2f}),
                lineWidth: max(0.75, size * 0.0104)
            )
        )
    }}
}}

/// The app icon as a picture, for About. Its ring can't turn: Home, the sidebar and Welcome have `AntigravityBrandVectorBadge`.
/// Loads the appearance-matched `AntigravityAppIconPreview` asset when present in the main app bundle,
/// and falls back cleanly to `AntigravityBrandVectorBadge` in extensions or previews.
public struct AntigravityBrandAppIconView: View {{
    @Environment(\\.colorScheme) private var colorScheme

    public let size: CGFloat
    public let cornerRadius: CGFloat

    private static let lightBorder = Color(red: {light_border[0]:.4f}, green: {light_border[1]:.4f}, blue: {light_border[2]:.4f})

    public init(size: CGFloat, cornerRadius: CGFloat? = nil) {{
        self.size = size
        self.cornerRadius = cornerRadius ?? (size * 0.2237)
    }}

    public var body: some View {{
        #if canImport(UIKit) && !os(watchOS)
        let isDark = colorScheme == .dark
        let traits = UITraitCollection(userInterfaceStyle: isDark ? .dark : .light)
        let shape = RoundedRectangle(cornerRadius: cornerRadius, style: .continuous)
        if let uiImage = UIImage(named: "AntigravityAppIconPreview", in: .main, compatibleWith: traits) {{
            Image(uiImage: uiImage)
                .resizable()
                .interpolation(.high)
                .scaledToFill()
                .frame(width: size, height: size)
                .clipShape(shape)
                .overlay(
                    shape.strokeBorder(
                        isDark ? Color.white.opacity({dark_border_alpha:.2f}) : Self.lightBorder.opacity({light_border_alpha:.2f}),
                        lineWidth: max(0.75, size * 0.0104)
                    )
                )
                .accessibilityHidden(true)
        }} else {{
            AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        }}
        #else
        AntigravityBrandVectorBadge(size: size, cornerRadius: cornerRadius)
        #endif
    }}
}}
"""


def generate_android_launch_wordmark_xml(wordmark_svg_path: Path) -> str:
    """200x80dp branding image of the splash screen; its two colors follow the appearance."""
    root = ET.fromstring(wordmark_svg_path.read_text(encoding="utf-8"))
    _, _, vw, vh = parse_viewbox(root)
    blocks = [
        f"    <path\n"
        f'        android:fillColor="@color/launch_wordmark_{sh.role}"\n'
        f'        android:pathData="{transform_path_for_android(sh.d, 1.0, 0.0, 0.0)}" />'
        for sh in collect_shapes(root)
    ]
    return f"""<?xml version="1.0" encoding="utf-8"?>
<!-- Auto-generated from assets/brand/{wordmark_svg_path.name} by scripts/render-brand-icons.py. Do not edit manually. -->
<vector xmlns:android="http://schemas.android.com/apk/res/android"
    android:width="{vw:g}dp"
    android:height="{vh:g}dp"
    android:viewportWidth="{vw:g}"
    android:viewportHeight="{vh:g}">

{chr(10).join(blocks)}
</vector>
"""


def recolored_wordmark_svg(wordmark_svg_path: Path, spec: dict[str, Any], appearance: str) -> str:
    """The wordmark master with the fills of one appearance ("light" | "dark")."""
    svg = wordmark_svg_path.read_text(encoding="utf-8")
    for role, color in spec["canvas"]["launchWordmark"][appearance].items():
        svg, count = re.subn(rf'(data-role="{role}" fill=")#[0-9A-Fa-f]{{6}}(")', rf"\g<1>{color}\g<2>", svg)
        if count != 1:
            raise RuntimeError(f'Expected one path with data-role="{role}" in {wordmark_svg_path}')
    return svg


def verify_ring_matches_masters(brand_dir: Path, spec: dict[str, Any]) -> None:
    """The ring's stops live in icon-spec.json (code) and in the color SVGs (pictures). They have to be the same."""
    ring, sources = spec["mark"]["ring"], spec["sources"]
    for source, appearance in (("colorSvg", "light"), ("darkSvgOverride", "dark"), ("watchSvgOverride", "light")):
        path = brand_dir / sources[source]
        grad = parse_gradients(ET.fromstring(path.read_text(encoding="utf-8"))).get("ring")
        stops = [(off, color.upper()) for off, color, _ in grad.stops] if grad else []
        if stops != [(float(off), color.upper()) for off, color in zip(ring["offsets"], ring[appearance])]:
            raise RuntimeError(f"{path.name}: gradient 'ring' differs from mark.ring.{appearance} in icon-spec.json")


def website_ring_problems(repo_root: Path, spec: dict[str, Any]) -> list[str]:
    """The website has the ring's stops in its stylesheet, its logo and its tab icon. They are written by hand."""
    web, ring = repo_root / "apps" / "web", spec["mark"]["ring"]
    offsets = [float(off) for off in ring["offsets"]]
    css = (web / "src" / "index.css").read_text(encoding="utf-8")
    logo = (web / "src" / "components" / "BrandMark.tsx").read_text(encoding="utf-8")
    tab_icon = (web / "public" / "favicon.svg").read_text(encoding="utf-8")

    def stops(pattern: str, text: str) -> list[tuple[int, str]]:
        return [(int(index), color.upper()) for index, color in re.findall(pattern, text)]

    light, dark = (list(enumerate(color.upper() for color in ring[name])) for name in ("light", "dark"))
    problems: list[str] = []
    # The site is dark first, the tab icon light first.
    if stops(r"--ring-(\d+):\s*(#[0-9A-Fa-f]{6});", css) != dark + light:
        problems.append("apps/web/src/index.css: `--ring-n` differs from mark.ring in icon-spec.json")
    if stops(r"\.r(\d+) \{ stop-color: (#[0-9A-Fa-f]{6}); \}", tab_icon) != light + dark:
        problems.append("apps/web/public/favicon.svg: `.r0` to `.r4` differ from mark.ring in icon-spec.json")
    if [off for off, _, _ in parse_gradients(ET.fromstring(tab_icon))["ring"].stops] != offsets:
        problems.append("apps/web/public/favicon.svg: the offsets differ from mark.ring.offsets in icon-spec.json")
    typed = re.search(r"RING_OFFSETS = \[([^\]]+)\]", logo)
    if not typed or [float(off) for off in typed[1].split(",")] != offsets:
        problems.append("apps/web/src/components/BrandMark.tsx: RING_OFFSETS differs from mark.ring.offsets in icon-spec.json")
    return problems


# The launch screen in points. The pictures bring their own room: the mark in LaunchIcon is 56 wide.
IOS_LAUNCH_LAYOUT = {
    ("LaunchIcon", "width", 96.0),
    ("LaunchIcon", "height", 96.0),
    ("LaunchIcon", "centerX", "page", "centerX", 0.0),
    ("LaunchIcon", "centerY", "page", "centerY", 0.0),
    ("LaunchWordmark", "width", 200.0),
    ("LaunchWordmark", "height", 80.0),
    ("LaunchWordmark", "centerX", "page", "centerX", 0.0),
    ("safeArea", "bottom", "LaunchWordmark", "bottom", 5.0),
}


def ios_launch_screen_problems(repo_root: Path) -> list[str]:
    """iOS draws the launch screen from the storyboard before any code runs, so no UI test can hold on to it."""
    path = repo_root / "apps" / "ios" / "App" / "Resources" / "LaunchScreen.storyboard"
    root = ET.fromstring(path.read_text(encoding="utf-8"))
    page = root.find(".//viewController/view")
    if page is None:
        return [f"{path.name}: has no page"]
    names = {page.get("id"): "page"}
    names.update({guide.get("id"): "safeArea" for guide in page.iter("viewLayoutGuide")})
    names.update({view.get("id"): view.get("image", "") for view in page.iter("imageView")})
    layout = set()
    for owner in page.iter():
        for rule in owner.findall("constraints/constraint"):
            first = names.get(rule.get("firstItem", owner.get("id")), "?")
            other = (names.get(rule.get("secondItem"), "?"), rule.get("secondAttribute")) if rule.get("secondItem") else ()
            layout.add((first, rule.get("firstAttribute"), *other, float(rule.get("constant", "0"))))
    problems = [f"{path.name}: missing {rule}" for rule in sorted(IOS_LAUNCH_LAYOUT - layout, key=str)]
    problems += [f"{path.name}: unexpected {rule}" for rule in sorted(layout - IOS_LAUNCH_LAYOUT, key=str)]
    color = page.find("color[@key='backgroundColor']")
    if color is None or color.get("name") != "LaunchBackground":
        problems.append(f"{path.name}: the background is not LaunchBackground")
    return problems


def generate_ios_launch_background_colorset(spec: dict[str, Any]) -> str:
    launch_bg = spec["canvas"].get("launchBackground", {})
    light_hex = launch_bg.get("light", "#F4F5F7")
    dark_hex = launch_bg.get("dark", "#08090A")
    lr, lg, lb = hex_to_rgb_floats(light_hex)
    dr, dg, db = hex_to_rgb_floats(dark_hex)
    payload = {
        "colors": [
            {
                "color": {
                    "color-space": "srgb",
                    "components": {
                        "alpha": "1.000",
                        "blue": f"{lb:.4f}",
                        "green": f"{lg:.4f}",
                        "red": f"{lr:.4f}",
                    },
                },
                "idiom": "universal",
            },
            {
                "appearances": [
                    {
                        "appearance": "luminosity",
                        "value": "dark",
                    }
                ],
                "color": {
                    "color-space": "srgb",
                    "components": {
                        "alpha": "1.000",
                        "blue": f"{db:.4f}",
                        "green": f"{dg:.4f}",
                        "red": f"{dr:.4f}",
                    },
                },
                "idiom": "universal",
            },
        ],
        "info": {
            "author": "xcode",
            "version": 1,
        },
    }
    return json.dumps(payload, indent=2, separators=(",", " : ")) + "\n"


def generate_ios_launch_imageset(stem: str) -> str:
    payload = {
        "images": [
            {
                "filename": f"{stem}@2x.png",
                "idiom": "universal",
                "scale": "2x",
            },
            {
                "filename": f"{stem}@3x.png",
                "idiom": "universal",
                "scale": "3x",
            },
            {
                "appearances": [
                    {
                        "appearance": "luminosity",
                        "value": "dark",
                    }
                ],
                "filename": f"{stem}-Dark@2x.png",
                "idiom": "universal",
                "scale": "2x",
            },
            {
                "appearances": [
                    {
                        "appearance": "luminosity",
                        "value": "dark",
                    }
                ],
                "filename": f"{stem}-Dark@3x.png",
                "idiom": "universal",
                "scale": "3x",
            },
        ],
        "info": {
            "author": "xcode",
            "version": 1,
        },
    }
    return json.dumps(payload, indent=2, separators=(",", " : ")) + "\n"


def update_android_splash_colors(colors_path: Path, colors: dict[str, str]) -> str:
    updated = colors_path.read_text(encoding="utf-8")
    for name, value in colors.items():
        updated, count = re.subn(
            rf'(<color\s+name="{name}">)#[0-9A-Fa-f]{{6,8}}(</color>)',
            rf"\g<1>{value.upper()}\g<2>",
            updated,
        )
        if count == 0:
            raise RuntimeError(f"Could not locate {name} in {colors_path}")
    return updated


# ---------------------------------------------------------------------------
# Raster Rendering Backends: macOS Native Swift (Zero Deps) & Linux Chromium
# ---------------------------------------------------------------------------

MACOS_SWIFT_RENDERER = r"""
import Accelerate
import AppKit
import CoreGraphics
import Foundation
import ImageIO
import SwiftUI
import UniformTypeIdentifiers

let srgbSpace = CGColorSpace(name: CGColorSpace.sRGB)!

struct RGB {
    let r: CGFloat
    let g: CGFloat
    let b: CGFloat
    init(_ hex: String) {
        let clean = hex.trimmingCharacters(in: .whitespacesAndNewlines).replacingOccurrences(of: "#", with: "")
        var val: UInt64 = 0
        Scanner(string: clean).scanHexInt64(&val)
        self.r = CGFloat((val >> 16) & 0xFF) / 255.0
        self.g = CGFloat((val >> 8) & 0xFF) / 255.0
        self.b = CGFloat(val & 0xFF) / 255.0
    }
    func cgColor(alpha: CGFloat = 1.0) -> CGColor {
        CGColor(colorSpace: srgbSpace, components: [r, g, b, alpha])!
    }
}

func makeContext(width: Int, height: Int, opaque: Bool) -> CGContext {
    let alphaInfo: CGImageAlphaInfo = opaque ? .noneSkipLast : .premultipliedLast
    guard let ctx = CGContext(
        data: nil, width: width, height: height, bitsPerComponent: 8,
        bytesPerRow: width * 4, space: srgbSpace, bitmapInfo: alphaInfo.rawValue
    ) else { fatalError("Failed to allocate CGContext") }
    ctx.setAllowsAntialiasing(true)
    ctx.setShouldAntialias(true)
    ctx.interpolationQuality = .high
    return ctx
}

func gaussianBlur(_ image: CGImage, radius: CGFloat) -> CGImage {
    let w = image.width
    let h = image.height
    let rowBytes = w * 4
    var src = [UInt8](repeating: 0, count: h * rowBytes)
    var tmp = [UInt8](repeating: 0, count: h * rowBytes)
    let ctx = CGContext(
        data: &src, width: w, height: h, bitsPerComponent: 8,
        bytesPerRow: rowBytes, space: srgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    )!
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: w, height: h))
    var k = Int(floor(radius * 1.88))
    if k < 3 { k = 3 }
    if k % 2 == 0 { k += 1 }
    let kernel = UInt32(k)
    for _ in 0..<3 {
        src.withUnsafeMutableBytes { sp in
            tmp.withUnsafeMutableBytes { tp in
                var sBuf = vImage_Buffer(data: sp.baseAddress!, height: vImagePixelCount(h), width: vImagePixelCount(w), rowBytes: rowBytes)
                var dBuf = vImage_Buffer(data: tp.baseAddress!, height: vImagePixelCount(h), width: vImagePixelCount(w), rowBytes: rowBytes)
                vImageBoxConvolve_ARGB8888(&sBuf, &dBuf, nil, 0, 0, kernel, kernel, nil, vImage_Flags(kvImageEdgeExtend))
            }
        }
        swap(&src, &tmp)
    }
    let outCtx = CGContext(
        data: &src, width: w, height: h, bitsPerComponent: 8,
        bytesPerRow: rowBytes, space: srgbSpace,
        bitmapInfo: CGImageAlphaInfo.premultipliedLast.rawValue
    )!
    return outCtx.makeImage()!
}

func rasterizeVectorOrRaster(_ path: String, size: Int = 1024) -> CGImage {
    rasterize(path, width: size, height: size)
}

func rasterize(_ path: String, width: Int, height: Int) -> CGImage {
    guard let nsImg = NSImage(contentsOfFile: path) else {
        fatalError("Unable to load icon source: \(path)")
    }
    let ctx = makeContext(width: width, height: height, opaque: false)
    NSGraphicsContext.saveGraphicsState()
    let nsCtx = NSGraphicsContext(cgContext: ctx, flipped: false)
    NSGraphicsContext.current = nsCtx
    nsImg.draw(in: NSRect(x: 0, y: 0, width: width, height: height), from: .zero, operation: .sourceOver, fraction: 1.0)
    NSGraphicsContext.restoreGraphicsState()
    return ctx.makeImage()!
}

func compositeMaster(
    sourcePath: String,
    isPreRenderedPng: Bool,
    cfg: [String: Any]
) -> CGImage {
    let size = 1024
    let f = CGFloat(size)
    if isPreRenderedPng {
        let img = rasterizeVectorOrRaster(sourcePath, size: size)
        let ctx = makeContext(width: size, height: size, opaque: true)
        ctx.draw(img, in: CGRect(x: 0, y: 0, width: f, height: f))
        return ctx.makeImage()!
    }

    let ctx = makeContext(width: size, height: size, opaque: true)
    let gradType = (cfg["gradientType"] as? String) ?? "linear"
    if gradType == "radial" {
        let inner = RGB((cfg["gradientInner"] as? String) ?? "#1E1F22")
        let outer = RGB((cfg["gradientOuter"] as? String) ?? "#0A0A0B")
        let cx = f * CGFloat((cfg["radialCenterX"] as? NSNumber)?.doubleValue ?? 0.5)
        let cyTop = CGFloat((cfg["radialCenterY"] as? NSNumber)?.doubleValue ?? 0.3)
        let cy = f * (1.0 - cyTop)
        let rad = f * CGFloat((cfg["radialRadius"] as? NSNumber)?.doubleValue ?? 0.8)
        let radGrad = CGGradient(
            colorsSpace: srgbSpace,
            colors: [inner.cgColor(), outer.cgColor()] as CFArray,
            locations: [0.0, 1.0]
        )!
        ctx.drawRadialGradient(
            radGrad,
            startCenter: CGPoint(x: cx, y: cy), startRadius: 0,
            endCenter: CGPoint(x: cx, y: cy), endRadius: rad,
            options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
        )
    } else if let solidBg = cfg["backgroundColor"] as? String {
        ctx.setFillColor(RGB(solidBg).cgColor())
        ctx.fill(CGRect(x: 0, y: 0, width: f, height: f))
    } else {
        let top = RGB(cfg["gradientTop"] as! String)
        let mid = RGB(cfg["gradientMid"] as! String)
        let bot = RGB(cfg["gradientBottom"] as! String)
        let bgGrad = CGGradient(
            colorsSpace: srgbSpace,
            colors: [top.cgColor(), mid.cgColor(), bot.cgColor()] as CFArray,
            locations: [0.0, 0.52, 1.0]
        )!
        ctx.drawLinearGradient(bgGrad, start: CGPoint(x: 512, y: 1024), end: CGPoint(x: 512, y: 0), options: [])

        let auraAlpha = CGFloat((cfg["auraAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
        if auraAlpha > 0 {
            let aura = RGB(cfg["auraColor"] as! String)
            let auraMid = RGB(cfg["auraMidColor"] as! String)
            let auraMidAlpha = CGFloat((cfg["auraMidAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
            let auraCY = CGFloat((cfg["auraCenterY"] as? NSNumber)?.doubleValue ?? 0.48)
            let auraGrad = CGGradient(
                colorsSpace: srgbSpace,
                colors: [aura.cgColor(alpha: auraAlpha), auraMid.cgColor(alpha: auraMidAlpha), bot.cgColor(alpha: 0.0)] as CFArray,
                locations: [0.0, 0.55, 1.0]
            )!
            ctx.drawRadialGradient(
                auraGrad,
                startCenter: CGPoint(x: 512, y: f * (1.0 - auraCY)), startRadius: 0,
                endCenter: CGPoint(x: 512, y: 512), endRadius: 540,
                options: [.drawsBeforeStartLocation, .drawsAfterEndLocation]
            )
        }
    }

    let topRimAlpha = CGFloat((cfg["topRimAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if topRimAlpha > 0 && gradType != "radial" {
        let topRim = RGB((cfg["topRimColor"] as? String) ?? "#FFFFFF")
        let rimHeight: CGFloat = 12.0
        let rimGrad = CGGradient(
            colorsSpace: srgbSpace,
            colors: [topRim.cgColor(alpha: topRimAlpha), topRim.cgColor(alpha: 0.0)] as CFArray,
            locations: [0.0, 1.0]
        )!
        ctx.saveGState()
        ctx.clip(to: CGRect(x: 0, y: f - rimHeight, width: f, height: rimHeight))
        ctx.drawLinearGradient(rimGrad, start: CGPoint(x: 512, y: f), end: CGPoint(x: 512, y: f - rimHeight), options: [])
        ctx.restoreGState()
    }

    let fg = rasterizeVectorOrRaster(sourcePath, size: size)
    let markScale = CGFloat((cfg["markScaleRatio"] as? NSNumber)?.doubleValue ?? 1.0)
    let drawSide = f * markScale
    let drawOffset = (f - drawSide) / 2.0
    let fgRect = CGRect(x: drawOffset, y: drawOffset, width: drawSide, height: drawSide)

    let wideR = CGFloat((cfg["bloomWideRadius"] as? NSNumber)?.doubleValue ?? 0.0)
    let wideA = CGFloat((cfg["bloomWideAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if wideR > 0 && wideA > 0 {
        let wideGlow = gaussianBlur(fg, radius: wideR)
        ctx.saveGState()
        ctx.setBlendMode(.screen)
        ctx.setAlpha(wideA)
        ctx.draw(wideGlow, in: fgRect)
        ctx.restoreGState()
    }

    let tightR = CGFloat((cfg["bloomTightRadius"] as? NSNumber)?.doubleValue ?? 0.0)
    let tightA = CGFloat((cfg["bloomTightAlpha"] as? NSNumber)?.doubleValue ?? 0.0)
    if tightR > 0 && tightA > 0 {
        let tightGlow = gaussianBlur(fg, radius: tightR)
        ctx.saveGState()
        ctx.setBlendMode(.screen)
        ctx.setAlpha(tightA)
        ctx.draw(tightGlow, in: fgRect)
        ctx.restoreGState()
    }

    ctx.draw(fg, in: fgRect)
    return ctx.makeImage()!
}

func renderTinted(monoSvgPath: String) -> CGImage {
    let size = 1024
    let f = CGFloat(size)
    let ctx = makeContext(width: size, height: size, opaque: true)
    ctx.setFillColor(RGB("#000000").cgColor())
    ctx.fill(CGRect(x: 0, y: 0, width: f, height: f))
    let fg = rasterizeVectorOrRaster(monoSvgPath, size: size)
    ctx.draw(fg, in: CGRect(x: 0, y: 0, width: f, height: f))
    return ctx.makeImage()!
}

func resizeOpaque(_ image: CGImage, size: Int) -> CGImage {
    let ctx = makeContext(width: size, height: size, opaque: true)
    ctx.draw(image, in: CGRect(x: 0, y: 0, width: size, height: size))
    return ctx.makeImage()!
}

func savePNG(_ image: CGImage, to path: String, opaque: Bool) {
    let url = URL(fileURLWithPath: path)
    try? FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
    let outImg: CGImage
    if opaque {
        let ctx = makeContext(width: image.width, height: image.height, opaque: true)
        ctx.draw(image, in: CGRect(x: 0, y: 0, width: image.width, height: image.height))
        outImg = ctx.makeImage()!
    } else {
        outImg = image
    }
    guard let dest = CGImageDestinationCreateWithURL(url as CFURL, UTType.png.identifier as CFString, 1, nil) else {
        fatalError("Cannot create PNG destination: \(path)")
    }
    CGImageDestinationAddImage(dest, outImg, nil)
    guard CGImageDestinationFinalize(dest) else {
        fatalError("Cannot write PNG: \(path)")
    }
}

let jobPath = CommandLine.arguments[1]
let data = try Data(contentsOf: URL(fileURLWithPath: jobPath))
let job = try JSONSerialization.jsonObject(with: data) as! [String: Any]
let root = job["repoRoot"] as! String
let spec = job["spec"] as! [String: Any]
let canvas = spec["canvas"] as! [String: Any]

let defaultImg = compositeMaster(
    sourcePath: job["defaultSource"] as! String,
    isPreRenderedPng: job["defaultIsPng"] as! Bool,
    cfg: canvas["default"] as! [String: Any]
)
let darkImg = compositeMaster(
    sourcePath: job["darkSource"] as! String,
    isPreRenderedPng: job["darkIsPng"] as! Bool,
    cfg: canvas["dark"] as! [String: Any]
)
let watchCfg = (canvas["watch"] as? [String: Any]) ?? (canvas["dark"] as! [String: Any])
let watchImg = compositeMaster(
    sourcePath: job["watchSource"] as! String,
    isPreRenderedPng: job["watchIsPng"] as! Bool,
    cfg: watchCfg
)
let androidCfg = (canvas["androidAdaptive"] as? [String: Any]) ?? (canvas["dark"] as! [String: Any])
let androidImg = compositeMaster(
    sourcePath: job["darkSource"] as! String,
    isPreRenderedPng: job["darkIsPng"] as! Bool,
    cfg: androidCfg
)
let tintedImg = renderTinted(monoSvgPath: job["monoSvg"] as! String)

let iosAppIcon = "\(root)/apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset"
savePNG(defaultImg, to: "\(iosAppIcon)/AppIcon.png", opaque: true)
savePNG(darkImg, to: "\(iosAppIcon)/AppIcon-Dark.png", opaque: true)
savePNG(tintedImg, to: "\(iosAppIcon)/AppIcon-Tinted.png", opaque: true)

let iosPreview = "\(root)/apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset"
savePNG(resizeOpaque(defaultImg, size: 128), to: "\(iosPreview)/AntigravityAppIconPreview@2x.png", opaque: true)
savePNG(resizeOpaque(defaultImg, size: 192), to: "\(iosPreview)/AntigravityAppIconPreview@3x.png", opaque: true)
savePNG(resizeOpaque(darkImg, size: 128), to: "\(iosPreview)/AntigravityAppIconPreview-Dark@2x.png", opaque: true)
savePNG(resizeOpaque(darkImg, size: 192), to: "\(iosPreview)/AntigravityAppIconPreview-Dark@3x.png", opaque: true)

let iosAssets = "\(root)/apps/ios/App/Resources/Assets.xcassets"
for (suffix, scale) in [("@2x", 2), ("@3x", 3)] {
    for (name, icon, wordmark) in [("", "launchIconLight", "wordmarkLight"), ("-Dark", "launchIconDark", "wordmarkDark")] {
        savePNG(
            rasterize(job[icon] as! String, width: 96 * scale, height: 96 * scale),
            to: "\(iosAssets)/LaunchIcon.imageset/LaunchIcon\(name)\(suffix).png",
            opaque: false
        )
        savePNG(
            rasterize(job[wordmark] as! String, width: 200 * scale, height: 80 * scale),
            to: "\(iosAssets)/LaunchWordmark.imageset/LaunchWordmark\(name)\(suffix).png",
            opaque: false
        )
    }
}

let watchIcon = "\(root)/apps/ios/Watch/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png"
savePNG(watchImg, to: watchIcon, opaque: true)

let androidRes = "\(root)/apps/android/app/src/main/res"
for (folder, px) in [("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)] {
    let resized = resizeOpaque(androidImg, size: px)
    savePNG(resized, to: "\(androidRes)/\(folder)/ic_launcher.png", opaque: true)
    savePNG(resized, to: "\(androidRes)/\(folder)/ic_launcher_round.png", opaque: true)
}
savePNG(resizeOpaque(androidImg, size: 512), to: "\(root)/docs/store/google-play/ic_play_store_512.png", opaque: true)
print("[OK] macOS native Swift renderer exported all 27 raster PNG targets")
"""


def render_rasters_macos(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> None:
    sources = spec["sources"]
    color_png = brand_dir / sources.get("colorPngOverride", "app-icon.png")
    color_svg = brand_dir / sources["colorSvg"]
    dark_png = brand_dir / sources.get("darkPngOverride", "app-icon-dark.png")
    dark_svg = brand_dir / sources.get("darkSvgOverride", "app-icon-dark.svg")
    watch_png = brand_dir / sources.get("watchPngOverride", "app-icon-watch.png")
    watch_svg = brand_dir / sources.get("watchSvgOverride", "app-icon-watch.svg")
    mono_svg = brand_dir / sources["monochromeSvg"]

    default_is_png = color_png.is_file()
    default_source = str(color_png if default_is_png else color_svg)
    if dark_png.is_file():
        dark_is_png, dark_source = True, str(dark_png)
    elif dark_svg.is_file():
        dark_is_png, dark_source = False, str(dark_svg)
    else:
        dark_is_png, dark_source = default_is_png, default_source

    if watch_png.is_file():
        watch_is_png, watch_source = True, str(watch_png)
    elif watch_svg.is_file():
        watch_is_png, watch_source = False, str(watch_svg)
    else:
        watch_is_png, watch_source = dark_is_png, dark_source

    with tempfile.TemporaryDirectory(prefix="pocketion-icons-") as tmpdir:
        tmp = Path(tmpdir)
        swift_file = tmp / "render.swift"
        job_file = tmp / "job.json"
        swift_file.write_text(MACOS_SWIFT_RENDERER, encoding="utf-8")
        wordmarks = {}
        for appearance in ("light", "dark"):
            wordmarks[appearance] = tmp / f"wordmark-{appearance}.svg"
            wordmarks[appearance].write_text(
                recolored_wordmark_svg(brand_dir / sources["launchWordmarkSvg"], spec, appearance), encoding="utf-8"
            )
        job_file.write_text(
            json.dumps(
                {
                    "repoRoot": str(repo_root),
                    "spec": spec,
                    "defaultSource": default_source,
                    "defaultIsPng": default_is_png,
                    "darkSource": dark_source,
                    "darkIsPng": dark_is_png,
                    "watchSource": watch_source,
                    "watchIsPng": watch_is_png,
                    "monoSvg": str(mono_svg),
                    "launchIconLight": str(color_svg),
                    "launchIconDark": str(dark_svg),
                    "wordmarkLight": str(wordmarks["light"]),
                    "wordmarkDark": str(wordmarks["dark"]),
                }
            ),
            encoding="utf-8",
        )
        cmd = [
            "swift",
            "-module-cache-path",
            "/tmp/pocketion-swift-modcache",
            str(swift_file),
            str(job_file),
        ]
        subprocess.run(cmd, check=True)


def render_rasters_chromium(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> None:
    from PIL import Image  # type: ignore
    from wsproto import ConnectionType, WSConnection  # type: ignore
    from wsproto.events import AcceptConnection, Message, Ping, Request  # type: ignore

    chromium_bin = None
    for candidate in ("chromium", "chromium-browser", "google-chrome"):
        path = shutil.which(candidate)
        if path:
            chromium_bin = path
            break
    if not chromium_bin:
        raise RuntimeError("No supported raster backend found (requires macOS Swift or Linux Headless Chromium + Pillow)")

    def capture(html: str, size: int = 1024, height: int | None = None, transparent: bool = False) -> Any:
        height = height or size
        with socket.socket(socket.AF_INET, socket.SOCK_STREAM) as s:
            s.bind(("127.0.0.1", 0))
            port = s.getsockname()[1]
        proc = subprocess.Popen(
            [
                chromium_bin,
                "--headless",
                "--no-sandbox",
                "--disable-gpu",
                "--hide-scrollbars",
                "--disable-dev-shm-usage",
                f"--remote-debugging-port={port}",
                "about:blank",
            ],
            stdout=subprocess.DEVNULL,
            stderr=subprocess.DEVNULL,
        )
        sock = None
        try:
            ws_url = None
            for _ in range(60):
                try:
                    targets = json.loads(urllib.request.urlopen(f"http://127.0.0.1:{port}/json/list", timeout=1).read())
                    for t in targets:
                        if t.get("type") == "page" and t.get("webSocketDebuggerUrl"):
                            ws_url = t["webSocketDebuggerUrl"]
                            break
                    if ws_url:
                        break
                except Exception:
                    time.sleep(0.1)
            if not ws_url:
                raise RuntimeError("Failed to attach to Headless Chromium CDP target")
            parsed = urlparse(ws_url)
            sock = socket.create_connection((parsed.hostname, parsed.port), timeout=15)
            ws = WSConnection(ConnectionType.CLIENT)
            target_path = parsed.path + (f"?{parsed.query}" if parsed.query else "")
            sock.sendall(ws.send(Request(host=f"{parsed.hostname}:{parsed.port}", target=target_path)))
            accepted = False
            while not accepted:
                ws.receive_data(sock.recv(65536))
                for ev in ws.events():
                    if isinstance(ev, AcceptConnection):
                        accepted = True
            msg_id = 0
            rx_buf = ""

            def cdp(method: str, params: dict[str, Any] | None = None) -> dict[str, Any]:
                nonlocal msg_id, rx_buf
                msg_id += 1
                req_id = msg_id
                sock.sendall(ws.send(Message(data=json.dumps({"id": req_id, "method": method, "params": params or {}}))))
                while True:
                    for ev in ws.events():
                        if isinstance(ev, Ping):
                            sock.sendall(ws.send(ev.response()))
                        elif isinstance(ev, Message):
                            rx_buf += ev.data
                            if ev.message_finished:
                                raw = rx_buf
                                rx_buf = ""
                                resp = json.loads(raw)
                                if resp.get("id") == req_id:
                                    if "error" in resp:
                                        raise RuntimeError(f"CDP {method} error: {resp['error']}")
                                    return resp.get("result", {})
                    ws.receive_data(sock.recv(65536))

            cdp("Page.enable")
            cdp("Emulation.setDeviceMetricsOverride", {"width": size, "height": height, "deviceScaleFactor": 1, "mobile": False})
            if transparent:
                cdp("Emulation.setDefaultBackgroundColorOverride", {"color": {"r": 0, "g": 0, "b": 0, "a": 0}})
            frame_id = cdp("Page.getFrameTree")["frameTree"]["frame"]["id"]
            cdp("Page.setDocumentContent", {"frameId": frame_id, "html": html})
            time.sleep(0.15)
            shot = cdp("Page.captureScreenshot", {"format": "png", "clip": {"x": 0, "y": 0, "width": size, "height": height, "scale": 1}})
            return Image.open(io.BytesIO(base64.b64decode(shot["data"]))).convert("RGBA" if transparent else "RGB")
        finally:
            if sock:
                try:
                    sock.close()
                except Exception:
                    pass
            proc.terminate()
            try:
                proc.wait(timeout=5)
            except Exception:
                proc.kill()

    def build_html(svg_text: str, cfg: dict[str, Any]) -> str:
        grad_type = cfg.get("gradientType", "linear")
        mark_scale = float(cfg.get("markScaleRatio", 1.0))
        if grad_type == "radial":
            cx_pct = float(cfg.get("radialCenterX", 0.5)) * 100.0
            cy_pct = float(cfg.get("radialCenterY", 0.3)) * 100.0
            rad_pct = float(cfg.get("radialRadius", 0.8)) * 100.0
            bg_css = f"radial-gradient({rad_pct:.1f}% {rad_pct:.1f}% at {cx_pct:.1f}% {cy_pct:.1f}%, {cfg.get('gradientInner', '#1E1F22')}, {cfg.get('gradientOuter', '#0A0A0B')})"
        elif cfg.get("backgroundColor"):
            bg_css = cfg["backgroundColor"]
        else:
            aura_a = float(cfg.get("auraAlpha", 0.0))
            layers: list[str] = []
            if aura_a > 0:
                aura_r, aura_g, aura_b = [round(v * 255) for v in hex_to_rgb_floats(cfg["auraColor"])]
                mid_r, mid_g, mid_b = [round(v * 255) for v in hex_to_rgb_floats(cfg["auraMidColor"])]
                cy_pct = cfg.get("auraCenterY", 0.476) * 100.0
                layers.append(
                    f"radial-gradient(circle at 50% {cy_pct:.1f}%, rgba({aura_r},{aura_g},{aura_b},{aura_a}) 0%, rgba({mid_r},{mid_g},{mid_b},{cfg.get('auraMidAlpha', 0.0)}) 36%, transparent 64%)"
                )
            layers.append(f"linear-gradient(180deg, {cfg['gradientTop']} 0%, {cfg['gradientMid']} 52%, {cfg['gradientBottom']} 100%)")
            bg_css = ", ".join(layers)

        wide_a = float(cfg.get("bloomWideAlpha", 0.0))
        blur_px = float(cfg.get("bloomTightRadius", 0.0))
        glow_div = (
            f'<div class="glow">{svg_text}</div>'
            if wide_a > 0 and blur_px > 0
            else ""
        )
        top_rim_a = float(cfg.get("topRimAlpha", 0.0))
        rim_div = (
            f'<div style="position:absolute;left:0;right:0;top:0;height:12px;background:linear-gradient(180deg, rgba(255,255,255,{top_rim_a}), transparent)"></div>'
            if top_rim_a > 0 and grad_type != "radial"
            else ""
        )
        return f"""<!DOCTYPE html><html><head><meta charset="utf-8"/><style>
* {{ box-sizing: border-box; margin: 0; padding: 0; }}
html, body {{
  width: 1024px; height: 1024px; overflow: hidden;
  background: {bg_css};
  position: relative;
}}
.glow {{ position: absolute; inset: 0; filter: blur({blur_px * 2.2:.1f}px); opacity: {wide_a}; mix-blend-mode: screen; transform: scale({mark_scale}); }}
.core {{ position: absolute; inset: 0; transform: scale({mark_scale}); }}
svg {{ width: 1024px; height: 1024px; display: block; }}
</style></head><body>{rim_div}{glow_div}<div class="core">{svg_text}</div></body></html>"""

    sources = spec["sources"]
    color_svg = (brand_dir / sources["colorSvg"]).read_text(encoding="utf-8")
    dark_svg_path = brand_dir / sources.get("darkSvgOverride", "app-icon-dark.svg")
    dark_svg = dark_svg_path.read_text(encoding="utf-8") if dark_svg_path.is_file() else color_svg
    watch_svg_path = brand_dir / sources.get("watchSvgOverride", "app-icon-watch.svg")
    watch_svg = watch_svg_path.read_text(encoding="utf-8") if watch_svg_path.is_file() else dark_svg
    mono_svg = (brand_dir / sources["monochromeSvg"]).read_text(encoding="utf-8")

    default_img = capture(build_html(color_svg, spec["canvas"]["default"]))
    dark_img = capture(build_html(dark_svg, spec["canvas"]["dark"]))
    watch_cfg = spec["canvas"].get("watch", spec["canvas"]["dark"])
    watch_img = capture(build_html(watch_svg, watch_cfg))
    android_cfg = spec["canvas"].get("androidAdaptive", spec["canvas"]["dark"])
    android_img = capture(build_html(dark_svg, android_cfg))
    tinted_img = capture(
        f'<!DOCTYPE html><html><body style="margin:0;width:1024px;height:1024px;background:#000">{mono_svg}</body></html>'
    )

    appicon_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    preview_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "AntigravityAppIconPreview.imageset"
    watch_dir = repo_root / "apps" / "ios" / "Watch" / "Resources" / "Assets.xcassets" / "AppIcon.appiconset"
    default_img.save(appicon_dir / "AppIcon.png", format="PNG", optimize=True)
    dark_img.save(appicon_dir / "AppIcon-Dark.png", format="PNG", optimize=True)
    tinted_img.save(appicon_dir / "AppIcon-Tinted.png", format="PNG", optimize=True)
    watch_img.save(watch_dir / "AppIcon.png", format="PNG", optimize=True)
    default_img.resize((128, 128), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview@2x.png", format="PNG", optimize=True)
    default_img.resize((192, 192), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview@3x.png", format="PNG", optimize=True)
    dark_img.resize((128, 128), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview-Dark@2x.png", format="PNG", optimize=True)
    dark_img.resize((192, 192), Image.Resampling.LANCZOS).save(preview_dir / "AntigravityAppIconPreview-Dark@3x.png", format="PNG", optimize=True)

    # Launch pictures are drawn at their final size on a transparent background.
    assets_dir = repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets"
    for stem, width, height, pictures in (
        ("LaunchIcon", 96, 96, {"": color_svg, "-Dark": dark_svg}),
        ("LaunchWordmark", 200, 80, {
            "": recolored_wordmark_svg(brand_dir / sources["launchWordmarkSvg"], spec, "light"),
            "-Dark": recolored_wordmark_svg(brand_dir / sources["launchWordmarkSvg"], spec, "dark"),
        }),
    ):
        target_dir = assets_dir / f"{stem}.imageset"
        target_dir.mkdir(parents=True, exist_ok=True)
        for suffix, svg in pictures.items():
            for scale in (2, 3):
                w, h = width * scale, height * scale
                html = f'<!DOCTYPE html><html><body style="margin:0"><style>svg{{display:block;width:{w}px;height:{h}px}}</style>{svg}</body></html>'
                capture(html, w, h, transparent=True).save(target_dir / f"{stem}{suffix}@{scale}x.png", format="PNG", optimize=True)

    android_res = repo_root / "apps" / "android" / "app" / "src" / "main" / "res"
    for folder, size in (("mipmap-mdpi", 48), ("mipmap-hdpi", 72), ("mipmap-xhdpi", 96), ("mipmap-xxhdpi", 144), ("mipmap-xxxhdpi", 192)):
        r = android_img.resize((size, size), Image.Resampling.LANCZOS)
        r.save(android_res / folder / "ic_launcher.png", format="PNG", optimize=True)
        r.save(android_res / folder / "ic_launcher_round.png", format="PNG", optimize=True)
    android_img.resize((512, 512), Image.Resampling.LANCZOS).save(repo_root / "docs" / "store" / "google-play" / "ic_play_store_512.png", format="PNG", optimize=True)
    print("[OK] Headless Chromium backend exported raster PNG targets")


# ---------------------------------------------------------------------------
# Entrypoint & Drift Checker
# ---------------------------------------------------------------------------

EXPECTED_RASTER_OUTPUTS = [
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png",
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon-Dark.png",
    "apps/ios/App/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon-Tinted.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview-Dark@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/AntigravityAppIconPreview.imageset/AntigravityAppIconPreview-Dark@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchIcon.imageset/LaunchIcon@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchIcon.imageset/LaunchIcon@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchIcon.imageset/LaunchIcon-Dark@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchIcon.imageset/LaunchIcon-Dark@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchWordmark.imageset/LaunchWordmark@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchWordmark.imageset/LaunchWordmark@3x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchWordmark.imageset/LaunchWordmark-Dark@2x.png",
    "apps/ios/App/Resources/Assets.xcassets/LaunchWordmark.imageset/LaunchWordmark-Dark@3x.png",
    "apps/ios/Watch/Resources/Assets.xcassets/AppIcon.appiconset/AppIcon.png",
    "apps/android/app/src/main/res/mipmap-mdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-mdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-hdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-hdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xhdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xxhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xxhdpi/ic_launcher_round.png",
    "apps/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher.png",
    "apps/android/app/src/main/res/mipmap-xxxhdpi/ic_launcher_round.png",
    "docs/store/google-play/ic_play_store_512.png",
]


def compute_deterministic_outputs(repo_root: Path, brand_dir: Path, spec: dict[str, Any]) -> dict[Path, str]:
    verify_ring_matches_masters(brand_dir, spec)
    sources = spec["sources"]
    color_svg = brand_dir / sources["colorSvg"]
    dark_svg = brand_dir / sources.get("darkSvgOverride", "app-icon-dark.svg")
    wordmark_svg = brand_dir / sources["launchWordmarkSvg"]
    wordmark = spec["canvas"]["launchWordmark"]
    android_fg_svg = dark_svg if (spec["canvas"].get("androidAdaptive") and dark_svg.is_file()) else color_svg
    mono_svg = brand_dir / sources["monochromeSvg"]
    safe_scale = float(spec["canvas"].get("androidAdaptiveSafeScale", 0.6771))
    adaptive_box = 102.4 * safe_scale

    colors_light = repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "values" / "colors.xml"
    colors_night = repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "values-night" / "colors.xml"
    launch_bg = spec["canvas"].get("launchBackground", {})
    launch_bg_light = launch_bg.get("light", "#F4F5F7")
    launch_bg_dark = launch_bg.get("dark", "#08090A")

    return {
        repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "LaunchBackground.colorset" / "Contents.json": (
            generate_ios_launch_background_colorset(spec)
        ),
        repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "LaunchIcon.imageset" / "Contents.json": (
            generate_ios_launch_imageset("LaunchIcon")
        ),
        repo_root / "apps" / "ios" / "App" / "Resources" / "Assets.xcassets" / "LaunchWordmark.imageset" / "Contents.json": (
            generate_ios_launch_imageset("LaunchWordmark")
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_background.xml": (
            generate_android_background_xml(spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_foreground.xml": (
            generate_android_foreground_xml(android_fg_svg, mono_svg, spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_splash_foreground.xml": (
            generate_android_foreground_xml(color_svg, mono_svg, spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable-night" / "ic_splash_foreground.xml": (
            generate_android_foreground_xml(dark_svg, mono_svg, spec)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "launch_wordmark.xml": (
            generate_android_launch_wordmark_xml(wordmark_svg)
        ),
        repo_root / "apps" / "android" / "app" / "src" / "main" / "res" / "drawable" / "ic_launcher_monochrome.xml": (
            generate_android_monochrome_xml(
                mono_svg,
                viewport_dp=108,
                safe_box_dp=adaptive_box,
                min_stroke_dp=2.2,
                header_comment="Android 13+ Material You Monochrome Adaptive Icon Layer",
            )
        ),
        repo_root / "apps" / "android" / "core-platform" / "src" / "main" / "res" / "drawable" / "ic_stat_brand.xml": (
            generate_android_monochrome_xml(
                mono_svg,
                viewport_dp=24,
                safe_box_dp=18.6,
                min_stroke_dp=1.85,
                header_comment="Android Status Bar & Live Update Notification Monochrome Brand Icon (24dp)",
            )
        ),
        colors_light: update_android_splash_colors(
            colors_light,
            {
                "launch_background": launch_bg_light,
                "launch_icon_background": spec["canvas"]["default"]["gradientTop"],
                "launch_wordmark_name": wordmark["light"]["name"],
                "launch_wordmark_line": wordmark["light"]["line"],
            },
        ),
        colors_night: update_android_splash_colors(
            colors_night,
            {
                "launch_background": launch_bg_dark,
                "launch_icon_background": spec["canvas"]["androidSplashIconBackground"],
                "launch_wordmark_name": wordmark["dark"]["name"],
                "launch_wordmark_line": wordmark["dark"]["line"],
            },
        ),
        repo_root / "apps" / "ios" / "SharedUI" / "Brand" / "AntigravityBrandMark.swift": (
            generate_apple_swift_brand_mark(mono_svg, spec)
        ),
    }


def main() -> int:
    parser = argparse.ArgumentParser(description="Sync all PocketIon brand icon assets from assets/brand/.")
    parser.add_argument(
        "--check",
        action="store_true",
        help="Verify all generated vector/Swift/XML outputs are in sync with assets/brand/ without writing files.",
    )
    parser.add_argument(
        "--vectors-only",
        action="store_true",
        help="Regenerate only deterministic XML/Swift outputs (skip raster PNG rendering).",
    )
    args = parser.parse_args()

    repo_root = Path(__file__).resolve().parent.parent
    brand_dir = repo_root / "assets" / "brand"
    spec_path = brand_dir / "icon-spec.json"
    if not spec_path.is_file():
        print(f"[ERROR] Missing single source of truth spec: {spec_path}", file=sys.stderr)
        return 1

    spec = json.loads(spec_path.read_text(encoding="utf-8"))
    generated = compute_deterministic_outputs(repo_root, brand_dir, spec)

    if args.check:
        drifted: list[str] = []
        for target, expected in generated.items():
            if not target.is_file() or target.read_text(encoding="utf-8") != expected:
                drifted.append(str(target.relative_to(repo_root)))
        missing_rasters = [
            rel for rel in EXPECTED_RASTER_OUTPUTS if not (repo_root / rel).is_file()
        ]
        differing = website_ring_problems(repo_root, spec) + ios_launch_screen_problems(repo_root)
        if drifted or missing_rasters or differing:
            if differing:
                print("[DIFFERENT] Kept by hand, correct them there:", file=sys.stderr)
                for problem in differing:
                    print(f"  - {problem}", file=sys.stderr)
            if drifted:
                print("[DRIFT] Out-of-sync generated brand assets (run `python3 scripts/render-brand-icons.py`):", file=sys.stderr)
                for p in drifted:
                    print(f"  - {p}", file=sys.stderr)
            if missing_rasters:
                print("[MISSING] Required raster icon outputs missing:", file=sys.stderr)
                for p in missing_rasters:
                    print(f"  - {p}", file=sys.stderr)
            return 1
        print(f"[OK] Brand icon SSOT verified: {len(generated)} generated vector/Swift targets + {len(EXPECTED_RASTER_OUTPUTS)} rasters in sync with assets/brand/")
        return 0

    for target, content in generated.items():
        target.parent.mkdir(parents=True, exist_ok=True)
        target.write_text(content, encoding="utf-8")
        print(f"[OK] Synced {target.relative_to(repo_root)}")

    if not args.vectors_only:
        if platform.system() == "Darwin" and shutil.which("swift"):
            render_rasters_macos(repo_root, brand_dir, spec)
        else:
            render_rasters_chromium(repo_root, brand_dir, spec)

    return 0


if __name__ == "__main__":
    raise SystemExit(main())
