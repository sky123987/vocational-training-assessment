package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetAddress;
import java.nio.file.Path;
import java.nio.file.Paths;

import org.junit.jupiter.api.Test;

class RepoUrlPolicyTest {

    private static InetAddress addr(String value) throws Exception {
        return InetAddress.getByName(value);
    }

    private static RepoUrlPolicy policyWith(RepoUrlPolicy.HostResolver resolver) {
        return new RepoUrlPolicy(false, "", "", resolver);
    }

    private static RepoUrlPolicy publicResolverPolicy(String allowedHosts) {
        return new RepoUrlPolicy(false, "", allowedHosts,
                host -> new InetAddress[]{addr("140.82.112.3")});
    }

    @Test
    void fixtureAlwaysAllowed() {
        assertDoesNotThrow(() -> new RepoUrlPolicy(false, "").validate("fixture://web-101"));
    }

    @Test
    void fileSchemeRejectedByDefault() {
        RepoUrlPolicy policy = new RepoUrlPolicy(false, "");
        assertThrows(IllegalArgumentException.class, () -> policy.validate("file:///etc/passwd"));
        assertThrows(IllegalArgumentException.class, () -> policy.validate("file:///C:/Windows/win.ini"));
    }

    @Test
    void fileAllowedOnlyInsideWhitelistWhenEnabled() {
        Path root = Paths.get("target", "local-root").toAbsolutePath().normalize();
        RepoUrlPolicy enabled = new RepoUrlPolicy(true, root.toString());
        assertDoesNotThrow(() -> enabled.validate(root.resolve("project-a").toUri().toString()));

        Path other = Paths.get("target", "other-root").toAbsolutePath().normalize();
        assertThrows(IllegalArgumentException.class,
                () -> enabled.validate(other.resolve("project-b").toUri().toString()));
        assertThrows(IllegalArgumentException.class,
                () -> new RepoUrlPolicy(true, "").validate("file:///tmp/project"));
    }

    @Test
    void privateAndLoopbackAddressesRejected() {
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("127.0.0.1")}).validate("http://127.0.0.1/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("127.0.0.1")}).validate("http://localhost/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("10.0.0.1")}).validate("http://10.0.0.1/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("192.168.1.1")}).validate("http://192.168.1.1/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("169.254.169.254")})
                        .validate("http://169.254.169.254/latest/meta-data"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("100.64.0.1")}).validate("http://100.64.0.1/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("::1")}).validate("http://[::1]/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("fc00::1")}).validate("http://[fc00::1]/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("fe80::1")}).validate("http://[fe80::1]/repo.git"));
    }

    @Test
    void rejectMessageIsChineseWithoutInternalDetails() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> policyWith(h -> new InetAddress[]{addr("10.0.0.1")}).validate("http://internal.example/repo.git"));
        assertTrue(ex.getMessage().contains("内网/本机地址"));
        assertFalse(ex.getMessage().contains("10.0.0.1"));
    }

    @Test
    void publicHostAllowedWhenNoHostWhitelist() {
        assertDoesNotThrow(() -> publicResolverPolicy("").validate("https://github.com/example/repo.git"));
        assertDoesNotThrow(() -> publicResolverPolicy("").validate("http://github.com/example/repo.git"));
    }

    @Test
    void allowedGitHostsSupportsExactAndSubdomain() {
        RepoUrlPolicy policy = publicResolverPolicy("github.com");
        assertDoesNotThrow(() -> policy.validate("https://github.com/example/repo.git"));
        assertDoesNotThrow(() -> policy.validate("https://api.github.com/example/repo.git"));
        assertThrows(IllegalArgumentException.class,
                () -> policy.validate("https://evil.example.com/example/repo.git"));
    }

    @Test
    void anyPrivateResolvedAddressRejectsHost() {
        RepoUrlPolicy policy = policyWith(h -> new InetAddress[]{
                addr("140.82.112.3"), addr("10.0.0.1")});
        assertThrows(IllegalArgumentException.class,
                () -> policy.validate("https://github.com/example/repo.git"));
    }

    @Test
    void dnsFailureIsRejected() {
        RepoUrlPolicy policy = policyWith(h -> {
            throw new java.net.UnknownHostException("boom");
        });
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> policy.validate("https://unknown.example/repo.git"));
        assertTrue(ex.getMessage().contains("无法解析"));
    }

    @Test
    void unsupportedSchemesAndEmptyRejected() {
        RepoUrlPolicy policy = new RepoUrlPolicy(false, "");
        assertThrows(IllegalArgumentException.class, () -> policy.validate("ftp://example.com/x"));
        assertThrows(IllegalArgumentException.class, () -> policy.validate(""));
        assertThrows(IllegalArgumentException.class, () -> policy.validate("C:/secret/dir"));
        assertThrows(IllegalArgumentException.class, () -> policy.validate("\\\\server\\share"));
    }

    @Test
    void sanitizeForLogStripsCredentialsAndQuery() {
        String sanitized = RepoUrlPolicy.sanitizeForLog("https://user:pass@github.com/a/b?token=secret#frag");
        assertEquals("https://github.com/a/b", sanitized);
        assertFalse(sanitized.contains("pass"));
        assertFalse(sanitized.contains("token"));
    }
}