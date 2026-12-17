package com.skillproof.service.evidence;

/**
 * 证据存储抽象：本地开发用 LocalEvidenceStorage；华为云 OBS 用 ObsEvidenceStorage。
 */
public interface EvidenceStorage {

    record StoredEvidence(String storageKey, long sizeBytes, String sha256) {
    }

    StoredEvidence save(Long submissionId, String fileName, byte[] data, String contentType);

    byte[] read(String storageKey);
}