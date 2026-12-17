package com.skillproof.service.evidence;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

/**
 * 华为云 OBS 存储预留实现。仅当 skillproof.storage.type=obs 时装配；
 * 配置不完整时直接失败，避免悄悄回退到本地而误以为已上传 OBS。
 * 实际 SDK 上传逻辑待接入（不在本轮 Mock/fixture 演示路径内）。
 */
@Service
@ConditionalOnProperty(name = "skillproof.storage.type", havingValue = "obs")
public class ObsEvidenceStorage implements EvidenceStorage {

    private final String endpoint;
    private final String bucket;
    private final String accessKey;
    private final String secretKey;

    public ObsEvidenceStorage(@Value("${skillproof.storage.endpoint:}") String endpoint,
                              @Value("${skillproof.storage.bucket:}") String bucket,
                              @Value("${skillproof.storage.access-key:}") String accessKey,
                              @Value("${skillproof.storage.secret-key:}") String secretKey) {
        this.endpoint = endpoint;
        this.bucket = bucket;
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        if (endpoint.isBlank() || bucket.isBlank() || accessKey.isBlank() || secretKey.isBlank()) {
            throw new IllegalStateException("OBS 存储已启用但配置不完整（endpoint/bucket/access-key/secret-key 必填）");
        }
    }

    @Override
    public StoredEvidence save(Long submissionId, String fileName, byte[] data, String contentType) {
        throw new UnsupportedOperationException("OBS 存储实现尚未接入，请使用 local 模式或完成 OBS SDK 对接");
    }

    @Override
    public byte[] read(String storageKey) {
        throw new UnsupportedOperationException("OBS 存储实现尚未接入，请使用 local 模式或完成 OBS SDK 对接");
    }
}