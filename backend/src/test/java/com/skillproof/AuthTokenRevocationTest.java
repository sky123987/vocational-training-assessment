package com.skillproof;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;

import com.skillproof.domain.User;
import com.skillproof.domain.UserStatus;
import com.skillproof.repo.StudentRepository;
import com.skillproof.repo.UserRepository;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * 服务端 JWT 吊销集成测试：登录可用、退出后旧 token 失效、禁用用户旧 token 失效。
 * 通过随机端口访问本地测试数据库；不访问外网、不使用真实账号。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class AuthTokenRevocationTest {

    @LocalServerPort
    private int port;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private StudentRepository studentRepository;

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
    private final ObjectMapper mapper = JsonMapper.builder().build();

    private String username;
    private String studentNo;

    private record Resp(int status, Map<String, Object> body) {
    }

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().replace("-", "").substring(0, 8);
        username = "revoke_" + suffix;
        studentNo = "RT" + suffix;
    }

    @AfterEach
    void cleanUp() {
        userRepository.findByUsername(username).ifPresent(userRepository::delete);
        studentRepository.findByStudentNo(studentNo).ifPresent(studentRepository::delete);
    }

    @Test
    void logoutAndDisabledUserInvalidateOldTokens() throws Exception {
        Resp registered = post("/api/auth/register", Map.of(
                "username", username,
                "password", "Test1234",
                "studentNo", studentNo,
                "name", "吊销测试学生",
                "className", "测试班"), null);
        assertEquals(201, registered.status());
        String token = (String) registered.body().get("token");
        assertNotNull(token);

        assertEquals(200, getMe(token).status(), "正常登录 token 应可访问 /me");

        assertEquals(204, post("/api/auth/logout", null, token).status());

        assertEquals(401, getMe(token).status(), "退出登录后旧 token 应失效");

        Resp login = post("/api/auth/login", Map.of("username", username, "password", "Test1234"), null);
        assertEquals(200, login.status());
        String freshToken = (String) login.body().get("token");
        assertNotNull(freshToken);
        assertEquals(200, getMe(freshToken).status());

        User user = userRepository.findByUsername(username).orElseThrow();
        user.setStatus(UserStatus.DISABLED);
        userRepository.save(user);

        assertEquals(401, getMe(freshToken).status(), "禁用用户旧 token 应失效");
    }

    private Resp getMe(String token) throws Exception {
        HttpRequest request = HttpRequest.newBuilder(URI.create(base() + "/api/auth/me"))
                .timeout(Duration.ofSeconds(10))
                .header("Authorization", "Bearer " + token)
                .GET()
                .build();
        return send(request);
    }

    private Resp post(String path, Map<String, Object> body, String token) throws Exception {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(base() + path))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json; charset=utf-8");
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        if (body == null) {
            builder.POST(HttpRequest.BodyPublishers.noBody());
        } else {
            builder.POST(HttpRequest.BodyPublishers.ofString(
                    mapper.writeValueAsString(body), StandardCharsets.UTF_8));
        }
        return send(builder.build());
    }

    @SuppressWarnings("unchecked")
    private Resp send(HttpRequest request) throws Exception {
        HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        Map<String, Object> body = response.body() == null || response.body().isBlank()
                ? Map.of()
                : mapper.readValue(response.body(), Map.class);
        return new Resp(response.statusCode(), body);
    }

    private String base() {
        return "http://127.0.0.1:" + port;
    }
}