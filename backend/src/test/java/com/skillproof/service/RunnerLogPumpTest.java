package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * 验证日志 pump 线程与 Process 的关联：runProcess 结束前必须先等待 pump 完成，再读取/截断日志。
 * 因此 build.log 的尾部必须完整，且 pump 结束后文件大小稳定（不存在并发截断或尾部丢失）。
 * 依赖 node 生成大输出；无 node 环境时按 assume 跳过，不伪造成功。
 */
class RunnerLogPumpTest {

    @Test
    void pumpWaitsSoTailIsComplete(@TempDir Path temp) throws Exception {
        Path script = temp.resolve("emit.js");
        // 输出约为（上限 - 4KB）的填充数据，最后写入唯一尾标记后自然退出，整体不触发截断。
        Files.writeString(script, """
                const line = 'F'.repeat(1023) + '\\n';
                let total = 0;
                const target = 1048576 - 4096;
                while (total < target) {
                  process.stdout.write(line);
                  total += line.length;
                }
                process.stdout.write('TAIL_COMPLETE_MARKER_9f3a\\n');
                """, StandardCharsets.UTF_8);

        Path logFile = temp.resolve("build.log");
        Process process = startOrSkip(List.of("node", script.toString()), temp, logFile, "pump-tail");

        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "子进程应在超时内结束");
        assertEquals(0, process.exitValue(), "子进程应正常退出");
        // 关键：读取前先等待 pump 线程结束，模拟 runProcess 收尾顺序。
        RunnerEvaluationEngine.awaitPump(process, 10_000);

        assertTrue(Files.isRegularFile(logFile), "应生成 build.log");
        long sizeAfterJoin = Files.size(logFile);
        Thread.sleep(300);
        assertEquals(sizeAfterJoin, Files.size(logFile),
                "pump 结束后日志大小应稳定，不应存在并发续写/截断");

        String text = Files.readString(logFile, StandardCharsets.UTF_8);
        assertTrue(text.endsWith("TAIL_COMPLETE_MARKER_9f3a\n"),
                "日志尾部应完整包含结束标记，不能因未等待 pump 而丢尾");
        assertFalse(text.contains("后续输出已截断"), "接近上限（未超限）时不应触发截断");
    }

    @Test
    void pumpTruncatesBeyondLimitWithCompleteNotice(@TempDir Path temp) throws Exception {
        Path script = temp.resolve("overflow.js");
        // 输出明显超过日志上限，验证截断提示完整写出且 join 后不再变化。
        Files.writeString(script, """
                const line = 'G'.repeat(1023) + '\\n';
                let total = 0;
                const target = 1048576 + 200000;
                while (total < target) {
                  process.stdout.write(line);
                  total += line.length;
                }
                """, StandardCharsets.UTF_8);

        Path logFile = temp.resolve("build.log");
        Process process = startOrSkip(List.of("node", script.toString()), temp, logFile, "pump-overflow");

        assertTrue(process.waitFor(30, TimeUnit.SECONDS), "子进程应在超时内结束");
        RunnerEvaluationEngine.awaitPump(process, 10_000);

        long sizeAfterJoin = Files.size(logFile);
        Thread.sleep(300);
        assertEquals(sizeAfterJoin, Files.size(logFile), "pump 结束后日志大小应稳定");

        String text = Files.readString(logFile, StandardCharsets.UTF_8);
        assertTrue(text.contains("后续输出已截断"), "超过上限应写出完整的截断提示");
    }

    @Test
    void awaitPumpReturnsFalseWhenPumpStillAlive(@TempDir Path temp) throws Exception {
        Path script = temp.resolve("idle.js");
        Files.writeString(script, "setInterval(() => {}, 1000);\n", StandardCharsets.UTF_8);
        Process process;
        try {
            process = RunnerEvaluationEngine.startProcess(
                    List.of("node", script.toString()), temp, temp.resolve("build.log"), "pump-timeout");
        } catch (RunnerException e) {
            Assumptions.assumeTrue(false, "Node 不可用，跳过 pump 超时分支验收");
            return;
        }
        try {
            assertTrue(isPumpRegistered(process), "startProcess 后应登记 pump 线程");
            // 空 unblock 不解除阻塞：pump 仍存活，应返回 false，表示无法诚实收尾。
            boolean settled = RunnerEvaluationEngine.awaitPumpInternal(process, 300, p -> { });
            assertFalse(settled, "pump 仍存活时 awaitPumpInternal 应返回 false");
            assertFalse(isPumpRegistered(process), "超时路径也应清理 PUMP_THREADS 映射，避免内存泄漏");
        } finally {
            RunnerEvaluationEngine.killProcessTree(process);
            RunnerEvaluationEngine.closeProcessInputQuietly(process);
            RunnerEvaluationEngine.awaitPump(process, 5_000);
        }
    }

    private boolean isPumpRegistered(Process process) throws Exception {
        java.lang.reflect.Field field = RunnerEvaluationEngine.class.getDeclaredField("PUMP_THREADS");
        field.setAccessible(true);
        java.util.Map<?, ?> map = (java.util.Map<?, ?>) field.get(null);
        return map.containsKey(process);
    }

    private Process startOrSkip(List<String> command, Path dir, Path logFile, String stage) throws Exception {
        try {
            return RunnerEvaluationEngine.startProcess(command, dir, logFile, stage);
        } catch (RunnerException e) {
            Assumptions.assumeTrue(false, "Node 不可用，跳过 pump 日志验收");
            throw e; // 不可达，保证编译期返回类型
        }
    }
}