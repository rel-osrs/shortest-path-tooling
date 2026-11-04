#!/usr/bin/env python3
"""Standalone compile set for mpickering/sailing-transports' at-sea search (SailingSolver over a SeaField estimate,
SailingWaters' bodies of water), as SailingSeaEnds runs a direct link. Copies the sailing core, stubs the rest.
Usage: build_shim.py <checkout> <runelite-api java dir> <out>"""
import os, re, sys, shutil

sp, rl, out = sys.argv[1], sys.argv[2], sys.argv[3]
S = os.path.join(sp, 'src/main/java/shortestpath')
shutil.rmtree(out, ignore_errors=True)


def write(rel, text):
    p = os.path.join(out, rel)
    os.makedirs(os.path.dirname(p), exist_ok=True)
    open(p, 'w').write(text)


def strip_methods(src, bad):
    lines = src.split('\n'); res = []; i = 0
    while i < len(lines):
        line = lines[i]
        if re.search(bad, line) and re.match(r'\s*(public|private|protected|static)', line) and '(' in line:
            while res and (res[-1].strip().startswith(('*', '/**', '/*', '//', '@'))):
                res.pop()
            depth = 0; started = False
            while i < len(lines):
                depth += lines[i].count('{') - lines[i].count('}')
                if '{' in lines[i]:
                    started = True
                i += 1
                if started and depth == 0:
                    break
            continue
        res.append(line); i += 1
    return '\n'.join(res)


def copy(rel, f=None):
    src = open(os.path.join(S, rel)).read()
    write('shortestpath/' + rel, f(src) if f else src)


SAIL = ['SailingSolver', 'SailingQuery', 'SailingSearch', 'SailingMoves', 'BoatHull', 'Tiles', 'SailingLeg',
        'SailingWaters', 'SeaTargets', 'SeaField', 'SeaGrid', 'HullSea', 'TileLayer', 'SailingVessel']
for rel in ['PrimitiveIntList.java', 'PrimitiveIntHashMap.java', 'pathfinder/SplitFlagMap.java', 'pathfinder/NodeGraph.java',
            'pathfinder/IntMinHeap.java', 'pathfinder/IntDeque.java', 'pathfinder/BankVisitState.java', 'pathfinder/AbstractNodeKind.java', 'pathfinder/PathStep.java', 'pathfinder/Traversal.java',
            'pathfinder/astar/CostArithmetic.java', 'sailing/BoatSpeed.java', 'sailing/SeaArea.java',
            'sailing/SailingBoat.java'] + ['pathfinder/sailing/%s.java' % n for n in SAIL]:
    copy(rel)
copy('WorldPointUtil.java', lambda s: '\n'.join(l for l in strip_methods(s, r'\b(WorldPoint|WorldArea|Client|LocalPoint|WorldEntity|Player|WorldView)\b').split('\n')
    if not (l.startswith('import') and re.search(r'net\.runelite\.api\.(Client|Player|WorldEntity|WorldView|coords)', l))))
copy('pathfinder/CollisionMap.java', lambda s: strip_methods(s, r'PathfinderConfig|TransportAvailability'))
write('shortestpath/pathfinder/astar/SeaEnds.java', '''package shortestpath.pathfinder.astar;
public interface SeaEnds { int NO_LINK = CostArithmetic.INF; }
''')
copy('pathfinder/sailing/SailingMooring.java')
write('net/runelite/api/Quest.java', '''package net.runelite.api;
public enum Quest { ; public String getName() { return ""; } }
''')
write('shortestpath/requirement/model/DestinationRequirements.java', '''package shortestpath.requirement.model;
public final class DestinationRequirements { public static final DestinationRequirements EMPTY = new DestinationRequirements(); }
''')
write('shortestpath/transport/TransportType.java', 'package shortestpath.transport;\npublic enum TransportType { SAILING_RAFT, SAILING_SKIFF, SAILING_SLOOP }\n')
write('shortestpath/transport/Transport.java', 'package shortestpath.transport;\npublic class Transport {}\n')
write('shortestpath/transport/ResourceLoader.java', '''package shortestpath.transport;
import java.io.InputStream;
public class ResourceLoader { public static InputStream collisionMap() { return ResourceLoader.class.getResourceAsStream("/collision-map.zip"); } }
''')
write('shortestpath/Util.java', '''package shortestpath;
import java.io.*;
public class Util { public static byte[] readAllBytes(InputStream in) throws IOException { return in.readAllBytes(); } }
''')
write('net/runelite/api/Constants.java', open(os.path.join(rl, 'net/runelite/api/Constants.java')).read())
write('net/runelite/api/Perspective.java', """package net.runelite.api;
public class Perspective {
    public static final double UNIT = 0.0030679615d;
    public static final int LOCAL_COORD_BITS = 7;
    public static final int LOCAL_TILE_SIZE = 1 << LOCAL_COORD_BITS;
    public static final int[] SINE = new int[2048];
    public static final int[] COSINE = new int[2048];
    static { for (int i = 0; i < 2048; ++i) { SINE[i] = (int) (65536.0D * Math.sin(i * UNIT)); COSINE[i] = (int) (65536.0D * Math.cos(i * UNIT)); } }
}
""")
