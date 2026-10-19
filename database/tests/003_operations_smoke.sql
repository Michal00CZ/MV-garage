-- MV Garage 003 integrity smoke test; execute after 001-003 on disposable DB.
BEGIN;
DO $smoke_003_block$
<<smoke_003>>
DECLARE
 owner_id uuid := gen_random_uuid();
 driver_id uuid := gen_random_uuid();
 vehicle_id uuid := gen_random_uuid();
 fuel_id uuid := gen_random_uuid();
 category_id uuid;
 n integer;
BEGIN
 INSERT INTO accounts(id,email) VALUES
 (owner_id,owner_id::text || '@test.local'),
 (driver_id,driver_id::text || '@test.local');
 INSERT INTO vehicles(id,owner_account_id,name,is_primary)
 VALUES(vehicle_id,owner_id,'Operation test car',true);
 SELECT id INTO category_id FROM expense_categories WHERE code='PARKING' AND owner_account_id IS NULL;
 IF category_id IS NULL THEN RAISE EXCEPTION 'Missing built-in expense categories'; END IF;
 -- The driver and owner write to the same ledger, distinguished by author.
 INSERT INTO fuel_entries(id,vehicle_id,created_by_account_id,fueled_at,
    odometer_km,fuel_type,quantity,quantity_unit,price_per_unit,total_cost,is_full_tank)
 VALUES(fuel_id,vehicle_id,driver_id,now(),10000,'PETROL',40,'L',38.5,1540,true);
 INSERT INTO fuel_entries(vehicle_id,created_by_account_id,fueled_at,
    odometer_km,fuel_type,quantity,quantity_unit,price_per_unit,total_cost,is_full_tank)
 VALUES(vehicle_id,owner_id,now(),10500,'PETROL',30,'L',38.5,1155,true);
 -- Explicit alias avoids ambiguity with the local vehicle_id variable.
 SELECT count(*) INTO n FROM fuel_entries f WHERE f.vehicle_id = smoke_003.vehicle_id;
 IF n <> 2 THEN RAISE EXCEPTION 'Expected two fuel entries in one shared vehicle ledger'; END IF;
 INSERT INTO odometer_readings(vehicle_id,created_by_account_id,recorded_at,odometer_km)
 VALUES(vehicle_id,owner_id,now(),10500);
 INSERT INTO expenses(vehicle_id,created_by_account_id,category_id,incurred_at,title,amount)
 VALUES(vehicle_id,owner_id,category_id,now(),'Parking',25);
 BEGIN
  INSERT INTO fuel_entries(vehicle_id,created_by_account_id,fueled_at,
    odometer_km,fuel_type,quantity,quantity_unit,price_per_unit,total_cost)
  VALUES(vehicle_id,owner_id,now(),10600,'PETROL',-2,'L',39,0);
  RAISE EXCEPTION 'Negative volume must be rejected';
 EXCEPTION WHEN check_violation THEN NULL;
 END;
 BEGIN
  INSERT INTO expenses(vehicle_id,created_by_account_id,category_id,incurred_at,title,amount)
  VALUES(vehicle_id,owner_id,category_id,now(),'Bad',-1);
  RAISE EXCEPTION 'Negative expense must be rejected';
 EXCEPTION WHEN check_violation THEN NULL;
 END;
 RAISE NOTICE '003 smoke tests passed';
END $smoke_003_block$;
ROLLBACK;
