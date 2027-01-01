package com.jachwisunbae.member.repository;

import java.time.LocalDateTime;

public interface MemberFeedbackRepository {

    void moveReceived(long source, long target, LocalDateTime mergedAt);

    void hideMember(long memberId, LocalDateTime hiddenAt);
}
