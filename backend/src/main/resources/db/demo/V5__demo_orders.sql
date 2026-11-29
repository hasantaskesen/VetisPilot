-- =====================================================================
-- VetisPilot – V5: demo orders for Berlin-Spandau (like V3/V4 only in db/demo)
-- Times are counted back from the moment the data is loaded.
-- Every order gets a first history row "received from the channel".
-- =====================================================================

-- orders: channel, number, status, minutes ago, customer note, items (sku:qty, ...)
CREATE TEMP TABLE demo_orders (ch TEXT, no TEXT, status TEXT, mins INT, note TEXT, items TEXT) ON COMMIT DROP;
INSERT INTO demo_orders VALUES
    ('HTGO', 'HT-10481', 'PENDING',     13, NULL,                              'BEV-006:2,SNK-001:1,SWT-001:2'),
    ('HTGO', 'HT-10482', 'PENDING',      7, 'Please ring twice.',              'DRY-001:2,BAK-003:1,PRD-001:1'),
    ('HTGO', 'HT-10483', 'PENDING',      2, NULL,                              'BRK-001:1,DRY-002:2'),
    ('HTGO', 'HT-10480', 'PICKING',     18, NULL,                              'BEV-003:2,HSH-006:1,DRY-003:2'),
    ('HTGO', 'HT-10479', 'READY',       31, NULL,                              'BEV-009:1,FRZ-004:2'),
    ('HTGO', 'HT-10470', 'DELIVERED',  140, NULL,                              'BEV-001:6,SWT-001:1'),
    ('HTGO', 'HT-10471', 'CANCELLED',  120, NULL,                              'PRD-008:2'),
    ('GK',   'GK-55121', 'PENDING',      9, 'Leave at the door, baby sleeps.', 'DRY-001:1,BAK-003:2'),
    ('GK',   'GK-55122', 'PENDING',      4, NULL,                              'BEV-006:4,SNK-001:2'),
    ('GK',   'GK-55120', 'PICKING',     15, NULL,                              'PCR-005:1,DRY-002:3'),
    ('GK',   'GK-55110', 'DELIVERED',   95, NULL,                              'BRK-001:2,BEV-009:2');

-- one row per order line, with the price of the product at order time (US-14)
CREATE TEMP TABLE demo_items ON COMMIT DROP AS
SELECT d.no, split_part(x, ':', 1) AS sku, split_part(x, ':', 2)::INT AS qty
FROM demo_orders d, unnest(string_to_array(d.items, ',')) AS x;

INSERT INTO orders (channel_id, external_order_no, branch_id, status, total_amount, customer_note, received_at, updated_at,
                    bag_count, bag_fee, final_amount, cancelled_by, cancel_reason, affects_store_score)
SELECT ch.id, d.no, br.id, d.status, t.total, d.note, now() - make_interval(mins => d.mins), now() - make_interval(mins => d.mins),
       CASE WHEN d.status IN ('READY', 'DELIVERED') THEN 1 END,
       CASE WHEN d.status IN ('READY', 'DELIVERED') THEN br.bag_fee END,
       CASE WHEN d.status IN ('READY', 'DELIVERED') THEN t.total + br.bag_fee END,
       CASE WHEN d.status = 'CANCELLED' THEN 'BRANCH' END,
       CASE WHEN d.status = 'CANCELLED' THEN 'BRANCH_OVERLOADED' END,
       CASE WHEN d.status = 'CANCELLED' THEN TRUE END
FROM demo_orders d
JOIN channels ch ON ch.code = d.ch
JOIN branches br ON br.name = 'Berlin-Spandau'
JOIN (SELECT i.no, sum(p.price * i.qty) AS total FROM demo_items i JOIN products p ON p.sku = i.sku GROUP BY i.no) t ON t.no = d.no;

INSERT INTO order_items (order_id, product_id, quantity, unit_price, line_status, picked_quantity, final_amount)
SELECT o.id, p.id, i.qty, p.price,
       CASE WHEN o.status IN ('READY', 'DELIVERED') THEN 'PICKED' ELSE 'OPEN' END,
       CASE WHEN o.status IN ('READY', 'DELIVERED') THEN i.qty END,
       CASE WHEN o.status IN ('READY', 'DELIVERED') THEN p.price * i.qty END
FROM demo_items i
JOIN orders o   ON o.external_order_no = i.no
JOIN products p ON p.sku = i.sku;

-- status history: received from the channel, then the steps the branch or the courier made
INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at)
SELECT o.id, NULL, 'PENDING', 'CHANNEL', NULL, o.received_at FROM orders o JOIN demo_orders d ON d.no = o.external_order_no;

INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at)
SELECT o.id, 'PENDING', 'PICKING', 'USER', u.id, o.received_at + INTERVAL '2 minutes'
FROM orders o JOIN demo_orders d ON d.no = o.external_order_no
JOIN users u ON u.email = 'nadia.brenner@lindenkorb.example'
WHERE d.status IN ('PICKING', 'READY', 'DELIVERED');

INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at)
SELECT o.id, 'PICKING', 'READY', 'USER', u.id, o.received_at + INTERVAL '11 minutes'
FROM orders o JOIN demo_orders d ON d.no = o.external_order_no
JOIN users u ON u.email = 'lukas.hartmann@lindenkorb.example'
WHERE d.status IN ('READY', 'DELIVERED');

INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at)
SELECT o.id, s.f, s.t, 'CHANNEL', NULL, o.received_at + s.after
FROM orders o JOIN demo_orders d ON d.no = o.external_order_no
CROSS JOIN (VALUES ('READY', 'ON_THE_WAY', INTERVAL '16 minutes'), ('ON_THE_WAY', 'DELIVERED', INTERVAL '34 minutes')) AS s (f, t, after)
WHERE d.status = 'DELIVERED';

INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at, note)
SELECT o.id, 'PENDING', 'CANCELLED', 'USER', u.id, o.received_at + INTERVAL '3 minutes', 'Branch overloaded'
FROM orders o JOIN demo_orders d ON d.no = o.external_order_no
JOIN users u ON u.email = 'mira.albers@lindenkorb.example'
WHERE d.status = 'CANCELLED';
