-- Execute after migrations 001-004 in a disposable database.
BEGIN;
DO $$
DECLARE
 owner_id uuid := gen_random_uuid();
 car_id uuid := gen_random_uuid();
 manual_id uuid := gen_random_uuid();
 office_id uuid := gen_random_uuid();
 item_id uuid := gen_random_uuid();
 rejected boolean;
BEGIN
 INSERT INTO accounts(id,email) VALUES(owner_id,owner_id::text||'@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary)
 VALUES(car_id,owner_id,'Service test car',true);
 INSERT INTO service_records(id,vehicle_id,created_by_account_id,source_type,
   performed_at,title,total_cost)
 VALUES(manual_id,car_id,owner_id,'OWNER',now(),'Oil changed at home',1250);
 INSERT INTO service_record_items(id,service_record_id,kind,name,quantity,line_total)
 VALUES(item_id,manual_id,'PART','Oil filter',1,250);
 INSERT INTO service_records(id,vehicle_id,source_type,verification_status,
   source_workshop_id,source_work_order_id,performed_at,title,total_cost)
 VALUES(office_id,car_id,'WORKSHOP','WORKSHOP_CONFIRMED',
   gen_random_uuid(),gen_random_uuid(),now(),'Professional inspection',3500);
 INSERT INTO service_record_notes(service_record_id,author_account_id,note)
 VALUES(office_id,owner_id,'Personal reminder to follow up');
 rejected := false;
 BEGIN
   UPDATE service_records SET title='Tampered'
   WHERE id=office_id;
 EXCEPTION WHEN raise_exception THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Workshop record modification unexpectedly allowed'; END IF;
 rejected := false;
 BEGIN
   INSERT INTO service_records(vehicle_id,created_by_account_id,source_type,
       verification_status,performed_at,title)
   VALUES(car_id,owner_id,'OWNER','WORKSHOP_CONFIRMED',now(),'Fake');
 EXCEPTION WHEN check_violation THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Manually forged verification allowed'; END IF;
 RAISE NOTICE '004 smoke tests passed';
END $$;
ROLLBACK;
