package com.skillproof.service;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;

import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.skillproof.domain.Student;
import com.skillproof.domain.User;
import com.skillproof.domain.UserRole;
import com.skillproof.domain.UserStatus;
import com.skillproof.logging.LogSanitizer;
import com.skillproof.logging.RequestContext;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.UserRepository;
import com.skillproof.security.JwtService;
import com.skillproof.security.JwtUserPrincipal;
import com.skillproof.web.ApiException;
import com.skillproof.web.dto.AuthUserDto;
import com.skillproof.web.dto.LoginRequest;
import com.skillproof.web.dto.LoginResponse;
import com.skillproof.web.dto.RegisterRequest;

@Service
public class AuthService {

    private final UserRepository userRepository;
    private final StudentRepository studentRepository;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final LoginAttemptService loginAttemptService;
    private final AuditService auditService;
    private final LogSanitizer sanitizer;

    public AuthService(UserRepository userRepository,
                       StudentRepository studentRepository,
                       PasswordEncoder passwordEncoder,
                       JwtService jwtService,
                       LoginAttemptService loginAttemptService,
                       AuditService auditService,
                       LogSanitizer sanitizer) {
        this.userRepository = userRepository;
        this.studentRepository = studentRepository;
        this.passwordEncoder = passwordEncoder;
        this.jwtService = jwtService;
        this.loginAttemptService = loginAttemptService;
        this.auditService = auditService;
        this.sanitizer = sanitizer;
    }

    @Transactional
    public LoginResponse register(RegisterRequest req) {
        String username = req.username().trim();
        String studentNo = req.studentNo().trim();

        if (!isStrongPassword(req.password())) {
            throw ApiException.badRequest("密码至少 8 位，且必须同时包含字母和数字");
        }
        if (userRepository.existsByUsername(username)) {
            throw ApiException.conflict("用户名已被占用，请更换");
        }

        Optional<Student> existingStudent = studentRepository.findByStudentNo(studentNo);
        Student student;
        if (existingStudent.isPresent()) {
            student = existingStudent.get();
            if (userRepository.findByStudentId(student.getId()).isPresent()) {
                throw ApiException.conflict("该学号已绑定账号，请直接登录或联系管理员");
            }
            if (req.name() != null && !req.name().isBlank()) {
                student.setName(req.name().trim());
            }
            if (req.className() != null && !req.className().isBlank()) {
                student.setClassName(req.className().trim());
            }
            student = studentRepository.save(student);
        } else {
            student = studentRepository.save(new Student(
                    studentNo,
                    req.name().trim(),
                    req.className() == null ? null : req.className().trim(),
                    pickAvatarColor(studentNo)));
        }

        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(req.password()));
        user.setRole(UserRole.STUDENT);
        user.setStudent(student);
        user.setStatus(UserStatus.ACTIVE);
        user.setCreatedAt(Instant.now());
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        RequestContext.setPrincipal(String.valueOf(user.getId()), user.getRole().name());
        auditService.record("AUTH_REGISTER", "REGISTER", "user", user.getId(), "SUCCESS",
                "student registered", Map.of(
                        "role", "STUDENT",
                        "studentNoMasked", sanitizer.maskStudentNo(studentNo)));
        return buildLoginResponse(user);
    }

    @Transactional
    public LoginResponse login(LoginRequest req) {
        String username = req.username().trim();
        String masked = sanitizer.maskUsername(username);
        if (loginAttemptService.isLocked(username)) {
            long remain = loginAttemptService.remainingLockSeconds(username);
            auditService.record("AUTH_LOGIN_FAILURE", "LOGIN", "user", null, "FAILURE",
                    "account temporarily locked", Map.of("usernameMasked", masked));
            throw new ApiException(429, "登录失败次数过多，账号已临时锁定，请 " + Math.max(remain / 60, 1) + " 分钟后再试");
        }

        User user = userRepository.findByUsername(username).orElse(null);
        if (user == null) {
            loginAttemptService.onFailure(username);
            auditService.record("AUTH_LOGIN_FAILURE", "LOGIN", "user", null, "FAILURE",
                    "bad credentials", Map.of("usernameMasked", masked));
            throw ApiException.unauthorized("账号或密码错误");
        }
        if (user.getStatus() == UserStatus.DISABLED) {
            auditService.record("AUTH_LOGIN_FAILURE", "LOGIN", "user", user.getId(), "FAILURE",
                    "account disabled", Map.of("usernameMasked", masked));
            throw ApiException.forbidden("账号已被禁用，请联系管理员");
        }
        if (!passwordEncoder.matches(req.password(), user.getPasswordHash())) {
            loginAttemptService.onFailure(username);
            auditService.record("AUTH_LOGIN_FAILURE", "LOGIN", "user", user.getId(), "FAILURE",
                    "bad credentials", Map.of("usernameMasked", masked));
            throw ApiException.unauthorized("账号或密码错误");
        }

        loginAttemptService.onSuccess(username);
        user.setLastLoginAt(Instant.now());
        userRepository.save(user);

        RequestContext.setPrincipal(String.valueOf(user.getId()), user.getRole().name());
        auditService.record("AUTH_LOGIN_SUCCESS", "LOGIN", "user", user.getId(), "SUCCESS",
                "login succeeded", Map.of("role", user.getRole().name()));
        return buildLoginResponse(user);
    }

    @Transactional
    public void logout(JwtUserPrincipal principal) {
        if (principal != null && principal.getUserId() != null) {
            userRepository.findById(principal.getUserId()).ifPresent(user -> {
                user.setTokenVersion(user.getTokenVersion() + 1);
                userRepository.save(user);
            });
        }
        auditService.record("AUTH_LOGOUT", "LOGOUT", "user",
                principal == null ? null : principal.getUserId(), "SUCCESS",
                "logout", Map.of());
    }

    @Transactional(readOnly = true)
    public AuthUserDto me(JwtUserPrincipal principal) {
        if (principal == null || principal.getUserId() == null) {
            throw ApiException.unauthorized("未登录或登录已过期，请重新登录");
        }
        User user = userRepository.findById(principal.getUserId())
                .orElseThrow(() -> ApiException.unauthorized("登录状态无效，请重新登录"));
        return toAuthUser(user);
    }

    private LoginResponse buildLoginResponse(User user) {
        JwtUserPrincipal principal = new JwtUserPrincipal(
                user.getId(),
                user.getUsername(),
                user.getRole(),
                user.getStudent() == null ? null : user.getStudent().getId(),
                user.getTeacher() == null ? null : user.getTeacher().getId(),
                user.getTokenVersion());
        String token = jwtService.generate(principal);
        return new LoginResponse(token, "Bearer", jwtService.getExpireSeconds(), toAuthUser(user));
    }

    private AuthUserDto toAuthUser(User user) {
        Student student = user.getStudent();
        var teacher = user.getTeacher();
        return new AuthUserDto(
                user.getId(),
                user.getUsername(),
                student != null ? student.getName() : (teacher != null ? teacher.getName() : user.getUsername()),
                user.getRole().name(),
                student != null ? student.getId() : null,
                teacher != null ? teacher.getId() : null,
                student != null ? student.getStudentNo() : null,
                student != null ? student.getClassName() : null,
                teacher != null ? teacher.getTitle() : null,
                student != null ? student.getAvatarColor() : (teacher != null ? teacher.getAvatarColor() : null));
    }

    private boolean isStrongPassword(String password) {
        if (password == null || password.length() < 8) {
            return false;
        }
        boolean hasLetter = password.chars().anyMatch(Character::isLetter);
        boolean hasDigit = password.chars().anyMatch(Character::isDigit);
        return hasLetter && hasDigit;
    }

    private String pickAvatarColor(String seed) {
        String[] palette = {"#6366f1", "#8b5cf6", "#06b6d4", "#10b981", "#f59e0b", "#ef4444", "#ec4899"};
        int idx = Math.floorMod(seed.hashCode(), palette.length);
        return palette[idx];
    }
}