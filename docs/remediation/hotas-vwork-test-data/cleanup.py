"""Repeatable HotAS test-data cleanup. See README.md section 5.

    python cleanup.py plan                 read-only: refresh Test job list, inventory, vWork check, dry run
    python cleanup.py apply <run id>       dry run again, ask for confirmation, then apply that run's decisions.csv
    python cleanup.py rollback <run id>    restore what that run removed

Needs psql on PATH and LIVE_DB_URL; plan also needs TEST_DB_URL and VWORK_API_KEY.
"""
import csv
import io
import os
import re
import subprocess
import sys
from datetime import datetime
from pathlib import Path

HERE = Path(__file__).resolve().parent
RUNS = HERE / "runs"
TEST_LIST = HERE / "test_created_jobs.csv"
GROUP = "9418"
TEST_QUERY = f"""COPY (select o.external_id as vwork_job_id, o.lookup_reference as reference,
  (o.requested_at at time zone 'Pacific/Auckland')::date as created_by_test_nz
  from public.external_operations o join public.vwork_entity_groups g on g.entity_id = o.entity_id
  where g.group_id = '{GROUP}' and o.kind = 'VWORK_CREATE_JOB' and o.external_id is not null
  order by 1) TO STDOUT WITH CSV HEADER"""


def env(name):
    return os.environ.get(name) or sys.exit(f"Set {name}.")


def run(step, command, **options):
    # Failures are reported by step name only: the command line holds the database password.
    result = subprocess.run(command, **options)
    if result.returncode != 0:
        sys.exit(f"{step} failed. Stopped.")
    return result


def psql(step, url_name, folder, *args, **options):
    return run(step, ["psql", env(url_name), "-X", "-v", "ON_ERROR_STOP=1", *args], cwd=folder, **options)


def refresh_test_list():
    """Adds Test's jobs to the list. IDs are never dropped, even if Test's database is reset."""
    output = psql("Test job export", "TEST_DB_URL", HERE, "-c", TEST_QUERY, capture_output=True, text=True).stdout
    jobs = {}
    if TEST_LIST.exists():
        with TEST_LIST.open(newline="", encoding="utf-8") as handle:
            jobs = {r["vwork_job_id"]: r for r in csv.DictReader(handle)}
    before = len(jobs)
    jobs.update({r["vwork_job_id"]: r for r in csv.DictReader(io.StringIO(output))})
    with TEST_LIST.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.DictWriter(handle, ["vwork_job_id", "reference", "created_by_test_nz"])
        writer.writeheader()
        writer.writerows(jobs[key] for key in sorted(jobs))
    print(f"Test-created jobs: {len(jobs)} ({len(jobs) - before} new)")


def dry_run(folder, run_id):
    psql("Dry run", "LIVE_DB_URL", folder, "-v", f"run_id={run_id}", "-f", str(HERE / "03_cleanup.sql"))


def folder_of(run_id):
    if not re.fullmatch(r"\d{8}_\d{6}", run_id) or not (RUNS / run_id).is_dir():
        sys.exit(f"Unknown run id: {run_id}")
    return RUNS / run_id


def plan():
    env("VWORK_API_KEY"), env("LIVE_DB_URL")
    run_id = datetime.now().strftime("%Y%m%d_%H%M%S")
    folder = RUNS / run_id
    folder.mkdir(parents=True)  # a new folder each time, so a failed step cannot reuse old results
    refresh_test_list()
    psql("Inventory", "LIVE_DB_URL", folder, "-f", str(HERE / "01_inventory.sql"))
    run("vWork check", [sys.executable, str(HERE / "02_verify_vwork.py"), "--groups", GROUP,
                        "--test-jobs", str(TEST_LIST)], cwd=folder)
    dry_run(folder, run_id)
    print(f"\nReview {folder / 'decisions.csv'}, then:  python cleanup.py apply {run_id}")


def apply(run_id):
    folder = folder_of(run_id)
    if (folder / "applied").exists():
        sys.exit("This run was already applied. Make a new plan.")
    dry_run(folder, run_id)
    count = input("\nType the number of READY deletes shown above to apply (anything else cancels): ").strip()
    if not count.isdigit():
        sys.exit("Cancelled. Nothing was changed.")
    psql("Apply", "LIVE_DB_URL", folder, "-v", f"run_id={run_id}", "-v", "apply=true", "-v", f"expect_jobs={count}",
         "-f", str(HERE / "03_cleanup.sql"))
    (folder / "applied").touch()
    print(f"Applied. To undo:  python cleanup.py rollback {run_id}")


def rollback(run_id):
    folder = folder_of(run_id)
    if input(f"Restore everything run {run_id} removed? Type RESTORE: ").strip() != "RESTORE":
        sys.exit("Cancelled. Nothing was changed.")
    psql("Rollback", "LIVE_DB_URL", folder, "-v", f"run_id={run_id}", "-f", str(HERE / "04_rollback.sql"))


if __name__ == "__main__":
    match sys.argv[1:]:
        case ["plan"]:
            plan()
        case ["apply", run_id]:
            apply(run_id)
        case ["rollback", run_id]:
            rollback(run_id)
        case _:
            sys.exit(__doc__)
