package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;

import org.junit.jupiter.api.Test;

class RunnerCodeDetailsTest {

    @Test
    void gitCloneDisablesHttpRedirectsAndKeepsDepthOne() {
        List<String> command = RunnerEvaluationEngine.gitCloneCommand(
                "https://example.com/repo.git", Path.of("workspace"));
        assertEquals("git", command.get(0));
        assertEquals("-c", command.get(1));
        assertEquals("http.followRedirects=false", command.get(2));
        assertEquals("clone", command.get(3));
        assertEquals("--depth", command.get(4));
        assertEquals("1", command.get(5));
        assertTrue(command.contains("https://example.com/repo.git"));
        assertTrue(command.contains("workspace"));
    }

    @Test
    void previewPortRequiresCompleteLine() {
        assertNull(RunnerEvaluationEngine.parsePreviewPort("SKILLPROOF_PREVIEW_PORT=12"));
        assertNull(RunnerEvaluationEngine.parsePreviewPort(
                "SKILLPROOF_PREVIEW_PORT=1234"));
        assertEquals(1234, RunnerEvaluationEngine.parsePreviewPort(
                "noise\nSKILLPROOF_PREVIEW_PORT=1234\nnext line"));
        assertEquals(65535, RunnerEvaluationEngine.parsePreviewPort(
                "SKILLPROOF_PREVIEW_PORT=65535\r\n"));
    }
}