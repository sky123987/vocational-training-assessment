package com.skillproof.service;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Service;

import com.skillproof.domain.Student;
import com.skillproof.domain.TaskStatus;
import com.skillproof.domain.Teacher;
import com.skillproof.domain.TrainingTask;
import com.skillproof.domain.UserRole;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.TeacherRepository;
import com.skillproof.repo.TrainingTaskRepository;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.web.ApiException;

/**
 * 集中的任务/班级访问范围规则：
 * - 学生：仅 PUBLISHED 且 targetClasses 为空或包含其班级
 * - 教师：任务负责人本人，或 targetClasses 与 managedClasses 有交集
 * - ADMIN：不受限
 */
@Service
public class AccessScopeService {

    private final StudentRepository studentRepository;
    private final TeacherRepository teacherRepository;
    private final TrainingTaskRepository taskRepository;

    public AccessScopeService(StudentRepository studentRepository,
                             TeacherRepository teacherRepository,
                             TrainingTaskRepository taskRepository) {
        this.studentRepository = studentRepository;
        this.teacherRepository = teacherRepository;
        this.taskRepository = taskRepository;
    }

    public boolean isAdmin(JwtUserPrincipal principal) {
        return principal != null && principal.getRole() == UserRole.ADMIN;
    }

    public Student studentOf(JwtUserPrincipal principal) {
        if (principal == null || principal.getStudentId() == null) {
            return null;
        }
        return studentRepository.findById(principal.getStudentId()).orElse(null);
    }

    public Teacher teacherOf(JwtUserPrincipal principal) {
        if (principal == null || principal.getTeacherId() == null) {
            return null;
        }
        return teacherRepository.findById(principal.getTeacherId()).orElse(null);
    }

    public boolean studentInTargetScope(Student student, TrainingTask task) {
        if (task == null) {
            return false;
        }
        List<String> targetClasses = TaskService.parseClasses(task.getTargetClasses());
        if (targetClasses.isEmpty()) {
            return true;
        }
        return student != null && student.getClassName() != null
                && targetClasses.contains(student.getClassName());
    }

    public boolean studentCanSeeTask(Student student, TrainingTask task) {
        return task != null && task.getStatus() == TaskStatus.PUBLISHED && studentInTargetScope(student, task);
    }

    public boolean teacherCanSeeTask(Teacher teacher, TrainingTask task) {
        if (teacher == null || task == null) {
            return false;
        }
        if (task.getOwnerTeacherId() != null && task.getOwnerTeacherId().equals(teacher.getId())) {
            return true;
        }
        List<String> taskClasses = TaskService.parseClasses(task.getTargetClasses());
        List<String> managed = TaskService.parseClasses(teacher.getManagedClasses());
        if (!taskClasses.isEmpty() && !managed.isEmpty()) {
            for (String c : taskClasses) {
                if (managed.contains(c)) {
                    return true;
                }
            }
        }
        return task.getOwnerTeacherId() == null && taskClasses.isEmpty();
    }

    public boolean canAccessTask(JwtUserPrincipal principal, TrainingTask task) {
        if (principal == null) {
            return false;
        }
        if (isAdmin(principal)) {
            return true;
        }
        if (principal.isTeacher()) {
            return teacherCanSeeTask(teacherOf(principal), task);
        }
        return studentCanSeeTask(studentOf(principal), task);
    }

    public void assertTaskVisible(JwtUserPrincipal principal, TrainingTask task) {
        if (!canAccessTask(principal, task)) {
            throw ApiException.forbidden("无权访问该任务：不在你的班级/任课范围内");
        }
    }

    public void assertTeacherTaskAccess(JwtUserPrincipal principal, TrainingTask task) {
        if (!principal.isTeacher()) {
            throw ApiException.forbidden("只有教师可以访问该任务");
        }
        if (isAdmin(principal)) {
            return;
        }
        if (!teacherCanSeeTask(teacherOf(principal), task)) {
            throw ApiException.forbidden("无权访问该任务：不在你的任课/班级范围内");
        }
    }

    /**
     * 教师可见任务 ID；ADMIN 返回 null 表示不受限。
     */
    public List<Long> visibleTaskIds(JwtUserPrincipal principal) {
        if (principal == null) {
            return List.of();
        }
        if (isAdmin(principal)) {
            return null;
        }
        if (!principal.isTeacher()) {
            return null;
        }
        Teacher teacher = teacherOf(principal);
        List<Long> ids = new ArrayList<>();
        for (TrainingTask task : taskRepository.findAllByOrderByCreatedAtDesc()) {
            if (teacherCanSeeTask(teacher, task)) {
                ids.add(task.getId());
            }
        }
        return ids;
    }

    /**
     * 提交可见任务 ID：
     * - ADMIN 返回 null（不受限）
     * - 教师沿用任课/负责规则
     * - 学生跳过 DRAFT，targetClasses 为空或包含其班级（允许 CLOSED/ARCHIVED 历史提交）
     * - 无学生信息返回空列表
     * 注意：不改变 visibleTaskIds() 对任务浏览的 PUBLISHED 语义。
     */
    public List<Long> visibleSubmissionTaskIds(JwtUserPrincipal principal) {
        if (principal == null) {
            return List.of();
        }
        if (isAdmin(principal)) {
            return null;
        }
        List<TrainingTask> tasks = taskRepository.findAllByOrderByCreatedAtDesc();
        if (principal.isTeacher()) {
            Teacher teacher = teacherOf(principal);
            List<Long> ids = new ArrayList<>();
            for (TrainingTask task : tasks) {
                if (teacherCanSeeTask(teacher, task)) {
                    ids.add(task.getId());
                }
            }
            return ids;
        }
        Student student = studentOf(principal);
        if (student == null) {
            return List.of();
        }
        List<Long> ids = new ArrayList<>();
        for (TrainingTask task : tasks) {
            if (task.getStatus() == TaskStatus.DRAFT) {
                continue;
            }
            if (studentInTargetScope(student, task)) {
                ids.add(task.getId());
            }
        }
        return ids;
    }
}