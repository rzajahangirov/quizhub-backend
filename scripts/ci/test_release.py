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
