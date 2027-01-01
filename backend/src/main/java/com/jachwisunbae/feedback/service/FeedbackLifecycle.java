package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.domain.FeedbackUploadAttempt;
import com.jachwisunbae.feedback.repository.FeedbackAttachmentRepository;
import com.jachwisunbae.feedback.repository.FeedbackQuotaRepository;
import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.member.repository.MemberDataLifecycle;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class FeedbackLifecycle implements MemberDataLifecycle {

    private final FeedbackRepository repository;
    private final FeedbackAttachmentRepository attachments;
    private final FeedbackQuotaRepository quotas;

    FeedbackLifecycle(final FeedbackRepository repository, final FeedbackAttachmentRepository attachments,
                      final FeedbackQuotaRepository quotas) {
        this.repository = repository;
        this.attachments = attachments;
        this.quotas = quotas;
    }

    @Override
    public void merge(final Long source, final Long target, final LocalDateTime mergedAt) {
        quotas.mergeQuota(source, target, FeedbackDailyQuota.dateAt(mergedAt), FeedbackDailyQuota.LIMIT);
        repository.moveReceivedSubmissions(source, target, mergedAt);
        withdraw(source, mergedAt);
    }

    @Override
    public void withdraw(final Long memberId, final LocalDateTime withdrawnAt) {
        repository.hideMemberSubmissions(memberId, withdrawnAt);
        attachments.queueHiddenMemberAttachments(memberId, withdrawnAt,
                FeedbackUploadAttempt.CLEANUP_GRACE.toSeconds());
    }
}
