"""MV Garage minimal first-party auth API.

Account data never automatically uploads from an anonymous phone. This backend
does not yet provide email verification, password reset, MFA, or mobile sync.
Do not expose publicly before adding rate limiting and email verification.
"""
from __future__ import annotations

import hashlib
import os
import secrets
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from uuid import UUID

import psycopg
from fastapi import Depends, FastAPI, Header, HTTPException, status
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool
from pydantic import BaseModel, EmailStr, Field
from pwdlib import PasswordHash

hasher = PasswordHash.recommended()
DUMMY_HASH = hasher.hash("never-a-real-password")
SESSION_LIFETIME = timedelta(days=7)


@asynccontextmanager
async def lifespan(app: FastAPI):
    url = os.environ.get("DATABASE_URL")
    if not url:
        raise RuntimeError("DATABASE_URL must be configured")
    pool = ConnectionPool(conninfo=url, min_size=1, max_size=5,
                          kwargs={"row_factory": dict_row}, open=False)
    pool.open(wait=True)
    app.state.pool = pool
    try:
        yield
    finally:
        pool.close()


app = FastAPI(title="MV Garage API", version="0.1.0", lifespan=lifespan)


class RegisterInput(BaseModel):
    email: EmailStr
    password: str = Field(min_length=12, max_length=128)
    display_name: str | None = Field(default=None, max_length=120)


class LoginInput(BaseModel):
    email: EmailStr
    password: str


class SessionOutput(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_at: datetime


def normalized_email(email: str) -> str:
    return email.strip().lower()


def digest(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def issue_session(conn: psycopg.Connection, account_id: UUID) -> SessionOutput:
    token = secrets.token_urlsafe(48)
    expires = datetime.now(timezone.utc) + SESSION_LIFETIME
    conn.execute(
        "INSERT INTO account_sessions(account_id,token_sha256,expires_at) "
        "VALUES (%s,%s,%s)", (account_id, digest(token), expires)
    )
    return SessionOutput(access_token=token, expires_at=expires)


def require_user(authorization: str | None = Header(default=None)) -> dict:
    if not authorization or not authorization.startswith("Bearer "):
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Authentication required")
    token = authorization.removeprefix("Bearer ").strip()
    if not token or len(token) > 512:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid session")
    with app.state.pool.connection() as conn:
        user = conn.execute(
            """SELECT a.id,a.email,a.display_name,a.status
                 FROM account_sessions s JOIN accounts a ON a.id=s.account_id
                WHERE s.token_sha256=%s AND s.revoked_at IS NULL
                  AND s.expires_at > now() AND a.status='ACTIVE'
                  AND a.deleted_at IS NULL""", (digest(token),)
        ).fetchone()
    if not user:
        raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Session expired or revoked")
    return user


@app.get("/health")
def health():
    return {"status": "ok"}


@app.post("/auth/register", response_model=SessionOutput, status_code=201)
def register(data: RegisterInput):
    email = normalized_email(str(data.email))
    password_hash = hasher.hash(data.password)
    try:
        with app.state.pool.connection() as conn:
            with conn.transaction():
                account = conn.execute(
                    "INSERT INTO accounts(email,display_name) VALUES (%s,%s) RETURNING id",
                    (email, data.display_name)
                ).fetchone()
                account_id = account["id"]
                conn.execute(
                    "INSERT INTO account_password_credentials(account_id,password_hash) "
                    "VALUES (%s,%s)", (account_id, password_hash)
                )
                conn.execute(
                    "INSERT INTO account_auth_identities(provider,provider_subject,account_id) "
                    "VALUES ('EMAIL',%s,%s)", (email, account_id)
                )
                return issue_session(conn, account_id)
    except psycopg.errors.UniqueViolation:
        raise HTTPException(status.HTTP_409_CONFLICT, "Account already exists")


@app.post("/auth/login", response_model=SessionOutput)
def login(data: LoginInput):
    email = normalized_email(str(data.email))
    with app.state.pool.connection() as conn:
        with conn.transaction():
            row = conn.execute(
                """SELECT a.id,c.password_hash
                     FROM accounts a JOIN account_password_credentials c
                       ON c.account_id=a.id
                    WHERE lower(btrim(a.email))=%s AND a.status='ACTIVE'
                      AND a.deleted_at IS NULL""", (email,)
            ).fetchone()
            # Uniform failure response; verify dummy hash if account absent.
            valid = hasher.verify(data.password, row["password_hash"] if row else DUMMY_HASH)
            if not row or not valid:
                raise HTTPException(status.HTTP_401_UNAUTHORIZED, "Invalid credentials")
            return issue_session(conn, row["id"])


@app.get("/auth/me")
def me(user: dict = Depends(require_user)):
    # No password hashes or session digests leave the server.
    return {"id": user["id"], "email": user["email"],
            "display_name": user["display_name"], "status": user["status"]}


@app.post("/auth/logout", status_code=204)
def logout(authorization: str | None = Header(default=None),
           user: dict = Depends(require_user)):
    token = authorization.removeprefix("Bearer ").strip()
    with app.state.pool.connection() as conn:
        conn.execute(
            "UPDATE account_sessions SET revoked_at=now() "
            "WHERE token_sha256=%s AND account_id=%s AND revoked_at IS NULL",
            (digest(token), user["id"])
        )
    return None
