package com.skillproof.web;

import java.util.List;
import java.util.Map;

import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.service.TaskService;

@RestController
@RequestMapping("/api/students")
public class StudentController {

    private final TaskService taskService;

    public StudentController(TaskService taskService) {
        this.taskService = taskService;
    }

    @GetMapping
    public List<Map<String, Object>> list(@AuthenticationPrincipal JwtUserPrincipal principal) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以查看学生列表");
        }
        return taskService.listStudents();
    }
}