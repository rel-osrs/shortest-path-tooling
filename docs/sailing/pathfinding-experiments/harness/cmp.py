import json,sys
sys.argv=sys.argv; a=json.load(open(sys.argv[1])); b=json.load(open(sys.argv[2]))
print(f"{'route':38} {'boat':5} {'spd':3} | {'ms':>7} {'ms':>7} | {'nodes':>7} {'nodes':>7} | {'legs':>4} {'legs':>4} | {'tiles':>6} {'tiles':>6}")
for x,y in zip(a,b):
    assert x['route']==y['route'] and x['boat']==y['boat'] and x['speed']==y['speed']
    print(f"{x['route'][:38]:38} {x['boat']:5} {x['speed']:3} | {x['ms']:7.1f} {y['ms']:7.1f} | {x['nodes']:7d} {y['nodes']:7d} | {x['legs']:4d} {y['legs']:4d} | {x['tiles']:6.0f} {y['tiles']:6.0f}" + ("" if x['reached']==y['reached'] else f"  REACHED {x['reached']}->{y['reached']}"))
