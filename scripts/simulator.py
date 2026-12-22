#!/usr/bin/env python3
"""
Tomato Live Load & Concurrency Simulator
Creates 100 moving riders, 10 restaurants, 50 customers, and 300 orders via the live HTTP API,
verifies zero double assignments and zero rider capacity violations, and reports dispatch latency percentiles.

Zero external dependencies (Python 3 stdlib only).
Usage:
    python scripts/simulator.py --base-url http://localhost:8080
"""

import argparse
import concurrent.futures
import hashlib
import hmac
import json
import os
import math
import random
import threading
import time
import urllib.error
import urllib.request
from collections import defaultdict


def http_json(method, url, body=None, headers=None, timeout=15):
    req_headers = {"Content-Type": "application/json"}
    if headers:
        req_headers.update(headers)
    data = json.dumps(body).encode("utf-8") if body is not None else None
    req = urllib.request.Request(url, data=data, headers=req_headers, method=method)
    try:
        with urllib.request.urlopen(req, timeout=timeout) as resp:
            raw = resp.read().decode("utf-8")
            return resp.status, json.loads(raw) if raw else {}
    except urllib.error.HTTPError as e:
        raw = e.read().decode("utf-8")
        try:
            parsed = json.loads(raw) if raw else {}
        except Exception:
            parsed = {"raw": raw}
        return e.code, parsed
    except Exception as e:
        return 0, {"error": str(e)}


def sign_webhook(secret, raw_body_str):
    ts = str(int(time.time()))
    sig = hmac.new(secret.encode("utf-8"), f"{ts}.{raw_body_str}".encode("utf-8"), hashlib.sha256).hexdigest()
    return f"t={ts},v1={sig}"


def percentile(values, p):
    if not values:
        return float("nan")
    s = sorted(values)
    idx = min(len(s) - 1, max(0, int(math.ceil((p / 100.0) * len(s))) - 1))
    return s[idx]


def main():
    parser = argparse.ArgumentParser(description="Tomato Live 100-rider / 300-order simulator")
    parser.add_argument("--base-url", default="http://localhost:8080")
    parser.add_argument("--riders", type=int, default=100)
    parser.add_argument("--restaurants", type=int, default=10)
    parser.add_argument("--customers", type=int, default=50)
    parser.add_argument("--orders", type=int, default=300)
    parser.add_argument("--capacity", type=int, default=2)
    webhook_secret = os.environ["PAYMENT_WEBHOOK_SECRET"]
    parser.add_argument("--duration-sec", type=int, default=45)
    args = parser.parse_args()

    base = args.base_url.rstrip("/")
    print(f"[1/4] Seeding {args.riders} riders (cap={args.capacity}), {args.restaurants} restaurants, {args.customers} customers...")
    status, actors = http_json("POST", f"{base}/api/eval/actors", {
        "riders": args.riders,
        "restaurants": args.restaurants,
        "customers": args.customers,
        "near": {"lat": 13.0827, "lng": 80.2707},
        "rider_capacity": args.capacity,
    })
    if status != 200:
        raise SystemExit(f"Failed to seed actors (HTTP {status}): {actors}")

    riders = actors["riders"]
    restaurants = actors["restaurants"]
    customers = actors["customers"]
    print(f"      Seeded successfully: {len(riders)} riders, {len(restaurants)} restaurants, {len(customers)} customers")

    stop_event = threading.Event()
    stats_lock = threading.Lock()
    failed_requests = 0
    expired_offers = 0
    order_ready_ts = {}
    dispatch_latencies_ms = []
    assignments_by_order = defaultdict(list)
    assignments_by_rider = defaultdict(list)

    # Background moving rider location pings every 5 seconds
    rider_positions = {
        r["id"]: [13.0827 + random.uniform(-0.015, 0.015), 80.2707 + random.uniform(-0.015, 0.015)]
        for r in riders
    }

    def send_ping(r):
        nonlocal failed_requests
        pos = rider_positions[r["id"]]
        pos[0] += random.uniform(-0.0005, 0.0005)
        pos[1] += random.uniform(-0.0005, 0.0005)
        code, _ = http_json(
            "POST",
            f"{base}/api/riders/{r['id']}/location",
            {"latitude": pos[0], "longitude": pos[1]},
            headers={"Authorization": f"Bearer {r['token']}"},
            timeout=5,
        )
        if code != 200:
            with stats_lock:
                failed_requests += 1

    def rider_location_loop():
        with concurrent.futures.ThreadPoolExecutor(max_workers=20) as pool:
            while not stop_event.is_set():
                start = time.monotonic()
                list(pool.map(send_ping, riders))
                stop_event.wait(max(0, 5 - (time.monotonic() - start)))

    def rider_offer_poller(rider):
        nonlocal failed_requests, expired_offers
        headers = {"Authorization": f"Bearer {rider['token']}"}
        while not stop_event.is_set():
            code, body = http_json("GET", f"{base}/api/riders/{rider['id']}/offers", headers=headers, timeout=10)
            if code == 200:
                for offer in body.get("offers", []):
                    offer_id = offer["offer_id"]
                    order_id = offer["order_id"]
                    acode, abody = http_json(
                        "POST",
                        f"{base}/api/riders/{rider['id']}/offers/{offer_id}/accept",
                        {},
                        headers=headers,
                        timeout=10,
                    )
                    now = time.monotonic()
                    with stats_lock:
                        if acode == 200:
                            assignments_by_order[order_id].append(rider["id"])
                            assignments_by_rider[rider["id"]].append(order_id)
                            if order_id in order_ready_ts:
                                dispatch_latencies_ms.append((now - order_ready_ts[order_id]) * 1000.0)
                        elif acode == 409:
                            expired_offers += 1
                        else:
                            failed_requests += 1
            else:
                with stats_lock:
                    failed_requests += 1
            stop_event.wait(0.4)

    loc_thread = threading.Thread(target=rider_location_loop, daemon=True)
    loc_thread.start()

    print(f"[2/4] Starting {len(riders)} concurrent rider offer pollers...")
    poller_pool = concurrent.futures.ThreadPoolExecutor(max_workers=len(riders))
    poller_futures = [poller_pool.submit(rider_offer_poller, r) for r in riders]

    print(f"[3/4] Creating, paying, and marking READY {args.orders} orders concurrently...")
    created_orders = []

    def create_and_ready_order(idx):
        nonlocal failed_requests
        cust = customers[idx % len(customers)]
        rest = restaurants[idx % len(restaurants)]
        order_payload = {
            "restaurant_id": rest["id"],
            "items": [{"name": "Masala Dosa", "quantity": 2, "unit_price": 125.00}],
            "delivery_latitude": 13.0827 + random.uniform(-0.02, 0.02),
            "delivery_longitude": 80.2707 + random.uniform(-0.02, 0.02),
        }
        code, order = http_json(
            "POST",
            f"{base}/api/orders",
            order_payload,
            headers={
                "Authorization": f"Bearer {cust['token']}",
                "Idempotency-Key": f"sim-{int(time.time())}-{idx}",
            },
        )
        if code not in (200, 201):
            with stats_lock:
                failed_requests += 1
            return None

        order_id = order["id"]
        wh_body = json.dumps({
            "id": f"evt_sim_{int(time.time())}_{idx}",
            "type": "payment.succeeded",
            "data": {"order_id": order_id, "amount": float(order["total"])},
        })
        sig = sign_webhook(webhook_secret, wh_body)
        req = urllib.request.Request(
            f"{base}/api/payments/webhook",
            data=wh_body.encode("utf-8"),
            headers={"Content-Type": "application/json", "X-Signature": sig},
            method="POST",
        )
        try:
            with urllib.request.urlopen(req, timeout=10) as resp:
                if resp.status != 200:
                    with stats_lock:
                        failed_requests += 1
                    return None
        except Exception:
            with stats_lock:
                failed_requests += 1
            return None

        rest_headers = {"Authorization": f"Bearer {rest['token']}"}
        c1, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "ACCEPTED"}, headers=rest_headers)
        ready_start = time.monotonic()
        with stats_lock:
            order_ready_ts[order_id] = ready_start
        c2, _ = http_json("POST", f"{base}/api/orders/{order_id}/status", {"status": "READY"}, headers=rest_headers)
        if c1 != 200 or c2 != 200:
            with stats_lock:
                failed_requests += 1
            return None

        return order_id

    with concurrent.futures.ThreadPoolExecutor(max_workers=20) as order_pool:
        for oid in order_pool.map(create_and_ready_order, range(args.orders)):
            if oid:
                created_orders.append(oid)

    print(f"      {len(created_orders)}/{args.orders} orders marked READY. Waiting {args.duration_sec}s for dispatch & acceptance...")
    time.sleep(args.duration_sec)
    stop_event.set()
    poller_pool.shutdown(wait=True)
    loc_thread.join()
    for future in poller_futures:
        future.result()

    duplicate_assignments = sum(1 for oid, rlist in assignments_by_order.items() if len(rlist) > 1)
    capacity_violations = sum(1 for rid, olist in assignments_by_rider.items() if len(olist) > args.capacity)
    assigned_orders = len(assignments_by_order)
    unassigned_orders = len(created_orders) - assigned_orders

    print("\n" + "=" * 60)
    print("TOMATO LIVE SIMULATOR REPORT")
    print("=" * 60)
    print(f"Total Orders Requested    : {args.orders}")
    print(f"Orders Marked READY       : {len(created_orders)}")
    print(f"Successfully Assigned     : {assigned_orders}")
    print(f"Unassigned (cap/timeout)  : {unassigned_orders}")
    print(f"Duplicate Assignments     : {duplicate_assignments}")
    print(f"Rider Capacity Violations : {capacity_violations}")
    print(f"Expired/Conflicted Offers : {expired_offers}")
    print(f"Failed HTTP Requests      : {failed_requests}")
    print(f"Dispatch Latency p50 (ms) : {percentile(dispatch_latencies_ms, 50):.1f}")
    print(f"Dispatch Latency p95 (ms) : {percentile(dispatch_latencies_ms, 95):.1f}")
    print(f"Dispatch Latency p99 (ms) : {percentile(dispatch_latencies_ms, 99):.1f}")
    print("=" * 60)

    if not dispatch_latencies_ms or len(created_orders) != args.orders or failed_requests:
        raise SystemExit("Incomplete run. Check HTTP failures and assignment coverage.")
    if duplicate_assignments > 0 or capacity_violations > 0:
        raise SystemExit("CRITICAL INVARIANT VIOLATION DETECTED!")


if __name__ == "__main__":
    main()
