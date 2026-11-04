import json,sys,math
def runs(path):
    r=[]; prev=None
    for a,b in zip(path,path[1:]):
        d=(b[0]-a[0],b[1]-a[1]); ang=round(math.degrees(math.atan2(d[1],d[0])))
        if r and r[-1][0]==ang: r[-1][1]+=1
        else: r.append([ang,1])
    return r
for f in sys.argv[1:]:
    data=json.load(open(f)); tot=0; single=0; legs=0; zig=0
    for row in data:
        if not row['reached']: continue
        r=runs(row['path']); legs+=len(r)
        single+=sum(1 for x in r[1:-1] if x[1]==1)
        # zigzag: A,B,A pattern
        zig+=sum(1 for i in range(len(r)-2) if r[i][0]==r[i+2][0])
    print(f, 'legs',legs,'single-move inner legs',single,'A-B-A zigzags',zig)
