package com.jachwisunbae.feedback.service;

import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_FILTER_INVALID;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_NOT_AVAILABLE;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_REVIEW_CONFLICT;
import static com.jachwisunbae.common.exception.errorcode.ErrorCode.FEEDBACK_STATUS_TRANSITION_INVALID;
import static com.jachwisunbae.feedback.service.FeedbackService.retentionCutoff;

import com.jachwisunbae.common.exception.client.BusinessRuleViolationException;
import com.jachwisunbae.common.exception.client.ResourceNotFoundException;
import com.jachwisunbae.feedback.domain.FeedbackStatus;
import com.jachwisunbae.feedback.domain.FeedbackType;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository.Page;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository.Review;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository.Reviewable;
import com.jachwisunbae.feedback.repository.AdminFeedbackRepository.Search;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminFeedbackService {

    public static final int PAGE_SIZE = 10;
    private static final int HISTORY_LIMIT = 100;
    private static final ZoneId KST = ZoneId.of("Asia/Seoul");
    private final AdminFeedbackRepository repository;
    private final Clock clock;

    public AdminFeedbackService(AdminFeedbackRepository repository, Clock clock) {
        this.repository = repository;
        this.clock = clock;
    }

    @Transactional(readOnly = true, timeout = 5)
    public Page list(Filter filter) {
        if (!validDate(filter.from()) || !validDate(filter.to()) || filter.pending() && filter.status() != null
                || filter.from() != null && filter.to() != null && filter.from().isAfter(filter.to())) {
            throw new BusinessRuleViolationException(FEEDBACK_FILTER_INVALID, "서로 양립할 수 없는 의견 조회 조건");
        }
        return repository.search(new Search(filter.type(), filter.status(), filter.pending(), utc(filter.from()),
                filter.to() == null ? null : utc(filter.to().plusDays(1)),
                retentionCutoff(LocalDateTime.now(clock)), filter.query().strip(), filter.page()), PAGE_SIZE);
    }

    @Transactional(readOnly = true, timeout = 5)
    public Detail detail(UUID id) {
        Reviewable item = find(id, LocalDateTime.now(clock), false);
        List<Review> reviews = repository.reviews(id, HISTORY_LIMIT + 1);
        return new Detail(item, reviews.stream().limit(HISTORY_LIMIT).toList(), reviews.size() > HISTORY_LIMIT);
    }

    @Transactional
    public void review(UUID id, String adminId, Change change) {
        LocalDateTime now = LocalDateTime.now(clock);
        Reviewable item = find(id, now, true);
        if (item.version() != change.version()) {
            throw new BusinessRuleViolationException(FEEDBACK_REVIEW_CONFLICT, "이전 버전의 의견을 변경할 수 없음");
        }
        FeedbackStatus previous = item.entry().status();
        FeedbackStatus next = change.status();
        if (previous != next && !canTransition(previous, next)) {
            throw new BusinessRuleViolationException(FEEDBACK_STATUS_TRANSITION_INVALID, "허용되지 않은 의견 상태 전이");
        }
        String note = change.note().strip();
        boolean noteChanged = !item.note().equals(note);
        if (previous != next || noteChanged) {
            repository.update(item, next, note, new Review(adminId, previous, next, noteChanged, now));
        }
    }

    private Reviewable find(UUID id, LocalDateTime now, boolean lock) {
        return repository.find(id, retentionCutoff(now), lock)
                .orElseThrow(() -> new ResourceNotFoundException(FEEDBACK_NOT_AVAILABLE, "조회 가능한 의견 없음"));
    }

    private static boolean canTransition(FeedbackStatus previous, FeedbackStatus next) {
        return switch (previous) {
            case NEW -> next == FeedbackStatus.IN_REVIEW || next == FeedbackStatus.CLOSED;
            case IN_REVIEW -> next == FeedbackStatus.CLOSED;
            case CLOSED -> next == FeedbackStatus.IN_REVIEW;
        };
    }

    private static boolean validDate(LocalDate date) {
        return date == null || date.getYear() >= 1001 && date.getYear() <= 9998;
    }

    private static LocalDateTime utc(LocalDate date) {
        return date == null ? null : date.atStartOfDay(KST).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
    }

    public record Filter(FeedbackType type, FeedbackStatus status, boolean pending, LocalDate from, LocalDate to,
                         String query, int page) {
    }

    public record Change(long version, FeedbackStatus status, String note) {
    }

    public record Detail(Reviewable item, List<Review> reviews, boolean historyTruncated) {
    }
}
