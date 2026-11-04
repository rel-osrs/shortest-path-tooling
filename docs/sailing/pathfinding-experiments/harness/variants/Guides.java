package shortestpath.pathfinder.sailing;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.PriorityQueue;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * Experimental guides for the sailing search: a coarse abstraction finds a rough route, which becomes a corridor of
 * 8x8 cells that the exact search (SailingSearch.corridor) is kept to. Plane 0 only.
 */
final class Guides
{
	// ---------------- Free: tiles where a boat of radius r can sit (approximate) ----------------
	static final class Free
	{
		final CollisionMap map;
		final int r;
		final BoatHull rows = BoatHull.fromBounds(0, 0, 128, 128, 0, 0);
		final SplitFlagMap.RegionExtent e = SplitFlagMap.getRegionExtents();
		final long[][] cache = new long[(e.getWidth() + 1) * (e.getHeight() + 1)][];
		int built;

		Free(CollisionMap map, int r)
		{
			this.map = map;
			this.r = r;
		}

		boolean free(int x, int y)
		{
			int rx = (x >> 6) - e.getMinX(), ry = (y >> 6) - e.getMinY();
			if (rx < 0 || ry < 0 || rx > e.getWidth() || ry > e.getHeight())
			{
				return false;
			}
			int i = rx + ry * (e.getWidth() + 1);
			long[] f = cache[i];
			if (f == null)
			{
				f = cache[i] = build(x >> 6, y >> 6);
				built++;
			}
			return (f[y & 63] >>> (x & 63) & 1) != 0;
		}

		private long blk(int rx, int ry, int y)
		{
			if (y < 0)
			{
				ry--;
				y += 64;
			}
			else if (y > 63)
			{
				ry++;
				y -= 64;
			}
			long[] b = rows.regionRows(map, rx, ry, 0);
			return b == null ? -1L : b[y];
		}

		private long vert(int rx, int ry, int y)
		{
			return blk(rx, ry, y - 1) | blk(rx, ry, y) | blk(rx, ry, y + 1);
		}

		private long[] build(int rx, int ry)
		{
			long[] f = new long[64];
			for (int y = 0; y < 64; y++)
			{
				if (r <= 1)
				{
					f[y] = ~blk(rx, ry, y);
				}
				else
				{
					long v = vert(rx, ry, y);
					f[y] = ~(v | v << 1 | v >>> 1 | vert(rx - 1, ry, y) >>> 63 | vert(rx + 1, ry, y) << 63);
				}
			}
			return f;
		}
	}

	// ---------------- Grid: the free map seen at spacing s ----------------
	static final class Grid
	{
		final Free free;
		final int s;

		Grid(Free free, int s)
		{
			this.free = free;
			this.s = s;
		}

		boolean free(int i, int j)
		{
			return free.free(i * s, j * s);
		}

		// Whether every tile the straight line between tile centres passes is free, both ways round an exact corner (as
		// SailingSearch.canSailLine steps it)
		boolean line(int x0, int y0, int x1, int y1)
		{
			final int nx = Math.abs(x1 - x0), ny = Math.abs(y1 - y0), sx = Integer.signum(x1 - x0), sy = Integer.signum(y1 - y0);
			int cx = x0, cy = y0, ix = 0, iy = 0;
			if (!free.free(cx, cy))
			{
				return false;
			}
			while (ix < nx || iy < ny)
			{
				long decision = (long) (1 + 2 * ix) * ny - (long) (1 + 2 * iy) * nx;
				if (decision == 0)
				{
					if (!free.free(cx + sx, cy) || !free.free(cx, cy + sy))
					{
						return false;
					}
					cx += sx;
					cy += sy;
					ix++;
					iy++;
				}
				else if (decision < 0)
				{
					cx += sx;
					ix++;
				}
				else
				{
					cy += sy;
					iy++;
				}
				if (!free.free(cx, cy))
				{
					return false;
				}
			}
			return true;
		}

		boolean link(int i, int j, int di, int dj)
		{
			return free(i + di, j + dj) && line(i * s, j * s, (i + di) * s, (j + dj) * s);
		}

		// The free grid cell nearest tile (x, y) within 2 cells with a free line to it (or any free cell, if loose)
		int[] snap(int x, int y, boolean loose)
		{
			int ci = Math.round((float) x / s), cj = Math.round((float) y / s);
			int[] best = null;
			double bestD = Double.MAX_VALUE;
			for (int di = -2; di <= 2; di++)
			{
				for (int dj = -2; dj <= 2; dj++)
				{
					int i = ci + di, j = cj + dj;
					double d = Math.hypot(i * s - x, j * s - y);
					if (d < bestD && free(i, j) && (loose || line(x, y, i * s, j * s)))
					{
						bestD = d;
						best = new int[]{i, j};
					}
				}
			}
			return best;
		}
	}

	static final int[] DI = {1, 2, 1, 1, 0, -1, -1, -2, -1, -2, -1, -1, 0, 1, 1, 2};
	static final int[] DJ = {0, 1, 1, 2, 1, 2, 1, 1, 0, -1, -1, -2, -1, -2, -1, -1};

	static long key(int i, int j)
	{
		return (long) i << 32 | (j & 0xFFFFFFFFL);
	}

	// ---------------- Coarse: A* over the waypoint grid, Best Path's 16 links ----------------
	/** The waypoint route from start to target, as tiles {x0, y0, x1, y1, ...}, or null. */
	static int[] coarse(Grid g, int sx, int sy, int tx, int ty, double goalReach, int[] stats)
	{
		int[] s0 = g.snap(sx, sy, true);
		if (s0 == null)
		{
			return null;
		}
		HashMap<Long, Double> cost = new HashMap<>();
		HashMap<Long, Long> parent = new HashMap<>();
		PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
		cost.put(key(s0[0], s0[1]), 0.0);
		open.add(new double[]{Math.hypot(s0[0] * g.s - tx, s0[1] * g.s - ty), s0[0], s0[1], 0});
		while (!open.isEmpty())
		{
			double[] n = open.poll();
			int i = (int) n[1], j = (int) n[2];
			long k = key(i, j);
			if (n[3] > cost.get(k))
			{
				continue;
			}
			if (++stats[0] > budget)
			{
				return null;
			}
			if (Math.hypot(i * g.s - tx, j * g.s - ty) <= goalReach)
			{
				ArrayList<int[]> pts = new ArrayList<>();
				pts.add(new int[]{tx, ty});
				for (Long p = k; p != null; p = parent.get(p))
				{
					pts.add(new int[]{(int) (p >> 32) * g.s, (int) (long) p * g.s});
				}
				pts.add(new int[]{sx, sy});
				int[] out = new int[pts.size() * 2];
				for (int q = 0; q < pts.size(); q++)
				{
					out[2 * q] = pts.get(pts.size() - 1 - q)[0];
					out[2 * q + 1] = pts.get(pts.size() - 1 - q)[1];
				}
				return out;
			}
			for (int d = 0; d < 16; d++)
			{
				int ni = i + DI[d], nj = j + DJ[d];
				long nk = key(ni, nj);
				double nc = n[3] + Math.hypot(DI[d], DJ[d]) * g.s;
				Double old = cost.get(nk);
				if ((old == null || nc < old) && g.link(i, j, DI[d], DJ[d]))
				{
					cost.put(nk, nc);
					parent.put(nk, k);
					open.add(new double[]{nc + Math.hypot(ni * g.s - tx, nj * g.s - ty), ni, nj, nc});
				}
			}
		}
		return null;
	}

	static int budget = 1 << 15;

	/**
	 * The cost left (length units) from each corridor cell to the target's, over the corridor's cells (16 directions,
	 * scaled down by the 3% the cell steps can overstate it, less margin tiles), for SailingSearch.field.
	 */
	static int[] field(BitSet cells, int tx, int ty, double margin)
	{
		int minX = Integer.MAX_VALUE, minY = Integer.MAX_VALUE, maxX = -1, maxY = -1;
		for (int c = cells.nextSetBit(0); c >= 0; c = cells.nextSetBit(c + 1))
		{
			minX = Math.min(minX, c & 1023);
			maxX = Math.max(maxX, c & 1023);
			minY = Math.min(minY, c >> 10);
			maxY = Math.max(maxY, c >> 10);
		}
		int w = maxX - minX + 1, h = maxY - minY + 1;
		int[] f = new int[3 + w * h];
		java.util.Arrays.fill(f, -1);
		f[0] = minX;
		f[1] = minY;
		f[2] = w;
		double[] dist = new double[w * h];
		java.util.Arrays.fill(dist, Double.MAX_VALUE);
		PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
		int t = ((ty >> 3) - minY) * w + (tx >> 3) - minX;
		if (t < 0 || t >= dist.length)
		{
			return null;
		}
		dist[t] = 0;
		open.add(new double[]{0, t});
		while (!open.isEmpty())
		{
			double[] n = open.poll();
			int c = (int) n[1];
			if (n[0] > dist[c])
			{
				continue;
			}
			f[3 + c] = (int) Math.max(0, (n[0] * 8 / 1.03 - margin) * 1000);
			for (int d = 0; d < 16; d++)
			{
				int x = c % w + DI[d], y = c / w + DJ[d];
				if (x >= 0 && y >= 0 && x < w && y < h && cells.get((y + minY) << 10 | (x + minX)))
				{
					double nd = n[0] + Math.hypot(DI[d], DJ[d]);
					if (nd < dist[y * w + x])
					{
						dist[y * w + x] = nd;
						open.add(new double[]{nd, y * w + x});
					}
				}
			}
		}
		return f;
	}

	/** Cells within w tiles of the route's segments. */
	static BitSet band(int[] pts, int w)
	{
		BitSet cells = new BitSet();
		for (int q = 0; q + 3 < pts.length; q += 2)
		{
			int x0 = pts[q], y0 = pts[q + 1], x1 = pts[q + 2], y1 = pts[q + 3];
			int n = Math.max(1, Math.max(Math.abs(x1 - x0), Math.abs(y1 - y0)) / 4);
			for (int k = 0; k <= n; k++)
			{
				mark(cells, x0 + (x1 - x0) * k / n, y0 + (y1 - y0) * k / n, w);
			}
		}
		return cells;
	}

	static void mark(BitSet cells, int x, int y, int w)
	{
		for (int cx = (x - w) >> 3; cx <= (x + w) >> 3; cx++)
		{
			for (int cy = (y - w) >> 3; cy <= (y + w) >> 3; cy++)
			{
				cells.set(SailingSearch.cell(cx << 3, cy << 3));
			}
		}
	}

	// ---------------- HPA*: clusters of k by k grid cells, entrances on their borders ----------------
	static final class Hpa
	{
		final Grid g;
		final int k;
		final HashMap<Long, Cluster> clusters = new HashMap<>();
		int built;

		Hpa(Grid g, int k)
		{
			this.g = g;
			this.k = k;
		}

		static final class Cluster
		{
			int ci, cj;
			// per local cell: component label (0 = not free)
			int[] comp;
			// entrance cells (grid coords) and their partner across the border
			List<int[]> entrances = new ArrayList<>();
			// intra-cluster costs between entrances: dist[a][b], -1 if not connected
			int[][] dist;
		}

		Cluster cluster(int ci, int cj)
		{
			long key = key(ci, cj);
			Cluster c = clusters.get(key);
			if (c != null)
			{
				return c;
			}
			built++;
			c = new Cluster();
			c.ci = ci;
			c.cj = cj;
			c.comp = new int[k * k];
			int label = 0;
			for (int a = 0; a < k * k; a++)
			{
				if (c.comp[a] == 0 && g.free(ci * k + a % k, cj * k + a / k))
				{
					label++;
					ArrayDeque<Integer> q = new ArrayDeque<>();
					q.add(a);
					c.comp[a] = label;
					while (!q.isEmpty())
					{
						int b = q.poll();
						for (int d = 0; d < 16; d += 2)
						{
							int li = b % k + Integer.signum(DI[d]), lj = b / k + Integer.signum(DJ[d]);
							if (li >= 0 && lj >= 0 && li < k && lj < k && c.comp[lj * k + li] == 0
								&& g.link(ci * k + b % k, cj * k + b / k, li - b % k, lj - b / k))
							{
								c.comp[lj * k + li] = label;
								q.add(lj * k + li);
							}
						}
					}
				}
			}
			// entrances: runs (at most 8 long) along each side where this cell and the neighbour's are free and linked
			for (int side = 0; side < 4; side++)
			{
				int di = side == 0 ? 1 : side == 1 ? -1 : 0, dj = side == 2 ? 1 : side == 3 ? -1 : 0;
				int run = 0;
				for (int t = 0; t <= k; t++)
				{
					int li = side == 0 ? k - 1 : side == 1 ? 0 : t, lj = side == 2 ? k - 1 : side == 3 ? 0 : t;
					boolean ok = t < k && c.comp[lj * k + li] != 0 && g.link(ci * k + li, cj * k + lj, di, dj);
					if (ok && run < 8)
					{
						run++;
						continue;
					}
					if (run > 0)
					{
						int m = t - 1 - run / 2;
						c.entrances.add(new int[]{ci * k + (side <= 1 ? li : m), cj * k + (side <= 1 ? m : lj), di, dj});
					}
					run = ok ? 1 : 0;
				}
			}
			int n = c.entrances.size();
			c.dist = new int[n][];
			for (int a = 0; a < n; a++)
			{
				c.dist[a] = bfs(c, c.entrances.get(a)[0], c.entrances.get(a)[1]);
			}
			clusters.put(key, c);
			return c;
		}

		// BFS (8 directions, unit steps) inside the cluster from grid cell (i, j): cost to each entrance, -1 if none
		int[] bfs(Cluster c, int i, int j)
		{
			int[] seen = new int[k * k];
			ArrayDeque<Integer> q = new ArrayDeque<>();
			int s = (j - c.cj * k) * k + (i - c.ci * k);
			seen[s] = 1;
			q.add(s);
			while (!q.isEmpty())
			{
				int b = q.poll();
				for (int d = 0; d < 16; d += 2)
				{
					int li = b % k + Integer.signum(DI[d]), lj = b / k + Integer.signum(DJ[d]);
					if (li >= 0 && lj >= 0 && li < k && lj < k && seen[lj * k + li] == 0 && c.comp[lj * k + li] != 0
						&& g.link(c.ci * k + b % k, c.cj * k + b / k, li - b % k, lj - b / k))
					{
						seen[lj * k + li] = seen[b] + 1;
						q.add(lj * k + li);
					}
				}
			}
			int[] out = new int[c.entrances.size()];
			for (int e = 0; e < out.length; e++)
			{
				int[] en = c.entrances.get(e);
				out[e] = seen[(en[1] - c.cj * k) * k + (en[0] - c.ci * k)] - 1;
			}
			return out;
		}

		/** The clusters a route from start to target passes, as cells for the exact search, or null if none. */
		BitSet route(int sx, int sy, int tx, int ty, int w, int[] stats)
		{
			int[] s0 = g.snap(sx, sy, true), t0 = g.snap(tx, ty, true);
			if (s0 == null || t0 == null)
			{
				return null;
			}
			int ks = k * g.s;
			Cluster sc = cluster(Math.floorDiv(s0[0], k), Math.floorDiv(s0[1], k));
			Cluster tc = cluster(Math.floorDiv(t0[0], k), Math.floorDiv(t0[1], k));
			int[] fromStart = bfs(sc, s0[0], s0[1]);
			int[] toTarget = bfs(tc, t0[0], t0[1]);
			// nodes: entrance cells, keyed by grid cell; value {cost, parent key}
			HashMap<Long, long[]> best = new HashMap<>();
			PriorityQueue<double[]> open = new PriorityQueue<>((a, b) -> Double.compare(a[0], b[0]));
			if (sc == tc)
			{
				if (sc.comp[(t0[1] - sc.cj * k) * k + t0[0] - sc.ci * k] == sc.comp[(s0[1] - sc.cj * k) * k + s0[0] - sc.ci * k])
				{
					BitSet cells = new BitSet();
					markCluster(cells, sc, ks);
					return cells;
				}
			}
			for (int e = 0; e < fromStart.length; e++)
			{
				if (fromStart[e] >= 0)
				{
					int[] en = sc.entrances.get(e);
					push(open, best, g.s, en[0], en[1], fromStart[e] * g.s, -1, tx, ty);
				}
			}
			long goal = -1;
			double goalCost = Double.MAX_VALUE;
			while (!open.isEmpty())
			{
				double[] n = open.poll();
				if (n[0] >= goalCost)
				{
					break;
				}
				int i = (int) n[1], j = (int) n[2];
				long key = key(i, j);
				if (n[3] > best.get(key)[0])
				{
					continue;
				}
				if (++stats[0] > budget)
				{
					return null;
				}
				Cluster c = cluster(Math.floorDiv(i, k), Math.floorDiv(j, k));
				int e = indexOf(c, i, j);
				if (c == tc && e >= 0 && toTarget[e] >= 0 && n[3] + toTarget[e] * g.s < goalCost)
				{
					goalCost = n[3] + toTarget[e] * g.s;
					goal = key;
				}
				if (e < 0)
				{
					continue;
				}
				int[] en = c.entrances.get(e);
				// across the border, then to the other cluster's entrances
				int pi = i + en[2], pj = j + en[3];
				Cluster pc = cluster(Math.floorDiv(pi, k), Math.floorDiv(pj, k));
				int pe = indexOf(pc, pi, pj);
				push(open, best, g.s, pi, pj, n[3] + g.s, key, tx, ty);
				for (int f = 0; f < c.dist[e].length; f++)
				{
					if (c.dist[e][f] > 0)
					{
						int[] fn = c.entrances.get(f);
						push(open, best, g.s, fn[0], fn[1], n[3] + c.dist[e][f] * g.s, key, tx, ty);
					}
				}
				if (pe < 0)
				{
					// the partner cell isn't an entrance of its own cluster (run split differently): reach its entrances
					int[] from = bfs(pc, pi, pj);
					for (int f = 0; f < from.length; f++)
					{
						if (from[f] >= 0)
						{
							int[] fn = pc.entrances.get(f);
							push(open, best, g.s, fn[0], fn[1], n[3] + g.s + from[f] * g.s, key, tx, ty);
						}
					}
				}
			}
			if (goal < 0)
			{
				return null;
			}
			BitSet cells = new BitSet();
			markCluster(cells, sc, ks);
			markCluster(cells, tc, ks);
			for (long p = goal; p != -1; p = best.get(p)[1])
			{
				int i = (int) (p >> 32), j = (int) p;
				markCluster(cells, cluster(Math.floorDiv(i, k), Math.floorDiv(j, k)), ks);
				mark(cells, i * g.s, j * g.s, w);
			}
			return cells;
		}

		static void push(PriorityQueue<double[]> open, HashMap<Long, long[]> best, int s, int i, int j, double cost,
			long parent, int tx, int ty)
		{
			long key = key(i, j);
			long[] old = best.get(key);
			if (old == null || cost < old[0])
			{
				best.put(key, new long[]{(long) cost, parent});
				open.add(new double[]{cost + Math.hypot(i * s - tx, j * s - ty), i, j, (long) cost});
			}
		}

		static int indexOf(Cluster c, int i, int j)
		{
			for (int e = 0; e < c.entrances.size(); e++)
			{
				if (c.entrances.get(e)[0] == i && c.entrances.get(e)[1] == j)
				{
					return e;
				}
			}
			return -1;
		}

		void markCluster(BitSet cells, Cluster c, int ks)
		{
			for (int x = c.ci * ks; x < (c.ci + 1) * ks; x += 8)
			{
				for (int y = c.cj * ks; y < (c.cj + 1) * ks; y += 8)
				{
					cells.set(SailingSearch.cell(x, y));
				}
			}
		}
	}
}
