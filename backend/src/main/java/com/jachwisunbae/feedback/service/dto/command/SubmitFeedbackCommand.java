package com.jachwisunbae.feedback.service.dto.command;

import com.jachwisunbae.feedback.domain.Feedback;
import java.util.List;

public record SubmitFeedbackCommand(String submissionId, Feedback feedback, List<byte[]> screenshots) {
}
