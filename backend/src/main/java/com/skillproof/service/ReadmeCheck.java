package com.skillproof.service;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * 真实 README 规范检查：读取工作区根目录的 README.md 或 README，验证文件存在、非空、
 * 且包含可验证的安装/运行说明。仅允许读取工作区内文件，防止路径越界。
 */
public final class ReadmeCheck {

    private static final List<String> CANDIDATES = List.of("README.md", "README");

    private static final List<String> RUN_INSTRUCTION_PATTERNS = List.of(
            "npm install", "npm run", "npm start", "yarn install", "yarn dev",
            "pnpm install", "pnpm dev", "mvn ", "gradle", "启动", "运行", "安装",
            "quick start", "getting started", "快速开始");

    private ReadmeCheck() {
    }

    public record Result(boolean found, String fileName, int charCount, boolean hasRunInstruction,
                         boolean valid, String evidence, String comment) {
    }

    public static Result check(Path workspace) {
        if (workspace == null) {
            return missing();
        }
        Path root = workspace.toAbsolutePath().normalize();
        for (String name : CANDIDATES) {
            Path target = root.resolve(name).normalize();
            // 越界保护：README 只能位于工作区内
            if (!target.startsWith(root)) {
                continue;
            }
            if (!Files.isRegularFile(target)) {
                continue;
            }
            try {
                String content = Files.readString(target, StandardCharsets.UTF_8);
                int chars = content.length();
                boolean nonEmpty = !content.isBlank();
                boolean hasRun = hasRunInstruction(content);
                boolean valid = nonEmpty && hasRun;
                String evidence = String.format(
                        "真实读取 README：文件=%s，字符数=%d，非空=%s，包含运行/安装说明=%s",
                        name, chars, nonEmpty, hasRun);
                String comment = valid
                        ? "README 规范检查通过：文件存在、内容非空且包含可验证的运行/安装说明。"
                        : "README 存在但内容为空或未包含运行/安装说明，本项记 0。";
                return new Result(true, name, chars, hasRun, valid, evidence, comment);
            } catch (Exception e) {
                return new Result(true, name, 0, false, false,
                        "真实读取 README 失败：" + e.getClass().getSimpleName(), "README 读取失败，本项记 0。");
            }
        }
        return missing();
    }

    public static boolean hasRunInstruction(String content) {
        if (content == null || content.isBlank()) {
            return false;
        }
        String lower = content.toLowerCase(Locale.ROOT);
        for (String pattern : RUN_INSTRUCTION_PATTERNS) {
            if (lower.contains(pattern.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private static Result missing() {
        return new Result(false, null, 0, false, false,
                "未找到 README（检查工作区根目录 README.md / README）",
                "未找到 README，本项记 0。");
    }
}