"""Parts: what a page is made of, what wins when two rules disagree, and how a change gets into both apps.
Every word on this board is in specs/ue/ue-spec.json; docs/ue/STANDARD.md says the same as text."""
import contextlib
import io
from v2common import *
from v2spec import UE, normalize
with contextlib.redirect_stdout(io.StringIO()):
    import v2_home_unread as HU
    import v2_watch_first_sync as WF
    import v2_standard as ST
import v2_pages as P
from v2_pages import D, W, H, AW, AH, AF

SEC, INK, BODY, HAIR, LINE = D['sec'], D['ink'], D['body'], D['hair'], D['hair2']
h2, code, IF = ST.h2, ST.code, "Inter, system-ui, sans-serif"
t = T['dark']
BL = '#255CE6'
col = lambda x, gap=16, st='': f'<div style="display: flex; flex-direction: column; gap: {gap}px; {st}">{x}</div>'
row_ = lambda x, gap=12, st='': f'<div style="display: flex; align-items: center; gap: {gap}px; {st}">{x}</div>'
split = lambda *x: f'<div style="display: flex; justify-content: space-between; align-items: flex-start">{"".join(x)}</div>'


def pin(n, x, y):
    return f'<span style="position: absolute; left: {x - 13}px; top: {y - 13}px; width: 26px; height: 26px; border-radius: 13px; background: {BL}; color: #FFFFFF; font-size: 14px; font-weight: 700; display: flex; align-items: center; justify-content: center; z-index: 9; box-shadow: 0 0 0 3px rgba(255,255,255,0.9)">{n}</span>'


def anatomy():
    sc = .92
    ios = ST.frame(normalize(HU.ios_home('light'), 'v2-ios-'), W, H, sc, 'light', IF, 15)
    an = ST.frame(normalize(HU.and_home(), 'v2-and-'), AW, AH, sc, 'dark', AF, 16)
    wa = f'<div style="width: 312px; height: 372px; border-radius: 66px; overflow: hidden; position: relative; background: #000; border: 1px solid {LINE}; box-sizing: border-box"><div style="position: absolute; left: 0; top: 0; width: 208px; height: 248px; transform: scale(1.5); transform-origin: 0 0; color: {INK}; font-family: {IF}">{WF.ready()}</div></div>'
    box = lambda f, pins: f'<div style="position: relative; flex: none">{f}{"".join(pin(n, x * sc, y * sc) for n, x, y in pins)}</div>'
    names = [(1, 'Top bar', 'Where you are, and the way back'), (2, 'Row and box', 'A section title, 8, then its box'), (3, 'The mark', 'PocketIon, and on the Watch the state'), (4, 'Button', 'A capsule beside a title is 32 high'), (5, 'Composer', 'Pinned at the bottom, content runs under it')]
    leg = col(''.join(row_(f'<span style="width: 26px; height: 26px; border-radius: 13px; background: {BL}; color: #FFFFFF; font-size: 14px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">{n}</span><span style="display: flex; flex-direction: column"><span style="font-size: 15px; font-weight: 600">{a}</span><span style="font-size: 13px; color: {SEC}">{b}</span></span>') for n, a, b in names), 16)
    return split(box(ios, [(1, -24, 78), (3, -24, 136), (2, -24, 262), (4, W + 24, 189), (5, -24, 791)]), box(an, [(1, -24, 72), (2, -24, 280), (4, AW + 24, 190), (5, -24, 852)]),
                 col(f'<div style="position: relative">{wa}{pin(1, -22, 40)}{pin(5, -22, 86)}{pin(3, -22, 174)}{pin(2, 334, 174)}</div>{leg}', 40, 'width: 330px; flex: none'))


# ---------------------------------------------------------------- one live example of each part
def demo(key):
    solid = lambda x, w='': f'<span style="height: 44px; {w} padding: 0 20px; border-radius: 22px; background: {t["cta_bg"]}; color: {t["cta_fg"]}; font-size: 16px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 8px; box-sizing: border-box">{x}</span>'
    tonal = lambda x, c=INK, h=36: f'<span style="height: {h}px; padding: 0 16px; border-radius: {h // 2}px; background: {rgba(INK, 0.12)}; color: {c}; font-size: 15px; font-weight: 600; display: flex; align-items: center; justify-content: center; gap: 8px; box-sizing: border-box">{x}</span>'
    card = lambda x, st='': f'<div style="border-radius: 22px; background: {t["card"]}; border: 1px solid {HAIR}; box-sizing: border-box; {st}">{x}</div>'
    bar = lambda w, h=12: f'<span style="width: {w}px; height: {h}px; border-radius: {h // 2}px; background: rgba(255,255,255,0.10)"></span>'
    line = lambda a, b, r, lead: f'<div style="height: 60px; padding: 0 16px; display: flex; align-items: center; gap: 12px"><span style="width: 34px; display: flex; justify-content: center">{lead}</span><span style="flex: 1; display: flex; flex-direction: column"><span style="font-size: 16px; font-weight: 600">{a}</span><span style="font-size: 13px; color: {SEC}">{b}</span></span><span style="font-size: 13px; color: {SEC}">{r}</span></div>'
    if key == 'page':
        return f'<div style="width: 330px; display: flex; flex-direction: column; gap: 8px">{card(row_(bar(44, 28) + bar(110, 16) + "<span style=flex:1></span>" + bar(28, 28), 8, "padding: 10px 16px"))}{card(col(bar(120) + bar(286) + bar(240), 12, "padding: 16px"))}{card(row_(bar(298, 28), 0, "padding: 10px 16px"))}</div>'
    if key == 'topBar':
        return f'<div style="width: 370px; display: flex; align-items: center; gap: 12px">{gbtn("dark", ic("back", 20, sw=2.2), "Back")}<span style="flex: 1; font-size: 28px; font-weight: 700; letter-spacing: -0.02em">Automations</span>{gbtn("dark", ic("plus", 21, sw=2.1), "New")}{gbtn("dark", ic("more", 20), "More")}</div>'
    if key == 'computer':
        import v2_to_online as TO
        return col(TO.capsule('dark', 'online') + TO.capsule('dark', 'long') + TO.capsule('dark', 'late'), 12, 'align-items: center')
    if key == 'composer':
        one = (f'<div style="width: 370px; height: 50px; border-radius: 25px; display: flex; align-items: center; gap: 8px; padding: 0 6px; box-sizing: border-box; {glass("dark")}"><span style="width: 36px; display: flex; justify-content: center">{ic("plus", 24, sw=2)}</span>'
               f'<span style="flex: 1; font-size: 16px; color: {t["muted"]}">Ask anything…</span><span style="width: 36px; display: flex; justify-content: center">{ic("mic", 24, sw=2)}</span></div>')
        return col(one + f'<div style="width: 370px">{composer_idle("dark", text="Now add a retry budget")}</div>', 12)
    if key == 'chip':
        line = lambda f: f'<span style="font-size: 16px; line-height: 22.4px; color: {T["dark"]["ink"]}">{f("dark", "plan")} Compare {f("dark", "file", "bucket.go")} with {f("dark", "skill", "api-review")}</span>'
        return f'<div style="display: flex; flex-direction: column; align-items: flex-start; gap: 14px; width: 368px">{line(named)}{line(said)}</div>'
    if key == 'row':
        return card(line('Fix flaky CI retry', 'New reply · ledger-svc', '5m', dot(tone('dark', 'emerald'), 8)) + f'<div style="height: 1px; background: {HAIR}; margin-left: 62px"></div>' + line('Dark mode for settings', 'Running the tests', '6:12', arc('dark', 16)), 'width: 370px; overflow: hidden')
    if key == 'table':
        import v2_chat_render as CR
        k = CR.Chat('dark')
        h, _, b, *_ = CR.STEPS(k)
        return f'<div style="width: 370px">{k.listed(h, [b], long=(4,), fold=((0, 4),))}</div>'
    if key == 'button':
        return col(row_(solid('Save', 'width: 84px;') + solid(arc('light', 16), 'width: 84px;') + tonal('Retry')) + row_(tonal('Delete', tone('dark', 'coral', True)) + f'<span style="opacity: .4">{solid("Save")}</span><span style="font-size: 13px; color: {SEC}">Write a prompt first</span>'), 12)
    if key == 'popup':
        k = lambda a, b: f'<div style="display: flex; justify-content: space-between; gap: 16px; font-size: 13px; line-height: 18px"><span style="color: {SEC}">{a}</span><span style="font-weight: 600">{b}</span></div>'
        two = lambda x: f'<div style="width: 210px; display: flex; flex-direction: column; gap: 8px">{"".join(k(a, b) for a, b in x)}</div>'
        return row_(two([('It stays true', 'Banner'), ('Something is done', 'Toast'), ('Typing @ or /', 'Suggestions'), ('A few actions', 'Menu')]) + two([('The agent asks', 'Panel'), ('Pick, look up, fill in', 'Sheet'), ('Can’t be undone', 'Alert'), ('Look closely', 'Full screen')]), 32, 'align-items: flex-start')
    if key == 'loading':
        g = lambda x, n: col(f'<div style="height: 60px; display: flex; align-items: center">{x}</div><span style="font-size: 12px; color: {SEC}">{n}</span>', 6)
        return row_(g(card(row_(bar(22, 22) + col(bar(84) + bar(56, 10), 8), 12, 'height: 100%; padding: 0 16px; box-sizing: border-box'), 'height: 60px'), 'Nothing stored') + g(tonal(arc('dark', 16) + 'Retry'), 'One thing works') + g(row_(f'<span style="width: 96px; height: 4px; border-radius: 2px; background: rgba(255,255,255,0.14); display: flex"><span style="width: 40%; border-radius: 2px; background: {tone("dark", "blue")}"></span></span><span style="{MONO}; font-size: 13px">40 %</span>', 8), 'A share is known'), 20)
    if key == 'nothing':
        return card(col(f'{badge("dark", "coral", "cloud")}<span style="font-size: 16px; font-weight: 600">Couldn’t load artifacts</span><span style="font-size: 13px; color: {SEC}">MacBook Pro is offline</span><span style="padding-top: 4px">{tonal("Retry")}</span>', 6, 'align-items: center; padding: 20px'), 'width: 300px')
    return row_(''.join(col(brand(36, 'dark', dot_c=tone('dark', c) if c else None) + f'<span style="font-size: 12px; color: {SEC}">{n}</span>', 10, 'align-items: center') for n, c in (('Running', None), ('Needs you', 'amber'), ('Unread', 'emerald'), ('Failed', 'coral'))), 28)


def parts():
    out = ''
    for x in UE['parts']:
        names = ''.join(f'<span style="display: flex; gap: 12px"><span style="width: 60px; flex: none; font-size: 12px; line-height: 18px; color: {SEC}">{p}</span><span style="font-size: 12px; line-height: 18px; color: {BODY}">{x[k]}</span></span>' for p, k in (('iPhone', 'ios'), ('Android', 'android'), ('Watch', 'watch')))
        rules = ''.join(f'<li style="margin: 0; padding: 0">{r}</li>' for r in x['rules'])
        out += (f'<div style="display: flex; gap: 40px; align-items: center; padding: 28px 0; border-top: 1px solid {LINE}">'
                f'<div style="width: 260px; flex: none; display: flex; flex-direction: column; gap: 6px"><span style="font-size: 20px; font-weight: 700">{x["name"]}</span><span style="font-size: 13px; line-height: 19px; color: {SEC}">{x["use"]}</span></div>'
                f'<div style="width: 470px; flex: none; display: flex; justify-content: center">{demo(x["key"])}</div>'
                f'<div style="flex: 1; display: flex; flex-direction: column; gap: 10px"><span style="font-size: 14px; line-height: 20px; font-weight: 600">{x["holds"]}</span><ul style="margin: 0; padding: 0 0 0 16px; display: flex; flex-direction: column; gap: 5px; font-size: 13px; line-height: 19px; color: {BODY}">{rules}</ul></div>'
                f'<div style="width: 330px; flex: none; display: flex; flex-direction: column; gap: 6px">{names}</div></div>')
    return out


def flow():
    box = lambda a, b, hot=False: f'<div style="flex: 1; min-height: 92px; border-radius: 20px; background: {t["card"]}; border: 1px solid {tone("dark", "blue") if hot else HAIR}; box-sizing: border-box; padding: 18px 20px; display: flex; flex-direction: column; justify-content: center; gap: 4px"><span style="font-size: 16px; font-weight: 700">{a}</span><span style="font-size: 13px; line-height: 18px; color: {SEC}">{b}</span></div>'
    ar = f'<span style="color: {SEC}; flex: none">{ic("chev_r", 20, SEC, 2.2)}</span>'
    return row_(box('ue-spec.json', 'One line is changed here', True) + ar + box('Swift and Kotlin', 'Sizes, colours, words, time, states, waits, and the tests') + ar + box('One part each', 'Bar, row, button, sheet take their values from there') + ar + box('Every page', 'Is made of the parts. Nothing to change') + ar + box('The boards', 'Are drawn from the same file, so picture and app agree'), 14, 'align-items: stretch').replace('<span style="color: ' + SEC + '; flex: none">', '<span style="color: ' + SEC + '; flex: none; align-self: center">')


def board():
    pl = UE['platforms']
    order = ''.join(f'<div style="display: flex; gap: 16px"><span style="width: 32px; height: 32px; border-radius: 16px; border: 1px solid {LINE}; font-size: 15px; font-weight: 700; display: flex; align-items: center; justify-content: center; flex: none">{i}</span><span style="display: flex; flex-direction: column; gap: 2px"><span style="font-size: 17px; font-weight: 700">{a}</span><span style="font-size: 14px; line-height: 21px; color: {BODY}">{b}</span></span></div>' for i, (a, b) in enumerate(UE['order'], 1))
    links = '<br>'.join(f'<span style="color: {SEC}">{a}: </span>{b.replace("https://", "")}' for a, b in pl['links'])
    ch = UE['change']
    return f"""
<div style="position: absolute; inset: 0; padding: 48px; box-sizing: border-box; display: flex; flex-direction: column; gap: 56px; color: {INK}">
  <div style="display: flex; flex-direction: column; gap: 8px"><h1 style="margin: 0; font-size: 30px; font-weight: 700; letter-spacing: -0.02em">Parts</h1>
  <span style="font-size: 15px; color: {SEC}">A page is made of these parts. Each has one component on each platform. Sizes and colours: v2-ds-standard. How it behaves and what it says: v2-ds-interaction.</span></div>
  <div>{h2("What wins", "In this order, when two rules disagree.")}{split(f'<div style="width: 700px; display: flex; flex-direction: column; gap: 24px">{order}<span style="font-size: 14px; line-height: 21px; color: {SEC}; padding-left: 48px">{UE["sameness"]}</span></div>', f'<div style="width: 860px">{P.table(pl["columns"], pl["rows"], ["19%", "28%", "31%", "22%"])}<div style="padding-top: 14px; font-size: 12px; line-height: 20px; color: {BODY}">{links}</div></div>')}</div>
  <div>{h2("A page")}{anatomy()}</div>
  <div>{h2("The parts")}{parts()}</div>
  <div>{h2("When the design changes", "Change it in one place, everything that uses it follows.")}{flow()}<div style="height: 24px"></div>{split(f'<div style="width: 1080px">{P.table(ch["columns"], ch["rows"], ["27%", "24%", "27%", "22%"])}</div>', f'<div style="width: 480px"><span style="font-size: 12px; font-weight: 600; color: {SEC}">Before a design goes out</span><ul style="margin: 10px 0 0; padding: 0 0 0 16px; display: flex; flex-direction: column; gap: 8px; font-size: 13px; line-height: 19px; color: {BODY}">{"".join(f"<li>{x}</li>" for x in UE["check"])}</ul></div>')}</div>
</div>"""


if __name__ == '__main__':
    page('v2-ds-parts', 'PocketIon v8 · Parts', board(), 1720, 5904, 'dark', bg='#0B0C0E')
    print('parts ok')
