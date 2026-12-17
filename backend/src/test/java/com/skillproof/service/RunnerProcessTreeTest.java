package com.skillproof.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.fail;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledOnOs;
import org.junit.jupiter.api.condition.OS;
import org.junit.jupiter.api.io.TempDir;

/**
 * 验证 killProcessTree 能终止 cmd.exe 派生的 Node 子进程并释放监听端口。
 * 无 Node 环境时跳过（assume），不伪造成功。
 */
class RunnerProcessTreeTest {

    @Test
    @EnabledOnOs(OS.WINDOWS)
    void killProcessTreeStopsChildNodeAndPort(@TempDir Path temp) throws Exception {
        Path script = temp.resolve("server.js");
        Files.writeString(script, """
                const http = require('http');
                const server = http.createServer((req, res) => res.end('ok'));
                server.listen(0, '127.0.0.1', () => {
                  console.log('TESTPORT=' + server.address().port);
                });
                setInterval(() => {}, 1000);
                """, StandardCharsets.UTF_8);

        Process process = new ProcessBuilder("cmd.exe", "/c", "node", script.toString()).start();
        int port = -1;
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
            long deadline = System.currentTimeMillis() + 10000;
            while (System.currentTimeMillis() < deadline) {
                String line = reader.readLine();
                if (line == null) {
                    break;
                }
                if (line.startsWith("TESTPORT=")) {
                    port = Integer.parseInt(line.substring("TESTPORT=".length()).trim());
                    break;
                }
            }
        }
        org.junit.jupiter.api.Assumptions.assumeTrue(port > 0, "Node 不可用，跳过进程树验收");

        RunnerEvaluationEngine.killProcessTree(process);
        Thread.sleep(1000);

        assertFalse(process.isAlive(), "父进程应已终止");
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 500);
            fail("Node 子进程监听端口仍存在：" + port);
        } catch (java.io.IOException expected) {
            // 端口已关闭，符合预期
        }
    }
}