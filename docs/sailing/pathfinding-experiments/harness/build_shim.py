#!/usr/bin/env python3
"""Builds a standalone compile set for the sailing search: copies of the plugin's sailing and pathfinder
classes it needs, with methods that pull in the RuneLite client/PathfinderConfig stripped, plus stubs.
Usage: build_shim.py <shortest-path checkout> <runelite-api java dir> <out dir>"""
import os, re, sys, shutil

sp, rl, out = sys.argv[1], sys.argv[2], sys.argv[3]
S = os.path.join(sp, 'src/main/java/shortestpath')
shutil.rmtree(out, ignore_errors=True)


def write(rel, text):
    p = os.path.join(out, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    with open(p, 'w') as f:
        f.write(text)


def strip_methods(src, bad):
    """Removes members whose declaration line matches regex `bad` (declaration through its closing brace),
    including the javadoc/comment block right above."""
    lines = src.split('\n')
    res = []
    i = 0
    while i < len(lines):
        line = lines[i]
        if re.search(bad, line) and re.match(r'\s*(public|private|protected|static)', line) and '(' in line:
            # drop preceding comment block
            while res and (res[-1].strip().startswith(('*', '/**', '/*', '//')) or res[-1].strip().startswith('@')):
                res.pop()
            depth = 0
            started = False
            while i < len(lines):
                depth += lines[i].count('{') - lines[i].count('}')
                if '{' in lines[i]:
                    started = True
                i += 1
                if started and depth == 0:
                    break
            continue
        res.append(line)
        i += 1
    return '\n'.join(res)


def drop_imports(src, pattern):
    return '\n'.join(l for l in src.split('\n') if not (l.startswith('import') and re.search(pattern, l)))


def copy(rel, transform=None):
    with open(os.path.join(S, rel)) as f:
        src = f.read()
    if transform:
        src = transform(src)
    write('shortestpath/' + rel, src)


# Plain copies
for rel in ['PrimitiveIntList.java', 'pathfinder/SplitFlagMap.java', 'pathfinder/NodeGraph.java',
            'pathfinder/VisitedTiles.java', 'pathfinder/IntMinHeap.java', 'pathfinder/IntDeque.java',
            'pathfinder/BankVisitState.java', 'pathfinder/PathStep.java', 'pathfinder/AbstractNodeKind.java', 'pathfinder/OrdinalDirection.java']:
    copy(rel)
for name in os.listdir(os.path.join(S, 'pathfinder/sailing')):
    if name != 'SailingPathfinder.java':
        copy('pathfinder/sailing/' + name)

copy('WorldPointUtil.java', lambda s: drop_imports(
    strip_methods(s, r'\b(WorldPoint|WorldArea|Client|LocalPoint|WorldEntity|Player|WorldView)\b'),
    r'net\.runelite\.api\.(Client|Player|WorldEntity|WorldView|coords)'))
copy('pathfinder/CollisionMap.java', lambda s: strip_methods(s, r'PathfinderConfig|TransportAvailability'))

write('shortestpath/transport/Transport.java', 'package shortestpath.transport;\npublic class Transport {}\n')
write('shortestpath/transport/ResourceLoader.java', '''package shortestpath.transport;
import java.io.InputStream;
public class ResourceLoader {
    public static InputStream collisionMap() { return ResourceLoader.class.getResourceAsStream("/collision-map.zip"); }
}
''')
write('shortestpath/Util.java', '''package shortestpath;
import java.io.*;
public class Util { public static byte[] readAllBytes(InputStream in) throws IOException { return in.readAllBytes(); } }
''')
with open(os.path.join(rl, 'net/runelite/api/Constants.java')) as f:
    write('net/runelite/api/Constants.java', f.read())

# Perspective: only the constants and trig tables the sailing classes use (same formula as RuneLite's)
write('net/runelite/api/Perspective.java', """package net.runelite.api;
public class Perspective {
    public static final double UNIT = 0.0030679615d;
    public static final int LOCAL_COORD_BITS = 7;
    public static final int LOCAL_TILE_SIZE = 1 << LOCAL_COORD_BITS;
    public static final int[] SINE = new int[2048];
    public static final int[] COSINE = new int[2048];
    static {
        for (int i = 0; i < 2048; ++i) {
            SINE[i] = (int) (65536.0D * Math.sin((double) i * UNIT));
            COSINE[i] = (int) (65536.0D * Math.cos((double) i * UNIT));
        }
    }
}
""")

# The real SailingPathfinder, with the pieces of the plugin around it as copies or stubs
for rel in ['pathfinder/sailing/SailingPathfinder.java', 'pathfinder/ActiveSearch.java', 'pathfinder/SearchDeadline.java',
            'pathfinder/PathfinderResult.java', 'pathfinder/PathfinderStats.java', 'pathfinder/PathTerminationReason.java',
            'pathfinder/TargetGoals.java']:
    copy(rel)
write('shortestpath/pathfinder/PathfinderConfig.java', '''package shortestpath.pathfinder;
import shortestpath.leagues.LeagueModeState;
/** Harness stand-in: the collision map and the settings a sailing search reads. */
public class PathfinderConfig {
    private final CollisionMap map;
    public long cutoffMillis = 5000;
    public PathfinderConfig(CollisionMap map) { this.map = map; }
    public CollisionMap getMap() { return map; }
    public long getCalculationCutoffMillis() { return cutoffMillis; }
    public int getUnreachableTargetDistance() { return 10; }
    public boolean isCollisionAwareBlockedTargets() { return true; }
    public int getBankVisitCost() { return 0; }
    public LeagueModeState getLeagueModeState() { return new LeagueModeState(); }
    public boolean isTransportDestination(int packed) { return false; }
    public boolean avoidWilderness(int a, int b, boolean t) { return false; }
    public boolean avoidBlockedRegion(int a, int b, boolean t) { return false; }
}
''')
write('shortestpath/leagues/LeagueModeState.java', '''package shortestpath.leagues;
public class LeagueModeState {
    public boolean isSeasonal() { return false; }
    public boolean isInBlockedRegion(int packed) { return false; }
}
''')
write('shortestpath/pathfinder/WildernessChecker.java', '''package shortestpath.pathfinder;
import java.util.Set;
public class WildernessChecker {
    public static boolean isInWilderness(Set<Integer> points) { return false; }
    public static boolean isInWilderness(int packed) { return false; }
    public static boolean isInLevel20Wilderness(int packed) { return false; }
    public static boolean isInLevel30Wilderness(int packed) { return false; }
}
''')
write('shortestpath/pathfinder/Targets.java', '''package shortestpath.pathfinder;
import java.util.*;
public final class Targets {
    private final Set<Integer> points;
    private Targets(Set<Integer> points) { this.points = points; }
    public static Targets at(Collection<Integer> points) { return new Targets(new LinkedHashSet<>(points)); }
    public Set<Integer> points() { return points; }
    public boolean isEmpty() { return points.isEmpty(); }
}
''')
write('shortestpath/pathfinder/Arrival.java', 'package shortestpath.pathfinder;\npublic class Arrival {}\n')
