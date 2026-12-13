DO $$
BEGIN
    IF upper(current_schema()) LIKE '%\_ADMIN' ESCAPE '\' OR current_schema() = 'public' THEN
        RETURN;
    END IF;

    CREATE TABLE social_stock_category (
        id uuid PRIMARY KEY,
        name varchar(255) NOT NULL CHECK (btrim(name) <> ''),
        description text,
        active boolean NOT NULL DEFAULT true
    );

    CREATE TABLE social_stock_item (
        id uuid PRIMARY KEY,
        category uuid NOT NULL REFERENCES social_stock_category,
        name varchar(255) NOT NULL CHECK (btrim(name) <> ''),
        unit integer NOT NULL CHECK (unit BETWEEN 0 AND 7),
        minimum_quantity numeric(15,3) NOT NULL CHECK (minimum_quantity >= 0),
        current_quantity numeric(15,3) NOT NULL DEFAULT 0 CHECK (current_quantity >= 0),
        tracks_expiration boolean NOT NULL DEFAULT false,
        publish_to_social_when_low boolean NOT NULL DEFAULT false,
        notes text,
        last_social_alert_at timestamp,
        active boolean NOT NULL DEFAULT true
    );

    CREATE TABLE social_stock_batch (
        id uuid PRIMARY KEY,
        item uuid NOT NULL REFERENCES social_stock_item,
        expiration_date date NOT NULL,
        initial_quantity numeric(15,3) NOT NULL CHECK (initial_quantity > 0),
        remaining_quantity numeric(15,3) NOT NULL CHECK (remaining_quantity BETWEEN 0 AND initial_quantity),
        received_at timestamp NOT NULL,
        source_description text
    );
    CREATE INDEX social_stock_batch_fefo_idx ON social_stock_batch (item, expiration_date, received_at)
        WHERE remaining_quantity > 0;

    CREATE TABLE social_beneficiary (
        id uuid PRIMARY KEY,
        responsible_name varchar(255) NOT NULL CHECK (btrim(responsible_name) <> ''),
        phone varchar(80),
        neighborhood varchar(255),
        address text,
        family_members_count integer CHECK (family_members_count > 0),
        notes text,
        active boolean NOT NULL DEFAULT true
    );

    CREATE TABLE social_stock_movement (
        id uuid PRIMARY KEY,
        item uuid NOT NULL REFERENCES social_stock_item,
        batch uuid REFERENCES social_stock_batch,
        movement_type integer NOT NULL CHECK (movement_type BETWEEN 0 AND 3),
        reason_type integer NOT NULL CHECK (reason_type BETWEEN 0 AND 7),
        quantity numeric(15,3) NOT NULL CHECK (quantity <> 0 AND (movement_type = 2 OR quantity > 0)),
        movement_date date NOT NULL,
        beneficiary uuid REFERENCES social_beneficiary,
        notes text,
        created_by_access_id uuid NOT NULL
    );
    CREATE INDEX social_stock_movement_item_idx ON social_stock_movement (item, movement_date DESC);
    CREATE INDEX social_stock_movement_beneficiary_idx ON social_stock_movement (beneficiary, movement_date DESC);
    CREATE INDEX social_stock_movement_date_idx ON social_stock_movement (movement_date DESC, id);

    CREATE TABLE social_stock_settings (
        id uuid PRIMARY KEY CHECK (id = '8de21021-c87a-442c-b9dd-e1ffc1ca12ac'),
        expiration_warning_days integer NOT NULL CHECK (expiration_warning_days BETWEEN 0 AND 365),
        show_needs_in_member_portal boolean NOT NULL,
        auto_publish_social_feed boolean NOT NULL,
        auto_publish_cooldown_hours integer NOT NULL CHECK (auto_publish_cooldown_hours BETWEEN 1 AND 8760),
        auto_publish_template text NOT NULL CHECK (length(auto_publish_template) BETWEEN 1 AND 3000),
        auto_publish_author_access_id uuid
    );
    INSERT INTO social_stock_settings VALUES
        ('8de21021-c87a-442c-b9dd-e1ffc1ca12ac', 30, false, false, 24,
         E'A Assistência Social da {{igreja}} precisa de:\n{{itens}}\nObrigado por ajudar!', NULL);

    CREATE TABLE social_stock_outbox (
        id uuid PRIMARY KEY,
        author_access_id uuid NOT NULL,
        content text NOT NULL CHECK (length(content) BETWEEN 1 AND 3000),
        occurred_at timestamp NOT NULL
    );
    CREATE INDEX social_stock_outbox_age_idx ON social_stock_outbox (occurred_at, id);
END $$;
