package legaltech;

import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class LegalJobService {
    public enum Action { NONE, SURFACE_FAILURE }

    public record Matter(String matterId, LocalDate deadline, boolean signedDocumentDelivered,
                         boolean followUpSent) {}

    public record Decision(Action action, String reason) {}

    public Decision inspect(Matter matter, LocalDate today) {
        if (!matter.signedDocumentDelivered()) {
            return new Decision(Action.SURFACE_FAILURE, "signed document delivery is pending");
        }
        long daysLate = ChronoUnit.DAYS.between(matter.deadline(), today);
        if (daysLate > 0 && !matter.followUpSent()) {
            return new Decision(Action.SURFACE_FAILURE, "deadline follow-up is pending");
        }
        return new Decision(Action.NONE, "matter is within its scheduled controls");
    }

    public String exceptionPayload(Matter matter, Decision decision) {
        return "{\"exception\":{\"type\":\"ScheduledLegalJobFailure\",\"message\":\""
                + json(decision.reason()) + "\"},\"context\":{\"matter_id\":\""
                + json(matter.matterId()) + "\",\"deadline\":\"" + matter.deadline()
                + "\",\"signed_document_delivered\":" + matter.signedDocumentDelivered()
                + ",\"follow_up_sent\":" + matter.followUpSent() + "}}";
    }

    private static String json(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
