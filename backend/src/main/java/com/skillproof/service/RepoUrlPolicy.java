package com.skillproof.service;

import java.net.InetAddress;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * repoUrl 安全策略：
 * - 仅允许 fixture:// 示例项目与 http(s):// 仓库；
 * - 默认禁止 file:// 本地目录（学生可借此读取服务器任意文件）；
 * - 仅在显式开启 allow-local-file 且目标目录位于 allowed-local-roots 白名单内时才允许 file://；
 * - 拒绝空值、绝对路径、网络共享（UNC）与越白名单目录；
 * - 对 http(s) 解析 host 的全部地址，拒绝回环/私网/链路本地/CGNAT 等内网地址，缓解 SSRF；
 * - 可选 allowed-git-hosts 白名单（精确或子域匹配），为空时仍执行内网地址黑名单。
 */
@Component
public class RepoUrlPolicy {

    @FunctionalInterface
    public interface HostResolver {
        InetAddress[] resolve(String host) throws Exception;
    }

    private final boolean allowLocalFile;
    private final List<Path> allowedRoots;
    private final List<String> allowedGitHosts;
    private final HostResolver resolver;

    @Autowired
    public RepoUrlPolicy(@Value("${skillproof.runner.allow-local-file:false}") boolean allowLocalFile,
                         @Value("${skillproof.runner.allowed-local-roots:}") String allowedLocalRoots,
                         @Value("${skillproof.runner.allowed-git-hosts:}") String allowedGitHosts) {
        this(allowLocalFile, allowedLocalRoots, allowedGitHosts, InetAddress::getAllByName);
    }

    public RepoUrlPolicy(boolean allowLocalFile, String allowedLocalRoots) {
        this(allowLocalFile, allowedLocalRoots, "", InetAddress::getAllByName);
    }

    RepoUrlPolicy(boolean allowLocalFile, String allowedLocalRoots, String allowedGitHosts,
                  HostResolver resolver) {
        this.allowLocalFile = allowLocalFile;
        this.allowedRoots = parseRoots(allowedLocalRoots);
        this.allowedGitHosts = parseHosts(allowedGitHosts);
        this.resolver = resolver == null ? InetAddress::getAllByName : resolver;
    }

    public void validate(String repoUrl) {
        if (repoUrl == null || repoUrl.isBlank()) {
            throw new IllegalArgumentException("仓库地址不能为空");
        }
        String url = repoUrl.trim();
        if (url.startsWith("\\\\") || url.startsWith("//")) {
            throw new IllegalArgumentException("不支持网络共享路径（UNC）");
        }
        if (url.startsWith("fixture://")) {
            String name = url.substring("fixture://".length());
            if (!name.matches("[A-Za-z0-9_-]+")) {
                throw new IllegalArgumentException("示例项目名称不合法");
            }
            return;
        }
        if (url.startsWith("http://") || url.startsWith("https://")) {
            validateHttp(url);
            return;
        }
        if (url.startsWith("file://")) {
            if (!allowLocalFile) {
                throw new IllegalArgumentException("默认禁止 file:// 本地目录，仅支持 fixture:// 示例项目与 http(s):// 仓库");
            }
            Path target;
            try {
                target = Path.of(URI.create(url)).toAbsolutePath().normalize();
            } catch (Exception e) {
                throw new IllegalArgumentException("本地目录路径非法");
            }
            if (allowedRoots.isEmpty()) {
                throw new IllegalArgumentException("未配置允许的本地目录白名单（skillproof.runner.allowed-local-roots）");
            }
            boolean within = allowedRoots.stream().anyMatch(target::startsWith);
            if (!within) {
                throw new IllegalArgumentException("本地目录不在允许的白名单内");
            }
            return;
        }
        if (url.startsWith("/") || url.matches("^[A-Za-z]:[\\\\/].*")) {
            throw new IllegalArgumentException("不支持绝对本地路径，仅支持 fixture:// 与 http(s):// 仓库");
        }
        throw new IllegalArgumentException("不支持的仓库地址（仅支持 fixture:// 示例项目、http(s):// 仓库）");
    }

    private void validateHttp(String url) {
        URI uri;
        try {
            uri = URI.create(url);
        } catch (Exception e) {
            throw new IllegalArgumentException("仓库地址格式非法");
        }
        String host = uri.getHost();
        if (host == null || host.isBlank()) {
            throw new IllegalArgumentException("仓库地址缺少主机名");
        }
        String normalizedHost = host.toLowerCase(Locale.ROOT);
        if (!allowedGitHosts.isEmpty() && allowedGitHosts.stream()
                .noneMatch(a -> normalizedHost.equals(a) || normalizedHost.endsWith("." + a))) {
            throw new IllegalArgumentException("仓库主机不在允许的 Git 主机白名单内");
        }
        InetAddress[] addresses;
        try {
            addresses = resolver.resolve(host);
        } catch (Exception e) {
            throw new IllegalArgumentException("仓库地址域名无法解析，已拒绝");
        }
        if (addresses == null || addresses.length == 0) {
            throw new IllegalArgumentException("仓库地址域名无法解析，已拒绝");
        }
        for (InetAddress address : addresses) {
            if (isBlocked(address)) {
                throw new IllegalArgumentException("仓库地址指向内网/本机地址，已拒绝");
            }
        }
    }

    private boolean isBlocked(InetAddress address) {
        if (address.isAnyLocalAddress() || address.isLoopbackAddress() || address.isLinkLocalAddress()
                || address.isSiteLocalAddress() || address.isMulticastAddress()) {
            return true;
        }
        byte[] bytes = address.getAddress();
        if (bytes.length == 4) {
            return isBlockedV4(bytes[0] & 0xff, bytes[1] & 0xff, bytes[2] & 0xff, bytes[3] & 0xff);
        }
        if (bytes.length == 16) {
            if ((bytes[0] & 0xfe) == 0xfc) {
                return true;
            }
            boolean allZero = true;
            for (byte b : bytes) {
                if (b != 0) {
                    allZero = false;
                    break;
                }
            }
            if (allZero) {
                return true;
            }
            boolean mapped = true;
            for (int i = 0; i < 10; i++) {
                if (bytes[i] != 0) {
                    mapped = false;
                    break;
                }
            }
            if (mapped && (bytes[10] & 0xff) == 0xff && (bytes[11] & 0xff) == 0xff) {
                return isBlockedV4(bytes[12] & 0xff, bytes[13] & 0xff, bytes[14] & 0xff, bytes[15] & 0xff);
            }
        }
        return false;
    }

    private boolean isBlockedV4(int a, int b, int c, int d) {
        if (a == 0 || a == 127 || a == 10) {
            return true;
        }
        if (a == 172 && b >= 16 && b <= 31) {
            return true;
        }
        if (a == 192 && b == 168) {
            return true;
        }
        if (a == 169 && b == 254) {
            return true;
        }
        if (a == 100 && b >= 64 && b <= 127) {
            return true;
        }
        return a == 255 && b == 255 && c == 255 && d == 255;
    }

    /** 日志脱敏：去掉 URL 中的用户凭据、查询串与片段，避免把带凭据的 repoUrl 完整写日志。 */
    public static String sanitizeForLog(String repoUrl) {
        if (repoUrl == null) {
            return "";
        }
        try {
            if (repoUrl.startsWith("http://") || repoUrl.startsWith("https://")) {
                URI u = URI.create(repoUrl);
                String host = u.getHost() == null ? "" : u.getHost();
                String path = u.getPath() == null ? "" : u.getPath();
                return u.getScheme() + "://" + host + path;
            }
        } catch (Exception ignore) {
            // fall through
        }
        int cut = repoUrl.length();
        int q = repoUrl.indexOf('?');
        int h = repoUrl.indexOf('#');
        if (q >= 0) {
            cut = Math.min(cut, q);
        }
        if (h >= 0) {
            cut = Math.min(cut, h);
        }
        return repoUrl.substring(0, cut);
    }

    private static List<Path> parseRoots(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        List<Path> roots = new ArrayList<>();
        for (String part : csv.split(",")) {
            if (part == null || part.isBlank()) {
                continue;
            }
            try {
                roots.add(Path.of(part.trim()).toAbsolutePath().normalize());
            } catch (Exception ignore) {
                // 非法根目录忽略
            }
        }
        return roots;
    }

    private static List<String> parseHosts(String csv) {
        if (csv == null || csv.isBlank()) {
            return List.of();
        }
        List<String> hosts = new ArrayList<>();
        for (String part : csv.split(",")) {
            if (part == null || part.isBlank()) {
                continue;
            }
            hosts.add(part.trim().toLowerCase(Locale.ROOT));
        }
        return hosts;
    }
}