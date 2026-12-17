package com.skillproof.web;

import java.util.List;
import java.util.Map;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.AuditService;
import com.skillproof.service.SubmissionService;
import com.skillproof.service.TaskService;
import com.skillproof.web.dto.CreateSubmissionRequest;
import com.skillproof.web.dto.CreateTaskRequest;
import com.skillproof.web.dto.DeadlineRequest;
import com.skillproof.web.dto.LateSubmissionRequest;
import com.skillproof.web.dto.TaskStatusActionRequest;
import com.skillproof.web.dto.UpdateTaskRequest;

import jakarta.validation.Valid;

@RestController
@RequestMapping("/api/tasks")
public class TaskController {

    private final TaskService taskService;
    private final SubmissionService submissionService;
    private final AuditService auditService;

    public TaskController(TaskService taskService,
                          SubmissionService submissionService,
                          AuditService auditService) {
        this.taskService = taskService;
        this.submissionService = submissionService;
        this.auditService = auditService;
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal JwtUserPrincipal principal) {
        return taskService.list(principal);
    }

    @GetMapping("/{id}")
    public Map<String, Object> detail(@AuthenticationPrincipal JwtUserPrincipal principal,
                                      @PathVariable Long id) {
        return taskService.detail(principal, id);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> create(@AuthenticationPrincipal JwtUserPrincipal principal,
                                      @Valid @RequestBody CreateTaskRequest request) {
        Map<String, Object> task = taskService.create(principal, request);
        auditService.record("TASK_CREATED", "CREATE", "task", task.get("id"), "SUCCESS",
                "task created", Map.of("code", String.valueOf(task.get("code")),
                        "status", String.valueOf(task.get("status")),
                        "rubricVersion", task.get("rubricVersion")));
        if ("PUBLISHED".equals(task.get("status"))) {
            auditService.record("TASK_PUBLISHED", "PUBLISH", "task", task.get("id"), "SUCCESS",
                    "task published", Map.of("code", String.valueOf(task.get("code"))));
        }
        return task;
    }

    @PutMapping("/{id}")
    public Map<String, Object> update(@AuthenticationPrincipal JwtUserPrincipal principal,
                                      @PathVariable Long id,
                                      @RequestBody UpdateTaskRequest request) {
        Map<String, Object> task = taskService.update(principal, id, request);
        auditService.record("TASK_UPDATED", "UPDATE", "task", id, "SUCCESS",
                "task updated", Map.of("code", String.valueOf(task.get("code")),
                        "rubricVersion", task.get("rubricVersion")));
        return task;
    }

    @PostMapping("/{id}/status")
    public Map<String, Object> changeStatus(@AuthenticationPrincipal JwtUserPrincipal principal,
                                            @PathVariable Long id,
                                            @RequestBody TaskStatusActionRequest request) {
        Map<String, Object> task = taskService.changeStatus(principal, id, request);
        String status = String.valueOf(task.get("status"));
        if ("PUBLISHED".equals(status)) {
            auditService.record("TASK_PUBLISHED", "PUBLISH", "task", id, "SUCCESS",
                    "task published", Map.of("code", String.valueOf(task.get("code"))));
        } else {
            auditService.record("TASK_STATUS_CHANGED", String.valueOf(request.action()), "task", id, "SUCCESS",
                    "task status changed", Map.of("code", String.valueOf(task.get("code")), "status", status));
        }
        return task;
    }

    @PostMapping("/{id}/deadline")
    public Map<String, Object> extendDeadline(@AuthenticationPrincipal JwtUserPrincipal principal,
                                              @PathVariable Long id,
                                              @RequestBody DeadlineRequest request) {
        Map<String, Object> task = taskService.extendDeadline(principal, id, request.deadline());
        auditService.record("TASK_DEADLINE_CHANGED", "DEADLINE", "task", id, "SUCCESS",
                "task deadline changed", Map.of("code", String.valueOf(task.get("code")),
                        "deadline", String.valueOf(task.get("deadline"))));
        return task;
    }

    @PostMapping("/{id}/late-submission")
    public Map<String, Object> setLateSubmission(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                 @PathVariable Long id,
                                                 @RequestBody LateSubmissionRequest request) {
        boolean allowed = Boolean.TRUE.equals(request.allowed());
        Map<String, Object> task = taskService.setLateSubmission(principal, id, allowed);
        auditService.record("TASK_LATE_TOGGLED", "LATE", "task", id, "SUCCESS",
                "late submission toggled", Map.of("code", String.valueOf(task.get("code")), "allowed", allowed));
        return task;
    }

    @PostMapping("/{taskId}/submissions")
    @ResponseStatus(HttpStatus.CREATED)
    public Map<String, Object> createSubmission(@AuthenticationPrincipal JwtUserPrincipal principal,
                                                @PathVariable Long taskId,
                                                @Valid @RequestBody CreateSubmissionRequest request) {
        return submissionService.create(principal, taskId, request);
    }
}