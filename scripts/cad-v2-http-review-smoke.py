"""Exercise upload, re-recognition and room validation in an isolated local CAD stack."""

import argparse
import json
import os
import time
import uuid
from pathlib import Path
from urllib.error import HTTPError
from urllib.request import Request, urlopen


def exchange(base, path, method="GET", content=None, token=None, multipart=None):
    headers = {}
    if token:
        headers["Authorization"] = f"Bearer {token}"
    if content is not None:
        headers["Content-Type"] = "application/json"
        content = json.dumps(content).encode()
    elif multipart:
        boundary = str(uuid.uuid4())
        building, source = multipart
        headers["Content-Type"] = f"multipart/form-data; boundary={boundary}"
        content = (f'--{boundary}\r\nContent-Disposition: form-data; name="buildingId"\r\n\r\n{building}\r\n'
                   f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="fixture.dxf"\r\n'
                   "Content-Type: application/dxf\r\n\r\n").encode() + source.read_bytes() + f"\r\n--{boundary}--\r\n".encode()
    try:
        with urlopen(Request(base + path, data=content, method=method, headers=headers), timeout=10) as response:
            return response.status, json.load(response)
    except HTTPError as response:
        with response:
            return response.code, json.load(response)


def check(response, *allowed):
    status, value = response
    if status not in allowed:
        raise RuntimeError(f"HTTP {status}: {value.get('message', value.get('error', 'unexpected response'))}")
    return value


def reviewable(base, path, token):
    deadline = time.monotonic() + 90
    while time.monotonic() < deadline:
        run = check(exchange(base, path + "/progress", token=token), 200)
        if run["runStatus"] == "SUCCEEDED":
            return check(exchange(base, path, token=token), 200)
        if run["runStatus"] in {"FAILED", "CANCELLED"}:
            raise RuntimeError(run.get("errorMessage") or run["runStatus"])
        time.sleep(.5)
    raise TimeoutError("CAD review smoke test exceeded 90 seconds")


def publish_fixture(base, path, token, job, room, geometry):
    floor = job["floors"][0]
    point = floor["points"][0]
    payload = {"reviewVersion": job["reviewVersion"],
               "floors": [{**floor, "action": "CREATE", "selected": True}],
               "rooms": [{**room, "action": "CREATE", "selected": True, "confirmed": True}],
               "points": [{**point, "action": "CREATE", "selected": True, "confirmed": True,
                           "roomCandidateId": room["id"]}],
               "roomGeometries": [{"id": room["id"], "sheetId": floor["primarySheetId"],
                                  "geometry": {"type": "Polygon", "coordinates": geometry["coordinates"][:1]}}]}
    ready = check(exchange(base, path + "/review", "PUT", payload, token=token), 200)
    if ready["status"] != "READY_TO_PUBLISH":
        raise AssertionError(f"Controlled fixture is not ready: {ready.get('summary')}")
    published = check(exchange(base, f"{path}/publish?reviewVersion={ready['reviewVersion']}", "POST", token=token), 200)
    if published["status"] != "PUBLISHED":
        raise AssertionError("Reviewed fixture did not publish")
    check(exchange(base, path + "/parse", "POST", token=token), 409)
    return published["status"]


def adopt_fixture(base, path, token, job, room):
    sheet = next(item for item in job["sheets"] if item["id"] == job["floors"][0]["primarySheetId"])
    frame = {**sheet["bounds"], "title": "二层弱电平面图", "layout": "Model", "floorNo": 2}
    check(exchange(base, path + "/regions", "POST", {"reviewVersion": job["reviewVersion"], "regions": [frame]}, token=token), 200)
    fresh = reviewable(base, path, token)
    run = check(exchange(base, path + "/report", token=token), 200)["runs"][0]
    added = next(row for row in run["report"]["reparseDiff"]["sheets"] if row["state"] == "ADDED")["sheetKey"]
    choice = {"sheetKey": added, "kind": "SHEET", "key": added, "decision": "ADD"}
    body = {"reviewVersion": fresh["reviewVersion"], "parseToken": run["parseToken"], "choices": [choice]}
    result = check(exchange(base, path + "/recognition-diff/apply", "POST", body, token=token), 200)
    check(exchange(base, path + "/recognition-diff/apply", "POST", body, token=token), 409)
    if not any(r["id"] == room["id"] for f in result["floors"] for r in f["rooms"]):
        raise AssertionError("Adoption lost the manually reviewed room")
    if len(result["floors"]) != len(job["floors"]) + 1:
        raise AssertionError("Adoption did not create the selected floor")
    check(exchange(base, path + "/recognize-region", "POST", {"reviewVersion": result["reviewVersion"],
                   "sheetKey": added, "layers": [], "bounds": [15, 15, 55, 85]}, token=token), 200)
    reviewable(base, path, token)
    local = check(exchange(base, path + "/report", token=token), 200)["runs"][0]
    if not local["local"] or local["report"]["selection"]["sheetKey"] != added:
        raise AssertionError("The accepted sheet cannot participate in scoped recognition")
    return {"sheetKey": added, "localStatus": local["status"], "staleRequestStatus": 409}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--port", type=int, default=18080)
    parser.add_argument("--building", type=int, required=True, help="Fixture building in the disposable database")
    checks = parser.add_mutually_exclusive_group()
    checks.add_argument("--verify-publication", action="store_true", help="Publish this controlled fixture in the test building")
    checks.add_argument("--verify-adoption", action="store_true", help="Accept a new sheet and use it for local recognition")
    parser.add_argument("drawing", type=Path, help="Controlled DXF with at least one floor and one point")
    args = parser.parse_args()
    base = f"http://127.0.0.1:{args.port}"
    token = check(exchange(base, "/api/auth/login", "POST", {"username": "admin",
                  "password": os.environ["CAD_TEST_ADMIN_PASSWORD"]}), 200)["token"]
    endpoint = "/api/cad/imports"
    posted = check(exchange(base, endpoint, "POST", token=token, multipart=(args.building, args.drawing)), 200, 201)
    path = f"{endpoint}/{posted['id']}"
    parsed = reviewable(base, path, token)
    floor = parsed["floors"][0]
    if not floor["points"]:
        raise AssertionError("The selected fixture must produce points to verify retained identity")
    reviewed = check(exchange(base, path + "/candidates", "POST", {"kind": "ROOM", "floorCandidateId": floor["id"],
                     "reviewVersion": parsed["reviewVersion"], "code": "CAD-QA", "name": "人工补录 QA",
                     "xPercent": 35, "yPercent": 40}, token=token), 200)
    room = next(row for row in reviewed["floors"][0]["rooms"] if row["proposedCode"] == "CAD-QA")
    check(exchange(base, path + "/parse", "POST", token=token), 200)
    rerun = reviewable(base, path, token)
    retained = next(row for row in rerun["floors"][0]["rooms"] if row["id"] == room["id"])
    if retained["proposedName"] != room["proposedName"] or rerun["floors"][0]["points"][0]["id"] != floor["points"][0]["id"]:
        raise AssertionError("Re-recognition replaced reviewed candidate data")
    report = check(exchange(base, path + "/report", token=token), 200)["runs"][0]["report"]
    if "reparseDiff" not in report:
        raise AssertionError("The second run has no recorded difference")
    geometry = {"type": "Polygon", "coordinates": [
        [[5, 5], [40, 5], [40, 40], [5, 40], [5, 5]],
        [[60, 60], [80, 60], [80, 80], [60, 80], [60, 60]],
    ]}
    rejected, _ = exchange(base, path + "/review", "PUT", {"reviewVersion": rerun["reviewVersion"],
                           "roomGeometries": [{"id": room["id"], "sheetId": floor["primarySheetId"], "geometry": geometry}]}, token=token)
    latest = check(exchange(base, path, token=token), 200)
    if rejected != 400 or latest["reviewVersion"] != rerun["reviewVersion"]:
        raise AssertionError("Invalid room topology was saved or advanced the review version")
    evidence = {"jobId": posted["id"], "manualRoomId": room["id"], "retainedPointId": floor["points"][0]["id"],
                "reparseDiff": report["reparseDiff"], "invalidPolygonHttpStatus": rejected}
    if args.verify_publication:
        evidence["publicationStatus"] = publish_fixture(base, path, token, latest, room, geometry)
    if args.verify_adoption:
        evidence["recognitionAdoption"] = adopt_fixture(base, path, token, latest, room)
    print(json.dumps(evidence, ensure_ascii=False))


if __name__ == "__main__":
    main()
