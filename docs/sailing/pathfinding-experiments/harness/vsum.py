import json,sys
d=json.load(open(sys.argv[1]))
base={(r['route'],r['boat'],r['speed']):r for r in d if r['variant']=='astar'}
vs=[]
for r in d:
    if r['variant'] not in vs: vs.append(r['variant'])
print(f"{'variant':8} {'warm tot':>9} {'warm max':>9} {'cold tot':>9} {'cold max':>9} {'reach tot':>9} {'reach max':>9} {'unr max':>8} {'fallbk':>6} {'reachΔ':>6} {'tilesΔ%':>8} {'legs':>6}")
for v in vs:
    rows=[r for r in d if r['variant']==v]
    re=[r for r in rows if base[(r['route'],r['boat'],r['speed'])]['reached']]
    un=[r for r in rows if not base[(r['route'],r['boat'],r['speed'])]['reached']]
    dreach=sum(1 for r in rows if r['reached']!=base[(r['route'],r['boat'],r['speed'])]['reached'])
    bt=sum(base[(r['route'],r['boat'],r['speed'])]['tiles'] for r in re); t=sum(r['tiles'] for r in re)
    print(f"{v:8} {sum(r['warm'] for r in rows):9.0f} {max(r['warm'] for r in rows):9.0f} {sum(r['cold'] for r in rows):9.0f} {max(r['cold'] for r in rows):9.0f} {sum(r['warm'] for r in re):9.0f} {max(r['warm'] for r in re):9.0f} {max(r['warm'] for r in un):8.0f} {sum(r['fallback'] for r in rows):6d} {dreach:6d} {100*(t-bt)/bt:8.2f} {sum(r['legs'] for r in re):6d}")
