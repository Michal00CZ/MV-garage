-- Run after migrations 001-008 on disposable PostgreSQL DB.
BEGIN;
DO $$
DECLARE user_id uuid := gen_random_uuid();
        challenge_id uuid := gen_random_uuid();
        session_id uuid := gen_random_uuid();
        hash text := repeat('a',64);
BEGIN
 INSERT INTO accounts(id,email) VALUES(user_id,user_id::text||'@test.local');
 INSERT INTO account_password_credentials(account_id,password_hash)
 VALUES(user_id,repeat('argon',10));
 INSERT INTO auth_email_challenges(id,account_id,token_sha256,expires_at)
 VALUES(challenge_id,user_id,hash,now()+interval '30 minutes');
 INSERT INTO auth_login_throttle(email_sha256,attempts)
 VALUES(repeat('b',64),2);
 INSERT INTO account_sessions(id,account_id,token_sha256,expires_at)
 VALUES(session_id,user_id,repeat('c',64),now()+interval '7 days');
 IF NOT EXISTS(SELECT 1 FROM auth_email_challenges WHERE id=challenge_id AND consumed_at IS NULL) THEN
   RAISE EXCEPTION 'Challenge missing';
 END IF;
 UPDATE account_password_credentials SET email_verified_at=now() WHERE account_id=user_id;
 IF NOT EXISTS(SELECT 1 FROM account_password_credentials WHERE email_verified_at IS NOT NULL) THEN
   RAISE EXCEPTION 'Verification state missing';
 END IF;
 UPDATE account_sessions SET revoked_at=now() WHERE id=session_id;
 IF NOT EXISTS(SELECT 1 FROM account_sessions WHERE id=session_id AND revoked_at IS NOT NULL) THEN
   RAISE EXCEPTION 'Session revocation failed';
 END IF;
 RAISE NOTICE '008 smoke checks passed';
END $$;
ROLLBACK;
