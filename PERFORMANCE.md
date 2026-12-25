# Production dispatch test

## Repeat run on 25 December 2026

Deployment `dpl_G81UxWZWA66WHcTFbpCxVjWsmxMc` ran the new recovery, zone and pairwise ranking code. After 1.93 seconds of seeding, the live API accepted **300 of 300 in 94.94 seconds**. The 50 customer reads matched every acceptance across exactly 100 riders, each carrying three orders. There were no duplicate accepts, capacity violations or HTTP errors. All 300 cancellation requests succeeded afterward.

| Client measurement | Observed |
|---|---:|
| Location pings / polls | 1,560 / 1,495 |
| Accepted by 30.2 / 60.2 / 90.3 seconds | 45 / 185 / 281 |
| READY request to acceptance response, p50 / p95 / p99 | 2.3066 s / 3.3919 s / 3.6898 s |

A separate demo delivered with 13 SSE events and six distinct rider latitudes. An independent signed-order smoke test observed a Groq tool selection, an unsigned webhook rejection (401), replay rejection (409) and unpaid acceptance rejection (422). The historical comparison below is descriptive. Client setup and network latency vary between runs.

## Original run

On 22 December 2026, the public [Tomato Live API](https://tomato-live-six.vercel.app/docs) accepted all 300 orders within 95.0 seconds of starting the workload. The test used synthetic orders, mock payments and real HTTPS calls. Vercel deployment `dpl_6rxZ7k6hqPi8rZe6tP5DuNJu2CLS` served the run.

| Measurement | Observed |
|---|---:|
| Riders / restaurants / customers | 100 / 10 / 50 |
| Seeding, before the workload timer | 2.04 s |
| Orders created, paid, kitchen accepted and ready | 300 at each step |
| Rider pings / offer polls | 1,578 / 1,579 |
| Successful rider acceptances | 300 |
| Customer records matching rider acceptances | 300 |
| Maximum orders per rider | 3 of 3 |
| Duplicate successful acceptances / capacity violations | 0 / 0 |
| HTTP errors | 0 |
| READY request to acceptance response, p50 / p95 / p99 | 2.205 s / 3.478 s / 3.745 s |

## Progress samples

| Elapsed | Created | READY | Accepted |
|---:|---:|---:|---:|
| 25.2 s | 0 | 0 | 0 |
| 35.2 s | 90 | 76 | 48 |
| 50.3 s | 159 | 155 | 149 |
| 70.3 s | 225 | 222 | 216 |
| 90.3 s | 292 | 289 | 283 |
| 95.3 s | 300 | 300 | 300 |

## Interpretation

The clock includes client connection setup. No completed order creations were observed during the first 25 seconds. Submissions then caught up in a burst. Each rider aimed to send a location every five seconds and poll every 2.5 seconds until full. The 1,578 pings reflect actual client scheduling. Network time, polling and the acceptance transaction are included in latency. This test does not isolate queue time or measure a cold application start.

The client read each customer's orders after the run, compared every assigned rider with the acceptance responses, then cancelled its own 300 orders. The admin API confirmed zero active slots, reservations and pending offers after cleanup. The test records remain in operational history. For database-level race checks, see `DispatchConcurrencyIntegrationTest`, which deliberately runs duplicate worker and acceptance attempts with capacity two.

The subsequent release adjusted API JVM startup, disabled unused Redis repository scanning, restricted password sign-in for synthetic actors and updated the frontend. The measurements above belong to the identified deployment.

## Follow-up verification

Deployment `dpl_9DiSJPetNs6M5XupchttvjpQCbsK` served the public alias after the follow-up fixes. Two application startup log entries showed 15.0 and 15.4 seconds, compared with 26.8 seconds observed previously. The first public health request took 17.58 seconds. These are individual observations, not a startup guarantee.

A separate single-order check on that release exercised all four sign-ins separately from the order lifecycle. The repeated creation returned the original ID. Unpaid acceptance returned 422, an unsigned webhook returned 401, and a duplicate signed payment returned 409. The rider accepted after 6.79 seconds. SSE ETA changed from 616 to 393 seconds after movement. Both support questions returned grounded responses through the deterministic five-tool path. Pickup and delivery succeeded. The full 300-order run was not repeated after these changes.

## Groq support verification

On 22 December 2026, deployment `dpl_GZEPtzRKEz5wDt3TJ1U9JJfasHX5` served the public API with Groq GPT-OSS 20B. Both authenticated requests returned `source=llm`, `grounded=true` and the same order ID and status as the customer order endpoint.

| Question | Client elapsed time | Verified result |
|---|---:|---|
| Where is my order? | 1,345 ms | PLACED, payment pending, no assigned rider and no ETA |
| Why is it late? | 957 ms | PAYMENT_DELAY, awaiting payment verification |

These are individual HTTP measurements. Groq selects tools. Tomato checks ownership, executes the calls for the authorized order and renders the facts locally. The fallback remains available if Groq times out or reaches its quota.

## Reproduce on an isolated evaluation stack

Enable evaluation actors, configure the brief's mock webhook secret and start the API and worker. The checks require Python 3 and `requests`. The first command exercises one order including SSE, support, replay rejection and delivery. The second creates persistent test data and cancels its orders after auditing. Use a location outside the dispatch radius of any other traffic.

```bash
python -m pip install requests
python scripts/live_check.py --base-url http://localhost:8080
python scripts/live_check.py --base-url http://localhost:8080 --load-near 12.97 77.59
```
