package com.jachwisunbae.feedback.service.dto.command;

import java.util.List;

public record SubmitFeedbackCommand(String submissionId, String type, String content, List<byte[]> screenshots) {
}
