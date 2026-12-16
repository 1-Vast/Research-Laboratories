"""资源预约真实 HTTP 冒烟；仅对一次性测试数据库运行（会创建资源和预约）。"""
from datetime import date, timedelta
import json
import os
import urllib.error
import urllib.request
import uuid

BASE = os.environ.get("LABFLOW_TEST_URL", "http://127.0.0.1:8080/api/v1").rstrip("/")
OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))
PASSWORD = os.environ["LABFLOW_DEMO_PASSWORD"]
checks = 0


def call(method, path, token=None, body=None):
    request = urllib.request.Request(
        BASE + path,
        data=json.dumps(body).encode() if body is not None else None,
        headers={"Content-Type": "application/json", **({"Authorization": "Bearer " + token} if token else {})},
        method=method,
    )
    try:
        response = OPENER.open(request)
    except urllib.error.HTTPError as error:
        response = error
    with response:
        raw = response.read()
        return response.status, json.loads(raw) if raw else None


def check(label, actual, expected):
    global checks
    if actual != expected:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
    checks += 1
    print(f"PASS {label}")


def login(name):
    status, result = call("POST", "/auth/login", body={"username": name, "password": PASSWORD})
    check(name + " login", status, 200)
    return result["data"]["accessToken"]


pi, member, outsider = (login(name) for name in ("pi", "researcher_a", "researcher_b"))
status, result = call("GET", "/labs", pi)
check("PI labs", status, 200)
lab = result["data"][0]["id"]
name = "smoke-" + uuid.uuid4().hex[:12]
status, result = call("POST", "/resources", pi, {"labId": lab, "name": name, "category": "GPU"})
check("register resource", status, 201)
resource = result["data"]["id"]
status, result = call("GET", f"/resources?labId={lab}&keyword={name}", member)
check("member can list resources", status, 200)
check("new resource visible in catalog", result["data"]["items"][0]["id"], resource)
status, result = call("GET", f"/resources/{resource}", member)
check("member can read resource", status, 200)
check("resource name", result["data"]["name"], name)
check("other lab cannot read resource", call("GET", f"/resources/{resource}", outsider)[0], 403)
check("member cannot register resource", call("POST", "/resources", member, {"labId": lab, "name": name + "x", "category": "GPU"})[0], 403)


def book(start, end):
    status, result = call("POST", "/bookings", member, {"resourceId": resource, "startAt": start, "endAt": end, "purpose": "HTTP smoke"})
    check("create pending booking", status, 201)
    check("pending status", result["data"]["status"], "PENDING")
    return result["data"]["id"]


day = date.today() + timedelta(days=7)
first = book(f"{day}T09:00:00Z", f"{day}T11:00:00Z")
second = book(f"{day}T10:00:00Z", f"{day}T12:00:00Z")
check("non-owner cannot cancel", call("POST", f"/bookings/{first}/cancel", outsider, {"version": 0})[0], 403)
check("member cannot approve", call("POST", f"/bookings/{first}/review", member, {"decision": "APPROVE", "version": 0})[0], 403)
status, result = call("POST", f"/bookings/{first}/review", pi, {"decision": "APPROVE", "version": 0})
check("approve", status, 200)
check("approved status", result["data"]["status"], "APPROVED")
status, result = call("POST", f"/bookings/{second}/review", pi, {"decision": "APPROVE", "version": 0})
check("overlap blocked", status, 409)
check("overlap error code", result["code"], "BOOKING_OVERLAP")
check("stale cancellation rejected", call("POST", f"/bookings/{first}/cancel", member, {"version": 0})[0], 409)
status, result = call("POST", f"/bookings/{first}/cancel", member, {"version": 1})
check("cancel approved booking", status, 200)
check("cancelled status", result["data"]["status"], "CANCELED")
check("released slot can be approved", call("POST", f"/bookings/{second}/review", pi, {"decision": "APPROVE", "version": 0})[0], 200)
check("approved booking cannot be reviewed again", call("POST", f"/bookings/{second}/review", pi, {"decision": "APPROVE", "version": 1})[0], 409)
status, result = call("GET", "/bookings?page=1&size=1", member)
check("pagination response", status, 200)
check("pagination page size", len(result["data"]["items"]), 1)
print(f"{checks} checks passed")
