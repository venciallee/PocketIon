import re
"""PocketIon v2 design-system primitives for canvas artboards (.dc.html)."""
import os

OUT = os.environ.get('OUT', '.')
FONT = '<link rel="stylesheet" href="https://fonts.googleapis.com/css2?family=Inter:wght@400;500;600;700&amp;family=JetBrains+Mono:wght@400;500;600&amp;display=swap">'

# ---------------------------------------------------------------- tokens (v2)
T = {
    'dark': dict(
        canvas='#08090A', drawer='#0E0F11', sheet='#111214', card='#131416', bubble='#18191B', well='#1D1E20',
        well2='#242527', code='#0B0C0E', ink='#F4F5F6', body='#D4D6DA', sec='#8B8D93', muted='#808288',
        hair='rgba(255,255,255,0.09)', hair2='rgba(255,255,255,0.14)', track='#242527',
        cta_bg='#F4F5F6', cta_fg='#08090A', scrim='rgba(0,0,0,0.55)',
    ),
    'light': dict(
        canvas='#F4F5F7', drawer='#F9FAFB', sheet='#F9FAFB', card='#FFFFFF', bubble='#ECEEF1', well='#EEF0F3',
        well2='#E4E6EA', code='#F6F7F9', ink='#0C0D10', body='#2A2C31', sec='#55585F', muted='#686B72',
        hair='rgba(12,13,16,0.10)', hair2='rgba(12,13,16,0.16)', track='#E1E3E8',
        cta_bg='#0C0D10', cta_fg='#FFFFFF', scrim='rgba(12,13,16,0.28)',
    ),
}
# The nine named colours and the four with a meaning come from specs/ue/ue-spec.json, like the apps' code.
from v2spec import UE as _UE
for _k, (_use, _light, _dark) in _UE['color'].items():
    _n = {'secondary': 'sec'}.get(_k, _k)
    T['light'][_n], T['dark'][_n] = _light, _dark
# 7 closed accent slots: fill colour (dots, badges, bars) and text-safe colour (>=4.5:1)
TONE = {
    'dark': dict(emerald=('#6FD8A6', '#6FD8A6'), blue=('#8EB4FF', '#8EB4FF'), violet=('#B794F6', '#C4A9F8'),
                 cyan=('#5FD4E8', '#5FD4E8'), amber=('#F2B866', '#F2B866'), coral=('#F07167', '#F48A81'),
                 neutral=('#E8EAEE', '#E8EAEE')),
    'light': dict(emerald=('#198754', '#157347'), blue=('#255CE6', '#255CE6'), violet=('#7C3AED', '#7C3AED'),
                  cyan=('#0E7490', '#0E7490'), amber=('#C27A0E', '#8F5600'), coral=('#CF372E', '#C2352C'),
                  neutral=('#161B26', '#161B26')),
}
AMBER_CTA = {'dark': ('#F2B866', '#1F1400'), 'light': ('#E9A23B', '#1F1400')}
MONO = "font-family: 'JetBrains Mono', ui-monospace, monospace"


def rgba(hexc, a):
    h = hexc.lstrip('#')
    return f'rgba({int(h[0:2],16)},{int(h[2:4],16)},{int(h[4:6],16)},{a})'


for _k, (_use, _light, _dark) in _UE['accent'].items():
    TONE['light'][_k], TONE['dark'][_k] = tuple(_light), tuple(_dark)


def tone(theme, name, text=False):
    return TONE[theme][name][1 if text else 0]


# ---------------------------------------------------------------- page

CSS = '''body{margin:0}
button{font:inherit;color:inherit;background:none;border:0;padding:0;margin:0;cursor:pointer;text-align:inherit}
input,textarea{font:inherit;color:inherit}
a{color:inherit}a:hover{opacity:.85}
@keyframes ion-spin{to{transform:rotate(360deg)}}
@keyframes ion-breathe{0%{stroke-dasharray:5 60}50%{stroke-dasharray:24 60}100%{stroke-dasharray:5 60}}
.ion-arc{animation:ion-spin 1.1s linear infinite;transform-origin:50% 50%}
.ion-arc circle.arc{animation:ion-breathe 1.4s cubic-bezier(.45,0,.25,1) infinite}'''


# Camera, pictures and the share sheet have their own edges; every other iOS bar starts 16 from the screen (v2-ds-margins).
KEEP_BARS = ('v2-ios-qr-scan', 'v2-ios-share', 'v2-ios-image-preview', 'v2-ios-longtext-motion')


def page(name, title, body, w, h, theme='dark', bg=None, font_size=15, family="Inter, system-ui, -apple-system, sans-serif"):
    from v2spec import RETIRED
    if name in RETIRED:
        return
    if name.startswith('v2-ios-') and name not in KEEP_BARS:
        import re
        body = re.sub(r'left: 12px; right: 12px; (top: (?:56|108)px|bottom: (?:28|90|126|130|325|425)px)', r'left: 16px; right: 16px; \1', body)
        body = body.replace('position: absolute; right: 12px; top: 56px', 'position: absolute; right: 16px; top: 56px')
        body = body.replace('position: absolute; left: 12px; bottom: 425px', 'position: absolute; left: 16px; bottom: 425px')
    t = T[theme]
    bg = bg or t['canvas']
    html = f'''<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<title>{title}</title>
<script src="./support.js"></script>
</head>
<body>
<x-dc>
<helmet>
{FONT}
<style>
{CSS}
</style>
</helmet>
<div style="width: {w}px; height: {h}px; position: relative; overflow: hidden; background: {bg}; color: {t['ink']}; font-family: {family}; font-size: {font_size}px; line-height: 1.38; -webkit-font-smoothing: antialiased">
{body}
</div>
</x-dc>
<script type="text/x-dc" data-dc-script data-props='{{"$preview":{{"width":{w},"height":{h}}}}}'>
class Component extends DCLogic {{
  renderVals() {{
    return {{}};
  }}
}}
</script>
</body>
</html>
'''
    from v2spec import normalize
    html = normalize(html, name)
    if 'Roboto' in html:   # Android's own type; only its boards load it
        html = html.replace('&amp;family=JetBrains', '&amp;family=Roboto:wght@400;500;600;700&amp;family=JetBrains', 1)
    with open(os.path.join(OUT, name + '.dc.html'), 'w') as f:
        f.write(html)


# ---------------------------------------------------------------- icons
S = {
    'diff': '<path d="M12 4v8M8 8h8M8 18.5h8"/>',
    'undo': '<path d="M9 6 4.5 10.5 9 15"/><path d="M4.5 10.5H15a4.5 4.5 0 0 1 0 9h-3"/>',  # stroke icons (24 grid)
    'back': '<path d="m15 6-6 6 6 6"/>', 'arrow_back': '<path d="M19 12H5M11 6l-6 6 6 6"/>',
    'close': '<path d="M6 6l12 12M18 6 6 18"/>', 'chev_r': '<path d="m9 6 6 6-6 6"/>', 'chev_d': '<path d="m6 9 6 6 6-6"/>',
    'chev_u': '<path d="m6 15 6-6 6 6"/>', 'check': '<path d="m5 12.5 4.5 4.5L19 7.5"/>', 'checks': '<path d="m2 12.5 4.5 4.5L15.5 7.5M12.2 16.4l.6.6L22 7.5"/>',
    'sidebar': '<rect x="3.5" y="4.5" width="17" height="15" rx="3"/><path d="M9.5 4.5v15"/>',
    'search': '<circle cx="11" cy="11" r="6.5"/><path d="m20 20-4-4"/>', 'plus': '<path d="M12 5v14M5 12h14"/>',
    'mic': '<rect x="9" y="3.5" width="6" height="11" rx="3"/><path d="M5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v2.5"/>',
    'up': '<path d="M12 19V5M6 11l6-6 6 6"/>', 'branch': '<circle cx="7" cy="6" r="2"/><circle cx="7" cy="18" r="2"/><circle cx="17" cy="8" r="2"/><path d="M7 8v8M17 10c0 4-10 2-10 6"/>',
    'folder': '<path d="M3 7.5A1.5 1.5 0 0 1 4.5 6H9l2 2h8.5A1.5 1.5 0 0 1 21 9.5v8a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 17.5z"/>',
    'shield': '<path d="M12 3 19 6v5.5c0 4.5-3 8-7 9.5-4-1.5-7-5-7-9.5V6z"/>', 'more': '',
    'faceid': '<path d="M4 8V5.5A1.5 1.5 0 0 1 5.5 4H8M16 4h2.5A1.5 1.5 0 0 1 20 5.5V8M20 16v2.5a1.5 1.5 0 0 1-1.5 1.5H16M8 20H5.5A1.5 1.5 0 0 1 4 18.5V16"/><path d="M9 9.5v1.5M15 9.5v1.5M12 9.5v3.5h-1M9.5 15.5c1.5 1.2 3.5 1.2 5 0"/>',
    'fingerprint': '<path d="M7.5 18.5c1-2 1.5-4 1.5-6.5a3 3 0 0 1 6 0c0 1.5-.2 3-.6 4.3M12 12c0 3-.8 5.6-2.4 7.8M18 15.5c.3-1.1.5-2.3.5-3.5a6.5 6.5 0 0 0-11.8-3.8M5.6 15.5c-.1-1.1-.1-2.3-.1-3.5"/>',
    'pause': '<path d="M9 5v14M15 5v14"/>', 'clock': '<circle cx="12" cy="12" r="8.5"/><path d="M12 7.5V12l3 2"/>',
    'link': '<path d="M10 14a4 4 0 0 0 5.7 0l3-3a4 4 0 0 0-5.7-5.7l-1 1"/><path d="M14 10a4 4 0 0 0-5.7 0l-3 3a4 4 0 0 0 5.7 5.7l1-1"/>',
    'iphone': '<rect x="7" y="2.5" width="10" height="19" rx="2.5"/><path d="M11 18.5h2"/>',
    'menu': '<path d="M4 7h16M4 12h16M4 17h16"/>', 'edit': '<path d="M4 20h4L19 9l-4-4L4 16z"/><path d="m13.5 6.5 4 4"/>',
    'refresh': '<path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3M4.5 4.5v3.7h3.7"/>', 'expand': '<path d="M8 4H4v4M16 4h4v4M8 20H4v-4M16 20h4v-4"/>', 'grow': '<path d="M14 4h6v6M20 4l-7 7M10 20H4v-6M4 20l7-7"/>',
    'doc': '<path d="M7 3.5h7l4.5 4.5v12.5H7z"/><path d="M14 3.5V8h4.5"/>', 'list': '<path d="M9 6h11M9 12h11M9 18h11M4.5 6h.01M4.5 12h.01M4.5 18h.01"/>',
    'queue': '<path d="M4 7h11M4 12h11M4 17h7M17 14v6M14 17h6"/>', 'steer': '<path d="M5 12h10M11 6l6 6-6 6"/><path d="M19 5v14"/>',
    'stop_send': '<rect x="4" y="4" width="7" height="7" rx="1.5"/><path d="M14 18h6M17 15v6"/>',
}
F = {  # filled glyphs for icon badges (24 grid)
    'clock': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm-.9 4.6h1.8v4.6l3.4 2-.9 1.5-4.3-2.6z"/>',
    'puzzle': '<path d="M9 3h4v2a1.6 1.6 0 0 0 3.2 0V3H20v4.4h-2a1.6 1.6 0 0 0 0 3.2h2V21h-4.4v-2a1.6 1.6 0 0 0-3.2 0v2H4v-8.4h2a1.6 1.6 0 0 0 0-3.2H4V3z"/>',
    'gear': '<path fill-rule="evenodd" d="M10.3 2h3.4l.5 2.6 1.9.8 2.2-1.5 2.4 2.4-1.5 2.2.8 1.9 2.6.5v3.4l-2.6.5-.8 1.9 1.5 2.2-2.4 2.4-2.2-1.5-1.9.8-.5 2.6h-3.4l-.5-2.6-1.9-.8-2.2 1.5-2.4-2.4 1.5-2.2-.8-1.9L2 13.7v-3.4l2.6-.5.8-1.9-1.5-2.2 2.4-2.4 2.2 1.5 1.9-.8zM12 8.6a3.4 3.4 0 1 0 0 6.8 3.4 3.4 0 0 0 0-6.8z"/>',
    'shield': '<path d="M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2z"/>',
    'eye': '<path fill-rule="evenodd" d="M12 5C6.5 5 2.7 9.4 1.5 12c1.2 2.6 5 7 10.5 7s9.3-4.4 10.5-7C21.3 9.4 17.5 5 12 5zm0 3.5a3.5 3.5 0 1 1 0 7 3.5 3.5 0 0 1 0-7z"/>',
    'sparkle': '<path d="M11 2.5c.7 4.6 2.6 6.6 7.2 7.3-4.6.7-6.5 2.6-7.2 7.2-.7-4.6-2.6-6.5-7.2-7.2 4.6-.7 6.5-2.7 7.2-7.3z"/><path d="M18.5 14.5c.3 1.8 1 2.6 2.8 2.9-1.8.3-2.5 1.1-2.8 2.9-.3-1.8-1.1-2.6-2.9-2.9 1.8-.3 2.6-1.1 2.9-2.9z"/>',
    'bolt': '<path d="M13.5 2 4.5 13.5h6.5l-1 8.5 9-11.5h-6.5z"/>',
    'doc': '<path fill-rule="evenodd" d="M6.5 2.5h7.8l5.2 5.2v13.8h-13zM13.5 3.6v4.9h4.9zM9 12.5v1.6h6v-1.6zm0 3.3v1.6h4.5v-1.6z"/>',
    'terminal': '<path fill-rule="evenodd" d="M3.5 4.5h17A1.5 1.5 0 0 1 22 6v12a1.5 1.5 0 0 1-1.5 1.5h-17A1.5 1.5 0 0 1 2 18V6a1.5 1.5 0 0 1 1.5-1.5zm3.3 4.2-1.1 1.1 2.4 2.2-2.4 2.2 1.1 1.1 3.6-3.3zm5.2 5.4v1.5h5.5v-1.5z"/>',
    'laptop': '<path d="M4 5.5A1.5 1.5 0 0 1 5.5 4h13A1.5 1.5 0 0 1 20 5.5V15H4z"/><path d="M1.5 16.5h21l-1.2 3h-18.6z"/>',
    'cloud': '<path d="M7 19.5h10.5a4.5 4.5 0 0 0 .7-8.9 6 6 0 0 0-11.6-1.5A5.3 5.3 0 0 0 7 19.5z"/>',
    'folder': '<path d="M2.5 6A1.5 1.5 0 0 1 4 4.5h5.2l2 2.2H20A1.5 1.5 0 0 1 21.5 8.2v10.3A1.5 1.5 0 0 1 20 20H4a1.5 1.5 0 0 1-1.5-1.5z"/>',
    'chat': '<path d="M4 4h16a1.5 1.5 0 0 1 1.5 1.5v10A1.5 1.5 0 0 1 20 17h-9.5L5 21v-4H4a1.5 1.5 0 0 1-1.5-1.5v-10A1.5 1.5 0 0 1 4 4z"/>',
    'people': '<circle cx="9" cy="8" r="3.6"/><path d="M2.5 20.5a6.5 6.5 0 0 1 13 0z"/><circle cx="17.2" cy="9" r="2.8"/><path d="M15.6 13.4a5.6 5.6 0 0 1 6.4 5.6v1.5h-5c0-2.8-.5-5-1.4-7.1z"/>',
    'pr': '<path fill-rule="evenodd" d="M6.5 3a3 3 0 0 1 1 5.8v6.4a3 3 0 1 1-2 0V8.8a3 3 0 0 1 1-5.8zm11 9.2V9a2 2 0 0 0-2-2H13v2.2L9.5 6 13 2.8V5h2.5a4 4 0 0 1 4 4v3.2a3 3 0 1 1-2 0z"/>',
    'target': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 3.5a6 6 0 1 1 0 12 6 6 0 0 1 0-12zm0 3a3 3 0 1 0 0 6 3 3 0 0 0 0-6z"/>',
    'bell': '<path d="M12 2.5a6.5 6.5 0 0 1 6.5 6.5v4.7l1.8 3.3H3.7l1.8-3.3V9A6.5 6.5 0 0 1 12 2.5z"/><path d="M9.5 18.5h5a2.5 2.5 0 0 1-5 0z"/>',
    'brand': '<circle cx="12" cy="12" r="4.2"/><path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 1.8a7.7 7.7 0 1 1 0 15.4 7.7 7.7 0 0 1 0-15.4z" opacity=".55"/>',
    'mic': '<path d="M12 2.5a3.5 3.5 0 0 1 3.5 3.5v5.5a3.5 3.5 0 0 1-7 0V6A3.5 3.5 0 0 1 12 2.5z"/><path d="M5 11h1.8a5.2 5.2 0 0 0 10.4 0H19a7 7 0 0 1-6.1 6.9v3.6h-1.8v-3.6A7 7 0 0 1 5 11z"/>',
    'check': '<path d="M9.6 16.6 4.9 12l-1.4 1.4 6.1 6.1L20.6 8.5l-1.4-1.4z"/>',
    'xmark': '<path d="m6.3 4.9 5.7 5.7 5.7-5.7 1.4 1.4-5.7 5.7 5.7 5.7-1.4 1.4-5.7-5.7-5.7 5.7-1.4-1.4 5.7-5.7-5.7-5.7z"/>',
}


def ic(name, size=20, color='currentColor', sw=1.9):
    if name == 'more':
        return f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="{color}" aria-hidden="true"><circle cx="5.5" cy="12" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="18.5" cy="12" r="1.8"/></svg>'
    if name == 'more_v':
        return f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="{color}" aria-hidden="true"><circle cx="12" cy="5.5" r="1.8"/><circle cx="12" cy="12" r="1.8"/><circle cx="12" cy="18.5" r="1.8"/></svg>'
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{sw}" '
            f'stroke-linecap="round" stroke-linejoin="round" aria-hidden="true">{S[name] if name in S else F[name]}</svg>')


def fi(name, size=16, color='currentColor'):
    if name not in F and name in S:
        return ic(name, size, color, 2.2)
    return f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="{color}" aria-hidden="true">{F[name]}</svg>'


# ---------------------------------------------------------------- primitives

def glass(theme, strong=False):
    if strong:
        # menus, popovers, docks, alerts: real Liquid Glass (translucent, saturated, specular rim)
        if theme == 'dark':
            return ('background: linear-gradient(180deg, rgba(72,74,80,0.50), rgba(40,41,45,0.66)); '
                    'backdrop-filter: blur(24px) saturate(200%) brightness(1.06); -webkit-backdrop-filter: blur(24px) saturate(200%) brightness(1.06); '
                    'border: 1px solid rgba(255,255,255,0.17); box-shadow: inset 0 1px 0 rgba(255,255,255,0.30), inset 0 0 0 0.5px rgba(255,255,255,0.06), 0 10px 30px rgba(0,0,0,0.30)')
        return ('background: linear-gradient(180deg, rgba(255,255,255,0.70), rgba(250,251,252,0.82)); '
                'backdrop-filter: blur(24px) saturate(200%); -webkit-backdrop-filter: blur(24px) saturate(200%); '
                'border: 1px solid rgba(255,255,255,0.95); box-shadow: inset 0 1px 0 #FFFFFF, inset 0 0 0 0.5px rgba(12,13,16,0.07), 0 8px 26px rgba(12,13,16,0.10)')
    if theme == 'dark':
        top, bot = (0.13, 0.05) if strong else (0.10, 0.04)
        return (f'background: linear-gradient(180deg, rgba(255,255,255,{top}), rgba(255,255,255,{bot})); '
                'backdrop-filter: blur(22px) saturate(185%); -webkit-backdrop-filter: blur(22px) saturate(185%); '
                'border: 1px solid rgba(255,255,255,0.13); box-shadow: inset 0 1px 0 rgba(255,255,255,0.20), 0 4px 14px rgba(0,0,0,0.22)')
    return ('background: linear-gradient(180deg, rgba(255,255,255,0.92), rgba(255,255,255,0.72)); '
            'backdrop-filter: blur(22px) saturate(185%); -webkit-backdrop-filter: blur(22px) saturate(185%); '
            'border: 1px solid rgba(12,13,16,0.11); box-shadow: inset 0 1px 0 rgba(255,255,255,0.95), 0 3px 12px rgba(12,13,16,0.07)')


def glass_in(theme):
    """Glass-on-glass (a control inside a sheet or popover): tint + hairline only, no blur, no drop shadow."""
    if theme == 'dark':
        return 'background: rgba(255,255,255,0.08); border: 1px solid rgba(255,255,255,0.10); box-shadow: inset 0 1px 0 rgba(255,255,255,0.06)'
    return 'background: rgba(12,13,16,0.05); border: 1px solid rgba(12,13,16,0.08)'


def glass_btn(theme='dark'):
    """iOS 26 `.glass` button: frosted capsule with a specular top edge; no drop shadow."""
    if theme == 'dark':
        return ('background: rgba(255,255,255,0.12); border: 1px solid rgba(255,255,255,0.16); '
                'box-shadow: inset 0 1px 0 rgba(255,255,255,0.22); backdrop-filter: blur(12px) saturate(180%); -webkit-backdrop-filter: blur(12px) saturate(180%)')
    return ('background: rgba(255,255,255,0.62); border: 1px solid rgba(12,13,16,0.08); '
            'box-shadow: inset 0 1px 0 rgba(255,255,255,0.95); backdrop-filter: blur(12px) saturate(180%); -webkit-backdrop-filter: blur(12px) saturate(180%)')


def glass_prominent(theme='dark'):
    """iOS 26 `.glassProminent` in PocketIon's monochrome: ink fill + specular edge."""
    if theme == 'dark':
        return ('background: linear-gradient(180deg, #FFFFFF 0%, #ECEDF0 100%); color: #08090A; border: 1px solid rgba(255,255,255,0.6); '
                'box-shadow: inset 0 1px 0 rgba(255,255,255,1), inset 0 -1px 0 rgba(0,0,0,0.10)')
    return ('background: linear-gradient(180deg, #2A2C31 0%, #0C0D10 100%); color: #F4F5F6; border: 1px solid rgba(0,0,0,0.6); '
            'box-shadow: inset 0 1px 0 rgba(255,255,255,0.22)')


def gbtn(theme, inner, label, href=None, size=44, extra='', nested=False):
    st = f'width: {size}px; height: {size}px; border-radius: {size//2}px; display: flex; align-items: center; justify-content: center; color: {T[theme]["ink"]}; text-decoration: none; flex: none; box-sizing: border-box; {glass_in(theme) if nested else glass(theme)}; {extra}'
    return f'<a href="{href}" aria-label="{label}" style="{st}">{inner}</a>' if href else f'<button aria-label="{label}" style="{st}">{inner}</button>'


def gpill(theme, inner, label=None, href=None, h=36, pad='0 14px', extra='', fs=14, nested=False):
    al = f' aria-label="{label}"' if label else ''
    st = f'height: {h}px; padding: {pad}; border-radius: {h//2}px; display: flex; align-items: center; gap: 7px; font-size: {fs}px; font-weight: 600; color: {T[theme]["ink"]}; text-decoration: none; flex: none; box-sizing: border-box; {glass_in(theme) if nested else glass(theme)}; {extra}'
    return f'<a href="{href}"{al} style="{st}">{inner}</a>' if href else f'<button{al} style="{st}">{inner}</button>'


def badge(theme, tname, glyph, w=34, h=28, gsize=15):
    c = tone(theme, tname)
    if theme == 'dark':
        top, bot, rim, spec = 0.24, 0.12, 0.30, 'rgba(255,255,255,0.20)'
    else:
        top, bot, rim, spec = 0.16, 0.08, 0.26, 'rgba(255,255,255,0.85)'
    gc = tone(theme, tname, text=True)
    return (f'<span aria-hidden="true" style="width: {w}px; height: {h}px; border-radius: {h//2}px; flex: none; display: flex; align-items: center; justify-content: center; '
            f'background: linear-gradient(180deg, {rgba(c, top)}, {rgba(c, bot)}); border: 1px solid {rgba(c, rim)}; box-shadow: inset 0 1px 0 {spec}; box-sizing: border-box; color: {gc}">{fi(glyph, gsize)}</span>')


def cta(theme, label, kind='mono', href=None, icon=None, h=48, full=False, extra='', fs=16, aria=None):
    t = T[theme]
    if kind == 'mono':
        col = glass_prominent(theme) + ';'
    elif kind == 'amber':
        bg, fg = AMBER_CTA[theme]
        col = f'background: {bg}; color: {fg};'
    elif kind == 'tonal':
        col = glass_btn(theme) + f'; color: {t["ink"]};'
    elif kind == 'danger':
        col = glass_btn(theme) + f'; color: {tone(theme, "coral", True)};'
    else:
        col = f'color: {t["ink"]};'
    icn = ic(icon, 18, sw=2.2) if icon else ''
    wd = 'width: 100%;' if full else ''
    al = f' aria-label="{aria}"' if aria else ''
    st = f'{wd} height: {h}px; padding: 0 20px; border-radius: {h//2}px; display: flex; align-items: center; justify-content: center; gap: 8px; font-size: {fs}px; font-weight: 600; text-decoration: none; box-sizing: border-box; {col} {extra}'
    return f'<a href="{href}"{al} style="{st}">{icn}{label}</a>' if href else f'<button{al} style="{st}">{icn}{label}</button>'


def arc(theme, size=15, stroke=1.8, color=None):
    c = color or ('#F0F1F4' if theme == 'dark' else '#0B0E17')
    trk = rgba(c, 0.16)
    return (f'<svg class="ion-arc" width="{size}" height="{size}" viewBox="0 0 16 16" role="img" aria-label="Running" style="flex: none">'
            f'<circle cx="8" cy="8" r="6.2" fill="none" stroke="{trk}" stroke-width="{stroke}"/>'
            f'<circle class="arc" cx="8" cy="8" r="6.2" fill="none" stroke="{c}" stroke-width="{stroke}" stroke-linecap="round" stroke-dasharray="14 60"/></svg>')


def dot(color, size=8, label=None):
    al = f' role="img" aria-label="{label}"' if label else ' aria-hidden="true"'
    return f'<span{al} style="width: {size}px; height: {size}px; border-radius: 50%; background: {color}; flex: none; display: inline-block"></span>'


def seg(theme, done, total, current_tone='amber', h=4, gap=3):
    t = T[theme]
    out = []
    for i in range(total):
        if i < done:
            c = tone(theme, 'blue')
        elif i == done:
            c = tone(theme, current_tone)
        else:
            c = t['track']
        out.append(f'<span style="height: {h}px; border-radius: {h}px; background: {c}"></span>')
    return f'<div role="progressbar" aria-valuenow="{done}" aria-valuemin="0" aria-valuemax="{total}" aria-label="Step {done+1} of {total}" style="display: grid; grid-template-columns: repeat({total}, minmax(0, 1fr)); gap: {gap}px">' + ''.join(out) + '</div>'


def ios_switch(on, lab):
    if on:
        return f'<button role="switch" aria-checked="true" aria-labelledby="{lab}" style="width: 51px; height: 31px; border-radius: 16px; background: #34C77B; position: relative; flex: none"><span style="position: absolute; top: 2px; right: 2px; width: 27px; height: 27px; border-radius: 14px; background: #FFFFFF; box-shadow: 0 2px 4px rgba(0,0,0,0.25)"></span></button>'
    return f'<button role="switch" aria-checked="false" aria-labelledby="{lab}" style="width: 51px; height: 31px; border-radius: 16px; background: rgba(120,120,128,0.32); position: relative; flex: none"><span style="position: absolute; top: 2px; left: 2px; width: 27px; height: 27px; border-radius: 14px; background: #FFFFFF; box-shadow: 0 2px 4px rgba(0,0,0,0.25)"></span></button>'


def m3_switch(theme, on, lab):
    if on:
        g = tone(theme, 'emerald')
        return f'<button role="switch" aria-checked="true" aria-labelledby="{lab}" style="width: 52px; height: 32px; border-radius: 16px; background: {g}; position: relative; flex: none"><span style="position: absolute; top: 4px; right: 4px; width: 24px; height: 24px; border-radius: 12px; background: {"#08290F" if theme=="dark" else "#FFFFFF"}; display: flex; align-items: center; justify-content: center; color: {g}">{ic("check", 14, sw=3)}</span></button>'
    t = T[theme]
    return f'<button role="switch" aria-checked="false" aria-labelledby="{lab}" style="width: 52px; height: 32px; border-radius: 16px; background: {t["well"]}; border: 2px solid {t["muted"]}; position: relative; flex: none; box-sizing: border-box"><span style="position: absolute; top: 6px; left: 6px; width: 16px; height: 16px; border-radius: 8px; background: {t["muted"]}"></span></button>'


def mist(theme, h=128):
    c = T[theme]['canvas']
    return f'<div aria-hidden="true" style="position: absolute; left: 0; right: 0; top: 0; height: {h}px; background: linear-gradient(180deg, {c} 30%, {rgba(c, 0)}); pointer-events: none; z-index: 1"></div>'


def eyebrow(theme, text, right=''):
    t = T[theme]
    r = f'<span style="font-size: 13px; color: {t["sec"]}">{right}</span>' if right else ''
    return f'<div style="display: flex; justify-content: space-between; align-items: baseline; padding: 0 4px"><span style="font-size: 13px; font-weight: 600; color: {t["sec"]}">{text}</span>{r}</div>'


# What stands for PocketIon has its colours. One colour only where the system gives it (tinted, clear, themed, status bar,
# Lock Screen widgets, some watch faces) and for "not connected". A ring without the prompt is progress, not the mark.
BRAND_INK = {'#F0F1F4': 'dark', '#F4F5F6': 'dark', '#0C0D10': 'light'}


def mark(size=20, color='currentColor', sw=2.1, ring=True):
    """PocketIon brand mark: open ring (gap at ~1-2 o'clock) + terminal prompt. In ink it is the mark in its colours; any
    other colour is one the system gives."""
    if ring and color in BRAND_INK: return brand(size, BRAND_INK[color], sw)
    r = '<path d="M19.43 8.53A8.2 8.2 0 1 1 13.42 3.92"/>' if ring else '<path d="M19.4 8.5a8.2 8.2 0 0 0-5.9-4.6" opacity=".9"/>'
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{color}" stroke-width="{sw}" '
            f'stroke-linecap="round" stroke-linejoin="round" role="img" aria-label="PocketIon">{r}'
            f'<path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/></svg>')


# The ring of the brand: blue, and gold at the gap where the ion leaves. Along the diagonal, from bottom left to top right.
# The gold is yellower than amber, which means "needs you".
RING_AT = (0, .35, .66, .76, 1)
RING = {'light': ('#1746C4', '#255CE6', '#6A9DFF', '#F6CF73', '#E8A81E'), 'dark': ('#3F6FF5', '#6F9DFF', '#C3D6FF', '#FBE7B4', '#F7C750')}


def ring_paint(theme, r=8.2, c=12, tag=''):
    """(defs, paint) for a ring of radius r round c. The paint turns with what it is on."""
    k, i = r / 2 ** .5, f'pi-ring-{theme}{tag}'
    f = lambda v: f'{v:.2f}'.rstrip('0').rstrip('.')
    stops = ''.join(f'<stop offset="{o}" stop-color="{x}"/>' for o, x in zip(RING_AT, RING[theme]))
    return (f'<defs><linearGradient id="{i}" gradientUnits="userSpaceOnUse" x1="{f(c - k)}" y1="{f(c + k)}" x2="{f(c + k)}" y2="{f(c - k)}">{stops}</linearGradient></defs>', f'url(#{i})')


GAP, DOT_R = (-25, 305), 1.9        # the ring's start and sweep, and the dot in its gap


def ring_arc(start, sweep, r=8.2, c=12):
    import math
    p = lambda a: (c + r * math.cos(math.radians(a)), c + r * math.sin(math.radians(a)))
    (x0, y0), (x1, y1) = p(start), p(start + sweep)
    return f'M{x0:.2f} {y0:.2f}A{r} {r} 0 {1 if sweep > 180 else 0} 1 {x1:.2f} {y1:.2f}'


def brand(size=20, theme='dark', sw=2.2, ink=None, dot_c=None, label='PocketIon'):
    """The mark in its colours: the ring blue and gold, the prompt in ink. dot_c: what is going on, said by a dot in the gap."""
    d, paint = ring_paint(theme)
    dt = f'<circle cx="17.05" cy="5.54" r="{DOT_R}" fill="{dot_c}" stroke="none"/>' if dot_c else ''
    return (f'<svg width="{size}" height="{size}" viewBox="0 0 24 24" fill="none" stroke="{ink or ("#F4F5F6" if theme == "dark" else "#0C0D10")}" stroke-width="{sw}" stroke-linecap="round" stroke-linejoin="round" role="img" aria-label="{label}" style="flex: none">'
            f'{d}<path d="M19.43 8.53A8.2 8.2 0 1 1 13.42 3.92" stroke="{paint}"/><path d="M8.7 9.5 11.2 12l-2.5 2.5"/><path d="M12.6 14.7h3"/>{dt}</svg>')


def wordmark(size, color, weight=600):
    """PocketIon with bars on its capital I, so that nobody reads Pocketlon. The shape of apps/web BrandMark.tsx."""
    return (f'<span aria-label="PocketIon" style="display: inline-flex; align-items: baseline; font-size: {size}px; font-weight: {weight}; letter-spacing: -0.01em; color: {color}"><span>Pocket</span>'
            f'<svg aria-hidden="true" viewBox="0 0 11 16" width="{size * .505:.2f}" height="{size * .735:.2f}" fill="{color}" style="margin: 0 {size * .04:.2f}px"><rect x=".8" width="9.4" height="2.25" rx=".65"/><rect x="4.15" width="2.7" height="16"/><rect x=".8" y="13.75" width="9.4" height="2.25" rx=".65"/></svg><span>on</span></span>')


# Where a pull request is. The shapes everyone knows from git, in our line: two points and the way between them. Each state has
# its own shape, the colour comes on top of it.
_PR = '<circle cx="6.500" cy="5.700" r="2.300"/><circle cx="6.500" cy="18.300" r="2.300"/><path d="M6.500 8v8"/>'
S.update({'pr_open': _PR + '<circle cx="17.500" cy="18.300" r="2.300"/><path d="M17.500 16V9.200a3 3 0 0 0-3-3H12"/><path d="M14.300 3.500 11.600 6.200l2.700 2.700"/>',
          'pr_draft': _PR + '<circle cx="17.500" cy="18.300" r="2.300"/><path d="M17.500 5.600v.400M17.500 11v.400" stroke-width="2.600"/>',
          'pr_merged': _PR + '<circle cx="17.500" cy="13.600" r="2.300"/><path d="M6.500 8c.5 3.400 3.300 5.600 8.700 5.600"/>',
          'pr_closed': _PR + '<circle cx="17.500" cy="18.300" r="2.300"/><path d="M17.500 16v-3.600M15 3.700l5 5M20 3.700l-5 5"/>'})
PR_TONE = {'open': ('emerald', 'prOpen'), 'merged': ('violet', 'prMerged'), 'closed': ('coral', 'prClosed'), 'draft': ('neutral', 'draft')}


def hello(theme, plat='ios', top=None):
    """Home's small greeting: one line. How many wait, are unread or run is said by each list, beside its name."""
    return (f'<div style="position: absolute; left: 16px; top: {top or (116 if plat == "ios" else 112)}px; font-size: {15 if plat == "ios" else 16}px; line-height: {20 if plat == "ios" else 24}px; white-space: nowrap; color: {T[theme]["sec"]}">Welcome back, Alex</div>')


def home_btn(theme, href=None):
    """Home's first button opens the sidebar and always shows its icon."""
    return gbtn(theme, ic('sidebar', 21), 'Open sidebar', href)


def app_icon(theme, size=56, radius=None):
    radius = radius or round(size * 0.225)
    if theme == 'dark':
        st = f'background: linear-gradient(180deg, #1A1B1D, #0E0F11); border: 1px solid rgba(255,255,255,0.12); box-shadow: inset 0 1px 0 rgba(255,255,255,0.14)'
    else:
        st = 'background: #FFFFFF; border: 1px solid rgba(12,13,16,0.06); box-shadow: 0 4px 14px rgba(12,13,16,0.10)'
    return f'<span style="width: {size}px; height: {size}px; border-radius: {radius}px; display: flex; align-items: center; justify-content: center; flex: none; box-sizing: border-box; {st}">{brand(round(size*0.75), theme)}</span>'


# ---------------------------------------------------------------- open-source file-type icons
# Catppuccin Icons for VS Code — MIT License (c) Catppuccin. Bodies copied from @iconify-json/catppuccin.
import json as _json
_CAT = None
_LATTE = {'#7dc4e4': '#209fb5', '#ed8796': '#d20f39', '#f5a97f': '#fe640b', '#a6da95': '#40a02b', '#8aadf4': '#1e66f5',
          '#eed49f': '#df8e1d', '#c6a0f6': '#8839ef', '#8bd5ca': '#179299', '#91d7e3': '#04a5e5', '#cad3f5': '#4c4f69'}


_ICONSETS = {}
_ICON_ROOT = os.environ.get('V2_ICON_ROOT', os.path.join(os.path.dirname(os.path.abspath(__file__)), 'icons'))
_SETPATH = {'cat': 'iconify-json-catppuccin-1.2.17', 'mit': 'iconify-json-material-icon-theme-1.2.78',
            'vsc': 'iconify-json-vscode-icons-1.2.106', 'dev': 'iconify-json-devicon'}
# PocketIon file-type key -> icon name per set
_FILEKEYS = {
    'go': {'cat': 'go', 'mit': 'go', 'vsc': 'file-type-go', 'dev': 'go'},
    'gomod': {'cat': 'go-mod', 'mit': 'go-mod', 'vsc': 'file-type-go-package', 'dev': 'go'},
    'ts': {'cat': 'typescript', 'mit': 'typescript', 'vsc': 'file-type-typescript-official', 'dev': 'typescript'},
    'tsx': {'cat': 'typescript-react', 'mit': 'react-ts', 'vsc': 'file-type-reactts', 'dev': 'react'},
    'swift': {'cat': 'swift', 'mit': 'swift', 'vsc': 'file-type-swift', 'dev': 'swift'},
    'kotlin': {'cat': 'kotlin', 'mit': 'kotlin', 'vsc': 'file-type-kotlin', 'dev': 'kotlin'},
    'python': {'cat': 'python', 'mit': 'python', 'vsc': 'file-type-python', 'dev': 'python'},
    'rust': {'cat': 'rust', 'mit': 'rust', 'vsc': 'file-type-rust', 'dev': 'rust'},
    'yaml': {'cat': 'yaml', 'mit': 'yaml', 'vsc': 'file-type-yaml-official', 'dev': 'yaml'},
    'json': {'cat': 'json', 'mit': 'json', 'vsc': 'file-type-json-official', 'dev': 'json'},
    'md': {'cat': 'markdown', 'mit': 'markdown', 'vsc': 'file-type-markdown', 'dev': 'markdown'},
    'sh': {'cat': 'bash', 'mit': 'console', 'vsc': 'file-type-shell', 'dev': 'bash'},
    'docker': {'cat': 'docker', 'mit': 'docker', 'vsc': 'file-type-docker2', 'dev': 'docker'},
    'proto': {'cat': 'proto', 'mit': 'proto', 'vsc': 'file-type-protobuf', 'dev': 'go'},
}
FILE_SET = os.environ.get('FILE_ICON_SET', 'mit')


def _iconset(name):
    if name not in _ICONSETS:
        _ICONSETS[name] = _json.load(open(f'{_ICON_ROOT}/{_SETPATH[name]}/package/icons.json'))
    return _ICONSETS[name]


def fileicon(key, size=18, theme='dark', iset=None):
    iset = iset or FILE_SET
    d = _iconset(iset)
    name = _FILEKEYS.get(key, {}).get(iset, key)
    if theme == 'light' and name + '-light' in d['icons']:
        name = name + '-light'
    if name not in d['icons']:
        alias = d.get('aliases', {}).get(name)
        name = alias['parent'] if alias else name
    ico = d['icons'][name]
    w = ico.get('width', d.get('width', 16)); h = ico.get('height', d.get('height', 16))
    body = ico['body']
    if iset == 'cat' and theme == 'light':
        for a, b in _LATTE.items():
            body = body.replace(a, b)
    if iset == 'dev':  # devicon ids collide across inline svgs
        import hashlib
        sfx = hashlib.md5((key + str(size)).encode()).hexdigest()[:5]
        body = re.sub(r'(id="|href="#|url\(#)([A-Za-z0-9_-]+)', lambda m: m.group(1) + m.group(2) + sfx, body)
    crop = _CROP.get((iset, name.replace('-light', '')))
    if crop:
        cw = round(size * 1.33)
        return f'<svg width="{cw}" height="{round(cw * crop[3] / crop[2], 1)}" viewBox="{' '.join(map(str, crop))}" aria-hidden="true">{body}</svg>'
    return f'<svg width="{size}" height="{size}" viewBox="{ico.get('left', d.get('left', 0))} {ico.get('top', d.get('top', 0))} {w} {h}" aria-hidden="true">{body}</svg>'


_CROP = {('mit', 'go'): (0, 9.5, 32, 14), ('mit', 'go-mod'): (0, 9.5, 32, 14), ('mit', 'go-gopher'): (0, 0, 32, 32)}


def lang(key, size=18, theme='dark'):
    return fileicon(key, size, theme)


F.update({
    'photo': '<path fill-rule="evenodd" d="M4.5 5h15A2.5 2.5 0 0 1 22 7.5v9a2.5 2.5 0 0 1-2.5 2.5h-15A2.5 2.5 0 0 1 2 16.5v-9A2.5 2.5 0 0 1 4.5 5zm4 3a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM4 16.6l5-4.6 3.4 3 3-2.5L20 16.6V17H4z"/>',
    'clip': '<path d="M15.6 3.8a4.4 4.4 0 0 1 6.2 6.2l-8.6 8.6a6.2 6.2 0 0 1-8.8-8.8l7.4-7.4 1.5 1.5-7.4 7.4a4.1 4.1 0 0 0 5.8 5.8l8.6-8.6a2.3 2.3 0 0 0-3.2-3.2L8.6 13.8a.6.6 0 0 0 .8.8l6.6-6.6 1.5 1.5-6.6 6.6a2.7 2.7 0 0 1-3.8-3.8z"/>',
    'at': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 5.3 17.4l-1-1.6A7.6 7.6 0 1 1 19.6 12v1a1.8 1.8 0 0 1-3.6 0V7.6h-1.8v.9A4.6 4.6 0 1 0 15.6 16a3.7 3.7 0 0 0 5.9-3v-1A9.5 9.5 0 0 0 12 2.5zm0 6.6a2.9 2.9 0 1 1 0 5.8 2.9 2.9 0 0 1 0-5.8z"/>',
    'slash': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm2.6 4.6 1.6.8-5.1 9.9-1.6-.8z"/>',
    'globe': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zM9.6 4.7A12.6 12.6 0 0 0 8 11h-3.7a7.8 7.8 0 0 1 5.3-6.3zm4.8 0A7.8 7.8 0 0 1 19.7 11H16a12.6 12.6 0 0 0-1.6-6.3zM12 4.4c1 1.4 1.9 3.8 2.1 6.6H9.9c.2-2.8 1.1-5.2 2.1-6.6zM4.3 13H8a12.6 12.6 0 0 0 1.6 6.3A7.8 7.8 0 0 1 4.3 13zm5.6 0h4.2c-.2 2.8-1.1 5.2-2.1 6.6-1-1.4-1.9-3.8-2.1-6.6zm6.1 0h3.7a7.8 7.8 0 0 1-5.3 6.3A12.6 12.6 0 0 0 16 13z"/>',
    'lock': '<path fill-rule="evenodd" d="M12 2.5a4.5 4.5 0 0 1 4.5 4.5v3h1A1.5 1.5 0 0 1 19 11.5v8A1.5 1.5 0 0 1 17.5 21h-11A1.5 1.5 0 0 1 5 19.5v-8A1.5 1.5 0 0 1 6.5 10h1V7A4.5 4.5 0 0 1 12 2.5zm0 1.9A2.6 2.6 0 0 0 9.4 7v3h5.2V7A2.6 2.6 0 0 0 12 4.4z"/>',
    'shield_check': '<path fill-rule="evenodd" d="M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2zm3.6 6.6-4.6 4.6-2.4-2.4-1.3 1.3 3.7 3.7 5.9-5.9z"/>',
    'shield_alert': '<path fill-rule="evenodd" d="M12 2 20 5.2v6.3c0 5-3.4 8.9-8 10.5-4.6-1.6-8-5.5-8-10.5V5.2zm-1 5.3v6h2v-6zm0 7.5v2h2v-2z"/>',
    'info': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm-1 7.5h2v7h-2zm0-3.5h2v2h-2z"/>',
})
S.update({'chat_o': '<path d="M5 5h14a1.5 1.5 0 0 1 1.5 1.5v9A1.5 1.5 0 0 1 19 17h-8l-4.5 3.5V17H5a1.5 1.5 0 0 1-1.5-1.5v-9A1.5 1.5 0 0 1 5 5z"/>'})

S.update({
    'more_v': '<circle cx="12" cy="5.5" r="1.6" fill="currentColor" stroke="none"/><circle cx="12" cy="12" r="1.6" fill="currentColor" stroke="none"/><circle cx="12" cy="18.5" r="1.6" fill="currentColor" stroke="none"/>',
    'ext': '<path d="M8 16 16 8M9.5 8H16v6.5"/>',
    'qr': '<rect x="4" y="4" width="6" height="6" rx="1.2"/><rect x="14" y="4" width="6" height="6" rx="1.2"/><rect x="4" y="14" width="6" height="6" rx="1.2"/><path d="M14 14h2.5v2.5M20 14v.01M14 20h.01M17.5 20H20v-2.5"/>',
    'pin': '<path d="M9 4h6l-1 5 3 3H7l3-3zM12 12v8"/>',
    'history': '<path d="M4.5 12a7.5 7.5 0 1 0 2.2-5.3L4.5 9"/><path d="M4.5 4.5V9H9M12 8v4.5l3 2"/>',
    'retry': '<path d="M19.5 12a7.5 7.5 0 1 1-2.2-5.3L19.5 9"/><path d="M19.5 4.5V9H15"/>',
    'copy': '<rect x="8" y="8" width="11.5" height="11.5" rx="2.5"/><path d="M15.5 5.5A1.5 1.5 0 0 0 14 4.5H6A1.5 1.5 0 0 0 4.5 6v8A1.5 1.5 0 0 0 6 15.5"/>',
    'share': '<path d="M12 3.5v11M8 7.5l4-4 4 4"/><path d="M7 11H6a1.5 1.5 0 0 0-1.5 1.5v6A1.5 1.5 0 0 0 6 20h12a1.5 1.5 0 0 0 1.5-1.5v-6A1.5 1.5 0 0 0 18 11h-1"/>',
    'wifi_off': '<path d="M3 3l18 18M8.5 12.6a5.3 5.3 0 0 1 3-1.3M5 9.3a10.5 10.5 0 0 1 3-1.8M19 9.3a10.5 10.5 0 0 0-6.5-2.8M15.6 12.6a5.3 5.3 0 0 0-1-.7M12 17.5h.01"/>',
    'filter': '<path d="M4 6h16M7 12h10M10 18h4"/>',
    'split': '<rect x="3.5" y="5" width="17" height="14" rx="2.5"/><path d="M12 5v14"/>',
    'wrap': '<path d="M4 6h16M4 12h13a3 3 0 0 1 0 6h-4M4 18h5M15 16l-2 2 2 2"/>',
    'camera': '<path d="M4.5 8.5A1.5 1.5 0 0 1 6 7h2l1.5-2h5L16 7h2a1.5 1.5 0 0 1 1.5 1.5v9A1.5 1.5 0 0 1 18 19H6a1.5 1.5 0 0 1-1.5-1.5z"/><circle cx="12" cy="13" r="3.2"/>',
    'flash': '<path d="M13 3 6 13.5h5L10 21l7-10.5h-5z"/>',
    'trash': '<path d="M5 7h14M9.5 7V5h5v2M7 7l1 12.5h8L17 7"/>',
    'keyboard': '<rect x="3" y="6" width="18" height="12" rx="2.5"/><path d="M7 10h.01M10 10h.01M13 10h.01M16 10h.01M8 14h8"/>',
})
F.update({
    'help': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 4.3c2 0 3.6 1.3 3.6 3.1 0 1.5-.9 2.3-1.9 2.9-.7.4-.8.7-.8 1.3v.4h-2v-.6c0-1.2.5-1.9 1.5-2.5.8-.5 1.1-.8 1.1-1.4 0-.7-.6-1.3-1.5-1.3-1 0-1.6.6-1.7 1.5h-2c.1-2 1.6-3.4 3.7-3.4zM11 16h2v2h-2z"/>',
    'feedback': '<path fill-rule="evenodd" d="M5 4h14a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V6a2 2 0 0 1 2-2zm3 6.2a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6zm4 0a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6zm4 0a1.3 1.3 0 1 0 0 2.6 1.3 1.3 0 0 0 0-2.6z"/>',
    'hand': '<path d="M9 3.5a1.5 1.5 0 0 1 3 0V11h.6V4.8a1.5 1.5 0 0 1 3 0V11h.6V6.8a1.5 1.5 0 0 1 3 0v8.2a7 7 0 0 1-7 7h-.5a6.6 6.6 0 0 1-5.3-2.7l-3.3-4.6a1.6 1.6 0 0 1 2.4-2.1L8.4 14V6a1.3 1.3 0 0 1 .6-1.1z"/>',
    'contrast': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 0 0 19 9.5 9.5 0 0 0 0-19zm0 2v15a7.5 7.5 0 0 0 0-15z"/>',
    'history_f': '<path fill-rule="evenodd" d="M12 2.5a9.5 9.5 0 1 1-8.9 12.7l1.9-.7A7.5 7.5 0 1 0 6.7 6.7L9 9H3V3l2.3 2.3A9.5 9.5 0 0 1 12 2.5zM11 7h2v4.6l3.2 2.2-1.1 1.6L11 12.6z"/>',
    'qr': '<path fill-rule="evenodd" d="M3 3h8v8H3zm2 2v4h4V5zm8-2h8v8h-8zm2 2v4h4V5zM3 13h8v8H3zm2 2v4h4v-4zm8-2h3v3h-3zm5 0h3v3h-3zm-5 5h3v3h-3zm5 0h3v3h-3zM6 6h2v2H6zm10 0h2v2h-2zM6 16h2v2H6z"/>',
    'warn': '<path fill-rule="evenodd" d="M12 2.8 22.5 20.5h-21zM11 9v5.5h2V9zm0 7v2h2v-2z"/>',
    'play': '<path d="M7 4.5v15l12.5-7.5z"/>',
    'pause_f': '<path d="M6.5 4.5h4v15h-4zm7 0h4v15h-4z"/>',
    'image': '<path fill-rule="evenodd" d="M4.5 4h15A2.5 2.5 0 0 1 22 6.5v11a2.5 2.5 0 0 1-2.5 2.5h-15A2.5 2.5 0 0 1 2 17.5v-11A2.5 2.5 0 0 1 4.5 4zm4 3.5a2 2 0 1 0 0 4 2 2 0 0 0 0-4zM4 17.6l5-4.6 3.4 3 3-2.5 4.6 4.1V18H4z"/>',
    'stop': '<rect x="6" y="6" width="12" height="12" rx="2.5"/>',
})

# Conversation actions (menus, sheets) and the marks of the newer lists.
S.update({
    'stop_o': '<rect x="6" y="6" width="12" height="12" rx="2.5"/>',
    'cloud': '<path d="M7 19.5h10.5a4.5 4.5 0 0 0 .7-8.9 6 6 0 0 0-11.6-1.5A5.3 5.3 0 0 0 7 19.5z"/>',
    'share_and': '<circle cx="18" cy="5.4" r="2.6"/><circle cx="6" cy="12" r="2.6"/><circle cx="18" cy="18.6" r="2.6"/><path d="m8.4 10.7 7.2-4M8.4 13.3l7.2 4"/>',
    'pushpin': '<path d="M9 3.5h6l-1 5.4 3.5 3.3v1.3h-4.4V19L12 20.5 10.9 19v-5.5H6.5v-1.3L10 8.9z"/>',
    'unread': '<circle cx="12" cy="12" r="8"/><circle cx="12" cy="12" r="2.6" fill="currentColor" stroke="none"/>',
    'tasks': '<rect x="3" y="4.5" width="18" height="15" rx="2.5"/><path d="m7 10 3 2.5L7 15M12.5 15h4.5"/>',
    'archive': '<rect x="3" y="4" width="18" height="5" rx="1.5"/><path d="M5 9v9.5A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5V9M10 13h4"/>',
    'play_o': '<path d="M8 5.5v13L18.5 12z"/>',
})
F.update({
    'pushpin': '<path d="M8.5 3h7l-1 6 3.7 3.4v1.8h-5.1V19L12 21.4 10.9 19v-4.8H5.8v-1.8L9.5 9z"/>',
    'archive': '<path fill-rule="evenodd" d="M4 4h16a1.5 1.5 0 0 1 1.5 1.5V8A1.5 1.5 0 0 1 20 9.5H4A1.5 1.5 0 0 1 2.5 8V5.5A1.5 1.5 0 0 1 4 4zm.5 7h15v7.5A2.5 2.5 0 0 1 17 21H7a2.5 2.5 0 0 1-2.5-2.5zm5 2v2h5v-2z"/>',
    'star': '<path d="m12 2.8 2.8 5.9 6.4.8-4.7 4.5 1.2 6.4L12 17.3l-5.7 3.1 1.2-6.4-4.7-4.5 6.4-.8z"/>',
    # Android's share: three nodes. The box with an arrow is iOS (S['share']).
    'share_and': '<path d="M18 16.08c-.76 0-1.44.3-1.96.77L8.91 12.7c.05-.23.09-.46.09-.7s-.04-.47-.09-.7l7.05-4.11c.54.5 1.25.81 2.04.81 1.66 0 3-1.34 3-3s-1.34-3-3-3-3 1.34-3 3c0 .24.04.47.09.7L8.04 9.81C7.5 9.31 6.79 9 6 9c-1.66 0-3 1.34-3 3s1.34 3 3 3c.79 0 1.5-.31 2.04-.81l7.12 4.16c-.05.21-.08.43-.08.65 0 1.61 1.31 2.92 2.92 2.92s2.92-1.31 2.92-2.92-1.31-2.92-2.92-2.92z"/>',
    'drive': '<path fill-rule="evenodd" d="M6 4.5h12l3.3 8H2.7zM4.5 14h15a2 2 0 0 1 2 2v1.5a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2V16a2 2 0 0 1 2-2zM17 15.8a1 1 0 1 0 0 2 1 1 0 0 0 0-2z"/>',
    'flag': '<path d="M5 3h1.8v1H18l-2.4 4.2L18 12.4H6.8V21H5z"/>',
    'map': '<path fill-rule="evenodd" d="M9 3.8 15 6l6-2.2v14.4L15 20.4 9 18.2l-6 2.2V6zm.9 2.3v10.4l4.2 1.5V7.6z"/>',
})


# ---------------------------------------------------------------- iOS 26 Liquid Glass for sheets, menus, popovers
def lg_sheet(theme='dark'):
    """Large-radius floating glass: translucent tint, strong blur + saturation, specular rim top and edge."""
    if theme == 'dark':
        return ('background: linear-gradient(180deg, rgba(62,64,70,0.52) 0%, rgba(36,37,41,0.66) 38%, rgba(26,27,30,0.74) 100%); '
                'backdrop-filter: blur(26px) saturate(200%) brightness(1.08); -webkit-backdrop-filter: blur(26px) saturate(200%) brightness(1.08); '
                'border: 1px solid rgba(255,255,255,0.16); '
                'box-shadow: inset 0 1px 0 rgba(255,255,255,0.30), inset 0 0 0 0.5px rgba(255,255,255,0.06), inset 0 -1px 0 rgba(255,255,255,0.05), 0 -6px 30px rgba(0,0,0,0.28)')
    return ('background: linear-gradient(180deg, rgba(255,255,255,0.66) 0%, rgba(248,249,251,0.80) 40%, rgba(244,245,247,0.86) 100%); '
            'backdrop-filter: blur(26px) saturate(200%); -webkit-backdrop-filter: blur(26px) saturate(200%); '
            'border: 1px solid rgba(255,255,255,0.9); '
            'box-shadow: inset 0 1px 0 rgba(255,255,255,1), inset 0 0 0 0.5px rgba(12,13,16,0.06), 0 -6px 28px rgba(12,13,16,0.10)')


def lg_card(theme='dark'):
    """Grouped content inside a glass sheet: lighter than the sheet, still translucent."""
    if theme == 'dark':
        return 'background: rgba(255,255,255,0.07); border: 1px solid rgba(255,255,255,0.08)'
    return 'background: rgba(255,255,255,0.72); border: 1px solid rgba(12,13,16,0.06)'


def ios_page_behind(theme='dark', kind='home', dim=0.18):
    """A real, colourful page behind sheets so the glass has something to refract."""
    t = T[theme]

    def card(y, tn, g, ttl, sub):
        return (f'<div style="position: absolute; left: 16px; right: 16px; top: {y}px; height: 64px; border-radius: 18px; background: {t["card"]}; border: 1px solid {t["hair"]}; '
                f'display: flex; align-items: center; gap: 12px; padding: 0 14px; box-sizing: border-box">{badge(theme, tn, g)}'
                f'<span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">{ttl}</span><span style="font-size: 12.5px; color: {t["sec"]}">{sub}</span></span></div>')
    glow = (f'<div style="position: absolute; left: -60px; right: -60px; top: 120px; height: 380px; background: radial-gradient(40% 45% at 30% 40%, {rgba(tone(theme, "blue"), 0.22)}, transparent 70%), '
            f'radial-gradient(35% 40% at 75% 62%, {rgba(tone(theme, "violet"), 0.18)}, transparent 70%)"></div>')
    nav = ('<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; justify-content: space-between">'
           f'<span style="width: 44px; height: 44px; border-radius: 22px; display: flex; align-items: center; justify-content: center; {glass(theme)}">{ic("sidebar", 21)}</span>'
           f'<span style="height: 40px; padding: 0 14px; border-radius: 20px; display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; {glass(theme)}">{dot(tone(theme, "emerald"), 8)}MacBook Pro</span>'
           f'<span style="width: 44px; height: 44px; border-radius: 22px; display: flex; align-items: center; justify-content: center; {glass(theme)}">{ic("search", 20)}</span></div>')
    if kind == 'chat':
        br = f'<svg width="11" height="11" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="2.4" stroke-linecap="round">{S["branch"]}</svg>'
        nav = ('<div style="position: absolute; left: 12px; right: 12px; top: 56px; height: 44px; display: flex; align-items: center; gap: 8px">'
               f'<span style="width: 44px; height: 44px; border-radius: 22px; display: flex; align-items: center; justify-content: center; flex: none; {glass(theme)}">{ic("sidebar", 21)}</span>'
               f'<span style="flex: 1; display: flex; flex-direction: column; padding-left: 4px"><span style="font-size: 16px; font-weight: 600">Add rate limiter</span><span style="display: flex; align-items: center; gap: 4px; font-size: 12px; color: {t["sec"]}">ledger-svc · {br} main</span></span>'
               f'<span style="width: 44px; height: 44px; border-radius: 22px; display: flex; align-items: center; justify-content: center; flex: none; {glass(theme)}">{ic("more", 20)}</span></div>')
        body = (f'<div style="position: absolute; right: 16px; top: 130px; width: 260px; border-radius: 20px 20px 6px 20px; background: {t["bubble"]}; padding: 10px 14px; font-size: 15px">Add a token-bucket limiter to POST /transfers.</div>'
                f'<p style="position: absolute; left: 16px; right: 16px; top: 214px; margin: 0; font-size: 15px; color: {t["body"]}">Plan approved. Running the load test against staging.</p>'
                # v3: the chat behind a sheet looks like the chat itself: text, grey step lines, one live line (no cards).
                + f'<div style="position: absolute; left: 16px; right: 16px; top: 262px; display: flex; flex-direction: column; gap: 2px; font-size: 13px; line-height: 1.4; color: {t["sec"]}">'
                + ''.join(f'<span style="min-height: 28px; display: flex; align-items: center">{x}</span>' for x in ('Read the plan · 3 files', 'Ran the race tests for middleware and router'))
                + f'<span style="min-height: 28px; display: flex; align-items: center; gap: 8px; font-weight: 500">{arc(theme, 12, 1.8, t["sec"])}Load testing staging at 2000 rps…<span style="font-weight: 400; color: {t["muted"]}">2:41</span></span></div>')
    else:
        body = (f'<div style="position: absolute; left: 20px; right: 20px; top: 132px; font-size: 28px; font-weight: 700; letter-spacing: -0.02em">Welcome back, Alex.</div>'
                f'<div style="position: absolute; left: 20px; top: 172px; font-size: 15px; color: {t["sec"]}">1 thing needs you · 2 agents are working</div>'
                + card(214, 'amber', 'terminal', 'Add rate limiter', 'Needs approval · ledger-svc') + card(288, 'blue', 'sparkle', 'Dark mode for settings', 'Cloud · 2 of 5 done')
                + card(362, 'emerald', 'check', 'Fix flaky test', 'Done · 2 files') + card(436, 'violet', 'clock', 'Nightly dependency audit', 'Automation · tonight 02:00'))
    scrim = f'<div style="position: absolute; inset: 0; background: {rgba("#000000", dim) if theme == "dark" else rgba("#0C0D10", dim * 0.5)}"></div>'
    return f'<div aria-hidden="true" style="position: absolute; inset: 0; overflow: hidden; color: {t["ink"]}">{glow}{nav}{body}{scrim}</div>'

S.update({
    'thumb_up': '<path d="M7.5 10.5v9H4.5v-9zM7.5 10.5l3.6-6.3a1.6 1.6 0 0 1 3 .9l-.6 4h5a1.8 1.8 0 0 1 1.8 2.1l-1.2 6.6a2 2 0 0 1-2 1.7H7.5"/>',
    'thumb_down': '<path d="M7.5 13.5v-9H4.5v9zM7.5 13.5l3.6 6.3a1.6 1.6 0 0 0 3-.9l-.6-4h5a1.8 1.8 0 0 0 1.8-2.1l-1.2-6.6a2 2 0 0 0-2-1.7H7.5"/>',
})


# ---------------------------------------------------------------- composer with model chip (idle: a new turn can start)
MODEL_NAME, MODEL_EFFORT = 'Quill 4 Pro', 'High'


def model_chip(theme, h=36, fs=15, href=None, pressed=False):
    """The model in the composer: the capsule, as high as the button at the other end. Its edge stands where the text stands with one line."""
    t = T[theme]
    st = (f'height: {h}px; padding: 0 {round(h*0.28)}px 0 {round(h*0.36)}px; border-radius: {h//2}px; display: flex; align-items: center; gap: 5px; '
          f'font-size: {fs}px; font-weight: 600; color: {t["ink"]}; text-decoration: none; box-sizing: border-box; flex: none; white-space: nowrap; '
          + (f'background: {rgba(t["ink"], 0.16)}; border: 1px solid {rgba(t["ink"], 0.2)};' if pressed else glass_in(theme)))
    inner = (f'<span style="overflow: hidden; text-overflow: ellipsis">{MODEL_NAME}</span><span style="color: {t["sec"]}; font-weight: 500">· {MODEL_EFFORT}</span>'
             f'{ic("chev_d", round(fs*0.86), t["sec"], 2.4)}')
    al = f'aria-label="Model: {MODEL_NAME}, thinking {MODEL_EFFORT}. Change model"'
    return f'<a href="{href}" {al} style="{st}">{inner}</a>' if href else f'<button {al} style="{st}">{inner}</button>'


COMPOSER = {k: {'ios': v[1], 'and': v[2]} for k, v in _UE['size']['composer'].items()}      # height, corner, button, inset


def composer_idle(theme, text=None, placeholder='Ask anything, @ files, / actions', plus_href='v2-ios-sheet-context.dc.html',
                  chip_href='v2-ios-sheet-model.dc.html', scale=1.0, pressed=False):
    """iOS composer with two lines or more: text on top, below it the row that is there with one line too: + and the button in the same
    place, the model's capsule where the text was. The text starts at 16, right above the +."""
    t = T[theme]
    s = lambda v: round(v * scale, 1)
    C = {k: v['ios'] for k, v in COMPOSER.items()}
    b, p = s(C['button']), s(C['inset']) - 1                                        # the border is 1
    slot = f'width: {b}px; height: {b}px; border-radius: {b/2}px; display: flex; align-items: center; justify-content: center; flex: none'
    txt = (f'<span style="color: {t["ink"]}">{text}</span>' if text else f'<span style="color: {t["muted"]}">{placeholder}</span>')
    plus = f'<a href="{plus_href}" aria-label="Add context and permissions" style="{slot}; color: {t["ink"]}">{ic("plus", s(24), sw=2)}</a>'
    act = (f'<button aria-label="Send" style="{slot}; box-sizing: border-box; {glass_prominent(theme)}">{ic("up", s(20), sw=2.4)}</button>'
           if text else f'<button aria-label="Dictate" style="{slot}; color: {t["ink"]}">{ic("mic", s(24), sw=2)}</button>')
    return (f'<div style="border-radius: {s(C["corner"])}px; padding: {s(12)}px {p}px {p}px; display: flex; flex-direction: column; gap: {s(8)}px; box-sizing: border-box; {glass(theme)}">'
            f'<div style="padding: 0 {s(16 - C["inset"])}px; min-height: {s(28)}px; display: flex; align-items: center; font-size: {s(16)}px; line-height: 1.4; white-space: nowrap; overflow: hidden; text-overflow: ellipsis">{txt}</div>'
            f'<div style="display: flex; align-items: center; gap: {s(8)}px">{plus}{model_chip(theme, h=b, fs=s(15), href=chip_href, pressed=pressed)}<span style="flex: 1"></span>{act}</div></div>')


ADDED = {'plan': ('terminal', 'ink', '/plan'), 'automation': ('clock', 'violet', '/automation'), 'browser': ('globe', 'emerald', '/browser'), 'skill': ('sparkle', 'cyan', None)}


def glyph_of(theme, kind, name, size):
    """The glyph and its colour, the ones it has in the sidebar and in the + sheet. A file has its own."""
    if kind == 'file':
        return lang('go', size, theme)
    g, c, _ = ADDED[kind]
    return fi(g, size, T[theme]['ink'] if c == 'ink' else tone(theme, c))


def named(theme, kind, name=None, plat='ios', on=False):
    """A command, a skill or a file in the composer: a word of the sentence, where it was typed. One grey capsule, 20 high, so the line keeps
    its height. No cross: Backspace takes it as a whole. `on`: it is selected."""
    t = T[theme]
    n = name or ADDED[kind][2]
    fill = rgba(tone(theme, 'blue'), 0.26) if on else rgba(t['ink'], 0.07 if theme == 'light' else 0.12)
    return (f'<span style="padding: 0.5px 6px; border-radius: {6 if plat == "and" else 10}px; background: {fill}; font-weight: 500; color: {t["ink"]}; white-space: nowrap">'
            f'{word_glyph(theme, kind, n)}{n}</span>')


def word_glyph(theme, kind, name):
    """In the line of the text, its middle where the middle of the letters is."""
    return f'<span style="display: inline-flex; align-items: center; height: 15px; vertical-align: {"0" if kind == "file" else "-2px"}; margin-right: 3px">{glyph_of(theme, kind, name, 15)}</span>'


def said(theme, kind, name=None):
    """The same in a message that is sent: a word of the sentence, its glyph before it. No box, so the line keeps its height. Nothing opens, so it isn't blue."""
    t = T[theme]
    n = name or ADDED[kind][2]
    return f'<span style="white-space: nowrap; font-weight: 500; color: {t["ink"]}">{word_glyph(theme, kind, n)}{n}</span>'


# ---------------------------------------------------------------- one margin: 16 from the screen, 16 more inside a box
def bars(html):
    """Top bar, composer and the pills above it start 16 from both screen edges, like everything between them."""
    import re
    return re.sub(r'left: 12px; right: 12px; (top|bottom)', r'left: 16px; right: 16px; \1', html)


def margins(html, plat='ios'):
    """Home and its lists. Everything on the screen starts at 16. Inside a card, 16 more: the row's mark starts there and
    its chevron ends there. A mark without a tile (dot, ring, glyph) has a slot of 16, not 34, so nothing looks indented."""
    import re
    h = bars(html)
    if plat == 'and':
        h = re.sub(r'left: 2[04]px; right: 2[04]px; top', 'left: 16px; right: 16px; top', h)
        for a in ('8px 4px 6px', '0 4px 8px 4px', '0 4px 8px', '12px 4px 8px', '14px 4px 8px', '18px 4px 8px'):
            p = a.split()
            h = h.replace(f'padding: {a}"', f'padding: {p[0]} 0 {p[2]}"').replace(f'padding: {a};', f'padding: {p[0]} 0 {p[2]};')
        return h
    h = re.sub(r'left: 20px; right: 20px; (top: 1\d\dpx; display: flex; align-items: center)', r'left: 16px; right: 16px; \1', h)
    h = h.replace('padding: 6px 4px 0;', 'padding: 6px 0 0;').replace('padding: 10px 4px 0;', 'padding: 10px 0 0;')
    h = h.replace('align-items: baseline; padding: 0 4px"', 'align-items: baseline"').replace('min-height: 30px; padding: 0 4px;', 'min-height: 30px;')
    h = h.replace('font-size: 13px; font-weight: 600; color: #8B8F97; padding: 0 4px"', 'font-size: 13px; font-weight: 600; color: #8B8F97"')
    h = h.replace('width: 34px; display: flex; justify-content: center; flex: none', 'width: 16px; display: flex; flex: none')
    h = h.replace('width: 34px; height: 28px; display: flex; align-items: center; justify-content: center; flex: none', 'width: 16px; height: 28px; display: flex; align-items: center; flex: none')
    h = re.sub(r'<span aria-hidden="true" style="width: 34px; height: 28px; border-radius: 14px; [^"]*?; color: ([^"]+)"><svg width="15" height="15"',
               r'<span aria-hidden="true" style="width: 16px; display: flex; flex: none; color: \1"><svg width="18" height="18" style="margin: 0 -1px; flex: none"', h)
    h = re.sub(r'margin-left: 6[02]px', 'margin-left: 44px', h)
    h = h.replace('padding: 0 14px 0 16px', 'padding: 0 11.5px 0 16px').replace('padding: 0 5px 0 4px', 'padding: 0 1px 0 1.5px')
    return h


# ---------------------------------------------------------------- Home's lists: a title that leads, one button that stands out
LIST_TONE = {'Needs you': 'amber', 'Unread': 'emerald'}          # what waits for you has a colour; Running stays grey


def list_head(th, text, right='', plat='ios'):
    """"Unread · 6": the title in ink at Headline / title medium, its count in the colour of the list's own marks."""
    t = T[th]
    title, _, n = text.partition(' · ')
    fs, w = (17, 600) if plat == 'ios' else (16, 600)
    cnt = f'<span style="color: {tone(th, LIST_TONE[title], True) if title in LIST_TONE else t["muted"]}; font-variant-numeric: tabular-nums">{n}</span>' if n else ''
    pad = 'padding: 6px 0 0' if plat == 'ios' else 'padding: 10px 0 6px'
    return (f'<div style="display: flex; align-items: center; justify-content: space-between; min-height: {30 if plat == "ios" else 40}px; {pad}">'
            f'<span role="heading" aria-level="2" style="display: flex; gap: 7px; font-size: {fs}px; line-height: 22px; font-weight: {w}; letter-spacing: -0.01em; color: {t["ink"]}">{title}{cnt}</span>{right}</div>')


def list_action(th, kind, n=0, of=0, state='idle', plat='ios', wide=False, zh=False):
    """approve: the one solid button on Home. n of the list's `of` asks can be allowed at once; it says n only when that is not all.
    off: the computer is away. The words it will have when it is back, grey.
    read: the quiet tonal one, like Expand. busy: n of `of` are through."""
    t = T[th]
    ios = plat == 'ios'
    solid = kind == 'approve'
    h, fs, i = (50, 17, 17) if wide and ios else (56, 16, 20) if wide else (32, 14, 14) if ios else (40, 14, 18)
    look = f'background: {t["cta_bg"]}; color: {t["cta_fg"]}' if solid else f'background: {rgba(t["ink"], .07 if th == "light" else .11)}; color: {t["ink"]}'
    if state == 'off': look = f'background: {_UE["color"]["off"][1 if th == "light" else 2]}; color: {t["muted"]}; box-shadow: inset 0 0 0 1px {t["hair2"]}'
    label = (('全部批准' if zh else 'Approve all') if n == of and n != 1 else ('批准' if zh else 'Approve') if n == 1 and of == 1 else f'批准 {n} 项' if zh else f'Approve {n}') if solid else '全部标为已读' if zh else 'Mark all read'
    icon = ic('check' if solid else 'checks', i if solid else i + 2, sw=2.6)
    if state == 'busy':
        c = 2 * 3.14159 * 6
        icon = (f'<svg width="{i + 1}" height="{i + 1}" viewBox="0 0 16 16" fill="none" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" aria-hidden="true"><circle cx="8" cy="8" r="6" opacity=".25"/>'
                + (f'<circle cx="8" cy="8" r="6" stroke-dasharray="{c * n / of:.1f} {c:.1f}" transform="rotate(-90 8 8)"/>' if n else '') + '</svg>')
        label = f'{n} / {of}' if zh else f'{n} of {of}'
    if state == 'done':
        label = ('已批准' if zh else 'Approved') if solid else ('已读' if zh else 'Read')
    return (f'<button style="display: flex; align-items: center; justify-content: center; gap: {6 if ios else 8}px; height: {h}px; padding: 0 {13 if ios else 16}px 0 {11 if ios else 14}px; border-radius: {h // 2}px; flex: none; {"width: 100%; " if wide else ""}{look}; '
            f'font-size: {fs}px; line-height: 18px; font-weight: 600; white-space: nowrap; font-variant-numeric: tabular-nums">{icon}{label}</button>')


# ---------------------------------------------------------------- the header of a sheet, everywhere
def sheet_top(th, plat, title, action='', sub='', left='close'):
    """iPhone: a way out on the left (Close, Back or Cancel), the title in the middle, one action on the right.
    Android: the title on the left, the action on the right; the back gesture and the handle close it."""
    t = T[th]
    if plat == 'ios':
        l = (gpill(th, 'Cancel', h=44, pad='0 16px', fs=16, nested=True) if left == 'cancel' else gbtn(th, ic('back', 20, sw=2.2), 'Back', nested=True) if left == 'back'
             else gbtn(th, ic('close', 17, sw=2.4), 'Close', nested=True))
        s_ = f'<span style="display: flex; align-items: center; justify-content: center; gap: 4px; font-size: 13px; line-height: 18px; color: {t["sec"]}">{sub}</span>' if sub else ''
        return (f'<div style="display: grid; grid-template-columns: 1fr auto 1fr; align-items: center; min-height: 44px; flex: none"><span style="justify-self: start">{l}</span>'
                f'<span style="text-align: center"><h2 style="margin: 0; font-size: 17px; line-height: 22px; font-weight: 600">{title}</h2>{s_}</span><span style="justify-self: end">{action}</span></div>')
    s_ = f'<span style="display: flex; align-items: center; gap: 4px; font-size: 14px; line-height: 20px; color: {t["sec"]}">{sub}</span>' if sub else ''
    b = f'<button aria-label="Back" style="width: 48px; height: 48px; margin: 0 -4px 0 -12px; display: flex; align-items: center; justify-content: center; flex: none">{ic("arrow_back", 24, sw=2)}</button>' if left == 'back' else ''
    return f'<div style="display: flex; align-items: center; gap: 8px; min-height: 40px; flex: none">{b}<span style="flex: 1; min-width: 0"><h2 style="margin: 0; font-size: 22px; line-height: 28px; font-weight: 400">{title}</h2>{s_}</span>{action}</div>'


# ---------------------------------------------------------------- the system's alert (drawn here, not in the app)
def ios_alert(th, title, message, action, danger=True):
    t = T[th]
    tonal = rgba(t['ink'], 0.08 if th == 'light' else 0.14)
    b = lambda x, c: f'<button style="flex: 1; height: 48px; border-radius: 24px; background: {tonal}; color: {c}; font-size: 17px; font-weight: 600; text-align: center">{x}</button>'
    return (f'<div aria-hidden="true" style="position: absolute; inset: 0; background: {t["scrim"]}; z-index: 8"></div><section role="alertdialog" aria-label="{title}" style="position: absolute; left: 50%; top: 50%; width: 300px; transform: translate(-50%, -50%); z-index: 9; '
            f'border-radius: 34px; padding: 22px 16px 16px; box-sizing: border-box; {lg_sheet(th)}"><h2 style="margin: 0 8px; font-size: 17px; line-height: 22px; font-weight: 600">{title}</h2><p style="margin: 6px 8px 18px; font-size: 15px; line-height: 20px; color: {t["sec"]}">{message}</p>'
            f'<div style="display: flex; gap: 8px">{b("Cancel", t["ink"])}{b(action, tone(th, "coral", True) if danger else t["ink"])}</div></section>')
