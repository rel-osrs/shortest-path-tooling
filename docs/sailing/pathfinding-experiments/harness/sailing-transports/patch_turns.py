#!/usr/bin/env python3
"""Adds a turn charge to a shim copy of sailing-transports' SailingSearch/SailingSolver, for measuring only.

Costs are scaled by -DturnScale=K (ticks * K) and each change of heading adds -DturnPenalty=P. K=1, P=0 is the
branch unchanged; K=1024, P=1 breaks ties between equally quick routes toward fewer turns without changing any route's
ticks; P=K/2 charges half a tick a turn, and so on. The solver's API stays in ticks: sources, frontier, bounds and leg
costs are converted at the edges. Usage: patch_turns.py <shim dir>"""
import os, sys

d = os.path.join(sys.argv[1], 'shortestpath/pathfinder/sailing')


def patch(name, pairs):
    p = os.path.join(d, name)
    s = open(p).read()
    for old, new in pairs:
        if s.count(old) != 1:
            raise SystemExit('%s: expected one %r, found %d' % (name, old, s.count(old)))
        s = s.replace(old, new)
    open(p, 'w').write(s)


open(os.path.join(d, 'TurnCost.java'), 'w').write('''package shortestpath.pathfinder.sailing;

/** The turn charge knobs (see patch_turns.py). */
public final class TurnCost
{
	public static final int K = Integer.getInteger("turnScale", 1);
	public static final int P = Integer.getInteger("turnPenalty", 0);
}
''')

patch('SailingSearch.java', [
    ('''		int costSoFar = graph.cost(node);
		int from = WorldPointUtil.packWorldPoint(x, y, z);''',
     '''		int costSoFar = graph.cost(node);
		int from = WorldPointUtil.packWorldPoint(x, y, z);
		int heading = arrivalHeading(graph, node);'''),
    ('''			int cost = moves.ticks(i);
''',
     '''			int cost = moves.ticks(i) * TurnCost.K + (heading >= 0 && moves.heading(i) != heading ? TurnCost.P : 0);
'''),
    ('''		return estimate.applyAsInt(tile);''',
     '''		int ticks = estimate.applyAsInt(tile);
		return ticks == NO_ROUTE ? NO_ROUTE : ticks * TurnCost.K;'''),
])

patch('SailingSolver.java', [
    # Sources in ticks
    ('''		int node = graph.createWeightedTile(tile, NodeGraph.NO_NODE, cost, estimate, BankVisitState.CARRIED, -1);
		pending.add(node);''',
     '''		cost *= TurnCost.K;
		int node = graph.createWeightedTile(tile, NodeGraph.NO_NODE, cost, estimate, BankVisitState.CARRIED, -1);
		pending.add(node);'''),
    # The frontier in ticks
    ('''		return head == NodeGraph.NO_NODE ? EXHAUSTED : graph.compareCost(head);''',
     '''		return head == NodeGraph.NO_NODE ? EXHAUSTED : graph.compareCost(head) / TurnCost.K;'''),
    # Re-estimates in the scaled units the queue holds
    ('''				int estimate = query.estimate().applyAsInt(packed);''',
     '''				int estimate = sailing.estimate(packed);'''),
    # Leg costs and node costs in ticks
    ('''			costs[i] = graph.cost(at);''', '''			costs[i] = graph.cost(at) / TurnCost.K;'''),
    ('''	public int cost(int node)
	{
		return graph.cost(node);''', '''	public int cost(int node)
	{
		return graph.cost(node) / TurnCost.K;'''),
])
print('patched', d)
