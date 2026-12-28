package com.smartpatch.panel.controller;

import com.smartpatch.panel.service.CadImportService;
import com.smartpatch.panel.service.CadParseQueue;
import com.smartpatch.panel.service.CadRecognitionData;
import com.smartpatch.panel.model.dto.CadCandidateDeletion;
import com.smartpatch.panel.model.dto.CadRecognitionAdoption;
import jakarta.validation.Valid;
import java.io.IOException;
import java.security.Principal;
import java.util.List;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/cad/imports")
@RequiredArgsConstructor
@PreAuthorize("isAuthenticated()")
public class CadImportController {

    private final CadImportService service;
    private final CadParseQueue queue;
    private final CadRecognitionData recognition;

    @GetMapping
    public List<Map<String, Object>> list(@RequestParam(required = false) Long buildingId) {
        return service.list(buildingId);
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public void deleteRecord(@PathVariable Long id, Principal principal) {
        service.deleteRecord(id, operator(principal));
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        return service.detail(id);
    }

    @PostMapping(consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> upload(
        @RequestParam Long buildingId,
        @RequestPart("file") MultipartFile file,
        @RequestParam(required = false) List<Integer> floorNumbers,
        Principal principal
    ) throws IOException {
        return queue.upload(buildingId, file, operator(principal), floorNumbers);
    }

    @PostMapping("/{id}/parse")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> retry(@PathVariable Long id, @RequestParam(required = false) List<Integer> floorNumbers, Principal principal) {
        queue.retry(id, operator(principal), floorNumbers);
        return service.detail(id);
    }

    @PostMapping("/{id}/sheets/{sheetId}/repair-preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> repairPreview(@PathVariable Long id, @PathVariable long sheetId,
                                             @RequestParam long reviewVersion, Principal principal) {
        queue.repairPreview(id, sheetId, reviewVersion, operator(principal));
        return service.detail(id);
    }

    @PutMapping("/{id}/review")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> review(
        @PathVariable Long id,
        @RequestBody Map<String, Object> payload,
        Principal principal
    ) {
        return service.review(id, payload, operator(principal));
    }

    @PostMapping("/{id}/assistance")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> assistance(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return service.assistance(id, payload);
    }

    @PostMapping("/{id}/floor-capacity")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> adjustFloorCapacity(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.adjustFloorCapacity(id, payload, operator(principal));
    }

    @PostMapping("/{id}/candidates")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> addCandidate(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.addCandidate(id, payload, operator(principal));
    }

    @DeleteMapping("/{id}/candidates/{kind}/{candidateId}")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deleteCandidate(@PathVariable Long id, @PathVariable String kind,
            @PathVariable Long candidateId, @RequestParam Long reviewVersion, Principal principal) {
        return service.deleteCandidate(id, kind, candidateId, reviewVersion, operator(principal));
    }

    @PostMapping("/{id}/candidates/batch-delete/preview")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> previewCandidateDeletion(@PathVariable Long id, @Valid @RequestBody CadCandidateDeletion request) {
        return service.previewCandidateDeletion(id, request);
    }

    @PostMapping("/{id}/candidates/batch-delete")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> deleteCandidates(@PathVariable Long id, @Valid @RequestBody CadCandidateDeletion request,
                                                Principal principal) {
        return service.deleteCandidates(id, request, operator(principal));
    }

    @PostMapping("/{id}/registration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> registerSheet(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.registerSheet(id, payload, operator(principal));
    }

    @PostMapping("/{id}/regions")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> regions(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        queue.enqueue(id, payload, null, operator(principal));
        return service.detail(id);
    }

    @PostMapping("/{id}/publish")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> publish(@PathVariable Long id, @RequestParam Long reviewVersion, @RequestParam(required = false) Long floorCandidateId,
                                       @RequestBody(required = false) Map<String, Object> credentials, Principal principal) {
        return service.publish(id, reviewVersion, operator(principal), credentials == null ? Map.of() : credentials, floorCandidateId);
    }

    @GetMapping("/{id}/publish-preview")
    public Map<String, Object> publishPreview(@PathVariable Long id, @RequestParam(required = false) Long floorCandidateId) {
        return service.previewPublish(id, floorCandidateId);
    }

    @PostMapping("/{id}/cancel")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> cancel(@PathVariable Long id, Principal principal) {
        queue.cancel(id, operator(principal));
        return queue.progress(id);
    }

    @GetMapping(value = "/{id}/progress/{index}", produces = MediaType.APPLICATION_OCTET_STREAM_VALUE)
    public byte[] sheetPreview(@PathVariable long id, @PathVariable int index, @RequestParam String parseToken) throws IOException {
        return queue.sheetPreview(id, parseToken, index);
    }

    @GetMapping("/{id}/progress")
    public Map<String, Object> progress(@PathVariable Long id) {
        return queue.progress(id);
    }

    @GetMapping("/{id}/report")
    public Map<String, Object> report(@PathVariable Long id) {
        service.jobMetadata(id);
        return recognition.report(id);
    }

    @GetMapping("/{id}/issues")
    public List<Map<String, Object>> issues(@PathVariable Long id) {
        service.jobMetadata(id);
        return recognition.diagnostics(id, false);
    }

    @GetMapping("/{id}/unknown-symbols")
    public List<Map<String, Object>> unknownSymbols(@PathVariable Long id) {
        service.jobMetadata(id);
        return recognition.diagnostics(id, true);
    }

    @GetMapping("/{id}/layers")
    public Object layers(@PathVariable Long id) {
        return service.detail(id).get("layers");
    }

    @PutMapping("/{id}/layers")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> updateLayers(@PathVariable Long id, @RequestBody Map<String, Object> payload) {
        return service.updateLayers(id, payload);
    }

    @GetMapping("/{id}/geometry")
    public Map<String, Object> geometry(@PathVariable Long id, @RequestParam Long sheetId) {
        service.jobMetadata(id);
        return recognition.geometry(id, sheetId);
    }

    @PostMapping("/{id}/recognize-region")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> recognizeRegion(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        queue.enqueue(id, null, payload, operator(principal));
        return queue.progress(id);
    }

    @PostMapping("/{id}/recognize-region/apply")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> applyRegion(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) throws IOException {
        return service.applyLocal(id, payload, operator(principal));
    }

    @PostMapping("/{id}/recognition-diff/apply")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> adoptRecognition(@PathVariable Long id, @Valid @RequestBody CadRecognitionAdoption request,
                                               Principal principal) throws IOException {
        return service.adoptRecognition(id, request, operator(principal));
    }

    @PutMapping("/{id}/calibration")
    @PreAuthorize("hasAnyRole('SUPER_ADMIN','ADMIN')")
    public Map<String, Object> calibrate(@PathVariable Long id, @RequestBody Map<String, Object> payload, Principal principal) {
        return service.calibrateSheet(id, payload, operator(principal));
    }

    private String operator(Principal principal) {
        return principal == null || principal.getName() == null ? "unknown" : principal.getName();
    }
}
