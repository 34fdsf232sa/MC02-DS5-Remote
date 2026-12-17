"""Read-only 0x85 wireless serial CLI stream assembler, ANSI sanitizer, and FDCAN bus parser."""

from __future__ import annotations

import json
import re
import time
from collections import deque
from dataclasses import asdict, dataclass
from datetime import datetime
from typing import Any, Deque, Dict, List, Optional

from .protocol import TerminalChunk

_ANSI_RE = re.compile(r"\x1B(?:[@-Z\\-_]|\[[0-?]*[ -/]*[@-~]|\][^\x07]*(?:\x07|\x1B\\))")
_FDCAN_RE = re.compile(
    r"FDCAN([123]):.*?TEC=(\d+)\s+REC=(\d+)\s+LEC=(\d+)(?:\s+BO=(\d+)\s+EP=(\d+)\s+EW=(\d+))?"
)
_SECRET_RE = re.compile(
    r"(?i)(?:password|passwd|secret|token|密码|密碼|psk|authorization|credential|api[_ -]?key)"
)
_LEC_LABELS = (
    "無錯誤",
    "填充錯誤",
    "格式錯誤",
    "ACK 錯誤",
    "Bit1 錯誤",
    "Bit0 錯誤",
    "CRC 錯誤",
    "無新變化",
)
_RL_DUMP_KEYS = frozenset(
    {
        "profile",
        "profile_default_s",
        "standup_mode",
        "last_fault",
        "rl_fault",
        "stop_incomplete",
        "disable_tx_fails",
    }
)
_WARN_KEYWORDS = ("warn", "wait", "retry", "stale", "跳變", "不連續", "逾時", "timeout")
_FAULT_KEYWORDS = (
    "err",
    "fault",
    "fail",
    "失敗",
    "異常",
    "斷開",
    "bo=1",
    "ep=1",
    "ew=1",
    "lec=3",
    "ack 錯誤",
    "critical",
)


def strip_ansi(text: str) -> str:
    return _ANSI_RE.sub("", text)


def _now_hms_ms() -> str:
    return datetime.now().strftime("%H:%M:%S.%f")[:-3]


def _classify_level(text: str, default: str = "INFO") -> str:
    low = text.lower()
    if any(k in low for k in _FAULT_KEYWORDS):
        return "FAULT"
    if any(k in low for k in _WARN_KEYWORDS):
        return "WARN"
    return default


@dataclass
class ConsoleEvent:
    id: int
    ts: str
    epoch_ms: int
    source: str  # CLI | CAN | ACK | REQ | LINK | REC | SYS
    level: str   # INFO | WARN | FAULT
    text: str

    def to_dict(self) -> Dict[str, object]:
        return asdict(self)


class CliStreamProcessor:
    """Reassembles 0x85 57-byte chunks with seq gap tracking and FDCAN bus diagnostics."""

    MAX_LINE_BYTES = 2048
    MAX_EVENTS = 2000

    def __init__(self) -> None:
        self._partial = bytearray()
        self._skip_line = False
        self._cli_seq: Optional[int] = None
        self._next_event_id = 1
        self.seq_gaps = 0
        self.total_chunks = 0
        self.total_bytes = 0
        self.total_lines = 0
        self.filtered_secrets = 0
        self.buses: Dict[str, Dict[str, object]] = {}
        self.rl_dump: Optional[Dict[str, Any]] = None
        self.events: Deque[ConsoleEvent] = deque(maxlen=self.MAX_EVENTS)

    def reset(self, keep_events: bool = True) -> None:
        self._partial.clear()
        self._skip_line = False
        self._cli_seq = None
        self.buses.clear()
        self.rl_dump = None
        if not keep_events:
            self.events.clear()

    def add_event(self, source: str, text: str, level: Optional[str] = None) -> ConsoleEvent:
        clean = text.strip("\r\n")
        lvl = level or _classify_level(clean, "INFO")
        ev = ConsoleEvent(
            id=self._next_event_id,
            ts=_now_hms_ms(),
            epoch_ms=int(time.time() * 1000),
            source=source,
            level=lvl,
            text=clean,
        )
        self._next_event_id += 1
        self.events.append(ev)
        return ev

    def feed_chunk(self, chunk: TerminalChunk) -> List[ConsoleEvent]:
        emitted: List[ConsoleEvent] = []
        self.total_chunks += 1
        self.total_bytes += len(chunk.data)

        if self._cli_seq is not None and ((self._cli_seq + 1) % 256) != (chunk.seq & 0xFF):
            self.seq_gaps += 1
            emitted.append(
                self.add_event(
                    "SYS",
                    f"CLI 分片不連續 {self._cli_seq}→{chunk.seq}，略過殘行並重同步",
                    level="WARN",
                )
            )
            self._partial.clear()
            self._skip_line = True

        self._cli_seq = chunk.seq & 0xFF

        for b in chunk.data:
            if b in (10, 13):  # \n or \r
                if not self._skip_line and len(self._partial) > 0:
                    ev = self._consume_line(bytes(self._partial))
                    if ev is not None:
                        emitted.append(ev)
                self._partial.clear()
                self._skip_line = False
            elif not self._skip_line:
                if len(self._partial) >= self.MAX_LINE_BYTES:
                    self._skip_line = True
                    emitted.append(
                        self.add_event("SYS", "CLI 單行超過 2048 B，已忽略", level="WARN")
                    )
                else:
                    self._partial.append(b)
        return emitted

    def _consume_line(self, raw_line: bytes) -> Optional[ConsoleEvent]:
        decoded = raw_line.decode("utf-8", errors="replace")
        stripped = strip_ansi(decoded)
        cleaned = "".join(ch for ch in stripped if ord(ch) >= 32 or ch == "\t").strip()
        if not cleaned:
            return None
        if _SECRET_RE.search(cleaned):
            self.filtered_secrets += 1
            return None

        self.total_lines += 1
        m = _FDCAN_RE.search(cleaned)
        if m:
            bus_id = m.group(1)
            tec = int(m.group(2))
            rec = int(m.group(3))
            lec = int(m.group(4))
            bo = int(m.group(5)) if m.group(5) is not None else None
            ep = int(m.group(6)) if m.group(6) is not None else None
            ew = int(m.group(7)) if m.group(7) is not None else None
            lec_label = _LEC_LABELS[lec] if 0 <= lec < len(_LEC_LABELS) else f"未知({lec})"
            has_err = (
                (bo or 0) > 0
                or (ep or 0) > 0
                or (ew or 0) > 0
                or lec in (1, 2, 3, 4, 5, 6)
                or tec >= 96
                or rec >= 96
            )
            flags_str = (
                "BO/EP/EW 未上報"
                if bo is None
                else f"BO={bo} EP={ep} EW={ew}"
            )
            summary = f"{_now_hms_ms()[:8]} FDCAN{bus_id}  TEC={tec} REC={rec} LEC={lec} ({lec_label}) {flags_str}"
            self.buses[bus_id] = {
                "bus": f"FDCAN{bus_id}",
                "tec": tec,
                "rec": rec,
                "lec": lec,
                "lec_label": lec_label,
                "bo": bo,
                "ep": ep,
                "ew": ew,
                "warn": has_err,
                "updated_at": _now_hms_ms(),
                "summary": summary,
                "raw": cleaned,
            }
            return self.add_event("CAN", cleaned, level="WARN" if has_err else "INFO")

        dump = self._try_parse_rl_dump(cleaned)
        if dump is not None:
            self.rl_dump = dump
            stop_inc = bool(dump.get("stop_incomplete"))
            tx_fails = int(dump.get("disable_tx_fails") or 0)
            rl_f = int(dump.get("rl_fault") or 0)
            last_f = int(dump.get("last_fault") or 0)
            if stop_inc or tx_fails > 0 or rl_f != 0:
                lvl = "FAULT"
            elif last_f != 0:
                lvl = "WARN"
            else:
                lvl = "INFO"
            return self.add_event("DUMP", cleaned, level=lvl)

        return self.add_event("CLI", cleaned)

    @staticmethod
    def _try_parse_rl_dump(cleaned: str) -> Optional[Dict[str, Any]]:
        lbrace = cleaned.find("{")
        rbrace = cleaned.rfind("}")
        if lbrace < 0 or rbrace <= lbrace:
            return None
        try:
            obj = json.loads(cleaned[lbrace : rbrace + 1])
        except (json.JSONDecodeError, ValueError):
            return None
        if not isinstance(obj, dict):
            return None
        matched = len(_RL_DUMP_KEYS.intersection(obj.keys()))
        if matched < 2 and not ("profile" in obj and "standup_mode" in obj):
            return None
        return {
            "profile": obj.get("profile"),
            "profile_default_s": obj.get("profile_default_s"),
            "standup_mode": obj.get("standup_mode"),
            "last_fault": obj.get("last_fault"),
            "rl_fault": obj.get("rl_fault"),
            "stop_incomplete": bool(obj.get("stop_incomplete", False)),
            "disable_tx_fails": obj.get("disable_tx_fails", 0),
            "updated_at": _now_hms_ms(),
            "raw": obj,
        }

    def snapshot_rl_dump(self) -> Optional[Dict[str, Any]]:
        return dict(self.rl_dump) if self.rl_dump is not None else None

    def snapshot_buses(self) -> List[Dict[str, object]]:
        return [self.buses[k] for k in sorted(self.buses.keys())]

    def recent_events(self, limit: int = 300) -> List[Dict[str, object]]:
        if limit <= 0:
            return []
        items = list(self.events)[-limit:]
        return [e.to_dict() for e in items]

    def export_text(self) -> str:
        lines = [f"{ev.ts} [{ev.level:<5s}] [{ev.source:<4s}] {ev.text}" for ev in self.events]
        return "\n".join(lines) + ("\n" if lines else "")
