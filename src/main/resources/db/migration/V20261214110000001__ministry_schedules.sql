DO $$
BEGIN
    IF upper(current_schema()) LIKE '%\_ADMIN' ESCAPE '\' OR current_schema() = 'public' THEN
        RETURN;
    END IF;

    CREATE TABLE ministry_skill (
        id uuid PRIMARY KEY,
        ministry uuid NOT NULL REFERENCES ministry ON DELETE CASCADE,
        name varchar(120) NOT NULL CHECK (btrim(name) <> ''),
        description varchar(500),
        active boolean NOT NULL DEFAULT true
    );
    CREATE UNIQUE INDEX uk_ministry_skill_name ON ministry_skill (ministry, lower(name));

    CREATE TABLE ministry_member_skill (
        id uuid PRIMARY KEY,
        ministry_member uuid NOT NULL REFERENCES ministry_member ON DELETE CASCADE,
        ministry_skill uuid NOT NULL REFERENCES ministry_skill ON DELETE CASCADE,
        UNIQUE (ministry_member, ministry_skill)
    );

    CREATE TABLE service_schedule (
        id uuid PRIMARY KEY,
        appointment uuid NOT NULL REFERENCES appointments,
        ministry uuid NOT NULL REFERENCES ministry,
        status integer NOT NULL DEFAULT 0 CHECK (status IN (0,1,2)),
        arrival_time varchar(5) CHECK (arrival_time ~ '^([01][0-9]|2[0-3]):[0-5][0-9]$'),
        notes varchar(1000),
        created_by_access_id uuid NOT NULL,
        published_at timestamp,
        UNIQUE (appointment, ministry)
    );

    CREATE TABLE service_schedule_assignment (
        id uuid PRIMARY KEY,
        schedule uuid NOT NULL REFERENCES service_schedule ON DELETE CASCADE,
        person_member uuid NOT NULL REFERENCES person_member,
        ministry_skill uuid REFERENCES ministry_skill,
        confirmation_status integer NOT NULL DEFAULT 0 CHECK (confirmation_status IN (0,1,2,3)),
        responded_at timestamp,
        decline_reason varchar(500),
        assigned_by_access_id uuid NOT NULL,
        assigned_at timestamp NOT NULL
    );
    CREATE UNIQUE INDEX uk_schedule_active_member ON service_schedule_assignment (schedule, person_member)
        WHERE confirmation_status IN (0,1,3);
    CREATE INDEX ix_schedule_assigned_member ON service_schedule_assignment (person_member, confirmation_status);

    CREATE TABLE member_unavailability (
        id uuid PRIMARY KEY,
        person_member uuid NOT NULL REFERENCES person_member ON DELETE CASCADE,
        start_date date NOT NULL,
        end_date date NOT NULL CHECK (end_date >= start_date),
        reason varchar(500),
        created_at timestamp NOT NULL
    );
    CREATE INDEX ix_member_unavailability_dates ON member_unavailability (person_member, start_date, end_date);

    CREATE TABLE schedule_swap_request (
        id uuid PRIMARY KEY,
        assignment uuid NOT NULL REFERENCES service_schedule_assignment ON DELETE CASCADE,
        requester_member uuid NOT NULL REFERENCES person_member,
        target_member uuid REFERENCES person_member,
        status integer NOT NULL DEFAULT 0 CHECK (status IN (0,1,2,3,4)),
        original_status integer NOT NULL CHECK (original_status IN (0,1)),
        reason varchar(500),
        peer_responded_at timestamp,
        leader_reviewed_by_access_id uuid,
        leader_reviewed_at timestamp,
        leader_note varchar(500),
        created_at timestamp NOT NULL
    );
    CREATE UNIQUE INDEX uk_schedule_open_swap ON schedule_swap_request (assignment) WHERE status IN (0,1);
    CREATE INDEX ix_schedule_swap_requester ON schedule_swap_request (requester_member, status);
    CREATE INDEX ix_schedule_swap_target ON schedule_swap_request (target_member, status);
END $$;
