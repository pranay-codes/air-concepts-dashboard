#!/usr/bin/env python3
"""Fail-closed guard for the one approved out-of-order Test migration."""
import argparse
import hashlib
import re
import sys
from pathlib import Path

VERSION = "20261214030000"
FILENAME = VERSION + "_quote_retention.sql"
APPROVED_SHA256 = "edd2706eb46b32506f8cafaa2d21af27f4bf4a73e0ba9c386d411befb0bf7c19"
VERSION_RE = re.compile(r"\d{14}\Z")
FILE_RE = re.compile(r"(?<![\w.])\d{14}_[A-Za-z0-9_-]+\.sql(?![A-Za-z0-9_-]|\.[A-Za-z0-9_])")
ANSI_RE = re.compile(r"\x1b\[[0-?]*[ -/]*[@-~]")


class RecoveryError(Exception):
    pass


def validate_file(path: Path) -> None:
    if path.name != FILENAME or hashlib.sha256(path.read_bytes()).hexdigest() != APPROVED_SHA256:
        raise RecoveryError("The approved quote-retention migration does not match its reviewed contents.")


def decision(history: str) -> str:
    lines = ANSI_RE.sub("", history).splitlines()
    if not any(re.search(r"\bLocal\s*\|\s*Remote\s*\|", line) for line in lines):
        raise RecoveryError("Migration history header is missing.")
    local, remote, pending = set(), set(), set()
    for line in lines:
        if "|" not in line or re.search(r"\bLocal\s*\|", line):
            continue
        fields = line.split("|")
        if len(fields) != 3:
            raise RecoveryError("Migration history has an unexpected row.")
        left, right = (field.strip().strip("`").strip() for field in fields[:2])
        if not left and not right:
            continue
        if set(left + right) <= {"-", " ", "+"}:
            continue
        if (left and not VERSION_RE.fullmatch(left)) or (right and not VERSION_RE.fullmatch(right)):
            raise RecoveryError("Migration history contains an invalid version.")
        if not left or (right and left != right) or left in local or (right and right in remote):
            raise RecoveryError("Migration history differs from the local files or contains duplicates.")
        local.add(left)
        if right:
            remote.add(right)
        else:
            pending.add(left)
    if VERSION not in local:
        raise RecoveryError("The approved migration is absent from the local history.")
    if VERSION not in pending:
        return "normal"
    if not any(version > VERSION for version in remote):
        return "normal"
    if pending != {VERSION}:
        raise RecoveryError("Recovery requires exactly one approved out-of-order pending migration.")
    return "recover"


def exact_dry_run(output: str) -> bool:
    clean = ANSI_RE.sub("", output)
    files = FILE_RE.findall(clean)
    return "Would push these migrations:" in clean and files == [FILENAME]


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument("mode", choices=("history", "dry-run"))
    parser.add_argument("output", type=Path)
    parser.add_argument("migration", type=Path)
    args = parser.parse_args()
    try:
        validate_file(args.migration)
        text = args.output.read_text(encoding="utf-8")
        if args.mode == "history":
            print(decision(text))
        elif not exact_dry_run(text):
            raise RecoveryError("Dry run does not contain exactly the approved migration.")
    except (OSError, UnicodeError, RecoveryError) as exc:
        print(f"REFUSED: {exc}", file=sys.stderr)
        return 1
    return 0


if __name__ == "__main__":
    sys.exit(main())
