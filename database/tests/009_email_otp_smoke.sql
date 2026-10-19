-- Apply ONLY to disposable or correctly migrated database; rolls back fixtures.
BEGIN;
DO $$
DECLARE a uuid:=gen_random_uuid(); c uuid:=gen_random_uuid();
BEGIN
 INSERT INTO accounts(id,email) VALUES(a,a::text||'@test.local');
 INSERT INTO auth_email_challenges(id,account_id,token_sha256,code_hmac,expires_at)
 VALUES(c,a,repeat('a',64),repeat('b',64),now()+interval '10 minutes');
 UPDATE auth_email_challenges
 SET failed_attempts=failed_attempts+1 WHERE id=c;
 IF (SELECT failed_attempts FROM auth_email_challenges WHERE id=c) <> 1 THEN
   RAISE EXCEPTION 'OTP attempts not persisted';
 END IF;
 UPDATE auth_email_challenges SET consumed_at=now() WHERE id=c;
 IF NOT EXISTS(SELECT 1 FROM auth_email_challenges WHERE id=c AND consumed_at IS NOT NULL) THEN
   RAISE EXCEPTION 'OTP not consumed';
 END IF;
 RAISE NOTICE '009 smoke passed';
END $$;
ROLLBACK;
