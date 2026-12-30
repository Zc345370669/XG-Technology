"""Decode an XG Storage recovery journal without touching the save."""
import argparse
import base64
import binascii
import json
import sys
import re
import uuid
from pathlib import Path

LIMIT = 64 * 1024 * 1024
OUTCOMES = {"APPLIED", "ROLLED_BACK", "UNCERTAIN"}


def decode(value):
    return base64.b64decode(value, validate=True).decode("utf-8")


def crc_table():
    table = []
    for i in range(256):
        for _ in range(8):
            i = (i >> 1) ^ (0x82F63B78 if i & 1 else 0)
        table.append(i)
    return table


TABLE = crc_table()


def crc32c(crc, data):
    crc ^= 0xffffffff
    for b in data:
        crc = (crc >> 8) ^ TABLE[(crc ^ b) & 255]
    return crc ^ 0xffffffff


def read_journal(path):
    with path.open("rb") as stream:
        raw = stream.read(LIMIT + 1)
    if len(raw) > LIMIT:
        raise ValueError("Journal exceeds the 64 MiB format limit")
    lines = raw.splitlines()
    if len(lines) < 3 or lines[0] not in {b"XG Storage v1", b"XG Storage v2", b"XG Storage v3", b"XG Storage v4"}:
        raise ValueError("Unrecognized or incomplete XG Storage header")

    transactions = {}
    errors = []
    checksums = {}
    v4 = lines[0] == b"XG Storage v4"
    checked = v4 or lines[0] == b"XG Storage v3"
    for number, line in enumerate(lines[3:], 4):
        try:
            if number == len(lines) and not raw.endswith(b"\n"):
                raise ValueError("Incomplete final record")
            phase, value, *fields = line.decode("ascii").split()
            identity = str(uuid.UUID(value))
            if checked:
                if phase in OUTCOMES or v4 and phase == "READY":
                    if len(fields) != 1 or int(fields[0]) != checksums[identity]:
                        raise ValueError("CRC32C mismatch")
                    fields.clear()
                else:
                    checksums[identity] = crc32c(checksums.get(identity, 0), line+b"\n")
            if phase == "PREPARED" and len(fields) == 1 and identity not in transactions:
                transactions[identity] = {
                    "operation": decode(fields[0]), "slots": [], "phase": phase
                }
                continue
            transaction = transactions[identity]
            current = transaction["phase"]
            if phase == "SLOT" and len(fields) == 4 and current == "PREPARED":
                location, slot, before, after = fields
                transaction["slots"].append({
                    "location": decode(location), "index": int(slot),
                    "before_snbt": decode(before), "after_snbt": decode(after),
                })
            elif not fields and (
                phase == "READY" and current == "PREPARED"
                or phase in OUTCOMES and current == "READY"
            ):
                transaction["phase"] = phase
            else:
                raise ValueError("Unrecognized or misplaced record")
        except (ValueError, UnicodeError, KeyError, binascii.Error) as error:
            errors.append({"line": number, "error": str(error)})
    return {
        "format": lines[0].decode("ascii"),
        "opened": lines[1].decode("utf-8", errors="replace"),
        ("session" if checked else "first_operation"): lines[2].decode("utf-8", errors="replace"),
        "note": "Journal phases describe process results. Inspect the actual save before reconciliation.",
        "transactions": transactions,
        "errors": errors,
    }


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("journal", type=Path)
    arguments = parser.parse_args()
    try:
        path = arguments.journal
        result = read_journal(path)
        seen = set(result["transactions"])
        result["segments"] = []
        name = path.name
        archived = re.fullmatch(r"(.*)\.(?:closed|isolated|reconciled|reviewed)-[a-f0-9-]{36}", name)
        prefix = name + ("-" + archived.group(1) if archived else "")
        for i, segment in enumerate(sorted(path.parent.glob(prefix+".part-*")),1):
            part = read_journal(segment)
            if segment.name != prefix + f".part-{i:08d}" or not part.get("session") or part["session"] != result.get("session"):
                result["errors"].append({"segment": segment.name, "error": "Sequence or session mismatch"})
            if seen.intersection(part["transactions"]):
                result["errors"].append({"segment": segment.name, "error": "Duplicate transaction"})
            seen.update(part["transactions"])
            result["errors"].extend(part["errors"])
            result["segments"].append(part)
        phases = {}
        for group in [result, *result["segments"]]:
            for tx in group["transactions"].values():
                phases[tx["phase"]] = phases.get(tx["phase"], 0) + 1
        result["phase_counts"] = phases
        result["manual_review"] = bool(result["errors"]) or bool(set(phases) & {"READY", "APPLIED", "UNCERTAIN"}) or "session" not in result
    except (OSError, ValueError) as error:
        print(error, file=sys.stderr)
        return 2
    print(json.dumps(result, ensure_ascii=False, indent=2))
    return 1 if result["errors"] else 0


if __name__ == "__main__":
    raise SystemExit(main())
