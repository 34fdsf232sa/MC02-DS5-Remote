"""Optional host-side read-only WPM-PRO HTTP telemetry poller (`GET /api/state`)."""

from __future__ import annotations

import asyncio
import json
import math
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Callable, Dict, Optional, Tuple

WPM_FIELDS: Tuple[str, ...] = (
    "voltage_v",
    "current_a",
    "power_w",
    "energy_mwh",
    "charge_mah",
    "board_temp_c",
    "chip_temp_c",
)

MAX_WPM_RESPONSE_BYTES = 64 * 1024


def normalize_wpm_url(raw_url: str) -> str:
    """Validate and normalize a user-supplied WPM-PRO HTTP endpoint URL."""
    text = (raw_url or "").strip()
    if not text:
        return ""
    if "://" not in text:
        text = "http://" + text
    parsed = urllib.parse.urlsplit(text)
    scheme = parsed.scheme.lower()
    if scheme not in ("http", "https"):
        raise ValueError(f"Unsupported WPM-PRO URL scheme: {parsed.scheme}")
    if not parsed.netloc:
        raise ValueError("Missing host in WPM-PRO URL")
    path = parsed.path or ""
    if not path or path == "/":
        path = "/api/state"
    elif not path.endswith("/api/state"):
        path = path.rstrip("/") + "/api/state"
    return urllib.parse.urlunsplit((scheme, parsed.netloc, path, parsed.query, ""))


def _opt_float(val: Any) -> Optional[float]:
    if val is None or isinstance(val, bool):
        return None
    try:
        f = float(val)
    except (TypeError, ValueError):
        return None
    return f if math.isfinite(f) else None


def parse_wpm_payload(doc: Any) -> Optional[Dict[str, Optional[float]]]:
    """Extract normalized WPM-PRO telemetry fields from a JSON payload."""
    if not isinstance(doc, dict):
        return None
    src = doc
    for key in ("state", "data"):
        nested = doc.get(key)
        if isinstance(nested, dict):
            src = nested
            break

    if not any(k in src for k in WPM_FIELDS):
        return None

    sample: Dict[str, Optional[float]] = {k: _opt_float(src.get(k)) for k in WPM_FIELDS}
    if sample["power_w"] is None and sample["voltage_v"] is not None and sample["current_a"] is not None:
        sample["power_w"] = round(sample["voltage_v"] * sample["current_a"], 3)
    return sample


class WpmProPoller:
    """Periodic read-only HTTP GET poller for external WPM-PRO wireless power meters."""

    def __init__(self, on_update: Optional[Callable[[Dict[str, Any]], None]] = None) -> None:
        self._on_update = on_update
        self.enabled: bool = False
        self.url: str = ""
        self.poll_hz: float = 2.0
        self.timeout_s: float = 1.5
        self.connected: bool = False
        self.rx_count: int = 0
        self.error_count: int = 0
        self.last_error: str = ""
        self.last_ok_mono: Optional[float] = None
        self.sample: Optional[Dict[str, Optional[float]]] = None
        self._task: Optional[asyncio.Task] = None

    def _emit_update(self) -> None:
        if self._on_update is not None:
            try:
                self._on_update(self.status_dict())
            except Exception:
                pass

    async def start(self, url: str, poll_hz: float = 2.0) -> bool:
        await self.stop()
        try:
            normalized = normalize_wpm_url(url)
        except ValueError as exc:
            self.enabled = False
            self.connected = False
            self.last_error = str(exc)
            self._emit_update()
            return False

        if not normalized:
            self.url = ""
            self.last_error = "請輸入 WPM-PRO 位址 (例如 http://192.168.4.50:8080/api/state)"
            self._emit_update()
            return False

        self.url = normalized
        try:
            hz_val = float(poll_hz)
        except (TypeError, ValueError):
            hz_val = 2.0
        if not math.isfinite(hz_val):
            hz_val = 2.0
        self.poll_hz = max(0.5, min(10.0, hz_val))
        self.enabled = True
        self.connected = False
        self.last_error = ""
        self._task = asyncio.create_task(self._poll_loop())
        self._emit_update()
        return True

    async def stop(self) -> None:
        self.enabled = False
        self.connected = False
        if self._task is not None:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            self._task = None
        self._emit_update()

    def _fetch_once_sync(self, url: str) -> Dict[str, Any]:
        req = urllib.request.Request(
            url,
            method="GET",
            headers={"Accept": "application/json", "Cache-Control": "no-cache"},
        )
        with urllib.request.urlopen(req, timeout=self.timeout_s) as resp:
            raw = resp.read(MAX_WPM_RESPONSE_BYTES)
        return json.loads(raw.decode("utf-8"))

    async def _poll_loop(self) -> None:
        loop = asyncio.get_running_loop()
        try:
            while self.enabled:
                t0 = time.monotonic()
                try:
                    doc = await loop.run_in_executor(None, self._fetch_once_sync, self.url)
                    parsed = parse_wpm_payload(doc)
                    if parsed is None:
                        raise ValueError("JSON 回應缺少 WPM-PRO 電壓/電流/功率欄位")
                    self.sample = parsed
                    self.connected = True
                    self.rx_count += 1
                    self.last_error = ""
                    self.last_ok_mono = time.monotonic()
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    self.connected = False
                    self.error_count += 1
                    self.last_error = str(exc)
                self._emit_update()

                interval = 1.0 / max(0.5, self.poll_hz)
                elapsed = time.monotonic() - t0
                await asyncio.sleep(max(0.05, interval - elapsed))
        except asyncio.CancelledError:
            pass

    def status_dict(self) -> Dict[str, Any]:
        stale = (
            self.enabled
            and self.last_ok_mono is not None
            and (time.monotonic() - self.last_ok_mono) > 3.0
        )
        return {
            "enabled": self.enabled,
            "url": self.url,
            "poll_hz": self.poll_hz,
            "connected": self.connected,
            "stale": stale,
            "rx_count": self.rx_count,
            "error_count": self.error_count,
            "last_error": self.last_error,
            "sample": dict(self.sample) if self.sample is not None else None,
        }
