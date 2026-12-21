import unittest
from unittest.mock import patch
import json

import release


class ReleasePolicyTests(unittest.TestCase):
    stage = {"QUIZHUB_RELEASE_ENABLED": "true", "QUIZHUB_ACTIVE_ENVIRONMENT": "staging",
             "STAGING_DEPLOY_ENABLED": "true"}
    production = {"QUIZHUB_RELEASE_ENABLED": "true", "QUIZHUB_ACTIVE_ENVIRONMENT": "production",
                  "PRODUCTION_DEPLOY_ENABLED": "true", "PRODUCTION_AUTO_DEPLOY_ENABLED": "true"}
    commit = "a" * 40
    digest = "sha256:" + "b" * 64
    source = release.IMAGE + "@" + digest
    generation = "00000000001700000000-00000000000000001234"

    def test_default_and_feature_refs_are_closed(self):
        for event in ("push", "pull_request", "workflow_dispatch"):
            self.assertFalse(release.allowed(event, "refs/heads/feature/cicd-production-pipeline",
                                             "production", "deploy", self.production))
        self.assertFalse(release.allowed("push", "refs/heads/main", "production", "deploy", {}))

    def test_active_staging_never_allows_main_production_push(self):
        variables = self.production | self.stage
        self.assertFalse(release.allowed("push", "refs/heads/main", "production", "deploy", variables))
        self.assertTrue(release.allowed("workflow_dispatch", "refs/heads/main", "staging", "deploy", variables))
        self.assertFalse(release.allowed("push", "refs/heads/main", "staging", "deploy", variables))

    def test_manual_and_automatic_production_are_independent(self):
        variables = self.production | {"PRODUCTION_AUTO_DEPLOY_ENABLED": "false"}
        self.assertFalse(release.allowed("push", "refs/heads/main", "production", "deploy", variables))
        self.assertTrue(release.allowed("workflow_dispatch", "refs/heads/main", "production", "deploy", variables))
        self.assertTrue(release.allowed("workflow_dispatch", "refs/heads/main", "production", "rollback", variables))

    @patch("release.run")
    @patch("release.output")
    def test_only_staging_deploy_can_select_a_published_run(self, output, run):
        variables = self.stage | {"GITHUB_EVENT_NAME": "workflow_dispatch", "GITHUB_REF": "refs/heads/main",
                                  "RELEASE_TARGET": "staging", "RELEASE_ACTION": "deploy",
                                  "RELEASE_COMMIT": self.commit, "SOURCE_RUN_ID": "50744770034",
                                  "STAGING_APPROVED_BRANCH": "main"}
        with patch.dict("os.environ", variables, clear=True):
            release.select()
        self.assertEqual(output.call_args.kwargs["reuse_published"], "true")
        self.assertEqual(output.call_args.kwargs["source_run"], "50744770034")
        run.assert_any_call("git", "merge-base", "--is-ancestor", self.commit, "refs/remotes/origin/main")
        for overrides in ({"SOURCE_RUN_ID": "0"}, {"RELEASE_VERSION": "v2.0.0"}, {"RELEASE_ACTION": "rollback"},
                          {"RELEASE_TARGET": "publish"}, {"STAGING_DEPLOY_ENABLED": "false"},
                          self.production | {"RELEASE_TARGET": "production"}):
            with self.subTest(overrides=overrides), patch.dict("os.environ", variables | overrides, clear=True):
                with self.assertRaises(release.ReleaseError):
                    release.select()
        with patch.dict("os.environ", variables | {"SOURCE_RUN_ID": ""}, clear=True):
            release.select()
        self.assertEqual(output.call_args.kwargs["reuse_published"], "false")

    @patch("release.output")
    @patch("release.Path")
    @patch("release.github_api")
    def test_production_promotion_requires_matching_successful_staging_receipt(self, api, path, output):
        self.assertFalse(release.allowed("workflow_dispatch", "refs/heads/main", "staging", "promote", self.stage))
        self.assertTrue(release.allowed("workflow_dispatch", "refs/heads/main", "production", "promote", self.production))
        api.side_effect = [
            {"path": ".github/workflows/backend-release.yml", "head_branch": "main",
             "event": "workflow_dispatch", "conclusion": "success"},
            {"jobs": [{"name": "Deploy to approved environment", "conclusion": "success"}]},
        ]
        manifest = {"repository": release.SOURCE, "commit": self.commit, "image": self.source,
                    "run": "1234", "target": "staging", "platform": "linux/amd64", "openapi_sha256": "c" * 64,
                    "migrations_sha256": "d" * 64, "flyway_version": "16"}
        path.return_value.read_bytes.return_value = json.dumps(manifest).encode()
        with patch.dict("os.environ", {"SOURCE_RUN_ID": "1234", "RELEASE_COMMIT": self.commit}):
            release.promote()
        output.assert_called_once_with(image=self.source)

    def test_ssm_rejects_unapproved_image_and_unchecked_rollback(self):
        for image in (release.IMAGE + ":latest", "ghcr.io/wrong/image@" + self.digest,
                      self.source + "\n--thing"):
            with self.assertRaises(release.ReleaseError):
                release.ssm_arguments("staging", "deploy", self.commit, image, "none", self.generation)
        with self.assertRaises(release.ReleaseError):
            release.ssm_arguments("staging", "rollback", self.commit, self.source, "none", self.generation)
        parameters = release.ssm_arguments(
            "staging", "rollback", self.commit, self.source, "sha256:" + "d" * 64, self.generation
        )
        self.assertEqual(parameters["Digest"], [self.digest])
        self.assertEqual(parameters["Revision"], [self.commit])
        self.assertEqual(parameters["Operation"], ["rollback"])

    @patch("release.time.sleep")
    @patch("release.run")
    def test_ssm_failure_is_fatal_without_retrying_deploy(self, run, sleep):
        run.return_value.returncode = 0
        run.return_value.stdout = '{"status":"Failed","code":31}'
        with self.assertRaisesRegex(release.ReleaseError, "exit 31"):
            release.wait_for_ssm("fixture-command", "fixture-instance")
        sleep.assert_not_called()
        run.assert_called_once()

    @patch("release.time.sleep")
    @patch("release.run")
    def test_ssm_eventual_consistency_and_running_states(self, run, sleep):
        from types import SimpleNamespace
        run.side_effect = [
            SimpleNamespace(returncode=254, stderr="InvocationDoesNotExist"),
            SimpleNamespace(returncode=0, stdout='{"status":"InProgress","code":-1}'),
            SimpleNamespace(returncode=0, stdout='{"status":"Success","code":0}'),
        ]
        release.wait_for_ssm("fixture-command", "fixture-instance")
        self.assertEqual(sleep.call_count, 2)

    def test_origins_reject_network_redirect_targets_in_configuration(self):
        self.assertEqual(release.https_origin("https://example.test/"), "https://example.test")
        for url in ("http://example.test", "https://alias@example.test", "https://example.test:8080",
                    "https://example.test/path", "https://example.test?move=1"):
            with self.assertRaises(release.ReleaseError):
                release.https_origin(url)


class PublishedStagingTests(unittest.TestCase):
    source_run = "50744770034"
    commit = "a9ecab0e1b6983ac9244a8f2b1ba30ef731d3a04"
    digest = release.IMAGE + "@sha256:" + "b" * 64

    def setUp(self):
        self.source = {"id": int(self.source_run), "path": ".github/workflows/backend-release.yml",
                       "head_branch": "main", "event": "workflow_dispatch", "status": "completed",
                       "conclusion": "success", "run_attempt": 1,
                       "repository": {"full_name": release.REPOSITORY},
                       "head_repository": {"full_name": release.REPOSITORY}}
        self.jobs = [{"name": name, "conclusion": conclusion} for name, conclusion in (
            ("Check release authorization", "success"), ("verify / Verify backend", "success"),
            ("Publish immutable backend image", "success"), ("Deploy to approved environment", "skipped")
        )]
        self.artifact = {"id": 17413708772, "name": "backend-release-manifest",
                         "expired": False, "digest": "sha256:" + "e" * 64}
        self.manifest = {"repository": release.SOURCE, "commit": self.commit, "image": self.digest,
                         "run": self.source_run, "target": "publish", "platform": "linux/amd64",
                         "openapi_sha256": "c" * 64, "migrations_sha256": "d" * 64, "flyway_version": "16"}
        self.image = {"Architecture": "amd64", "Os": "linux", "RepoDigests": [self.digest],
                      "Config": {"User": "10001:10001", "Labels": {
                          "org.opencontainers.image.source": release.SOURCE,
                          "org.opencontainers.image.revision": self.commit,
                          "org.quizhub.openapi.sha256": self.manifest["openapi_sha256"],
                          "org.quizhub.migrations.sha256": self.manifest["migrations_sha256"],
                          "org.quizhub.migrations.version": self.manifest["flyway_version"],
                      }}}
        self.enterContext(patch.dict("os.environ", {"SOURCE_RUN_ID": self.source_run,
                                                   "RELEASE_COMMIT": self.commit, "GITHUB_RUN_ID": "999"}))
        self.output = self.enterContext(patch("release.output"))

    @patch("release.github_api")
    def test_selects_verified_publish_artifact_from_same_repository(self, api):
        api.side_effect = [self.source, {"jobs": self.jobs}, {"artifacts": [self.artifact]}]
        release.verify_publish_run()
        self.output.assert_called_once_with(artifact_id="17413708772")
        api.assert_any_call(f"/actions/runs/{self.source_run}/attempts/1/jobs?per_page=100")
        api.assert_any_call(f"/actions/runs/{self.source_run}/artifacts?name=backend-release-manifest")

    @patch("release.github_api")
    def test_rejects_untrusted_source_run(self, api):
        for field, value in [("id", 1), ("path", ".github/workflows/backend-ci.yml"), ("head_branch", "feature/test"),
                             ("event", "push"), ("status", "in_progress"), ("conclusion", "failure"),
                             ("repository", {"full_name": "wrong/backend"}),
                             ("head_repository", {"full_name": "fork/backend"})]:
            with self.subTest(field=field):
                api.return_value = self.source | {field: value}
                with self.assertRaises(release.ReleaseError):
                    release.verify_publish_run()
        self.output.assert_not_called()

    @patch("release.github_api")
    def test_rejects_unverified_unpublished_or_deployed_runs(self, api):
        for index, result in [(0, "failure"), (1, "skipped"), (2, "failure"), (3, "success")]:
            with self.subTest(job=self.jobs[index]["name"]):
                jobs = self.jobs.copy()
                jobs[index] = jobs[index] | {"conclusion": result}
                api.side_effect = [self.source, {"jobs": jobs}]
                with self.assertRaises(release.ReleaseError):
                    release.verify_publish_run()
        self.output.assert_not_called()

    @patch("release.github_api")
    def test_rejects_missing_expired_or_unhashed_artifact(self, api):
        for artifacts in ([], [self.artifact, self.artifact], [self.artifact | {"expired": True}],
                          [self.artifact | {"digest": None}]):
            with self.subTest(artifacts=artifacts):
                api.side_effect = [self.source, {"jobs": self.jobs}, {"artifacts": artifacts}]
                with self.assertRaises(release.ReleaseError):
                    release.verify_publish_run()
        self.output.assert_not_called()

    @patch("release.Path")
    @patch("release.inspect_image")
    @patch("release.run")
    def test_pulls_exact_digest_and_records_staging_manifest_without_publishing(self, run, inspect, path):
        path.return_value.read_bytes.return_value = json.dumps(self.manifest).encode()
        inspect.return_value = self.image
        release.reuse_published_image()
        run.assert_called_once_with("docker", "pull", "--platform", "linux/amd64", self.digest)
        inspect.assert_called_once_with(self.digest)
        self.output.assert_called_once_with(image=self.digest)
        path.assert_called_with("release-manifest.json")
        self.assertEqual(json.loads(path.return_value.write_text.call_args.args[0]),
                         self.manifest | {"run": "999", "target": "staging", "source_run": self.source_run})

    @patch("release.Path")
    @patch("release.run")
    def test_rejects_wrong_manifest_before_registry_lookup(self, run, path):
        for field, value in [("run", "111"), ("commit", "a" * 40), ("target", "staging"), ("platform", "linux/arm64"),
                             ("repository", "https://github.com/wrong/backend"),
                             ("image", release.IMAGE + ":latest"), ("image", "ghcr.io/wrong/backend@" + self.digest.split("@")[1])]:
            with self.subTest(field=field, value=value):
                path.return_value.read_bytes.return_value = json.dumps(self.manifest | {field: value}).encode()
                with self.assertRaises(release.ReleaseError):
                    release.reuse_published_image()
        run.assert_not_called()
        self.output.assert_not_called()

    @patch("release.Path")
    @patch("release.inspect_image")
    @patch("release.run")
    def test_rejects_wrong_registry_digest_revision_or_fingerprints(self, run, inspect, path):
        from copy import deepcopy

        for change in ("digest", "revision", "openapi", "migrations", "flyway"):
            manifest = self.manifest.copy()
            image = deepcopy(self.image)
            if change == "digest":
                image["RepoDigests"] = [release.IMAGE + "@sha256:" + "c" * 64]
            elif change == "revision":
                image["Config"]["Labels"]["org.opencontainers.image.revision"] = "b" * 40
            else:
                field = {"openapi": "openapi_sha256", "migrations": "migrations_sha256",
                         "flyway": "flyway_version"}[change]
                manifest[field] = "99" if change == "flyway" else "e" * 64
            with self.subTest(change=change):
                path.return_value.read_bytes.return_value = json.dumps(manifest).encode()
                inspect.return_value = image
                with self.assertRaises(release.ReleaseError):
                    release.reuse_published_image()
        path.return_value.write_text.assert_not_called()
        self.output.assert_not_called()
