#!/usr/bin/env python3
"""Fail closed on an unreadable report and on fixable critical findings."""
import json
from pathlib import Path
import sys

report = json.loads(Path(sys.argv[1]).read_bytes())
if not isinstance(report.get("Results"), list) or not report["Results"]:
    sys.exit("Image scan did not report any package targets")
findings = [item for result in report["Results"] for item in (result.get("Vulnerabilities") or [])]
blocking = [item for item in findings if item.get("Severity") == "CRITICAL" and item.get("FixedVersion")]
print(f"High/critical findings: {len(findings)}. Fixable critical: {len(blocking)}.")
for item in blocking:
    print(f"{item['VulnerabilityID']} {item['PkgName']} fixed in {item['FixedVersion']}", file=sys.stderr)
sys.exit(bool(blocking))
