# Error Tracking Explained: Silent Failures Across Cron Jobs, Workers, and Web API

Choose backend error tracking around a durable notification attempt history, with exception capture and scheduled-run checks attached to the same identifiers. For an e-commerce delivery incident, the deciding constraint is whether an investigator can reconstruct what happened between accepting an order notification and recording its delivery outcome. A searchable stack trace cannot answer that question alone.

TL;DR: Keep notification obligations, execution attempts, and delivery evidence distinct. Compare tracking approaches by their ability to explain a missing delivery across a cron job, a worker, and a web API; resolve the operational issue only after reconciling the affected obligations.

## Decision and invariants

This architecture decision record proposes an evidence-first approach to tracking failed order notifications. Its unit of investigation is one notification obligation, identified independently of the process that handles it. A scheduled sweep may discover that obligation, a worker may attempt delivery, and an API may receive a later delivery acknowledgment. Those are different events. Treating them as one successful function call would conceal the precise boundary an incident review needs to examine.

Preserve the obligation.

The proposed invariants are deliberately stricter than an exception counter: every accepted obligation has a stable identifier; every execution receives a distinct attempt identifier; every recorded outcome names the evidence supporting it; and repeated execution refers back to the same obligation. Idempotency belongs at the side-effect boundary. An exactly-once mindset means defining which durable state transition must happen once and how duplicate requests are recognized, rather than assuming that a retry executes only once.

For a hypothetical order notification, use an opaque obligation such as `notice-204`, with attempts `attempt-1` and `attempt-2`. These are illustrative identifiers, not production measurements. Keep customer addresses and message contents outside the searchable error record unless a documented investigation requirement justifies their inclusion. An incident needs correlation; it rarely needs the full purchase confirmation copied into an exception payload.

## How should backend error tracking connect cron jobs and workers?

Define failure against an expected outcome before selecting a capture mechanism. In this design, a cron run that never begins leaves an expected execution without a recorded start; a worker that stops after claiming an obligation leaves an unfinished attempt; and an API that accepts a request without completing the expected delivery transition leaves an obligation awaiting further evidence. Each case requires a different observation. An exception can enrich the investigation when one exists, but absence of an exception is insufficient evidence of completion.

The monitoring chapter of the SRE book distinguishes externally visible behavior from internal instrumentation and describes latency, traffic, errors, and saturation as four golden signals. Apply that distinction here by measuring overdue notification obligations alongside worker errors and queue pressure. A process-level success signal describes a process. The business-level question remains whether the expected notification outcome occurred.

There are three useful boundaries to preserve in the record: acceptance of responsibility, submission of a delivery request, and acknowledgment of the outcome. Name their states explicitly. For example, `accepted`, `submitted`, and `acknowledged` are proposed application states; they are not interchangeable claims of delivery. If a sender returns an ambiguous result after submission, record `unknown` and reconcile it before deciding whether another submission is permissible.

Unknown is actionable.

A particularly consequential pitfall is marking an attempt successful merely because the worker reached the end of its function. That loses the difference between successful bookkeeping and supported delivery evidence. A second pitfall is treating a quiet scheduler as healthy: if the scheduler itself supplies the only signal of a missed execution, its absence also removes the evidence needed to raise the alarm. Put the expected-run check in an independently evaluated path, and document the failure boundary shared by that checker and its storage.

## Compare evidence paths before selecting tools

The decision is about complementary capabilities, not a vendor ranking. Evaluate each candidate implementation with the same hypothetical missing-notification investigation, including the search for unresolved obligations after a process restart.

| Evidence path | Question it can answer | Boundary to test | Decision for this service |
| --- | --- | --- | --- |
| Scheduled-run check | Did an expected execution record progress? | A completed run need not establish a notification outcome | Keep as evidence of execution liveness |
| Exception capture and grouping | Which recorded execution errors share a failure signature? | A missing execution may produce no exception | Attach obligation and attempt identifiers |
| Application logs or a custom appender | What recorded context accompanied an execution? | Context may be absent if the process stopped before emitting it | Use for investigation detail |
| Durable obligation and attempt history | Which accepted obligations still lack supported outcomes? | Recording history cannot make a remote side effect atomic | Use as the reconstruction backbone |

The appender manual describes appenders and the construction of a custom appender; it is evidence for an instrumentation extension point, not proof that adding an appender creates a delivery ledger. Require a candidate to demonstrate its behavior when recording fails, when the same failure repeats, and when a search must span deployment versions. For this workload, an extra storage transition is an acceptable design cost if it preserves the evidence needed to distinguish an unsent obligation from an uncertain submission. That is an architectural trade-off, not a measured performance claim.

Search should support an obligation identifier, an attempt identifier, a bounded time interval, a deployment identifier, and an unresolved outcome. Keep high-cardinality identifiers in searchable records; define aggregate metric dimensions separately. The investigation should be able to move from a service-level symptom to a small set of obligations without requiring a customer email address as the join key.

## Minimal critical path

The following Go example defines a narrow worker boundary. It requires a durable attempt record before submission and passes the stable obligation identifier as the sender's idempotency key. The interfaces are contracts to implement and test, not an assertion that any remote delivery endpoint honors that key. A sender without an established deduplication contract requires a different retry policy.

```go
package notification

import (
    "context"
    "fmt"
)

type Notice struct {
    ObligationID string
    AttemptID    string
}

type Receipt struct {
    Reference string
}

type Journal interface {
    // Begin durably claims the obligation and creates the attempt.
    // It rejects reused attempt IDs and disallowed concurrent claims.
    Begin(context.Context, Notice) error
    // Finish durably records evidence and advances the claim state.
    Finish(context.Context, Notice, string, string) error
}

type Sender interface {
    // Submit must honor the agreed idempotency contract for the key.
    // A successful return establishes submission, not delivery.
    Submit(ctx context.Context, key string) (Receipt, error)
}

func Attempt(ctx context.Context, j Journal, s Sender, n Notice) error {
    if n.ObligationID == "" || n.AttemptID == "" {
        return fmt.Errorf("obligation and attempt identifiers are required")
    }
    if err := j.Begin(ctx, n); err != nil {
        return fmt.Errorf("record attempt before submission: %w", err)
    }

    receipt, sendErr := s.Submit(ctx, n.ObligationID)
    state := "submitted"
    if sendErr != nil {
        state = "unknown"
    }
    if err := j.Finish(ctx, n, state, receipt.Reference); err != nil {
        if sendErr != nil {
            return fmt.Errorf("submission uncertain (%v); record outcome: %w",
                sendErr, err)
        }
        return fmt.Errorf("submission returned; record outcome: %w", err)
    }
    if sendErr != nil {
        return fmt.Errorf("reconciliation required: %w", sendErr)
    }
    return nil
}
```

The difficult interval lies between `Submit` and `Finish`. A process can stop there, leaving a durable attempt whose outcome is incomplete. The journal contract must preserve that attempt for reconciliation; expiring a claim must not silently convert uncertain submission into permission to resend. Recording a submission receipt also must not advance the obligation to `acknowledged`. That transition requires its own evidence and duplicate-handling rule. Consider the illustrative `notice-204` after its first attempt records a claim, submits the request, and stops before saving the receipt: a second worker can see an unfinished attempt but cannot infer whether the recipient received anything. Its next step should be an evidence lookup under the sender's agreed reconciliation contract. If that lookup remains inconclusive, retain the unknown outcome and assign an explicit operational decision rather than presenting a blind retry as harmless recovery. This preserves the distinction between a duplicate notification risk and an overdue notification risk, which the investigator must weigh against the notification's actual business purpose.

Keep both risks visible.

This example leaves the storage implementation, exception exporter, scheduler, and acknowledgment handler outside its scope. The journal must enforce its claim and uniqueness rules transactionally. The caller should capture a returned error with the correlation identifiers, while sanitizing sender errors before export because error text can contain sensitive material. Cancellation may prevent `Finish` from persisting; recovery therefore depends on the existing durable attempt, not on the error exporter running successfully.

## Rejected option and operational acceptance

Reject exception-only tracking as the complete reconstruction mechanism for this service. It remains a valid, smaller approach for a bounded synchronous operation when the investigation concerns captured execution errors and another system already records the business outcome. Adding a durable history here creates schema, retention, and reconciliation work; that burden is justified by the requirement to explain missing deliveries across asynchronous boundaries.

Before deployment, exercise a missed scheduled run, a worker stopped after submission, duplicate execution of the same obligation, and a late acknowledgment. These are proposed acceptance cases. Verify that an investigator can search from `notice-204`, identify each attempt, distinguish unknown from acknowledged outcomes, and explain the retry decision. Test journal unavailability as well: the critical path should refuse submission when it cannot first preserve the attempt.

Issue resolution and obligation resolution need separate state.

Closing a grouped exception can record that the code defect was addressed; it should not erase outstanding notification obligations. Require reconciliation evidence before declaring their delivery problem resolved, and retain the relationship between the incident, the deployment change, and the affected attempts as an audit trail.

An audit trail does not establish regulatory compliance. Retention periods, access restrictions, deletion requirements, and the treatment of personal data require review against the applicable obligations; neither a trace identifier nor an append-only design supplies that legal determination. Set a documented retention policy for investigation evidence, and evaluate storage and indexing costs within it.

Choose the architecture that can explain the uncertain submission. For this notification service, that means preserving the obligation and its attempts, then using scheduled checks, exception capture, and searchable context to reconstruct the incident and support a defensible reconciliation decision.

## References

- Google SRE Book, Monitoring Distributed Systems: https://sre.google/sre-book/monitoring-distributed-systems/
- Logback manual, Appenders: https://logback.qos.ch/manual/appenders.html
