DO $$
BEGIN
    IF upper(current_schema()) LIKE '%\_ADMIN' ESCAPE '\' OR current_schema() = 'public' THEN
        RETURN;
    END IF;

    ALTER TABLE social_beneficiary
        ADD COLUMN linked_person_id uuid,
        ADD CONSTRAINT social_beneficiary_linked_person_fk
            FOREIGN KEY (linked_person_id) REFERENCES person (id) ON DELETE SET NULL;

    CREATE INDEX social_beneficiary_linked_person_idx
        ON social_beneficiary (linked_person_id)
        WHERE linked_person_id IS NOT NULL;
END $$;
