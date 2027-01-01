package com.jachwisunbae.feedback.service;

import com.jachwisunbae.feedback.repository.FeedbackRepository;
import com.jachwisunbae.member.repository.MemberDataLifecycle;
import java.time.LocalDateTime;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional
class FeedbackLifecycle implements MemberDataLifecycle {

    private final FeedbackRepository repository;

    FeedbackLifecycle(final FeedbackRepository repository) {
        this.repository = repository;
    }

    @Override
    public void merge(final Long source, final Long target, final LocalDateTime mergedAt) {
        repository.moveReceived(source, target, mergedAt);
        withdraw(source, mergedAt);
    }

    @Override
    public void withdraw(final Long memberId, final LocalDateTime withdrawnAt) {
        repository.hideMember(memberId, withdrawnAt);
    }
}
