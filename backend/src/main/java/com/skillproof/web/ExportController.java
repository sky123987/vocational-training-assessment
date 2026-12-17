package com.skillproof.web;

import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.ExportService;

@RestController
@RequestMapping("/api/export")
public class ExportController {

    private final ExportService exportService;

    public ExportController(ExportService exportService) {
        this.exportService = exportService;
    }

    @GetMapping("/submissions")
    public ResponseEntity<byte[]> export(@AuthenticationPrincipal JwtUserPrincipal principal,
                                         @RequestParam(required = false) Long taskId,
                                         @RequestParam(required = false) String className,
                                         @RequestParam(required = false) String status) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以导出成绩");
        }
        byte[] csv = exportService.exportSubmissionsCsv(principal, taskId, className, status);
        String filename = exportService.fileName();
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + filename + "\"")
                .contentType(new MediaType("text", "csv", java.nio.charset.StandardCharsets.UTF_8))
                .body(csv);
    }
}