from __future__ import annotations

import math
import re
from itertools import pairwise

import networkx as nx
from shapely import LineString, Point, STRtree, box

from .sheets import percent, size
from .spaces import oriented_wall_corners, proof

# An annotation must explicitly name both device ports. Crossings and nearby racks never supply those facts.
PORT_PAIR = re.compile(r"^([A-Z0-9_.-]{1,32})[:：](\d{1,5})\s*(?:→|->|↔)\s*([A-Z0-9_.-]{1,32})[:：](\d{1,5})"
                       r"(?:\s*[;/；]\s*(\S{1,64}))?$", re.I)
MAX_EDGES = 24_000


def topology(entities, glyphs, bounds, layer, unit_state, issues, clip_bounds=None, trace=None):
    diagonal = size(bounds)
    segments = []
    clip = box(*(clip_bounds or bounds))
    route_endpoints = set()
    busy_nodes = []
    crowded = []
    routes = []
    for e in entities:
        category = layer(e)
        if category not in {"CABLE_TRAY", "CONDUIT"} or not e.paths:
            continue
        for path_index, path in enumerate(e.paths):
            if len(path) < 2:
                continue
            route_endpoints.update((path[0], path[-1]))
            clipped = LineString(path).intersection(clip)
            parts = (clipped,) if clipped.geom_type == "LineString" else [
                line for line in getattr(clipped, "geoms", ()) if line.geom_type == "LineString"
            ]
            for index, line in enumerate(parts):
                if line.is_empty or line.length == 0:
                    continue
                coords = tuple(line.coords)
                rid = f"{e.entity_id}-{path_index}-{index}"
                routes.append({
                    "key": rid, "category": category, "handle": e.handle, "layer": e.layer,
                    "geometry": {"type": "LineString", "coordinates": [percent(p, bounds) for p in coords]},
                    "sourceGeometry": {"type": "LineString", "coordinates": coords},
                    "lengthState": unit_state, **proof("MEDIUM", {"route": "CLASSIFIED_VECTOR_LINE"}, [e]),
                })
                segments.extend((a, b, rid) for a, b in pairwise(coords) if a != b)
                if len(segments) > MAX_EDGES:
                    raise ValueError("单图管线图边数超出限制")
    if not segments:
        graph = nx.Graph()
        nodes = []
    else:
        tolerance = diagonal * .00007
        snapped = oriented_wall_corners([(a, b) for a, b, _ in segments], tolerance)
        geom = [LineString((a, b)) for a, b in snapped]
        tree = STRtree(geom)
        markers = [g for g in glyphs if g.template and g.template.get("category") in {"JUNCTION", "RISER"}]
        splits = {}
        # A drawn endpoint on the interior of another route is evidence of a T joint.
        # An interior/interior crossing still requires a separate junction marker.
        epsilon = diagonal * 1e-10
        for (a, b, _), (x, y) in zip(segments, snapped):
            for original, endpoint in ((a, x), (b, y)):
                if original not in route_endpoints:
                    continue
                point = Point(endpoint)
                for i in tree.query(point, predicate="dwithin", distance=epsilon):
                    if endpoint not in snapped[i]:
                        splits.setdefault(i, []).append(endpoint)
        for glyph in markers:
            point = Point(glyph.point)
            members = tree.query(point, predicate="dwithin", distance=tolerance)
            if len(members) >= 2 or glyph.template["category"] == "RISER":
                busy_nodes.append({
                    "kind": glyph.template["category"], "coordinate": percent(glyph.point, bounds),
                    "source": glyph.entity.reference(),
                    "reference": glyph.entity.attributes.get("RISER_ID") or glyph.entity.attributes.get("ID"),
                })
                for i in members:
                    splits.setdefault(i, []).append(glyph.point)
        explicit = {tuple(mark.point) for mark in markers}
        graph = nx.Graph()
        seen_pairs = set()
        for i, ((a, b), (_, _, route_id)) in enumerate(zip(snapped, segments)):
            cross = [j for j in tree.query(geom[i], predicate="crosses") if j > i]
            for j in cross[:250]:
                p = geom[i].intersection(geom[j])
                if not p.is_empty and not any(math.dist((p.x, p.y), marker) <= tolerance for marker in explicit):
                    crowded.append(percent((p.x, p.y), bounds))
            interior = set(splits.get(i, ())) - {a, b}
            points = [a, *sorted(interior, key=lambda point: geom[i].project(Point(point))), b]
            for x, y in pairwise(points):
                key = tuple(sorted((x, y)))
                if x == y or key in seen_pairs:
                    continue
                seen_pairs.add(key)
                graph.add_edge(x, y, weight=math.dist(x, y), routeKey=route_id)
        nodes = [
            {"coordinate": percent(p, bounds), "degree": degree}
            for p, degree in graph.degree if degree != 2
        ]
    if crowded:
        issues.append({"code": "UNCONNECTED_CROSSINGS", "message": "没有连接点证据的管线交叉保持独立",
                       "count": len(crowded), "sampleCoordinates": crowded[:30]})
    endpoint_nodes = explicit_endpoint_nodes(glyphs, graph, diagonal)
    candidates = []
    for e in entities:
        if not e.text or not e.point:
            continue
        match = PORT_PAIR.fullmatch(e.text.strip())
        if not match:
            continue
        left, port_a, right, port_b, label = match.groups()
        if not 0 < int(port_a) <= 65535 or not 0 < int(port_b) <= 65535 or (left.upper(), port_a) == (right.upper(), port_b):
            continue
        first = endpoint_nodes.get((left.casefold(), int(port_a)))
        last = endpoint_nodes.get((right.casefold(), int(port_b)))
        path = None
        references = [e]
        if first and last and first[0] != last[0] and nx.has_path(graph, first[0], last[0]):
            path = nx.shortest_path(graph, first[0], last[0], weight="weight")
            references.extend((first[1], last[1]))
        item = {
            "key": e.entity_id, "handle": e.handle, "label": label or e.text,
            "sourceDevice": left, "sourcePort": int(port_a), "targetDevice": right, "targetPort": int(port_b),
            "position": percent(e.point, bounds), **proof("HIGH", {"connection": "EXPLICIT_TWO_PORT_ANNOTATION"}, references),
        }
        if path:
            item["plannedPath"] = {"type": "LineString", "coordinates": [percent(p, bounds) for p in path]}
            item["evidence"]["path"] = "LABELED_ROUTE_ENDPOINTS"
        candidates.append(item)
    if trace is not None:
        trace.update(edges=[{"from": a, "to": b, **values} for a, b, values in graph.edges(data=True)],
                     crossings=crowded)
    return routes, candidates, {
        "nodes": nodes, "junctions": busy_nodes, "componentCount": nx.number_connected_components(graph),
        "edgeCount": graph.number_of_edges(), "crossingCount": len(crowded), "lengthState": unit_state,
    }


def explicit_endpoint_nodes(glyphs, graph, diagonal):
    if not graph.number_of_nodes():
        return {}
    from scipy.spatial import cKDTree
    nodes = list(graph)
    tree = cKDTree(nodes)
    evidence = {}
    ambiguous = set()
    for glyph in glyphs:
        attrs = glyph.entity.attributes
        label = attrs.get("DEVICE_ID", "")
        port = attrs.get("PORT_ID", "")
        if not label or not port.isdigit() or len(port) > 5:
            continue
        _, index = tree.query(glyph.point, distance_upper_bound=diagonal*.0005)
        if index == len(nodes):
            continue
        key = label.casefold(), int(port)
        if key in evidence and evidence[key][0] != nodes[index]:
            ambiguous.add(key)
        evidence[key] = nodes[index], glyph.entity
    return {key: val for key, val in evidence.items() if key not in ambiguous}
