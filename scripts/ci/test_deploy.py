import json
import os
from pathlib import Path
import shlex
import shutil
import subprocess
import tempfile
import unittest

REPO = "ghcr.io/rzajahangirov/quizhub-backend"
SOURCE = "https://github.com/rzajahangirov/quizhub-backend"
OLD_SHA, NEW_SHA = "a" * 40, "b" * 40
OLD_DIGEST, NEW_DIGEST = "sha256:" + "c" * 64, "sha256:" + "d" * 64
OLD, NEW = REPO + "@" + OLD_DIGEST, REPO + "@" + NEW_DIGEST
GENERATION = "00000000001700000000-00000000000000001234"

DOCKER = """#!/usr/bin/env python3
import json, os, sys
from pathlib import Path
state = Path(os.environ['TEST_ROOT'])
args = sys.argv[1:]
if args[0] == 'pull':
    sys.exit(0)
if args[0] == 'inspect':
    print('id:' + (state / 'running').read_text())
    sys.exit(0)
image = args[-1]
labels = json.loads((state / 'images').read_text())[image]
fmt = args[-2]
if fmt == '{{.Id}}':
    print('id:' + image)
else:
    print(next(value for key, value in labels.items() if key in fmt))
"""


@unittest.skipUnless(os.name == "posix" and shutil.which("jq") and shutil.which("flock"),
                     "Shell deployment fixtures require Linux jq and flock")
class DeployImageTests(unittest.TestCase):
    def setUp(self):
        self.tmp = tempfile.TemporaryDirectory()
        self.addCleanup(self.tmp.cleanup)
        self.root = Path(self.tmp.name)
        for name in ("bin", "scripts", "config/verified-releases", "config/approved-migrations"):
            (self.root / name).mkdir(parents=True)
        self.put("bin/docker", DOCKER)
        runner = Path(__file__).resolve().parents[2] / "ops/cicd/deploy-image.sh"
        self.put("scripts/deploy-image.sh", runner.read_text().replace("root=/opt/quizhub ;;",
                 f"root={shlex.quote(str(self.root))} ;;"))
        self.put("scripts/compose", """#!/bin/bash
case "$1" in
  up) printf '%s' "$QUIZHUB_IMAGE" > running ;;
  ps) echo fixture-container ;;
  config) : ;;
esac
""")
        self.put("scripts/health-check.sh", '#!/bin/bash\n[[ "$(cat running)" != "${FAIL_IMAGE:-}" ]]\n')
        self.put("scripts/preflight.sh", "#!/bin/bash\nexit 0\n")
        self.put("scripts/verify-migrations.sh", '#!/bin/bash\n[[ "$1" =~ ^1[67]$ ]]\n')
        self.put("scripts/smoke-readonly.sh", "#!/bin/bash\nexit 0\n")
        self.put("scripts/backup.sh", '#!/bin/bash\necho backup >> backup-events\nexit "${BACKUP_EXIT:-0}"\n')
        (self.root / "config/owner-enabled").touch()
        (self.root / "config/deployment-environment").write_text("staging\n")
        (self.root / "config/current-release").write_text(f"{OLD_SHA}\t{OLD}\n")
        (self.root / "running").write_text(OLD)
        self.configure_images()

    def put(self, path, content):
        file = self.root / path
        file.write_text(content)
        file.chmod(0o700)

    def configure_images(self, changed=False):
        labels = {}
        for image, sha, version in [(OLD, OLD_SHA, "16"), (NEW, NEW_SHA, "17" if changed else "16")]:
            labels[image] = {"org.opencontainers.image.revision": sha, "org.opencontainers.image.source": SOURCE,
                             "org.quizhub.migrations.version": version,
                             "org.quizhub.migrations.sha256": ("e" if version == "16" else "f") * 64}
        (self.root / "images").write_text(json.dumps(labels))

    def invoke(self, sha=NEW_SHA, digest=NEW_DIGEST, operation="deploy", expected="none", generation=GENERATION, **env):
        result = subprocess.run(
            ["bash", str(self.root / "scripts/deploy-image.sh"), sha, digest, "staging", operation, generation, expected],
            env=os.environ | {"PATH": str(self.root / "bin") + os.pathsep + os.environ["PATH"],
                              "TEST_ROOT": str(self.root)} | env,
            capture_output=True, text=True, timeout=10, check=False)
        return result

    def test_success_updates_pointer_and_rejects_older_generation(self):
        self.assertEqual(self.invoke().returncode, 0)
        self.assertEqual((self.root / "config/current-release").read_text(), f"{NEW_SHA}\t{NEW}\n")
        self.assertEqual(self.invoke().returncode, 0)
        self.assertEqual(self.invoke(generation=GENERATION[:-1] + "3").returncode, 10)
        self.assertEqual((self.root / "backup-events").read_text(), "backup\n")

    def test_failed_backup_does_not_start_application(self):
        self.assertEqual(self.invoke(BACKUP_EXIT="1").returncode, 20)
        self.assertEqual((self.root / "running").read_text(), OLD)
        self.assertFalse((self.root / "config/recovery-required").exists())

    def test_same_schema_failure_rolls_back_application(self):
        result = self.invoke(FAIL_IMAGE=NEW)
        self.assertEqual(result.returncode, 30, result.stderr)
        self.assertIn("app_rolled_back", result.stdout)
        self.assertEqual((self.root / "running").read_text(), OLD)
        self.assertFalse((self.root / "config/recovery-required").exists())

    def test_schema_change_requires_digest_approval_and_blocks_automatic_restore(self):
        self.configure_images(changed=True)
        self.assertEqual(self.invoke().returncode, 20)
        self.assertFalse((self.root / "backup-events").exists())
        (self.root / f"config/approved-migrations/{NEW_SHA}").write_text(NEW_DIGEST)
        result = self.invoke(FAIL_IMAGE=NEW)
        self.assertEqual(result.returncode, 31, result.stderr)
        self.assertEqual((self.root / "running").read_text(), NEW)
        self.assertTrue((self.root / "config/recovery-required").exists())
        self.assertEqual(self.invoke().returncode, 31)

    def test_manual_rollback_needs_matching_predecessor_and_verified_target(self):
        self.assertEqual(self.invoke().returncode, 0)
        next_generation = GENERATION[:-1] + "5"
        self.assertEqual(self.invoke(OLD_SHA, OLD_DIGEST, "rollback", "sha256:" + "f" * 64, next_generation).returncode, 10)
        restored = self.invoke(OLD_SHA, OLD_DIGEST, "rollback", NEW_DIGEST, next_generation)
        self.assertEqual(restored.returncode, 0, restored.stderr)
        self.assertEqual((self.root / "running").read_text(), OLD)
