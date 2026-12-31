"""Zero-dependency single-port asyncio HTTP + RFC-6455 WebSocket server."""

from __future__ import annotations

import asyncio
import base64
import hashlib
import json
import mimetypes
import re
import struct
from dataclasses import dataclass
from pathlib import Path
from typing import Any, Awaitable, Callable, Dict, Optional, Set, Tuple
from urllib.parse import quote, unquote

_WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11"
_MAX_HTTP_HEADER_BYTES = 65536
_MAX_HTTP_BODY_BYTES = 4 * 1024 * 1024
_MAX_WS_PAYLOAD_BYTES = 2 * 1024 * 1024

_MIME_OVERRIDES = {
    ".html": "text/html; charset=utf-8",
    ".css": "text/css; charset=utf-8",
    ".js": "application/javascript; charset=utf-8",
    ".json": "application/json; charset=utf-8",
    ".svg": "image/svg+xml",
    ".mesh": "application/octet-stream",
    ".csv": "text/csv; charset=utf-8",
    ".log": "text/plain; charset=utf-8",
    ".txt": "text/plain; charset=utf-8",
}


_ASCII_FALLBACK_RE = re.compile(r"[^A-Za-z0-9._-]+")
_ASCII_UNDERSCORE_RE = re.compile(r"_+")


def build_content_disposition(filename: str) -> str:
    """Build pure-ASCII RFC 5987 Content-Disposition preserving UTF-8/Chinese filenames."""
    p = Path(filename)
    stem_ascii = _ASCII_FALLBACK_RE.sub("_", p.stem)
    stem_ascii = _ASCII_UNDERSCORE_RE.sub("_", stem_ascii).strip("._")
    if not stem_ascii:
        stem_ascii = "recording"
    ext_ascii = p.suffix.encode("ascii", errors="ignore").decode("ascii")
    ascii_fallback = f"{stem_ascii}{ext_ascii}"
    utf8_encoded = quote(filename, safe="!#$&+-.^_`|~")
    return f'attachment; filename="{ascii_fallback}"; filename*=UTF-8\'\'{utf8_encoded}'


def encode_ws_frame(payload: bytes, opcode: int = 0x1) -> bytes:
    """Encodes an unmasked server->client RFC-6455 WebSocket frame."""
    header = bytearray([0x80 | (opcode & 0x0F)])
    n = len(payload)
    if n < 126:
        header.append(n)
    elif n <= 0xFFFF:
        header.append(126)
        header.extend(struct.pack(">H", n))
    else:
        header.append(127)
        header.extend(struct.pack(">Q", n))
    return bytes(header) + payload


@dataclass
class HttpRequest:
    method: str
    path: str
    query: str
    headers: Dict[str, str]
    body: bytes
    raw_path: str = ""


@dataclass
class HttpResponse:
    status: int = 200
    reason: str = "OK"
    content_type: str = "application/json; charset=utf-8"
    body: bytes = b""
    file_path: Optional[Path] = None
    headers: Optional[Dict[str, str]] = None


class WebSocketClient:
    """Represents a single connected browser WebSocket client with bounded outbound queue."""

    def __init__(self, writer: asyncio.StreamWriter, peer: str) -> None:
        self.writer = writer
        self.peer = peer
        self.closed = False
        self._queue: asyncio.Queue[Tuple[bool, bytes]] = asyncio.Queue(maxsize=96)
        self._writer_task: Optional[asyncio.Task] = None

    def start_writer(self) -> None:
        if self._writer_task is None:
            self._writer_task = asyncio.create_task(self._drain_loop())

    def send_text(self, text: str, droppable: bool = False) -> None:
        if self.closed:
            return
        frame = encode_ws_frame(text.encode("utf-8"), opcode=0x1)
        if self._queue.full():
            if droppable:
                return
            try:
                self._queue.get_nowait()
            except asyncio.QueueEmpty:
                pass
        try:
            self._queue.put_nowait((droppable, frame))
        except asyncio.QueueFull:
            pass

    def send_pong(self, data: bytes) -> None:
        if self.closed:
            return
        frame = encode_ws_frame(data[:125], opcode=0xA)
        try:
            if self._queue.full():
                self._queue.get_nowait()
            self._queue.put_nowait((False, frame))
        except Exception:
            pass

    async def _drain_loop(self) -> None:
        try:
            while not self.closed:
                _, frame = await self._queue.get()
                if self.closed:
                    break
                self.writer.write(frame)
                if self._queue.empty():
                    await self.writer.drain()
        except (OSError, asyncio.CancelledError):
            pass
        finally:
            self.closed = True

    async def close(self) -> None:
        if self.closed:
            return
        self.closed = True
        try:
            self.writer.write(encode_ws_frame(b"", opcode=0x8))
            await asyncio.wait_for(self.writer.drain(), timeout=0.5)
        except Exception:
            pass
        if self._writer_task is not None:
            self._writer_task.cancel()
            try:
                await self._writer_task
            except asyncio.CancelledError:
                pass
            self._writer_task = None
        try:
            self.writer.close()
            await self.writer.wait_closed()
        except Exception:
            pass


ApiHandler = Callable[[HttpRequest], Awaitable[Optional[HttpResponse]]]
WsConnectHandler = Callable[[WebSocketClient], Awaitable[None]]
WsMessageHandler = Callable[[WebSocketClient, str], Awaitable[None]]
WsDisconnectHandler = Callable[[WebSocketClient], Awaitable[None]]


class HttpWsServer:
    """Single-port HTTP static + REST API + RFC-6455 WebSocket server."""

    def __init__(
        self,
        web_dir: Path,
        assets_dir: Optional[Path],
        api_handler: ApiHandler,
        on_ws_connect: WsConnectHandler,
        on_ws_message: WsMessageHandler,
        on_ws_disconnect: WsDisconnectHandler,
    ) -> None:
        self.web_dir = web_dir.resolve()
        self.assets_dir = assets_dir.resolve() if assets_dir and assets_dir.is_dir() else None
        self._api_handler = api_handler
        self._on_ws_connect = on_ws_connect
        self._on_ws_message = on_ws_message
        self._on_ws_disconnect = on_ws_disconnect
        self._server: Optional[asyncio.AbstractServer] = None
        self._clients: Set[WebSocketClient] = set()
        self.host = "127.0.0.1"
        self.port = 0

    @property
    def client_count(self) -> int:
        return len(self._clients)

    async def start(self, host: str, port: int) -> Tuple[str, int]:
        self._server = await asyncio.start_server(self._handle_conn, host, port)
        sockets = self._server.sockets
        if sockets:
            addr = sockets[0].getsockname()
            self.host = addr[0]
            self.port = int(addr[1])
        else:
            self.host = host
            self.port = port
        return self.host, self.port

    async def stop(self) -> None:
        for client in list(self._clients):
            await client.close()
        self._clients.clear()
        if self._server is not None:
            self._server.close()
            try:
                await self._server.wait_closed()
            except Exception:
                pass
            self._server = None

    def broadcast_json(self, payload_obj: Dict[str, Any], droppable: bool = False) -> None:
        if not self._clients:
            return
        text = json.dumps(payload_obj, ensure_ascii=False, separators=(",", ":"))
        for client in list(self._clients):
            if client.closed:
                self._clients.discard(client)
                continue
            client.send_text(text, droppable=droppable)

    async def _handle_conn(
        self, reader: asyncio.StreamReader, writer: asyncio.StreamWriter
    ) -> None:
        peer = str(writer.get_extra_info("peername"))
        try:
            raw_hdr = await asyncio.wait_for(
                reader.readuntil(b"\r\n\r\n"), timeout=10.0
            )
        except Exception:
            try:
                writer.close()
            except Exception:
                pass
            return

        if len(raw_hdr) > _MAX_HTTP_HEADER_BYTES:
            await self._send_simple(writer, 431, "Request Header Fields Too Large", b"Header too large")
            return

        lines = raw_hdr[:-4].decode("latin-1", errors="replace").split("\r\n")
        if not lines or len(lines[0].split()) < 2:
            await self._send_simple(writer, 400, "Bad Request", b"Malformed request line")
            return

        parts = lines[0].split()
        method = parts[0].upper()
        raw_target = parts[1]
        if "?" in raw_target:
            raw_path, query = raw_target.split("?", 1)
        else:
            raw_path, query = raw_target, ""
        path = unquote(raw_path)

        headers: Dict[str, str] = {}
        for hline in lines[1:]:
            if ":" in hline:
                k, v = hline.split(":", 1)
                headers[k.strip().lower()] = v.strip()

        if (
            method == "GET"
            and path == "/ws"
            and "websocket" in headers.get("upgrade", "").lower()
            and "sec-websocket-key" in headers
        ):
            await self._serve_websocket(reader, writer, headers["sec-websocket-key"], peer)
            return

        content_len = 0
        if "content-length" in headers:
            try:
                content_len = max(0, int(headers["content-length"]))
            except ValueError:
                await self._send_simple(writer, 400, "Bad Request", b"Invalid Content-Length")
                return
        if content_len > _MAX_HTTP_BODY_BYTES:
            await self._send_simple(writer, 413, "Payload Too Large", b"Body too large")
            return

        body = b""
        if content_len > 0:
            try:
                body = await asyncio.wait_for(reader.readexactly(content_len), timeout=15.0)
            except Exception:
                try:
                    writer.close()
                except Exception:
                    pass
                return

        req = HttpRequest(method=method, path=path, query=query, headers=headers, body=body, raw_path=raw_path)
        resp = await self._route_http(req)
        await self._send_http_response(writer, resp, head_only=(method == "HEAD"))

    async def _route_http(self, req: HttpRequest) -> HttpResponse:
        if req.method == "OPTIONS":
            return HttpResponse(
                status=204,
                reason="No Content",
                content_type="text/plain",
                headers={
                    "Access-Control-Allow-Origin": "*",
                    "Access-Control-Allow-Methods": "GET, POST, DELETE, OPTIONS",
                    "Access-Control-Allow-Headers": "Content-Type",
                },
            )

        if req.path.startswith("/api/"):
            api_resp = await self._api_handler(req)
            if api_resp is not None:
                return api_resp
            return HttpResponse(
                status=404,
                reason="Not Found",
                body=json.dumps({"error": "Not found"}).encode("utf-8"),
            )

        if req.method not in ("GET", "HEAD"):
            return HttpResponse(status=405, reason="Method Not Allowed", body=b"Method Not Allowed")

        if req.path.startswith("/assets/chassis/"):
            if self.assets_dir is None:
                return HttpResponse(status=404, reason="Not Found", body=b"CAD assets unavailable")
            rel = req.path[len("/assets/chassis/") :].lstrip("/")
            return self._resolve_static_file(self.assets_dir, rel, cache_immutable=True)

        rel = "index.html" if req.path in ("", "/") else req.path.lstrip("/")
        return self._resolve_static_file(self.web_dir, rel, cache_immutable=False)

    def _resolve_static_file(
        self, base_dir: Path, rel_path: str, cache_immutable: bool
    ) -> HttpResponse:
        candidate = (base_dir / rel_path).resolve()
        try:
            candidate.relative_to(base_dir)
        except ValueError:
            return HttpResponse(status=403, reason="Forbidden", body=b"Forbidden")
        if not candidate.is_file():
            return HttpResponse(status=404, reason="Not Found", body=b"Not Found")

        suffix = candidate.suffix.lower()
        ctype = _MIME_OVERRIDES.get(
            suffix, mimetypes.guess_type(str(candidate))[0] or "application/octet-stream"
        )
        hdrs = {
            "Cache-Control": "public, max-age=3600" if cache_immutable else "no-store, max-age=0",
            "X-Content-Type-Options": "nosniff",
        }
        return HttpResponse(status=200, reason="OK", content_type=ctype, file_path=candidate, headers=hdrs)

    async def _send_simple(
        self, writer: asyncio.StreamWriter, status: int, reason: str, body: bytes
    ) -> None:
        await self._send_http_response(
            writer,
            HttpResponse(status=status, reason=reason, content_type="text/plain; charset=utf-8", body=body),
        )

    async def _send_http_response(
        self, writer: asyncio.StreamWriter, resp: HttpResponse, head_only: bool = False
    ) -> None:
        try:
            size = resp.file_path.stat().st_size if resp.file_path else len(resp.body)
            hdrs: Dict[str, str] = {
                "Content-Type": resp.content_type,
                "Content-Length": str(size),
                "Connection": "close",
                "Cache-Control": "no-store, max-age=0",
            }
            if resp.headers:
                hdrs.update(resp.headers)

            head = [f"HTTP/1.1 {resp.status} {resp.reason}"]
            for k, v in hdrs.items():
                head.append(f"{k}: {v}")
            head.append("")
            head.append("")
            writer.write("\r\n".join(head).encode("latin-1"))

            if not head_only:
                if resp.file_path is not None:
                    with open(resp.file_path, "rb") as fp:
                        while True:
                            chunk = fp.read(65536)
                            if not chunk:
                                break
                            writer.write(chunk)
                            await writer.drain()
                elif resp.body:
                    writer.write(resp.body)
            await writer.drain()
        except Exception:
            pass
        finally:
            try:
                writer.close()
                await writer.wait_closed()
            except Exception:
                pass

    async def _serve_websocket(
        self,
        reader: asyncio.StreamReader,
        writer: asyncio.StreamWriter,
        ws_key: str,
        peer: str,
    ) -> None:
        accept = base64.b64encode(
            hashlib.sha1((ws_key + _WS_GUID).encode("ascii")).digest()
        ).decode("ascii")
        handshake = (
            "HTTP/1.1 101 Switching Protocols\r\n"
            "Upgrade: websocket\r\n"
            "Connection: Upgrade\r\n"
            f"Sec-WebSocket-Accept: {accept}\r\n"
            "\r\n"
        ).encode("ascii")
        writer.write(handshake)
        await writer.drain()

        client = WebSocketClient(writer, peer)
        self._clients.add(client)
        client.start_writer()
        try:
            await self._on_ws_connect(client)
            frag_opcode: Optional[int] = None
            frag_buf = bytearray()

            while not client.closed:
                hdr = await reader.readexactly(2)
                b0, b1 = hdr[0], hdr[1]
                fin = (b0 & 0x80) != 0
                opcode = b0 & 0x0F
                masked = (b1 & 0x80) != 0
                length = b1 & 0x7F

                if length == 126:
                    length = struct.unpack(">H", await reader.readexactly(2))[0]
                elif length == 127:
                    length = struct.unpack(">Q", await reader.readexactly(8))[0]

                if length > _MAX_WS_PAYLOAD_BYTES:
                    break

                mask_key = await reader.readexactly(4) if masked else b""
                raw_payload = await reader.readexactly(length) if length > 0 else b""
                if masked and length > 0:
                    payload = bytes(raw_payload[i] ^ mask_key[i & 3] for i in range(length))
                else:
                    payload = raw_payload

                if opcode == 0x8:  # Close
                    break
                if opcode == 0x9:  # Ping
                    client.send_pong(payload)
                    continue
                if opcode == 0xA:  # Pong
                    continue

                if opcode in (0x1, 0x2):
                    if fin:
                        if opcode == 0x1:
                            await self._on_ws_message(client, payload.decode("utf-8", errors="replace"))
                    else:
                        frag_opcode = opcode
                        frag_buf = bytearray(payload)
                elif opcode == 0x0 and frag_opcode is not None:
                    frag_buf.extend(payload)
                    if len(frag_buf) > _MAX_WS_PAYLOAD_BYTES:
                        break
                    if fin:
                        if frag_opcode == 0x1:
                            await self._on_ws_message(
                                client, bytes(frag_buf).decode("utf-8", errors="replace")
                            )
                        frag_opcode = None
                        frag_buf.clear()
        except (asyncio.IncompleteReadError, OSError, asyncio.CancelledError):
            pass
        finally:
            self._clients.discard(client)
            await client.close()
            try:
                await self._on_ws_disconnect(client)
            except Exception:
                pass
