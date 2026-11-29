-- =====================================================================
-- VetisPilot – V6: the parts of a split order are cancelled together
--
-- Found while testing: when part 1 of a split order was cancelled, part 2 stayed "Pending".
-- For the customer a split order is ONE order, so all open parts are cancelled at the same time
-- (docs/api/06-cancel.md). The calls to the customer count for the whole order, no matter on which
-- part they were logged – the guard of V2 looked only at the calls of its own row and would have
-- refused the other parts.
-- =====================================================================

CREATE OR REPLACE FUNCTION orders_cancel_guard() RETURNS trigger AS $$
DECLARE
    calls_all  INT;
    calls_none INT;
    span_all   INTERVAL;
    span_none  INTERVAL;
    agreed     BOOLEAN;
BEGIN
    IF NEW.status <> 'CANCELLED' OR OLD.status = 'CANCELLED' THEN
        RETURN NEW;
    END IF;
    IF NEW.cancelled_by = 'CHANNEL' THEN
        NEW.affects_store_score := FALSE;
        RETURN NEW;
    END IF;

    -- the calls of every part of this order (same channel, same channel order number)
    SELECT count(*), max(c.called_at) - min(c.called_at) INTO calls_all, span_all
      FROM customer_calls c JOIN orders o ON o.id = c.order_id
     WHERE o.channel_id = NEW.channel_id AND o.external_order_no = NEW.external_order_no;
    SELECT count(*), max(c.called_at) - min(c.called_at) INTO calls_none, span_none
      FROM customer_calls c JOIN orders o ON o.id = c.order_id
     WHERE o.channel_id = NEW.channel_id AND o.external_order_no = NEW.external_order_no AND c.result = 'NO_ANSWER';
    SELECT EXISTS (SELECT 1 FROM customer_calls c JOIN orders o ON o.id = c.order_id
                    WHERE o.channel_id = NEW.channel_id AND o.external_order_no = NEW.external_order_no
                      AND c.result = 'REACHED' AND c.customer_answer = 'AGREED_CANCELLATION') INTO agreed;

    IF NEW.cancel_reason = 'BRANCH_OVERLOADED' THEN
        NEW.affects_store_score := TRUE;
    ELSIF NEW.cancel_reason = 'CUSTOMER_UNREACHABLE' THEN
        IF calls_none < 2 OR span_none < INTERVAL '2 minutes' THEN
            RAISE EXCEPTION 'Order %: 2 unanswered calls at least 2 minutes apart are required (% logged)', NEW.id, calls_none;
        END IF;
        NEW.affects_store_score := FALSE;
    ELSIF NEW.cancel_reason = 'ITEM_MISSING' THEN
        IF NOT agreed AND (calls_all < 2 OR span_all < INTERVAL '2 minutes') THEN
            RAISE EXCEPTION 'Order %: 2 logged calls at least 2 minutes apart or the customer''s consent are required', NEW.id;
        END IF;
        NEW.affects_store_score := TRUE;
    ELSE
        RAISE EXCEPTION 'Order %: reason % can only come from the channel', NEW.id, NEW.cancel_reason;
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;
