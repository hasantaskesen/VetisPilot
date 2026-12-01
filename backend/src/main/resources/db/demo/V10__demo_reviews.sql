-- =====================================================================
-- VetisPilot – V10: demo reviews (US-51), like V3 – V7 only in db/demo
-- Customers rate in the channel app after delivery: 1 – 5 stars for service, taste and delivery.
-- First some delivered orders of the last three weeks (the reports show them too), then one review each.
-- =====================================================================

-- orders: channel, number, days ago, items (sku:qty, ...)
CREATE TEMP TABLE demo_past (ch TEXT, no TEXT, days INT, items TEXT) ON COMMIT DROP;
INSERT INTO demo_past VALUES
    ('HTGO', 'HT-10440', 20, 'DRY-001:2,BAK-003:1'),
    ('HTGO', 'HT-10443', 16, 'BEV-006:3,SNK-001:2'),
    ('HTGO', 'HT-10447', 12, 'PRD-001:1,DRY-002:2,BRK-001:1'),
    ('HTGO', 'HT-10452',  9, 'BEV-001:6'),
    ('HTGO', 'HT-10456',  6, 'FRZ-004:2,SWT-001:1'),
    ('HTGO', 'HT-10461',  4, 'DRY-003:2,BEV-009:1'),
    ('HTGO', 'HT-10466',  3, 'HSH-006:1,PCR-005:1'),
    ('HTGO', 'HT-10468',  2, 'BAK-003:2,DRY-001:1'),
    ('GK',   'GK-55090', 19, 'BEV-003:2,DRY-002:1'),
    ('GK',   'GK-55094', 14, 'BAK-003:3'),
    ('GK',   'GK-55098', 10, 'BEV-009:2,SNK-001:1'),
    ('GK',   'GK-55101',  7, 'PRD-008:1,DRY-001:2'),
    ('GK',   'GK-55104',  5, 'SWT-001:2,BEV-006:2'),
    ('GK',   'GK-55107',  3, 'BRK-001:1,PCR-005:1');

CREATE TEMP TABLE demo_past_items ON COMMIT DROP AS
SELECT d.no, split_part(x, ':', 1) AS sku, split_part(x, ':', 2)::INT AS qty
FROM demo_past d, unnest(string_to_array(d.items, ',')) AS x;

-- ordered around 11:00 – 18:00 Berlin time on that day
INSERT INTO orders (channel_id, external_order_no, branch_id, status, total_amount, received_at, updated_at,
                    bag_count, bag_fee, final_amount)
SELECT ch.id, d.no, br.id, 'DELIVERED', t.total,
       (current_date - d.days + make_interval(hours => 11 + d.days % 7, mins => (d.days * 13) % 60)) AT TIME ZONE 'Europe/Berlin',
       (current_date - d.days + make_interval(hours => 12 + d.days % 7)) AT TIME ZONE 'Europe/Berlin',
       1, br.bag_fee, t.total + br.bag_fee
FROM demo_past d
JOIN channels ch ON ch.code = d.ch
JOIN branches br ON br.name = 'Berlin-Spandau'
JOIN (SELECT i.no, sum(p.price * i.qty) AS total FROM demo_past_items i JOIN products p ON p.sku = i.sku GROUP BY i.no) t ON t.no = d.no;

INSERT INTO order_items (order_id, product_id, quantity, unit_price, line_status, picked_quantity, final_amount)
SELECT o.id, p.id, i.qty, p.price, 'PICKED', i.qty, p.price * i.qty
FROM demo_past_items i JOIN orders o ON o.external_order_no = i.no JOIN products p ON p.sku = i.sku;

INSERT INTO order_status_history (order_id, from_status, to_status, source, user_id, changed_at)
SELECT o.id, s.f, s.t, s.src, CASE WHEN s.src = 'USER' THEN u.id END, o.received_at + s.after
FROM orders o JOIN demo_past d ON d.no = o.external_order_no
JOIN users u ON u.email = 'nadia.brenner@lindenkorb.example'
CROSS JOIN (VALUES (NULL, 'PENDING', 'CHANNEL', INTERVAL '0 minutes'), ('PENDING', 'PICKING', 'USER', INTERVAL '2 minutes'),
                   ('PICKING', 'READY', 'USER', INTERVAL '11 minutes'), ('READY', 'ON_THE_WAY', 'CHANNEL', INTERVAL '16 minutes'),
                   ('ON_THE_WAY', 'DELIVERED', 'CHANNEL', INTERVAL '34 minutes')) AS s (f, t, src, after);

-- reviews: order, name, service, taste, delivery, hours after delivery, text (as the customer wrote it)
CREATE TEMP TABLE demo_reviews (no TEXT, name TEXT, s INT, t INT, d INT, hours INT, txt TEXT) ON COMMIT DROP;
INSERT INTO demo_reviews VALUES
    ('HT-10440', 'Anna K.',   5, 5, 5,  2, 'Alles war super frisch und der Kurier sehr freundlich.'),
    ('HT-10443', 'Murat Y.',  5, 5, 5,  1, 'Siparişim 25 dakikada geldi, teşekkürler!'),
    ('HT-10447', 'Sophie L.', 5, 5, 4,  3, 'Great products, delivery was 10 minutes late.'),
    ('HT-10452', 'Jonas B.',  5, 5, 5,  1, 'Wegen eines fehlenden Artikels haben sie vorher angerufen, sehr gut.'),
    ('HT-10456', 'Elif D.',   5, 4, 5,  5, 'Muzlar biraz yeşildi ama genel olarak çok memnunum.'),
    ('HT-10461', 'Max R.',    5, 5, 5,  2, 'Kühlware kam wirklich kalt an.'),
    ('HT-10466', 'Hanna P.',  4, 5, 4,  1, NULL),
    ('HT-10470', 'Ben T.',    5, 5, 5,  1, 'Fast and friendly, thank you!'),
    ('GK-55090', 'Leonie S.', 5, 5, 5,  2, 'Schnell und sorgfältig verpackt.'),
    ('GK-55094', 'Clara M.',  5, 5, 5,  1, 'Die Croissants waren ofenfrisch!'),
    ('GK-55098', 'Paul W.',   4, 4, 3,  4, 'One bottle of water was missing, the refund came right away.'),
    ('GK-55101', 'Ahmet K.',  4, 5, 4,  2, 'Ürünler güzeldi, teslimat biraz uzun sürdü.'),
    ('GK-55104', 'Zeynep A.', 5, 5, 5,  1, 'Her hafta buradan sipariş veriyorum.'),
    ('GK-55107', 'Lukas F.',  5, 4, 5,  3, 'Der Kurier war sehr hilfsbereit.'),
    ('GK-55110', 'Mia H.',    3, 4, 2,  1, 'Delivery took almost an hour.');

INSERT INTO reviews (order_id, service, taste, delivery, comment, customer_name, created_at)
SELECT o.id, r.s, r.t, r.d, r.txt, r.name, LEAST(now(), o.received_at + INTERVAL '34 minutes' + make_interval(hours => r.hours))
FROM demo_reviews r JOIN orders o ON o.external_order_no = r.no AND o.split_parent_id IS NULL;
