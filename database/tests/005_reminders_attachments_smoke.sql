-- MV Garage 005: smoke tests on disposable PostgreSQL, rollback all fixtures.
BEGIN;
DO $$
DECLARE
 owner_id uuid := gen_random_uuid();
 vehicle_a uuid := gen_random_uuid();
 vehicle_b uuid := gen_random_uuid();
 reminder_id uuid := gen_random_uuid();
 attachment_id uuid := gen_random_uuid();
 service_a uuid := gen_random_uuid();
 service_b uuid := gen_random_uuid();
 rejected boolean;
BEGIN
 INSERT INTO accounts(id,email) VALUES(owner_id,owner_id::text||'@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary) VALUES
 (vehicle_a,owner_id,'A',true),(vehicle_b,owner_id,'B',false);

 INSERT INTO service_reminders(id,vehicle_id,created_by_account_id,title,due_at,
  repeat_interval_months,remind_days_before)
 VALUES(reminder_id,vehicle_a,owner_id,'Annual inspection',now()+interval '1 year',12,30);
 INSERT INTO reminder_notifications(reminder_id,recipient_account_id,channel,
  deduplication_key,scheduled_at)
 VALUES(reminder_id,owner_id,'IN_APP','first-warning',now());
 rejected := false;
 BEGIN
  INSERT INTO reminder_notifications(reminder_id,recipient_account_id,channel,
   deduplication_key,scheduled_at)
  VALUES(reminder_id,owner_id,'IN_APP','first-warning',now());
 EXCEPTION WHEN unique_violation THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Notification dedupe violated'; END IF;
 rejected := false;
 BEGIN
  INSERT INTO service_reminders(vehicle_id,created_by_account_id,title)
  VALUES(vehicle_a,owner_id,'Missing due target');
 EXCEPTION WHEN check_violation THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Reminder without due target accepted'; END IF;

 INSERT INTO service_records(id,vehicle_id,created_by_account_id,source_type,performed_at,title)
 VALUES
 (service_a,vehicle_a,owner_id,'OWNER',now(),'Oil service A'),
 (service_b,vehicle_b,owner_id,'OWNER',now(),'Oil service B');
 INSERT INTO attachments(id,vehicle_id,uploaded_by_account_id,storage_key,
 original_file_name,mime_type,byte_size,upload_status)
 VALUES(attachment_id,vehicle_a,owner_id,'test/'||attachment_id::text,'invoice.pdf',
 'application/pdf',512,'AVAILABLE');
 INSERT INTO attachment_service_records(attachment_id,service_record_id,vehicle_id)
 VALUES(attachment_id,service_a,vehicle_a);
 rejected := false;
 BEGIN
  INSERT INTO attachment_service_records(attachment_id,service_record_id,vehicle_id)
  VALUES(attachment_id,service_b,vehicle_a);
 EXCEPTION WHEN foreign_key_violation THEN rejected := true;
 END;
 IF NOT rejected THEN RAISE EXCEPTION 'Cross-vehicle attachment was accepted'; END IF;
 RAISE NOTICE '005 smoke tests passed';
END $$;
ROLLBACK;
