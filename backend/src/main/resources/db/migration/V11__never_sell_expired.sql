-- V11 – a product past its best-before date is never sold (second lock behind the backend).
-- A new order line is refused when the branch's best-before date of the product lies before today (Berlin date).
-- The best-before day itself still counts as sellable. Order lines stored before this rule are not touched.

CREATE FUNCTION order_items_not_expired() RETURNS trigger AS $$
DECLARE
    bb DATE;
BEGIN
    SELECT bs.best_before INTO bb
      FROM orders o
      JOIN branch_stock bs ON bs.branch_id = o.branch_id AND bs.product_id = NEW.product_id
     WHERE o.id = NEW.order_id;
    IF bb IS NOT NULL AND bb < (now() AT TIME ZONE 'Europe/Berlin')::date THEN
        RAISE EXCEPTION 'PRODUCT_EXPIRED: product % is past its best-before date (%)', NEW.product_id, bb;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER order_items_not_expired
    BEFORE INSERT ON order_items
    FOR EACH ROW EXECUTE FUNCTION order_items_not_expired();
