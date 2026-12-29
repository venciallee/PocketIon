"""PocketIon UE v2 — the standard, as data. Sizes, colours, states, words and parts come from specs/ue/ue-spec.json, the
same file the apps' code is made from (scripts/render-ue-spec.py).

Every board is generated through v2common.page(), which calls normalize() so the
published boards always sit on these scales. Sources:
  - Apple HIG Typography (Large default):  https://developer.apple.com/design/human-interface-guidelines/typography
  - Apple Adopting Liquid Glass:           https://developer.apple.com/documentation/technologyoverviews/adopting-liquid-glass
  - Material motion tokens:                https://github.com/material-components/material-components-android/blob/master/docs/theming/Motion.md
  - Compose Button (M3 Expressive sizes):  https://developer.android.com/develop/ui/compose/components/button
"""
import json
import os
import re
from datetime import date, timedelta
from pathlib import Path


def _load():
    here = Path(__file__).resolve().parent
    places = [os.environ.get('UE_SPEC'), here.parent / 'ue-spec.json'] + [p / 'specs/ue/ue-spec.json' for p in here.parents]
    return json.loads(next(Path(p) for p in places if p and Path(p).exists()).read_text(encoding='utf-8'))


UE = _load()
TODAY = date(2026, 12, 23)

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
IOS_SNAP = {17.5: 17, 10: 11, 11.5: 12, 12.5: 13, 13.5: 13, 14: 15, 14.5: 15, 15.5: 16, 16.5: 17, 18: 17, 19: 20, 21: 20,
            24: 22, 26: 28, 27: 28, 30: 28, 32: 34}
AND_SNAP = {17.5: 16, 10: 11, 11.5: 12, 12.5: 12, 13: 14, 13.5: 14, 14.5: 14, 15: 16, 15.5: 16, 17: 16, 18: 16, 19: 22,
            20: 22, 21: 22, 64: 57}

# ------------------------------------------------------------------ the standard: one value for one use
# Pick by use, not by number. The board v2-ds-standard is drawn from these tables, verify_ui_standard.py checks the code.
SPACE = UE['steps']
_S = UE['size']
DIST = [(k, *v) for k, v in _S['distance'].items()]  # name, use, iPhone, Android
ROW = {
    'ios': {'inset': 16, 'slot': 34, 'gap': 12, 'trail_gap': 12, 'trail_inset': 16, 'text_x': 62, 'h1': _S['row']['one'][1], 'h2': _S['row']['two'][1]},
    'and': {'inset': 16, 'slot': 40, 'gap': 16, 'trail_gap': 16, 'trail_inset': 16, 'text_x': 72, 'h1': _S['row']['one'][2], 'h2': _S['row']['two'][2]},
}
RADIUS = {
    'ios': {'box': _S['corner']['box'][1], 'content': _S['corner']['content'][1], 'code_in_text': _S['corner']['inText'][1], 'sheet': _S['corner']['sheet'][1], 'button': 'capsule'},
    'and': {'box': _S['corner']['box'][2], 'between': _S['corner']['between'][2], 'content': _S['corner']['content'][2], 'chip': 8, 'sheet': _S['corner']['sheet'][2], 'button': 'full'},
}
BUTTON = {
    'ios': {'list': _S['button']['chip'][1], 'row': _S['button']['row'][1], 'bar': _S['button']['bar'][1], 'full': _S['button']['full'][1]},    # next to a title / in a row or card / in a bar, on a page / full width
    'and': {'chip': _S['button']['chip'][2], 'row': _S['button']['row'][2], 'bar': _S['button']['bar'][2], 'full': _S['button']['full'][2]},
}
CAPSULE = {
    'ios': {'badge': (34, 28), 'filter': 32, 'glass_button': 44},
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
        'sheet': (0.35, 0.86), 'popover_menu': (0.30, 0.82), 'press': tuple(UE['motion']['spring']['press'][1:3]), 'expand': tuple(UE['motion']['spring']['open'][1:3]),
        'composer_morph': tuple(UE['motion']['spring']['composer'][1:3]), 'island': (0.45, 0.78), 'max_duration_s': 0.5,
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


def _px(style, prop):
    m = re.search(r'(?:^|[;\s])' + prop + r':\s*([\d.]+)px\s*(?:;|$)', style)
    return float(m.group(1)) if m else None


def _set(style, prop, v):
    return re.sub(r'((?:^|[;\s])' + prop + r':\s*)[\d.]+px(?=\s*(?:;|$))', lambda m: f'{m.group(1)}{v:g}px', style, count=1)


def _snap_layout(html, plat):
    """Bars, dock and pills at 16; the content of a row 16 from both sides; one corner for boxes; four heights for controls."""
    ios = plat == 'ios'
    html = re.sub(r'left: 1[24]px; right: 1[24]px; (top|bottom)', r'left: 16px; right: 16px; \1', html)
    html = re.sub(r'padding: 0 1[01345]px 0 16px', 'padding: 0 16px', html)
    # a section title sits on the edge of its box
    html = re.sub(r'(?<=")padding: 0 4px; (font-size: 1[34]px; font-weight: [56]00; color)', r'\1', html)

    def style(m):
        st = m.group(1)
        h, w, r = _px(st, 'height'), _px(st, 'width'), _px(st, 'border-radius')
        if r is None:
            return m.group(0)
        capsule = h is not None and abs(r - h / 2) <= 1
        if ios and capsule:
            new = {38: 36, 40: 44, 42: 44, 30: 32}.get(h)
            if new:
                st = _set(_set(st, 'height', new), 'border-radius', new / 2)
                if w == h:
                    st = _set(st, 'width', new)
            return f'style="{st}"'
        if capsule or (w is not None and w < 60) or 'position: absolute; inset: 0' in st:
            return m.group(0)
        if ios:
            new = RADIUS['ios']['box'] if r in (18, 20, 21, 23, 24) else RADIUS['ios']['content'] if r in (10, 11, 13, 14, 15) else r
        else:
            new = RADIUS['and']['box'] if r in (18, 22, 24) else RADIUS['and']['content'] if r in (10, 11, 13, 14, 15) else r
        return f'style="{_set(st, "border-radius", new)}"'
    return re.sub(r'style="([^"]*)"', style, html)


# Older boards said the same thing in several words. The words are in ue-spec.json, this puts the old ones right.
SAY = [
    ('Connect to Antigravity on your Mac or PC to continue your sessions.', 'Connect to Antigravity on your computer to go on with your conversations.'),
    ('Allow in this chat', 'Allow in this conversation'), ('for this chat', 'for this conversation'), ('Search chats', 'Search conversations'), ('Add to chat', 'Add to conversation'),
    ('Reference another chat', 'Reference another conversation'), ('>Chat<', '>Conversation<'), ('>Session expired<', '>Sign in again<'),
    ('Switch host', 'Switch computer'), ('All hosts', 'All computers'), ('file paths, host names', 'file paths, computer names'), ('Hosts &amp; Connection', 'Computers'), ('Hosts & Connection', 'Computers'),
    ('>Hosts<', '>Paired<'), ('>Devices<', '>Computers<'), ('aria-label="Devices', 'aria-label="Computers'), ('. Devices"', '. Computers"'), ('Connect to Remote Host', 'Connect to a computer'), ('Syncing latest changes from host…', 'Syncing changes from MacBook Pro'), ('The host rejected access', 'MacBook Pro refused access'),
    ('Sign in again on the host, then retry.', 'Sign in again on the computer, then retry.'), ('set up on desktop', 'set it up on the computer'), ('Paired Mac/PC offline · Connect to sync', 'Last seen 2d ago'),
    ('Pair another Mac or PC', 'Pair another computer'), ('This Mac/PC', 'This computer'), ('your own Mac/PC', 'your own computer'), ('changing your Mac/PC Settings', 'changing the settings on your computer'),
    ('连接与主机', '连接'), ('主机与连接', '电脑'), ('代理与提醒', 'Agent 与提醒'), ('Workspace rule', 'Project rule'), ('workspace files', 'project files'), ('Workspace &amp; tools', 'Project &amp; tools'),
    ('Attach a workspace directory', 'Attach a folder'), ('>Try again<', '>Retry<'), ('Loading more…', ''), ('Loading changed files…', ''), ('Loading earlier…', ''),
]


def say(html, name=''):
    for old, new in SAY:
        html = html.replace(old, new)
    if name.startswith('v2-ds-'):
        html = prose(html)
    html = html.replace('aria-label="Host: ', 'aria-label="Computer: ').replace('aria-label="Host, ', 'aria-label="Computer, ').replace('aria-label="Host"', 'aria-label="Computer"')
    html = re.sub(r'(\d+) min ago', r'\1m ago', html)
    # from the seventh day on it is a date. On the boards today is December 23, 2026
    return re.sub(r'>(\d+)(w|mo|y)<', lambda m: f'>{_date(int(m.group(1)), m.group(2))}<', html)


# The explanations on a board use the words of the standard too. What stands in quotes is what somebody sees, or used to see: left alone.
PROSE = [(r'\bAntigravity [Dd]esktop\b', 'Antigravity'), (r'\b[Tt]he desktop’s\b', 'Antigravity’s'), (r'\bin chat\b', 'in a conversation'), (r'\bIn chat\b', 'In a conversation'), (r'\b[Dd]esktop’s\b', 'Antigravity’s'), (r'\b[Dd]esktop (?=\d)', 'Antigravity '), (r'\b(?:[Tt]he |a )?desktop\b', 'Antigravity'), (r'\bDesktop\b', 'Antigravity'),
         (r'\bPCs\b', 'computers'), (r'^PC\b', 'Computer'), (r'(?<=[.:] )PC\b', 'Computer'), (r'\bPC\b', 'computer'), (r'^Hosts\b', 'Computers'), (r'^Host\b', 'Computer'), (r'\bhosts\b', 'computers'), (r'\bHosts\b', 'Computers'),
         (r'(?<!toast )(?<!network )\bhost\b', 'computer'), (r'\bHost\b', 'Computer'), (r'^Chat\b', 'Conversation'), (r'\bchats\b', 'conversations'), (r'\bchat\b', 'conversation'), (r'\bChat\b', 'Conversation'),
         (r'\bWorkspace\b', 'Project'), (r'\bworkspace\b', 'project')]


def prose(html):
    def node(m):
        parts = re.split(r'(“[^”]*”|v2-[a-z0-9-]+|[\w./-]*(?:-chat|chat-|Chat\.|host\.\w|_host|Host[A-Z]|desktopB|desktopT|DesktopC)[\w.-]*|--network host)', m.group(1))
        for i in range(0, len(parts), 2):
            for a, b in PROSE:
                parts[i] = re.sub(a, b, parts[i])
        return '>' + ''.join(parts) + '<'
    head, sep, body = html.partition('</helmet>')
    return head + sep + re.sub(r'>([^<>]+)<', node, body)


def _date(n, unit):
    day = TODAY - timedelta(days=n * {'w': 7, 'mo': 30, 'y': 365}[unit])
    return f'{day:%b} {day.day}' + (f', {day.year}' if day.year != TODAY.year else '')


# ------------------------------------------------------------------ the composer: + and its button in one place, on every board
_PLUS, _MIC = 'M12 5v14M5 12h14', 'M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5'


def _block(html, start):
    """From the <div at start to the </div> that closes it."""
    depth = 0
    for m in re.finditer(r'<div\b|</div>', html[start:]):
        depth += 1 if m.group(0) != '</div>' else -1
        if depth == 0:
            return start + m.end()
    return len(html)


def _composer(html, plat):
    """Older boards drew the composer in eight ways. Here it is one: what is in it sits where composer in ue-spec.json says."""
    i = 1 if plat == 'ios' else 2
    height, corner, button, inset = (_S['composer'][k][i] for k in ('height', 'corner', 'button', 'inset'))
    glyph = re.compile(r'<svg width="[\d.]+" height="[\d.]+"([^>]*?)stroke-width="[\d.]+"([^>]*>(?:<path d="' + re.escape(_PLUS) + r'"/>|<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="' + re.escape(_MIC) + '"/>))')
    out, at = '', 0
    for m in re.finditer(r'<div [^>]*?style="([^"]*?border-radius: (?:2[4-9]|30)px[^"]*)"[^>]*>', html):
        if m.start() < at:
            continue
        end = _block(html, m.start())
        box = html[m.start():end]
        st = m.group(1)
        h = _px(st, 'height')
        if _PLUS not in box or len(box) > 16000 or not (h == height or (h is None and 'flex-direction: column' in st)) or 'left: 0; right: 0' in st:
            continue
        if not re.search(r'Ask anything|Reply|Message|Tell the agent|tell the agent|Queue|Send|textarea|Model: |Dictate|Voice input|Stop agent|What should|or type|Or type', box):
            continue
        edge = 1 if 'border: 1px' in st else 2 if 'border: 2px' in st else 0
        p = inset - edge if plat == 'ios' else inset - (edge if edge == 2 else 0)
        new = re.sub(r'border-radius: [\d.]+px', f'border-radius: {corner}px', st, count=1)
        if h == height:
            new = re.sub(r'(?<![-\w])padding: [^;"]+', f'padding: 0 {p}px', new, count=1)
            new = re.sub(r'(?<![-\w])gap: [\d.]+px', 'gap: 8px', new, count=1)
        else:
            top = re.search(r'(?<![-\w])padding: ([\d.]+)px', new)
            new = re.sub(r'(?<![-\w])padding: [^;"]+', f'padding: {top.group(1) if top else 12}px {p}px {p}px', new, count=1)
        body = box[m.end() - m.start():]
        if plat == 'ios':
            body = re.sub(r'width: (?:36|38|40|42|44)(?:\.0)?px; height: (?:36|38|40|42|44)(?:\.0)?px', f'width: {button}px; height: {button}px', body)
            body = re.sub(r'(height: 36px; (?:[^"]*?; )?)border-radius: (?:18|19|20|21|22)(?:\.0)?px', rf'\1border-radius: {button // 2}px', body)
            if h != height:
                body = re.sub(r'(?<!margin: 0 -8px; )padding: 0 [68](?:\.0)?px(?=[;"])', f'padding: 0 {16 - inset}px', body)
                body = re.sub(r'(display: flex; align-items: center; )gap: 6px(">\s*<a [^>]*aria-label="Add)', r'\1gap: 8px\2', body)
        elif h != height:
            body = re.sub(r'padding: ([46])px (?:8|12)px( 0)?(?=[;"])', lambda k: f'padding: {k.group(1)}px {16 - inset}px{k.group(2) or ""}', body)
        body = glyph.sub(lambda k: f'<svg width="24" height="24"{k.group(1)}stroke-width="2"{k.group(2)}', body)
        # the microphone is as dark as the +
        body = re.sub(r'(color: )(?:#8B8D93|#5E6066|#55585F)((?:; flex: none)?[;"]*>(?:<svg [^>]*><rect x="9" y="3.5"))', lambda k: k.group(1) + ('#0C0D10' if '#0C0D10' in box or 'rgba(255,255,255,0.92)' in st else '#F4F5F6') + k.group(2), body)
        out += html[at:m.start()] + box[:m.end() - m.start()].replace(st, new, 1) + body
        at = end
    return out + html[at:]


# Names that are gone, and the board that shows it now. Nothing is drawn for them; git has what they looked like.
RETIRED = {
    'v2-ds-tokens': 'v2-ds-standard', 'v2-ds-row-spec': 'v2-ds-standard', 'v2-ds-margins': 'v2-ds-standard', 'v2-ds-components': 'v2-ds-parts',
    'v2-ds-simple': 'v2-ds-interaction', 'v2-ds-turn-states': 'v2-ds-chat-type', 'v2-ds-turn-expanded': 'v2-ds-steps-rail', 'v2-ds-process-weight': 'v2-ds-chat-type',
    'v2-ds-steps-levels': 'v2-ds-steps-rail', 'v2-ds-steps-running': 'v2-ds-steps-rail', 'v2-brand-icon-ion': 'v2-brand-icon',
    'v2-ios-composer-slash': 'v2-ios-slash', 'v2-ios-steps-finished': 'v2-ios-steps-rail-open-light', 'v2-ios-steps-nested': 'v2-ios-steps-rail-open-light',
    'v2-and-live-updates': 'v2-and-live-needs', 'v2-and-steps-finished': 'v2-and-chat-type-open', 'v2-and-steps-nested': 'v2-and-chat-type-open',
    'v2-motion-navigation': 'v2-ds-launch-motion', 'v2-motion-island': 'v2-ds-island-update', 'v2-motion-composer': 'v2-ds-composer-model', 'v2-motion-voice': 'v2-ds-composer-model',
    **{f'v2-motion-{x}': 'v2-ds-standard' for x in ('sheet', 'loading', 'expand', 'model')},
    **{f'v2-{p}-{a}': f'v2-{p}-{b}' for p in ('ios', 'and') for a, b in (
        ('chat-info', 'chat-location'), ('mention', 'composer-mention'), ('menu-chat', 'chat-menu'), ('menu-home', 'context-menu'), ('chat-running', 'chat-type-running'),
        ('home-many', 'home-running'), ('steps-running', 'steps-rail-running'), ('steps-earlier', 'steps-rail-running'), ('steps-tools', 'steps-rail-running'))},
}


def normalize(html, name):
    if name not in ('v2-ds-interaction', 'v2-ds-parts', 'v2-ds-standard'):
        html = say(html, name)
    if name.startswith('v2-ios-'):
        return _composer(_snap_layout(_remap_colors(_snap_fonts(html, IOS_SNAP)), 'ios'), 'ios')
    if name.startswith('v2-and-'):
        html = _snap_fonts(html, AND_SNAP)
        return _composer(_snap_layout(html if name.endswith('-light') else _remap_colors(html), 'and'), 'and')   # the greys above are those of the dark theme
    # boards of the standard hold whole phones, drawn at their own size
    return _composer(_composer(html, 'ios'), 'and') if name.startswith('v2-ds-') and name != 'v2-ds-composer-model' else html
