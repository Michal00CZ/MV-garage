"""MV Garage first-party authentication API.

Public exposure requires independently configured edge and application-layer
rate limiting, monitoring and integration tests. Mobile sync is not yet provided.
"""
from __future__ import annotations

import hashlib
import base64
import binascii
import hmac
import os
import secrets
import smtplib
import ssl
from email.message import EmailMessage
from contextlib import asynccontextmanager
from datetime import datetime, timedelta, timezone
from decimal import Decimal, ROUND_HALF_UP
import re
from uuid import UUID

import psycopg
from fastapi import Depends, FastAPI, Header, HTTPException, status
from psycopg.rows import dict_row
from psycopg_pool import ConnectionPool
from pydantic import BaseModel, EmailStr, Field, field_validator
from pwdlib import PasswordHash
from .rate_limit import rate_limit_middleware

hasher = PasswordHash.recommended()
DUMMY_HASH = hasher.hash("never-a-real-password")
SESSION_LIFETIME = timedelta(days=7)
VERIFY_LIFETIME = timedelta(minutes=30)
MAX_FAILURES = 5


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


app = FastAPI(
    title="MV Garage API", version="0.1.0", lifespan=lifespan,
    docs_url=None if os.environ.get("APP_ENV") == "production" else "/docs",
    redoc_url=None if os.environ.get("APP_ENV") == "production" else "/redoc",
    openapi_url=None if os.environ.get("APP_ENV") == "production" else "/openapi.json",
)

app.middleware("http")(rate_limit_middleware)

REGISTRATION_RESPONSE = {"detail": "Pokud je možné účet vytvořit, pošleme ověřovací e-mail."}


class RegisterInput(BaseModel):
    email: EmailStr
    password: str = Field(min_length=12, max_length=128)
    display_name: str | None = Field(default=None, max_length=120)


class LoginInput(BaseModel):
    email: EmailStr
    password: str


class VerifyCodeInput(BaseModel):
    email: EmailStr
    code: str = Field(pattern=r"^[0-9]{6}$")


class VerifyInput(BaseModel):
    token: str = Field(min_length=20, max_length=256)


class ResendInput(BaseModel):
    email: EmailStr


class SessionOutput(BaseModel):
    access_token: str
    token_type: str = "bearer"
    expires_at: datetime


def normalized_email(email: str) -> str:
    return email.strip().lower()


def digest(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def send_verification(email: str, code: str) -> None:
    """Use an authenticated SMTP service; never log a verification token."""
    host = os.environ.get("SMTP_HOST")
    sender = os.environ.get("SMTP_FROM")
    if not all((host, sender, os.environ.get("SMTP_USER"), os.environ.get("SMTP_PASSWORD"))):
        raise RuntimeError("SMTP credentials must be configured")
    msg = EmailMessage()
    msg["Subject"] = "MV Garage - ověření e-mailu"
    msg["From"] = sender
    msg["To"] = email
    msg.set_content("Ověřovací kód pro MV Garage: " + code + "\n\n" +
                    "Zadej ho v aplikaci. Platí 10 minut.\n" +
                    "Pokud ses neregistroval, e-mail ignoruj.\n")
    context = ssl.create_default_context()
    with smtplib.SMTP_SSL(host, int(os.environ.get("SMTP_PORT", "465")),
                          timeout=10, context=context) as smtp:
        username = os.environ.get("SMTP_USER")
        password = os.environ.get("SMTP_PASSWORD")
        if username and password:
            smtp.login(username, password)
        smtp.send_message(msg)


def otp_key() -> bytes:
    raw = os.environ.get("OTP_HMAC_SECRET", "")
    # 32 random bytes represented as 64 hex characters.
    if len(raw) != 64:
        raise RuntimeError("OTP_HMAC_SECRET must be 64 hex characters")
    try:
        return bytes.fromhex(raw)
    except ValueError as exc:
        raise RuntimeError("OTP_HMAC_SECRET is not valid hexadecimal") from exc


def code_hmac(account_id: UUID, challenge_id: UUID, code: str) -> str:
    payload = f"{account_id}:{challenge_id}:{code}".encode("utf-8")
    return hmac.new(otp_key(), payload, hashlib.sha256).hexdigest()


def issue_challenge(conn: psycopg.Connection, account_id: UUID) -> str:
    code = f"{secrets.randbelow(1000000):06d}"
    challenge_id = UUID(bytes=secrets.token_bytes(16))
    # Invalidate previous OTPs; legacy email-link records may still exist.
    conn.execute(
        "UPDATE auth_email_challenges SET consumed_at=now() "
        "WHERE account_id=%s AND consumed_at IS NULL AND code_hmac IS NOT NULL",
        (account_id,)
    )
    conn.execute(
        """INSERT INTO auth_email_challenges
           (id,account_id,token_sha256,code_hmac,expires_at)
           VALUES (%s,%s,%s,%s,now()+interval '10 minutes')""",
        (challenge_id,account_id,digest(secrets.token_urlsafe(40)),
         code_hmac(account_id,challenge_id,code))
    )
    return code


def failed_attempt(conn: psycopg.Connection, email: str) -> bool:
    """Atomic rolling 15-minute window; returns True when login is blocked."""
    key = digest(email)
    row = conn.execute(
        """INSERT INTO auth_login_throttle(email_sha256,attempts)
           VALUES (%s,0) ON CONFLICT (email_sha256)
           DO UPDATE SET email_sha256=EXCLUDED.email_sha256
           RETURNING email_sha256""", (key,)
    ).fetchone()
    state = conn.execute(
        "SELECT * FROM auth_login_throttle WHERE email_sha256=%s FOR UPDATE",
        (key,)
    ).fetchone()
    now = datetime.now(timezone.utc)
    if state["locked_until"] and state["locked_until"] > now:
        return True
    reset = (now - state["window_started_at"]) >= timedelta(minutes=15)
    attempts = 1 if reset else state["attempts"] + 1
    locked = now + timedelta(minutes=15) if attempts >= MAX_FAILURES else None
    conn.execute(
        """UPDATE auth_login_throttle SET attempts=%s,window_started_at=%s,
           locked_until=%s WHERE email_sha256=%s""",
        (attempts, now if reset else state["window_started_at"], locked, key)
    )
    return False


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


@app.post("/auth/register", status_code=202)
def register(data: RegisterInput):
    if not (os.environ.get("SMTP_HOST") and os.environ.get("SMTP_FROM")
            and os.environ.get("SMTP_USER") and os.environ.get("SMTP_PASSWORD")):
        raise HTTPException(503, "SMTP není nakonfigurováno")
    otp_key()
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
                code = issue_challenge(conn, account_id)
    except psycopg.errors.UniqueViolation:
        # Do not disclose if an email address is already registered.
        return REGISTRATION_RESPONSE
    try:
        send_verification(email, code)
    except Exception:
        # Existing unverified account is recoverable through /auth/resend-verification.
        raise HTTPException(503, "Ověřovací e-mail se nepodařilo odeslat")
    return REGISTRATION_RESPONSE


@app.post("/auth/resend-verification", status_code=202)
def resend(data: ResendInput):
    email = normalized_email(str(data.email))
    with app.state.pool.connection() as conn:
        with conn.transaction():
            # Lock the account first. A second concurrent resend waits for this
            # transaction and then checks cooldown against the committed challenge.
            account = conn.execute(
                """SELECT a.id FROM accounts a JOIN account_password_credentials c
                   ON c.account_id=a.id WHERE lower(btrim(a.email))=%s
                   AND c.email_verified_at IS NULL AND a.deleted_at IS NULL
                   FOR UPDATE OF a""", (email,)
            ).fetchone()
            code = None
            if account:
                recent = conn.execute(
                    """SELECT 1 FROM auth_email_challenges
                       WHERE account_id=%s AND created_at > now()-interval '60 seconds'
                       LIMIT 1""", (account["id"],)
                ).fetchone()
                if not recent:
                    code = issue_challenge(conn, account["id"])
    if code:
        try:
            send_verification(email, code)
        except Exception:
            raise HTTPException(503, "Ověřovací e-mail se nepodařilo odeslat")
    return {"detail": "Pokud účet vyžaduje ověření, pošleme e-mail."}


@app.post("/auth/verify-code", response_model=SessionOutput)
def verify_code(data: VerifyCodeInput):
    email = normalized_email(str(data.email))
    outcome = "invalid"
    session = None
    with app.state.pool.connection() as conn:
        with conn.transaction():
            challenge = conn.execute(
                """SELECT h.id,h.account_id,h.code_hmac,h.failed_attempts
                   FROM auth_email_challenges h
                   JOIN accounts a ON a.id=h.account_id
                   JOIN account_password_credentials c ON c.account_id=a.id
                   WHERE lower(btrim(a.email))=%s AND a.status='ACTIVE'
                     AND a.deleted_at IS NULL AND c.email_verified_at IS NULL
                     AND h.code_hmac IS NOT NULL AND h.consumed_at IS NULL
                     AND h.expires_at > now()
                   ORDER BY h.created_at DESC LIMIT 1 FOR UPDATE OF h""",
                (email,)
            ).fetchone()
            if challenge and challenge["failed_attempts"] >= 5:
                outcome = "limited"
            elif challenge:
                expected = code_hmac(challenge["account_id"],challenge["id"],data.code)
                if hmac.compare_digest(expected, challenge["code_hmac"]):
                    conn.execute(
                        "UPDATE auth_email_challenges SET consumed_at=now() WHERE id=%s",
                        (challenge["id"],)
                    )
                    conn.execute(
                        "UPDATE account_password_credentials SET email_verified_at=now() "
                        "WHERE account_id=%s", (challenge["account_id"],)
                    )
                    session = issue_session(conn, challenge["account_id"])
                    outcome = "success"
                else:
                    conn.execute(
                        "UPDATE auth_email_challenges SET failed_attempts=failed_attempts+1 "
                        "WHERE id=%s", (challenge["id"],)
                    )
    # Do not roll back failed attempts by raising inside transaction.
    if outcome == "limited":
        raise HTTPException(429, "Příliš mnoho pokusů. Vyžádejte nový kód.")
    if session is None:
        raise HTTPException(400, "Neplatný nebo expirovaný kód")
    return session


@app.post("/auth/verify-email", response_model=SessionOutput)
def verify_email(data: VerifyInput):
    with app.state.pool.connection() as conn:
        with conn.transaction():
            challenge = conn.execute(
                """SELECT id,account_id FROM auth_email_challenges
                   WHERE token_sha256=%s AND consumed_at IS NULL
                   AND expires_at > now() FOR UPDATE""", (digest(data.token),)
            ).fetchone()
            if not challenge:
                raise HTTPException(400, "Odkaz vypršel nebo byl již použit")
            conn.execute(
                "UPDATE auth_email_challenges SET consumed_at=now() WHERE id=%s",
                (challenge["id"],)
            )
            conn.execute(
                "UPDATE account_password_credentials SET email_verified_at=now() "
                "WHERE account_id=%s", (challenge["account_id"],)
            )
            return issue_session(conn, challenge["account_id"])


@app.post("/auth/login", response_model=SessionOutput)
def login(data: LoginInput):
    email = normalized_email(str(data.email))
    outcome = "invalid"
    session = None
    with app.state.pool.connection() as conn:
        with conn.transaction():
            key = digest(email)
            state = conn.execute(
                "SELECT locked_until FROM auth_login_throttle WHERE email_sha256=%s",
                (key,)
            ).fetchone()
            now = datetime.now(timezone.utc)
            if state and state["locked_until"] and state["locked_until"] > now:
                outcome = "limited"
            else:
                row = conn.execute(
                    """SELECT a.id,c.password_hash,c.email_verified_at
                         FROM accounts a JOIN account_password_credentials c
                           ON c.account_id=a.id
                        WHERE lower(btrim(a.email))=%s AND a.status='ACTIVE'
                          AND a.deleted_at IS NULL""", (email,)
                ).fetchone()
                valid = hasher.verify(data.password, row["password_hash"] if row else DUMMY_HASH)
                if not row or not valid:
                    failed_attempt(conn, email)
                elif row["email_verified_at"] is None:
                    outcome = "unverified"
                else:
                    conn.execute("DELETE FROM auth_login_throttle WHERE email_sha256=%s", (key,))
                    session = issue_session(conn, row["id"])
                    outcome = "success"
    # Raise outside the DB transaction: failed_attempt must COMMIT on invalid login.
    if outcome == "limited":
        raise HTTPException(429, "Příliš mnoho pokusů, zkuste to později")
    if outcome == "unverified":
        raise HTTPException(403, "Nejprve ověřte svůj e-mail")
    if session is None:
        raise HTTPException(401, "Invalid credentials")
    return session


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

class VehicleImportItem(BaseModel):
    local_id: UUID
    name: str = Field(min_length=1, max_length=200)
    make: str = Field(default="", max_length=120)
    model: str = Field(default="", max_length=120)
    model_year: int | None = Field(default=None, ge=1886, le=2200)
    vin: str = Field(default="", max_length=17)
    registration_plate: str = Field(default="", max_length=40)
    odometer_km: int = Field(default=0, ge=0)
    engine: str = Field(default="", max_length=200)
    fuel_type: str = Field(default="", max_length=120)
    notes: str = Field(default="", max_length=4000)


class VehicleImportRequest(BaseModel):
    vehicles: list[VehicleImportItem] = Field(min_length=1, max_length=10)


@app.get("/vehicles")
def list_vehicles(user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        rows = conn.execute(
            """SELECT v.id,v.name,v.make,v.model,v.model_year,v.vin,
                      v.registration_plate,v.odometer_km,v.engine,v.fuel_type,
                      v.notes,v.is_primary,v.lifecycle_status,v.version,
                      (s.owner_can_interact AND (
                         p.plan_code='FREE'
                         OR (p.plan_code='PREMIUM' AND
                             row_number() OVER (
                                PARTITION BY v.owner_account_id
                                ORDER BY (v.lifecycle_status='ACTIVE') DESC,
                                         v.is_primary DESC,v.created_at ASC) <= 10)
                         OR (p.plan_code='FLEET' AND
                             row_number() OVER (
                                PARTITION BY v.owner_account_id
                                ORDER BY (v.lifecycle_status='ACTIVE') DESC,
                                         v.is_primary DESC,v.created_at ASC)
                                 <= COALESCE(fe.paid_vehicle_limit,0))
                      )) AS owner_can_interact,o.local_id
               FROM vehicles v
               JOIN vehicle_effective_state s ON s.vehicle_id=v.id
               JOIN account_effective_plan p ON p.account_id=v.owner_account_id
               LEFT JOIN fleet_entitlements fe ON fe.account_id=v.owner_account_id
               LEFT JOIN vehicle_local_origins o ON o.vehicle_id=v.id
                 AND o.account_id=%s
               WHERE v.owner_account_id=%s AND v.deleted_at IS NULL
               ORDER BY v.is_primary DESC,v.created_at ASC""",
            (user["id"],user["id"])
        ).fetchall()
    return {"vehicles": rows}


@app.post("/vehicles/import")
def import_vehicles(data: VehicleImportRequest, user: dict = Depends(require_user)):
    if len({v.local_id for v in data.vehicles}) != len(data.vehicles):
        raise HTTPException(422, "Duplicitní lokální identifikátor")
    for item in data.vehicles:
        if not item.name.strip() or (item.vin and (
            len(item.vin.strip()) != 17 or item.vin.upper() != item.vin)):
            raise HTTPException(422, "Neplatný název nebo VIN")
    with app.state.pool.connection() as conn:
        with conn.transaction():
            conn.execute("SELECT id FROM accounts WHERE id=%s FOR UPDATE", (user["id"],))
            plan = conn.execute(
                "SELECT plan_code FROM account_effective_plan WHERE account_id=%s",
                (user["id"],)
            ).fetchone()
            if not plan:
                raise HTTPException(403, "Účet není aktivní")
            origins = conn.execute(
                "SELECT local_id,vehicle_id FROM vehicle_local_origins WHERE account_id=%s",
                (user["id"],)
            ).fetchall()
            mapped = {r["local_id"]: r["vehicle_id"] for r in origins}
            pending = [v for v in data.vehicles if v.local_id not in mapped]
            count = conn.execute(
                "SELECT count(*) AS n FROM vehicles WHERE owner_account_id=%s "
                "AND deleted_at IS NULL", (user["id"],)
            ).fetchone()["n"]
            allowed = 1 if plan["plan_code"] == "FREE" else 10
            if plan["plan_code"] == "FLEET":
                quota = conn.execute(
                    "SELECT paid_vehicle_limit FROM fleet_entitlements "
                    "WHERE account_id=%s AND billing_status='ACTIVE'",(user["id"],)
                ).fetchone()
                allowed = quota["paid_vehicle_limit"] if quota else 0
            # Retain imported vehicles even when Free locks non-primary ones.
            # Effective-state view determines interaction rights on every request.
            primary = conn.execute(
                "SELECT 1 FROM vehicles WHERE owner_account_id=%s "
                "AND is_primary AND deleted_at IS NULL", (user["id"],)
            ).fetchone() is None
            for item in pending:
                vehicle = conn.execute(
                    """INSERT INTO vehicles
                       (owner_account_id,name,make,model,model_year,vin,
                        registration_plate,odometer_km,engine,fuel_type,notes,is_primary)
                       VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                       RETURNING id""",
                    (user["id"],item.name.strip(),item.make.strip() or None,
                     item.model.strip() or None,item.model_year,
                     item.vin.strip() or None,item.registration_plate.strip() or None,
                     item.odometer_km,item.engine,item.fuel_type,item.notes,primary)
                ).fetchone()
                primary = False
                conn.execute(
                    "INSERT INTO vehicle_local_origins(account_id,local_id,vehicle_id) "
                    "VALUES (%s,%s,%s)", (user["id"],item.local_id,vehicle["id"])
                )
                mapped[item.local_id] = vehicle["id"]
    return {"vehicles": [
        {"local_id": str(v.local_id), "server_id": str(mapped[v.local_id])}
        for v in data.vehicles
    ],"created":len(pending)}


class VehicleMetadataUpdate(BaseModel):
    """Versioned owner-only metadata update; energy sources have a separate API."""
    expected_version: int = Field(ge=1)
    name: str = Field(min_length=1, max_length=200)
    make: str = Field(default="", max_length=120)
    model: str = Field(default="", max_length=120)
    model_year: int | None = Field(default=None, ge=1886, le=2200)
    vin: str = Field(default="", max_length=17)
    registration_plate: str = Field(default="", max_length=40)
    odometer_km: int = Field(ge=0)
    engine: str = Field(default="", max_length=200)
    notes: str = Field(default="", max_length=4000)

    @field_validator("name")
    @classmethod
    def validate_name(cls, value: str) -> str:
        value = value.strip()
        if not value:
            raise ValueError("Název vozidla nesmí být prázdný")
        return value

    @field_validator("vin")
    @classmethod
    def validate_vin(cls, value: str) -> str:
        value = value.strip().upper()
        if value and not re.fullmatch(r"[A-HJ-NPR-Z0-9]{17}", value):
            raise ValueError("VIN musí obsahovat 17 platných znaků")
        return value


_METADATA_FIELDS = (
    "name", "make", "model", "model_year", "vin",
    "registration_plate", "odometer_km", "engine", "notes",
)


def vehicle_metadata_matches(row: dict, data: VehicleMetadataUpdate) -> bool:
    """Allows a lost HTTP reply to be retried without false conflicts."""
    for field in _METADATA_FIELDS:
        value = getattr(data, field)
        existing = row[field]
        if field in ("make", "model", "vin", "registration_plate", "engine", "notes"):
            existing = existing or ""
        if existing != value:
            return False
    return True


@app.patch("/vehicles/{vehicle_id}")
@app.post("/vehicles/{vehicle_id}/metadata")
def update_vehicle_metadata(
    vehicle_id: UUID, data: VehicleMetadataUpdate,
    user: dict = Depends(require_user)
):
    with app.state.pool.connection() as conn:
        with conn.transaction():
            vehicle = conn.execute(
                """SELECT id,version,name,make,model,model_year,vin,
                          registration_plate,odometer_km,engine,notes
                     FROM vehicles
                    WHERE id=%s AND owner_account_id=%s AND deleted_at IS NULL
                    FOR UPDATE""", (vehicle_id, user["id"])
            ).fetchone()
            if vehicle is None:
                raise HTTPException(404, "Vozidlo nebylo nalezeno")
            state = conn.execute(
                "SELECT owner_can_interact FROM vehicle_effective_state WHERE vehicle_id=%s",
                (vehicle_id,)
            ).fetchone()
            if state is None or not state["owner_can_interact"]:
                raise HTTPException(403, "Vozidlo je uzamčené")
            if vehicle_metadata_matches(vehicle, data):
                # Idempotent success, including after a lost response.
                return {"changed": False, "version": vehicle["version"]}
            if vehicle["version"] != data.expected_version:
                raise HTTPException(
                    409,
                    "Údaje vozidla byly mezitím změněny na jiném zařízení. "
                    "Místní změny zůstávají uložené; rozhodni, kterou verzi zachovat."
                )
            updated = conn.execute(
                """UPDATE vehicles SET
                       name=%s,make=%s,model=%s,model_year=%s,vin=%s,
                       registration_plate=%s,odometer_km=%s,engine=%s,notes=%s,
                       updated_at=now(),version=version+1
                    WHERE id=%s AND owner_account_id=%s
                    RETURNING version""",
                (data.name, data.make or None, data.model or None,
                 data.model_year, data.vin or None,
                 data.registration_plate or None, data.odometer_km,
                 data.engine or None, data.notes,
                 vehicle_id, user["id"])
            ).fetchone()
    return {"changed": True, "version": updated["version"]}


class VehiclePrimaryRequest(BaseModel):
    vehicle_id: UUID


@app.post("/vehicles/primary")
def set_primary_vehicle(data: VehiclePrimaryRequest, user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        with conn.transaction():
            conn.execute("SELECT id FROM accounts WHERE id=%s FOR UPDATE", (user["id"],))
            row = conn.execute(
                "SELECT id FROM vehicles WHERE id=%s AND owner_account_id=%s "
                "AND deleted_at IS NULL AND lifecycle_status='ACTIVE'",
                (data.vehicle_id, user["id"])
            ).fetchone()
            if row is None:
                raise HTTPException(404, "Vozidlo v účtu nenalezeno")
            conn.execute(
                "UPDATE vehicles SET is_primary=false, updated_at=now(), version=version+1 "
                "WHERE owner_account_id=%s AND is_primary AND deleted_at IS NULL AND id<>%s",
                (user["id"], data.vehicle_id)
            )
            conn.execute(
                "UPDATE vehicles SET is_primary=true, updated_at=now(), version=version+1 "
                "WHERE id=%s AND owner_account_id=%s AND NOT is_primary",
                (data.vehicle_id, user["id"])
            )
    return {"primary_vehicle_id": str(data.vehicle_id)}


@app.get("/vehicles/{vehicle_id}/drivers")
def vehicle_drivers(vehicle_id: UUID, user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        vehicle = conn.execute(
            """SELECT id,owner_account_id FROM vehicles
               WHERE id=%s AND deleted_at IS NULL""", (vehicle_id,)
        ).fetchone()
        if not vehicle:
            raise HTTPException(404,"Vozidlo nebylo nalezeno")
        if vehicle["owner_account_id"] == user["id"]:
            rows = conn.execute(
                """SELECT a.id,a.display_name,a.email FROM accounts a
                   WHERE a.id=%s AND a.deleted_at IS NULL
                   UNION ALL
                   SELECT a.id,a.display_name,a.email
                   FROM vehicle_access va JOIN accounts a ON a.id=va.account_id
                   WHERE va.vehicle_id=%s AND va.status='ACTIVE'
                     AND a.deleted_at IS NULL""",
                (user["id"],vehicle_id)
            ).fetchall()
        else:
            allowed = conn.execute(
                """SELECT 1 FROM vehicle_access va
                   JOIN vehicle_effective_state st ON st.vehicle_id=va.vehicle_id
                   WHERE va.vehicle_id=%s AND va.account_id=%s
                     AND va.status='ACTIVE' AND st.drivers_may_interact""",
                (vehicle_id,user["id"])
            ).fetchone()
            if not allowed:
                raise HTTPException(403,"Vozidlo není dostupné")
            rows = [{"id":user["id"],"display_name":user["display_name"],
                     "email":user["email"]}]
    return {"drivers":[{"id":str(r["id"]), "name":r["display_name"] or r["email"]}
                       for r in rows]}


class EnergySourceInput(BaseModel):
    slot: int = Field(ge=1, le=2)
    energy_type: str = Field(pattern=r"^(PETROL|DIESEL|LPG|CNG|ELECTRICITY|HYDROGEN|OTHER)$")
    capacity_milli: int = Field(gt=0)
    range_km: int = Field(default=0, ge=0)


class VehicleEnergyInput(BaseModel):
    vehicle_id: UUID
    sources: list[EnergySourceInput] = Field(min_length=1, max_length=2)


@app.get("/vehicles/energy")
def list_vehicle_energy(user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        rows = conn.execute(
            """SELECT s.id,s.vehicle_id,s.slot,s.energy_type,s.capacity_milli,
                      s.range_km,s.valid_from
               FROM vehicle_energy_sources s
               JOIN vehicles v ON v.id=s.vehicle_id
               WHERE v.owner_account_id=%s AND v.deleted_at IS NULL
                 AND s.valid_until IS NULL
               ORDER BY s.vehicle_id,s.slot""", (user["id"],)
        ).fetchall()
    return {"sources": [{**r, "id":str(r["id"]), "vehicle_id":str(r["vehicle_id"]),
                         "valid_from":r["valid_from"].isoformat()} for r in rows]}


@app.post("/vehicles/energy")
def set_vehicle_energy(data: VehicleEnergyInput, user: dict = Depends(require_user)):
    slots = [v.slot for v in data.sources]
    types = [v.energy_type for v in data.sources]
    if sorted(slots) != list(range(1,len(slots)+1)) or len(set(types)) != len(types):
        raise HTTPException(422,"Zdroje musí mít slot 1 a případně 2 a různé druhy energie")
    if any(s.energy_type == "ELECTRICITY" and s.range_km <= 0 for s in data.sources):
        raise HTTPException(422,"Elektrická baterie potřebuje kladný dojezd")
    with app.state.pool.connection() as conn:
        with conn.transaction():
            vehicle = conn.execute(
                "SELECT id,owner_account_id FROM vehicles WHERE id=%s AND deleted_at IS NULL FOR UPDATE",
                (data.vehicle_id,)
            ).fetchone()
            if not vehicle or vehicle["owner_account_id"] != user["id"]:
                raise HTTPException(404,"Vozidlo nebylo nalezeno")
            state = conn.execute(
                "SELECT owner_can_interact FROM vehicle_effective_state WHERE vehicle_id=%s",
                (data.vehicle_id,)
            ).fetchone()
            if not state or not state["owner_can_interact"]:
                raise HTTPException(403,"Vozidlo je uzamčené")
            old = conn.execute(
                """SELECT slot,energy_type,capacity_milli,range_km
                   FROM vehicle_energy_sources
                   WHERE vehicle_id=%s AND valid_until IS NULL
                   ORDER BY slot FOR UPDATE""", (data.vehicle_id,)
            ).fetchall()
            expected = [(x.slot,x.energy_type,x.capacity_milli,x.range_km) for x in data.sources]
            actual = [(x["slot"],x["energy_type"],x["capacity_milli"],x["range_km"]) for x in old]
            if actual == expected:
                return {"changed":False}
            conn.execute(
                """UPDATE vehicle_energy_sources SET valid_until=now()
                   WHERE vehicle_id=%s AND valid_until IS NULL""", (data.vehicle_id,)
            )
            for source in data.sources:
                conn.execute(
                    """INSERT INTO vehicle_energy_sources
                       (vehicle_id,slot,energy_type,capacity_milli,range_km)
                       VALUES (%s,%s,%s,%s,%s)""",
                    (data.vehicle_id,source.slot,source.energy_type,
                     source.capacity_milli,source.range_km)
                )
            conn.execute(
                """UPDATE vehicles SET fuel_type=%s,version=version+1,
                         updated_at=now() WHERE id=%s""",
                (data.sources[0].energy_type,data.vehicle_id)
            )
    return {"changed":True}


class FuelSyncItem(BaseModel):
    id: UUID
    vehicle_id: UUID
    filled_at: datetime
    odometer_km: int = Field(ge=0)
    liters_milli: int = Field(gt=0)
    total_price_cents: int = Field(ge=0)
    full_tank: bool
    note: str = Field(default="", max_length=4000)
    energy_type: str = Field(default="OTHER", pattern=r"^(PETROL|DIESEL|LPG|CNG|ELECTRICITY|HYDROGEN|OTHER)$")
    fuel_grade: str = Field(default="", max_length=60)
    premium_fuel: bool = False
    fuel_brand: str = Field(default="", max_length=120)
    is_free: bool = False
    level_before: int | None = Field(default=None, ge=0, le=100)
    level_after: int | None = Field(default=None, ge=0, le=100)
    duration_minutes: int | None = Field(default=None, ge=0)
    place: str = Field(default="", max_length=300)
    payment_method: str = Field(default="", max_length=80)
    driver_account_id: UUID | None = None


class FuelSyncRequest(BaseModel):
    entries: list[FuelSyncItem] = Field(max_length=200)


@app.get("/fuel/sync")
def download_fuel(user: dict = Depends(require_user)):
    # Only the owner can retrieve this ledger; driver sharing will be a
    # separate permission-aware endpoint in a later milestone.
    with app.state.pool.connection() as conn:
        rows = conn.execute(
            """SELECT f.id,f.vehicle_id,f.fueled_at,f.odometer_km,
                      f.quantity,f.total_cost,f.is_full_tank,f.note,
                      f.energy_type,f.fuel_grade,f.premium_fuel,f.fuel_brand,
                      f.is_free,f.level_before,f.level_after,f.duration_minutes,
                      f.place,f.payment_method,f.driver_account_id
               FROM fuel_entries f JOIN vehicles v ON v.id=f.vehicle_id
               JOIN vehicle_effective_state st ON st.vehicle_id=v.id
               WHERE v.owner_account_id=%s AND v.deleted_at IS NULL
                 AND st.owner_can_interact
                 AND f.deleted_at IS NULL
               ORDER BY f.fueled_at ASC,f.id ASC""",
            (user["id"],)
        ).fetchall()
    return {"entries": [
        {"id":str(r["id"]), "vehicle_id":str(r["vehicle_id"]),
         "filled_at":r["fueled_at"].isoformat(),
         "odometer_km":int(r["odometer_km"]),
         "liters_milli":int((r["quantity"]*1000).to_integral_value(rounding=ROUND_HALF_UP)),
         "total_price_cents":int((r["total_cost"]*100).to_integral_value(rounding=ROUND_HALF_UP)),
         "full_tank":r["is_full_tank"] or False, "note":r["note"] or "",
         "energy_type":r["energy_type"], "fuel_grade":r["fuel_grade"],
         "premium_fuel":r["premium_fuel"], "fuel_brand":r["fuel_brand"],
         "is_free":r["is_free"], "level_before":r["level_before"],
         "level_after":r["level_after"], "duration_minutes":r["duration_minutes"],
         "place":r["place"], "payment_method":r["payment_method"],
         "driver_account_id":str(r["driver_account_id"]) if r["driver_account_id"] else None}
        for r in rows
    ]}


@app.post("/fuel/sync")
def upload_fuel(data: FuelSyncRequest, user: dict = Depends(require_user)):
    if len({x.id for x in data.entries}) != len(data.entries):
        raise HTTPException(422, "Duplicitní ID tankování v dávce")
    if any(x.is_free and x.total_price_cents != 0 or
           x.level_before is not None and x.level_after is not None and
           x.level_after < x.level_before for x in data.entries):
        raise HTTPException(422,"Neplatná cena zdarma nebo úroveň nádrže")
    if any(x.energy_type == "ELECTRICITY" and
           x.duration_minutes is not None and x.duration_minutes == 0 for x in data.entries):
        raise HTTPException(422,"Doba nabíjení musí být kladná nebo nevyplněná")
    if len(data.entries) == 0:
        return {"created":0}
    with app.state.pool.connection() as conn:
        with conn.transaction():
            conn.execute("SELECT id FROM accounts WHERE id=%s FOR UPDATE", (user["id"],))
            ids = list({x.vehicle_id for x in data.entries})
            allowed_rows = conn.execute(
                """SELECT v.id, s.owner_can_interact FROM vehicles v
                   JOIN vehicle_effective_state s ON s.vehicle_id=v.id
                   WHERE v.id=ANY(%s) AND v.owner_account_id=%s
                     AND v.deleted_at IS NULL""",
                (ids,user["id"])
            ).fetchall()
            access = {r["id"]:r["owner_can_interact"] for r in allowed_rows}
            if any(not access.get(i,False) for i in ids):
                raise HTTPException(403, "Vozidlo není v tomto tarifu dostupné")
            incoming = [v.id for v in data.entries]
            owned_existing = conn.execute(
                """SELECT f.id,f.vehicle_id,v.owner_account_id FROM fuel_entries f
                   JOIN vehicles v ON v.id=f.vehicle_id WHERE f.id=ANY(%s)""",
                (incoming,)
            ).fetchall()
            if any(r["owner_account_id"]!=user["id"] for r in owned_existing):
                raise HTTPException(409, "ID záznamu už patří jinému účtu")
            requested_vehicles = {x.id:x.vehicle_id for x in data.entries}
            if any(requested_vehicles[r["id"]] != r["vehicle_id"] for r in owned_existing):
                raise HTTPException(409, "ID tankování už je přiřazené jinému vozidlu")
            created=0
            for x in data.entries:
                quantity = Decimal(x.liters_milli)/1000
                total = Decimal(x.total_price_cents)/100
                per_unit = (total/quantity).quantize(Decimal("0.0001"), rounding=ROUND_HALF_UP)
                store_type = x.energy_type if x.energy_type in (
                    "PETROL","DIESEL","LPG","CNG","ELECTRICITY") else "OTHER"
                unit = "KWH" if x.energy_type == "ELECTRICITY" else (
                    "KG" if x.energy_type in ("CNG","HYDROGEN") else "L")
                # A historical source ID is retained even after later
                # changes to the vehicle's energy configuration.
                source = conn.execute(
                    """SELECT id FROM vehicle_energy_sources
                       WHERE vehicle_id=%s AND energy_type=%s
                         AND valid_from<=%s
                         AND (valid_until IS NULL OR valid_until>=%s)
                       ORDER BY valid_from DESC LIMIT 1""",
                    (x.vehicle_id,x.energy_type,x.filled_at,x.filled_at)
                ).fetchone()
                source_id = source["id"] if source else None
                driver = x.driver_account_id or user["id"]
                if driver != user["id"]:
                    authorized = conn.execute(
                        """SELECT 1 FROM vehicle_access
                           WHERE vehicle_id=%s AND account_id=%s AND status='ACTIVE'""",
                        (x.vehicle_id,driver)
                    ).fetchone()
                    if not authorized:
                        raise HTTPException(422,"Řidič není přiřazený k vozidlu")
                neighboring = conn.execute(
                    """SELECT
                       (SELECT max(odometer_km) FROM fuel_entries
                        WHERE vehicle_id=%s AND fueled_at<=%s AND deleted_at IS NULL)
                            AS previous_km,
                       (SELECT min(odometer_km) FROM fuel_entries
                        WHERE vehicle_id=%s AND fueled_at>=%s AND deleted_at IS NULL)
                            AS next_km""",
                    (x.vehicle_id,x.filled_at,x.vehicle_id,x.filled_at)
                ).fetchone()
                if (neighboring["previous_km"] is not None and
                    Decimal(x.odometer_km) < neighboring["previous_km"] or
                    neighboring["next_km"] is not None and
                    Decimal(x.odometer_km) > neighboring["next_km"]):
                    raise HTTPException(422,"Stav tachometru odporuje chronologii vozidla")
                inserted = conn.execute(
                    """INSERT INTO fuel_entries
                       (id,vehicle_id,created_by_account_id,fueled_at,odometer_km,
                        fuel_type,quantity,quantity_unit,price_per_unit,total_cost,
                        currency_code,is_full_tank,note,energy_type,fuel_grade,
                        premium_fuel,fuel_brand,is_free,level_before,level_after,
                        duration_minutes,place,payment_method,driver_account_id,
                        energy_source_id)
                       VALUES (%s,%s,%s,%s,%s,%s,%s,%s,%s,%s,'CZK',%s,%s,%s,%s,
                               %s,%s,%s,%s,%s,%s,%s,%s,%s,%s)
                       ON CONFLICT (id) DO NOTHING RETURNING id""",
                    (x.id,x.vehicle_id,user["id"],x.filled_at,
                     x.odometer_km,store_type,quantity,unit,per_unit,total,
                     x.full_tank,x.note,x.energy_type,x.fuel_grade,x.premium_fuel,
                     x.fuel_brand,x.is_free,x.level_before,x.level_after,
                     x.duration_minutes,x.place,x.payment_method,driver,source_id)
                ).fetchone()
                created += int(inserted is not None)
                if inserted is not None:
                    conn.execute(
                        """UPDATE vehicles SET
                             odometer_km=GREATEST(odometer_km,%s),
                             updated_at=now(),version=version+1
                           WHERE id=%s AND owner_account_id=%s
                             AND odometer_km<%s""",
                        (x.odometer_km,x.vehicle_id,user["id"],x.odometer_km)
                    )
    return {"created":created}


class ReceiptUpload(BaseModel):
    fuel_entry_id: UUID
    file_name: str = Field(min_length=1, max_length=120)
    mime_type: str = Field(pattern=r"^(image/jpeg|image/png|application/pdf)$")
    data_base64: str = Field(min_length=1, max_length=7000000)


def require_owned_fuel(conn: psycopg.Connection, fuel_id: UUID, account_id: UUID):
    row = conn.execute(
        """SELECT f.id FROM fuel_entries f
           JOIN vehicles v ON v.id=f.vehicle_id
           JOIN vehicle_effective_state st ON st.vehicle_id=v.id
           WHERE f.id=%s AND v.owner_account_id=%s AND v.deleted_at IS NULL
             AND f.deleted_at IS NULL AND st.owner_can_interact""",
        (fuel_id,account_id)
    ).fetchone()
    if not row:
        raise HTTPException(404,"Tankování nebylo nalezeno nebo není dostupné")


@app.post("/fuel/receipt")
def upload_receipt(data: ReceiptUpload, user: dict = Depends(require_user)):
    try:
        content = base64.b64decode(data.data_base64,validate=True)
    except (binascii.Error,ValueError):
        raise HTTPException(422,"Neplatná data přílohy") from None
    if not 1 <= len(content) <= 5*1024*1024:
        raise HTTPException(413,"Účtenka je příliš velká (maximálně 5 MB)")
    with app.state.pool.connection() as conn:
        with conn.transaction():
            require_owned_fuel(conn,data.fuel_entry_id,user["id"])
            existing = conn.execute(
                "SELECT content FROM fuel_receipts WHERE fuel_entry_id=%s FOR UPDATE",
                (data.fuel_entry_id,)
            ).fetchone()
            if existing:
                if hashlib.sha256(bytes(existing["content"])).digest() != hashlib.sha256(content).digest():
                    raise HTTPException(409,"K tankování už patří jiná účtenka")
                return {"saved":True}
            conn.execute(
                """INSERT INTO fuel_receipts
                   (fuel_entry_id,file_name,mime_type,content)
                   VALUES (%s,%s,%s,%s)""",
                (data.fuel_entry_id,data.file_name,data.mime_type,content)
            )
    return {"saved":True}


@app.get("/fuel/receipts")
def list_receipts(user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        rows = conn.execute(
            """SELECT r.fuel_entry_id FROM fuel_receipts r
               JOIN fuel_entries f ON f.id=r.fuel_entry_id
               JOIN vehicles v ON v.id=f.vehicle_id
               JOIN vehicle_effective_state st ON st.vehicle_id=v.id
               WHERE v.owner_account_id=%s AND st.owner_can_interact
                 AND v.deleted_at IS NULL AND f.deleted_at IS NULL""",
            (user["id"],)
        ).fetchall()
    return {"fuel_entry_ids":[str(r["fuel_entry_id"]) for r in rows]}


@app.get("/fuel/receipt/{fuel_entry_id}")
def download_receipt(fuel_entry_id: UUID, user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        require_owned_fuel(conn,fuel_entry_id,user["id"])
        row = conn.execute(
            "SELECT file_name,mime_type,content FROM fuel_receipts WHERE fuel_entry_id=%s",
            (fuel_entry_id,)
        ).fetchone()
    if not row:
        raise HTTPException(404,"Příloha nebyla nalezena")
    return {"file_name":row["file_name"],"mime_type":row["mime_type"],
            "data_base64":base64.b64encode(bytes(row["content"])).decode("ascii")}


# Service notebook v2. Immutable, owner-scoped, idempotent sync.
class ServicePartInput(BaseModel):
    id: UUID
    label: str = Field(min_length=1, max_length=200)
    amount: str = Field(default="", max_length=100)
    price_cents: int | None = Field(default=None, ge=0)
    position: int = Field(ge=0, le=999)


class ServiceActionInput(BaseModel):
    id: UUID
    name: str = Field(min_length=1, max_length=120)
    final_price_cents: int | None = Field(default=None, ge=0)
    manual_price: bool = False
    position: int = Field(ge=0, le=999)
    parts: list[ServicePartInput] = Field(default_factory=list, max_length=100)


class ServiceEventInput(BaseModel):
    id: UUID
    vehicle_id: UUID
    performed_at: datetime
    odometer_km: int = Field(ge=0)
    place: str = Field(default="", max_length=300)
    note: str = Field(default="", max_length=4000)
    actions: list[ServiceActionInput] = Field(min_length=1, max_length=100)


class ServiceSyncInput(BaseModel):
    events: list[ServiceEventInput] = Field(default_factory=list, max_length=50)


class ServiceCustomInput(BaseModel):
    name: str = Field(min_length=1, max_length=120)


@app.get("/service/catalog")
def get_custom_services(user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        rows = conn.execute(
            "SELECT id, name FROM service_custom_actions "
            "WHERE owner_account_id=%s ORDER BY lower(name)", (user["id"],)
        ).fetchall()
    return {"actions":[{"id":str(r["id"]),"name":r["name"]} for r in rows]}


@app.post("/service/catalog")
def add_custom_service(data: ServiceCustomInput, user: dict = Depends(require_user)):
    name = data.name.strip()
    if not name:
        raise HTTPException(422, "Prázdný servisní úkon")
    with app.state.pool.connection() as conn:
        with conn.transaction():
            row = conn.execute(
                """INSERT INTO service_custom_actions(owner_account_id,name)
                   VALUES (%s,%s) ON CONFLICT(owner_account_id,name)
                   DO UPDATE SET name=EXCLUDED.name RETURNING id""",
                (user["id"],name)
            ).fetchone()
    return {"id":str(row["id"]),"name":name}


@app.get("/service/sync")
def download_service(user: dict = Depends(require_user)):
    with app.state.pool.connection() as conn:
        records = conn.execute(
            """SELECT sr.id,sr.vehicle_id,sr.performed_at,sr.odometer_km,
                      sr.place,sr.description
                 FROM service_records sr
                 JOIN vehicles v ON v.id=sr.vehicle_id
                 JOIN vehicle_effective_state st ON st.vehicle_id=v.id
                WHERE v.owner_account_id=%s AND st.owner_can_interact
                  AND sr.deleted_at IS NULL AND sr.source_type IN ('OWNER','DRIVER')
                ORDER BY sr.performed_at,sr.id""",
            (user["id"],)
        ).fetchall()
        record_ids = [r["id"] for r in records]
        actions = conn.execute(
            """SELECT id,service_record_id,catalog_name,final_price,manual_price,position
                 FROM service_record_actions WHERE service_record_id=ANY(%s)
                ORDER BY position""", (record_ids,)
        ).fetchall() if record_ids else []
        action_ids = [a["id"] for a in actions]
        parts = conn.execute(
            """SELECT id,action_id,label,quantity_label,price,position
                 FROM service_record_action_parts WHERE action_id=ANY(%s)
                ORDER BY position""", (action_ids,)
        ).fetchall() if action_ids else []
    def to_cents(value):
        return int((value * 100).to_integral_value(rounding=ROUND_HALF_UP)) if value is not None else None
    actions_by_record = {}
    for a in actions:
        actions_by_record.setdefault(a["service_record_id"],[]).append({
            "id":str(a["id"]),"name":a["catalog_name"],
            "final_price_cents":to_cents(a["final_price"]),
            "manual_price":a["manual_price"],"position":a["position"],
            "parts":[{
                "id":str(p["id"]),"label":p["label"],"amount":p["quantity_label"],
                "price_cents":to_cents(p["price"]),"position":p["position"]
            } for p in parts if p["action_id"]==a["id"]]
        })
    return {"events":[{
        "id":str(r["id"]),"vehicle_id":str(r["vehicle_id"]),
        "performed_at":r["performed_at"].isoformat(),
        "odometer_km":int(r["odometer_km"] or 0),
        "place":r["place"],"note":r["description"] or "",
        "actions":actions_by_record.get(r["id"],[])
    } for r in records]}


@app.post("/service/sync")
def upload_service(data: ServiceSyncInput, user: dict = Depends(require_user)):
    events = data.events
    if len({e.id for e in events}) != len(events):
        raise HTTPException(422, "Duplicitní servisní událost")
    for event in events:
        if len({a.id for a in event.actions}) != len(event.actions) or (
            len({a.position for a in event.actions}) != len(event.actions)):
            raise HTTPException(422, "Duplicitní servisní úkon")
        for action in event.actions:
            if len({p.id for p in action.parts}) != len(action.parts) or (
                len({p.position for p in action.parts}) != len(action.parts)):
                raise HTTPException(422, "Duplicitní servisní položka")
            if not action.manual_price and action.parts:
                defined = [p.price_cents for p in action.parts if p.price_cents is not None]
                expected = sum(defined) if defined else None
                if action.final_price_cents != expected:
                    raise HTTPException(422, "Cena úkonu neodpovídá součtu položek")
    if not events:
        return {"created":0}
    with app.state.pool.connection() as conn:
        with conn.transaction():
            vehicle_ids = list({e.vehicle_id for e in events})
            allowed = conn.execute(
                """SELECT v.id FROM vehicles v
                   JOIN vehicle_effective_state st ON st.vehicle_id=v.id
                  WHERE v.id=ANY(%s) AND v.owner_account_id=%s
                    AND v.deleted_at IS NULL AND st.owner_can_interact""",
                (vehicle_ids,user["id"])
            ).fetchall()
            if {r["id"] for r in allowed} != set(vehicle_ids):
                raise HTTPException(403, "Nemáte oprávnění pro servis vozidla")
            existing_ids = [e.id for e in events]
            prior = conn.execute(
                """SELECT sr.id,sr.vehicle_id,v.owner_account_id,sr.source_type
                     FROM service_records sr JOIN vehicles v ON v.id=sr.vehicle_id
                    WHERE sr.id=ANY(%s)""", (existing_ids,)
            ).fetchall()
            prior_map = {r["id"]:r for r in prior}
            for e in events:
                p = prior_map.get(e.id)
                if p and (p["vehicle_id"] != e.vehicle_id or
                          p["owner_account_id"] != user["id"] or
                          p["source_type"] != "OWNER"):
                    raise HTTPException(409, "Kolize ID servisní události")
            created = 0
            for e in events:
                if e.id in prior_map:
                    continue  # immutable replay, no duplicates
                amount = sum((a.final_price_cents or 0) for a in e.actions)
                conn.execute(
                    """INSERT INTO service_records
                       (id,vehicle_id,created_by_account_id,source_type,
                        performed_at,odometer_km,workshop_name,title,description,
                        total_cost,currency_code,place)
                       VALUES (%s,%s,%s,'OWNER',%s,%s,%s,%s,%s,%s,'CZK',%s)""",
                    (e.id,e.vehicle_id,user["id"],e.performed_at,e.odometer_km,
                     e.place or None,e.actions[0].name,e.note,Decimal(amount)/100,e.place)
                )
                for a in e.actions:
                    conn.execute(
                        """INSERT INTO service_record_actions
                           (id,service_record_id,catalog_name,final_price,
                            manual_price,position)
                           VALUES (%s,%s,%s,%s,%s,%s)""",
                        (a.id,e.id,a.name,
                         Decimal(a.final_price_cents)/100 if a.final_price_cents is not None else None,
                         a.manual_price,a.position)
                    )
                    for p in a.parts:
                        conn.execute(
                            """INSERT INTO service_record_action_parts
                               (id,action_id,label,quantity_label,price,position)
                               VALUES (%s,%s,%s,%s,%s,%s)""",
                            (p.id,a.id,p.label,p.amount,
                             Decimal(p.price_cents)/100 if p.price_cents is not None else None,
                             p.position)
                        )
                created += 1
    return {"created":created}
