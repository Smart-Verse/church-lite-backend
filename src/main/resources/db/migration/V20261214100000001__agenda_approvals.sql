DO $$
BEGIN
    IF upper(current_schema()) LIKE '%\_ADMIN' ESCAPE '\' THEN
        CREATE TABLE public_agenda_link (
            id uuid PRIMARY KEY,
            tenant varchar(255) NOT NULL UNIQUE,
            token uuid NOT NULL UNIQUE,
            active boolean NOT NULL DEFAULT true,
            created_at timestamp NOT NULL,
            rotated_at timestamp
        );
        RETURN;
    END IF;
    IF current_schema() = 'public' THEN
        RETURN;
    END IF;

    CREATE TABLE church_space (
        id uuid PRIMARY KEY,
        name varchar(160) NOT NULL CHECK (btrim(name) <> ''),
        description text,
        capacity integer NOT NULL DEFAULT 0 CHECK (capacity >= 0),
        color varchar(7) NOT NULL CHECK (color ~ '^#[0-9a-fA-F]{6}$'),
        active boolean NOT NULL DEFAULT true
    );
    CREATE UNIQUE INDEX uk_church_space_name ON church_space (lower(name));

    CREATE TABLE agenda_approver (
        id uuid PRIMARY KEY,
        person_member uuid NOT NULL UNIQUE REFERENCES person_member ON DELETE CASCADE,
        access_user_hash uuid NOT NULL,
        appointed_by_access_id uuid NOT NULL,
        appointed_at timestamp NOT NULL,
        active boolean NOT NULL DEFAULT true
    );

    ALTER TABLE church_configuration ADD COLUMN public_agenda_enabled boolean NOT NULL DEFAULT true;

    ALTER TABLE appointments
        ALTER COLUMN user_configuration DROP NOT NULL,
        ADD COLUMN church_space uuid REFERENCES church_space,
        ADD COLUMN ministry uuid REFERENCES ministry,
        ADD COLUMN reserve_all_spaces boolean NOT NULL DEFAULT false,
        ADD COLUMN approval_status integer NOT NULL DEFAULT 0 CHECK (approval_status IN (0,1,2)),
        ADD COLUMN public_event boolean NOT NULL DEFAULT true,
        ADD COLUMN requested_by_access_id uuid,
        ADD COLUMN reviewed_by_access_id uuid,
        ADD COLUMN reviewed_at timestamp,
        ADD COLUMN rejection_reason varchar(500);

    CREATE INDEX ix_agenda_active_range ON appointments (approval_status, status, initial_date, final_date);
    CREATE INDEX ix_agenda_requester ON appointments (requested_by_access_id, initial_date);

    ALTER TABLE notification
        ALTER COLUMN recipient DROP NOT NULL,
        ADD COLUMN recipient_access_id uuid,
        ADD CONSTRAINT ck_notification_recipient CHECK (recipient IS NOT NULL OR recipient_access_id IS NOT NULL);

    CREATE INDEX ix_notification_access_unread ON notification (recipient_access_id, read_at, created_at);
END $$;
