package com.skillproof.service.evidence;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.util.HexFormat;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import com.skillproof.service.RunnerException;

/**
 * 本地证据存储：./data/evidence/<submissionId>/<fileName>。
 * 所有路径都做规范化并校验仍在根目录下，防止 ../ 穿越。
 */
@Service
@ConditionalOnProperty(name = "skillproof.storage.type", havingValue = "local", matchIfMissing = true)
public class LocalEvidenceStorage implements EvidenceStorage {

    private final Path root;

    public LocalEvidenceStorage(@Value("${skillproof.runner.work-dir:./data/evidence}") String workDir) {
        this.root = Path.of(workDir).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    @Override
    public StoredEvidence save(Long submissionId, String fileName, byte[] data, String contentType) {
        try {
            if (submissionId == null || fileName == null || fileName.isBlank()) {
                throw new RunnerException("证据文件名或提交 ID 非法");
            }
            String safeName = Path.of(fileName).getFileName().toString();
            Path dir = root.resolve(String.valueOf(submissionId)).normalize();
            if (!dir.startsWith(root)) {
                throw new RunnerException("证据路径越界");
            }
            Files.createDirectories(dir);
            Path target = dir.resolve(safeName).normalize();
            if (!target.startsWith(dir)) {
                throw new RunnerException("证据路径越界");
            }
            Files.write(target, data, StandardOpenOption.CREATE, StandardOpenOption.TRUNCATE_EXISTING);
            String sha256 = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
            return new StoredEvidence(submissionId + "/" + safeName, Files.size(target), sha256);
        } catch (RunnerException e) {
            throw e;
        } catch (Exception e) {
            throw new RunnerException("保存证据失败：" + e.getClass().getSimpleName());
        }
    }

    @Override
    public byte[] read(String storageKey) {
        try {
            if (storageKey == null || storageKey.isBlank()) {
                throw new RunnerException("证据 key 为空");
            }
            Path target = root.resolve(storageKey).normalize();
            if (!target.startsWith(root) || !Files.isRegularFile(target)) {
                throw new RunnerException("证据文件不存在或越界");
            }
            return Files.readAllBytes(target);
        } catch (RunnerException e) {
            throw e;
        } catch (Exception e) {
            throw new RunnerException("读取证据失败：" + e.getClass().getSimpleName());
        }
    }
}