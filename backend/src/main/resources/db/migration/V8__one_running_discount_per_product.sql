-- V8 – one running discount per product and channel (PD-18, US-54), the second lock behind the backend.
-- A product that is already in a running discount of the same branch and channel cannot join another one.
-- "Running" = not stopped and not ended yet. The backend also takes an advisory lock per branch and channel
-- while it creates a discount, so two people starting discounts at the same moment cannot slip past this check.

CREATE FUNCTION discount_products_one_running() RETURNS trigger AS $$
DECLARE
    d discounts%ROWTYPE;
BEGIN
    SELECT * INTO d FROM discounts WHERE id = NEW.discount_id;
    IF EXISTS (
        SELECT 1
          FROM discount_products dp
          JOIN discounts o ON o.id = dp.discount_id
         WHERE dp.product_id = NEW.product_id
           AND o.id <> d.id
           AND o.branch_id = d.branch_id
           AND o.channel_id = d.channel_id
           AND o.stopped_at IS NULL
           AND o.ends_at > now()
    ) THEN
        RAISE EXCEPTION 'DISCOUNT_OVERLAP: product % is already in a running discount', NEW.product_id;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER discount_products_one_running
    BEFORE INSERT ON discount_products
    FOR EACH ROW EXECUTE FUNCTION discount_products_one_running();

CREATE INDEX idx_discount_products_product ON discount_products (product_id);
