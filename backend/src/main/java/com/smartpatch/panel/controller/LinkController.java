package com.smartpatch.panel.controller;

import com.baomidou.mybatisplus.core.mapper.BaseMapper;
import com.smartpatch.panel.common.BaseCrudController;
import com.smartpatch.panel.mapper.LinkMapper;
import com.smartpatch.panel.model.dto.TraceEdge;
import com.smartpatch.panel.model.dto.TraceNode;
import com.smartpatch.panel.model.dto.TraceResult;
import com.smartpatch.panel.model.entity.Link;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/links")
@RequiredArgsConstructor
public class LinkController extends BaseCrudController<Link> {

    private final LinkMapper linkMapper;

    @Override
    protected BaseMapper<Link> getMapper() {
        return linkMapper;
    }

    @GetMapping("/trace")
    public TraceResult trace(@RequestParam String type, @RequestParam Long id) {
        List<Link> allLinks = linkMapper.selectList(null);
        String startKey = nodeKey(type, id);
        Queue<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();
        Map<String, TraceNode> nodes = new HashMap<>();
        Map<Long, TraceEdge> edges = new HashMap<>();

        queue.add(startKey);
        visited.add(startKey);
        nodes.put(startKey, new TraceNode(startKey, normalizeType(type), id, startKey));

        while (!queue.isEmpty()) {
            String current = queue.poll();
            for (Link link : allLinks) {
                String sourceKey = nodeKey(link.getSourceType(), link.getSourceId());
                String targetKey = nodeKey(link.getTargetType(), link.getTargetId());
                if (!current.equals(sourceKey) && !current.equals(targetKey)) {
                    continue;
                }

                edges.putIfAbsent(
                    link.getId(),
                    new TraceEdge(link.getId(), link.getCableCode(), sourceKey, targetKey, link.getStatus())
                );
                addNode(nodes, sourceKey, link.getSourceType(), link.getSourceId(), link.getSourceLabel());
                addNode(nodes, targetKey, link.getTargetType(), link.getTargetId(), link.getTargetLabel());

                String next = current.equals(sourceKey) ? targetKey : sourceKey;
                if (visited.add(next)) {
                    queue.add(next);
                }
            }
        }

        return new TraceResult(new ArrayList<>(nodes.values()), new ArrayList<>(edges.values()));
    }

    private void addNode(Map<String, TraceNode> nodes, String key, String type, Long id, String label) {
        nodes.putIfAbsent(key, new TraceNode(key, normalizeType(type), id, label == null || label.isBlank() ? key : label));
    }

    private String nodeKey(String type, Long id) {
        return normalizeType(type) + ":" + id;
    }

    private String normalizeType(String type) {
        return type == null ? "" : type.toUpperCase(Locale.ROOT);
    }
}
