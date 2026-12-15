"""PocketIon UE v2 — the standard, as data.

Every board is generated through v2common.page(), which calls normalize() so the
published boards always sit on these scales. Sources:
  - Apple HIG Typography (Large default):  https://developer.apple.com/design/human-interface-guidelines/typography
  - Apple Adopting Liquid Glass:           https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass
  - Material motion tokens:                https://github.com/material-components/material-components-android/blob/master/docs/theming/Motion.md
  - Compose Button (M3 Expressive sizes):  https://developer.android.com/develop/ui/compose/components/button
"""
import re

# ------------------------------------------------------------------ typography
# iOS: HIG text styles at the default "Large" size  (style: size / leading / weight)
IOS_TYPE = {
    'largeTitle': (34, 41, 700), 'title1': (28, 34, 700), 'title2': (22, 28, 700), 'title3': (20, 25, 600),
    'headline': (17, 22, 600), 'body': (17, 22, 400), 'callout': (16, 21, 400), 'subhead': (15, 20, 400),
    'footnote': (13, 18, 400), 'caption1': (12, 16, 400), 'caption2': (11, 13, 400),
}
# Android: Material 3 default type scale (sp)
AND_TYPE = {
    'displayLarge': (57, 64, 400), 'displayMedium': (45, 52, 400), 'displaySmall': (36, 44, 400),
    'headlineLarge': (32, 40, 400), 'headlineMedium': (28, 36, 400), 'headlineSmall': (24, 32, 400),
    'titleLarge': (22, 28, 400), 'titleMedium': (16, 24, 500), 'titleSmall': (14, 20, 500),
    'bodyLarge': (16, 24, 400), 'bodyMedium': (14, 20, 400), 'bodySmall': (12, 16, 400),
    'labelLarge': (14, 20, 500), 'labelMedium': (12, 16, 500), 'labelSmall': (11, 16, 500),
}
IOS_SIZES = sorted({v[0] for v in IOS_TYPE.values()})
AND_SIZES = sorted({v[0] for v in AND_TYPE.values()})

# Off-scale sizes found in the v2 boards → the style they meant.
IOS_SNAP = {10: 11, 11.5: 12, 12.5: 13, 13.5: 13, 14: 15, 14.5: 15, 15.5: 16, 16.5: 17, 18: 17, 19: 20, 21: 20,
            24: 22, 26: 28, 27: 28, 30: 28, 32: 34}
AND_SNAP = {10: 11, 11.5: 12, 12.5: 12, 13: 14, 13.5: 14, 14.5: 14, 15: 16, 15.5: 16, 17: 16, 18: 16, 19: 22,
            20: 22, 21: 22, 64: 57}

# ------------------------------------------------------------------ spacing, radius, sizes
SPACE = [2, 4, 6, 8, 10, 12, 14, 16, 20, 24, 28, 32, 40, 48]
ROW = {
    'ios': {'inset': 16, 'slot': 34, 'gap': 12, 'trail_gap': 12, 'trail_inset': 14, 'text_x': 62, 'h1': 54, 'h2': 60},
    'and': {'inset': 16, 'slot': 40, 'gap': 16, 'trail_gap': 16, 'trail_inset': 16, 'text_x': 72, 'h1': 56, 'h2': 72},
}
RADIUS = {
    'ios': {'badge': 14, 'card': 18, 'group_in_sheet': 22, 'menu': 24, 'popover': 22, 'dock': 26, 'sheet': 44, 'button': 'capsule'},
    # M3 shape scale: XS 4 · S 8 · M 12 · L 16 · L+ 20 · XL 28 · XL+ 32 · XXL 48 · full
    'and': {'xs': 4, 's': 8, 'm': 12, 'l': 16, 'l_plus': 20, 'xl': 28, 'xl_plus': 32, 'xxl': 48, 'button': 'full'},
}
BUTTON = {
    'ios': {'compact': 36, 'regular': 44, 'large': 50},   # min hit region 44×44 (HIG); compact only inside cards
    'and': {'xs': 32, 's': 40, 'm': 56},                  # M3 Expressive: XS 32 · S 40 (default) · M 56
}
CAPSULE = {
    'ios': {'badge': (34, 28), 'chip': 30, 'filter': 32, 'toolbar_pill': 36, 'glass_button': 44},
    'and': {'lead_box': (40, 40), 'chip': 32, 'icon_button': 48},
}
ICON = {
    'ios': {'inline': 13, 'in_badge': 15, 'row_glyph': 18, 'toolbar': 20, 'composer': 21, 'stroke': 2.0},
    'and': {'inline': 16, 'in_box': 20, 'toolbar': 24, 'stroke': 2.0},
}

# ------------------------------------------------------------------ colour
# Android surface roles (dark). Stray greys in the boards are remapped to these.
AND_SURFACE = {'surface': '#08090A', 'containerLowest': '#0B0C0E', 'containerLow': '#141517', 'container': '#1B1C1E',
               'containerHigh': '#222326', 'containerHighest': '#2B2C2F', 'secondaryContainer': '#2E3545',
               'onSecondaryContainer': '#D6E3FF', 'outlineVariant': 'rgba(255,255,255,0.12)'}
COLOR_REMAP = {
    # Android chrome greys → surface roles
    '#1A1B1D': '#1B1C1E', '#1E1F22': '#141517', '#1E2023': '#141517', '#2A2C30': '#2B2C2F', '#2A2B2E': '#2B2C2F',
    '#2E3033': '#2B2C2F', '#3A3C40': '#2B2C2F', '#2B2C30': '#2B2C2F', '#232427': '#222326',
    # neutral text tiers → canvas tokens (ink / sec / muted / faint)
    '#F0F1F4': '#F4F5F6', '#6E7076': '#808288', '#686B72': '#808288', '#5A5C62': '#5E6066', '#55585F': '#5E6066',
    # iOS switch on = systemGreen (dark)
    '#34C77B': '#30D158',
}

# ------------------------------------------------------------------ motion
MOTION = {
    'ios': {  # SwiftUI springs (response s / dampingFraction)
        'sheet': (0.35, 0.86), 'popover_menu': (0.30, 0.82), 'press': (0.20, 1.0), 'expand': (0.32, 0.90),
        'composer_morph': (0.25, 1.0), 'island': (0.45, 0.78), 'max_duration_s': 0.5,
    },
    'and': {  # Material springs (damping ratio, stiffness)
        'fastSpatial': (0.9, 1400), 'defaultSpatial': (0.9, 700), 'slowSpatial': (0.9, 300),
        'fastEffects': (1.0, 3800), 'defaultEffects': (1.0, 1600), 'slowEffects': (1.0, 800),
    },
}


def _snap_fonts(html, table):
    def rep(m):
        v = float(m.group(1))
        if v in table:
            n = table[v]
            return f'font-size: {int(n) if float(n).is_integer() else n}px'
        return m.group(0)
    return re.sub(r'font-size:\s*([\d.]+)px', rep, html)


def _remap_colors(html):
    def rep(m):
        h = m.group(0).upper()
        return COLOR_REMAP.get(h, m.group(0))
    return re.sub(r'#[0-9A-Fa-f]{6}\b', rep, html)


def normalize(html, name):
    if name.startswith('v2-ios-'):
        return _remap_colors(_snap_fonts(html, IOS_SNAP))
    if name.startswith('v2-and-'):
        return _remap_colors(_snap_fonts(html, AND_SNAP))
    return html
