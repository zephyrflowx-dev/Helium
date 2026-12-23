#!/usr/bin/env python3
"""Validate Helium's training and validation JSONL datasets."""

from __future__ import annotations

import json
import sys
from collections import Counter
from pathlib import Path

ALLOWED_ACTIONS = {
    "call",
    "send_sms",
    "open_app",
    "set_alarm",
    "set_timer",
    "set_reminder",
    "flashlight",
    "volume",
    "brightness",
    "open_settings",
    "camera",
    "screenshot",
    "go_back",
    "go_home",
    "scroll",
    "tap_text",
    "youtube_search",
    "open_instagram",
    "read_notifications",
    "reply_notification",
    "weather",
    "briefing",
    "calculate",
    "save_note",
    "recall_notes",
}


def validate_file(path: Path) -> tuple[int, Counter[str], list[str]]:
    errors: list[str] = []
    counts: Counter[str] = Counter()
    total = 0

    with path.open("r", encoding="utf-8") as f:
        for line_no, raw in enumerate(f, start=1):
            raw = raw.strip()
            if not raw:
                continue
            total += 1
            try:
                obj = json.loads(raw)
            except json.JSONDecodeError as e:
                errors.append(f"{path.name}:{line_no}: invalid JSONL: {e}")
                continue

            messages = obj.get("messages")
            if not isinstance(messages, list) or len(messages) < 2:
                errors.append(f"{path.name}:{line_no}: 'messages' must be a list with >= 2 turns")
                continue

            if len(messages) > 2:
                counts["multi_turn"] += 1

            for idx, msg in enumerate(messages):
                role = msg.get("role")
                content = msg.get("content")
                if role == "system":
                    errors.append(f"{path.name}:{line_no}: system prompt not allowed")
                if role not in ("user", "assistant"):
                    errors.append(f"{path.name}:{line_no}: invalid role {role!r}")
                if not isinstance(content, str) or not content.strip():
                    errors.append(f"{path.name}:{line_no}: empty content at turn {idx}")

            last_assistant = messages[-1]
            if last_assistant.get("role") != "assistant":
                errors.append(f"{path.name}:{line_no}: last turn must be assistant")
                continue

            reply = last_assistant["content"].strip()
            if reply == "[ESCALATE]":
                counts["mode:escalate"] += 1
            elif reply.startswith("{"):
                try:
                    parsed = json.loads(reply)
                except json.JSONDecodeError as e:
                    errors.append(f"{path.name}:{line_no}: invalid JSON action: {e}")
                    continue
                action = parsed.get("action")
                if action not in ALLOWED_ACTIONS:
                    errors.append(f"{path.name}:{line_no}: disallowed action {action!r}")
                    continue
                if not isinstance(parsed.get("say"), str) or not parsed["say"].strip():
                    errors.append(f"{path.name}:{line_no}: missing 'say' in action {action!r}")
                    continue
                counts["mode:action"] += 1
                counts[f"action:{action}"] += 1
            else:
                counts["mode:chat"] += 1

    return total, counts, errors


def main() -> int:
    root = Path(__file__).resolve().parent.parent / "dataset"
    train_path = root / "helium_train.jsonl"
    val_path = root / "helium_val.jsonl"

    all_errors: list[str] = []
    for p in (train_path, val_path):
        if not p.exists():
            print(f"ERROR: Missing {p}", file=sys.stderr)
            return 1
        total, counts, errors = validate_file(p)
        all_errors.extend(errors)
        print(f"\n=== {p.name} ({total} examples) ===")
        print(f"  chat:       {counts['mode:chat']}")
        print(f"  action:     {counts['mode:action']}")
        print(f"  escalate:   {counts['mode:escalate']}")
        print(f"  multi_turn: {counts['multi_turn']}")
        missing = sorted(a for a in ALLOWED_ACTIONS if counts[f"action:{a}"] == 0)
        if missing:
            all_errors.append(f"{p.name}: missing actions: {missing}")
        else:
            print(f"  all {len(ALLOWED_ACTIONS)} actions covered!")

    if all_errors:
        print("\nValidation FAILED:", file=sys.stderr)
        for err in all_errors:
            print(f"  - {err}", file=sys.stderr)
        return 1

    print("\nValidation PASSED with 0 errors!")
    return 0


if __name__ == "__main__":
    raise SystemExit(main())
