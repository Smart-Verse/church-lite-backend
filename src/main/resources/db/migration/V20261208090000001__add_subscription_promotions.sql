DO $$
BEGIN
    IF upper(current_schema()) NOT LIKE '%\_ADMIN' ESCAPE '\' THEN
        RETURN;
    END IF;

    CREATE TABLE promotion_code (
        id uuid PRIMARY KEY DEFAULT gen_random_uuid(),
        code varchar(80) NOT NULL,
        plan_id uuid NOT NULL REFERENCES subscription_plan (id),
        billing_cycle integer NOT NULL CHECK (billing_cycle BETWEEN 0 AND 2),
        discount_percentage integer NOT NULL CHECK (discount_percentage BETWEEN 1 AND 100),
        tenant_limit integer NOT NULL DEFAULT 0 CHECK (tenant_limit >= 0),
        valid_until date,
        CONSTRAINT promotion_code_not_blank CHECK (code = btrim(code) AND code <> '')
    );

    CREATE UNIQUE INDEX promotion_code_normalized_idx ON promotion_code (upper(code));

    CREATE TABLE promotion_redemption (
        id uuid PRIMARY KEY,
        promotion_code_id uuid NOT NULL REFERENCES promotion_code (id),
        tenant varchar(120) NOT NULL,
        payment_id uuid NOT NULL UNIQUE REFERENCES subscription_payment (id),
        discount_percentage integer NOT NULL CHECK (discount_percentage BETWEEN 1 AND 100),
        CONSTRAINT promotion_redemption_tenant_key UNIQUE (promotion_code_id, tenant),
        CONSTRAINT promotion_redemption_normalized_tenant CHECK (tenant = lower(tenant))
    );

    ALTER TABLE subscription_payment
        DROP CONSTRAINT IF EXISTS subscription_payment_amount_cents_check;
    ALTER TABLE subscription_payment
        ADD CONSTRAINT subscription_payment_amount_cents_check CHECK (amount_cents >= 0);
END $$;
