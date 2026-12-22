"""Bounded test of a dedicated Tomato evaluation deployment. Requires requests."""
import argparse
from collections import Counter
from concurrent.futures import ThreadPoolExecutor
import json
import os
import random
import threading
import time
import uuid

import requests
from simulator import sign_webhook, percentile

clock = time.monotonic
local = threading.local()
secret = os.environ["PAYMENT_WEBHOOK_SECRET"]
counts = Counter()
lock = threading.Lock()


def headers(actor):
    return {"Authorization": "Bearer " + actor["token"]} if actor else {}


def call(stage, path, actor=None, body=None, extra=None, expected=(200, 201)):
    if not hasattr(local, "session"):
        local.session = requests.Session()
    raw = json.dumps(body).encode() if body is not None else None
    h = {"Content-Type": "application/json", **headers(actor), **(extra or {})}
    if stage == "pay":
        h["X-Signature"] = sign_webhook(secret, raw.decode())
    resp = local.session.request("POST" if raw else "GET", base + path, data=raw,
                                 headers=h, timeout=(6, 60 if stage in ("health", "actors") else 12),
                                 allow_redirects=False)
    with lock:
        counts[f"{stage} {resp.status_code}"] += 1
    if resp.status_code not in expected:
        raise RuntimeError(f"{stage} HTTP {resp.status_code}")
    return resp.json()


def prepare(i, actors, lat, lng, owned, starts, smoke=False):
    customer = actors["customers"][i % len(actors["customers"])]
    restaurant = actors["restaurants"][i % len(actors["restaurants"])]
    key = "sim-" + uuid.uuid4().hex
    payload = {"restaurant_id": restaurant["id"], "delivery_latitude": lat + random.uniform(-.02, .02),
               "delivery_longitude": lng + random.uniform(-.02, .02),
               "items": [{"name": "Dispatch simulation", "quantity": 1, "unit_price": 100}]}
    order = call("create", "/api/orders", customer, payload, {"Idempotency-Key": key})
    oid = order["id"]
    owned[oid] = customer
    path = "/api/orders/" + oid + "/status"
    if smoke:
        replay = call("repeat", "/api/orders", customer, payload, {"Idempotency-Key": key})
        assert replay["id"] == oid
        call("unpaid", path, restaurant, {"status": "ACCEPTED"}, expected=(400, 409, 422))
    event = {"id": key, "type": "payment.succeeded", "data": {"order_id": oid, "amount": order["total"]}}
    if smoke:
        call("unsigned", "/api/payments/webhook", body=event, expected=(401,))
    call("pay", "/api/payments/webhook", body=event)
    if smoke:
        call("pay", "/api/payments/webhook", body=event, expected=(409,))
    call("kitchen", path, restaurant, {"status": "ACCEPTED"})
    starts[oid] = clock()
    call("ready", path, restaurant, {"status": "READY"})
    return oid


def check_stream(customer, rider, oid, lat, lng):
    with requests.get(base + "/api/orders/" + oid + "/track", headers=headers(customer),
                      stream=True, timeout=12) as response:
        response.raise_for_status()
        for line in response.iter_lines(chunk_size=1):
            if line.startswith(b"data:"):
                event = json.loads(line[5:])
                print("tracking", event.get("order_status"), event.get("eta_seconds"))
                if event.get("rider_latitude") == lat and event.get("eta_seconds") is not None:
                    return
                call("location", f"/api/riders/{rider['id']}/location", rider, {"lat": lat, "lng": lng})
    raise RuntimeError("No updated SSE received")


def smoke_test():
    lat, lng = 17.38, 78.48
    actors = call("actors", "/api/eval/actors", body={"riders": 1, "restaurants": 1, "customers": 1,
                  "near": {"lat": lat, "lng": lng}, "rider_capacity": 3})
    rider = actors["riders"][0]
    owned, starts = {}, {}
    try:
        oid = prepare(0, actors, lat, lng, owned, starts, True)
        path = f"/api/riders/{rider['id']}/offers"
        while clock() - starts[oid] < 25:
            for offer in call("poll", path, rider)["offers"]:
                if offer["order_id"] != oid:
                    continue
                call("accept", path + "/" + offer["offer_id"] + "/accept", rider, {})
                print("READY to acceptance", round(clock() - starts[oid], 2), "seconds")
                check_stream(owned[oid], rider, oid, lat, lng)
                answer = call("support", "/api/support/ask", owned[oid],
                              {"order_id": oid, "question": "Where is my order?"})
                assert answer["grounded"] and answer["order_id"] == oid and answer["tools_called"]
                delay = call("support", "/api/support/ask", owned[oid],
                             {"order_id": oid, "question": "Why is it late?"})
                assert delay["grounded"] and delay["delay_classification"]
                print("support", answer["source"], answer["tools_called"], delay["delay_classification"]["category"])
                for status in ("PICKED_UP", "DELIVERED"):
                    call(status, "/api/orders/" + oid + "/status", rider, {"status": status})
                del owned[oid]
                return
            time.sleep(1)
        raise RuntimeError("No async offer within 25 seconds")
    finally:
        for oid, customer in owned.items():
            call("release", f"/api/orders/{oid}/status", customer, {"status": "CANCELLED"})


def load_test(lat, lng):
    # Isolate this run from the demo restaurant and previously seeded riders.
    seed = clock()
    actors = call("actors", "/api/eval/actors", body={"riders": 100, "restaurants": 10, "customers": 50,
                  "near": {"lat": lat, "lng": lng}, "rider_capacity": 3})
    riders = actors["riders"]
    assert len(riders) == 100 and all(r["capacity"] == 3 for r in riders)
    print("Seeded 100 riders in", round(clock() - seed, 2), "seconds")
    stop = threading.Event()
    owned, starts, ready = {}, {}, set()
    accepted, errors, times = [], Counter(), []
    begin = clock()

    def record(stage, exc):
        msg = str(exc) if isinstance(exc, RuntimeError) else type(exc).__name__
        with lock:
            errors[stage + " " + msg] += 1
            if sum(errors.values()) >= 30:
                stop.set()

    def drive(idx):
        rider = riders[idx]
        rid = rider["id"]
        path = "/api/riders/" + rid
        x, y = lat + random.uniform(-.014, .014), lng + random.uniform(-.014, .014)
        slots = 3
        tick = 0
        due = begin + idx * .025
        while not stop.wait(max(0, due - clock())) and clock() - begin < 140:
            try:
                if tick % 2 == 0:
                    x += random.uniform(-.0004, .0004)
                    y += random.uniform(-.0004, .0004)
                    call("ping", path + "/location", rider, {"lat": x, "lng": y})
                if slots:
                    for offer in call("poll", path + "/offers", rider)["offers"]:
                        oid = offer["order_id"]
                        if oid not in starts:
                            continue
                        result = call("accept", path + "/offers/" + offer["offer_id"] + "/accept", rider, {})
                        now = clock()
                        assert result["order_id"] == oid and result["rider_id"] == rid
                        with lock:
                            accepted.append((oid, rid, now - begin))
                            times.append((now - starts[oid]) * 1000)
                        slots -= 1
            except Exception as exc:
                record("rider", exc)
            tick += 1
            due = max(due + 2.5, clock() + .1)

    def submit(i):
        if stop.wait(max(0, begin + 2.5 + i * .30 - clock())):
            return
        try:
            ready.add(prepare(i, actors, lat, lng, owned, starts))
        except Exception as exc:
            record("order", exc)

    def read_back(customer):
        return {o["id"]: o["assigned_rider_id"] for o in call("audit", "/api/orders", customer)
                if o["id"] in owned and o["assigned_rider_id"]}

    def release(oid):
        # Only cancel orders this process created. No database deletes.
        try:
            call("release", f"/api/orders/{oid}/status", owned[oid], {"status": "CANCELLED"})
        except Exception as exc:
            record("release", exc)

    try:
        with ThreadPoolExecutor(100) as drivers, ThreadPoolExecutor(16) as orders:
            driving = [drivers.submit(drive, i) for i in range(100)]
            placing = [orders.submit(submit, i) for i in range(300)]
            try:
                while not stop.wait(5):
                    duration = clock() - begin
                    print(round(duration, 1), "s | placed", len(owned), "ready", len(ready),
                          "accepted", len(accepted), "errors", dict(errors))
                    if len(accepted) == 300 or duration >= 135:
                        break
            finally:
                stop.set()
            for future in placing + driving:
                future.result()
        with ThreadPoolExecutor(6) as pool:
            actual = {}
            for batch in pool.map(read_back, actors["customers"]):
                actual.update(batch)
        observed = {oid: rid for oid, rid, _ in accepted}
        usage = Counter(actual.values())
        print("Accepted by 120s", sum(t <= 120 for _, _, t in accepted),
              "last acceptance (s)", round(max((t for _, _, t in accepted), default=0), 2))
        print("Customer readback", len(actual), "riders", len(usage),
              "max load", max(usage.values(), default=0), "matches", actual == observed)
        print("Duplicate accepts", len(accepted) - len(observed),
              "capacity violations", sum(v > 3 for v in usage.values()))
        print("READY request to accepted response ms",
              {p: round(percentile(times, p), 1) for p in (50, 95, 99)})
        assert len(ready) == len(accepted) == len(observed) == 300 and actual == observed
        assert len(usage) == 100 and max(usage.values()) == 3 and max(t for _, _, t in accepted) <= 120
    finally:
        print("Releasing test orders", len(owned))
        with ThreadPoolExecutor(6) as pool:
            list(pool.map(release, owned))
        print("Errors", dict(errors))
    if errors:
        raise RuntimeError("HTTP errors during run")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--base-url", required=True)
    parser.add_argument("--load-near", nargs=2, type=float, metavar=("LAT", "LNG"))
    args = parser.parse_args()
    base = args.base_url.rstrip("/")
    try:
        start = clock()
        assert call("health", "/actuator/health")["status"] == "UP"
        print("Health response in", round(clock() - start, 2), "seconds")
        if args.load_near:
            load_test(*args.load_near)
        else:
            smoke_test()
    finally:
        print(dict(counts))
