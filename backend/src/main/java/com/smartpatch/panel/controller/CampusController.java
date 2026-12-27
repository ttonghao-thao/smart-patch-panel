package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CampusImport;
import com.smartpatch.panel.service.CampusRouting.Path;
import com.smartpatch.panel.service.CampusService;
import com.smartpatch.panel.service.CampusService.*;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/cad/campuses")
@RequiredArgsConstructor
@PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
public class CampusController {
    private final CampusService plans;
    private final CampusImport imports;

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public List<Map<String,Object>> published() { return plans.plans(false); }

    @GetMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public Snapshot view(@PathVariable long id) { return plans.get(id,false); }

    @GetMapping("/drafts")
    public List<Map<String,Object>> drafts() { return plans.plans(true); }

    @GetMapping("/{id}/draft")
    public Snapshot draft(@PathVariable long id) { return plans.get(id,true); }

    @GetMapping("/{id}/history")
    public List<Map<String,Object>> history(@PathVariable long id) { return plans.history(id); }

    @PostMapping
    public long upload(@RequestParam String name, @RequestParam MultipartFile file,
                       @RequestParam(defaultValue="") String layer, @RequestParam(required=false) Long planId,
                       @RequestParam(defaultValue="0") long version, Principal user) throws IOException {
        return imports.upload(name,file,layer,user.getName(),planId,version);
    }

    @PostMapping("/{id}/routes")
    public List<Path> routes(@PathVariable long id, @RequestParam long version, @RequestBody Query query) {
        return plans.propose(id,version,query);
    }

    @PutMapping("/{id}/draft")
    public long save(@PathVariable long id, @RequestBody Input input, Principal user) {
        return plans.write(id,input,false,null,user.getName());
    }

    @PostMapping("/{id}/publish")
    public long publish(@PathVariable long id, @RequestParam long version, Principal user) {
        return plans.write(id,new Input(version,null),true,null,user.getName());
    }

    @PostMapping("/{id}/restore/{target}")
    public long restore(@PathVariable long id, @PathVariable long target, @RequestParam long version, Principal user) {
        return plans.write(id,new Input(version,null),false,target,user.getName());
    }
}
