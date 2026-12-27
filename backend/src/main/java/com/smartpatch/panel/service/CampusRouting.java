package com.smartpatch.panel.service;

import java.awt.geom.Line2D;
import java.util.*;
import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

/** Drawing coordinates are normalized to 1000 along the long side. All joins are proposals. */
public final class CampusRouting {
    public record Segment(double[] a, double[] b, String handle) {}
    public record Outline(String label, List<double[]> points) {}
    public record Path(List<double[]> points, List<Integer> segments, double gap, int crossings, List<double[][]> joins) {}
    private record Step(int line, double[] exit, double[] entry, boolean crossing) {}
    private record Search(int line, Search prev, Step step, int depth, double cost, int mask) {}
    private record Contact(int line, double[] building, double[] pipe, double gap) {}

    private final List<Segment> lines;
    private final List<List<Step>> links = new ArrayList<>();
    private static final int MAX_LINKS = 12000;

    public CampusRouting(List<Segment> lines, double tolerance) {
        check(lines.size() <= 2000 && tolerance >= 0 && tolerance <= 20, "管线过多或接续容差超限");
        this.lines = lines;
        int count = 0;
        for (int i = 0; i < lines.size(); i++) {
            links.add(new ArrayList<>());
            Segment a = lines.get(i);
            for (int j = 0; j < i; j++) {
                Segment b = lines.get(j);
                if (separate(a, b, 0, tolerance) || separate(a, b, 1, tolerance)) continue;
                Step s = join(a, b, j);
                if (distance(s.exit, s.entry) > tolerance + 1e-6) continue;
                check(++count <= MAX_LINKS, "交点过多，请缩小接续容差或拆分图层");
                links.get(i).add(s);
                links.get(j).add(new Step(i, s.entry, s.exit, s.crossing));
            }
        }
    }

    private static boolean separate(Segment a, Segment b, int k, double t) {
        return Math.min(a.a[k], a.b[k]) > Math.max(b.a[k], b.b[k]) + t
            || Math.min(b.a[k], b.b[k]) > Math.max(a.a[k], a.b[k]) + t;
    }

    private static double distance(double[] a, double[] b) {
        return Math.hypot(b[0]-a[0], b[1]-a[1]);
    }

    private static double[] project(double[] p, Segment s) {
        double x = s.b[0]-s.a[0], y = s.b[1]-s.a[1];
        double t = ((p[0]-s.a[0])*x + (p[1]-s.a[1])*y) / Math.max(1e-15, x*x+y*y);
        t = Math.max(0, Math.min(1, t));
        return new double[]{s.a[0]+x*t, s.a[1]+y*t};
    }

    private static Step join(Segment a, Segment b, int id) {
        double x = a.b[0]-a.a[0], y = a.b[1]-a.a[1], u = b.b[0]-b.a[0], v = b.b[1]-b.a[1];
        double det = x*v-y*u;
        if (Math.abs(det) > 1e-10 && Line2D.linesIntersect(a.a[0], a.a[1], a.b[0], a.b[1],
                b.a[0], b.a[1], b.b[0], b.b[1])) {
            double t = ((b.a[0]-a.a[0])*v-(b.a[1]-a.a[1])*u)/det;
            double[] p = {a.a[0]+t*x, a.a[1]+t*y};
            return new Step(id, p, p, t > .001 && t < .999 && distance(p,b.a) > .01 && distance(p,b.b) > .01);
        }
        Step best = new Step(id, a.a, project(a.a,b), false);
        for (Step s : List.of(new Step(id, a.b, project(a.b,b), false),
                new Step(id, project(b.a,a), b.a, false), new Step(id, project(b.b,a), b.b, false))) {
            if (distance(s.exit,s.entry) < distance(best.exit,best.entry)) best = s;
        }
        return best;
    }

    private Contact contact(Outline outline, Integer preferred) {
        Contact best = null;
        List<double[]> points = outline.points;
        for (int j = 0; j < lines.size(); j++) {
            if (preferred != null && preferred != j) continue;
            for (int k = 0; k < points.size(); k++) {
                Segment edge = new Segment(points.get(k), points.get((k+1)%points.size()), "");
                Step s = join(edge, lines.get(j), j);
                double gap = distance(s.exit,s.entry);
                if (best == null || gap < best.gap) best = new Contact(j,s.exit,s.entry,gap);
                if (gap < .001) return best;
            }
        }
        check(best != null && best.gap <= 50, "未找到邻近入楼管段，请核对楼栋轮廓、图层或补绘管线");
        return best;
    }

    public List<Path> find(Outline a, Outline z, Integer start, Integer end, List<Integer> via) {
        check(via != null && via.size() <= 12 && new HashSet<>(via).size() == via.size()
            && via.stream().allMatch(i -> i != null && i >= 0 && i < lines.size()), "必经管段无效或超过 12 段");
        Contact from = contact(a, start), to = contact(z, end);
        var queue = new PriorityQueue<Search>(Comparator.comparingDouble(Search::cost).thenComparingInt(Search::line));
        queue.add(new Search(from.line, null, new Step(from.line,from.building,from.pipe,false), 1, 0, bit(via, from.line)));
        List<Path> paths = new ArrayList<>();
        int budget = 40000;
        while (!queue.isEmpty() && paths.size() < 8 && budget > 0) {
            Search q = queue.poll();
            if (q.line == to.line) {
                if (q.prev != null && distance(q.step.entry,to.pipe) < .01) continue;
                if (q.mask == (1 << via.size())-1) {
                    Path path = trace(q, to);
                    if (path.points.size() >= 2) paths.add(path);
                }
                continue;
            }
            if (q.depth >= 512) continue;
            for (Step s : links.get(q.line)) {
                if (--budget <= 0) break;
                // Do not count a detour touching only a junction as traversing a required pipe.
                if (q.prev != null && distance(q.step.entry, s.exit) < .01) continue;
                Search prev = q;
                while (prev != null && prev.line != s.line) prev = prev.prev;
                if (prev != null) continue;
                double cost = q.cost + distance(q.step.entry,s.exit) + distance(s.exit,s.entry);
                queue.add(new Search(s.line, q, s, q.depth+1, cost, q.mask | bit(via,s.line)));
            }
        }
        return paths;
    }

    private static int bit(List<Integer> via, int line) {
        int i = via.indexOf(line);
        return i < 0 ? 0 : 1 << i;
    }

    private static Path trace(Search q, Contact to) {
        List<Integer> ids = new ArrayList<>();
        List<double[]> points = new ArrayList<>();
        points.add(to.building);
        points.add(to.pipe);
        double gap = to.gap;
        List<double[][]> joins = new ArrayList<>();
        if (gap > .01) joins.add(new double[][]{to.pipe,to.building});
        int crossings = 0;
        for (; q != null; q = q.prev) {
            ids.add(q.line);
            points.add(q.step.entry);
            points.add(q.step.exit);
            gap += distance(q.step.exit,q.step.entry);
            if (q.step.crossing) crossings++;
            if (distance(q.step.exit,q.step.entry) > .01) joins.add(new double[][]{q.step.exit,q.step.entry});
        }
        Collections.reverse(ids);
        Collections.reverse(points);
        List<double[]> clean = new ArrayList<>();
        for (double[] p : points) {
            if (clean.isEmpty() || distance(clean.get(clean.size()-1), p) > .001) clean.add(p);
        }
        return new Path(clean, ids, gap, crossings, joins);
    }

    static void check(boolean valid, String reason) {
        if (!valid) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, reason);
    }
}
