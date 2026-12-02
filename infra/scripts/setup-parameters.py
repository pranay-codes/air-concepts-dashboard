#!/usr/bin/env python3
"""Enter values for the Air Concepts dashboard into AWS Parameter Store, for one environment.

Without --apply: lists every key, whether it is already set, and writes nothing.
With --apply: asks for each key that is not set yet. Leave a prompt blank to skip it.
Secret values are hidden as you type. Values are not printed or saved to disk.

--environment picks the root, /air-concepts/test/ (the default) or /air-concepts/live/. Only paths under that
one root are written, and any name that mentions another environment is refused. Keys that exist for Test only
(Xero request diagnostics) are not offered for Live.

  python setup-parameters.py --profile <name> --expected-account-id 923079246426
  python setup-parameters.py --environment live --profile <name> --expected-account-id 923079246426 --apply
  python setup-parameters.py --profile <name> --expected-account-id 923079246426 --apply --add-custom

--add-custom asks, after the built-in keys, for your own parameter names under the root.
It works with --apply only. Leave the name blank to finish.
"""

from __future__ import annotations

import argparse
import getpass
import re
import sys
from collections import Counter
from dataclasses import dataclass
from typing import Callable, Optional, Sequence, Set

import boto3
from botocore.exceptions import BotoCoreError, ClientError

ENVIRONMENTS = ("test", "live")
REGION = "ap-southeast-2"
# Every segment that names an environment. The one being configured is removed in configure().
_ENVIRONMENT_SEGMENTS = frozenset({"test", "live", "prod", "production"})
ROOT = "/air-concepts/test/"
BLOCKED_SEGMENTS = _ENVIRONMENT_SEGMENTS - {"test"}
EXIT_OK, EXIT_FAILED, EXIT_REFUSED = 0, 1, 2
MAX_ATTEMPTS = 3  # for a key whose entry has a checked format


class Refused(Exception):
    """A check failed before anything was written."""


@dataclass(frozen=True)
class Format:
    """What an entry must look like. infra/deploy/deploy-backend.sh checks the same settings."""
    pattern: str  # must match the whole entry
    expected: str  # shown when it does not


TRUE_OR_FALSE = Format(r"(?i:true|false)", "true or false")
MONTH = Format(r"[1-9]|1[0-2]", "a month number from 1 to 12")
WHOLE_NUMBER = Format(r"[0-9]{1,6}", "a whole number of up to 6 digits")
RETENTION_DAYS = Format(r"[1-9][0-9]{0,2}|[12][0-9]{3}|3[0-5][0-9]{2}|36[0-4][0-9]|3650", "a number from 1 to 3650")
VWORK_MODES = Format(r"mock|live", "mock or live")
INVOICE_MODES = Format(r"disabled|live", "disabled or live")


@dataclass(frozen=True)
class Key:
    path: str  # relative to ROOT
    kind: str  # SSM type: "String" or "SecureString"
    used_by: str  # where the value goes
    required: bool = True
    test_only: bool = False  # not offered outside Test
    accepts: Optional[Format] = None  # None: any entry is stored


def configure(environment: str) -> None:
    """Select the environment root. Names that mention any other environment are then refused."""
    global ROOT, BLOCKED_SEGMENTS
    if environment not in ENVIRONMENTS:
        raise Refused(f"environment must be one of {', '.join(ENVIRONMENTS)}")
    ROOT = f"/air-concepts/{environment}/"
    BLOCKED_SEGMENTS = _ENVIRONMENT_SEGMENTS - {environment}


KEYS = (
    # Backend API. Each value is read as an environment variable at startup.
    Key("backend/db/jdbc-url", "String", "API DATABASE_URL"),
    Key("backend/db/username", "String", "API DATABASE_USER"),
    Key("backend/db/password", "SecureString", "API DATABASE_PASSWORD"),
    Key("backend/supabase/project-ref", "String", "API SUPABASE_PROJECT_REF"),
    Key("backend/supabase/jwt-issuer-uri", "String", "API SUPABASE_JWT_ISSUER_URI"),
    Key("backend/supabase/jwks-uri", "String", "API SUPABASE_JWKS_URI"),
    Key("backend/supabase/service-role-key", "SecureString", "API SUPABASE_SERVICE_ROLE_KEY (staff administration only)", required=False),
    Key("backend/cors/allowed-origins", "String", "API CORS_ALLOWED_ORIGINS", required=False),
    Key("backend/xero/client-id", "String", "API XERO_CLIENT_ID", required=False),
    Key("backend/xero/client-secret", "SecureString", "API XERO_CLIENT_SECRET", required=False),
    Key("backend/xero/redirect-uri", "String", "API XERO_REDIRECT_URI", required=False),
    Key("backend/xero/frontend-callback-uri", "String", "API XERO_FRONTEND_CALLBACK_URI", required=False),
    Key("backend/xero/token-encryption-key", "SecureString", "API XERO_TOKEN_ENCRYPTION_KEY (base64 32-byte key)", required=False),
    Key("backend/xero/quote-workflow-enabled", "String", "API XERO_QUOTE_WORKFLOW_ENABLED (true or false; adds contact access, then reconnect)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/xero/invoice-write-enabled", "String", "API XERO_INVOICE_WRITE_ENABLED (true or false; grants write access in Xero)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/xero/attachment-write-enabled", "String", "API XERO_ATTACHMENT_WRITE_ENABLED (true or false; grants write access in Xero)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/xero/invoice-mode", "String", "API XERO_INVOICE_MODE (disabled or live; live creates draft invoices when a user asks)", required=False, accepts=INVOICE_MODES),
    Key("backend/xero/invoice-idempotency-verified", "String", "API XERO_INVOICE_IDEMPOTENCY_VERIFIED (true or false; only after a spike confirms Idempotency-Key)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/diagnostics/xero-enabled", "String", "API XERO_DIAGNOSTICS_ENABLED (true or false; Test only)", required=False, test_only=True, accepts=TRUE_OR_FALSE),
    Key("backend/diagnostics/xero-include-bodies", "String", "API XERO_DIAGNOSTICS_INCLUDE_BODIES (true or false; synthetic Test data only)", required=False, test_only=True, accepts=TRUE_OR_FALSE),
    Key("backend/diagnostics/xero-max-body-chars", "String", "API XERO_DIAGNOSTICS_MAX_BODY_CHARS (integer; Test only)", required=False, test_only=True, accepts=WHOLE_NUMBER),
    Key("backend/vwork/mode", "String", "API VWORK_MODE (mock or live; optional)", required=False, accepts=VWORK_MODES),
    Key("backend/vwork/credential-encryption-key", "SecureString", "API VWORK_CREDENTIAL_ENCRYPTION_KEY (separate base64 32-byte key)", required=False),
    Key("backend/vwork/job-creation-enabled", "String", "API VWORK_JOB_CREATION_ENABLED (true or false; creates real jobs in live mode)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/vwork/notes-enabled", "String", "API VWORK_NOTES_ENABLED (true or false; writes invoice notes to vWork jobs)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/vwork/job-url-template", "String", "API VWORK_JOB_URL_TEMPLATE (https URL containing {id}; optional)", required=False),
    Key("backend/vwork-jobs/scheduler-enabled", "String", "API VWORK_JOBS_SCHEDULER_ENABLED (true or false; default true)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/vwork-jobs/backfill-days", "String", "API VWORK_JOBS_BACKFILL_DAYS (integer; default 90)", required=False, accepts=WHOLE_NUMBER),
    Key("backend/vwork-jobs/notify-max-age-days", "String", "API VWORK_JOBS_NOTIFY_MAX_AGE_DAYS (integer; default 7)", required=False, accepts=WHOLE_NUMBER),
    Key("backend/vwork-jobs/recheck-minutes", "String", "API VWORK_JOBS_RECHECK_MINUTES (integer; default 30)", required=False, accepts=WHOLE_NUMBER),
    Key("backend/vwork-jobs/recheck-batch", "String", "API VWORK_JOBS_RECHECK_BATCH (integer; default 25)", required=False, accepts=WHOLE_NUMBER),
    Key("backend/mail/enabled", "String", "API MAIL_ENABLED (true or false; sends job emails)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/mail/from", "String", "API MAIL_FROM (sender address for job emails)", required=False),
    Key("backend/mail/dashboard-url", "String", "API DASHBOARD_URL (public dashboard address used in emails)", required=False),
    Key("backend/mail/host", "String", "API MAIL_HOST (SMTP server)", required=False),
    Key("backend/mail/port", "String", "API MAIL_PORT (integer; default 587)", required=False, accepts=WHOLE_NUMBER),
    Key("backend/mail/username", "String", "API MAIL_USERNAME (SMTP user)", required=False),
    Key("backend/mail/password", "SecureString", "API MAIL_PASSWORD (SMTP password)", required=False),
    Key("backend/workflow/sync-enabled", "String", "API WORKFLOW_SYNC_ENABLED (true or false; default true)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/forecast/sync-enabled", "String", "API FORECAST_SYNC_ENABLED (true or false; default true)", required=False, accepts=TRUE_OR_FALSE),
    Key("backend/forecast/financial-year-start-month", "String", "API FORECAST_FINANCIAL_YEAR_START_MONTH (1 to 12; default 4)", required=False, accepts=MONTH),
    Key("backend/audit/retention-days", "String", "API DASHBOARD_PROVIDER_AUDIT_RETENTION_DAYS (1 to 3650; default 30)", required=False, accepts=RETENTION_DAYS),
    # Frontend. Vite inlines these at build time, so they reach the browser and are not secret.
    Key("frontend/api-base-url", "String", "frontend VITE_API_BASE_URL"),
    Key("frontend/supabase-url", "String", "frontend VITE_SUPABASE_URL"),
    Key("frontend/supabase-publishable-key", "String", "frontend VITE_SUPABASE_PUBLISHABLE_KEY"),
)


def keys_for(environment: str):
    return tuple(key for key in KEYS if environment == "test" or not key.test_only)


def full_name(key: Key) -> str:
    return ROOT + key.path


def check_name(name: str) -> None:
    if not name.startswith(ROOT) or ".." in name or "//" in name:
        raise Refused(f"{name} is outside {ROOT}")
    if BLOCKED_SEGMENTS & {segment.lower() for segment in name.split("/")}:
        raise Refused(f"{name} names another environment")


def existing_type(ssm, name: str) -> Optional[str]:
    """Return the SSM type if the name exists. This reads metadata only, never the value."""
    response = ssm.describe_parameters(
        ParameterFilters=[{"Key": "Name", "Option": "Equals", "Values": [name]}], MaxResults=1)
    for item in response.get("Parameters", []):
        if item.get("Name") == name:
            return item.get("Type")
    return None


def ask(key: Key) -> str:
    requirement = "required" if key.required else "optional"
    label = f"{full_name(key)}  [{key.kind}, {requirement}]  {key.used_by}\n  value (blank to skip): "
    try:
        return getpass.getpass(label) if key.kind == "SecureString" else input(label)
    except EOFError:
        return ""


def error_code(err: Exception) -> str:
    if isinstance(err, ClientError):
        return err.response.get("Error", {}).get("Code", "Unknown")
    return type(err).__name__


# Letters, digits, '-', '_', '.' and '/'. Each '/' must be followed by a letter or digit.
CUSTOM_PATH = re.compile(r"[A-Za-z0-9](?:[A-Za-z0-9_.-]|/(?=[A-Za-z0-9]))*")
KIND_CHOICES = {"string": "String", "securestring": "SecureString"}


def check_custom_name(name: str, taken: Set[str]) -> None:
    """Refuse a custom name that is outside the root, unsafe, names another environment or is already listed."""
    check_name(name)
    if not CUSTOM_PATH.fullmatch(name[len(ROOT):]):
        raise Refused(f"{name} has characters or slashes that are not allowed")
    if name in taken:
        raise Refused(f"{name} is already listed")


def prompt_custom_key(taken: Set[str], input_fn: Callable[[str], str] = input) -> Optional[Key]:
    """Ask for one custom name and type. Returns None when the name is left blank."""
    while True:
        try:
            raw = input_fn(f"Custom name under {ROOT} (for example app/feature/limit; blank to finish): ").strip()
        except EOFError:
            return None
        if not raw:
            return None
        try:
            check_custom_name(ROOT + raw, taken)
        except Refused as err:
            print(f"  not allowed: {err}")
            continue
        break
    while True:
        try:
            answer = input_fn("  type String or SecureString (blank = String): ").strip()
        except EOFError:
            return None
        kind = KIND_CHOICES.get(answer.lower() or "string")
        if kind:
            return Key(raw, kind, used_by="custom parameter", required=False)
        print("  enter String or SecureString")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Enter values for the Air Concepts dashboard into Parameter Store, for one environment.")
    parser.add_argument("--environment", choices=ENVIRONMENTS, default="test",
                        help="Which environment root to write (default test).")
    parser.add_argument("--profile", help="AWS named profile for the account.")
    parser.add_argument("--region", default=REGION, help=f"AWS region (default {REGION}).")
    parser.add_argument("--expected-account-id", required=True,
                        help="Stop if the caller is not in this 12-digit account.")
    parser.add_argument("--apply", action="store_true", help="Ask for each key that is not set and write it.")
    parser.add_argument("--overwrite", action="store_true",
                        help="Also ask for keys that already exist, and replace them. A dry run shows them as 'would replace'.")
    parser.add_argument("--kms-key-id",
                        help="Optional KMS key id, alias or ARN for SecureString values. "
                             "Omit to use the AWS default SSM key.")
    parser.add_argument("--add-custom", action="store_true",
                        help="After the built-in keys, ask for your own parameter names under the root. "
                             "Works with --apply only.")
    return parser


def run(argv: Sequence[str], *, session_factory, ask_fn,
        custom_key_fn: Callable[[Set[str]], Optional[Key]] = prompt_custom_key) -> int:
    args = build_parser().parse_args(list(argv))
    configure(args.environment)
    if args.region != REGION:
        raise Refused(f"region must be {REGION}")

    session = session_factory(args.profile, args.region)
    account = session.client("sts").get_caller_identity()["Account"]
    if account != args.expected_account_id:
        raise Refused(f"caller account {account} is not {args.expected_account_id}. Nothing was changed.")
    ssm = session.client("ssm")

    if args.apply:
        print(f"APPLY to account {account}, paths {ROOT}*. Blank skips a key.")
    else:
        print(f"DRY RUN for account {account}, paths {ROOT}*. Nothing will be written. Add --apply to enter values.")

    counts: Counter = Counter()
    taken: Set[str] = {full_name(key) for key in KEYS}

    def handle(key: Key) -> None:
        name = full_name(key)
        found = existing_type(ssm, name)
        requirement = "required" if key.required else "optional"

        if found and not args.overwrite:
            print(f"  exists        {name}  ({found})  kept")
            counts["exists"] += 1
            return
        if not args.apply:
            status = "would replace" if found else "not set"
            print(f"  {status:<13} {name}  [{key.kind}, {requirement}]  {key.used_by}")
            counts[status] += 1
            return

        for _ in range(MAX_ATTEMPTS):
            value = ask_fn(key).strip()
            if not value or not key.accepts or re.fullmatch(key.accepts.pattern, value):
                break
            # The entry is not echoed: it may be something pasted at the wrong prompt.
            print(f"  invalid       {name}  enter {key.accepts.expected}, or leave blank to skip")
        else:
            value = ""  # Every attempt was unusable: write nothing.
        if not value:
            print(f"  skipped       {name}")
            counts["skipped"] += 1
            return

        request = {"Name": name, "Value": value, "Type": key.kind, "Overwrite": found is not None}
        if key.kind == "SecureString" and args.kms_key_id:
            request["KeyId"] = args.kms_key_id
        try:
            ssm.put_parameter(**request)
        except (ClientError, BotoCoreError) as err:
            print(f"  failed        {name}  {error_code(err)}")
            counts["failed"] += 1
            return
        print(f"  written       {name}")
        counts["written"] += 1

    for key in keys_for(args.environment):
        check_name(full_name(key))
        handle(key)

    if args.add_custom:
        if not args.apply:
            print("--add-custom works with --apply only. No custom parameters were entered.")
        else:
            while True:
                key = custom_key_fn(taken)
                if key is None:
                    break
                name = full_name(key)
                try:
                    check_custom_name(name, taken)
                except Refused as err:
                    print(f"  refused       {name}  {err}")
                    counts["refused"] += 1
                    continue
                taken.add(name)
                handle(key)

    summary = ", ".join(f"{status} {count}" for status, count in counts.items()) or "nothing to do"
    print(("Done. " if args.apply else "Dry run done. ") + summary)
    return EXIT_FAILED if counts["failed"] else EXIT_OK


def _session(profile: Optional[str], region: str):
    return boto3.Session(profile_name=profile, region_name=region)


def main(argv: Optional[Sequence[str]] = None) -> int:
    try:
        return run(sys.argv[1:] if argv is None else argv, session_factory=_session, ask_fn=ask)
    except Refused as err:
        print(f"REFUSED: {err}", file=sys.stderr)
        return EXIT_REFUSED
    except (BotoCoreError, ClientError) as err:
        print(f"AWS error: {error_code(err)}", file=sys.stderr)
        return EXIT_FAILED


if __name__ == "__main__":
    sys.exit(main())
