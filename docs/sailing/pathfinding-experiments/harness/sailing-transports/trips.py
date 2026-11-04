import json, sys
rows = json.load(open(sys.argv[1]))
trips = {}
for r in rows:
    trips.setdefault((r['start'], r['target'], r['boat'], r['fleet']), {})[r['mode']] = r
modes = ['FIELD', 'GRID', 'LINE']
bad = [k for k, t in trips.items() if len({t[m]['cost'] for m in modes}) > 1]
print('trips', len(trips), 'with a route', sum(1 for t in trips.values() if t['FIELD']['cost'] >= 0), 'cost mismatches', len(bad), bad[:3])
def agg(name, sel):
    ks = [k for k in trips if sel(k) and trips[k]['FIELD']['cost'] >= 0]
    print(f"\n{name}: {len(ks)} trips")
    for m in modes:
        t = [trips[k][m] for k in ks]
        print(f"  {m:5} total {sum(x['ms'] for x in t)/1000:6.2f} s  worst {max(x['ms'] for x in t):6.0f} ms  guide {sum(x['guideMs'] for x in t)/1000:5.2f} s"
              f"  legs searched {sum(x['searched'] for x in t):4d}  legs considered {sum(x['refined'] for x in t):4d}  offered {sum(x['offered'] for x in t):5d}  nodes {sum(x['nodes'] for x in t)/1e6:6.2f}M")
    saved = [k for k in ks if trips[k]['FIELD']['searched'] < trips[k]['GRID']['searched']]
    worse = [k for k in ks if trips[k]['FIELD']['searched'] > trips[k]['GRID']['searched']]
    fast = sum(1 for k in ks if trips[k]['FIELD']['ms'] < min(trips[k]['GRID']['ms'], trips[k]['LINE']['ms']))
    print(f"  field searched fewer legs than grid on {len(saved)} trips (more on {len(worse)}); field fastest of the three on {fast}")
    if saved:
        print(f"    on those {len(saved)}: " + ' '.join(f"{m} {sum(trips[k][m]['ms'] for k in saved)/1000:.2f} s" for m in modes))
agg('all', lambda k: True)
agg('walking from a town', lambda k: k[0] != 'Teleport anywhere')
agg('teleport anywhere', lambda k: k[0] == 'Teleport anywhere')
agg('one boat + shipwrights', lambda k: k[3] == 'shipwright')
agg('a boat at every mooring', lambda k: k[3] == 'everywhere')
