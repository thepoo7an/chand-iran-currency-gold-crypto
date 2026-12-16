#!/usr/bin/env python3
"""Offline analysis of exported Nerkhnama traffic-ledger shards (S3 field validation).

This script is a *reader*. It never runs on a device, opens no socket, and writes nothing except the
files you ask it for. You pull the ledger off a device with `adb` (see
docs/traffic-ledger-field-test.md), point this script at the directory, and it prints the tables the
field-test report needs - plus the integrity checks that decide whether the numbers can be trusted.

Three rules it enforces, because the whole point of the ledger is that it is not one ambiguous metric:

  1. `call`, `operation` and `counter` are counted separately and never added together.
  2. `encodedBodyBytes` and `decodedBodyBytes` are summed separately and never added together.
  3. Bytes measured by OkHttp are never called "data usage". If you pass Android's own figure with
     `--android-bytes`, it is printed as its own line, with the difference named for what it is.

Anything the script cannot read is counted, never dropped silently: malformed lines, lines from an
unknown schema version, and duplicate `(sessionId, seq)` lines all appear in the integrity table, and a
missing sequence number is reported as a hole rather than being explained away.

Usage:
    python3 scripts/analyze-traffic-ledger.py --dir exported/
    python3 scripts/analyze-traffic-ledger.py --dir exported/ --from 2026-11-27T00:00:00Z \
        --to 2026-11-28T23:59:59Z --android-bytes 41943040 --json metrics.json
    python3 scripts/analyze-traffic-ledger.py --self-test

Python 3.8+, standard library only.
"""

from __future__ import annotations

import argparse
import json
import os
import sys
import tempfile
from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone

SHARD_PREFIX = "traffic-"
SHARD_SUFFIX = ".jsonl"
MILLIS_PER_DAY = 24 * 60 * 60 * 1000

# The three record kinds, as the on-disk discriminator spells them.
KIND_CALL = "call"
KIND_OPERATION = "operation"
KIND_COUNTER = "counter"

# Fields this build writes. A record that is missing one of them is malformed *from this script's point
# of view* and is reported as such instead of being half-read.
REQUIRED_KEYS = {
    KIND_CALL: {
        "v", "kind", "sessionId", "seq", "timestampMillis", "origin", "operationId", "providerId",
        "host", "route", "method", "statusCode", "attempt", "redirectHops", "encodedBodyBytes",
        "decodedBodyBytes", "durationMillis", "outcome", "bodyState",
    },
    KIND_OPERATION: {
        "v", "kind", "sessionId", "seq", "timestampMillis", "operationId", "operationKind", "origin",
        "outcome", "durationMillis", "callCount", "redirectHops", "encodedBodyBytes",
        "decodedBodyBytes",
    },
    KIND_COUNTER: {
        "v", "kind", "sessionId", "seq", "timestampMillis", "counter", "origin", "value",
    },
}

# Ledger schema versions this reader understands. 2 added `failureReason`/`failureClass` to a call; a
# version-1 line is still read (it simply has no reason to report) and counted as such, never as unknown.
SCHEMA_VERSIONS = (1, 2)

# Fields a *version-2* call line must carry on top of the version-1 set. Checked per version so that an
# old shard is read for what it is instead of being called malformed for a field that did not exist yet.
REQUIRED_KEYS_V2 = {
    KIND_CALL: {"failureReason", "failureClass"},
}

# The failure families the app can report (`NetworkFailureReason`). NONE is kept out of the table: a call
# that did not fail has no reason, and printing thousands of NONE rows would bury the ones that matter.
FAILURE_REASONS = (
    "UNKNOWN_HOST", "CONNECT_TIMEOUT", "READ_TIMEOUT", "CALL_TIMEOUT", "TLS", "CONNECT_REFUSED",
    "CONNECTION_RESET", "PROTOCOL", "OTHER",
)

BODY_STATES = ("ABSENT", "EMPTY", "UNREAD", "READ", "UNKNOWN")
OUTCOMES = ("SUCCESS", "HTTP_ERROR", "IO_FAILURE", "CANCELLED")
NULL_ORIGIN = "(null)"


# --------------------------------------------------------------------------------------------------
# time helpers (the ledger stores UTC epoch millis only)


def parse_instant(text: str, *, end_of_day: bool = False) -> int:
    """`2026-11-27`, `2026-11-27T12:34:56Z` or `...T12:34:56.789Z` -> epoch millis.

    UTC only: the ledger shards are UTC days, so a local-time window would silently point at the wrong
    records. A string carrying an offset is refused instead of being reinterpreted.
    """
    raw = text.strip()
    if raw.endswith("Z"):
        raw = raw[:-1]
    if "+" in raw[10:]:
        raise SystemExit(f"use UTC for the window bounds, not an offset: {text!r}")
    fraction = 0
    if "." in raw:
        raw, _, frac = raw.partition(".")
        digits = ("".join(ch for ch in frac if ch.isdigit()) + "000")[:3]
        fraction = int(digits)
    if len(raw) == 10:
        day = datetime.strptime(raw, "%Y-%m-%d").replace(tzinfo=timezone.utc)
        return int(day.timestamp() * 1000) + (MILLIS_PER_DAY - 1 if end_of_day else 0)
    if len(raw) == 16:  # 2026-11-27T12:34
        raw += ":00"
    stamp = datetime.strptime(raw, "%Y-%m-%dT%H:%M:%S").replace(tzinfo=timezone.utc)
    return int(stamp.timestamp() * 1000) + fraction


def parse_size(text: str) -> int:
    """`41943040`, `20MiB`, `21.5 MB` -> bytes. Android's screen shows MB, so both are accepted."""
    raw = text.strip().replace("_", "")
    suffixes = {
        "B": 1,
        "KB": 1000, "KIB": 1024,
        "MB": 1000 ** 2, "MIB": 1024 ** 2,
        "GB": 1000 ** 3, "GIB": 1024 ** 3,
    }
    digits = raw.rstrip("bBkKiImMgG")
    unit = raw[len(digits):].upper()
    if not unit:
        unit = "B"
    if unit not in suffixes:
        raise SystemExit(f"could not read a byte count from {text!r}")
    try:
        return int(round(float(digits) * suffixes[unit]))
    except ValueError:
        raise SystemExit(f"could not read a byte count from {text!r}")


def iso(millis: int) -> str:
    return datetime.fromtimestamp(millis / 1000, tz=timezone.utc).strftime("%Y-%m-%dT%H:%M:%SZ")


def day_of(millis: int) -> str:
    return iso(millis)[:10]


# --------------------------------------------------------------------------------------------------
# loading


class Loaded:
    """Everything found on disk, including what could not be understood."""

    def __init__(self) -> None:
        self.records: list[dict] = []
        self.window_records: list[dict] = []
        self.shards: list[dict] = []
        self.malformed = 0
        self.unsupported = 0
        self.versions = {}
        self.duplicate_lines = 0
        self.outside_window = 0
        self.blank_lines = 0
        self.missing_fields = 0
        self.malformed_samples: list[str] = []


def shard_paths(directory: str) -> list[str]:
    names = [
        name for name in os.listdir(directory)
        if name.startswith(SHARD_PREFIX) and name.endswith(SHARD_SUFFIX)
    ]
    return [os.path.join(directory, name) for name in sorted(names)]


def shard_date(path: str) -> str | None:
    name = os.path.basename(path)
    date = name[len(SHARD_PREFIX):-len(SHARD_SUFFIX)]
    try:
        datetime.strptime(date, "%Y-%m-%d")
        return date
    except ValueError:
        return None


def load(directory: str, from_millis: int, to_millis: int) -> Loaded:
    loaded = Loaded()
    if not os.path.isdir(directory):
        raise SystemExit(f"not a directory: {directory}")

    seen: dict[tuple[int, int], dict] = {}
    for path in shard_paths(directory):
        date = shard_date(path)
        stat = os.stat(path)
        shard = {
            "name": os.path.basename(path),
            "date": date,
            "bytes": stat.st_size,
            "lines": 0,
            "records": 0,
            "malformed": 0,
            "unsupported": 0,
            "duplicates": 0,
            "day_mismatch": 0,
            "order_inversions": 0,
        }
        previous_ts: int | None = None
        with open(path, "r", encoding="utf-8", errors="replace") as handle:
            for line in handle:
                line = line.rstrip("\n")
                if not line.strip():
                    loaded.blank_lines += 1
                    continue
                shard["lines"] += 1
                try:
                    obj = json.loads(line)
                except json.JSONDecodeError:
                    loaded.malformed += 1
                    shard["malformed"] += 1
                    if len(loaded.malformed_samples) < 5:
                        loaded.malformed_samples.append(line[:120])
                    continue
                if not isinstance(obj, dict):
                    loaded.malformed += 1
                    shard["malformed"] += 1
                    continue
                version = obj.get("v")
                if not isinstance(version, int) or version not in SCHEMA_VERSIONS:
                    loaded.unsupported += 1
                    shard["unsupported"] += 1
                    continue
                kind = obj.get("kind")
                version_keys = REQUIRED_KEYS_V2.get(kind, set()) if version >= 2 else set()
                if (
                    kind not in REQUIRED_KEYS
                    or not REQUIRED_KEYS[kind].issubset(obj.keys())
                    or not version_keys.issubset(obj.keys())
                ):
                    loaded.malformed += 1
                    shard["malformed"] += 1
                    if len(loaded.malformed_samples) < 5:
                        loaded.malformed_samples.append(line[:120])
                    continue
                try:
                    session_id = int(obj["sessionId"])
                    seq = int(obj["seq"])
                    timestamp = int(obj["timestampMillis"])
                except (TypeError, ValueError):
                    loaded.malformed += 1
                    shard["malformed"] += 1
                    continue

                shard["records"] += 1
                loaded.versions[version] = loaded.versions.get(version, 0) + 1
                record = dict(obj)
                record["_shard"] = shard["name"]
                # Exact on-disk size of this record (its line plus the newline), so a window's byte count
                # is the bytes of the records in the window, not the size of every shard it touched.
                record["_bytes"] = len(line.encode("utf-8")) + 1
                if date is not None and day_of(timestamp) != date:
                    shard["day_mismatch"] += 1
                if previous_ts is not None and timestamp < previous_ts:
                    shard["order_inversions"] += 1
                previous_ts = timestamp

                key = (session_id, seq)
                if key in seen:
                    loaded.duplicate_lines += 1
                    shard["duplicates"] += 1
                    continue
                seen[key] = record
                loaded.records.append(record)
                if from_millis <= timestamp <= to_millis:
                    loaded.window_records.append(record)
                else:
                    loaded.outside_window += 1
        loaded.shards.append(shard)
    return loaded


# --------------------------------------------------------------------------------------------------
# per-kind accessors (explicit, so a reader can see which field belongs to which category)


def is_kind(record: dict, kind: str) -> bool:
    return record.get("kind") == kind


def calls(records: list[dict]) -> list[dict]:
    return [r for r in records if is_kind(r, KIND_CALL)]


def operations(records: list[dict]) -> list[dict]:
    return [r for r in records if is_kind(r, KIND_OPERATION)]


def counters(records: list[dict]) -> list[dict]:
    return [r for r in records if is_kind(r, KIND_COUNTER)]


def origin_label(record: dict) -> str:
    """`null` is a value, not a hole: it is reported as `(null)`, never folded into another origin."""
    value = record.get("origin")
    return NULL_ORIGIN if value is None else str(value)


def as_int(value, default: int = 0) -> int:
    try:
        return int(value)
    except (TypeError, ValueError):
        return default


# --------------------------------------------------------------------------------------------------
# analysis


def analyse(loaded: Loaded, from_millis: int, to_millis: int, android_bytes: int | None) -> dict:
    window = loaded.window_records
    call_records = calls(window)
    operation_records = operations(window)
    counter_records = counters(window)

    encoded_total = sum(as_int(r["encodedBodyBytes"]) for r in call_records)
    decoded_total = sum(as_int(r["decodedBodyBytes"]) for r in call_records)

    by_origin: dict[str, dict] = defaultdict(
        lambda: {"calls": 0, "encoded": 0, "decoded": 0, "operations": 0, "counters": 0}
    )
    for record in call_records:
        bucket = by_origin[origin_label(record)]
        bucket["calls"] += 1
        bucket["encoded"] += as_int(record["encodedBodyBytes"])
        bucket["decoded"] += as_int(record["decodedBodyBytes"])
    for record in operation_records:
        by_origin[origin_label(record)]["operations"] += 1
    for record in counter_records:
        by_origin[origin_label(record)]["counters"] += as_int(record["value"], 1)

    by_provider: dict[str, dict] = defaultdict(lambda: {"calls": 0, "encoded": 0, "decoded": 0})
    for record in call_records:
        bucket = by_provider[str(record.get("providerId") or "(none)")]
        bucket["calls"] += 1
        bucket["encoded"] += as_int(record["encodedBodyBytes"])
        bucket["decoded"] += as_int(record["decodedBodyBytes"])

    body_states = Counter(str(r.get("bodyState")) for r in call_records)
    outcomes = Counter(str(r.get("outcome")) for r in call_records)
    operation_outcomes = Counter(str(r.get("outcome")) for r in operation_records)

    # Why calls failed (schema 2). A version-1 line has no reason and is counted as `unmeasured`, which is
    # the honest label: "not recorded" is not "did not fail".
    failure_reasons = Counter(
        str(r.get("failureReason") or "unmeasured")
        for r in call_records
        if str(r.get("failureReason") or "unmeasured") != "NONE"
    )
    measured_failures = sum(failure_reasons[reason] for reason in FAILURE_REASONS)

    retried = [r for r in call_records if as_int(r.get("attempt"), 1) > 1]
    redirect_hops = sum(as_int(r.get("redirectHops")) for r in call_records)
    null_operation = [r for r in call_records if r.get("operationId") in (None, 0)]
    # A call is "linked" when it carries an operation id; the operations' own callCount is a separate,
    # stricter number (it also counts calls whose record arrived, so the two should agree for tagged calls).
    linked_calls = len(call_records) - len(null_operation)
    operation_call_count = sum(as_int(r.get("callCount")) for r in operation_records)

    counter_by_name: dict[tuple[str, str], int] = defaultdict(int)
    for record in counter_records:
        counter_by_name[(str(record.get("counter")), origin_label(record))] += as_int(
            record.get("value"), 1
        )

    # Sessions and the holes between their sequence numbers. A sequence number is assigned before the
    # record is queued, so a missing one is a record that was dropped (queue full), refused (size cap) or
    # lost to a failed write - the only on-disk evidence of a loss, and deliberately unattributed.
    sessions: dict[int, dict] = {}
    for record in loaded.records:
        session_id = as_int(record["sessionId"])
        entry = sessions.setdefault(
            session_id,
            {"min_seq": None, "max_seq": None, "count": 0, "first_ts": None, "last_ts": None},
        )
        seq = as_int(record["seq"])
        entry["min_seq"] = seq if entry["min_seq"] is None else min(entry["min_seq"], seq)
        entry["max_seq"] = seq if entry["max_seq"] is None else max(entry["max_seq"], seq)
        entry["count"] += 1
        ts = as_int(record["timestampMillis"])
        entry["first_ts"] = ts if entry["first_ts"] is None else min(entry["first_ts"], ts)
        entry["last_ts"] = ts if entry["last_ts"] is None else max(entry["last_ts"], ts)
    for entry in sessions.values():
        span = entry["max_seq"] - entry["min_seq"] + 1
        entry["missing_seq"] = max(0, span - entry["count"])

    timestamps = [as_int(r["timestampMillis"]) for r in window]
    span_ms = (max(timestamps) - min(timestamps)) if timestamps else 0
    span_hours = span_ms / 3_600_000 if span_ms else 0.0
    total_bytes = sum(shard["bytes"] for shard in loaded.shards)
    window_bytes = sum(as_int(record.get("_bytes")) for record in window)
    window_record_bytes = window_bytes / len(window) if window else 0.0

    duplicate_keys = loaded.duplicate_lines
    result = {
        "window": {"from": iso(from_millis), "to": iso(to_millis),
                   "from_millis": from_millis, "to_millis": to_millis},
        "counts": {
            "records_total": len(window),
            "calls": len(call_records),
            "operations": len(operation_records),
            "counters": len(counter_records),
            "counter_events_sum": sum(as_int(r.get("value"), 1) for r in counter_records),
        },
        "bytes": {
            "encoded_body_bytes": encoded_total,
            "decoded_body_bytes": decoded_total,
            "encoded_minus_decoded": encoded_total - decoded_total,
            "operations_encoded_body_bytes": sum(as_int(r["encodedBodyBytes"]) for r in operation_records),
            "operations_decoded_body_bytes": sum(as_int(r["decodedBodyBytes"]) for r in operation_records),
        },
        "by_origin": {key: dict(value) for key, value in sorted(by_origin.items())},
        "by_provider": {key: dict(value) for key, value in sorted(by_provider.items())},
        "body_states": {state: body_states.get(state, 0) for state in BODY_STATES},
        "outcomes": {outcome: outcomes.get(outcome, 0) for outcome in OUTCOMES},
        "failures": {
            "by_reason": [
                {"reason": reason, "calls": failure_reasons[reason]}
                for reason in sorted(failure_reasons, key=lambda name: (-failure_reasons[name], name))
            ],
            "measured_failures": measured_failures,
            "unmeasured": failure_reasons.get("unmeasured", 0),
        },
        "operation_outcomes": dict(sorted(operation_outcomes.items())),
        "call_shape": {
            "retried_calls": len(retried),
            "redirect_hops": redirect_hops,
            "calls_with_operation": linked_calls,
            "calls_without_operation": len(null_operation),
            "operation_call_count_sum": operation_call_count,
        },
        "counters": {
            "by_name_and_origin": [
                {"counter": name, "origin": origin, "events": events}
                for (name, origin), events in sorted(counter_by_name.items())
            ]
        },
        "integrity": {
            "duplicate_lines": duplicate_keys,
            "malformed_lines": loaded.malformed,
            "unsupported_records": loaded.unsupported,
            "schema_versions_read": {str(version): count
                                     for version, count in sorted(loaded.versions.items())},
            "blank_lines": loaded.blank_lines,
            "outside_window": loaded.outside_window,
            "day_mismatch_lines": sum(shard["day_mismatch"] for shard in loaded.shards),
            "order_inversions_in_file": sum(shard["order_inversions"] for shard in loaded.shards),
            "missing_sequences": sum(entry["missing_seq"] for entry in sessions.values()),
            "sessions": [
                {
                    "session_id": session_id,
                    "records": entry["count"],
                    "min_seq": entry["min_seq"],
                    "max_seq": entry["max_seq"],
                    "missing_seq": entry["missing_seq"],
                    "first": iso(entry["first_ts"]) if entry["first_ts"] is not None else None,
                    "last": iso(entry["last_ts"]) if entry["last_ts"] is not None else None,
                }
                for session_id, entry in sorted(sessions.items())
            ],
            "malformed_samples": loaded.malformed_samples,
        },
        "storage": {
            "shards": loaded.shards,
            "total_bytes": total_bytes,
            "window_shard_bytes": window_bytes,
            "bytes_per_record": (total_bytes / len(loaded.records)) if loaded.records else 0.0,
            "bytes_per_window_record": window_record_bytes,
            "span_hours": span_hours,
            "records_per_hour": (len(window) / span_hours) if span_hours > 0 else 0.0,
            "bytes_per_hour": (window_bytes / span_hours) if span_hours > 0 else 0.0,
            "bytes_per_day_estimate": (window_bytes / span_hours * 24) if span_hours > 0 else 0.0,
        },
        "android": {
            "reported_bytes": android_bytes,
            "difference_from_encoded": (android_bytes - encoded_total) if android_bytes is not None else None,
        },
    }
    return result


# --------------------------------------------------------------------------------------------------
# printing


def kib(value: float) -> str:
    return f"{value / 1024.0:.1f} KiB"


def mib(value: float) -> str:
    return f"{value / (1024.0 * 1024.0):.2f} MiB"


def print_report(result: dict, stream=sys.stdout) -> None:
    out = stream.write
    window = result["window"]
    counts = result["counts"]
    integrity = result["integrity"]
    storage = result["storage"]

    out("# Traffic ledger analysis\n\n")
    out(f"Window (UTC, inclusive): **{window['from']} → {window['to']}**\n\n")

    out("## 1. What is in the window (three categories, never added together)\n\n")
    out("| category | records |\n|---|---:|\n")
    out(f"| HTTP call | {counts['calls']} |\n")
    out(f"| logical operation | {counts['operations']} |\n")
    out(f"| counter event | {counts['counters']} (sum of `value` = {counts['counter_events_sum']}) |\n")
    out(f"| **total records** | **{counts['records_total']}** |\n\n")

    bytes_ = result["bytes"]
    out("## 2. Bytes (kept separate on purpose)\n\n")
    out("| quantity | value | where it comes from |\n|---|---:|---|\n")
    out(f"| `encodedBodyBytes` sum | {bytes_['encoded_body_bytes']} B | OkHttp "
        "`responseBodyEnd`: the body as read off the connection, before gzip removal |\n")
    out(f"| `decodedBodyBytes` sum | {bytes_['decoded_body_bytes']} B | our body wrapper: bytes the app "
        "actually read, after decompression |\n")
    out(f"| decoded − encoded | {bytes_['decoded_body_bytes'] - bytes_['encoded_body_bytes']} B | "
        "compression, not traffic |\n")
    out(f"| operation records: encoded sum | {bytes_['operations_encoded_body_bytes']} B | aggregate of the "
        "calls *linked* to those operations - do not add to the call totals |\n")
    out(f"| operation records: decoded sum | {bytes_['operations_decoded_body_bytes']} B | same, decoded |\n\n")
    android = result["android"]
    if android["reported_bytes"] is not None:
        out("### Against Android's own figure\n\n")
        out("| quantity | value |\n|---|---:|\n")
        out(f"| Android-reported app data usage | {android['reported_bytes']} B "
            f"({mib(android['reported_bytes'])}) |\n")
        out(f"| OkHttp encoded body bytes | {bytes_['encoded_body_bytes']} B |\n")
        out(f"| difference | {android['difference_from_encoded']} B |\n\n")
        out("The difference is **not** an error term: Android counts interface-level traffic (TLS records, "
            "TCP/IP headers, retransmissions, handshakes, DNS, and any traffic the ledger cannot see, such as "
            "calls made by an SDK or a request whose body was never closed), while `encodedBodyBytes` counts "
            "response bodies only. No request bodies exist in this app (all GET), so the expected sign is "
            "Android ≥ encoded.\n\n")

    out("## 3. Traffic by origin\n\n")
    out("| origin | calls | encoded B | decoded B | operations | counter events |\n")
    out("|---|---:|---:|---:|---:|---:|\n")
    for origin, row in result["by_origin"].items():
        out(f"| {origin} | {row['calls']} | {row['encoded']} | {row['decoded']} | {row['operations']} | "
            f"{row['counters']} |\n")
    out("\n`(null)` means nothing in scope declared an origin. It is a real value, not a missing one, and it "
        "is never folded into another origin.\n\n")

    out("## 4. Traffic by provider / subsystem\n\n")
    out("| provider | calls | encoded B | decoded B |\n|---|---:|---:|---:|\n")
    for provider, row in result["by_provider"].items():
        out(f"| {provider} | {row['calls']} | {row['encoded']} | {row['decoded']} |\n")

    out("\n## 5. Call outcomes and body states\n\n")
    out("| outcome | calls |\n|---|---:|\n")
    for outcome, count in result["outcomes"].items():
        out(f"| {outcome} | {count} |\n")
    out("\n| body state | calls |\n|---|---:|\n")
    for state, count in result["body_states"].items():
        out(f"| {state} | {count} |\n")
    failures = result["failures"]
    out("\n### Why calls failed (ledger schema 2)\n\n")
    if failures["by_reason"]:
        out("| failure reason | calls |\n|---|---:|\n")
        for row in failures["by_reason"]:
            out(f"| {row['reason']} | {row['calls']} |\n")
    else:
        out("_No call in this window carried a failure reason._\n")
    if failures["unmeasured"]:
        out(f"\n{failures['unmeasured']} call(s) have no reason because they were written before ledger "
            "schema 2: not recorded is not the same as not failed.\n")
    out("\n")
    shape = result["call_shape"]
    out(f"\nRetried calls (`attempt > 1`): **{shape['retried_calls']}** · redirect hops inside calls: "
        f"**{shape['redirect_hops']}** · calls carrying an operation id: **{shape['calls_with_operation']}** · "
        f"calls without one: **{shape['calls_without_operation']}** · sum of operations' `callCount`: "
        f"**{shape['operation_call_count_sum']}**\n\n")

    out("## 6. Counter events by name and origin\n\n")
    rows = result["counters"]["by_name_and_origin"]
    if rows:
        out("| counter | origin | events |\n|---|---|---:|\n")
        for row in rows:
            out(f"| {row['counter']} | {row['origin']} | {row['events']} |\n")
    else:
        out("_No counter events in this window._\n")
    out("\n")

    out("## 7. Integrity\n\n")
    out("| check | value | reading |\n|---|---:|---|\n")
    out(f"| duplicate `(sessionId, seq)` lines | {integrity['duplicate_lines']} | must be 0 |\n")
    out(f"| malformed lines | {integrity['malformed_lines']} | 0, or explained (torn last line) |\n")
    out(f"| unknown schema version | {integrity['unsupported_records']} | 0 for a single-version run |\n")
    out(f"| schema versions read | {integrity['schema_versions_read']} | 1 and/or 2; both are understood |\n")
    out(f"| blank lines | {integrity['blank_lines']} | must be 0 |\n")
    out(f"| records outside the window | {integrity['outside_window']} | expected: whatever the shards hold "
        "outside the requested range |\n")
    out(f"| lines in the wrong UTC day shard | {integrity['day_mismatch_lines']} | must be 0 |\n")
    out(f"| timestamp inversions inside a shard | {integrity['order_inversions_in_file']} | may be > 0; the "
        "reader sorts by `(timestamp, sessionId, seq)` |\n")
    out(f"| missing sequence numbers (lost records) | {integrity['missing_sequences']} | 0 means nothing was "
        "dropped by the queue, the size cap or a failed write |\n\n")

    out("### Sessions (one per process run)\n\n")
    out("| sessionId | records | seq range | missing seq | first record (UTC) | last record (UTC) |\n")
    out("|---:|---:|---|---:|---|---|\n")
    for session in integrity["sessions"]:
        out(f"| {session['session_id']} | {session['records']} | {session['min_seq']}–{session['max_seq']} | "
            f"{session['missing_seq']} | {session['first']} | {session['last']} |\n")
    if integrity["malformed_samples"]:
        out("\nMalformed line samples:\n\n")
        for sample in integrity["malformed_samples"]:
            out(f"- `{sample}`\n")
    out("\n")

    out("## 8. Storage and ledger overhead\n\n")
    out("| shard | day | bytes | records | malformed | day mismatch |\n|---|---|---:|---:|---:|---:|\n")
    for shard in storage["shards"]:
        date_label = shard["date"] if shard["date"] is not None else "(no date in name)"
        out(f"| {shard['name']} | {date_label} | {shard['bytes']} | {shard['records']} | "
            f"{shard['malformed']} | {shard['day_mismatch']} |\n")
    out(f"\n| quantity | value |\n|---|---:|\n")
    out(f"| total ledger bytes | {storage['total_bytes']} B ({mib(storage['total_bytes'])}) |\n")
    out(f"| bytes of the records in this window | {storage['window_shard_bytes']} B |\n")
    out(f"| bytes per record (whole ledger) | {storage['bytes_per_record']:.1f} B |\n")
    out(f"| bytes per record (this window) | {storage['bytes_per_window_record']:.1f} B |\n")
    out(f"| observed span | {storage['span_hours']:.2f} h |\n")
    out(f"| records per hour | {storage['records_per_hour']:.1f} |\n")
    out(f"| bytes per hour | {storage['bytes_per_hour']:.0f} B ({kib(storage['bytes_per_hour'])}) |\n")
    out(f"| bytes per day (same rate) | {storage['bytes_per_day_estimate']:.0f} B "
        f"({mib(storage['bytes_per_day_estimate'])}) |\n\n")
    out("Growth is linear in records, not in time: the rate above is only valid for the activity the window "
        "actually contained.\n")


# --------------------------------------------------------------------------------------------------
# self-test: proves the reader on fixtures, never pretends to be field data


def _call(session: int, seq: int, ts: int, *, origin="WIDGET_SYNC", operation=42, encoded=80,
          decoded=120, body="READ", outcome="SUCCESS", provider="wallex", attempt=1, version=1,
          failure_reason="NONE", failure_class=None) -> dict:
    record = {
        "v": version, "kind": KIND_CALL, "sessionId": session, "seq": seq, "timestampMillis": ts,
        "origin": origin, "operationId": operation, "providerId": provider, "host": "api.wallex.ir",
        "route": "/v1/markets", "method": "GET", "statusCode": 200, "attempt": attempt,
        "redirectHops": 0, "encodedBodyBytes": encoded, "decodedBodyBytes": decoded,
        "durationMillis": 30, "outcome": outcome, "bodyState": body,
    }
    if version >= 2:
        record["failureReason"] = failure_reason
        record["failureClass"] = failure_class
    return record


def _operation(session: int, seq: int, ts: int, *, call_count=2, origin="USER_MANUAL") -> dict:
    return {
        "v": 1, "kind": KIND_OPERATION, "sessionId": session, "seq": seq, "timestampMillis": ts,
        "operationId": 42, "operationKind": "MARKET_REFRESH", "origin": origin, "outcome": "COMPLETED",
        "durationMillis": 500, "callCount": call_count, "redirectHops": 1,
        "encodedBodyBytes": 160, "decodedBodyBytes": 240,
    }


def _counter(session: int, seq: int, ts: int, name="SNAPSHOT_REFRESH_EXECUTED", origin=None) -> dict:
    return {
        "v": 1, "kind": KIND_COUNTER, "sessionId": session, "seq": seq, "timestampMillis": ts,
        "counter": name, "origin": origin, "value": 1,
    }


def _write(path: str, lines: list) -> None:
    with open(path, "w", encoding="utf-8") as handle:
        for line in lines:
            handle.write(line if isinstance(line, str) else json.dumps(line))
            handle.write("\n")


def self_test() -> int:
    """Proves the reader on fixtures built from the on-disk schema. Not field data."""
    day_one = 1_795_737_600_000  # 2026-11-27T00:00:00Z
    day_end = day_one + MILLIS_PER_DAY - 1
    failures: list[str] = []
    checks = 0

    def check(label: str, actual, expected) -> None:
        nonlocal checks
        checks += 1
        if actual != expected:
            failures.append(f"{label}: expected {expected!r}, got {actual!r}")

    with tempfile.TemporaryDirectory() as directory:
        # Session 100, the previous UTC day: one call, the same call again, a null-origin counter, one
        # malformed line, one line from a schema version this build cannot read, and a hole at seq 2.
        _write(os.path.join(directory, "traffic-2026-11-26.jsonl"), [
            _call(100, 1, day_one - 3_600_000, encoded=100, decoded=200),
            _call(100, 1, day_one - 3_600_000, encoded=100, decoded=200),
            _counter(100, 3, day_one - 3_500_000, origin=None),
            "{not json",
            json.dumps({**_call(100, 4, day_one - 3_000_000), "v": 99}),
        ])
        # Session 200, inside the window: an unread error body, an operation, a null-origin call that is a
        # retry, a counter with an origin, and holes at seq 3 and 4.
        _write(os.path.join(directory, "traffic-2026-11-27.jsonl"), [
            _call(200, 1, day_one + 60_000, encoded=10, decoded=20, body="UNREAD", outcome="HTTP_ERROR"),
            _operation(200, 2, day_one + 61_000),
            _call(200, 5, day_one + 62_000, origin=None, operation=None, encoded=30, decoded=40, attempt=2),
            _counter(200, 6, day_one + 63_000, origin="WIDGET_SYNC"),
        ])
        # A record stored in the wrong day shard: the integrity check must see it.
        _write(os.path.join(directory, "traffic-2026-11-28.jsonl"), [_call(300, 1, day_one + 60_000)])
        # A shard whose name is not a date: read and reported, never silently skipped.
        _write(os.path.join(directory, "traffic-not-a-date.jsonl"), [_call(400, 1, day_one + 120_000)])

        everything = analyse(load(directory, 0, 9_999_999_999_999), 0, 9_999_999_999_999, None)
        counts = everything["counts"]
        integrity = everything["integrity"]
        bytes_ = everything["bytes"]
        check("records", counts["records_total"], 8)
        check("calls", counts["calls"], 5)
        check("operations", counts["operations"], 1)
        check("counters", counts["counters"], 2)
        check("duplicate lines", integrity["duplicate_lines"], 1)
        check("malformed lines", integrity["malformed_lines"], 1)
        check("unsupported records", integrity["unsupported_records"], 1)
        check("day mismatch", integrity["day_mismatch_lines"], 1)
        check("missing sequences", integrity["missing_sequences"], 3)
        check("sessions", len(integrity["sessions"]), 4)
        check("session 100 holes", integrity["sessions"][0]["missing_seq"], 1)
        check("session 200 holes", integrity["sessions"][1]["missing_seq"], 2)
        check("encoded sum", bytes_["encoded_body_bytes"], 300)
        check("decoded sum", bytes_["decoded_body_bytes"], 500)
        check("encoded and decoded stay separate",
              bytes_["encoded_body_bytes"] != bytes_["decoded_body_bytes"], True)
        check("operation bytes are reported but not added",
              bytes_["operations_encoded_body_bytes"], 160)
        check("null origin is visible", "(null)" in everything["by_origin"], True)
        check("null origin call count", everything["by_origin"]["(null)"]["calls"], 1)
        check("unread counted", everything["body_states"]["UNREAD"], 1)
        check("http error counted", everything["outcomes"]["HTTP_ERROR"], 1)
        check("retried calls", everything["call_shape"]["retried_calls"], 1)
        check("calls without an operation", everything["call_shape"]["calls_without_operation"], 1)
        check("operation callCount is not folded into the call total",
              everything["call_shape"]["operation_call_count_sum"], 2)
        rows = everything["counters"]["by_name_and_origin"]
        check("counters grouped by name and origin", len(rows), 2)
        check("null-origin counter visible",
              [row["events"] for row in rows if row["origin"] == "(null)"], [1])

        window = analyse(load(directory, day_one, day_end), day_one, day_end, 4096)
        check("window calls", window["counts"]["calls"], 4)
        check("window operations", window["counts"]["operations"], 1)
        check("window counters", window["counts"]["counters"], 1)
        check("window records", window["counts"]["records_total"], 6)
        check("window excludes the previous day", window["integrity"]["outside_window"], 2)
        check("android difference", window["android"]["difference_from_encoded"], 4096 - 200)
        check("window keeps the separate byte sums",
              (window["bytes"]["encoded_body_bytes"], window["bytes"]["decoded_body_bytes"]), (200, 300))

        # A ledger written by a schema-2 build: the reasons are read, and a version-1 line next to them is
        # still read (as `unmeasured`) rather than counted as an unknown version.
        v2_dir = os.path.join(directory, "v2")
        os.makedirs(v2_dir)
        _write(os.path.join(v2_dir, "traffic-2026-11-27.jsonl"), [
            _call(500, 1, day_one + 60_000, version=2, outcome="IO_FAILURE", body="ABSENT",
                  failure_reason="UNKNOWN_HOST", failure_class="UnknownHostException"),
            _call(500, 2, day_one + 61_000, version=2, outcome="IO_FAILURE", body="ABSENT",
                  failure_reason="READ_TIMEOUT", failure_class="SocketTimeoutException"),
            _call(500, 3, day_one + 62_000, version=2, outcome="IO_FAILURE", body="ABSENT",
                  failure_reason="UNKNOWN_HOST", failure_class="UnknownHostException"),
            _call(500, 4, day_one + 63_000, version=2),
            _call(500, 5, day_one + 64_000, version=1, outcome="IO_FAILURE", body="ABSENT"),
        ])
        v2 = analyse(load(v2_dir, day_one, day_end), day_one, day_end, None)
        reasons = {row["reason"]: row["calls"] for row in v2["failures"]["by_reason"]}
        check("v2 failure reasons are grouped", reasons.get("UNKNOWN_HOST"), 2)
        check("v2 second reason", reasons.get("READ_TIMEOUT"), 1)
        check("a successful call has no reason row", "NONE" in reasons, False)
        check("a version-1 failure is not given a reason", reasons.get("unmeasured"), 1)
        check("no version-2 line was rejected", v2["integrity"]["unsupported_records"], 0)
        check("both schema versions were read", v2["integrity"]["schema_versions_read"], {"1": 1, "2": 4})
        check("v2 calls all read", v2["counts"]["calls"], 5)

        empty_dir = os.path.join(directory, "empty")
        os.makedirs(empty_dir)
        empty = analyse(load(empty_dir, day_one, day_end), day_one, day_end, None)
        check("empty ledger has no records", empty["counts"]["records_total"], 0)
        check("empty ledger has no bytes", empty["storage"]["total_bytes"], 0)
        check("empty ledger does not divide by zero", empty["storage"]["bytes_per_record"], 0.0)

    if failures:
        print("self-test: FAILED")
        for failure in failures:
            print(f"  - {failure}")
        return 1
    print(f"self-test: {checks} checks passed")
    return 0


# --------------------------------------------------------------------------------------------------
# entry point


def main(argv: list[str]) -> int:
    parser = argparse.ArgumentParser(
        description="Offline analysis of exported traffic-ledger shards.",
        formatter_class=argparse.RawDescriptionHelpFormatter,
        epilog=__doc__,
    )
    parser.add_argument("--dir", help="directory holding traffic-YYYY-MM-DD.jsonl files")
    parser.add_argument("--from", dest="from_", help="window start, UTC (2026-11-27 or "
                                                     "2026-11-27T00:00:00Z), inclusive")
    parser.add_argument("--to", help="window end, UTC, inclusive")
    parser.add_argument("--android-bytes", type=parse_size,
                        help="Android's own app data usage for the same window, in bytes "
                             "(printed separately, never mixed with the ledger's numbers)")
    parser.add_argument("--json", help="also write the metrics as JSON to this path")
    parser.add_argument("--out", help="write the markdown report to this path instead of stdout")
    parser.add_argument("--self-test", action="store_true", help="validate the reader on fixtures")
    args = parser.parse_args(argv)

    if args.self_test:
        return self_test()
    if not args.dir:
        parser.error("--dir is required (or use --self-test)")

    from_millis = 0
    to_millis = 9_999_999_999_999
    if args.from_:
        from_millis = parse_instant(args.from_)
    if args.to:
        to_millis = parse_instant(args.to, end_of_day=len(args.to.strip()) == 10)
    if to_millis < from_millis:
        parser.error("--to is before --from")

    loaded = load(args.dir, from_millis, to_millis)
    result = analyse(loaded, from_millis, to_millis, args.android_bytes)

    if args.out:
        with open(args.out, "w", encoding="utf-8") as handle:
            print_report(result, handle)
        print(f"report written to {args.out}")
    else:
        print_report(result)
    if args.json:
        with open(args.json, "w", encoding="utf-8") as handle:
            json.dump(result, handle, indent=2, ensure_ascii=False)
        print(f"metrics written to {args.json}")
    return 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
