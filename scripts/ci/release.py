#!/usr/bin/env python3
"""Publish and deploy a verified QuizHub image without SSH or runtime secrets."""
import argparse
import datetime as dt
import json
import os
import re
import subprocess
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path

REPOSITORY = "rzajahangirov/quizhub-backend"
IMAGE = f"ghcr.io/{REPOSITORY}"
SOURCE = f"https://github.com/{REPOSITORY}"
SHA = r"[0-9a-f]{40}"
DIGEST = r"sha256:[0-9a-f]{64}"
GITHUB_ID = r"[1-9][0-9]{0,19}"
V2_BASE = "326ffa4533bf8fa4ebef6cfef4a59bcc91476ade"
READY_STATUSES = {"Pending", "InProgress", "Delayed"}


class ReleaseError(Exception):
    pass


def validated(value, rule, field):
    if not isinstance(value, str) or not re.fullmatch(rule, value):
        raise ReleaseError(f"Missing or invalid {field}")
    return value


def run(*args, allow_error=False):
    result = subprocess.run(args, text=True, capture_output=True, check=False)
    if result.returncode and not allow_error:
        raise ReleaseError(f"{args[0]} {args[1]} failed (exit {result.returncode})")
    return result


def output(**values):
    if "GITHUB_OUTPUT" in os.environ:
        with open(os.environ["GITHUB_OUTPUT"], "a", encoding="utf8") as stream:
            for name, value in values.items():
                print(f"{name}={value}", file=stream)


def summary(message):
    print(message)
    if "GITHUB_STEP_SUMMARY" in os.environ:
        with open(os.environ["GITHUB_STEP_SUMMARY"], "a", encoding="utf8") as stream:
            print(message, file=stream)


def allowed(event, ref, environment, action, variables):
    if ref != "refs/heads/main" or environment not in {"staging", "production", "publish"}:
        return False
    if variables.get("QUIZHUB_RELEASE_ENABLED") != "true":
        return False
    if environment == "publish":
        return event == "workflow_dispatch" and action == "deploy"
    if variables.get("QUIZHUB_ACTIVE_ENVIRONMENT") != environment:
        return False
    if environment == "staging":
        return action in {"deploy", "rollback"} and event == "workflow_dispatch" and variables.get("STAGING_DEPLOY_ENABLED") == "true"
    if variables.get("PRODUCTION_DEPLOY_ENABLED") != "true":
        return False
    return event == "workflow_dispatch" or (
        event == "push" and action == "deploy" and variables.get("PRODUCTION_AUTO_DEPLOY_ENABLED") == "true"
    )


def select():
    event = os.environ["GITHUB_EVENT_NAME"]
    ref = os.environ["GITHUB_REF"]
    environment = "production" if event == "push" else os.environ["RELEASE_TARGET"]
    action = "deploy" if event == "push" else os.environ["RELEASE_ACTION"]
    validated(action, r"deploy|promote|rollback", "action")
    if not allowed(event, ref, environment, action, os.environ):
        raise ReleaseError("Release target is disabled or the workflow ref is not approved")
    commit = validated(os.environ["GITHUB_SHA"] if event == "push" else os.getenv("RELEASE_COMMIT"), SHA, "commit")
    version = os.getenv("RELEASE_VERSION", "")
    if version:
        validated(version, r"v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", "version")
    source_run = os.getenv("SOURCE_RUN_ID", "")
    reuse_published = environment == "staging" and action == "deploy" and bool(source_run)
    if action == "promote":
        validated(source_run, GITHUB_ID, "successful staging run ID")
        if version:
            raise ReleaseError("Promotion reuses the staged image and does not assign new tags")
    elif reuse_published:
        validated(source_run, GITHUB_ID, "successful publish-only run ID")
        if version:
            raise ReleaseError("Staging reuse does not assign new tags")
    elif source_run:
        raise ReleaseError("The source run is only accepted for staging deploy or production promotion")
    digest = os.getenv("ROLLBACK_DIGEST", "")
    current = os.getenv("EXPECTED_CURRENT_DIGEST", "")
    if action == "rollback":
        validated(digest, DIGEST, "rollback digest")
        validated(current, DIGEST, "expected current digest")
        if version or digest == current:
            raise ReleaseError("Rollback requires a different known-good digest and no new version")
    else:
        if digest or current:
            raise ReleaseError("Rollback inputs are only accepted for rollback")
        run("git", "merge-base", "--is-ancestor", V2_BASE, commit)
        if environment == "production":
            main = run("git", "rev-parse", "refs/remotes/origin/main").stdout.strip()
            if commit != main:
                raise ReleaseError("A production release must target the current main HEAD")
        else:
            branch = validated(os.getenv("STAGING_APPROVED_BRANCH") or "feature/product-expansion-v2",
                               r"[A-Za-z0-9][A-Za-z0-9/_.-]{0,100}", "approved branch")
            run("git", "check-ref-format", "refs/heads/" + branch)
            run("git", "merge-base", "--is-ancestor", commit, "refs/remotes/origin/" + branch)
    output(commit=commit, target=environment, action=action, version=version, rollback_digest=digest,
           expected_current=current or "none", source_run=source_run, reuse_published=str(reuse_published).lower())
    summary(f"Selected {environment} {action}, commit `{commit}`")


def inspect_image(reference):
    return json.loads(run("docker", "image", "inspect", reference).stdout)[0]


def verify_image(image, commit):
    labels = image["Config"]["Labels"] or {}
    if labels.get("org.opencontainers.image.source") != SOURCE or labels.get("org.opencontainers.image.revision") != commit:
        raise ReleaseError("Image OCI source or revision label does not match the selected commit")
    validated(labels.get("org.quizhub.openapi.sha256"), r"[0-9a-f]{64}", "image OpenAPI SHA-256")
    validated(labels.get("org.quizhub.migrations.sha256"), r"[0-9a-f]{64}", "image migration fingerprint")
    validated(labels.get("org.quizhub.migrations.version"), r"[1-9][0-9]*", "image Flyway version")
    if image["Architecture"] != "amd64" or image["Os"] != "linux" or image["Config"]["User"] != "10001:10001":
        raise ReleaseError("Image platform or runtime user is invalid")


def lookup(tag):
    pulled = run("docker", "pull", tag, allow_error=True)
    if pulled.returncode:
        missing = pulled.stderr.lower()
        if "manifest unknown" in missing or re.search(r"manifest for .* not found", missing):
            return None
        raise ReleaseError("Registry lookup failed. Check package access and registry availability.")
    image = inspect_image(tag)
    references = [ref for ref in image.get("RepoDigests", []) if ref.startswith(IMAGE + "@")]
    if len(references) != 1:
        raise ReleaseError("Registry did not supply a unique manifest digest")
    digest = validated(references[0].split("@")[1], DIGEST, "published digest")
    return image, digest


def publish():
    commit = validated(os.environ["RELEASE_COMMIT"], SHA, "commit")
    version = os.getenv("RELEASE_VERSION", "")
    local = "quizhub-backend:verified"
    candidate = inspect_image(local)
    verify_image(candidate, commit)
    target = f"{IMAGE}:sha-{commit}"
    remote = lookup(target)
    if remote is None:
        run("docker", "tag", local, target)
        run("docker", "push", target)
        remote = lookup(target)
    if not remote:
        raise ReleaseError("Published image could not be resolved")
    verify_image(remote[0], commit)
    if remote[0]["Id"] != candidate["Id"]:
        raise ReleaseError("Existing SHA tag differs from the verified candidate and cannot be overwritten")
    digest = remote[1]
    if version:
        validated(version, r"v(0|[1-9]\d*)\.(0|[1-9]\d*)\.(0|[1-9]\d*)", "version")
        named = f"{IMAGE}:{version}"
        existing = lookup(named)
        if existing is None:
            run("docker", "tag", local, named)
            run("docker", "push", named)
            existing = lookup(named)
        if not existing or existing[1] != digest:
            raise ReleaseError("Version tag is already assigned to a different digest")
    reference = IMAGE + "@" + digest
    manifest = {"repository": SOURCE, "commit": commit, "image": reference, "version": version or None,
                "openapi_sha256": candidate["Config"]["Labels"]["org.quizhub.openapi.sha256"],
                "migrations_sha256": candidate["Config"]["Labels"]["org.quizhub.migrations.sha256"],
                "flyway_version": candidate["Config"]["Labels"]["org.quizhub.migrations.version"],
                "run": os.environ["GITHUB_RUN_ID"], "target": os.environ["RELEASE_TARGET"], "platform": "linux/amd64"}
    Path("release-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf8")
    output(image=reference)
    summary(f"Verified image `{reference}`")


def github_api(path):
    url = SOURCE.replace("https://github.com/", "https://api.github.com/repos/") + path
    request = urllib.request.Request(url, headers={"Authorization": "Bearer " + os.environ["GH_TOKEN"],
                                                  "Accept": "application/vnd.github+json"})
    with urllib.request.urlopen(request, timeout=15) as response:
        return json.load(response)


def verify_publish_run():
    run_id = validated(os.environ["SOURCE_RUN_ID"], GITHUB_ID, "publish-only run ID")
    path = "/actions/runs/" + run_id
    source = github_api(path)
    if (str(source["id"]) != run_id or source["path"] != ".github/workflows/backend-release.yml"
            or source["head_branch"] != "main" or source["event"] != "workflow_dispatch"
            or source["status"] != "completed" or source["conclusion"] != "success"
            or source["repository"]["full_name"] != REPOSITORY
            or source["head_repository"]["full_name"] != REPOSITORY):
        raise ReleaseError("Staging reuse requires a successful main-controlled Backend Release in this repository")

    attempt = validated(str(source["run_attempt"]), GITHUB_ID, "source run attempt")
    jobs = github_api(f"{path}/attempts/{attempt}/jobs?per_page=100")["jobs"]
    conclusions = {job["name"]: job["conclusion"] for job in jobs}
    if (conclusions.get("Check release authorization") != "success"
            or conclusions.get("verify / Verify backend") != "success"
            or conclusions.get("Publish immutable backend image") != "success"
            or conclusions.get("Deploy to approved environment") != "skipped"):
        raise ReleaseError("Source run must verify and publish the image without deploying it")

    artifacts = github_api(path + "/artifacts?name=backend-release-manifest")["artifacts"]
    if (len(artifacts) != 1 or artifacts[0]["name"] != "backend-release-manifest"
            or artifacts[0]["expired"] is not False):
        raise ReleaseError("Source run must have one unexpired release manifest artifact")
    artifact = artifacts[0]
    validated(artifact.get("digest"), DIGEST, "release manifest archive digest")
    output(artifact_id=validated(str(artifact["id"]), GITHUB_ID, "release manifest artifact ID"))


def reuse_published_image():
    run_id = validated(os.environ["SOURCE_RUN_ID"], GITHUB_ID, "publish-only run ID")
    commit = validated(os.environ["RELEASE_COMMIT"], SHA, "commit")
    manifest = json.loads(Path("published-manifest/release-manifest.json").read_bytes())
    if (manifest["run"] != run_id or manifest["target"] != "publish" or manifest["commit"] != commit
            or manifest["repository"] != SOURCE or manifest["platform"] != "linux/amd64"):
        raise ReleaseError("Published manifest does not match the selected source run and staging commit")

    reference = validated(manifest["image"], re.escape(IMAGE) + "@" + DIGEST, "published image")
    run("docker", "pull", "--platform", "linux/amd64", reference)
    image = inspect_image(reference)
    if reference not in image.get("RepoDigests", []):
        raise ReleaseError("Registry image does not have the verified manifest digest")
    verify_image(image, commit)
    labels = image["Config"]["Labels"]
    if (manifest["openapi_sha256"] != labels["org.quizhub.openapi.sha256"]
            or manifest["migrations_sha256"] != labels["org.quizhub.migrations.sha256"]
            or manifest["flyway_version"] != labels["org.quizhub.migrations.version"]):
        raise ReleaseError("Published manifest fingerprints do not match the registry image")

    manifest.update(run=os.environ["GITHUB_RUN_ID"], target="staging", source_run=run_id)
    Path("release-manifest.json").write_text(json.dumps(manifest, indent=2) + "\n", encoding="utf8")
    output(image=reference)
    summary(f"Staging will use verified image `{reference}` from publish-only run {run_id}")


def promote():
    run_id = validated(os.environ["SOURCE_RUN_ID"], r"[1-9][0-9]{0,19}", "staging run ID")
    commit = validated(os.environ["RELEASE_COMMIT"], SHA, "commit")
    staged = github_api("/actions/runs/" + run_id)
    if (staged["path"] != ".github/workflows/backend-release.yml" or staged["head_branch"] != "main"
            or staged["event"] != "workflow_dispatch" or staged["conclusion"] != "success"):
        raise ReleaseError("Promotion requires a successful main-controlled staging release")
    jobs = github_api("/actions/runs/" + run_id + "/jobs")["jobs"]
    if not any(job["name"] == "Deploy to approved environment" and job["conclusion"] == "success" for job in jobs):
        raise ReleaseError("Source staging run has no successful deployment receipt")
    manifest = json.loads(Path("staged-manifest/release-manifest.json").read_bytes())
    if (manifest["run"] != run_id or manifest["target"] != "staging" or manifest["commit"] != commit
            or manifest["repository"] != SOURCE or manifest["platform"] != "linux/amd64"):
        raise ReleaseError("Staging manifest does not match the approved production commit")
    image = validated(manifest["image"], re.escape(IMAGE) + "@" + DIGEST, "staged image")
    validated(manifest["openapi_sha256"], r"[0-9a-f]{64}", "staged OpenAPI SHA-256")
    validated(manifest["migrations_sha256"], r"[0-9a-f]{64}", "staged migration fingerprint")
    validated(manifest["flyway_version"], r"[1-9][0-9]*", "staged Flyway version")
    output(image=image)
    summary(f"Promoting the already verified staging artifact `{image}` from run {run_id}")


def https_origin(value):
    parsed = urllib.parse.urlsplit(value)
    if (parsed.scheme != "https" or not parsed.hostname or not re.fullmatch(r"[a-zA-Z0-9.-]+", parsed.hostname)
            or parsed.netloc != parsed.hostname or parsed.path not in {"", "/"} or parsed.query or parsed.fragment):
        raise ReleaseError("Expected a plain HTTPS origin without port, credentials or path")
    return f"https://{parsed.hostname}"


def ssm_arguments(environment, action, commit, image, current, generation):
    validated(environment, r"staging|production", "environment")
    validated(action, r"deploy|rollback", "action")
    validated(commit, SHA, "commit")
    validated(image, re.escape(IMAGE) + "@" + DIGEST, "image reference")
    digest = image.split("@", 1)[1]
    validated(current, r"none|" + DIGEST, "expected current digest")
    validated(generation, r"[0-9]{20}-[0-9]{20}", "generation")
    if (action == "deploy") != (current == "none"):
        raise ReleaseError("Expected-current is required for rollback only")
    return {key: [value] for key, value in {
        "Environment": environment, "Operation": action, "Digest": digest, "Revision": commit,
        "ExpectedCurrentDigest": current, "Generation": generation
    }.items()}


def wait_for_ssm(command, instance):
    for _ in range(90):
        result = run("aws", "ssm", "get-command-invocation", "--command-id", command, "--instance-id", instance,
                     "--query", "{status:Status,code:ResponseCode}", "--output", "json", allow_error=True)
        if result.returncode and "InvocationDoesNotExist" not in result.stderr:
            raise ReleaseError(f"Could not read deployment command {command}; inspect it before retrying")
        if not result.returncode:
            invocation = json.loads(result.stdout)
            status = invocation["status"]
            if status == "Success" and invocation["code"] == 0:
                return
            if status not in READY_STATUSES:
                raise ReleaseError(f"SSM {command}: {status}, exit {invocation['code']}; inspect server history")
        time.sleep(10)
    raise ReleaseError(f"SSM {command} monitoring timed out; check completion on the server before retrying")


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, request, fp, code, msg, headers, newurl):
        return None


def smoke(origin):
    opener = urllib.request.build_opener(NoRedirect())

    def probe(path, expected):
        try:
            with opener.open(origin + path, timeout=10) as reply:
                if reply.status == expected:
                    return json.loads(reply.read(256 * 1024))
        except urllib.error.HTTPError as error:
            if error.code == expected:
                return json.loads(error.read(8192))
        return {}

    for attempt in range(3):
        try:
            public = probe("/api/v1/discover/categories", 200)
            protected = probe("/api/v1/quizzes", 401)
            if isinstance(public.get("data"), list) and protected.get("code") == "UNAUTHENTICATED":
                return
        except (OSError, ValueError):
            pass
        if attempt != 2:
            time.sleep(5)
    raise ReleaseError("HTTPS smoke check failed on the public v1 API or protected endpoint")


def deploy():
    env = os.environ
    environment = env["RELEASE_TARGET"]
    action = env["RELEASE_ACTION"]
    if not allowed(env["GITHUB_EVENT_NAME"], env["GITHUB_REF"], environment, action, env):
        raise ReleaseError("Deployment gates closed")
    commit = validated(env["RELEASE_COMMIT"], SHA, "commit")
    if environment == "production" and action != "rollback" and github_api("/git/ref/heads/main")["object"]["sha"] != commit:
        raise ReleaseError("Release is stale: main has advanced")
    run_id = validated(env["GITHUB_RUN_ID"], r"[0-9]{1,20}", "workflow run ID")
    started = github_api("/actions/runs/" + run_id)["created_at"]
    epoch = int(dt.datetime.fromisoformat(started).timestamp())
    generation = f"{epoch:020}-{int(run_id):020}"
    image = env["RELEASE_IMAGE"] if action != "rollback" else IMAGE + "@" + env["ROLLBACK_DIGEST"]
    operation = "deploy" if action == "promote" else action
    params = ssm_arguments(environment, operation, commit, image, env["EXPECTED_CURRENT_DIGEST"], generation)
    instance = validated(env.get("SSM_INSTANCE_ID"), r"i-[0-9a-f]{17}", "instance ID")
    if environment == "production" and instance == "i-0e730e5906cee732c":
        raise ReleaseError("The current staging instance cannot receive production deployment")
    document = validated(env.get("SSM_DOCUMENT_NAME"), "QuizHubDeploy" + environment.title(), "SSM document name")
    doc_version = validated(env.get("SSM_DOCUMENT_VERSION"), r"[1-9][0-9]{0,5}", "SSM document version")
    configured_origin = env.get("API_HTTPS_ORIGIN", "")
    origin = https_origin(configured_origin) if configured_origin or environment == "production" else None
    command = run("aws", "ssm", "send-command", "--instance-ids", instance, "--document-name", document,
                  "--document-version", doc_version, "--parameters", json.dumps(params), "--timeout-seconds", "120",
                  "--comment", f"QuizHub {environment} {action} run {run_id}", "--query", "Command.CommandId",
                  "--output", "text").stdout.strip()
    validated(command, r"[a-f0-9-]{36}", "SSM command ID")
    summary(f"SSM command `{command}` uses `{image}`")
    wait_for_ssm(command, instance)
    if origin:
        smoke(origin)
    summary(f"**{environment} {action} verified** through SSM" + (f" and HTTPS at `{origin}`" if origin else " with host-side TLS smoke"))


if __name__ == "__main__":
    commands = {"select": select, "publish": publish, "verify-publish-run": verify_publish_run,
                "reuse-published-image": reuse_published_image, "promote": promote, "deploy": deploy}
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=commands)
    try:
        commands[parser.parse_args().command]()
    except (ReleaseError, urllib.error.URLError, KeyError, OSError, ValueError) as error:
        if isinstance(error, ReleaseError):
            parser.exit(1, f"{error}\n")
        parser.exit(1, f"Release input or integration failed ({type(error).__name__})\n")
