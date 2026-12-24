"""Spec board: launch screen (iOS LaunchScreen.storyboard, Android 12+ SplashScreen API, pre-12 window background)."""
from v2common import *
import io, contextlib
with contextlib.redirect_stdout(io.StringIO()):
    from v2_to_home import words

th = 'dark'
t = T[th]
SEC, INK, MUT, HAIR, BODY = t['sec'], t['ink'], t['muted'], t['hair'], t['body']
CO, COt = tone(th, 'coral'), tone(th, 'coral', True)
IOS, AND = (390, 844), (412, 915)


def ios_launch(theme):
    return f'<div style="position: absolute; inset: 0; background: {T[theme]["canvas"]}; display: flex; align-items: center; justify-content: center">{brand(72, theme)}</div>{words(theme)}'


def and_splash(theme):
    tt = T[theme]
    circle = '#131416' if theme == 'dark' else '#FFFFFF'
    edge = 'none' if theme == 'dark' else f'0 0 0 1px {tt["hair"]}'
    return (f'<div style="position: absolute; inset: 0; background: {tt["canvas"]}; display: flex; align-items: center; justify-content: center">'
            f'<span style="width: 160px; height: 160px; border-radius: 80px; background: {circle}; box-shadow: {edge}; display: flex; align-items: center; justify-content: center">{brand(92, theme)}</span></div>{words(theme, "and")}')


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
    phone(ios_launch('dark'), IOS, S, 32, 'iOS · Dark', 'Canvas #08090A. The mark, 56 across, dead centre. Name and line at the bottom.'),
    phone(ios_launch('light'), IOS, S, 32, 'iOS · Light', 'Canvas #F4F5F7, Home’s own colour, so nothing changes when Home opens.'),
    phone(and_splash('dark'), AND, 0.58, 24, 'Android 12+ · Dark', 'SplashScreen API: canvas #08090A, mark on a #131416 icon circle (system size, 160 dp).'),
    phone(and_splash('light'), AND, 0.58, 24, 'Android 12+ · Light', 'Canvas #F4F5F7, mark on a #FFFFFF circle. API 29–30 the same through core-splashscreen, without the words.'),
])


rules = [
    ('What is on it', 'The mark in its colours and two lines: the name, and what it is. No tile, no glow, no progress.'),
    ('The words', '“PocketIon”, 17 semibold in ink, and “Your Personal Dev Agent”, 13 in the second text colour. The same in every language: a launch screen can’t be translated, and Home says it in yours a moment later. One picture, LaunchWordmark, so that the system’s screen and the app’s first picture are the same to the pixel.'),
    ('Colour', 'iOS: the named colour LaunchBackground, #F4F5F7 in Light and #08090A in Dark. Android: @color/launch_background in values and values-night.'),
    ('Mark', 'iOS: LaunchIcon, a 96 pt picture with the mark 56 across in its middle, exact centre of the screen, a light and a dark one. Rendered by render-brand-icons.py (@2x @3x) from the colour masters.'),
    ('Android', 'One splash theme for every API level (minSdk 29) through androidx core-splashscreen: Theme.SplashScreen.IconBackground with windowSplashScreenBackground = launch_background, windowSplashScreenAnimatedIcon = ic_splash_foreground on a disc of #FFFFFF in Light and #131416 in Dark, 160 dp; installSplashScreen() in MainActivity. The words are android:windowSplashScreenBrandingImage, 200 × 80 dp, in values-v31: older versions have no place for it.'),
    ('Into Home', 'The app’s first picture is the same, and from there it moves into Home: v2-ds-launch-motion. The words are gone before Home’s greeting is there.'),
    ('Status bar', 'Follows the appearance (UIStatusBarStyleDefault), not LightContent. Light launch → dark status bar.'),
]
rule_html = ''.join(f'<div style="display: flex; gap: 14px; padding: 8px 0; border-top: 1px solid {HAIR}; font-size: 13px; line-height: 1.45"><span style="width: 170px; flex: none; font-weight: 600">{a}</span><span style="color: {BODY}">{b}</span></div>' for a, b in rules)

body = f'''
<div style="position: absolute; inset: 0; padding: 44px 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 24px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 6px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">PocketIon v2 · Launch</h1>
  <span style="font-size: 15px; color: {SEC}">The mark, the name and one line, on the canvas colour of the current appearance.</span></div>
  <div style="display: flex; gap: 24px; align-items: flex-start">{row1}</div>
  <div style="max-width: 1340px"><div style="font-size: 13px; font-weight: 700; padding-bottom: 6px">Rules</div>{rule_html}</div>
</div>'''
page('v2-launch', 'PocketIon v2 · Launch', body, 1440, 1168, th, bg='#0B0C0E')
print('launch ok')
