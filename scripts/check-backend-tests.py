"""Validate a clean Maven Surefire run, including environment-gated suites."""

import argparse
from pathlib import Path
import xml.etree.ElementTree as ET

BACKEND = Path(__file__).resolve().parents[1] / "backend"
SOURCES = BACKEND / "src/test/java"
# Minimum counts prevent unrelated new tests from masking lost integration coverage.
INTEGRATION_MINIMUM = {
    "service.AssetOwnershipPostgresTest": 16,
    "service.MonitoringPostgresTest": 58,
    "service.SppOperationsPostgresTest": 5,
    "service.CadUploadPostgresTest": 25,
    "service.CampusPostgresTest": 2,
    "service.BasicDataPostgresTest": 2,
    "service.DtuConfigTaskPostgresTest": 1,
    "service.LinkHealthPostgresTest": 21,
    "rack.RfidLedgerPostgresTest": 1,
    "rack.MultiRackPostgresTest": 22,
}


def check(reports, minimum):
    counts = {}
    totals = dict(tests=0, failures=0, errors=0, skipped=0)
    problems = []
    for path in sorted(reports.glob("TEST-*.xml")):
        suite = ET.parse(path).getroot()
        name = suite.attrib["name"]
        cases = suite.findall("testcase")
        if name in counts or not cases or len(cases) != int(suite.attrib["tests"]):
            problems.append(f"{name}: duplicate, empty or incomplete report")
        counts[name] = len(cases)
        for key in totals:
            totals[key] += int(suite.attrib[key])
        for case in cases:
            for outcome in ("failure", "error", "skipped"):
                if case.find(outcome) is not None:
                    problems.append(f"{name}.{case.get('name')}: {outcome}")

    for path in sorted(SOURCES.rglob("*Test.java")):
        name = ".".join(path.relative_to(SOURCES).with_suffix("").parts)
        if name not in counts:
            problems.append(f"Missing Surefire report for {name}")
    for suffix, required in INTEGRATION_MINIMUM.items():
        actual = counts.get("com.smartpatch.panel." + suffix, 0)
        print(f"{suffix}: {actual} tests (minimum {required})")
        if actual < required:
            problems.append(f"{suffix}: expected at least {required} tests")

    print(f"Surefire: {len(counts)} suites, " + ", ".join(f"{k}={v}" for k, v in totals.items()))
    if totals["tests"] < minimum:
        problems.append(f"Expected at least {minimum} tests")
    if any(totals[key] for key in ("failures", "errors", "skipped")):
        problems.append("Failures, errors and skipped tests must all be zero")
    if problems:
        raise SystemExit("\n".join(problems))


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minimum", type=int, required=True)
    parser.add_argument("--reports", type=Path, default=BACKEND / "target/surefire-reports")
    args = parser.parse_args()
    check(args.reports, args.minimum)
