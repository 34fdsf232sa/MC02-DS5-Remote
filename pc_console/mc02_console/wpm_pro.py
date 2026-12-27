"""Optional host-side read-only WPM-PRO-V2 HTTP telemetry poller & STA auto-discovery."""

from __future__ import annotations

import asyncio
import json
import math
import socket
import time
import urllib.error
import urllib.parse
import urllib.request
from typing import Any, Callable, Dict, Optional, Sequence, Set, Tuple

WPM_FLOAT_FIELDS: Tuple[str, ...] = (
    "voltage_v",
    "current_a",
    "power_w",
    "energy_mwh",
    "charge_mah",
    "board_temp_c",
    "chip_temp_c",
)
WPM_FIELDS: Tuple[str, ...] = WPM_FLOAT_FIELDS
WPM_PROTECT_BITS: Tuple[Tuple[str, int], ...] = (
    ("otp", 1 << 0),
    ("ovp", 1 << 1),
    ("uvp", 1 << 2),
    ("ocp", 1 << 3),
)

# WPM-PRO-V2 AP gateway first (currently broadcasting ap_provision), then Pico 2 W SoftAP STA hosts
DEFAULT_WPM_DISCOVERY_HOSTS: Tuple[str, ...] = (
    "192.168.4.1",
    "192.168.4.100",
    "192.168.4.101",
    "192.168.4.102",
    "192.168.4.103",
    "192.168.4.104",
    "192.168.4.105",
    "192.168.4.106",
    "192.168.4.107",
)

MAX_WPM_RESPONSE_BYTES = 64 * 1024
MAX_WPM_TIMEOUT_S = 4.0
DEFAULT_WPM_POLL_TIMEOUT_S = 3.5
DEFAULT_WPM_DISCOVERY_TIMEOUT_S = 2.5
DEFAULT_WPM_DISCOVERY_CONCURRENCY = 2
WPM_OFFLINE_ERROR_THRESHOLD = 4
WPM_AUTO_REDISCOVER_THRESHOLD = 6

# Strictly bypass any system/environment HTTP proxy for local robot subnet requests
_NO_PROXY_OPENER = urllib.request.build_opener(urllib.request.ProxyHandler({}))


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


def _opt_int(val: Any) -> Optional[int]:
    if val is None or isinstance(val, bool):
        return None
    try:
        return int(val)
    except (TypeError, ValueError):
        return None


def _opt_str(val: Any) -> Optional[str]:
    if val is None:
        return None
    text = str(val).strip()
    return text or None


def _opt_bool(val: Any) -> Optional[bool]:
    if val is None:
        return None
    if isinstance(val, bool):
        return val
    if isinstance(val, (int, float)):
        return bool(val)
    if isinstance(val, str):
        low = val.strip().lower()
        if low in ("1", "true", "on", "yes"):
            return True
        if low in ("0", "false", "off", "no"):
            return False
    return None


def parse_wpm_payload(doc: Any) -> Optional[Dict[str, Any]]:
    """Extract normalized WPM-PRO-V2 /api/state telemetry fields from a JSON payload."""
    if not isinstance(doc, dict):
        return None
    src = doc
    for key in ("state", "data"):
        nested = doc.get(key)
        if isinstance(nested, dict):
            src = nested
            break

    has_core = any(k in src for k in WPM_FLOAT_FIELDS)
    if not has_core:
        return None

    sample: Dict[str, Any] = {k: _opt_float(src.get(k)) for k in WPM_FLOAT_FIELDS}
    if sample["power_w"] is None and sample["voltage_v"] is not None and sample["current_a"] is not None:
        sample["power_w"] = round(sample["voltage_v"] * sample["current_a"], 3)
    sample["current_abs_a"] = (
        round(abs(sample["current_a"]), 6) if sample["current_a"] is not None else None
    )

    sample["meter_time_ms"] = _opt_int(src.get("meter_time_ms"))
    sample["uptime_ms"] = _opt_int(src.get("uptime_ms"))
    sample["output_on"] = _opt_bool(src.get("output_on"))
    sample["protect_bypassed"] = _opt_bool(src.get("protect_bypassed"))

    wifi_raw = src.get("wifi") if isinstance(src.get("wifi"), dict) else (
        doc.get("wifi") if isinstance(doc.get("wifi"), dict) else None
    )
    wifi_mode: Any = wifi_raw.get("mode") if wifi_raw is not None else None
    if wifi_mode is None or (isinstance(wifi_mode, str) and not wifi_mode.strip()):
        wifi_mode = src.get("wifi_mode")
    if wifi_mode is None or (isinstance(wifi_mode, str) and not wifi_mode.strip()):
        wifi_mode = src.get("mode")
    if wifi_mode is None or (isinstance(wifi_mode, str) and not wifi_mode.strip()):
        wifi_mode = doc.get("wifi_mode")
    if wifi_mode is None or (isinstance(wifi_mode, str) and not wifi_mode.strip()):
        wifi_mode = doc.get("mode")
    sample["wifi_mode"] = _opt_str(wifi_mode)
    sample["wifi_state"] = _opt_int(wifi_raw.get("state")) if wifi_raw is not None else None
    sample["wifi_ip"] = _opt_str(wifi_raw.get("ip")) if wifi_raw is not None else None
    sample["wifi_ap_ssid"] = _opt_str(wifi_raw.get("ap_ssid")) if wifi_raw is not None else None
    sample["wifi_last_error"] = _opt_str(wifi_raw.get("last_error")) if wifi_raw is not None else None
    sample["wifi_boot_enabled"] = _opt_bool(wifi_raw.get("boot_enabled")) if wifi_raw is not None else None
    sample["wifi"] = (
        {
            "mode": sample["wifi_mode"],
            "state": sample["wifi_state"],
            "ip": sample["wifi_ip"],
            "ap_ssid": sample["wifi_ap_ssid"],
            "boot_enabled": sample["wifi_boot_enabled"],
            "last_error": sample["wifi_last_error"],
        }
        if wifi_raw is not None
        else None
    )

    protect_raw = src.get("protect")
    protect_dict: Dict[str, bool] = {}
    protect_mask = 0
    if isinstance(protect_raw, dict):
        for name, bit in WPM_PROTECT_BITS:
            flag = bool(_opt_bool(protect_raw.get(name)) or False)
            protect_dict[name] = flag
            if flag:
                protect_mask |= bit
    else:
        for name, bit in WPM_PROTECT_BITS:
            protect_dict[name] = False
    sample["protect"] = protect_dict
    sample["protect_mask"] = protect_mask
    sample["protect_tripped"] = protect_mask != 0
    return sample


def fetch_wpm_state_sync(url: str, timeout_s: float = DEFAULT_WPM_POLL_TIMEOUT_S) -> Dict[str, Any]:
    """Strictly read-only, zero-proxy HTTP GET to WPM-PRO /api/state (timeout <= 4.0s, identity encoding)."""
    safe_timeout = min(MAX_WPM_TIMEOUT_S, max(0.1, float(timeout_s)))
    req = urllib.request.Request(
        url,
        method="GET",
        headers={
            "Accept": "application/json",
            "Accept-Encoding": "identity",
            "Cache-Control": "no-cache",
        },
    )
    with _NO_PROXY_OPENER.open(req, timeout=safe_timeout) as resp:
        raw = resp.read(MAX_WPM_RESPONSE_BYTES)
    return json.loads(raw.decode("utf-8"))


def _detect_local_ips() -> Set[str]:
    """Best-effort local non-loopback IPv4 addresses without sending packets."""
    ips: Set[str] = set()
    try:
        with socket.socket(socket.AF_INET, socket.SOCK_DGRAM) as sock:
            sock.connect(("192.168.4.1", 80))
            local_ip = sock.getsockname()[0]
            if local_ip and not local_ip.startswith("127.") and local_ip != "0.0.0.0":
                ips.add(local_ip)
    except OSError:
        pass
    try:
        for info in socket.getaddrinfo(socket.gethostname(), None, socket.AF_INET):
            ip = info[4][0]
            if ip and not ip.startswith("127.") and ip != "0.0.0.0":
                ips.add(ip)
    except OSError:
        pass
    return ips


async def discover_wpm_pro(
    hosts: Sequence[str] = DEFAULT_WPM_DISCOVERY_HOSTS,
    timeout_s: float = DEFAULT_WPM_DISCOVERY_TIMEOUT_S,
    concurrency: int = DEFAULT_WPM_DISCOVERY_CONCURRENCY,
    skip_hosts: Optional[Sequence[str]] = None,
) -> Optional[Tuple[str, Dict[str, Any]]]:
    """Probe candidate Pico SoftAP hosts with bounded concurrency and early return."""
    loop = asyncio.get_running_loop()
    safe_timeout = min(MAX_WPM_TIMEOUT_S, max(0.1, float(timeout_s)))
    skip_set = (
        _detect_local_ips()
        if skip_hosts is None
        else {h.strip() for h in skip_hosts if h and h.strip()}
    )
    urls = []
    seen_urls: Set[str] = set()
    for h in hosts:
        if not (h or "").strip():
            continue
        u = normalize_wpm_url(h)
        parsed_u = urllib.parse.urlsplit(u)
        if parsed_u.hostname in skip_set or parsed_u.netloc in skip_set:
            continue
        if u not in seen_urls:
            seen_urls.add(u)
            urls.append(u)
    if not urls:
        return None

    worker_count = min(max(1, int(concurrency)), len(urls))
    next_idx = 0
    found_event = asyncio.Event()
    winner: Optional[Tuple[str, Dict[str, Any]]] = None

    async def _worker() -> None:
        nonlocal next_idx, winner
        while not found_event.is_set():
            if next_idx >= len(urls):
                return
            u = urls[next_idx]
            next_idx += 1
            try:
                doc = await loop.run_in_executor(None, fetch_wpm_state_sync, u, safe_timeout)
                parsed = parse_wpm_payload(doc)
                if parsed is not None and not found_event.is_set():
                    winner = (u, parsed)
                    found_event.set()
                    return
            except asyncio.CancelledError:
                raise
            except Exception:
                pass

    def _silence_task(fut: asyncio.Future) -> None:
        if not fut.cancelled():
            fut.exception()

    workers = {asyncio.create_task(_worker()) for _ in range(worker_count)}
    found_task = asyncio.create_task(found_event.wait())
    for t in workers | {found_task}:
        t.add_done_callback(_silence_task)

    try:
        active = set(workers)
        while active and not found_event.is_set():
            done, pending = await asyncio.wait(
                active | {found_task},
                return_when=asyncio.FIRST_COMPLETED,
            )
            if found_task in done or found_event.is_set():
                return winner
            active = {t for t in pending if t is not found_task}
        return winner
    finally:
        for t in workers | {found_task}:
            if not t.done():
                t.cancel()


class WpmProPoller:
    """Periodic read-only zero-proxy HTTP GET poller for WPM-PRO-V2 wireless power meters."""

    def __init__(self, on_update: Optional[Callable[[Dict[str, Any]], None]] = None) -> None:
        self._on_update = on_update
        self.enabled: bool = False
        self.discovering: bool = False
        self.url: str = ""
        self.poll_hz: float = 2.0
        self.timeout_s: float = DEFAULT_WPM_POLL_TIMEOUT_S
        self.connected: bool = False
        self.rx_count: int = 0
        self.error_count: int = 0
        self.consecutive_errors: int = 0
        self.last_error: str = ""
        self.last_ok_mono: Optional[float] = None
        self.sample: Optional[Dict[str, Any]] = None
        self.v_peak_v: Optional[float] = None
        self.v_min_v: Optional[float] = None
        self.i_peak_abs_a: Optional[float] = None
        self.sag_pct: Optional[float] = None
        self.max_sag_pct: Optional[float] = None
        self._auto_rediscover_hosts: Optional[Tuple[str, ...]] = None
        self._task: Optional[asyncio.Task] = None

    def _emit_update(self) -> None:
        if self._on_update is not None:
            try:
                self._on_update(self.status_dict())
            except Exception:
                pass

    def _update_sag(self, voltage_v: Optional[float]) -> None:
        if voltage_v is None or not math.isfinite(voltage_v) or voltage_v <= 0.5:
            return
        if self.v_peak_v is None or voltage_v > self.v_peak_v:
            self.v_peak_v = voltage_v
        if self.v_min_v is None or voltage_v < self.v_min_v:
            self.v_min_v = voltage_v
        if self.v_peak_v and self.v_peak_v > 0.5:
            self.sag_pct = round(max(0.0, (self.v_peak_v - voltage_v) * 100.0 / self.v_peak_v), 2)
            self.max_sag_pct = round(max(0.0, (self.v_peak_v - self.v_min_v) * 100.0 / self.v_peak_v), 2)

    def _update_current_peak(self, current_a: Optional[float]) -> None:
        if current_a is None or not math.isfinite(current_a):
            return
        mag = round(abs(float(current_a)), 3)
        if self.i_peak_abs_a is None or mag > self.i_peak_abs_a:
            self.i_peak_abs_a = mag

    def reset_sag_stats(self) -> None:
        cur_v = self.sample.get("voltage_v") if self.sample else None
        if isinstance(cur_v, (int, float)) and math.isfinite(cur_v) and cur_v > 0.5:
            self.v_peak_v = float(cur_v)
            self.v_min_v = float(cur_v)
            self.sag_pct = 0.0
            self.max_sag_pct = 0.0
        else:
            self.v_peak_v = None
            self.v_min_v = None
            self.sag_pct = None
            self.max_sag_pct = None
        cur_i = self.sample.get("current_a") if self.sample else None
        if isinstance(cur_i, (int, float)) and math.isfinite(cur_i):
            self.i_peak_abs_a = round(abs(float(cur_i)), 3)
        else:
            self.i_peak_abs_a = None
        self._emit_update()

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
            self.last_error = "請輸入 WPM-PRO 位址或使用自動掃描 (192.168.4.100..107)"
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
        self.consecutive_errors = 0
        self.last_error = ""
        self.v_peak_v = None
        self.v_min_v = None
        self.i_peak_abs_a = None
        self.sag_pct = None
        self.max_sag_pct = None
        self._auto_rediscover_hosts = None
        self._task = asyncio.create_task(self._poll_loop())
        self._emit_update()
        return True

    async def discover_and_start(
        self,
        hosts: Sequence[str] = DEFAULT_WPM_DISCOVERY_HOSTS,
        poll_hz: float = 2.0,
        timeout_s: float = DEFAULT_WPM_DISCOVERY_TIMEOUT_S,
    ) -> Optional[str]:
        self.discovering = True
        self.last_error = ""
        self._emit_update()
        try:
            found = await discover_wpm_pro(hosts=hosts, timeout_s=timeout_s)
        finally:
            self.discovering = False
        if found is None:
            self.last_error = "未在 192.168.4.1 / 192.168.4.100..107 找到 WPM-PRO (/api/state)"
            self._emit_update()
            return None
        url, sample = found
        self.sample = sample
        self._update_sag(sample.get("voltage_v"))
        self._update_current_peak(sample.get("current_a"))
        await self.start(url, poll_hz=poll_hz)
        # Preserve discovered initial sample and enable auto-rediscovery on prolonged outage
        self._auto_rediscover_hosts = tuple(hosts)
        self.sample = sample
        self.connected = True
        self.consecutive_errors = 0
        self.rx_count += 1
        self.last_ok_mono = time.monotonic()
        self._update_sag(sample.get("voltage_v"))
        self._update_current_peak(sample.get("current_a"))
        self._emit_update()
        return url

    async def stop(self) -> None:
        self.enabled = False
        self.connected = False
        self.consecutive_errors = 0
        self.discovering = False
        self._auto_rediscover_hosts = None
        if self._task is not None:
            self._task.cancel()
            try:
                await self._task
            except asyncio.CancelledError:
                pass
            self._task = None
        self._emit_update()

    def _fetch_once_sync(self, url: str) -> Dict[str, Any]:
        return fetch_wpm_state_sync(url, timeout_s=self.timeout_s)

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
                    self.consecutive_errors = 0
                    self.rx_count += 1
                    self.last_error = ""
                    self.last_ok_mono = time.monotonic()
                    self._update_sag(parsed.get("voltage_v"))
                    self._update_current_peak(parsed.get("current_a"))
                except asyncio.CancelledError:
                    raise
                except Exception as exc:
                    self.error_count += 1
                    self.consecutive_errors += 1
                    if self.consecutive_errors >= WPM_OFFLINE_ERROR_THRESHOLD:
                        self.connected = False
                    self.last_error = str(exc)
                    if (
                        self._auto_rediscover_hosts
                        and self.consecutive_errors >= WPM_AUTO_REDISCOVER_THRESHOLD
                        and self.consecutive_errors % WPM_AUTO_REDISCOVER_THRESHOLD == 0
                    ):
                        found = await discover_wpm_pro(
                            hosts=self._auto_rediscover_hosts,
                            timeout_s=DEFAULT_WPM_DISCOVERY_TIMEOUT_S,
                        )
                        if found is not None:
                            new_url, new_sample = found
                            self.url = new_url
                            self.sample = new_sample
                            self.connected = True
                            self.consecutive_errors = 0
                            self.rx_count += 1
                            self.last_error = ""
                            self.last_ok_mono = time.monotonic()
                            self._update_sag(new_sample.get("voltage_v"))
                            self._update_current_peak(new_sample.get("current_a"))
                self._emit_update()

                interval = 1.0 / max(0.5, self.poll_hz)
                elapsed = time.monotonic() - t0
                await asyncio.sleep(max(0.05, interval - elapsed))
        except asyncio.CancelledError:
            pass

    def status_dict(self) -> Dict[str, Any]:
        stale_threshold_s = max(6.0, self.timeout_s * 2.0)
        stale = (
            self.enabled
            and self.last_ok_mono is not None
            and (time.monotonic() - self.last_ok_mono) > stale_threshold_s
        )
        return {
            "enabled": self.enabled,
            "discovering": self.discovering,
            "url": self.url,
            "poll_hz": self.poll_hz,
            "timeout_s": self.timeout_s,
            "connected": self.connected,
            "stale": stale,
            "rx_count": self.rx_count,
            "error_count": self.error_count,
            "consecutive_errors": self.consecutive_errors,
            "last_error": self.last_error,
            "v_peak_v": self.v_peak_v,
            "v_min_v": self.v_min_v,
            "i_peak_abs_a": self.i_peak_abs_a,
            "sag_pct": self.sag_pct,
            "max_sag_pct": self.max_sag_pct,
            "sample": dict(self.sample) if self.sample is not None else None,
        }
