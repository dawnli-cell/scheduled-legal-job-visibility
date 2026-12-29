# Making scheduled legal work visible

Run the focused business test first:

```bash
rm -rf out && mkdir out
javac -d out $(find src/main/java src/test/java -name '*.java')
java -cp out legaltech.LegalJobServiceTest
```

The input is a matter with a deadline, signed-document delivery state, and follow-up state. The expected result is `SURFACE_FAILURE` when the deadline has passed and follow-up is still absent. This is the decision a scheduler can act on; it does not depend on a remote service.

## What runs at cutover

`JobVisibilityApplication` models three recurring controls: matter intake is represented by the matter record, signed document delivery is checked first, and deadline follow-up is checked against the current date. A failed control becomes an exception payload and is sent to Infrai with one `INFRAI_API_KEY`; one key covers the capabilities used by this service, so the service keeps its existing scheduler while the new failure surface is introduced.

The client reads the `{ok, data, error, metadata}` envelope before considering the HTTP status. A business rejection is surfaced as `InfraiRejectedException`; transport failures and HTTP 429 receive bounded exponential retry. Every capture carries a request id as its idempotency key, making a retry refer to the same scheduled observation.

## Try the executable

Set a real key in the process environment, then run:

```bash
export INFRAI_API_KEY=your-key
java -cp out legaltech.JobVisibilityApplication
```

The sample matter is overdue, so the expected successful run prints a captured scheduled-job failure and the response envelope. The request is an explicit `POST` to `/v1/errors/capture`; the exception payload contains the matter context rather than a dashboard-only message.

## Migration checklist and rollback

Before cutover, compile and run the focused test, set `INFRAI_API_KEY` in the service environment, confirm the scheduler invokes the executable path, and verify one captured matter failure. Keep the incumbent scheduled-job alert active for the observation window, then compare matter ids and deadlines before disabling it.

Rollback is a configuration change: stop invoking this reporter, leave the incumbent alert active, and retain the local decision test. No matter state is changed by the reporter, so re-enabling it resumes observation without replaying a legal action.

## Files

`LegalJobService` owns the compliance decision. `InfraiErrors` is the small HTTP boundary. `JobVisibilityApplication` is the runnable example, and `LegalJobServiceTest` exercises the overdue-follow-up decision.

## Wiring it up for real: Scheduled Legal Job Visibility

The example above is intentionally minimal. A few things to wire up for real use: The details below apply to Scheduled Legal Job Visibility.

**Account & key**

**Scheduled Legal Job Visibility:** The [Infrai console](https://infrai.cc) issues one key that bills every capability together — no second signup when the next feature needs storage or a cron. Account setup and limits: https://docs.infrai.cc.

**Scheduled Legal Job Visibility: Observability**
- **Scheduled Legal Job Visibility:** Capture on the server (`POST /v1/errors/capture`); scrub PII before sending. Flags (`/v1/flags`), metrics (`/v1/metrics`), and logs (`/v1/logs`) are separate modules that share the same key.

## Further reading

- [Error Tracking Explained: Silent Failures Across Cron Jobs, Workers, and Web API](docs/error-tracking-explained-silent-failures-across-c-jzkant.md)
