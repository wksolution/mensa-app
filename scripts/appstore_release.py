#!/usr/bin/env python3
"""Create, populate, and submit an App Store version for a tagged release.

Expects the binary itself to be built and uploaded by Xcode Cloud (its
tag-triggered workflow stamps MARKETING_VERSION with the tag). This script
then drives the App Store Connect API:

  1. Preflight: fail fast if the tag version is not higher than every
     already-submitted/live version (Apple would otherwise reject the upload
     silently via email).
  2. Wait until the build with CFBundleShortVersionString == <version> is
     uploaded and finishes processing (state VALID). If Xcode Cloud has not
     started a build of the tag after a few minutes (its Tag start condition
     did not fire), start the tag workflow through the API. If no build
     appears in time, say why from Xcode Cloud's own record of the tagged
     commit: no tag build started, still running, failed (with its errors and
     the end of a failed ci_scripts script's log), or uploaded nothing.
  3. Set export compliance on the build if missing (uses-non-exempt = false;
     the app declares ITSAppUsesNonExemptEncryption=false anyway).
  4. Create the App Store version (or retarget the existing editable one)
     with releaseType AFTER_APPROVAL, i.e. auto-release once approved.
  5. Attach the build and write the "What's New" text for every enabled
     localization (German locales get the German notes, everything else the
     English notes). Also write the description from store/appstore/<locale>/
     of the tagged commit, where it differs: Apple lets it change only
     together with a new version. Other listing texts are left alone.
  6. Submit for review. A previous release still waiting for review is
     withdrawn first (before step 4: Apple allows no new version while one is
     submitted) and its version retargeted; an actively IN_REVIEW submission is
     never touched automatically.

Re-running is safe: every step is get-or-create/patch, and an already
submitted/live target version exits successfully as a no-op.

Transient API failures (a timeout, a dropped connection, HTTP 429 or 5xx) are
retried with backoff: reads and attribute updates directly, creates and state
changes only after checking that the failed attempt did not go through.

Environment (required):
  ASC_ISSUER_ID     App Store Connect API issuer ID
  ASC_KEY_ID        App Store Connect API key ID
  ASC_PRIVATE_KEY   Contents of the .p8 private key (App Manager role)

Usage: appstore_release.py --version 1.1.0 --notes notes.json
"""

from __future__ import annotations

import argparse
import io
import json
import os
import subprocess
import sys
import time
import zipfile
from collections.abc import Callable
from pathlib import Path

import jwt  # PyJWT with the [crypto] extra
import requests

BASE_URL = "https://api.appstoreconnect.apple.com"
DEFAULT_BUNDLE_ID = "com.lkaesberg.mensaapp.ComposeApp"
TOKEN_LIFETIME_SECONDS = 15 * 60  # Apple allows at most 20 minutes
DEFAULT_STORE_DIR = Path(__file__).resolve().parent.parent / "store" / "appstore"
MAX_DESCRIPTION_LENGTH = 4000  # App Store limit

# appStoreVersions in these states can be edited/retargeted; anything else is
# submitted, live, or historical and blocks lower-or-equal version numbers.
EDITABLE_VERSION_STATES = {
    "PREPARE_FOR_SUBMISSION",
    "DEVELOPER_REJECTED",
    "REJECTED",
    "METADATA_REJECTED",
    "INVALID_BINARY",
}

# appStoreVersions submitted but not yet picked up by App Review: withdrawing
# their submission makes them editable (DEVELOPER_REJECTED) again.
PENDING_VERSION_STATES = {"WAITING_FOR_REVIEW", "READY_FOR_REVIEW"}

# reviewSubmissions states that are still open (not COMPLETE/CANCELING).
OPEN_SUBMISSION_STATES = (
    "READY_FOR_REVIEW",
    "WAITING_FOR_REVIEW",
    "IN_REVIEW",
    "UNRESOLVED_ISSUES",
)

# A single slow answer must not fail a release that already waited for its
# build (v1.3.8: POST /v1/appStoreVersions hit the 60 s read timeout).
TRANSIENT_STATUSES = {429, 500, 502, 503, 504}
MAX_ATTEMPTS = 4

# Xcode Cloud ciBuildRun completion states that end without an upload.
FAILED_RUN_STATUSES = {"FAILED", "ERRORED", "CANCELED", "SKIPPED"}
# Lines of a failed Xcode Cloud build (actions and their errors) put in the log.
MAX_REPORTED_ISSUES = 12
# A failed ci_scripts script is reported only as "exited with code 1"; its
# own output is in the action's log bundle. Show this many of its last lines,
# from a bundle and a file of at most this size.
LOG_TAIL_LINES = 40
MAX_LOG_BYTES = 100 * 1024 * 1024
# Minutes to wait for Xcode Cloud's Tag start condition before starting the
# tag build through the API. A tag build that fires shows up within a minute
# or two; for v1.5.0 and v1.5.1 it never did, and only a branch build ran.
TAG_BUILD_GRACE_MINUTES = 10
# What to check by hand when Xcode Cloud's own record cannot be read.
UNKNOWN_CAUSE = (
    "check that (a) the Xcode Cloud workflow has a Tag start condition matching "
    "this tag and an Archive action with 'TestFlight and App Store' distribution, "
    "(b) the Xcode Cloud build succeeded, and (c) Apple did not email the account "
    "holder about a rejected upload"
)


def retry_delay(attempt: int) -> int:
    return 10 * 2 ** (attempt - 1)  # 10 s, 20 s, 40 s


class TransientError(Exception):
    """A request App Store Connect may or may not have applied."""


def log(message: str) -> None:
    print(time.strftime("[%H:%M:%S] ") + message, flush=True)


def fail(message: str) -> "NoReturn":  # noqa: F821
    print(f"::error::{message}", flush=True)
    sys.exit(1)


class AppStoreConnect:
    def __init__(self, issuer_id: str, key_id: str, private_key: str) -> None:
        self.issuer_id = issuer_id
        self.key_id = key_id
        self.private_key = private_key
        self._token: str | None = None
        self._token_expiry = 0.0
        self.session = requests.Session()

    def _bearer(self) -> str:
        now = time.time()
        if self._token is None or now > self._token_expiry - 60:
            expiry = now + TOKEN_LIFETIME_SECONDS
            self._token = jwt.encode(
                {
                    "iss": self.issuer_id,
                    "iat": int(now) - 10,
                    "exp": int(expiry),
                    "aud": "appstoreconnect-v1",
                },
                self.private_key,
                algorithm="ES256",
                headers={"kid": self.key_id, "typ": "JWT"},
            )
            self._token_expiry = expiry
        return self._token

    def request(
        self,
        method: str,
        path: str,
        *,
        params: dict | None = None,
        body: dict | None = None,
        ok_statuses: tuple[int, ...] = (200, 201, 204),
        retry: bool = True,
    ) -> dict | None:
        """Send one request; retry=False raises TransientError instead of retrying.

        Reads and attribute PATCHes are retried here: sending them twice does no
        harm. Creates and state changes go through write_once(), which checks
        what App Store Connect applied before it sends them again.
        """
        attempts = MAX_ATTEMPTS if retry else 1
        for attempt in range(1, attempts + 1):
            try:
                response = self.session.request(
                    method,
                    f"{BASE_URL}{path}",
                    params=params,
                    json=body,
                    headers={"Authorization": f"Bearer {self._bearer()}"},
                    timeout=60,
                )
            except (requests.Timeout, requests.ConnectionError) as error:
                response = None
                problem = type(error).__name__
            else:
                if response.status_code not in TRANSIENT_STATUSES:
                    break
                problem = f"HTTP {response.status_code}"
            if not retry:
                raise TransientError(f"App Store Connect API {method} {path}: {problem}")
            if attempt == attempts:
                if response is None:
                    fail(
                        f"App Store Connect API {method} {path} failed {attempts} "
                        f"times (last: {problem}). Re-running this workflow is safe."
                    )
                break  # report the last HTTP error below
            delay = retry_delay(attempt)
            log(
                f"App Store Connect API {method} {path}: {problem}; "
                f"retrying in {delay} s ({attempt}/{attempts - 1})."
            )
            time.sleep(delay)
        if response.status_code not in ok_statuses:
            detail = ""
            try:
                errors = response.json().get("errors", [])
                detail = "; ".join(
                    f"{e.get('code', '?')}: {e.get('title', '')} — {e.get('detail', '')}"
                    for e in errors
                )
            except Exception:  # noqa: BLE001
                detail = response.text[:2000]
            hint = ""
            if response.status_code == 401:
                hint = (
                    " (check ASC_ISSUER_ID / ASC_KEY_ID / ASC_PRIVATE_KEY — "
                    "the key may be revoked or the secret malformed)"
                )
            elif response.status_code == 403:
                hint = " (the API key needs the App Manager role)"
            fail(
                f"App Store Connect API {method} {path} failed with "
                f"HTTP {response.status_code}{hint}: {detail}"
            )
        if response.status_code == 204 or not response.content:
            return None
        return response.json()

    def get(self, path: str, **params) -> dict:
        return self.request("GET", path, params=params)

    def try_get(self, path: str, **params) -> dict | None:
        """One GET for diagnostics: None instead of retrying or failing the run."""
        try:
            response = self.session.get(
                f"{BASE_URL}{path}",
                params=params,
                headers={"Authorization": f"Bearer {self._bearer()}"},
                timeout=60,
            )
        except requests.RequestException as error:
            log(f"  (GET {path}: {type(error).__name__})")
            return None
        if response.status_code != 200:
            log(f"  (GET {path}: HTTP {response.status_code})")
            return None
        return response.json()

    def try_post(self, path: str, body: dict) -> tuple[int | None, dict]:
        """One POST, never repeated: (HTTP status or None on a network error, JSON body)."""
        try:
            response = self.session.post(
                f"{BASE_URL}{path}",
                json=body,
                headers={"Authorization": f"Bearer {self._bearer()}"},
                timeout=60,
            )
        except requests.RequestException as error:
            return None, {"errors": [{"code": type(error).__name__}]}
        try:
            return response.status_code, response.json()
        except ValueError:
            return response.status_code, {}

    def paged_data(self, path: str, **params) -> list[dict]:
        result = self.get(path, **params)
        data = list(result.get("data", []))
        while result.get("links", {}).get("next"):
            next_url = result["links"]["next"].removeprefix(BASE_URL)
            result = self.request("GET", next_url)
            data.extend(result.get("data", []))
        return data


# --------------------------------------------------------------------------
# Helpers
# --------------------------------------------------------------------------

def write_once(
    api: AppStoreConnect,
    method: str,
    path: str,
    body: dict,
    applied: Callable[[], dict | None],
    what: str,
) -> dict | None:
    """Send a create or a state change, never blindly twice.

    After a timeout or a 5xx App Store Connect may have applied the request
    anyway, and sending it again would answer 409 or make a duplicate. So
    before every new attempt applied() looks for its result: the resource as
    {"data": ...} (or {} when there is nothing to return), or None to send again.
    """
    for attempt in range(1, MAX_ATTEMPTS + 1):
        try:
            return api.request(method, path, body=body, retry=False)
        except TransientError as error:
            if attempt == MAX_ATTEMPTS:
                fail(
                    f"{error}: {MAX_ATTEMPTS} attempts to {what} failed. "
                    "Re-running this workflow is safe."
                )
            delay = retry_delay(attempt)
            log(f"{error}; checking in {delay} s whether it went through.")
            time.sleep(delay)
            result = applied()
            if result is not None:
                log(f"The request to {what} went through after all.")
                return result
            log(f"It did not; sending it again ({attempt + 1}/{MAX_ATTEMPTS}).")
    return None  # unreachable: the last attempt returns or fails


def version_key(version_string: str) -> tuple[int, int, int] | None:
    parts = version_string.split(".")
    if not all(part.isdigit() for part in parts) or len(parts) > 3:
        return None
    numbers = tuple(int(part) for part in parts)
    return numbers + (0,) * (3 - len(numbers))  # type: ignore[return-value]


def version_state(version: dict) -> str:
    attributes = version.get("attributes", {})
    return attributes.get("appVersionState") or attributes.get("appStoreState") or ""


def find_app(api: AppStoreConnect, bundle_id: str) -> str:
    result = api.get("/v1/apps", **{"filter[bundleId]": bundle_id, "limit": "1"})
    data = result.get("data", [])
    if not data:
        fail(
            f"No app with bundle ID '{bundle_id}' is visible to this API key. "
            "Check the bundle ID and the key's app access."
        )
    return data[0]["id"]


def list_versions(api: AppStoreConnect, app_id: str) -> list[dict]:
    return api.paged_data(
        f"/v1/apps/{app_id}/appStoreVersions",
        **{"filter[platform]": "IOS", "limit": "200"},
    )


def preflight(versions: list[dict], target: str) -> None:
    """Fail early when the tag cannot become a new App Store version."""
    target_key = version_key(target)
    if target_key is None:
        fail(f"'{target}' is not a valid App Store version (need 1–3 numeric parts).")
    for version in versions:
        existing = version["attributes"].get("versionString", "")
        state = version_state(version)
        if state in EDITABLE_VERSION_STATES:
            continue
        existing_key = version_key(existing)
        if existing_key is None:
            continue
        if existing == target:
            log(
                f"Version {target} already exists in state {state}; "
                "nothing to do. ✅"
            )
            sys.exit(0)
        if existing_key >= target_key:
            fail(
                f"Tag version {target} is not higher than the existing version "
                f"{existing} (state {state}). Apple only accepts strictly "
                "increasing version numbers — delete the tag and re-tag with a "
                f"version above {existing}."
            )


def one_line(text: object, limit: int = 300) -> str:
    """Build output as a single log line of at most `limit` characters."""
    flat = " ".join(str(text or "").split())
    return flat if len(flat) <= limit else flat[: limit - 1] + "…"


def head_commit() -> str | None:
    """The checked-out commit: the tag's, in the release workflow."""
    try:
        result = subprocess.run(
            ["git", "rev-parse", "HEAD"], capture_output=True, text=True, check=True
        )
    except (OSError, subprocess.CalledProcessError):
        return None
    return result.stdout.strip() or None


def related(run: dict, name: str, included: dict) -> dict:
    """Attributes of a build run's included relationship (scmGitReferences, ciWorkflows)."""
    data = run.get("relationships", {}).get(name, {}).get("data") or {}
    return included.get((data.get("type"), data.get("id")), {})


def script_log_tail(api: AppStoreConnect, action_id: str, script: str) -> list[str]:
    """The end of a failed ci_scripts script's own output, from the action's log bundle."""
    stem = script.removesuffix(".sh")
    artifacts = api.try_get(f"/v1/ciBuildActions/{action_id}/artifacts", limit="50") or {}
    bundles = [
        item.get("attributes", {})
        for item in artifacts.get("data", [])
        if item.get("attributes", {}).get("fileType") == "LOG_BUNDLE"
    ]
    if not bundles or not bundles[0].get("downloadUrl"):
        return [f"(no log bundle to read {script}'s output from)"]
    bundle = bundles[0]
    if (bundle.get("fileSize") or 0) > MAX_LOG_BYTES:
        return [f"(log bundle of {bundle.get('fileSize')} bytes not read)"]
    try:
        # A pre-signed download URL: no Authorization header, so the API token
        # never goes to another host.
        response = requests.get(bundle["downloadUrl"], timeout=120)
        response.raise_for_status()
        archive = zipfile.ZipFile(io.BytesIO(response.content))
    except (requests.RequestException, zipfile.BadZipFile) as error:
        return [f"(log bundle could not be read: {type(error).__name__})"]
    with archive:
        names = [info for info in archive.infolist() if not info.is_dir()]
        logs = sorted(
            (info for info in names if stem in info.filename.rsplit("/", 1)[-1]),
            key=lambda info: not info.filename.endswith(".log"),
        )
        if not logs:
            listing = ", ".join(info.filename for info in names)
            return [f"(no file named after {stem} in the log bundle; it holds: {one_line(listing, 600)})"]
        if logs[0].file_size > MAX_LOG_BYTES:
            return [f"({logs[0].filename} is {logs[0].file_size} bytes; not read)"]
        text = archive.read(logs[0]).decode("utf-8", "replace")
    tail = [line for line in text.splitlines() if line.strip()][-LOG_TAIL_LINES:]
    return [f"last {len(tail)} lines of {logs[0].filename}:"] + [
        f"| {one_line(line)}" for line in tail
    ]


def failed_steps(api: AppStoreConnect, run_id: str) -> list[str]:
    """The failed actions of an Xcode Cloud build run and their errors, one per line.

    A failed ci_scripts script comes with the end of its own log: Xcode Cloud's
    issue says only "exited with code 1" (build 47 of v1.5.1's commit).
    """
    lines: list[str] = []
    failed_scripts: list[tuple[str, str]] = []
    actions = api.try_get(f"/v1/ciBuildRuns/{run_id}/actions", limit="50") or {}
    for action in actions.get("data", []):
        if len(lines) >= MAX_REPORTED_ISSUES:
            break
        attributes = action.get("attributes", {})
        status = attributes.get("completionStatus")
        if status in (None, "SUCCEEDED"):
            continue
        name = attributes.get("name") or attributes.get("actionType") or "action"
        lines.append(f"{one_line(name, 80)}: {status}")
        issues = api.try_get(f"/v1/ciBuildActions/{action['id']}/issues", limit="50") or {}
        for issue in issues.get("data", []):
            details = issue.get("attributes", {})
            if details.get("issueType") not in ("ERROR", "TEST_FAILURE"):
                continue
            source = details.get("fileSource") or {}
            path = str(source.get("path") or "")
            where = f"{path}:{source.get('lineNumber', '?')}: " if path else ""
            message = one_line(where + str(details.get("message") or ""))
            lines.append(f"{details['issueType']}: {message}")
            if "/ci_scripts/" in path and path.endswith(".sh"):
                failed_scripts.append((action["id"], path.rsplit("/", 1)[-1]))
            if len(lines) >= MAX_REPORTED_ISSUES:
                break
    for action_id, script in failed_scripts[:1]:
        lines.extend(script_log_tail(api, action_id, script))
    return lines


def ci_product_id(api: AppStoreConnect, app_id: str) -> str | None:
    product = (api.try_get(f"/v1/apps/{app_id}/ciProduct") or {}).get("data")
    return product["id"] if product else None


def recent_runs(api: AppStoreConnect, product_id: str) -> dict | None:
    """Xcode Cloud's newest build runs, with their branch or tag and workflow."""
    return api.try_get(
        f"/v1/ciProducts/{product_id}/buildRuns",
        **{"sort": "-number", "limit": "50", "include": "sourceBranchOrTag,workflow"},
    )


def included_attributes(document: dict) -> dict:
    return {
        (item.get("type"), item.get("id")): item.get("attributes", {})
        for item in document.get("included", [])
    }


def runs_of_commit(runs: dict, commit: str) -> list[dict]:
    return [
        run for run in runs.get("data", [])
        if (run.get("attributes", {}).get("sourceCommit") or {}).get("commitSha") == commit
    ]


def tag_condition_matches(condition: dict | None, tag: str) -> bool:
    """Whether a workflow's (manual) tag start condition covers this tag."""
    source = (condition or {}).get("source") or {}
    if source.get("isAllMatch"):
        return True
    for pattern in source.get("patterns") or []:
        text = pattern.get("pattern") or ""
        if tag.startswith(text) if pattern.get("isPrefix") else tag == text:
            return True
    return False


def archives_for_app_store(workflow: dict) -> bool:
    return any(
        action.get("actionType") == "ARCHIVE"
        and action.get("buildDistributionAudience") == "APP_STORE_ELIGIBLE"
        for action in workflow.get("attributes", {}).get("actions") or []
    )


def describe_workflow(workflow: dict) -> str:
    attributes = workflow.get("attributes", {})
    source = (attributes.get("tagStartCondition") or {}).get("source") or {}
    if not attributes.get("tagStartCondition"):
        tags = "none"
    elif source.get("isAllMatch"):
        tags = "any tag"
    else:
        tags = ", ".join(
            (p.get("pattern") or "") + ("*" if p.get("isPrefix") else "")
            for p in source.get("patterns") or []
        ) or "?"
    return (
        f"'{one_line(attributes.get('name') or '?', 80)}' "
        f"({'enabled' if attributes.get('isEnabled') else 'disabled'}, tag start: {tags}, "
        f"App Store archive: {'yes' if archives_for_app_store(workflow) else 'no'})"
    )


def tag_workflow(workflows: list[dict], tag: str) -> dict | None:
    """The enabled workflow that archives for the App Store and builds this tag."""
    candidates = [
        workflow for workflow in workflows
        if workflow.get("attributes", {}).get("isEnabled") and archives_for_app_store(workflow)
    ]
    for condition in ("tagStartCondition", "manualTagStartCondition"):
        for workflow in candidates:
            if tag_condition_matches(workflow["attributes"].get(condition), tag):
                return workflow
    return None


def tag_reference(api: AppStoreConnect, product_id: str, tag: str) -> tuple[str | None, str]:
    """Xcode Cloud's id of the tag in the product's repository (scmGitReferences).

    Without the tag, the second value says what Xcode Cloud lists instead: the
    repository it reads, when it last read it, and the newest tags it knows.
    v1.5.0 and v1.5.1 were missing while their commits' branch builds ran, so
    this tells a stale repository link from a missed tag push.
    """
    repositories = api.try_get(f"/v1/ciProducts/{product_id}/primaryRepositories", limit="10")
    if repositories is None:
        return None, "its repository could not be read"
    seen = []
    for repository in repositories.get("data", []):
        about = repository.get("attributes", {})
        count, tags, complete = 0, [], False
        path, params = f"/v1/scmRepositories/{repository['id']}/gitReferences", {"limit": "200"}
        for _ in range(20):  # pages
            page = api.try_get(path, **params)
            if page is None:
                break
            for reference in page.get("data", []):
                attributes = reference.get("attributes", {})
                if attributes.get("isDeleted"):
                    continue
                if attributes.get("canonicalName") == f"refs/tags/{tag}" or (
                    attributes.get("kind") == "TAG" and attributes.get("name") == tag
                ):
                    return reference["id"], ""
                count += 1
                if attributes.get("kind") == "TAG" and attributes.get("name"):
                    tags.append(attributes["name"])
            next_url = page.get("links", {}).get("next")
            if not next_url:
                complete = True
                break
            path, params = next_url.removeprefix(BASE_URL), {}
        newest = sorted(
            tags, key=lambda name: version_key(name.removeprefix("v")) or (-1, -1, -1), reverse=True
        )[:3]
        seen.append(
            f"repository {about.get('ownerName') or '?'}/{about.get('repositoryName') or '?'} "
            f"({about.get('httpCloneUrl') or 'no URL'}, last read by Xcode Cloud "
            f"{about.get('lastAccessedDate') or '?'}): {count} references"
            f"{'' if complete else ' (not all pages read)'}, newest tags: "
            f"{', '.join(newest) or 'none'}"
        )
    return None, "; ".join(seen) or "no primary repository is connected"


class NotYet(str):
    """A start_tag_build note when nothing was sent and a later check may succeed."""


def start_tag_build(api: AppStoreConnect, app_id: str, tag: str, commit: str) -> str | None:
    """Start the tag's Xcode Cloud build when its Tag start condition did not fire.

    None when Xcode Cloud already built (or is building) the tag; otherwise what
    happened, for the log and the timeout error, as NotYet when nothing was sent
    and a later check may succeed. Never sends the start twice.
    """
    product_id = ci_product_id(api, app_id)
    if not product_id:
        return NotYet(
            "Xcode Cloud could not be read with this API key, so no tag build was started"
        )
    runs = recent_runs(api, product_id)
    if runs is None:
        return NotYet(
            "Xcode Cloud's build runs could not be read, so no tag build was started"
        )
    included = included_attributes(runs)
    if any(
        related(run, "sourceBranchOrTag", included).get("kind") == "TAG"
        for run in runs_of_commit(runs, commit)
    ):
        return None
    workflows = (api.try_get(f"/v1/ciProducts/{product_id}/workflows", limit="50") or {}).get(
        "data", []
    )
    workflow = tag_workflow(workflows, tag)
    if workflow is None:
        listing = "; ".join(describe_workflow(w) for w in workflows) or "none readable"
        return (
            f"no enabled workflow archives for the App Store with a tag start condition "
            f"for {tag}, so none was started (workflows: {listing})"
        )
    name = one_line(workflow.get("attributes", {}).get("name") or "?", 80)
    reference, listed = tag_reference(api, product_id, tag)
    if reference is None:
        return NotYet(
            f"Xcode Cloud does not list the tag {tag} ({listed}), so workflow '{name}' "
            "was not started"
        )
    status, answer = api.try_post(
        "/v1/ciBuildRuns",
        {
            "data": {
                "type": "ciBuildRuns",
                "relationships": {
                    "workflow": {"data": {"type": "ciWorkflows", "id": workflow["id"]}},
                    "sourceBranchOrTag": {
                        "data": {"type": "scmGitReferences", "id": reference}
                    },
                },
            }
        },
    )
    errors = "; ".join(
        one_line(f"{e.get('code', '?')} {e.get('detail') or e.get('title') or ''}", 200)
        for e in answer.get("errors", [])
    )
    if status is None:
        return f"the request to start workflow '{name}' for {tag} got no answer ({errors})"
    if status != 201:
        return f"starting workflow '{name}' for {tag} failed (HTTP {status}: {errors or '?'})"
    number = answer.get("data", {}).get("attributes", {}).get("number")
    return f"started Xcode Cloud build {number} of {tag} with workflow '{name}'"


def explain_missing_build(
    api: AppStoreConnect, app_id: str, version: str, commit: str | None
) -> str:
    """Why no processed build appeared, from App Store Connect and Xcode Cloud.

    Runs only once the wait has already failed. Read-only and best effort: a
    request that fails is logged and skipped, so the answer can only be less
    specific, never change the outcome.
    """
    uploaded = (
        api.try_get(
            "/v1/builds",
            **{
                "filter[app]": app_id,
                "filter[preReleaseVersion.version]": version,
                "sort": "-uploadedDate",
                "limit": "1",
            },
        )
        or {}
    ).get("data", [])
    if uploaded:
        state = uploaded[0].get("attributes", {}).get("processingState") or "?"
        return (
            f"build {version} was uploaded and is {state} at App Store Connect; "
            "re-run this workflow (workflow_dispatch) once it is processed"
        )

    if not commit:
        return f"the tagged commit is unknown, so Xcode Cloud was not asked; {UNKNOWN_CAUSE}"
    product_id = ci_product_id(api, app_id)
    if not product_id:
        return f"Xcode Cloud could not be read with this API key; {UNKNOWN_CAUSE}"
    runs = recent_runs(api, product_id)
    if runs is None:
        return f"Xcode Cloud's build runs could not be read with this API key; {UNKNOWN_CAUSE}"
    included = included_attributes(runs)
    ours = runs_of_commit(runs, commit)
    tag_runs = [
        run for run in ours
        if related(run, "sourceBranchOrTag", included).get("kind") == "TAG"
    ]
    for run in ours:
        attributes = run.get("attributes", {})
        ref = related(run, "sourceBranchOrTag", included)
        workflow = related(run, "workflow", included)
        state = f"{attributes.get('executionProgress')} {attributes.get('completionStatus') or ''}"
        log(
            f"Xcode Cloud build {attributes.get('number')} of {commit[:12]}: "
            f"workflow '{one_line(workflow.get('name') or '?', 80)}', "
            f"{(ref.get('kind') or '?').lower()} {one_line(ref.get('name') or '?', 80)}, "
            f"{state.rstrip()}"
        )

    if not tag_runs:
        seen = len(runs.get("data", []))
        branch = ""
        if ours:
            attributes = ours[0].get("attributes", {})
            branch = (
                f" (only branch build {attributes.get('number')} ran on it: "
                f"{attributes.get('completionStatus') or attributes.get('executionProgress')})"
            )
            if attributes.get("completionStatus") in FAILED_RUN_STATUSES:
                for line in failed_steps(api, ours[0]["id"]):
                    log(f"  {line}")
        return (
            f"Xcode Cloud started no tag build of commit {commit[:12]} among its last "
            f"{seen} builds{branch}: the Tag start condition did not fire. Start the "
            "tag workflow for this tag in App Store Connect → Xcode Cloud, then re-run "
            "this workflow (workflow_dispatch)"
        )

    run = tag_runs[0]
    attributes = run.get("attributes", {})
    label = (
        f"Xcode Cloud build {attributes.get('number')} of tag "
        f"{one_line(related(run, 'sourceBranchOrTag', included).get('name') or '?', 80)}"
    )
    if attributes.get("executionProgress") != "COMPLETE":
        return (
            f"{label} is still {attributes.get('executionProgress')}; re-run this "
            "workflow (workflow_dispatch) once it has finished"
        )
    status = attributes.get("completionStatus")
    if status == "SUCCEEDED":
        return (
            f"{label} succeeded, but no build {version} reached App Store Connect: "
            "check that its Archive action distributes to 'TestFlight and App Store', "
            "and Apple's email to the account holder about a rejected upload"
        )
    steps = failed_steps(api, run["id"])
    for line in steps:
        log(f"  {line}")
    first_error = next(
        (line for line in steps if line.startswith(("ERROR", "TEST_FAILURE"))), None
    )
    return f"{label} ended {status}" + (f" — {first_error}" if first_error else "")


def wait_for_build(
    api: AppStoreConnect,
    app_id: str,
    version: str,
    wait_minutes: int,
    commit: str | None = None,
    tag: str | None = None,
) -> str:
    """Poll until the Xcode Cloud build for this version finishes processing.

    After TAG_BUILD_GRACE_MINUTES without a build of the tag, start its Xcode
    Cloud workflow once (start_tag_build). While the answer is NotYet (Xcode
    Cloud does not list the tag yet, or could not be read), check again every
    TAG_BUILD_GRACE_MINUTES.
    """
    deadline = time.time() + wait_minutes * 60
    start_check_at = time.time() + TAG_BUILD_GRACE_MINUTES * 60
    start_checks = 0
    start_checked = False
    start_note: str | None = None
    base_filters = {
        "filter[app]": app_id,
        "filter[preReleaseVersion.version]": version,
        "filter[expired]": "false",
        "sort": "-uploadedDate",
        "limit": "1",
    }
    log(
        f"Waiting for a processed build with version {version} "
        f"(up to {wait_minutes} min — Xcode Cloud build + App Store processing)…"
    )
    while True:
        valid = api.get(
            "/v1/builds", **base_filters, **{"filter[processingState]": "VALID"}
        ).get("data", [])
        if valid:
            build_id = valid[0]["id"]
            log(f"Build ready: {build_id} (version {version}). ✅")
            return build_id

        broken = api.get(
            "/v1/builds",
            **base_filters,
            **{"filter[processingState]": "FAILED,INVALID"},
        ).get("data", [])
        if broken:
            state = broken[0]["attributes"].get("processingState")
            fail(
                f"The uploaded build for version {version} failed App Store "
                f"processing (state {state}). Apple emails the account holder "
                "with the reason; fix it and push a new tag."
            )

        if commit and tag and not start_checked and time.time() > start_check_at:
            start_checks += 1
            try:
                start_note = start_tag_build(api, app_id, tag, commit)
            except Exception as error:  # noqa: BLE001 - the wait goes on regardless
                start_note = f"the tag build check failed ({type(error).__name__})"
            start_checked = not isinstance(start_note, NotYet)
            start_check_at = time.time() + TAG_BUILD_GRACE_MINUTES * 60
            if start_note:
                again = (
                    "" if start_checked
                    else f"; checking again in {TAG_BUILD_GRACE_MINUTES} min"
                )
                log(
                    f"No Xcode Cloud tag build of {commit[:12]} after "
                    f"{TAG_BUILD_GRACE_MINUTES * start_checks} min: {start_note}{again}."
                )

        if time.time() > deadline:
            # The cause comes first: log readers often see only the start of this line.
            try:
                cause = explain_missing_build(api, app_id, version, commit)
            except Exception as error:  # noqa: BLE001 - must not mask the failure
                cause = (
                    f"Xcode Cloud's answer could not be read "
                    f"({type(error).__name__}); {UNKNOWN_CAUSE}"
                )
            if start_note:
                cause += f" (this run: {start_note})"
            fail(
                f"No processed build with version {version} appeared within "
                f"{wait_minutes} minutes: {cause}."
            )
        time.sleep(60)


def uses_non_exempt_encryption(api: AppStoreConnect, build_id: str) -> bool | None:
    build = api.get(f"/v1/builds/{build_id}", **{"fields[builds]": "usesNonExemptEncryption"})
    return build.get("data", {}).get("attributes", {}).get("usesNonExemptEncryption")


def ensure_export_compliance(api: AppStoreConnect, build_id: str) -> None:
    if uses_non_exempt_encryption(api, build_id) is None:
        log("Build has no export-compliance answer; setting usesNonExemptEncryption=false.")
        write_once(
            api,
            "PATCH",
            f"/v1/builds/{build_id}",
            body={
                "data": {
                    "type": "builds",
                    "id": build_id,
                    "attributes": {"usesNonExemptEncryption": False},
                }
            },
            applied=lambda: (
                {} if uses_non_exempt_encryption(api, build_id) is not None else None
            ),
            what="set the build's export-compliance answer",
        )


def submission_state(api: AppStoreConnect, submission_id: str) -> str:
    submission = api.get(f"/v1/reviewSubmissions/{submission_id}")
    return submission.get("data", {}).get("attributes", {}).get("state") or ""


def cancel_submission(api: AppStoreConnect, submission_id: str) -> None:
    write_once(
        api,
        "PATCH",
        f"/v1/reviewSubmissions/{submission_id}",
        body={
            "data": {
                "type": "reviewSubmissions",
                "id": submission_id,
                "attributes": {"canceled": True},
            }
        },
        applied=lambda: (
            {} if submission_state(api, submission_id) in ("CANCELING", "COMPLETE")
            else None
        ),
        what=f"cancel review submission {submission_id}",
    )


def withdraw_pending_version(
    api: AppStoreConnect, app_id: str, versions: list[dict], target: str,
    *, timeout_s: int = 300, poll_s: int = 10,
) -> list[dict]:
    """Free the version slot held by an older version still waiting for review.

    Apple allows no new App Store version while another one is submitted
    (POST /v1/appStoreVersions answers 409 "You cannot create a new version of
    the App in the current state"). A newer release supersedes it: cancel the
    open review submission, wait until the older version is editable again,
    and return the refreshed versions so ensure_version() retargets it. A
    submission already IN_REVIEW is never touched.
    """
    if any(version_state(v) in EDITABLE_VERSION_STATES for v in versions):
        return versions
    pending = [
        v for v in versions
        if version_state(v) in PENDING_VERSION_STATES
        and v["attributes"].get("versionString") != target
    ]
    if not pending:
        return versions
    old = ", ".join(v["attributes"].get("versionString", "?") for v in pending)
    submissions = api.get(
        "/v1/reviewSubmissions",
        **{
            "filter[app]": app_id,
            "filter[state]": ",".join(OPEN_SUBMISSION_STATES),
            "limit": "20",
        },
    ).get("data", [])
    for submission in submissions:
        state = submission["attributes"].get("state")
        if state == "IN_REVIEW":
            fail(
                f"Version {old} is actively IN_REVIEW. Not cancelling it "
                f"automatically — let the review finish (or cancel it in App Store "
                f"Connect), then re-run this workflow to submit {target}."
            )
        log(f"Withdrawing review submission {submission['id']} (state {state}) of "
            f"version {old} so {target} can supersede it.")
        cancel_submission(api, submission["id"])
    deadline = time.time() + timeout_s
    while True:
        versions = list_versions(api, app_id)
        if any(version_state(v) in EDITABLE_VERSION_STATES for v in versions):
            log(f"Version {old} is editable again.")
            return versions
        if time.time() > deadline:
            fail(
                f"Version {old} did not become editable within {timeout_s // 60} min "
                f"after its review submission was cancelled. Re-run this workflow "
                f"once App Store Connect shows it as Developer Rejected."
            )
        time.sleep(poll_s)


def ensure_version(
    api: AppStoreConnect, app_id: str, versions: list[dict], target: str
) -> str:
    """Reuse/retarget the editable App Store version, or create a new one."""
    editable = [v for v in versions if version_state(v) in EDITABLE_VERSION_STATES]

    exact = next(
        (v for v in editable if v["attributes"].get("versionString") == target), None
    )
    if exact is not None:
        version_id = exact["id"]
        log(f"Reusing editable App Store version {target} ({version_id}).")
        if exact["attributes"].get("releaseType") != "AFTER_APPROVAL":
            api.request(
                "PATCH",
                f"/v1/appStoreVersions/{version_id}",
                body={
                    "data": {
                        "type": "appStoreVersions",
                        "id": version_id,
                        "attributes": {"releaseType": "AFTER_APPROVAL"},
                    }
                },
            )
        return version_id

    if editable:
        # Only one editable version can exist at a time — retarget it.
        stale = editable[0]
        version_id = stale["id"]
        old = stale["attributes"].get("versionString")
        log(f"Retargeting existing editable version {old} -> {target} ({version_id}).")
        api.request(
            "PATCH",
            f"/v1/appStoreVersions/{version_id}",
            body={
                "data": {
                    "type": "appStoreVersions",
                    "id": version_id,
                    "attributes": {
                        "versionString": target,
                        "releaseType": "AFTER_APPROVAL",
                    },
                }
            },
        )
        return version_id

    log(f"Creating App Store version {target}.")

    def created_already() -> dict | None:
        for version in list_versions(api, app_id):
            if version["attributes"].get("versionString") == target:
                return {"data": version}
        return None

    created = write_once(
        api,
        "POST",
        "/v1/appStoreVersions",
        body={
            "data": {
                "type": "appStoreVersions",
                "attributes": {
                    "platform": "IOS",
                    "versionString": target,
                    "releaseType": "AFTER_APPROVAL",
                },
                "relationships": {
                    "app": {"data": {"type": "apps", "id": app_id}}
                },
            }
        },
        applied=created_already,
        what=f"create App Store version {target}",
    )
    return created["data"]["id"]


def attach_build(api: AppStoreConnect, version_id: str, build_id: str) -> None:
    api.request(
        "PATCH",
        f"/v1/appStoreVersions/{version_id}/relationships/build",
        body={"data": {"type": "builds", "id": build_id}},
    )
    log("Build attached to the version.")


def set_whats_new(api: AppStoreConnect, version_id: str, notes: dict) -> None:
    localizations = api.paged_data(
        f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations",
        limit="50",
    )
    if not localizations:
        log(
            "WARNING: the version has no localizations; App Store Connect "
            "usually copies them from the live version. Submission may fail "
            "until metadata exists."
        )
        return
    for localization in localizations:
        locale = localization["attributes"].get("locale", "")
        text = notes["de"] if locale.lower().startswith("de") else notes["en"]
        api.request(
            "PATCH",
            f"/v1/appStoreVersionLocalizations/{localization['id']}",
            body={
                "data": {
                    "type": "appStoreVersionLocalizations",
                    "id": localization["id"],
                    "attributes": {"whatsNew": text},
                }
            },
        )
        log(f"Set What's New for locale {locale}.")


def load_descriptions(store_dir: Path) -> dict[str, str]:
    """The descriptions in store/appstore, by locale ("de-DE": "Was gibt's …").

    Checked before the long wait for the build, so a text Apple would refuse
    fails the run at once.
    """
    descriptions = {}
    for path in sorted(store_dir.glob("*/description.txt")):
        text = path.read_text(encoding="utf-8").strip()
        if not text:
            fail(f"{path} is empty; the App Store needs a description.")
        if len(text) > MAX_DESCRIPTION_LENGTH:
            fail(
                f"{path} has {len(text)} characters; the App Store allows "
                f"{MAX_DESCRIPTION_LENGTH}."
            )
        descriptions[path.parent.name] = text
    if not descriptions:
        log(f"No descriptions in {store_dir}; keeping the ones in App Store Connect.")
    return descriptions


def description_for(locale: str, descriptions: dict[str, str]) -> str | None:
    """The text for a locale, else one in the same language (en-GB: en-US)."""
    if locale in descriptions:
        return descriptions[locale]
    language = locale.split("-")[0].lower()
    for candidate, text in descriptions.items():
        if candidate.split("-")[0].lower() == language:
            return text
    return None


def set_descriptions(
    api: AppStoreConnect, version_id: str, descriptions: dict[str, str]
) -> None:
    if not descriptions:
        return
    localizations = api.paged_data(
        f"/v1/appStoreVersions/{version_id}/appStoreVersionLocalizations",
        limit="50",
    )
    for localization in localizations:
        locale = localization["attributes"].get("locale", "")
        text = description_for(locale, descriptions)
        if text is None:
            log(f"No description for locale {locale} in the repository; left as it is.")
            continue
        if (localization["attributes"].get("description") or "").strip() == text:
            log(f"Description for locale {locale} is up to date.")
            continue
        api.request(
            "PATCH",
            f"/v1/appStoreVersionLocalizations/{localization['id']}",
            body={
                "data": {
                    "type": "appStoreVersionLocalizations",
                    "id": localization["id"],
                    "attributes": {"description": text},
                }
            },
        )
        log(f"Set the description for locale {locale}.")


def submission_contains_version(
    api: AppStoreConnect, submission_id: str, version_id: str
) -> bool:
    items = api.paged_data(
        f"/v1/reviewSubmissions/{submission_id}/items",
        include="appStoreVersion",
        limit="50",
    )
    for item in items:
        relationship = (
            item.get("relationships", {}).get("appStoreVersion", {}).get("data") or {}
        )
        if relationship.get("id") == version_id:
            return True
    return False


def submit_for_review(
    api: AppStoreConnect, app_id: str, version_id: str, target: str
) -> None:
    open_submissions = api.get(
        "/v1/reviewSubmissions",
        **{
            "filter[app]": app_id,
            "filter[state]": ",".join(OPEN_SUBMISSION_STATES),
            "limit": "20",
        },
    ).get("data", [])

    submission_id = None
    cancelled: set[str] = set()
    for submission in open_submissions:
        state = submission["attributes"].get("state")
        if submission_contains_version(api, submission["id"], version_id):
            if state == "READY_FOR_REVIEW":
                submission_id = submission["id"]
                log(f"Reusing draft review submission {submission_id}.")
                break
            log(f"Version {target} is already submitted (state {state}). ✅")
            return
        if state == "IN_REVIEW":
            fail(
                f"Another submission is actively IN_REVIEW. Not cancelling it "
                f"automatically — resolve it in App Store Connect, then re-run "
                f"this workflow to submit {target}."
            )
        log(f"Cancelling stale review submission {submission['id']} (state {state}) "
            f"so {target} can supersede it.")
        cancel_submission(api, submission["id"])
        cancelled.add(submission["id"])
    if cancelled:
        time.sleep(10)  # give App Store Connect a moment before creating anew

    if submission_id is None:

        def draft_created_already() -> dict | None:
            drafts = api.get(
                "/v1/reviewSubmissions",
                **{
                    "filter[app]": app_id,
                    "filter[state]": "READY_FOR_REVIEW",
                    "limit": "20",
                },
            ).get("data", [])
            fresh = [draft for draft in drafts if draft["id"] not in cancelled]
            return {"data": fresh[0]} if fresh else None

        created = write_once(
            api,
            "POST",
            "/v1/reviewSubmissions",
            body={
                "data": {
                    "type": "reviewSubmissions",
                    "attributes": {"platform": "IOS"},
                    "relationships": {
                        "app": {"data": {"type": "apps", "id": app_id}}
                    },
                }
            },
            applied=draft_created_already,
            what="create a review submission",
        )
        submission_id = created["data"]["id"]

    if not submission_contains_version(api, submission_id, version_id):
        write_once(
            api,
            "POST",
            "/v1/reviewSubmissionItems",
            body={
                "data": {
                    "type": "reviewSubmissionItems",
                    "relationships": {
                        "reviewSubmission": {
                            "data": {
                                "type": "reviewSubmissions",
                                "id": submission_id,
                            }
                        },
                        "appStoreVersion": {
                            "data": {
                                "type": "appStoreVersions",
                                "id": version_id,
                            }
                        },
                    },
                }
            },
            applied=lambda: (
                {} if submission_contains_version(api, submission_id, version_id)
                else None
            ),
            what=f"add version {target} to review submission {submission_id}",
        )

    write_once(
        api,
        "PATCH",
        f"/v1/reviewSubmissions/{submission_id}",
        body={
            "data": {
                "type": "reviewSubmissions",
                "id": submission_id,
                "attributes": {"submitted": True},
            }
        },
        applied=lambda: (
            {} if submission_state(api, submission_id) in ("WAITING_FOR_REVIEW", "IN_REVIEW")
            else None
        ),
        what=f"submit review submission {submission_id}",
    )


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--version", required=True, help="Version string, e.g. 1.1.0")
    parser.add_argument("--notes", required=True, help="Notes JSON from release_notes.py")
    parser.add_argument("--bundle-id", default=DEFAULT_BUNDLE_ID)
    parser.add_argument("--wait-minutes", type=int, default=90)
    parser.add_argument(
        "--commit",
        help="Commit the tag points to, to find its Xcode Cloud build (default: HEAD)",
    )
    parser.add_argument(
        "--tag",
        help="The release tag, to start its Xcode Cloud build if needed (default: v<version>)",
    )
    parser.add_argument(
        "--store-dir",
        type=Path,
        default=DEFAULT_STORE_DIR,
        help="Folder with <locale>/description.txt (default: store/appstore)",
    )
    args = parser.parse_args()

    issuer_id = (os.environ.get("ASC_ISSUER_ID") or "").strip()
    key_id = (os.environ.get("ASC_KEY_ID") or "").strip()
    private_key = (os.environ.get("ASC_PRIVATE_KEY") or "").strip()
    if not issuer_id or not key_id or not private_key:
        fail(
            "ASC_ISSUER_ID, ASC_KEY_ID, and ASC_PRIVATE_KEY must be set as "
            "repository secrets — see .github/RELEASING.md for the setup."
        )
    # Tolerate a key pasted as a single line with literal \n sequences.
    if "\\n" in private_key and "\n" not in private_key:
        private_key = private_key.replace("\\n", "\n")

    with open(args.notes, encoding="utf-8") as handle:
        notes = json.load(handle)
    descriptions = load_descriptions(args.store_dir)

    api = AppStoreConnect(issuer_id, key_id, private_key)

    app_id = find_app(api, args.bundle_id)
    log(f"App: {args.bundle_id} ({app_id})")

    versions = list_versions(api, app_id)
    preflight(versions, args.version)

    build_id = wait_for_build(
        api,
        app_id,
        args.version,
        args.wait_minutes,
        args.commit or head_commit(),
        args.tag or f"v{args.version}",
    )
    ensure_export_compliance(api, build_id)

    versions = withdraw_pending_version(api, app_id, versions, args.version)
    version_id = ensure_version(api, app_id, versions, args.version)
    attach_build(api, version_id, build_id)
    set_whats_new(api, version_id, notes)
    set_descriptions(api, version_id, descriptions)

    submit_for_review(api, app_id, version_id, args.version)
    log(
        f"Version {args.version} submitted for review — it will be released "
        "automatically after approval. 🚀"
    )
    log(f"Track it: https://appstoreconnect.apple.com/apps/{app_id}/appstore")
    return 0


if __name__ == "__main__":
    sys.exit(main())
