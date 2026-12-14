#!/usr/bin/env python3
"""Validate QuizHub's JSON-form OpenAPI and compare an optional release peer."""
import argparse
import hashlib
import json
from pathlib import Path
import re

CONTRACT = Path("docs/api/product-expansion-v2.openapi.yaml")
METHODS = {"get", "post", "put", "patch", "delete", "head", "options", "trace"}


def resolve(document, reference):
    if not reference.startswith("#/"):
        raise ValueError(f"Unexpected external reference: {reference}")
    target = document
    for part in reference[2:].split("/"):
        target = target[part.replace("~1", "/").replace("~0", "~")]
    return target


def validate_references(document, value):
    if isinstance(value, dict):
        if "$ref" in value:
            resolve(document, value["$ref"])
        for child in value.values():
            validate_references(document, child)
    elif isinstance(value, list):
        for child in value:
            validate_references(document, child)


def validate(content):
    document = json.loads(content)
    if document["openapi"] != "3.1.0" or not any(server["url"] == "/api/v1" for server in document["servers"]):
        raise ValueError("Expected OpenAPI 3.1 and /api/v1")
    validate_references(document, document)
    for route, path in document["paths"].items():
        required = set(re.findall(r"\{([^}]+)\}", route))
        for method, operation in path.items():
            if method not in METHODS:
                continue
            parameters = path.get("parameters", []) + operation.get("parameters", [])
            parameters = [resolve(document, p["$ref"]) if "$ref" in p else p for p in parameters]
            bound = {p["name"] for p in parameters if p["in"] == "path" and p.get("required") is True}
            if required != bound or not operation.get("responses"):
                raise ValueError(f"Invalid path parameters or responses: {method.upper()} {route}")
    return document["info"]["version"], len(document["paths"])


def normalized(path):
    return path.read_bytes().replace(b"\r\n", b"\n")


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--against", type=Path, help="OpenAPI file from an approved peer commit")
    args = parser.parse_args()
    content = normalized(CONTRACT)
    version, routes = validate(content)
    if args.against and normalized(args.against) != content:
        raise SystemExit("Approved peer contract differs")
    print(f"OpenAPI {version} | {routes} paths | sha256 {hashlib.sha256(content).hexdigest()}")
