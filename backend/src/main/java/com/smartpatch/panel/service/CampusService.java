package com.smartpatch.panel.service;

import static com.smartpatch.panel.service.CampusRouting.check;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.smartpatch.panel.service.CampusRouting.*;
import java.util.*;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@RequiredArgsConstructor
public class CampusService {
    public record Building(Outline shape, Long buildingId) {}
    public record Core(String status, String aPort, String zPort, String remark) {}
    public record Query(int a, int z, Integer start, Integer end, double tolerance, List<Integer> via) {}
    public record Cable(String code, Query query, List<Integer> segments, List<Core> cores, boolean reviewed) {}
    public record State(List<Building> buildings, List<Segment> additions, List<Cable> cables) {}
    public record Input(long version, State state) {}
    public record Snapshot(long id, String name, long version, Long publishedVersion, String filename,
                           JsonNode geometry, State state, List<Path> paths) {}
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public List<Map<String,Object>> plans(boolean draft) {
        return jdbc.queryForList("""
            select id, name, published_version as "publishedVersion" from campus_plans
            where ? or published_version is not null order by updated_at desc, id desc
            """, draft);
    }

    public List<Map<String,Object>> history(long id) {
        return jdbc.queryForList("""
            select version, operator, created_at as "createdAt", published from campus_revisions
            where plan_id=? order by version desc limit 100
            """, id);
    }

    @Transactional
    public long create(String name, String filename, String key, JsonNode geometry, String actor) {
        check(name != null && !name.isBlank() && name.strip().length() <= 128, "请填写园区名称，最多 128 字");
        List<Long> ids = jdbc.queryForList("insert into campus_plans(name) values (?) on conflict do nothing returning id",
            Long.class, name.strip());
        if (ids.isEmpty()) throw conflict("园区名称已存在，请更换名称");
        long id = ids.get(0);
        long drawing = jdbc.queryForObject("""
            insert into campus_drawings(plan_id, filename, source_key, geometry) values (?,?,?,?::jsonb) returning id
            """, Long.class, id, filename, key, json(geometry));
        List<Building> buildings = new ArrayList<>();
        geometry.path("outlines").forEach(node -> buildings.add(new Building(mapper.convertValue(node, Outline.class), null)));
        State initial = new State(buildings,List.of(),List.of());
        bindings(initial);
        append(id, 1, drawing, initial, List.of(), actor, false);
        return id;
    }

    // Replace a drawing only when all bound objects can be carried over without guessing.
    @Transactional
    public long replace(long id, long expected, String filename, String key, JsonNode geometry, String actor) {
        lock(id, expected);
        Revision before = read(id, true, null);
        List<Building> next = new ArrayList<>();
        geometry.path("outlines").forEach(n -> next.add(new Building(mapper.convertValue(n, Outline.class), null)));
        Map<Integer,Integer> matches = new HashMap<>();
        for (int i = 0; i < before.state.buildings.size(); i++) {
            Building old = before.state.buildings.get(i);
            if (old.buildingId == null) continue;
            String label = old.shape.label();
            List<Integer> same = new ArrayList<>();
            for (int k = 0; k < next.size(); k++) {
                if (!label.isBlank() && next.get(k).shape.label().equals(label)) same.add(k);
            }
            if (same.size() != 1 || next.get(same.get(0)).buildingId != null)
                throw conflict("换图中止：已关联轮廓缺失或名称不唯一，请核对原图或另建园区");
            int k = same.get(0);
            Outline shape = next.get(k).shape;
            for (int axis = 0; axis < 2; axis++) {
                var a = extent(old.shape,axis);
                var b = extent(shape,axis);
                if (Math.abs(a.getMin()-b.getMin()) > 2 || Math.abs(a.getMax()-b.getMax()) > 2)
                    throw conflict("换图中止：建筑位置偏差超过图幅的千分之二，请配准图纸后重试");
            }
            matches.put(i,k);
            next.set(k,new Building(shape,old.buildingId));
        }
        if (before.state.buildings.size() > before.geometry.path("outlines").size())
            throw conflict("原图含手绘建筑，请改用独立园区保留人工位置");
        if (!before.state.additions.isEmpty() && !before.geometry.equals(geometry))
            throw conflict("换图中止：原图存在人工管线，请先复核并另建园区，避免丢失人工位置");
        List<Cable> pending = before.state.cables.stream().map(c -> new Cable(c.code,
            new Query(matches.get(c.query.a),matches.get(c.query.z),null,null,c.query.tolerance,List.of()),
            List.of(),c.cores,false)).toList();
        State state = new State(next,before.state.additions,pending);
        List<Path> paths = validate(geometry,state);
        long drawing = jdbc.queryForObject("""
            insert into campus_drawings(plan_id, filename, source_key, geometry) values (?,?,?,?::jsonb) returning id
            """, Long.class, id, filename, key, json(geometry));
        append(id,expected+1,drawing,state,paths,actor,false);
        jdbc.update("update campus_plans set version=?, updated_at=now() where id=?",expected+1,id);
        return id;
    }

    private static DoubleSummaryStatistics extent(Outline outline, int axis) {
        return outline.points().stream().mapToDouble(p -> p[axis]).summaryStatistics();
    }

    private record Revision(long id, String name, long version, Long published, long drawing, String filename,
                            JsonNode geometry, State state, List<Path> paths) {}

    private Revision read(long id, boolean draft, Long version) {
        var records = jdbc.query("""
            select p.name, p.published_version, r.version, d.id, d.filename, d.geometry::text, r.state::text, r.routes::text
            from campus_plans p join campus_revisions r on r.plan_id=p.id
            join campus_drawings d on d.id=r.drawing_id
            where p.id=? and r.version=coalesce(?::bigint, case when ? then p.version else p.published_version end)
            """, (rs, n) -> {
                try {
                    return new Revision(id, rs.getString(1), rs.getLong(3), rs.getObject(2,Long.class),
                        rs.getLong(4), rs.getString(5), mapper.readTree(rs.getString(6)), mapper.readValue(rs.getString(7),State.class),
                        Arrays.asList(mapper.readValue(rs.getString(8),Path[].class)));
                } catch (JsonProcessingException e) {
                    throw new IllegalStateException("总图数据无效", e);
                }
            }, id, version, draft);
        if (records.isEmpty()) throw new ResponseStatusException(HttpStatus.NOT_FOUND, "园区版本不存在或尚未发布");
        return records.get(0);
    }

    public Snapshot get(long id, boolean draft) {
        Revision r = read(id, draft, null);
        return new Snapshot(id, r.name, r.version, r.published, r.filename, r.geometry, r.state, r.paths);
    }

    private List<Segment> lines(JsonNode geometry, State s) {
        List<Segment> result = new ArrayList<>();
        geometry.path("segments").forEach(node -> result.add(mapper.convertValue(node, Segment.class)));
        for (Segment seg : s.additions) {
            check(seg != null && point(seg.a()) && point(seg.b()) && !Arrays.equals(seg.a(), seg.b())
                && "MANUAL".equals(seg.handle()), "手绘管段无效");
            result.add(seg);
        }
        return result;
    }

    private static boolean point(double[] p) {
        return p != null && p.length == 2 && Math.abs(p[0]) <= 5000 && Math.abs(p[1]) <= 5000;
    }

    private Set<Long> bindings(State state) {
        check(state != null && state.buildings != null && state.buildings.size() <= 600 && state.additions != null
            && state.additions.size() <= 1000 && state.cables != null && state.cables.size() <= 300, "总图数据缺失或超限");
        Set<Long> ids = new TreeSet<>();
        for (Building b : state.buildings) {
            check(b != null && b.shape != null && b.shape.label() != null && b.shape.label().length() <= 128
                && b.shape.points() != null && b.shape.points().size() >= 3 && b.shape.points().size() <= 512
                && b.shape.points().stream().allMatch(CampusService::point), "建筑轮廓无效");
            double area = 0;
            var points = b.shape.points();
            for (int i = 0; i < points.size(); i++) {
                double[] a = points.get(i), z = points.get((i+1)%points.size());
                area += a[0]*z[1] - z[0]*a[1];
            }
            check(Math.abs(area) > .001, "轮廓面积为零，请重新绘制");
            if (b.buildingId != null) check(ids.add(b.buildingId), "同一楼栋不能重复关联");
        }
        return ids;
    }

    private static List<Path> routes(State s, Query q, CampusRouting router) {
        check(q != null && q.a >= 0 && q.z >= 0 && q.a != q.z && q.a < s.buildings.size()
            && q.z < s.buildings.size(), "请选择不同的起点和终点楼栋");
        Building a = s.buildings.get(q.a), z = s.buildings.get(q.z);
        check(a.buildingId != null && z.buildingId != null, "请先关联起止楼栋");
        return router.find(a.shape, z.shape, q.start, q.end, q.via);
    }

    public List<Path> propose(long id, long version, Query query) {
        Revision r = read(id, true, null);
        if (r.version != version) throw conflict("草稿已更新，请刷新后重新选路");
        check(query != null, "请指定路径");
        return routes(r.state, query, new CampusRouting(lines(r.geometry, r.state), query.tolerance));
    }

    private List<Path> validate(JsonNode geometry, State state) {
        bindings(state);
        List<Path> paths = new ArrayList<>();
        Set<String> codes = new HashSet<>();
        List<Segment> segments = lines(geometry, state);
        check(segments.size() <= 2000, "管段总数超过 2000");
        Map<Double, CampusRouting> networks = new HashMap<>();
        for (Cable c : state.cables) {
            check(c != null && c.code != null && !c.code.isBlank() && c.code.length() <= 64
                && codes.add(c.code.strip().toLowerCase(Locale.ROOT)), "请填写不重复的光缆编号，最多 64 字");
            check(c.cores != null && c.cores.size() == 12, "每根光缆必须登记 12 芯");
            for (Core core : c.cores) {
                check(core != null && core.status != null && Set.of("UNKNOWN","USED","FREE","RESERVED").contains(core.status)
                    && validText(core.aPort) && validText(core.zPort) && validText(core.remark), "纤芯状态或端接备注无效，最多 256 字");
            }
            check(c.query != null, "请核对光缆路径及接续间隙");
            if (!c.reviewed) {
                check(c.segments != null && c.segments.isEmpty() && c.query.a >= 0 && c.query.z >= 0
                    && c.query.a != c.query.z && c.query.a < state.buildings.size() && c.query.z < state.buildings.size()
                    && state.buildings.get(c.query.a).buildingId != null && state.buildings.get(c.query.z).buildingId != null,
                    "待复核光缆必须保留已关联的两端楼栋");
                paths.add(new Path(List.of(), List.of(), 0, 0, List.of()));
                continue;
            }
            check(networks.size() < 8 || networks.containsKey(c.query.tolerance), "同一总图最多使用 8 种接续容差");
            CampusRouting router = networks.computeIfAbsent(c.query.tolerance, t -> new CampusRouting(segments,t));
            paths.add(routes(state, c.query, router).stream().filter(p -> p.segments().equals(c.segments))
                .findFirst().orElseThrow(() -> conflict("光缆 " + c.code + " 的管线已变化，请重新核对")));
        }
        return paths;
    }

    private static boolean validText(String value) {
        return value != null && value.length() <= 256;
    }

    private void lock(long id, long expected) {
        List<Long> versions = jdbc.queryForList("select version from campus_plans where id=? for update", Long.class,id);
        if (versions.isEmpty() || expected != versions.get(0)) throw conflict("总图版本已变化，请刷新后重新操作");
    }

    @Transactional
    public long write(long id, Input input, boolean publish, Long restore, String actor) {
        lock(id, input.version);
        Revision previous = read(id,true,null);
        Revision source = restore == null ? previous : read(id,true,restore);
        State state = publish || restore != null ? source.state : input.state;
        List<Path> paths = validate(source.geometry,state);
        Set<Long> ids = bindings(state);
        if (publish) check(state.cables.stream().allMatch(Cable::reviewed), "换图后仍有未复核路由，不能发布");
        if (publish) check(!ids.isEmpty(), "请至少关联一栋楼后再发布");
        if (!publish && previous.published != null) ids.addAll(bindings(read(id,false,null).state));
        if (!publish && restore == null) {
            for (Cable c : previous.state.cables) {
                for (int i : new int[]{c.query.a, c.query.z}) {
                    check(i < state.buildings.size() && json(previous.state.buildings.get(i)).equals(json(state.buildings.get(i))),
                        "请先调整或移除关联光缆，再更换楼栋或轮廓");
                }
            }
        }
        for (Long building : ids) {
            if (jdbc.queryForList("select id from buildings where id=? for key share",Long.class,building).isEmpty())
                throw conflict("所选楼栋已不存在，请重新关联");
        }
        jdbc.update("delete from campus_building_refs where plan_id=?",id);
        for (Long building : ids) jdbc.update("insert into campus_building_refs values (?,?)",id,building);
        long version = input.version + 1;
        append(id,version,source.drawing,state,paths,actor,publish);
        jdbc.update("""
            update campus_plans set version=?, updated_at=now(),
                published_version=case when ? then ? else published_version end where id=?
            """,version,publish,version,id);
        return version;
    }

    private void append(long id, long version, long drawing, State state, List<Path> paths, String actor, boolean published) {
        jdbc.update("""
            insert into campus_revisions(plan_id,version,drawing_id,state,routes,operator,published)
            values (?,?,?,?::jsonb,?::jsonb,?,?)
            """,id,version,drawing,json(state),json(paths),actor,published);
    }

    private String json(Object v) {
        try {
            return mapper.writeValueAsString(v);
        } catch (JsonProcessingException e) {
            throw new IllegalArgumentException("总图格式错误", e);
        }
    }

    private static ResponseStatusException conflict(String message) {
        return new ResponseStatusException(HttpStatus.CONFLICT, message);
    }
}
