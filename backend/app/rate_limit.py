"""Database-backed auth request limiting.

This is a defense-in-depth limit, separate from Cloudflare edge protections.
The PostgreSQL migration 010 must be applied before enabling this middleware.
"""
from __future__ import annotations

import hashlib
import ipaddress
import os

from fastapi import Request
from starlette.concurrency import run_in_threadpool
from starlette.responses import JSONResponse

# (number of requests, fixed window in seconds). Limits are per client IP.
AUTH_LIMITS = {
    "/auth/register": (5, 3600),
    "/auth/resend-verification": (5, 3600),
    "/auth/login": (20, 900),
    "/auth/verify-code": (12, 900),
    "/auth/verify-email": (12, 900),
}
WINDOW_SQL = """
INSERT INTO auth_request_rate_limits
    (bucket, client_key, window_started_at, attempts)
VALUES (%s, %s, now(), 1)
ON CONFLICT (bucket, client_key)
DO UPDATE SET
    attempts = CASE
        WHEN auth_request_rate_limits.window_started_at
             <= now() - (%s * interval '1 second')
        THEN 1
        ELSE auth_request_rate_limits.attempts + 1
    END,
    window_started_at = CASE
        WHEN auth_request_rate_limits.window_started_at
             <= now() - (%s * interval '1 second')
        THEN now()
        ELSE auth_request_rate_limits.window_started_at
    END
RETURNING attempts
"""


def client_ip(request: Request) -> str | None:
    """Trust forwarded IP only when the immediate peer is explicitly trusted."""
    try:
        peer = ipaddress.ip_address(request.client.host) if request.client else None
    except ValueError:
        return None
    if peer is None:
        return None

    ranges = os.environ.get("TRUSTED_PROXY_CIDRS", "")
    trusted = False
    for raw in ranges.split(","):
        if not raw.strip():
            continue
        try:
            if peer in ipaddress.ip_network(raw.strip(), strict=False):
                trusted = True
                break
        except ValueError:
            raise RuntimeError("Invalid TRUSTED_PROXY_CIDRS entry") from None

    if trusted:
        forwarded = request.headers.get("cf-connecting-ip")
        try:
            if forwarded:
                return str(ipaddress.ip_address(forwarded))
        except ValueError:
            return None
        # Missing header from designated proxy must not silently aggregate/bypass.
        return None
    return str(peer)


def take_slot(pool, bucket: str, address: str, window_seconds: int) -> int:
    """Atomically reserve one slot, shared across processes/containers."""
    key = hashlib.sha256(address.encode("ascii")).hexdigest()
    with pool.connection() as conn:
        with conn.transaction():
            row = conn.execute(
                WINDOW_SQL, (bucket, key, window_seconds, window_seconds)
            ).fetchone()
            return row["attempts"]


async def rate_limit_middleware(request: Request, call_next):
    if request.method != "POST" or request.url.path not in AUTH_LIMITS:
        return await call_next(request)
    address = client_ip(request)
    if address is None:
        return JSONResponse({"detail": "Unable to determine client address"}, status_code=400)

    count, window = AUTH_LIMITS[request.url.path]
    # Never silently bypass the limiter if the database is unavailable.
    attempts = await run_in_threadpool(
        take_slot, request.app.state.pool, request.url.path, address, window
    )
    if attempts > count:
        return JSONResponse(
            {"detail": "Příliš mnoho požadavků. Zkuste to později."},
            status_code=429,
            headers={"Retry-After": str(window)},
        )
    return await call_next(request)
