package shortestpath.pathfinder.sailing;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.List;
import java.util.Set;
import javax.imageio.ImageIO;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.PathStep;
import shortestpath.pathfinder.PathfinderConfig;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * Draws one route's sailing path over the blocked tiles. Usage: Render <out.png> <routeIndex> <boat> <speed> [scale]
 */
public class Render
{
	public static void main(String[] args) throws IOException
	{
		Object[] r = Bench.ROUTES[Integer.parseInt(args[1])];
		String boat = args[2];
		double speed = Double.parseDouble(args[3]);
		int scale = args.length > 4 ? Integer.parseInt(args[4]) : 4;
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		PathfinderConfig config = new PathfinderConfig(map);
		int start = WorldPointUtil.packWorldPoint((int) r[1], (int) r[2], 0);
		int target = WorldPointUtil.packWorldPoint((int) r[3], (int) r[4], 0);
		SailingPathfinder pf = new SailingPathfinder(config, start, Set.of(target), null, SailingMoves.forSpeed(speed), Bench.hull(boat));
		pf.run();
		List<PathStep> path = pf.getResult().getPathSteps();
		int minX = Math.min((int) r[1], (int) r[3]), maxX = Math.max((int) r[1], (int) r[3]);
		int minY = Math.min((int) r[2], (int) r[4]), maxY = Math.max((int) r[2], (int) r[4]);
		for (PathStep s : path)
		{
			minX = Math.min(minX, WorldPointUtil.unpackWorldX(s.getPackedPosition()));
			maxX = Math.max(maxX, WorldPointUtil.unpackWorldX(s.getPackedPosition()));
			minY = Math.min(minY, WorldPointUtil.unpackWorldY(s.getPackedPosition()));
			maxY = Math.max(maxY, WorldPointUtil.unpackWorldY(s.getPackedPosition()));
		}
		minX -= 12; minY -= 12; maxX += 12; maxY += 12;
		int w = (maxX - minX + 1) * scale, h = (maxY - minY + 1) * scale;
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(new Color(40, 70, 110));
		g.fillRect(0, 0, w, h);
		g.setColor(new Color(150, 130, 90));
		for (int x = minX; x <= maxX; x++)
		{
			for (int y = minY; y <= maxY; y++)
			{
				if (map.isBlocked(x, y, 0))
				{
					g.fillRect((x - minX) * scale, (maxY - y) * scale, scale, scale);
				}
			}
		}
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setStroke(new BasicStroke(Math.max(1, scale / 2f)));
		g.setColor(Color.YELLOW);
		for (int i = 1; i < path.size(); i++)
		{
			int a = path.get(i - 1).getPackedPosition(), b = path.get(i).getPackedPosition();
			g.drawLine((int) ((WorldPointUtil.unpackWorldX(a) - minX + 0.5) * scale), (int) ((maxY - WorldPointUtil.unpackWorldY(a) + 0.5) * scale),
				(int) ((WorldPointUtil.unpackWorldX(b) - minX + 0.5) * scale), (int) ((maxY - WorldPointUtil.unpackWorldY(b) + 0.5) * scale));
		}
		g.setColor(Color.RED);
		g.fillOval(((int) r[3] - minX) * scale - scale, (maxY - (int) r[4]) * scale - scale, 3 * scale, 3 * scale);
		g.setColor(Color.GREEN);
		g.fillOval(((int) r[1] - minX) * scale - scale, (maxY - (int) r[2]) * scale - scale, 3 * scale, 3 * scale);
		ImageIO.write(img, "png", new File(args[0]));
		System.out.println("reached=" + pf.getResult().isReached() + " moves=" + (path.size() - 1));
	}
}
