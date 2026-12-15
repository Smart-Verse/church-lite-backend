DO $$
BEGIN
    IF to_regclass('service_schedule_assignment') IS NOT NULL THEN
        ALTER TABLE service_schedule_assignment
            ADD COLUMN replaces_assignment_id uuid UNIQUE REFERENCES service_schedule_assignment(id) ON DELETE SET NULL,
            ADD CONSTRAINT ck_schedule_distinct_replacement CHECK (replaces_assignment_id <> id);
    END IF;
END $$;
