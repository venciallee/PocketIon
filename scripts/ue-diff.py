#!/usr/bin/env python3
"""What changed in the design between two versions, for the person or agent who builds it.

    python3 scripts/ue-diff.py abc123           from that version to now
    python3 scripts/ue-diff.py abc123..def456   from one version to another
    python3 scripts/ue-diff.py abc123^..abc123  one design commit
    python3 scripts/ue-diff.py --app shots/     the app's screenshots, each named after its board, next to the design

docs/ue only ever holds the newest design; a version is a commit, `git log --oneline -- docs/ue/source` lists them. Prints Markdown: the values of specs/ue/ue-spec.json that
changed (those take effect by themselves, the apps' code is made from them), then the boards that are new, changed or gone, the
most changed first. Both pictures stand side by side in build/ue-diff/index.html."""
from __future__ import annotations

import argparse
import html
import io
import json
import shutil
import subprocess
import sys
from pathlib import Path

ROOT = Path(__file__).resolve().parent.parent
SPEC, CANVAS = 'specs/ue/ue-spec.json', 'docs/ue/source/canvas.json'
SAME = 0.05  # per cent of the picture: less than this is a new export of the same drawing


def git(*args: str) -> bytes:
    return subprocess.run(['git', *args], cwd=ROOT, stdout=subprocess.PIPE, stderr=subprocess.DEVNULL).stdout


class Version:
    """The design at one commit, or the files as they are now."""

    def __init__(self, rev: str | None):
        self.rev = rev
        if rev and not git('rev-parse', '--verify', '--quiet', rev + '^{commit}'):
            raise SystemExit(f'✗ No such commit here: {rev}. The versions: git log --oneline -- docs/ue/source')
        lines = git('ls-tree', '-r', rev, '--', 'docs/ue').decode().splitlines() if rev else git('ls-files', '-s', '--', 'docs/ue').decode().splitlines()
        names = [line.split('\t', 1)[1] for line in lines]
        self.pictures = {Path(n).stem: n for n in names if n.endswith('.png')}
        self.sources = {Path(n).name[:-8]: n for n in names if n.endswith('.dc.html')}

    def read(self, path: str) -> bytes:
        if self.rev:
            return git('show', f'{self.rev}:{path}')
        file = ROOT / path
        return file.read_bytes() if file.exists() else b''

    def json(self, path: str) -> dict:
        return json.loads(self.read(path) or b'{}')


def flat(value: object, path: str = '') -> dict[str, object]:
    if isinstance(value, list) and value and all(isinstance(x, dict) and 'key' in x for x in value):
        value = {x['key']: x for x in value}
    if not isinstance(value, dict):
        return {path: value}
    out: dict[str, object] = {}
    for key, part in value.items():
        out.update(flat(part, f'{path}.{key}' if path else key))
    return out


def only(value: object, other: object) -> object:
    """Of two lists of sentences, what the other one doesn't have."""
    if isinstance(value, list) and isinstance(other, list) and all(isinstance(x, str) for x in value + other):
        return ' · '.join(x for x in value if x not in other) or '–'
    return value


def title(canvas: dict, board: dict) -> str:
    """A board's title with the subject it stands under."""
    over = [n for n in canvas.get('notes', {}).values() if n.get('page') == board.get('page') and n['y'] <= board['y'] and n['x'] <= board['x'] < n['x'] + n.get('maxW', 0)]
    return ' · '.join(x for x in (max(over, key=lambda n: n['y'])['text'] if over else '', board.get('title', '')) if x)


def moved(a: bytes, b: bytes) -> float:
    """Per cent of the picture that is different; 100 when the size is another one or it can't be told."""
    try:
        from PIL import Image, ImageChops
    except ImportError:
        return 100.0
    Image.MAX_IMAGE_PIXELS = None
    one, two = (Image.open(io.BytesIO(x)).convert('RGBA').convert('L').reduce(4) for x in (a, b))
    if one.size != two.size:
        return 100.0
    histogram = ImageChops.difference(one, two).histogram()
    return 100 * sum(histogram[12:]) / (one.width * one.height)


def figure(name: str, what: str, *pictures: str) -> str:
    shots = ''.join(f'<img loading="lazy" alt="" src="{p}">' for p in pictures)
    return f'<figure><div>{shots}</div><figcaption>{html.escape(what)}<code>{name}</code></figcaption></figure>'


def write_page(out: Path, heading: str, cards: str) -> None:
    (out / 'index.html').write_text(
        '<!doctype html><meta charset="utf-8"><title>Design</title><style>body{margin:32px;background:#0B0C0E;color:#F4F5F6;font:15px/1.4 -apple-system,Inter,sans-serif}'
        'main{display:flex;flex-wrap:wrap;gap:24px}h1,h2{width:100%;margin:0}figure{margin:0}figure div{display:flex;gap:8px}img{width:240px;border-radius:14px;align-self:flex-start}'
        f'figcaption{{padding-top:8px;font-size:13px}}code{{display:block;color:#8B8D93;font-size:11px}}</style><main><h1>{html.escape(heading)}</h1>{cards}</main>', encoding='utf-8')


def fresh(out: Path) -> Path:
    if out.exists():
        shutil.rmtree(out)
    out.mkdir(parents=True)
    return out


def app(shots: Path, out: Path) -> int:
    """The app next to the design. A name without a board is an error; how close the two are is for eyes."""
    now, cards, wrong = Version(None), '', []
    canvas = now.json(CANVAS)
    files = sorted(shots.glob('*.png'))
    fresh(out)
    for file in files:
        if file.stem not in now.pictures:
            wrong.append(f'{file.name}: no board has this name')
            continue
        (out / f'{file.stem}.design.png').write_bytes(now.read(now.pictures[file.stem]))
        (out / f'{file.stem}.app.png').write_bytes(file.read_bytes())
        cards += figure(file.stem, title(canvas, canvas['boards'][file.stem + '.dc.html']), f'{file.stem}.design.png', f'{file.stem}.app.png')
    write_page(out, 'Design left, app right', cards)
    print('\n'.join([f'{len(files) - len(wrong)} screens: {out / "index.html"}', *(f'✗ {w}' for w in wrong)]))
    return 1 if wrong or not files else 0


def main() -> int:
    parser = argparse.ArgumentParser(description=(__doc__ or '').split('\n\n')[0])
    parser.add_argument('versions', nargs='?', help='FROM, or FROM..TO')
    parser.add_argument('--app', type=Path, metavar='DIR', help='screenshots of the app, <board>.png')
    parser.add_argument('--out', type=Path, default=ROOT / 'build/ue-diff', help='where the pictures go')
    args = parser.parse_args()
    if args.app:
        return app(args.app, args.out)
    if not args.versions:
        parser.error('say which version: the commit of a design PR, or --app DIR')
    first, _, last = args.versions.partition('..')
    old, new = Version(first), Version(last or None)

    print(f'# Design changes, {first} to {last or "now"}\n')
    a, b = flat(old.json(SPEC)), flat(new.json(SPEC))
    values = [(k, a.get(k), b.get(k)) for k in dict.fromkeys([*a, *b]) if a.get(k) != b.get(k)]
    if a and values:
        print('## Values\n\nThey take effect by themselves once `python3 scripts/render-ue-spec.py` has run.\n\n| Value | Was | Is |\n|---|---|---|')
        for key, was, now in values:
            print(f'| `{key}` | {only(was, now) if was is not None else "–"} | {only(now, was) if now is not None else "gone"} |')
        print()
    elif not a:
        print(f'`{SPEC}` is new: every value in `docs/ue/STANDARD.md` counts.\n')

    canvas = new.json(CANVAS)
    shown = {name[:-8]: title(canvas, board) for name, board in canvas.get('boards', {}).items()}
    sys.path.insert(0, str(ROOT / 'docs/ue/source/generator'))
    sys.dont_write_bytecode = True
    from v2spec import RETIRED

    fresh(args.out)
    rows: list[tuple[str, float, str]] = []
    for name in sorted(set(old.pictures) | set(new.pictures)):
        was, now = (v.read(v.pictures[name]) if name in v.pictures else b'' for v in (old, new))
        if was == now:
            continue
        share = moved(was, now) if was and now else 100.0
        if was and now and share < SAME:
            continue
        rows.append(('Gone' if not now else 'New' if not was else 'Changed', share, name))
        for tag, data in (('before', was), ('after', now)):
            if data:
                (args.out / f'{name}.{tag}.png').write_bytes(data)
    cards = ''
    for kind in ('New', 'Changed', 'Gone'):
        here = sorted((r for r in rows if r[0] == kind), key=lambda r: (-r[1], r[2]))
        if not here:
            continue
        print(f'## {kind}: {len(here)} boards\n\n| Board | What it shows | {"Now" if kind == "Gone" else "Of the picture"} |\n|---|---|---|')
        cards += f'<h2>{kind} · {len(here)}</h2>'
        for _, share, name in here:
            what, now = shown.get(name, ''), RETIRED.get(name) or RETIRED.get(name.removesuffix('-light'))
            print(f'| `{name}` | {what} | {(f"`{now}`" if now else "–") if kind == "Gone" else "new" if kind == "New" else f"{share:.1f}%" if share < 100 else "redrawn"} |')
            cards += figure(name, what, *(p for p in (f'{name}.before.png', f'{name}.after.png') if (args.out / p).exists()))
        print()
    write_page(args.out, f'{first} → {last or "now"} · before left, after right', cards)
    print(f'Side by side: {args.out / "index.html"}', file=sys.stderr)
    return 0


if __name__ == '__main__':
    raise SystemExit(main())
