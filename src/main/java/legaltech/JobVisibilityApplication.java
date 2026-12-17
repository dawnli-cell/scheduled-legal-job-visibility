package legaltech;

import java.net.http.HttpClient;
import java.time.LocalDate;
import java.util.UUID;

public final class JobVisibilityApplication {
    public static void main(String[] args) throws Exception {
        String key = System.getenv("INFRAI_API_KEY");
        if (key == null || key.isBlank()) throw new IllegalStateException("INFRAI_API_KEY is required");

        LegalJobService service = new LegalJobService();
        LegalJobService.Matter matter = new LegalJobService.Matter(
                "matter-1042", LocalDate.of(2026, 10, 20), true, false);
        LegalJobService.Decision decision = service.inspect(matter, LocalDate.of(2026, 10, 23));
        if (decision.action() == LegalJobService.Action.SURFACE_FAILURE) {
            InfraiErrors errors = new InfraiErrors(HttpClient.newHttpClient(), key);
            String response = errors.capture(service.exceptionPayload(matter, decision), UUID.randomUUID().toString());
            System.out.println("captured scheduled-job failure for " + matter.matterId());
            System.out.println(response);
        } else {
            System.out.println("no scheduled-job failure for " + matter.matterId());
        }
    }
}
