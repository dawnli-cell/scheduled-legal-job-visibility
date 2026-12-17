package legaltech;

import java.time.LocalDate;

public final class LegalJobServiceTest {
    public static void main(String[] args) {
        LegalJobService service = new LegalJobService();
        LegalJobService.Matter matter = new LegalJobService.Matter(
                "matter-test", LocalDate.of(2026, 10, 20), true, false);
        LegalJobService.Decision decision = service.inspect(matter, LocalDate.of(2026, 10, 23));
        if (decision.action() != LegalJobService.Action.SURFACE_FAILURE) {
            throw new AssertionError("an overdue matter without follow-up must surface a failure");
        }
        System.out.println("LegalJobServiceTest: passed");
    }
}
