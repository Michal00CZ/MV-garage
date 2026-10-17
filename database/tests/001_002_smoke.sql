-- Run AFTER both migrations in a disposable PostgreSQL database.
-- Test data are rolled back automatically.
BEGIN;
DO $$
DECLARE owner_id uuid := gen_random_uuid();
        driver_id uuid := gen_random_uuid();
        car1 uuid := gen_random_uuid();
        car2 uuid := gen_random_uuid();
        access_id uuid := gen_random_uuid();
        can_owner boolean;
        can_driver boolean;
BEGIN
 INSERT INTO accounts(id,email) VALUES
 (owner_id, owner_id::text || '@test.local'),
 (driver_id, driver_id::text || '@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary) VALUES
 (car1,owner_id,'Primary test car',true),
 (car2,owner_id,'Premium test car',false);
 INSERT INTO vehicle_access(id,vehicle_id,account_id,invited_by_account_id)
 VALUES (access_id,car2,driver_id,owner_id);
 INSERT INTO vehicle_access_permissions(vehicle_access_id,permission_code)
 VALUES (access_id,'FUEL_CREATE');

 SELECT owner_can_interact, drivers_may_interact INTO can_owner,can_driver
 FROM vehicle_effective_state WHERE vehicle_id = car2;
 IF can_owner OR can_driver THEN RAISE EXCEPTION 'Free must lock secondary cars'; END IF;
 SELECT owner_can_interact INTO can_owner FROM vehicle_effective_state WHERE vehicle_id = car1;
 IF NOT can_owner THEN RAISE EXCEPTION 'Free must retain primary car'; END IF;

 INSERT INTO account_plan_grants(account_id,plan_code,valid_until)
 VALUES(owner_id,'PREMIUM',now() + interval '1 day');
 SELECT owner_can_interact,drivers_may_interact INTO can_owner,can_driver
 FROM vehicle_effective_state WHERE vehicle_id = car2;
 IF NOT can_owner OR NOT can_driver THEN RAISE EXCEPTION 'Premium must unlock secondary cars and driver eligibility'; END IF;

 UPDATE account_plan_grants SET valid_until = now() - interval '1 second',
 valid_from = now() - interval '2 day' WHERE account_id=owner_id;
 SELECT owner_can_interact,drivers_may_interact INTO can_owner,can_driver
 FROM vehicle_effective_state WHERE vehicle_id=car2;
 IF can_owner OR can_driver THEN RAISE EXCEPTION 'Expired Premium must re-lock'; END IF;
 IF NOT EXISTS(SELECT 1 FROM vehicles WHERE id=car2) THEN
   RAISE EXCEPTION 'Downgrade must retain vehicles';
 END IF;
 IF NOT EXISTS(SELECT 1 FROM vehicle_access_permissions
               WHERE vehicle_access_id=access_id AND permission_code='FUEL_CREATE') THEN
   RAISE EXCEPTION 'Downgrade must retain assigned driver permissions';
 END IF;
 RAISE NOTICE 'Smoke tests passed';
END $$;
ROLLBACK;