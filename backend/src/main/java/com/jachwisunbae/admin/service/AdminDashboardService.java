package com.jachwisunbae.admin.service;

import com.jachwisunbae.admin.repository.AdminDashboardRepository;
import com.jachwisunbae.admin.repository.AdminDashboardRepository.DailyCreations;
import com.jachwisunbae.admin.repository.AdminDashboardRepository.PendingFeedback;
import com.jachwisunbae.admin.repository.query.AdminSummary;
import com.jachwisunbae.feedback.service.FeedbackService;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AdminDashboardService {

    private final AdminDashboardRepository repository;
    private final AdminQueryService queries;
    private final Clock clock;

    public AdminDashboardService(AdminDashboardRepository repository, AdminQueryService queries, Clock clock) {
        this.repository = repository;
        this.queries = queries;
        this.clock = clock;
    }

    @Transactional(readOnly = true, timeout = 5)
    public Snapshot load(int days) {
        var range = AdminDateRange.completed(clock, days);
        Instant now = clock.instant();
        var cutoff = FeedbackService.retentionCutoff(LocalDateTime.ofInstant(now, ZoneOffset.UTC));
        var indexed = repository.creations(range.startUtc(), range.endUtc()).stream()
                .collect(Collectors.toMap(DailyCreations::day, Function.identity()));
        var daily = range.firstDay().datesUntil(range.endExclusive())
                .map(day -> indexed.getOrDefault(day, new DailyCreations(day, 0, 0))).toList();
        return new Snapshot(now, range.firstDay(), range.endExclusive().minusDays(1), queries.summary(),
                daily, repository.receivedFeedback(range.startUtc(), range.endUtc(), cutoff),
                repository.pendingFeedback(cutoff), repository.recentPendingFeedback(cutoff));
    }

    public record Snapshot(Instant fetchedAt, LocalDate from, LocalDate to, AdminSummary summary,
                           List<DailyCreations> daily, long receivedFeedback, long pendingFeedback,
                           List<PendingFeedback> recentPending) {
    }
}
