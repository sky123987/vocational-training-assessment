package com.skillproof.service;

import java.io.File;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.stream.Stream;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;

import com.skillproof.domain.EvidenceArtifact;
import com.skillproof.repo.EvidenceArtifactRepository;
import com.skillproof.service.evidence.EvidenceStorage;
import com.skillproof.service.rubric.Rubric;
import com.skillproof.service.rubric.RubricCatalog;
import com.skillproof.service.rubric.RubricDimension;
import com.skillproof.service.rubric.RubricItem;
import com.skillproof.service.rubric.RubricMetricCapabilities;
import com.skillproof.service.rubric.RubricScoringPolicy;

/**
 * 真实 Runner（fixture-first）：
 * - fixture://<name> 从 backend/src/test/resources/fixtures/<name> 复制
 * - file:///abs/path 复制本地目录
 * - https:// 尝试 git clone（失败明确 FAILED）
 * 之后执行 npm install/build、启动本地 server、用 Playwright/Edge/Chrome 真实截图，
 * 证据落本地存储，按 rubric 以真实检查结果打分。
 */
@Service
@ConditionalOnProperty(name = "skillproof.engine.mode", havingValue = "runner")
public class RunnerEvaluationEngine implements EvaluationEngine {

    private static final Logger log = LoggerFactory.getLogger(RunnerEvaluationEngine.class);
    /** 统一的日志写入上限（1MB），pumpLog 实时写与 trim 截断共用同一常量，避免口径不一致。 */
    static final long LOG_BYTE_LIMIT = 1_048_576L;
    /** 等待 pump 线程结束的有界超时，避免为等待日志而阻塞主评测超时机制。 */
    private static final long PUMP_JOIN_TIMEOUT_MS = 15_000L;
    /** Process 与其日志 pump 线程的关联，保证 runProcess/kill 后可等待对应日志线程收尾。 */
    private static final ConcurrentHashMap<Process, Thread> PUMP_THREADS = new ConcurrentHashMap<>();

    private final EvaluationPersistenceService persistence;
    private final RubricCatalog rubricCatalog;
    private final EvidenceArtifactRepository evidenceRepository;
    private final EvidenceStorage evidenceStorage;
    private final RepoUrlPolicy repoUrlPolicy;

    @Value("${skillproof.runner.enabled:true}")
    private boolean enabled;
    @Value("${skillproof.runner.fixtures-dir:src/test/resources/fixtures}")
    private String fixturesDir;
    @Value("${skillproof.runner.work-dir:./data/evidence}")
    private String workDir;
    @Value("${skillproof.runner.timeout-seconds:150}")
    private int timeoutSeconds;
    @Value("${skillproof.runner.node-command:node}")
    private String nodeCommand;
    @Value("${skillproof.runner.npm-command:npm}")
    private String npmCommand;
    @Value("${skillproof.runner.playwright-enabled:true}")
    private boolean playwrightEnabled;

    public RunnerEvaluationEngine(EvaluationPersistenceService persistence,
                                  RubricCatalog rubricCatalog,
                                  EvidenceArtifactRepository evidenceRepository,
                                  EvidenceStorage evidenceStorage,
                                  RepoUrlPolicy repoUrlPolicy) {
        this.persistence = persistence;
        this.rubricCatalog = rubricCatalog;
        this.evidenceRepository = evidenceRepository;
        this.evidenceStorage = evidenceStorage;
        this.repoUrlPolicy = repoUrlPolicy;
    }

    @Override
    @Async("evaluationExecutor")
    public void evaluateAsync(Long submissionId) {
        long start = System.currentTimeMillis();
        Process server = null;
        Path submissionDir = null;
        try {
            if (!enabled) {
                throw new RunnerException("Runner 已禁用（skillproof.runner.enabled=false）");
            }
            persistence.markRunning(submissionId);
            EvaluationPersistenceService.EvalContext ctx = persistence.loadContext(submissionId);

            Path root = Path.of(workDir).toAbsolutePath().normalize();
            submissionDir = root.resolve(String.valueOf(submissionId)).normalize();
            if (!submissionDir.startsWith(root)) {
                throw new RunnerException("工作目录越界");
            }
            Path workspace = submissionDir.resolve("workspace");
            deleteIfExists(workspace);
            Files.createDirectories(workspace);

            Path buildLog = submissionDir.resolve("build.log");
            Path consoleLog = submissionDir.resolve("console.log");
            Files.deleteIfExists(buildLog);
            Files.deleteIfExists(consoleLog);

            copySource(ctx.repoUrl(), workspace, buildLog);

            boolean hasPackage = Files.isRegularFile(workspace.resolve("package.json"));
            if (hasPackage) {
                runCommand(List.of(npmCommand, "install", "--no-audit", "--no-fund", "--ignore-scripts"),
                        workspace, buildLog, "npm install");
                runCommand(List.of(npmCommand, "run", "build"), workspace, buildLog, "npm run build");
            }
            trim(buildLog);

            Path serveDir = Files.isDirectory(workspace.resolve("dist")) ? workspace.resolve("dist") : workspace;
            if (!Files.isRegularFile(serveDir.resolve("index.html"))) {
                throw new RunnerException("构建产物缺少 index.html，无法启动预览服务");
            }
            Path previewScript = submissionDir.resolve("skillproof-preview.mjs");
            writePreviewServer(previewScript);
            server = startProcess(List.of(nodeCommand, previewScript.toString(), serveDir.toString()),
                    workspace, consoleLog, "preview server");
            int port = waitPreviewPort(consoleLog, server, 30);
            String url = "http://127.0.0.1:" + port + "/";
            waitHttp200(url, 30);

            List<Path> screenshots = captureScreenshots(url, submissionDir);
            if (screenshots.size() < 3) {
                throw new RunnerException("截图数量不足（需要 3 个视口，实际 " + screenshots.size() + "）");
            }
            // 截图完成后先停止预览服务，并等待其日志 pump 线程结束，确保 console.log 尾部完整再落证据。
            killProcessTree(server);
            awaitPump(server, PUMP_JOIN_TIMEOUT_MS);
            server = null;
            trim(consoleLog);

            Map<String, Boolean> checks = inspect(serveDir, workspace, screenshots, hasPackage);
            List<EvidenceArtifact> artifacts = saveArtifacts(submissionId, submissionDir, screenshots, buildLog, consoleLog, checks);

            List<ItemResult> results = buildResults(ctx, checks, screenshots, artifacts, workspace);
            EvaluationSummary.Summary summaryCounts = EvaluationSummary.from(results);
            double total = 0.0;
            for (ItemResult r : results) {
                total += r.score() == null ? 0 : r.score();
            }
            total = round1(total);
            long duration = System.currentTimeMillis() - start;
            String summary;
            if (summaryCounts.autoScoredCount() == 0) {
                summary = String.format(
                        "Runner 真实评测完成：构建%s，启动成功，采集 3 张截图，证据文件 %d 个。0 项自动评分，%d 项待人工评分，暂无自动总分。",
                        checks.getOrDefault("build", false) ? "成功" : "已执行", artifacts.size(),
                        summaryCounts.manualRequiredCount());
            } else {
                summary = String.format(
                        "Runner 真实评测完成：构建%s，启动成功，采集 3 张截图，证据文件 %d 个。自动评分 %d 项，总分 %.1f / 100，另有 %d 项待人工评分。",
                        checks.getOrDefault("build", false) ? "成功" : "已执行", artifacts.size(),
                        summaryCounts.autoScoredCount(), total, summaryCounts.manualRequiredCount());
            }
            persistence.complete(submissionId, results, total, duration, summary);
            log.info("runner evaluation completed submissionId={} score={} artifacts={}", submissionId, total, artifacts.size());
        } catch (Exception e) {
            String message = e instanceof RunnerException ? e.getMessage() : ("Runner 异常：" + e.getClass().getSimpleName());
            if (submissionDir != null) {
                try {
                    saveFailureLog(submissionId, submissionDir, message);
                } catch (Exception ignore) {
                    // ignore
                }
            }
            persistence.markFailed(submissionId, message);
            log.warn("runner evaluation failed submissionId={} reason={}", submissionId, message);
        } finally {
            if (server != null) {
                killProcessTree(server);
                try {
                    awaitPump(server, PUMP_JOIN_TIMEOUT_MS);
                } catch (RunnerException e) {
                    // 主流程已失败时，兜底收尾失败仅告警，不掩盖原始失败原因。
                    log.warn("预览服务日志线程收尾告警：{}", e.getMessage());
                }
            }
        }
    }

    private void copySource(String repoUrl, Path workspace, Path buildLog) throws Exception {
        if (repoUrl == null || repoUrl.isBlank()) {
            throw new RunnerException("提交未填写 repoUrl");
        }
        try {
            repoUrlPolicy.validate(repoUrl);
        } catch (IllegalArgumentException e) {
            throw new RunnerException(e.getMessage());
        }
        if (repoUrl.startsWith("fixture://")) {
            String name = repoUrl.substring("fixture://".length());
            if (!name.matches("[A-Za-z0-9_-]+")) {
                throw new RunnerException("示例项目名称不合法：" + name);
            }
            Path fixturesRoot = Path.of(fixturesDir).toAbsolutePath().normalize();
            Path source = fixturesRoot.resolve(name).normalize();
            if (!source.startsWith(fixturesRoot) || !Files.isDirectory(source)) {
                throw new RunnerException("示例项目不存在：" + name);
            }
            copyDirectory(source, workspace);
            writeLog(buildLog, "示例项目已复制：" + name + System.lineSeparator());
            return;
        }
        if (repoUrl.startsWith("file://")) {
            Path source = Path.of(URI.create(repoUrl)).toAbsolutePath().normalize();
            if (!Files.isDirectory(source)) {
                throw new RunnerException("本地项目目录不存在：" + source.getFileName());
            }
            copyDirectory(source, workspace);
            writeLog(buildLog, "本地项目目录已复制" + System.lineSeparator());
            return;
        }
        if (repoUrl.startsWith("http://") || repoUrl.startsWith("https://")) {
            // clone 前再次执行地址策略，降低校验后 DNS 变化的风险；禁用 HTTP 重定向。
            try {
                repoUrlPolicy.validate(repoUrl);
            } catch (IllegalArgumentException e) {
                throw new RunnerException(e.getMessage());
            }
            runCommand(gitCloneCommand(repoUrl, workspace),
                    workspace.getParent(), buildLog, "仓库拉取");
            return;
        }
        throw new RunnerException("不支持的仓库地址（仅支持 fixture:// 示例项目、file:// 本地目录、http(s):// 仓库）");
    }

    static List<String> gitCloneCommand(String repoUrl, Path workspace) {
        return List.of("git", "-c", "http.followRedirects=false",
                "clone", "--depth", "1", repoUrl, workspace.toString());
    }

    private void runCommand(List<String> command, Path dir, Path logFile, String stage) throws Exception {
        Process process = startProcess(command, dir, logFile, stage);
        boolean ok = process.waitFor(timeoutSeconds, java.util.concurrent.TimeUnit.SECONDS);
        if (!ok) {
            killProcessTree(process);
            awaitPump(process, PUMP_JOIN_TIMEOUT_MS);
            throw new RunnerException(stage + " 超时（>" + timeoutSeconds + "s）");
        }
        // 进程结束后必须等待其日志 pump 线程收尾，避免后续 trim/读取与写入并发。
        awaitPump(process, PUMP_JOIN_TIMEOUT_MS);
        if (process.exitValue() != 0) {
            throw new RunnerException(stage + " 失败（exit=" + process.exitValue() + "），详见 build.log");
        }
    }

    private void waitHttp200(String url, int seconds) throws Exception {
        for (int i = 0; i < seconds; i++) {
            try {
                HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
                conn.setConnectTimeout(2000);
                conn.setReadTimeout(2000);
                int code = conn.getResponseCode();
                if (code == 200) {
                    return;
                }
            } catch (Exception ignore) {
                // retry
            }
            Thread.sleep(1000);
        }
        throw new RunnerException("预览服务未在 " + seconds + "s 内返回 200：" + url);
    }

    private Path findPlaywrightProject(Path submissionDir) {
        List<Path> candidates = new ArrayList<>();
        candidates.add(Path.of("frontend").toAbsolutePath());
        candidates.add(Path.of("..", "frontend").toAbsolutePath());
        candidates.add(submissionDir);
        for (Path candidate : candidates) {
            if (Files.isDirectory(candidate.resolve("node_modules/playwright"))
                    || Files.isDirectory(candidate.resolve("node_modules/@playwright"))) {
                return candidate;
            }
        }
        return submissionDir;
    }

    private List<Path> captureScreenshots(String url, Path submissionDir) throws Exception {
        String browser = findBrowser();
        if (browser == null && !playwrightEnabled) {
            throw new RunnerException("未找到可用浏览器（Playwright/Edge/Chrome），无法截图");
        }
        Path workspace = submissionDir.resolve("workspace");
        Path serveDir = Files.isDirectory(workspace.resolve("dist")) ? workspace.resolve("dist") : workspace;
        Path playwrightDir = findPlaywrightProject(submissionDir);
        String fileUrl = serveDir.resolve("index.html").toUri().toString();
        boolean useFileUrl = false;
        int[][] viewports = {{1440, 900}, {768, 1024}, {375, 812}};
        String[] names = {"screenshot-1440.png", "screenshot-768.png", "screenshot-375.png"};
        List<Path> files = new ArrayList<>();
        for (int i = 0; i < viewports.length; i++) {
            Path out = submissionDir.resolve(names[i]);
            Files.deleteIfExists(out);
            String target = useFileUrl ? fileUrl : url;
            boolean ok = false;
            if (playwrightEnabled && !useFileUrl) {
                try {
                    runProcess(List.of("npx", "--no-install", "playwright", "screenshot",
                                    "--viewport-size=" + viewports[i][0] + "," + viewports[i][1], target, out.toString()),
                            playwrightDir, submissionDir.resolve("console.log"), "playwright screenshot", 30);
                    ok = Files.isRegularFile(out) && Files.size(out) > 0;
                } catch (Exception ignore) {
                    ok = false;
                }
            }
            if (!ok && browser != null) {
                ok = browserScreenshot(browser, target, out, viewports[i][0], viewports[i][1], submissionDir);
            }
            if (!ok && !useFileUrl) {
                useFileUrl = true;
                if (browser != null) {
                    ok = browserScreenshot(browser, fileUrl, out, viewports[i][0], viewports[i][1], submissionDir);
                }
            }
            if (ok) {
                files.add(out);
            }
        }
        return files;
    }

    private boolean browserScreenshot(String browser, String target, Path out, int width, int height,
                                      Path submissionDir) {
        try {
            Path profile = submissionDir.resolve("browser-profile").toAbsolutePath();
            runProcess(List.of(browser, "--headless=new", "--disable-gpu", "--hide-scrollbars",
                            "--no-first-run", "--no-default-browser-check",
                            "--user-data-dir=" + profile,
                            "--window-size=" + width + "," + height,
                            "--screenshot=" + out.toAbsolutePath(), target),
                    submissionDir, submissionDir.resolve("console.log"), "browser screenshot", 30);
        } catch (Exception ignore) {
            return false;
        }
        try {
            return Files.isRegularFile(out) && Files.size(out) > 0;
        } catch (Exception e) {
            return false;
        }
    }

    private void runProcess(List<String> command, Path dir, Path logFile, String stage, int seconds) throws Exception {
        Process process = startProcess(command, dir, logFile, stage);
        boolean ok = process.waitFor(seconds, java.util.concurrent.TimeUnit.SECONDS);
        if (!ok) {
            killProcessTree(process);
            awaitPump(process, PUMP_JOIN_TIMEOUT_MS);
            throw new RunnerException(stage + " 超时（>" + seconds + "s）");
        }
        // 进程结束后必须等待其日志 pump 线程收尾，保证日志尾部已写入。
        awaitPump(process, PUMP_JOIN_TIMEOUT_MS);
        if (process.exitValue() != 0) {
            throw new RunnerException(stage + " 失败（exit=" + process.exitValue() + "）");
        }
    }

    private Map<String, Boolean> inspect(Path serveDir, Path workspace, List<Path> screenshots, boolean hasPackage)
            throws Exception {
        String html = readBuiltText(serveDir);
        String lower = html.toLowerCase(Locale.ROOT);
        boolean readme = ReadmeCheck.check(workspace).found();
        return Map.of(
                "screenshots", screenshots.size() >= 3,
                "search", lower.contains("search") || lower.contains("搜索"),
                "cart", lower.contains("cart") || lower.contains("加入购物车"),
                "empty", lower.contains("empty") || lower.contains("空"),
                "build", Files.isRegularFile(serveDir.resolve("index.html")),
                "readme", readme);
    }

    static Process startProcess(List<String> command, Path dir, Path logFile, String stage) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(commandFor(command))
                .directory(dir.toFile())
                .redirectErrorStream(true);
        pb.environment().putIfAbsent("CI", "true");
        pb.environment().putIfAbsent("NODE_OPTIONS", "--max-old-space-size=512");
        Process process;
        try {
            process = pb.start();
        } catch (java.io.IOException e) {
            // 不输出完整命令，避免仓库 URL 中的凭据进入日志。
            throw new RunnerException(stage + " 启动失败：" + command.get(0) + " 不可执行或不存在");
        }
        Thread pump = new Thread(() -> pumpLog(process, logFile), "runner-log-" + process.pid());
        pump.setDaemon(true);
        PUMP_THREADS.put(process, pump);
        pump.start();
        return process;
    }

    /** 实时读取子进程输出并写入日志，超过统一上限后丢弃后续内容（仍持续读取，避免子进程阻塞）。 */
    static void pumpLog(Process process, Path logFile) {
        long maxBytes = LOG_BYTE_LIMIT;
        long written = 0;
        boolean truncated = false;
        try (java.io.InputStream in = process.getInputStream();
             java.io.OutputStream out = Files.newOutputStream(logFile,
                     StandardOpenOption.CREATE, StandardOpenOption.APPEND)) {
            written = Files.exists(logFile) ? Files.size(logFile) : 0;
            if (written > maxBytes) {
                written = maxBytes;
            }
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) != -1) {
                if (written < maxBytes) {
                    int len = (int) Math.min(read, maxBytes - written);
                    out.write(buffer, 0, len);
                    written += len;
                    out.flush();
                } else if (!truncated) {
                    out.write(("\n...日志已超过 " + (maxBytes / (1024 * 1024)) + "MB，后续输出已截断...\n")
                            .getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    truncated = true;
                }
            }
        } catch (Exception ignore) {
            // 日志读取失败不影响评测流程
        } finally {
            // 线程结束时幂等摘除映射，避免超时/异常路径残留引用。
            PUMP_THREADS.remove(process);
        }
    }

    /**
     * 等待指定 Process 的日志 pump 线程结束（有界超时），确保日志尾部写完后再截断/读取/落证据。
     * 超时后先关闭进程输入流解除阻塞并再有限等待；仍无法收尾则抛出异常让本次评测失败，
     * 避免保存可能不完整的日志后声称成功。
     */
    static void awaitPump(Process process, long timeoutMs) {
        boolean settled = awaitPumpInternal(process, timeoutMs, RunnerEvaluationEngine::closeProcessInputQuietly);
        if (!settled && process != null) {
            throw new RunnerException("Runner 日志线程无法收尾：pid=" + process.pid()
                    + "，为避免保存不完整日志，本次评测失败");
        }
    }

    /**
     * pump 收尾内核（可测试）：先有界等待，超时则执行 unblock 解除阻塞并再次有限等待，返回是否已收尾。
     * finally 中幂等清理 PUMP_THREADS，避免超时/异常路径残留映射。
     */
    static boolean awaitPumpInternal(Process process, long timeoutMs,
                                     java.util.function.Consumer<Process> unblock) {
        if (process == null) {
            return true;
        }
        Thread pump = PUMP_THREADS.remove(process);
        if (pump == null) {
            return true;
        }
        try {
            pump.join(Math.max(1L, timeoutMs));
            if (pump.isAlive()) {
                log.warn("Runner 日志线程未在 {}ms 内结束，关闭输入流解除阻塞后重试，pid={}", timeoutMs, process.pid());
                try {
                    if (unblock != null) {
                        unblock.accept(process);
                    }
                } catch (Exception e) {
                    log.warn("Runner 日志线程解除阻塞失败：pid={}", process.pid());
                }
                pump.join(Math.max(1L, Math.min(timeoutMs, 5_000L)));
            }
            return !pump.isAlive();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return !pump.isAlive();
        } finally {
            PUMP_THREADS.remove(process);
        }
    }

    /** 安静关闭子进程输入流，用于解除 pump 线程的阻塞读取。 */
    static void closeProcessInputQuietly(Process process) {
        if (process == null) {
            return;
        }
        try {
            process.getInputStream().close();
        } catch (Exception ignore) {
            // 忽略关闭失败
        }
    }

    /** 先终止全部后代进程，再终止父进程，并限时等待，避免 cmd.exe/npm 子进程残留。 */
    static void killProcessTree(Process process) {
        if (process == null) {
            return;
        }
        List<ProcessHandle> descendants = process.descendants().toList();
        descendants.forEach(ProcessHandle::destroyForcibly);
        process.destroyForcibly();
        try {
            process.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    /** 等待 Node 预览服务通过 port=0 由操作系统分配端口，并从日志读取实际端口。 */
    private int waitPreviewPort(Path logFile, Process process, int timeoutSeconds) throws Exception {
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        while (System.currentTimeMillis() < deadline) {
            if (!process.isAlive()) {
                throw new RunnerException("预览服务启动失败（进程已退出）");
            }
            if (Files.isRegularFile(logFile)) {
                String text = Files.readString(logFile, StandardCharsets.UTF_8);
                Integer port = parsePreviewPort(text);
                if (port != null) {
                    return port;
                }
            }
            Thread.sleep(200L);
        }
        throw new RunnerException("预览服务未在 " + timeoutSeconds + " 秒内报告监听端口");
    }

    /** 仅接受完整行（含换行）的端口标记，避免把写入中的半行数字误当作端口。 */
    static Integer parsePreviewPort(String text) {
        if (text == null) {
            return null;
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("(?m)^SKILLPROOF_PREVIEW_PORT=(\\d+)\\r?\\n")
                .matcher(text);
        return matcher.find() ? Integer.valueOf(matcher.group(1)) : null;
    }

    private static List<String> commandFor(List<String> command) {
        if (command == null || command.isEmpty() || !isWindows()) {
            return command;
        }
        String first = command.get(0);
        String lower = first.toLowerCase(Locale.ROOT);
        boolean needsShell = lower.equals("npm") || lower.equals("npx")
                || lower.endsWith(".cmd") || lower.endsWith(".bat") || lower.endsWith(".ps1");
        if (!needsShell) {
            return command;
        }
        List<String> wrapped = new ArrayList<>();
        wrapped.add("cmd.exe");
        wrapped.add("/c");
        if (lower.endsWith(".ps1")) {
            wrapped.add(first.substring(0, first.length() - 4) + ".cmd");
        } else {
            wrapped.add(first);
        }
        wrapped.addAll(command.subList(1, command.size()));
        return wrapped;
    }

    private static boolean isWindows() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private void writePreviewServer(Path target) throws Exception {
        Files.createDirectories(target.getParent());
        String script = """
                import http from 'node:http';
                import fs from 'node:fs';
                import path from 'node:path';

                const root = path.resolve(process.argv[2]);
                const types = {
                  '.html': 'text/html; charset=utf-8',
                  '.js': 'text/javascript; charset=utf-8',
                  '.mjs': 'text/javascript; charset=utf-8',
                  '.css': 'text/css; charset=utf-8',
                  '.json': 'application/json; charset=utf-8',
                  '.png': 'image/png',
                  '.jpg': 'image/jpeg',
                  '.jpeg': 'image/jpeg',
                  '.svg': 'image/svg+xml',
                  '.ico': 'image/x-icon',
                  '.woff2': 'font/woff2'
                };

                const server = http.createServer((req, res) => {
                  let pathname;
                  try {
                    pathname = decodeURIComponent(new URL(req.url, 'http://localhost').pathname);
                  } catch (e) {
                    res.writeHead(400, { 'Content-Type': 'text/plain; charset=utf-8' });
                    res.end('bad request');
                    return;
                  }
                  const relative = pathname === '/' ? 'index.html' : pathname.replace(/^\\/+/, '');
                  let target = path.resolve(root, relative);
                  if (!(target === root || target.startsWith(root + path.sep))) {
                    res.writeHead(403, { 'Content-Type': 'text/plain; charset=utf-8' });
                    res.end('forbidden');
                    return;
                  }
                  try {
                    if (fs.statSync(target).isDirectory()) {
                      target = path.join(target, 'index.html');
                    }
                  } catch (e) {
                    if (!path.extname(target)) {
                      target = path.join(root, 'index.html');
                    }
                  }
                  fs.readFile(target, (err, data) => {
                    if (err) {
                      res.writeHead(404, { 'Content-Type': 'text/plain; charset=utf-8' });
                      res.end('not found');
                      return;
                    }
                    res.writeHead(200, { 'Content-Type': types[path.extname(target).toLowerCase()] || 'application/octet-stream' });
                    res.end(data);
                  });
                });
                // 端口由操作系统分配（port=0），仅绑定 127.0.0.1，并把实际端口回传给 Java，避免并发冲突。
                server.listen(0, '127.0.0.1', () => {
                  const address = server.address();
                  console.log(`SKILLPROOF_PREVIEW_PORT=${address.port}`);
                  console.log(`preview server listening on http://127.0.0.1:${address.port}/ root=${root}`);
                });
                """;
        Files.writeString(target, script, StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
    }

    private String readBuiltText(Path dir) throws Exception {
        StringBuilder sb = new StringBuilder();
        if (!Files.isDirectory(dir)) {
            return "";
        }
        try (Stream<Path> walk = Files.walk(dir, 6)) {
            for (Path p : walk.toList()) {
                if (!Files.isRegularFile(p)) {
                    continue;
                }
                String name = p.getFileName().toString().toLowerCase(Locale.ROOT);
                if (name.endsWith(".html") || name.endsWith(".js") || name.endsWith(".mjs")
                        || name.endsWith(".css") || name.endsWith(".json")) {
                    sb.append(readIfExists(p));
                }
            }
        }
        return sb.toString();
    }

    private List<EvidenceArtifact> saveArtifacts(Long submissionId, Path submissionDir, List<Path> screenshots,
                                                 Path buildLog, Path consoleLog, Map<String, Boolean> checks) throws Exception {
        List<EvidenceArtifact> artifacts = new ArrayList<>();
        for (Path shot : screenshots) {
            artifacts.add(saveArtifact(submissionId, "screenshot", shot.getFileName().toString(),
                    Files.readAllBytes(shot), "image/png"));
        }
        if (Files.isRegularFile(buildLog)) {
            artifacts.add(saveArtifact(submissionId, "log", "build.log", Files.readAllBytes(buildLog), "text/plain"));
        }
        if (Files.isRegularFile(consoleLog)) {
            artifacts.add(saveArtifact(submissionId, "log", "console.log", Files.readAllBytes(consoleLog), "text/plain"));
        }
        String report = "checks=" + checks + System.lineSeparator()
                + "screenshots=" + screenshots.stream().map(p -> p.getFileName().toString()).toList()
                + System.lineSeparator();
        artifacts.add(saveArtifact(submissionId, "test-report", "test-report.txt",
                report.getBytes(StandardCharsets.UTF_8), "text/plain"));
        return artifacts;
    }

    private EvidenceArtifact saveArtifact(Long submissionId, String type, String name, byte[] data, String contentType) {
        EvidenceStorage.StoredEvidence stored = evidenceStorage.save(submissionId, name, data, contentType);
        EvidenceArtifact artifact = new EvidenceArtifact();
        artifact.setSubmissionId(submissionId);
        artifact.setType(type);
        artifact.setFileName(name);
        artifact.setStorageKey(stored.storageKey());
        artifact.setContentType(contentType);
        artifact.setSizeBytes(stored.sizeBytes());
        artifact.setSha256(stored.sha256());
        return evidenceRepository.save(artifact);
    }

    private void saveFailureLog(Long submissionId, Path submissionDir, String message) throws Exception {
        Path failure = submissionDir.resolve("failure.log");
        Files.createDirectories(submissionDir);
        Files.writeString(failure, message + System.lineSeparator(), StandardCharsets.UTF_8,
                StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
        saveArtifact(submissionId, "log", "failure.log", Files.readAllBytes(failure), "text/plain");
    }

    private List<ItemResult> buildResults(EvaluationPersistenceService.EvalContext ctx, Map<String, Boolean> checks,
                                          List<Path> screenshots, List<EvidenceArtifact> artifacts, Path workspace) {
        Rubric rubric = rubricCatalog.parse(ctx.rubricJson());
        List<ItemResult> results = new ArrayList<>();
        int order = 0;
        for (RubricDimension dim : rubric.dimensions()) {
            for (RubricItem item : dim.items()) {
                Outcome out = evaluateItem(ctx, item, checks, artifacts, workspace);
                results.add(new ItemResult(dim.code(), dim.name(), item.code(), item.name(),
                        dim.weight(), out.score(), item.max(), out.evidence(), out.comment(),
                        out.source(), out.confidence(), order++, out.status(), out.reason()));
            }
        }
        return results;
    }

    /** 单个观测点的评估结果：status = AUTO_EVALUATED / MANUAL_REQUIRED。 */
    private record Outcome(Double score, String evidence, String comment, String source,
                           Double confidence, String status, String reason) {
    }

    private Outcome evaluateItem(EvaluationPersistenceService.EvalContext ctx, RubricItem item,
                                 Map<String, Boolean> checks, List<EvidenceArtifact> artifacts, Path workspace) {
        // 先判断 metric：Manual / Review / 未知 / 当前 Runner 未真实实现的指标，一律待人工评分，
        // 不得用截图存在或关键字匹配冒充 SSIM / Playwright / Static Analysis 等真实能力。
        RubricScoringPolicy.Decision decision = RubricScoringPolicy.decideRunner(item.metric(), item.code());
        if (!"AUTO_EVALUATED".equals(decision.status())) {
            return manual(decision.reason(), artifacts);
        }
        String normalized = RubricMetricCapabilities.normalize(item.metric());
        if ("readme".equals(normalized)) {
            ReadmeCheck.Result result = ReadmeCheck.check(workspace);
            double scoreValue = result.valid() ? item.max() : 0.0;
            return new Outcome(round1(scoreValue), result.evidence(), result.comment(),
                    "RUNNER", 1.0, "AUTO_EVALUATED", null);
        }
        // 仅当某指标确实被真实实现时才允许自动评分；当前仅 README 达到真实自动评定语义。
        return auto(0.0, "Runner 已执行真实检查但未配置自动评分规则", "该项未生成自动分数。");
    }

    private Outcome auto(double score, String evidence, String comment) {
        return new Outcome(round1(score), evidence, comment, "RUNNER", 0.9, "AUTO_EVALUATED", null);
    }

    private Outcome manual(String reason, List<EvidenceArtifact> artifacts) {
        StringBuilder ev = new StringBuilder("待人工评分：").append(reason);
        if (artifacts != null && !artifacts.isEmpty()) {
            java.util.LinkedHashSet<String> names = new java.util.LinkedHashSet<>();
            for (EvidenceArtifact a : artifacts) {
                if (a.getFileName() != null) {
                    names.add(a.getFileName());
                }
            }
            if (!names.isEmpty()) {
                ev.append("；可参考证据文件：");
                int n = 0;
                for (String name : names) {
                    if (n >= 8) {
                        break;
                    }
                    if (n > 0) {
                        ev.append("、");
                    }
                    ev.append(name);
                    n++;
                }
            }
        }
        return new Outcome(0.0, ev.toString(), "该项当前无法由 Runner 真实自动评估，需教师人工评分。",
                "MANUAL", null, "MANUAL_REQUIRED", reason);
    }

    private String findBrowser() {
        String env = System.getenv("CHROME_PATH");
        List<String> candidates = new ArrayList<>();
        if (env != null && !env.isBlank()) {
            candidates.add(env);
        }
        candidates.add("C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe");
        candidates.add("C:/Program Files/Microsoft/Edge/Application/msedge.exe");
        candidates.add("C:/Program Files/Google/Chrome/Application/chrome.exe");
        candidates.add("C:/Program Files (x86)/Google/Chrome/Application/chrome.exe");
        for (String c : candidates) {
            if (Files.isRegularFile(Path.of(c))) {
                return c;
            }
        }
        return null;
    }

    private void copyDirectory(Path source, Path target) throws Exception {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path p : walk.toList()) {
                Path rel = source.relativize(p);
                if (rel.toString().startsWith("node_modules") || rel.toString().startsWith(".git")) {
                    continue;
                }
                Path dest = target.resolve(rel.toString());
                if (!dest.normalize().startsWith(target.normalize())) {
                    throw new RunnerException("复制路径越界");
                }
                if (Files.isDirectory(p)) {
                    Files.createDirectories(dest);
                } else {
                    Files.createDirectories(dest.getParent());
                    Files.copy(p, dest, StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private void deleteIfExists(Path dir) throws Exception {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(dir)) {
            walk.sorted(Comparator.reverseOrder()).forEach(p -> {
                try {
                    Files.deleteIfExists(p);
                } catch (Exception ignore) {
                    // ignore
                }
            });
        }
    }

    private void writeLog(Path file, String text) throws Exception {
        Files.createDirectories(file.getParent());
        Files.writeString(file, text, StandardCharsets.UTF_8, StandardOpenOption.CREATE, StandardOpenOption.APPEND);
    }

    private void trim(Path logFile) throws Exception {
        if (Files.isRegularFile(logFile) && Files.size(logFile) > LOG_BYTE_LIMIT) {
            byte[] all = Files.readAllBytes(logFile);
            Files.write(logFile, java.util.Arrays.copyOf(all, (int) LOG_BYTE_LIMIT));
        }
    }

    private String readIfExists(Path path) throws Exception {
        return Files.isRegularFile(path) ? Files.readString(path, StandardCharsets.UTF_8) : "";
    }

    private String shortHash(String sha) {
        if (sha == null) {
            return "-";
        }
        return sha.length() > 12 ? sha.substring(0, 12) : sha;
    }

    private double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}