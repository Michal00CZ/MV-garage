-- Apply migrations 001..006 before running this test in a disposable database.
BEGIN;
DO $$
DECLARE a uuid := gen_random_uuid();
        d uuid := gen_random_uuid();
        b uuid := gen_random_uuid();
        car uuid := gen_random_uuid();
        p text;
        owner_enabled boolean;
BEGIN
 INSERT INTO accounts(id,email) VALUES (a,a::text||'@test.local');
 INSERT INTO sync_devices(id,account_id,platform) VALUES (d,a,'ANDROID');
 INSERT INTO local_import_batches(id,account_id,device_id) VALUES (b,a,d);
 INSERT INTO vehicles(id,owner_account_id,name,is_primary) VALUES (car,a,'Test car',true);

 INSERT INTO local_import_id_map(account_id,device_id,entity_type,local_id,server_id,import_batch_id)
 VALUES (a,d,'VEHICLE','local-1',car,b);
 -- Retry must be safe and must map to the same object.
 INSERT INTO local_import_id_map(account_id,device_id,entity_type,local_id,server_id,import_batch_id)
 VALUES (a,d,'VEHICLE','local-1',car,b)
 ON CONFLICT (account_id,device_id,entity_type,local_id) DO NOTHING;
 IF (SELECT count(*) FROM local_import_id_map WHERE account_id=a) <> 1 THEN
   RAISE EXCEPTION 'Import retry created duplicate map';
 END IF;

 INSERT INTO sync_mutations(account_id,device_id,mutation_id,entity_type,entity_id,operation,status,resulting_version)
 VALUES (a,d,gen_random_uuid(),'VEHICLE',car,'CREATE','APPLIED',1);

 SELECT plan_code INTO p FROM account_effective_plan WHERE account_id=a;
 IF p <> 'FREE' THEN RAISE EXCEPTION 'New account must be Free'; END IF;

 INSERT INTO fleet_entitlements(account_id,paid_vehicle_limit) VALUES (a,3);
 INSERT INTO account_plan_grants(account_id,plan_code,valid_until)
 VALUES (a,'FLEET',now()+interval '1 day');
 SELECT plan_code INTO p FROM account_effective_plan WHERE account_id=a;
 IF p <> 'FLEET' THEN RAISE EXCEPTION 'Valid Fleet plan unavailable'; END IF;
 SELECT owner_can_interact INTO owner_enabled FROM vehicle_effective_state WHERE vehicle_id=car;
 IF NOT owner_enabled THEN RAISE EXCEPTION 'Fleet car not interactive'; END IF;

 UPDATE fleet_entitlements SET billing_status='SUSPENDED' WHERE account_id=a;
 SELECT plan_code INTO p FROM account_effective_plan WHERE account_id=a;
 IF p <> 'FREE' THEN RAISE EXCEPTION 'Suspended Fleet should fall back to Free'; END IF;
 IF NOT EXISTS (SELECT 1 FROM vehicles WHERE id=car) THEN
   RAISE EXCEPTION 'Downgrade deleted data';
 END IF;
 RAISE NOTICE '006 accounts/import/Fleet smoke passed';
END $$;
ROLLBACK;
