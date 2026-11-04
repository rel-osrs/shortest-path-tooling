import json, math, sys, glob, os
H2 = sys.argv[1]
def runs(path):
    r = []
    for a, b in zip(path, path[1:]):
        ang = round(math.degrees(math.atan2(b[1]-a[1], b[0]-a[0])))
        if r and r[-1][0] == ang: r[-1][1] += 1
        else: r.append([ang, 1])
    return r
cfgs = [('0', 'none (his branch)'), ('1', 'tie-break only'), ('256', '1/4 tick a turn'), ('512', '1/2 tick a turn'), ('1024', '1 tick a turn'), ('2048', '2 ticks a turn')]
data = {}
for p, _ in cfgs:
    data[p] = [{(r['route'], r['boat'], r['speed']): r for r in json.load(open(f'{H2}/T-{p}-{i}.json')) if not r['route'].startswith('Reversed')} for i in (1, 2)]
keys = [k for k in data['0'][0] if all(data[p][0][k]['reached'] for p, _ in cfgs)]
print(len(keys), 'routes reached under every setting')
base = data['0'][0]
for speed in (None, 1.5, 3.0):
    ks = [k for k in keys if speed is None or k[2] == speed]
    print(f"\n{'all' if speed is None else f'{speed} tiles a tick'} ({len(ks)} routes)")
    print(f"  {'turn charge':20} {'legs':>5} {'zigzags':>7} {'1-move':>6} {'ticks':>6} {'tiles':>6} {'time, two rounds':>17} {'worst':>11} {'nodes':>7}")
    for p, name in cfgs:
        d = data[p][0]; L = Z = S = 0; T = 0; tk = 0
        for k in ks:
            ru = runs(d[k]['path']); L += len(ru); S += sum(1 for x in ru[1:-1] if x[1] == 1)
            Z += sum(1 for i in range(len(ru)-2) if ru[i][0] == ru[i+2][0]); T += d[k]['tiles']; tk += d[k]['ticks']
        ms = [sum(data[p][i][k]['ms'] for k in ks) for i in (0, 1)]; mx = [max(data[p][i][k]['ms'] for k in ks) for i in (0, 1)]
        n = sum(d[k]['nodes'] for k in ks)
        print(f"  {name:20} {L:5d} {Z:7d} {S:6d} {tk:6d} {T:6.0f} {min(ms)/1000:7.2f}-{max(ms)/1000:.2f} s {min(mx):5.0f}-{max(mx):.0f} {n/1e6:6.2f}M")
same = sum(1 for k in keys if data['1'][0][k]['ticks'] == base[k]['ticks'])
print(f"\ntie-break: {same} of {len(keys)} routes take exactly the same ticks as the branch")
