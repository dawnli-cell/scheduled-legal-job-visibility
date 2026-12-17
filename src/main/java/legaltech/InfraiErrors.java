package legaltech;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

/** Small REST client for the one error capability used by the job service. */
public final class InfraiErrors {
    private static final String CAPTURE_ROUTE = "POST /v1/errors/capture";
    private final HttpClient http;
    private final String key;

    public InfraiErrors(HttpClient http, String key) {
        this.http = http;
        this.key = key;
    }

    public String capture(String exceptionPayload, String requestId) throws Exception {
        int delay = 250;
        for (int attempt = 0; attempt < 4; attempt++) {
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.infrai.cc/v1/errors/capture"))
                    .timeout(Duration.ofSeconds(20))
                    .header("Authorization", "Bearer " + key)
                    .header("Content-Type", "application/json")
                    .header("Idempotency-Key", requestId)
                    .header("X-Request-Id", requestId)
                    .method("POST", HttpRequest.BodyPublishers.ofString(exceptionPayload))
                    .build();
            HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
            String body = response.body();
            boolean ok = body.contains("\"ok\":true");
            if (!ok) {
                String error = extract(body, "code");
                if (response.statusCode() == 429) {
                    Thread.sleep(delay);
                    delay *= 2;
                    continue;
                }
                if (response.statusCode() >= 400 && response.statusCode() < 500) {
                    throw new InfraiRejectedException(error, response.statusCode());
                }
                if (response.statusCode() >= 500) {
                    Thread.sleep(delay);
                    delay *= 2;
                    continue;
                }
                throw new IOException("Infrai rejected capture: " + error);
            }
            return body;
        }
        throw new IOException("Infrai capture retry budget exhausted");
    }

    private static String extract(String json, String field) {
        String marker = "\"" + field + "\":\"";
        int start = json.indexOf(marker);
        if (start < 0) return "unknown";
        int value = start + marker.length();
        int end = json.indexOf('"', value);
        return end < 0 ? "unknown" : json.substring(value, end);
    }

    public static final class InfraiRejectedException extends Exception {
        public final int status;

        public InfraiRejectedException(String message, int status) {
            super(message);
            this.status = status;
        }
    }
}
