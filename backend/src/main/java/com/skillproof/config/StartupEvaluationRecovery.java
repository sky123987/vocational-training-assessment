package com.skillproof.config;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.skillproof.domain.Submission;
import com.skillproof.domain.SubmissionStatus;
import com.skillproof.repo.SubmissionRepository;
import com.skillproof.service.EvaluationEngine;

/**
 * 启动恢复：把上次中断遗留的 RUNNING 复位为 QUEUED，并重新投递所有 QUEUED，
 * 避免评测任务因进程重启而永久卡住。
 */
@Component
@Order(2)
public class StartupEvaluationRecovery implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(StartupEvaluationRecovery.class);

    private final SubmissionRepository submissionRepository;
    private final EvaluationEngine evaluationEngine;
    private final TransactionTemplate transactionTemplate;

    public StartupEvaluationRecovery(SubmissionRepository submissionRepository,
                                     EvaluationEngine evaluationEngine,
                                     PlatformTransactionManager transactionManager) {
        this.submissionRepository = submissionRepository;
        this.evaluationEngine = evaluationEngine;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
    }

    @Override
    public void run(ApplicationArguments args) {
        List<Long> queued = transactionTemplate.execute(status -> {
            List<Submission> all = submissionRepository.findAll();
            for (Submission s : all) {
                if (s.getStatus() == SubmissionStatus.RUNNING) {
                    s.setStatus(SubmissionStatus.QUEUED);
                    submissionRepository.save(s);
                }
            }
            List<Long> ids = new ArrayList<>();
            for (Submission s : submissionRepository.findByStatus(SubmissionStatus.QUEUED)) {
                ids.add(s.getId());
            }
            return ids;
        });

        if (queued != null && !queued.isEmpty()) {
            for (Long id : queued) {
                evaluationEngine.evaluateAsync(id);
            }
            log.info("启动恢复：重新投递 {} 个排队/中断的评测任务", queued.size());
        }
    }
}