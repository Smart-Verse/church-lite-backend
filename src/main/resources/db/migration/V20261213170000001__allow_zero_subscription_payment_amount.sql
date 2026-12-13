DO $$
BEGIN
    IF upper(current_schema()) NOT LIKE '%\_ADMIN' ESCAPE '\' THEN
        RETURN;
    END IF;

    -- Legacy installations can still have the original named check alongside the newer one.
    ALTER TABLE subscription_payment
        DROP CONSTRAINT IF EXISTS ck_subscription_payment_amount,
        DROP CONSTRAINT IF EXISTS subscription_payment_amount_cents_check;

    ALTER TABLE subscription_payment
        ADD CONSTRAINT subscription_payment_amount_cents_check CHECK (amount_cents >= 0);
END $$;
