"""Spec board: launch screen (iOS LaunchScreen.storyboard, Android 12+ SplashScreen API, pre-12 window background)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    import v2_screens_g as G   # Home bodies for the hand-off frames

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
CO, COt = tone(th, 'coral'), tone(th, 'coral', True)
IOS, AND = (390, 844), (412, 915)


def ios_launch(theme):
    return f'<div style="position: absolute; inset: 0; background: {T[theme]["canvas"]}; display: flex; align-items: center; justify-content: center">{app_icon(theme, 96)}</div>'


def and_splash(theme):
    tt = T[theme]
    circle = '#131416' if theme == 'dark' else '#FFFFFF'
    edge = 'none' if theme == 'dark' else f'0 0 0 1px {tt["hair"]}'
    return (f'<div style="position: absolute; inset: 0; background: {tt["canvas"]}; display: flex; align-items: center; justify-content: center">'
            f'<span style="width: 160px; height: 160px; border-radius: 80px; background: {circle}; box-shadow: {edge}; display: flex; align-items: center; justify-content: center">{mark(92, tt["ink"], sw=2.2)}</span></div>')


def old_launch():
    ring = ('<svg width="240" height="240" viewBox="0 0 240 240" aria-hidden="true"><defs><linearGradient id="og" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stop-color="#7FB2FF"/><stop offset="1" stop-color="#3D6BFF"/></linearGradient>'
            '<filter id="gl" x="-50%" y="-50%" width="200%" height="200%"><feGaussianBlur stdDeviation="9"/></filter></defs>'
            '<circle cx="120" cy="120" r="54" fill="none" stroke="#4C7DFF" stroke-width="16" opacity=".55" filter="url(#gl)"/>'
            '<path d="M168 98 A54 54 0 1 1 132 67" fill="none" stroke="url(#og)" stroke-width="12" stroke-linecap="round"/>'
            '<path d="M100 104 l16 16 -16 16" fill="none" stroke="#DCE6FF" stroke-width="10" stroke-linecap="round" stroke-linejoin="round"/></svg>')
    return (f'<div style="position: absolute; inset: 0; background: #090A0D; display: flex; flex-direction: column; align-items: center; justify-content: center">'
            f'<div style="margin-top: -40px">{ring}</div>'
            f'<span style="position: absolute; bottom: 110px; font-size: 26px; font-weight: 700; letter-spacing: -0.01em; color: #F4F5F6">PocketIon</span></div>')


def phone(body, size, s, radius, label, sub, bad=False):
    w, h = size
    tag = f'<span style="font-size: 12px; font-weight: 700; color: {COt if bad else INK}">{"✕ " if bad else ""}{label}</span>'
    border = f'2px solid {rgba(CO, 0.8)}' if bad else f'1px solid {t["hair2"]}'
    return (f'<div style="width: {max(round(w * s), 150)}px; flex: none; display: flex; flex-direction: column; gap: 8px">{tag}'
            f'<span style="font-size: 11.5px; color: {SEC}; line-height: 1.4; min-height: 48px">{sub}</span>'
            f'<div style="width: {round(w * s)}px; height: {round(h * s)}px; border-radius: {radius}px; overflow: hidden; border: {border}; position: relative">'
            f'<div style="position: absolute; left: 0; top: 0; width: {w}px; height: {h}px; transform: scale({s}); transform-origin: 0 0; font-family: Inter, system-ui, sans-serif; color: {INK}">{body}</div></div></div>')


S = 0.62
row1 = ''.join([
    phone(old_launch(), IOS, S, 32, 'Now (old build)', 'Blue-gradient ring with glow, “PocketIon” wordmark, #090A0D forced dark. main already ships the v2 mark; iOS caches launch snapshots.', bad=True),
    phone(ios_launch('dark'), IOS, S, 32, 'iOS · Dark', 'Canvas #08090A. The dark app icon, 96 pt, dead centre. Nothing else.'),
    phone(ios_launch('light'), IOS, S, 32, 'iOS · Light', 'Canvas #F4F5F7 (Porcelain). The light app icon. No more dark flash before a light Home.'),
    phone(and_splash('dark'), AND, 0.58, 24, 'Android 12+ · Dark', 'SplashScreen API: canvas #08090A, mark on a #131416 icon circle (system size, 160 dp).'),
    phone(and_splash('light'), AND, 0.58, 24, 'Android 12+ · Light', 'Canvas #F4F5F7, mark on a #FFFFFF circle. Pre-12: window background = canvas + 96 dp tile.'),
])


def frame(i, label):
    home = G.ios_home('idle')
    icon_launch = app_icon('dark', 96)
    if i == 0:
        body = ios_launch('dark')
    elif i == 1:
        body = (f'<div style="position: absolute; inset: 0; opacity: .45">{home}</div>'
                f'<div style="position: absolute; inset: 0; display: flex; align-items: center; justify-content: center; opacity: .55; transform: scale(.94)">{icon_launch}</div>')
    else:
        body = home
    return phone(f'<div style="position: absolute; inset: 0; background: {t["canvas"]}">{body}</div>', IOS, 0.5, 26, label, '')


arrow = f'<span style="align-self: center; margin-top: 60px; font-size: 22px; color: {MUT}">→</span>'
hand = f'<div style="display: flex; gap: 14px; align-items: flex-start">{frame(0, "0 ms · launch")}{arrow}{frame(1, "120 ms")}{arrow}{frame(2, "300 ms · Home")}</div>'

rules = [
    ('Only the icon', 'The launch screen is the app icon on the canvas colour. No wordmark (launch screens can’t be localized; HIG: avoid text), no glow, no gradient ring, no progress.'),
    ('Colour', 'iOS: named colour LaunchBackground — Any #F4F5F7, Dark #08090A (the v2 canvas; today it is a hard-coded #090A0D with forced dark appearance). Android: @color/launch_background in values / values-night.'),
    ('Icon', 'Same artwork as the home-screen icon for that appearance: light tile + ink mark in Light, dark tile + white mark in Dark, mark at 75%. iOS 96 pt, exact centre (no −20 offset). Rendered by render-brand-icons.py as LaunchIcon (Any / Dark, @2x @3x).'),
    ('Android 12+', 'SplashScreen API: windowSplashScreenBackground = launch_background, windowSplashScreenAnimatedIcon = ic_launcher_foreground (the 75% mark), windowSplashScreenIconBackgroundColor #FFFFFF / #131416, no branding image, postSplashScreenTheme = app theme.'),
    ('Android < 12', 'windowBackground = layer-list: launch_background + centred 96 dp LaunchIcon bitmap (light / night).'),
    ('Hand-off', 'iOS: the first frame repeats the launch layout, then the icon fades and scales 1 → 0.94 (180 ms ease-out) while Home fades in (220 ms). Android: setOnExitAnimationListener, icon alpha + scale 160 ms, splash alpha 200 ms. No spin, no bounce.'),
    ('How long', 'Only until the cached session is on screen: installSplashScreen().setKeepOnScreenCondition { !restored }, capped at 400 ms. Never wait for the network or the host.'),
    ('Status bar', 'Follows the appearance (UIStatusBarStyleDefault), not LightContent. Light launch → dark status bar.'),
    ('Seeing the change', 'iOS caches the launch snapshot per install. After updating: delete the app, reboot once, reinstall. The blue ring on the device is the cached old launch.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 150px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 24px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Launch</h1>
  <span style="font-size: 15px; color: {SEC}">The icon you tapped, on the canvas colour of the current appearance, then straight into Home.</span></div>
  <div style="display: flex; gap: 24px; align-items: flex-start">{row1}</div>
  <div style="display: flex; gap: 48px; align-items: flex-start">
    <div style="flex: none"><div style="font-size: 13px; font-weight: 700; padding-bottom: 8px">Hand-off (iOS Dark)</div>{hand}</div>
    <div style="flex: 1"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{rule_html}</div>
  </div>
</div>'''
page('v2-launch', 'PocketIon v2 · Launch', body, 1440, 1560, th, bg='#0B0C0E')
print('launch ok')
