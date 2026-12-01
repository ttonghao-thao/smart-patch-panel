package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CadImportWorker;
import com.smartpatch.panel.service.CadParseQueue;
import com.smartpatch.panel.service.CadRecognitionData;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/cad")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class CadEngineController {
    private final CadImportWorker worker;
    private final CadParseQueue queue;
    private final CadRecognitionData recognition;

    @GetMapping("/queue")
    public List<Map<String, Object>> queue() {
        return queue.list();
    }

    @GetMapping("/engine/capabilities")
    public Map<String, Object> capabilities() {
        return worker.capabilities();
    }

    @GetMapping("/symbol-templates")
    public List<Map<String, Object>> templates(@RequestParam(defaultValue = "0") long buildingId) {
        return recognition.symbolSnapshot(buildingId);
    }

    @PostMapping("/symbol-templates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> createTemplate(@RequestBody Map<String, Object> data, Principal principal) {
        return recognition.saveTemplate(null, data, principal.getName());
    }

    @PutMapping("/symbol-templates/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> updateTemplate(@PathVariable Long id, @RequestBody Map<String, Object> data, Principal principal) {
        return recognition.saveTemplate(id, data, principal.getName());
    }

    @DeleteMapping("/symbol-templates/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deleteTemplate(@PathVariable long id, @RequestParam int version, Principal principal) {
        recognition.deleteTemplate(id, version, principal.getName());
        return Map.of("deleted", true);
    }

    @GetMapping("/layer-profiles")
    public List<Map<String, Object>> profiles(@RequestParam(defaultValue = "0") long buildingId) {
        return recognition.listProfiles(buildingId);
    }

    @PostMapping("/layer-profiles")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> saveProfile(@RequestBody Map<String, Object> data, Principal principal) {
        return recognition.saveProfile(data, principal.getName());
    }

    @GetMapping("/floors/{id}/geometry")
    public List<Map<String, Object>> publishedGeometry(@PathVariable long id) {
        return recognition.publishedGeometry(id);
    }
}
