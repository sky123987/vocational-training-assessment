package com.skillproof.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.domain.AuditLog;
import com.skillproof.repo.AuditLogRepository;
import com.skillproof.security.JwtUserPrincipal;

@RestController
@RequestMapping("/api/audit")
public class AuditController {

    private final AuditLogRepository auditLogRepository;

    public AuditController(AuditLogRepository auditLogRepository) {
        this.auditLogRepository = auditLogRepository;
    }

    @GetMapping
    public Map<String, Object> list(@AuthenticationPrincipal JwtUserPrincipal principal,
                                    @RequestParam(defaultValue = "0") int page,
                                    @RequestParam(defaultValue = "20") int size,
                                    @RequestParam(required = false) String action,
                                    @RequestParam(required = false) String result) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以查看审计日志");
        }
        int pageNo = Math.max(0, page);
        int pageSize = Math.min(Math.max(1, size), 100);
        Pageable pageable = PageRequest.of(pageNo, pageSize, Sort.by(Sort.Direction.DESC, "occurredAt"));
        String act = action == null || action.isBlank() ? null : action.trim();
        String res = result == null || result.isBlank() ? null : result.trim();
        Page<AuditLog> logs = auditLogRepository.search(act, res, pageable);

        List<Map<String, Object>> content = new ArrayList<>();
        for (AuditLog a : logs.getContent()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", a.getId());
            m.put("occurredAt", a.getOccurredAt());
            m.put("actorUserId", a.getActorUserId());
            m.put("actorRole", a.getActorRole());
            m.put("action", a.getAction());
            m.put("resourceType", a.getResourceType());
            m.put("resourceId", a.getResourceId());
            m.put("result", a.getResult());
            m.put("traceId", a.getTraceId());
            m.put("clientIp", a.getClientIp());
            m.put("detailJson", a.getDetailJson());
            content.add(m);
        }
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("content", content);
        body.put("page", pageNo);
        body.put("size", pageSize);
        body.put("totalElements", logs.getTotalElements());
        body.put("totalPages", logs.getTotalPages());
        return body;
    }
}