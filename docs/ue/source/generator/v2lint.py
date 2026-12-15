"""Design lint for v2 boards: font sizes, radii, colors, button heights per platform."""
import re, os, sys, collections, json
P = sys.argv[1] if len(sys.argv) > 1 else '../canvas/project'
IOS_TYPE = {34, 28, 22, 20, 17, 16, 15, 13, 12, 11}
AND_TYPE = {57, 45, 36, 32, 28, 24, 22, 16, 14, 12, 11}
def plat(f):
    if f.startswith('v2-ios-'): return 'ios'
    if f.startswith('v2-and-'): return 'and'
    if f.startswith('v2-watch-'): return 'watch'
    return 'sys'
fs = collections.defaultdict(collections.Counter)
rad = collections.defaultdict(collections.Counter)
hexes = collections.defaultdict(collections.Counter)
where = collections.defaultdict(set)
for f in sorted(os.listdir(P)):
    if not (f.startswith('v2-') and f.endswith('.dc.html')) or f.startswith('v2-motion'):
        continue
    s = open(os.path.join(P, f)).read()
    pl = plat(f)
    for m in re.finditer(r'font-size:\s*([\d.]+)px', s):
        v = float(m.group(1)); fs[pl][v] += 1; where[(pl, v)].add(f)
    for m in re.finditer(r'border-radius:\s*([\d.]+)px', s):
        rad[pl][float(m.group(1))] += 1
    for m in re.finditer(r'#[0-9A-Fa-f]{6}\b', s):
        hexes[pl][m.group(0).upper()] += 1
for pl in ('ios', 'and'):
    allowed = IOS_TYPE if pl == 'ios' else AND_TYPE
    off = {k: v for k, v in fs[pl].items() if k not in allowed}
    print(pl, 'font sizes', dict(sorted(fs[pl].items())))
    print(pl, 'OFF-SCALE', dict(sorted(off.items())))
    print(pl, 'radii', dict(sorted(rad[pl].items())))
    print(pl, 'hex', len(hexes[pl]), hexes[pl].most_common(40))
