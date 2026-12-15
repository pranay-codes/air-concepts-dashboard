"""QUOTE-REC-01: the Test-only recovery must fail closed on unexpected histories."""
import tempfile
import unittest
from pathlib import Path
import subprocess
import sys

import quote_retention_recovery as guard


HEADER = "  Local            | Remote           | Time (UTC)\n ------------------|------------------|---------------------\n"
APPLIED = " `20261214020000` | `20261214020000` | `2026-12-14 02:00:00`\n"
MISSING = " `20261214030000` | ` `              | `2026-12-14 03:00:00`\n"
LATER = " `20261215010000` | `20261215010000` | `2026-12-15 01:00:00`\n"
TARGET = "20261214030000_quote_retention.sql"


class QuoteRetentionRecoveryTests(unittest.TestCase):
    def test_quote_rec_03_recovery_is_scoped_to_test_pushes_and_guarded_before_write(self):
        root = Path(__file__).resolve().parents[2]
        workflow = (root / ".github/workflows/supabase-migrations.yml").read_text(encoding="utf-8")
        job = workflow.split("  deploy-test:\n", 1)[1]
        self.assertIn("github.event_name == 'push' && github.ref == 'refs/heads/main'", job)
        self.assertIn("environment: test", job)
        self.assertIn("group: supabase-test-deploy", job)
        self.assertLess(job.index("quote_retention_recovery.py history"), job.index("--include-all --skip-vault --dry-run"))
        self.assertLess(job.index("quote_retention_recovery.py dry-run"), job.index("--include-all --skip-vault --yes"))
        self.assertLess(job.index("--include-all --skip-vault --yes"), job.index("uses: ./.github/actions/supabase-migrate"))
        shared = (root / ".github/actions/supabase-migrate/action.yml").read_text(encoding="utf-8")
        self.assertNotIn("--include-all", shared)

    def test_quote_rec_01_one_exact_missing_migration_is_recovered(self):
        self.assertEqual(guard.decision(HEADER + APPLIED + MISSING + LATER), "recover")
        self.assertEqual(guard.decision("\x1b[1m" + HEADER + APPLIED + MISSING + LATER + "\x1b[0m"), "recover")

    def test_quote_rec_01_already_applied_skips_recovery(self):
        applied = MISSING.replace("| ` `              |", "| `20261214030000` |")
        self.assertEqual(guard.decision(HEADER + APPLIED + applied + LATER), "normal")

    def test_quote_rec_01_other_pending_or_unknown_remote_fails_closed(self):
        other_pending = " `20261216010000` |                  | `2026-12-16 01:00:00`\n"
        remote_only = "                  | `20261213000000` | `2026-12-13 00:00:00`\n"
        for extra in (other_pending, remote_only):
            with self.subTest(extra=extra), self.assertRaises(guard.RecoveryError):
                guard.decision(HEADER + APPLIED + MISSING + LATER + extra)

    def test_quote_rec_01_unrecognised_or_incomplete_history_fails_closed(self):
        mismatch = " `20261214030000` | `20261215010000` | `2026-12-14 03:00:00`\n"
        for text in ("", MISSING + LATER, HEADER + APPLIED + LATER,
                     HEADER + APPLIED + mismatch, HEADER + APPLIED + MISSING + MISSING + LATER):
            with self.subTest(text=text), self.assertRaises(guard.RecoveryError):
                guard.decision(text)

    def test_quote_rec_01_normal_forward_migration_uses_existing_path(self):
        self.assertEqual(guard.decision(HEADER + APPLIED + MISSING), "normal")
        applied = MISSING.replace("| ` `              |", "| `20261214030000` |")
        newer = " `20261216010000` |                  | `2026-12-16 01:00:00`\n"
        self.assertEqual(guard.decision(HEADER + APPLIED + applied + LATER + newer), "normal")

    def test_quote_rec_01_dry_run_must_name_only_the_approved_file(self):
        self.assertTrue(guard.exact_dry_run(f"Would push these migrations:\n • {TARGET}\n"))
        self.assertTrue(guard.exact_dry_run(f"Would push these migrations:\n • {TARGET}...\n"))
        self.assertTrue(guard.exact_dry_run(f"Would push these migrations:\n • \x1b[1m{TARGET}\x1b[22m\n"))
        self.assertFalse(guard.exact_dry_run(f"Would push these migrations:\n • {TARGET}\n • 20261216010000_other.sql\n"))
        self.assertFalse(guard.exact_dry_run(f"Unexpected output: {TARGET}\n"))
        self.assertFalse(guard.exact_dry_run("Remote database is up to date."))
        self.assertFalse(guard.exact_dry_run(" • 20261214030000_wrong.sql\n"))
        self.assertFalse(guard.exact_dry_run(f" • {TARGET}.bak\n"))

    def test_quote_rec_01_changed_migration_file_is_rejected(self):
        guard.validate_file(Path(__file__).resolve().parents[2] / "supabase" / "migrations" / TARGET)
        with tempfile.TemporaryDirectory() as temp:
            migration = Path(temp) / TARGET
            migration.write_text("altered", encoding="utf-8")
            with self.assertRaises(guard.RecoveryError):
                guard.validate_file(migration)

    def test_quote_rec_01_cli_refuses_extra_pending_before_recovery(self):
        root = Path(__file__).resolve().parents[2]
        migration = root / "supabase" / "migrations" / TARGET
        with tempfile.TemporaryDirectory() as temp:
            history = Path(temp) / "history.txt"
            history.write_text(HEADER + APPLIED + MISSING + LATER, encoding="utf-8")
            command = [sys.executable, str(Path(guard.__file__)), "history", str(history), str(migration)]
            approved = subprocess.run(command, capture_output=True, text=True, check=False)
            self.assertEqual((approved.returncode, approved.stdout.strip()), (0, "recover"))
            history.write_text(HEADER + APPLIED + MISSING + LATER +
                               " `20261216010000` | ` ` | `2026-12-16 01:00:00`\n", encoding="utf-8")
            rejected = subprocess.run(command, capture_output=True, text=True, check=False)
            self.assertNotEqual(rejected.returncode, 0)
            self.assertIn("REFUSED", rejected.stderr)


if __name__ == "__main__":
    unittest.main()
