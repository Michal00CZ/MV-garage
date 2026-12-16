-- Run after migration 013. Every test fixture is rolled back.
\\set ON_ERROR_STOP on
BEGIN;
DO $$
DECLARE
 v_owner uuid := gen_random_uuid();
 v_vehicle uuid := gen_random_uuid();
 v_event uuid := gen_random_uuid();
 v_action uuid := gen_random_uuid();
 v_workshop_event uuid := gen_random_uuid();
 rejected boolean := false;
BEGIN
 INSERT INTO accounts(id,email) VALUES(v_owner,v_owner::text || '@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary)
 VALUES(v_vehicle,v_owner,'013 test vehicle',true);
 INSERT INTO service_records(id,vehicle_id,created_by_account_id,source_type,
   performed_at,title,place,total_cost)
 VALUES(v_event,v_vehicle,v_owner,'OWNER',now(),'Oil service','Garáž',1200);
 INSERT INTO service_custom_actions(owner_account_id,name)
 VALUES(v_owner,'Výměna oleje');
 INSERT INTO service_record_actions(id,service_record_id,catalog_name,
   final_price,manual_price,position)
 VALUES(v_action,v_event,'Výměna oleje',1200,false,0);
 INSERT INTO service_record_action_parts(id,action_id,label,quantity_label,price,position)
 VALUES(gen_random_uuid(),v_action,'Olej','4 l',1200,0);
 IF NOT EXISTS(SELECT 1 FROM service_record_action_parts p WHERE p.action_id=v_action) THEN
   RAISE EXCEPTION 'Missing itemized service part';
 END IF;
 INSERT INTO service_records(id,vehicle_id,source_type,verification_status,
   source_workshop_id,source_work_order_id,performed_at,title,total_cost)
 VALUES(v_workshop_event,v_vehicle,'WORKSHOP','WORKSHOP_CONFIRMED',
   gen_random_uuid(),gen_random_uuid(),now(),'Workshop service',1000);
 BEGIN
   INSERT INTO service_record_actions(id,service_record_id,catalog_name,position)
   VALUES(gen_random_uuid(),v_workshop_event,'Unauthorized',0);
 EXCEPTION WHEN raise_exception THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Workshop action protection bypassed'; END IF;
 RAISE NOTICE 'Migration 013 smoke tests passed';
END $$;
ROLLBACK;
