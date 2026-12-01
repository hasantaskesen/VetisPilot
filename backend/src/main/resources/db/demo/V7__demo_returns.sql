-- =====================================================================
-- VetisPilot – V7: demo returns (like V3 – V5 only in db/demo)
-- Returns of delivered demo orders: two waiting for a decision, two approved with a courier on the way / at the store.
-- refund = returned quantity × price on the order line (US-14, US-47)
-- =====================================================================

CREATE TEMP TABLE demo_returns (no TEXT, order_no TEXT, sku TEXT, qty INT, code TEXT, reason TEXT, status TEXT,
                                mins INT, courier TEXT, courier_state TEXT) ON COMMIT DROP;
INSERT INTO demo_returns VALUES
    ('R-305', 'HT-10470', 'BEV-001', 1, 'DAMAGED',       'One water bottle had burst',          'REQUESTED', 25, NULL,      NULL),
    ('R-296', 'HT-10470', 'SWT-001', 1, 'SPOILED',       'The chocolate had gone white',        'APPROVED',  50, 'Emre K.', 'ON_WAY'),
    ('R-415', 'GK-55110', 'BRK-001', 1, 'WRONG_PRODUCT', 'I had ordered decaf coffee',          'REQUESTED', 15, NULL,      NULL),
    ('R-408', 'GK-55110', 'BEV-009', 2, 'EXPIRED',       'Both juices were past their date',    'APPROVED',  40, 'Selin A.', 'AT_STORE');

INSERT INTO returns (order_id, external_return_no, status, customer_reason, refund_amount, reason_code, requested_at,
                     decided_at, decided_by)
SELECT o.id, d.no, d.status, d.reason, i.unit_price * d.qty, d.code, now() - make_interval(mins => d.mins),
       CASE WHEN d.status = 'APPROVED' THEN now() - make_interval(mins => d.mins - 5) END,
       CASE WHEN d.status = 'APPROVED' THEN (SELECT id FROM users WHERE email = 'nadia.brenner@lindenkorb.example') END
FROM demo_returns d
JOIN orders o      ON o.external_order_no = d.order_no
JOIN products p    ON p.sku = d.sku
JOIN order_items i ON i.order_id = o.id AND i.product_id = p.id;

INSERT INTO return_items (return_id, order_item_id, quantity)
SELECT r.id, i.id, d.qty
FROM demo_returns d
JOIN returns r     ON r.external_return_no = d.no
JOIN products p    ON p.sku = d.sku
JOIN order_items i ON i.order_id = r.order_id AND i.product_id = p.id;

-- approved returns get their handover: the courier is on the way / already at the store
INSERT INTO return_handovers (return_id, status, courier_name)
SELECT r.id, d.courier_state, d.courier
FROM demo_returns d JOIN returns r ON r.external_return_no = d.no
WHERE d.status = 'APPROVED';
