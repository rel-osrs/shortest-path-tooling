package shortestpath.pathfinder.sailing;

import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.imageio.ImageIO;
import shortestpath.WorldPointUtil;
import shortestpath.pathfinder.CollisionMap;
import shortestpath.pathfinder.SplitFlagMap;

/**
 * One route from several MpBench JSON files, side by side over the sea (blue) and everything else (sand).
 * Usage: CompareRender out.png "route" boat speed scale label=file.json...
 */
public class CompareRender
{
	public static void main(String[] args) throws Exception
	{
		String route = args[1], boat = args[2], speed = args[3];
		int scale = Integer.parseInt(args[4]);
		List<String> labels = new ArrayList<>();
		List<List<int[]>> paths = new ArrayList<>();
		for (int i = 5; i < args.length; i++)
		{
			String[] lf = args[i].split("=", 2);
			String json = new String(Files.readAllBytes(Paths.get(lf[1])));
			Matcher row = Pattern.compile("\\{\"route\":\"" + Pattern.quote(route) + "\",\"boat\":\"" + boat
				+ "\",\"speed\":" + Pattern.quote(speed) + ",.*?\"legs\":(\\d+).*?\"path\":\\[(.*?)\\]\\}").matcher(json);
			if (!row.find()) throw new IllegalArgumentException("no row in " + lf[1]);
			List<int[]> path = new ArrayList<>();
			Matcher p = Pattern.compile("\\[(\\d+),(\\d+)\\]").matcher(row.group(2));
			while (p.find()) path.add(new int[] {Integer.parseInt(p.group(1)), Integer.parseInt(p.group(2))});
			paths.add(path);
			labels.add(lf[0]);
		}
		int minX = Integer.MAX_VALUE, maxX = Integer.MIN_VALUE, minY = Integer.MAX_VALUE, maxY = Integer.MIN_VALUE;
		for (List<int[]> path : paths)
		{
			for (int[] t : path)
			{
				minX = Math.min(minX, t[0]); maxX = Math.max(maxX, t[0]);
				minY = Math.min(minY, t[1]); maxY = Math.max(maxY, t[1]);
			}
		}
		minX -= 12; maxX += 12; minY -= 12; maxY += 12;
		int w = (maxX - minX + 1) * scale, h = (maxY - minY + 1) * scale, header = 34;
		CollisionMap map = new CollisionMap(SplitFlagMap.fromResources());
		SailingWaters waters = SailingWaters.of(map);
		BufferedImage img = new BufferedImage(w * paths.size() + 8 * (paths.size() - 1), h + header, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		g.setColor(Color.WHITE);
		g.fillRect(0, 0, img.getWidth(), img.getHeight());
		for (int i = 0; i < paths.size(); i++)
		{
			int ox = i * (w + 8);
			for (int x = minX; x <= maxX; x++)
			{
				for (int y = minY; y <= maxY; y++)
				{
					boolean sea = waters.contains(WorldPointUtil.packWorldPoint(x, y, 0));
					g.setColor(sea ? new Color(0xBFD9EE) : new Color(0xE6DCC3));
					g.fillRect(ox + (x - minX) * scale, header + (maxY - y) * scale, scale, scale);
				}
			}
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			g.setColor(new Color(0xC0392B));
			g.setStroke(new BasicStroke(Math.max(1.5f, scale * 0.6f), BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
			List<int[]> path = paths.get(i);
			for (int j = 1; j < path.size(); j++)
			{
				int[] a = path.get(j - 1), b = path.get(j);
				g.drawLine(ox + (a[0] - minX) * scale + scale / 2, header + (maxY - a[1]) * scale + scale / 2,
					ox + (b[0] - minX) * scale + scale / 2, header + (maxY - b[1]) * scale + scale / 2);
			}
			g.setColor(Color.BLACK);
			g.setFont(new Font(Font.SANS_SERIF, Font.BOLD, 18));
			g.drawString(labels.get(i), ox + 6, 24);
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
		}
		ImageIO.write(img, "png", new File(args[0]));
	}
}
