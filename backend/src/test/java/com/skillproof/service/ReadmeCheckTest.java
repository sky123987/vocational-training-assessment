package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReadmeCheckTest {

    @Test
    void readmeWithRunInstructionsIsAutoScored(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("README.md"),
                "# Demo\n\nnpm install\nnpm run build\nnpm run dev\n", StandardCharsets.UTF_8);
        ReadmeCheck.Result result = ReadmeCheck.check(workspace);
        assertTrue(result.found());
        assertTrue(result.hasRunInstruction());
        assertTrue(result.valid());
        assertTrue(result.evidence().startsWith("真实读取 README"));
        assertTrue(result.evidence().contains("README.md"));
        assertTrue(result.evidence().contains("包含运行/安装说明=true"));
    }

    @Test
    void missingReadmeIsRealZero(@TempDir Path workspace) {
        ReadmeCheck.Result result = ReadmeCheck.check(workspace);
        assertFalse(result.found());
        assertFalse(result.valid());
        assertTrue(result.evidence().contains("未找到 README"));
    }

    @Test
    void readmeWithoutRunInstructionsIsNotValid(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("README.md"), "This project has no instructions.", StandardCharsets.UTF_8);
        ReadmeCheck.Result result = ReadmeCheck.check(workspace);
        assertTrue(result.found());
        assertFalse(result.hasRunInstruction());
        assertFalse(result.valid());
    }

    @Test
    void readmeOutsideWorkspaceIsNotRead(@TempDir Path parent) throws Exception {
        Path workspace = Files.createDirectories(parent.resolve("workspace"));
        Files.writeString(parent.resolve("README.md"), "npm install\nnpm run dev", StandardCharsets.UTF_8);
        ReadmeCheck.Result result = ReadmeCheck.check(workspace);
        assertFalse(result.found());
        assertFalse(result.valid());
    }

    @Test
    void web101FixtureReadmeIsValid() {
        ReadmeCheck.Result result = ReadmeCheck.check(Path.of("src/test/resources/fixtures/web-101"));
        assertTrue(result.found());
        assertTrue(result.hasRunInstruction());
        assertTrue(result.valid());
    }
}