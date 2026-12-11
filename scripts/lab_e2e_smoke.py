"""实验室管理 HTTP 冒烟。只对一次性测试数据库运行，会创建实验室及成员关系。"""

import json
import os
from urllib.error import HTTPError
from urllib.parse import urlencode
from urllib.request import ProxyHandler, Request, build_opener
from uuid import uuid4

BASE = os.environ.get("LABFLOW_TEST_URL", "http://127.0.0.1:8080/api/v1").rstrip("/")
OPENER = build_opener(ProxyHandler({}))


def request(label, method, path, expected, token=None, body=None, code=None):
    headers = {"Accept": "application/json"}
    if token is not None:
        headers["Authorization"] = f"Bearer {token}"
    if body is not None:
        headers["Content-Type"] = "application/json"
    http_request = Request(
        BASE + path,
        data=json.dumps(body).encode("utf-8") if body is not None else None,
        headers=headers,
        method=method,
    )
    try:
        response = OPENER.open(http_request, timeout=15)
    except HTTPError as error:
        response = error
    with response:
        raw = response.read()
        if response.status != expected:
            raise AssertionError(f"{label}: expected HTTP {expected}, got HTTP {response.status}")
    result = json.loads(raw) if raw else {}
    if code is not None:
        check(f"{label} error code", result.get("code"), code)
    else:
        print(f"PASS {label}")
    return result.get("data")


def check(label, actual, expected):
    if actual != expected:
        raise AssertionError(f"{label}: expected {expected!r}, got {actual!r}")
    print(f"PASS {label}")


def login(username, password):
    result = request(
        f"{username} login", "POST", "/auth/login", 200,
        body={"username": username, "password": password},
    )
    return result["accessToken"]


def create_lab(admin, code):
    lab = request(
        f"register lab {code}", "POST", "/labs", 201, admin,
        {"code": code, "name": f"Lab smoke {code}"},
    )
    check("registered lab code", lab["code"], code)
    return f"/labs/{lab['id']}"


def candidate(lab, token, username, for_appointment=False):
    query = urlencode({"username": username, "forAppointment": str(for_appointment).lower()})
    return request(f"find {username}", "GET", f"{lab}/member-candidates?{query}", 200, token)


def main():
    password = os.environ.get("LABFLOW_DEMO_PASSWORD")
    if not password:
        raise SystemExit("Set LABFLOW_DEMO_PASSWORD for the disposable test database.")
    admin = login("admin_demo", password)
    pi = login("pi_demo", password)
    researcher = login("researcher_a", password)
    outsider = login("researcher_b", password)

    suffix = uuid4().hex[:12].upper()
    lab = create_lab(admin, f"SMOKE-A-{suffix}")
    other_lab = create_lab(admin, f"SMOKE-B-{suffix}")
    request("PI cannot manage unassigned lab", "GET", f"{lab}/members", 403, pi, code="LAB_SCOPE_FORBIDDEN")

    pi_id = candidate(lab, admin, "pi_demo", for_appointment=True)
    request("appoint PI", "PATCH", f"{lab}/pi", 200, admin, {"userId": pi_id})
    request(
        "PI cannot manage another unassigned lab", "GET", f"{other_lab}/members", 403, pi,
        code="LAB_SCOPE_FORBIDDEN",
    )
    request(
        "appoint same PI in second lab", "PATCH", f"{other_lab}/pi", 200, admin, {"userId": pi_id},
    )
    request("PI can manage second lab", "GET", f"{other_lab}/members", 200, pi)
    request("researcher cannot read lab before joining", "GET", lab, 404, researcher, code="LAB_NOT_FOUND")

    member_id = candidate(lab, pi, "researcher_a")
    request("PI adds ordinary member", "PUT", f"{lab}/members/{member_id}", 200, pi)
    members = request("list lab members", "GET", f"{lab}/members", 200, pi)
    check("ordinary member role", next((m["memberType"] for m in members if m["userId"] == member_id), None), "MEMBER")
    request("researcher can read lab after joining", "GET", lab, 200, researcher)
    request("researcher cannot read other lab", "GET", other_lab, 404, researcher, code="LAB_NOT_FOUND")
    request("unrelated researcher cannot read new lab", "GET", lab, 404, outsider, code="LAB_NOT_FOUND")
    request("ordinary member cannot manage roster", "GET", f"{lab}/members", 403, researcher, code="FORBIDDEN")

    request("administrator revokes PI", "DELETE", f"{lab}/pi/{pi_id}", 204, admin)
    appointments = request("list remaining appointments", "GET", f"{lab}/pis", 200, admin)
    check("last PI was revoked", appointments, [])
    request("old PI token loses roster access", "GET", f"{lab}/members", 403, pi, code="LAB_SCOPE_FORBIDDEN")
    request("old PI token cannot remove members", "DELETE", f"{lab}/members/{member_id}", 403, pi, code="LAB_SCOPE_FORBIDDEN")
    request("former PI retains ordinary lab access", "GET", lab, 200, pi)
    request("other PI appointment remains active", "GET", f"{other_lab}/members", 200, pi)
    request("ordinary member remains in the lab", "GET", lab, 200, researcher)
    print("Lab management HTTP smoke passed")


if __name__ == "__main__":
    main()
