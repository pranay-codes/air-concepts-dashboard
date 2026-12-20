"""Reconcile inventory.csv against vWork. GET requests only: it cannot change vWork.

Usage:  VWORK_API_KEY=... python 02_verify_vwork.py --groups 123,456 [--inventory inventory.csv]

A job is MISSING only when a read by ID returns 404 AND it is absent from every complete listing AND the same key
can read other jobs. Any other answer is PRESENT or UNKNOWN, and the cleanup refuses to delete those.
Writes verification.csv, decisions.csv (a proposal to review and edit) and vwork_only.csv.
"""
import argparse
import csv
import gzip
import os
import re
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import xml.etree.ElementTree as ET
from datetime import datetime, timezone

HOST = "https://go.vworkapp.com/api/v5"
KEY = os.environ.get("VWORK_API_KEY", "")


def get(path, params=None):
    """Returns (status, root or None). Never prints the URL, because it carries the key."""
    query = urllib.parse.urlencode({**(params or {}), "api_key": KEY})
    request = urllib.request.Request(f"{HOST}{path}?{query}",
                                     headers={"Accept": "application/xml", "Accept-Encoding": "gzip"})
    for attempt in range(5):
        try:
            with urllib.request.urlopen(request, timeout=30) as response:
                body = response.read()
                if response.headers.get("Content-Encoding") == "gzip":
                    body = gzip.decompress(body)
                time.sleep(0.5)
                return response.status, ET.fromstring(body)
        except urllib.error.HTTPError as error:
            if error.code == 429 and attempt < 4:
                time.sleep(int(wait) if (wait := error.headers.get("Retry-After") or "").isdigit() else 90)
                continue
            return error.code, None
        except (urllib.error.URLError, TimeoutError, ET.ParseError, OSError):
            if attempt < 4:
                time.sleep(5)
                continue
            return 0, None
    return 0, None


def groups_of(job):
    element = job.find("group_ids")
    return set() if element is None else set(re.findall(r"\d+", " ".join(element.itertext())))


def listing(label, params):
    """Reads every page. Stops the whole run if the listing is incomplete or inconsistent."""
    jobs, page, pages, entries = {}, 1, 1, None
    while page <= pages:
        status, root = get("/jobs.xml", {**params, "page": page, "per_page": 50})
        if status != 200 or root is None or root.tag != "jobs":
            sys.exit(f"Listing '{label}' failed on page {page} (HTTP {status}). Nothing was written.")
        pages, total = int(root.get("total_pages")), int(root.get("total_entries"))
        if entries is not None and total != entries:
            sys.exit(f"Listing '{label}' changed while being read. Run again.")
        entries = total
        for job in root.findall("job"):
            jobs[job.findtext("id")] = job
        page += 1
    if len(jobs) != entries:
        sys.exit(f"Listing '{label}' returned {len(jobs)} of {entries} jobs. Nothing was written.")
    print(f"Listing '{label}': {entries} jobs")
    return jobs


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--inventory", default="inventory.csv")
    parser.add_argument("--test-jobs", default="test_created_jobs.csv",
                        help="IDs of jobs the Test dashboard created")
    parser.add_argument("--groups", required=True, help="HotAS vWork group IDs, comma separated")
    args = parser.parse_args()
    if not KEY:
        sys.exit("Set VWORK_API_KEY in the environment.")
    wanted = {g.strip() for g in args.groups.split(",") if g.strip()}

    status, root = get("/groups.xml")
    if status != 200 or root is None:
        sys.exit(f"Cannot list groups (HTTP {status}). Check the key.")
    visible = {g.findtext("id") for g in root.findall("group")}
    if not wanted <= visible:
        sys.exit(f"The key cannot see group(s) {sorted(wanted - visible)}. A missing job would prove nothing.")

    with open(args.inventory, newline="", encoding="utf-8") as handle:
        inventory = list(csv.DictReader(handle))
    with open(args.test_jobs, newline="", encoding="utf-8") as handle:
        test_jobs = {r["vwork_job_id"] for r in csv.DictReader(handle)}

    listed = listing("HotAS groups", {"group_ids": ",".join(sorted(wanted)), "updated_at": "2020-01-01T00:00:00+00:00",
                                      "sort_by": "updated_at", "sort_dir": "asc"})
    listed.update(listing("all jobs", {}))

    checked, readable = [], 0
    for row in inventory:
        job_id = row["vwork_job_id"]
        if not job_id.isdigit():
            checked.append((row, "UNKNOWN", "", ""))
            continue
        status, job = get(f"/jobs/{job_id}.xml")
        if status == 200 and job is not None and job.findtext("id") == job_id:
            result, readable = "PRESENT", readable + 1
        elif job_id in listed:
            result, job = "PRESENT", listed[job_id]
        elif status == 404:
            result = "MISSING"
        else:
            result = "UNKNOWN"
        groups = " ".join(sorted(groups_of(job))) if job is not None else ""
        checked.append((row, result, status, groups))

    if readable == 0:
        control = next(iter(listed), None)
        if control is None or get(f"/jobs/{control}.xml")[0] != 200:
            sys.exit("Positive control failed: no job can be read by ID, so 404 is not evidence. Nothing was written.")

    now = datetime.now(timezone.utc).isoformat(timespec="seconds")
    with open("verification.csv", "w", newline="", encoding="utf-8") as handle:
        out = csv.writer(handle)
        out.writerow(["vwork_job_id", "result", "http_status", "checked_at", "group_ids"])
        out.writerows([row["vwork_job_id"], result, status, now, groups] for row, result, status, groups in checked)

    with open("decisions.csv", "w", newline="", encoding="utf-8") as handle:
        out = csv.writer(handle)
        out.writerow(["vwork_job_id", "decision", "allow", "note"])
        for row, result, _, _ in checked:
            ours = row.get("created_by_operation") == "t" or row.get("created_per_audit") == "t"
            test = row["vwork_job_id"] in test_jobs
            # Proposal only. DELETE needs both: gone from vWork AND created by the Test dashboard.
            decision = "KEEP" if result != "MISSING" else "DELETE" if test and not ours else "MARK_DELETED"
            out.writerow([row["vwork_job_id"], decision, "",
                          f"{row.get('reference', '')} | {row.get('customer_name', '')} | created by Test={test} "
                          f"| created by this database={ours} | vWork={result}"])

    known = {row["vwork_job_id"] for row in inventory}
    with open("vwork_only.csv", "w", newline="", encoding="utf-8") as handle:
        out = csv.writer(handle)
        out.writerow(["vwork_job_id", "reference", "status"])
        out.writerows([i, j.findtext("third_party_id"), j.findtext("status")]
                      for i, j in listed.items() if i not in known and groups_of(j) & wanted)

    summary = {r: sum(1 for c in checked if c[1] == r) for r in ("PRESENT", "MISSING", "UNKNOWN")}
    print(f"Checked {len(checked)}: {summary}. Review decisions.csv before running the cleanup.")


if __name__ == "__main__":
    main()
