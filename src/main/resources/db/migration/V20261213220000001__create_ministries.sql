DO $$
BEGIN
    IF upper(current_schema()) LIKE '%\_ADMIN' ESCAPE '\' OR current_schema() = 'public' THEN
        RETURN;
    END IF;

    CREATE TABLE ministry (
        id uuid PRIMARY KEY,
        name varchar(255) NOT NULL CHECK (btrim(name) <> ''),
        description text,
        color varchar(7) NOT NULL CHECK (color ~ '^#[0-9a-fA-F]{6}$'),
        active boolean NOT NULL DEFAULT true
    );

    CREATE TABLE ministry_member (
        id uuid PRIMARY KEY,
        ministry uuid NOT NULL REFERENCES ministry ON DELETE CASCADE,
        person_member uuid NOT NULL REFERENCES person_member ON DELETE CASCADE,
        role integer NOT NULL CHECK (role IN (0, 1)),
        active boolean NOT NULL DEFAULT true,
        joined_at timestamp NOT NULL,
        CONSTRAINT uk_ministry_member UNIQUE (ministry, person_member)
    );

    CREATE INDEX ix_ministry_member_person ON ministry_member (person_member);
END $$;
