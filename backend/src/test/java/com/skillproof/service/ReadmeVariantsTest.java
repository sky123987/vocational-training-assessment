package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ReadmeVariantsTest {

    @Test
    void readmeWithoutMarkdownSuffixIsSupported(@TempDir Path workspace) throws Exception {
        Files.writeString(workspace.resolve("README"),
                "install: npm install\nrun: npm run dev\n", StandardCharsets.UTF_8);
        ReadmeCheck.Result result = ReadmeCheck.check(workspace);
        assertTrue(result.found());
        assertTrue(result.valid());
        assertTrue(result.evidence().contains("文件=README"));
    }
}