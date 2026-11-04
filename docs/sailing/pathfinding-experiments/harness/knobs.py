"""Makes the smoothing tree's SailingCourse limits and SailingSearch's turn cost settable, for ablation/."""
import re, sys
d = sys.argv[1] + '/'
p = d + 'SailingCourse.java'; s = open(p).read()
for k in ['LOOKAHEAD', 'MISSES', 'ATTEMPTS', 'PASSES', 'MAX_LEG_TURN']:
    s = s.replace('static final int ' + k + ' ', 'static int ' + k + ' ')
s = s.replace('	private static final int HEADINGS = 16;', '	private static final int HEADINGS = 16;\n	static boolean REORDER = true, DECOMPOSE = true;')
s = s.replace('if (distinct <= 2)', 'if (REORDER && distinct <= 2)')
s = s.replace('		for (int p = 0; p < moves.size(); p++)\n		{\n			final int px', '		for (int p = 0; DECOMPOSE && p < moves.size(); p++)\n		{\n			final int px')
open(p, 'w').write(s)
p = d + 'SailingSearch.java'; s = open(p).read()
s = re.sub(r'private static final int SAILING_COST_PER_TURN = \d+;', 'static int SAILING_COST_PER_TURN = 1; static boolean TURN_STEPS = false;', s)
s = s.replace('return heading >= 0 && heading != moves.heading(move) ? SAILING_COST_PER_TURN : 0;',
    'return heading < 0 ? 0 : TURN_STEPS ? SAILING_COST_PER_TURN * SailingCourse.turnSteps(heading, moves.heading(move)) : heading != moves.heading(move) ? SAILING_COST_PER_TURN : 0;')
open(p, 'w').write(s)
p = d + 'SailingPathfinder.java'; s = open(p).read()
s = s.replace('	static final double TURN_PENALTY_TICKS = 0.5;', '	static final double TURN_PENALTY_TICKS = 0.5;\n	static boolean STRAIGHTEN = true;')
s = s.replace('finalPath = cancelled ? graph.getPathSteps(lastNode) : straightenedPath(lastNode, cost);',
    'finalPath = cancelled || !STRAIGHTEN ? graph.getPathSteps(lastNode) : straightenedPath(lastNode, cost);')
open(p, 'w').write(s)
