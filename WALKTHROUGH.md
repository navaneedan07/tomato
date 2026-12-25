# Tomato Live walkthrough

## Three lines for the submission

Tomato Live assigned 300 test orders to 100 riders in 94.94 seconds on the live API, with zero observed duplicate accepts.
Spring Boot workers consume RabbitMQ jobs, Redis finds candidates, and PostgreSQL locks protect rider capacity.
Next I’d measure queue delay separately from client polling time and tune dispatch using peak-hour traffic.

## What to show in 20 minutes

| Time | Demonstration | Evidence |
|---|---|---|
| 0–3 min | Run the delivery demo, open Swagger and explain who can read or change an order. | `SecurityConfig`, `OrderService` |
| 3–6 min | Submit the same order twice with one key. Explain the different-payload conflict and why an unpaid order cannot advance. | `OrderService`, `PaymentWebhookService`, `OrderStateMachine` |
| 6–11 min | Trace READY from the outbox to the worker. Show what happens when two workers choose the last free slot. | `OutboxPublisher`, `DispatchEngineService`, migration V1 |
| 11–14 min | Race acceptance against expiry. Explain why the losing request cannot change the reservation twice. | `OfferService`, `OfferExpiryProcessor` |
| 14–17 min | Follow a GPS ping through Redis to SSE and explain how ETA changes after pickup. | `LocationService`, `EtaCalculator`, `TrackingSseService` |
| 17–20 min | Show a support answer, trace its source data and discuss what the race test proves. | `SupportToolsService`, `DispatchConcurrencyIntegrationTest` |

## Questions worth rehearsing

**Can two workers see the same free slot?** Yes. Ranking reads a snapshot. The worker that obtains the rider lock second checks the committed counters again. The database also checks that active orders plus pending reservations cannot exceed capacity.

**What if the expiry scheduler is late?** Acceptance checks the deadline while holding the locks. Even a pending offer is rejected at the deadline. The expiry job later releases its reservation and requests another dispatch.

**How do location writes scale?** At five-second intervals, 100 riders produce about 20 pings per second. One Redis script orders pings and updates the GEO index, metadata and heartbeat. A database sync every 30 seconds averages about 3.3 location writes per second for 100 continuously moving riders. Database reads and tracking fan-out still grow with traffic.

**Why might 100 orders be waiting?** With 100 riders and capacity two, only 200 simultaneous slots exist. A run with no deliveries cannot assign all 300. Use capacity three for a separate full-coverage experiment. Report accepted count, conflicts and errors alongside latency percentiles.
