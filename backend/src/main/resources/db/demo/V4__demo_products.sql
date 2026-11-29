-- =====================================================================
-- VetisPilot – V4: demo catalog (the 16 products of the prototype)
-- Like V3 this file lives in db/demo and is left out in a real installation.
-- All brands are fictional.
-- =====================================================================

INSERT INTO categories (code, name_en, name_de, name_tr, sort_order) VALUES
    ('BEV', 'Water & Beverages',       'Wasser & Getränke',        'Su & İçecekler',            1),
    ('PRD', 'Fruit & Vegetables',      'Obst & Gemüse',            'Meyve & Sebze',             2),
    ('DRY', 'Dairy & Eggs',            'Milchprodukte & Eier',     'Süt Ürünleri & Yumurta',    3),
    ('BAK', 'Bakery',                  'Backwaren',                'Fırın Ürünleri',            4),
    ('SWT', 'Chocolate & Sweets',      'Schokolade & Süßwaren',    'Çikolata & Şekerleme',      5),
    ('SNK', 'Snacks',                  'Snacks',                   'Atıştırmalıklar',           6),
    ('BRK', 'Coffee, Tea & Breakfast', 'Kaffee, Tee & Frühstück',  'Kahve, Çay & Kahvaltılık',  7),
    ('PAN', 'Pantry',                  'Grundnahrungsmittel',      'Temel Gıda',                8),
    ('FRZ', 'Meat & Frozen',           'Fleisch & Tiefkühlkost',   'Et & Dondurulmuş Gıda',     9),
    ('PCR', 'Personal Care',           'Körperpflege',             'Kişisel Bakım',            10),
    ('HSH', 'Household & Cleaning',    'Haushalt & Reinigung',     'Ev & Temizlik',            11),
    ('BBY', 'Baby Care',               'Babypflege',               'Bebek Bakımı',             12);

INSERT INTO brands (code, name, tagline_en, tagline_de, tagline_tr, primary_color, light_color) VALUES
    ('alpenrill',  'Alpenrill',       'Spring water',  'Quellwasser',    'Kaynak suyu',     '#0E7490', '#E0F2F5'),
    ('fizzbay',    'Fizzbay',         'Soft drinks',   'Erfrischung',    'Gazlı içecek',    '#C2410C', '#FDEBE2'),
    ('juvora',     'Juvora',          'Juices',        'Säfte',          'Meyve suları',    '#EA8A00', '#FFF2DC'),
    ('greenfold',  'Greenfold Farms', 'Fresh produce', 'Frisch vom Feld','Taze ürün',       '#2F7D32', '#E4F2E4'),
    ('milvara',    'Milvara',         'Dairy',         'Molkerei',       'Süt ürünleri',    '#1F5FA8', '#E2ECF7'),
    ('crumbwell',  'Crumbwell',       'Bakery',        'Bäckerei',       'Fırın',           '#8A5A2B', '#F3E9DD'),
    ('cacaova',    'Cacaova',         'Chocolate',     'Schokolade',     'Çikolata',        '#4A2511', '#EFE4DC'),
    ('krispel',    'Krispel',         'Crisps',        'Chips',          'Cips',            '#B91C1C', '#FBE4E4'),
    ('brewmont',   'Brewmont',        'Coffee',        'Kaffee',         'Kahve',           '#3F3A36', '#ECEAE8'),
    ('frostvale',  'Frostvale',       'Frozen food',   'Tiefkühlkost',   'Dondurulmuş',     '#2563EB', '#E3ECFD'),
    ('brightmint', 'Brightmint',      'Oral care',     'Mundpflege',     'Ağız bakımı',     '#0F8A6B', '#DFF3EE'),
    ('softwren',   'Softwren',        'Paper goods',   'Papierwaren',    'Kâğıt ürünleri',  '#7C6A9C', '#EEEAF4');

-- products: sku, brand, barcode, names, sizes, price, weight (only for products sold by weight), volume in litres
INSERT INTO products (seller_id, category_id, brand_id, sku, barcode, name_en, name_de, name_tr,
                      size_en, size_de, size_tr, price, sold_by, weight_kg, volume_l)
SELECT s.id, c.id, b.id, p.sku, p.barcode, p.name_en, p.name_de, p.name_tr, p.size_en, p.size_de, p.size_tr,
       p.price, CASE WHEN p.kg IS NULL THEN 'PIECE' ELSE 'WEIGHT' END, p.kg, p.vol
FROM (VALUES
    ('BEV-001', 'alpenrill',  '2000000000015', 'Still Spring Water',         'Stilles Quellwasser',               'Doğal Kaynak Suyu',               '0.5 L',   '0,5 L',    '0,5 L',   0.49, NULL::numeric, 0.55),
    ('BEV-003', 'alpenrill',  '2000000000039', 'Still Spring Water',         'Stilles Quellwasser',               'Doğal Kaynak Suyu',               '5 L',     '5 L',      '5 L',     1.99, NULL,          5.20),
    ('BEV-006', 'fizzbay',    '2000000000060', 'Classic Cola',               'Cola Classic',                      'Klasik Kola',                     '1 L',     '1 L',      '1 L',     1.89, NULL,          1.05),
    ('BEV-009', 'juvora',     '2000000000091', 'Orange Juice 100%',          'Orangensaft 100 %',                 '%100 Portakal Suyu',              '1 L',     '1 L',      '1 L',     2.49, NULL,          1.05),
    ('PRD-001', 'greenfold',  '2000000000138', 'Bananas',                    'Bananen',                           'Muz',                             '1 kg',    '1 kg',     '1 kg',    1.69, 1.000,         1.50),
    ('PRD-008', 'greenfold',  '2000000000206', 'Tomatoes',                   'Tomaten',                           'Domates',                         '1 kg',    '1 kg',     '1 kg',    2.99, 1.000,         1.20),
    ('DRY-001', 'milvara',    '2000000000299', 'Whole Milk 3.5%',            'Vollmilch 3,5 %',                   'Tam Yağlı Süt %3,5',              '1 L',     '1 L',      '1 L',     1.29, NULL,          1.05),
    ('DRY-002', 'milvara',    '2000000000305', 'Semi-Skimmed Milk 1.5%',     'Fettarme Milch 1,5 %',              'Yarım Yağlı Süt %1,5',            '1 L',     '1 L',      '1 L',     1.19, NULL,          1.05),
    ('DRY-003', 'milvara',    '2000000000312', 'Natural Yogurt',             'Naturjoghurt',                      'Sade Yoğurt',                     '500 g',   '500 g',    '500 g',   1.29, NULL,          0.55),
    ('BAK-003', 'crumbwell',  '2000000000404', 'Butter Croissants',          'Buttercroissants',                  'Tereyağlı Kruvasan',              '4 pcs',   '4 Stk.',   '4 adet',  2.49, NULL,          1.50),
    ('SWT-001', 'cacaova',    '2000000000442', 'Milk Chocolate',             'Vollmilchschokolade',               'Sütlü Çikolata',                  '100 g',   '100 g',    '100 g',   1.29, NULL,          0.15),
    ('SNK-001', 'krispel',    '2000000000527', 'Sea Salt Potato Chips',      'Kartoffelchips Meersalz',           'Deniz Tuzlu Patates Cipsi',       '150 g',   '150 g',    '150 g',   1.79, NULL,          1.80),
    ('BRK-001', 'brewmont',   '2000000000572', 'Ground Coffee Medium Roast', 'Kaffee gemahlen, mittlere Röstung', 'Öğütülmüş Kahve, Orta Kavrulmuş', '500 g',   '500 g',    '500 g',   5.99, NULL,          0.80),
    ('PCR-005', 'brightmint', '2000000000862', 'Whitening Toothpaste',       'Whitening-Zahnpasta',               'Beyazlatıcı Diş Macunu',          '75 ml',   '75 ml',    '75 ml',   2.29, NULL,          0.15),
    ('HSH-006', 'softwren',   '2000000000978', 'Toilet Paper 3-Ply',         'Toilettenpapier 3-lagig',           '3 Katlı Tuvalet Kağıdı',          '8 rolls', '8 Rollen', '8 rulo',  3.99, NULL,          9.00),
    ('FRZ-004', 'frostvale',  '2000000000794', 'Frozen Pizza Margherita',    'Tiefkühlpizza Margherita',          'Dondurulmuş Margarita Pizza',     '350 g',   '350 g',    '350 g',   2.79, NULL,          1.20)
) AS p (sku, brand, barcode, name_en, name_de, name_tr, size_en, size_de, size_tr, price, kg, vol)
JOIN brands b     ON b.code = p.brand
JOIN categories c ON c.code = split_part(p.sku, '-', 1)
CROSS JOIN sellers s
WHERE s.name = 'Lindenkorb Supermarkt GmbH';

-- stock in Berlin-Spandau; the best-before date is counted from the day the demo data is loaded
INSERT INTO branch_stock (branch_id, product_id, quantity, in_stock, best_before)
SELECT br.id, pr.id, st.qty, st.qty > 0, CURRENT_DATE + st.days
FROM (VALUES
    ('BEV-001', 16, 120), ('BEV-003', 23, 120), ('BEV-006', 41, 120), ('BEV-009', 15,   9),
    ('PRD-001',  4,   2), ('PRD-008',  1,   4), ('DRY-001', 39,   2), ('DRY-002', 109,  3),
    ('DRY-003',  3,   1), ('BAK-003', 56,   1), ('SWT-001', 17, 120), ('SNK-001', 49, 120),
    ('BRK-001', 85, 120), ('PCR-005', 105, 120), ('HSH-006', 110, 120), ('FRZ-004', 46, 40)
) AS st (sku, qty, days)
JOIN products pr ON pr.sku = st.sku
JOIN branches br ON br.name = 'Berlin-Spandau';

-- sale closed in some channels, as in the prototype (no row = open)
INSERT INTO product_channel_status (branch_id, product_id, channel_id, on_sale)
SELECT br.id, pr.id, ch.id, FALSE
FROM (VALUES ('FRZ-004', 'GK'), ('PCR-005', 'HTGO'), ('PCR-005', 'GK'), ('SNK-001', 'HTGO')) AS x (sku, channel)
JOIN products pr ON pr.sku = x.sku
JOIN channels ch ON ch.code = x.channel
JOIN branches br ON br.name = 'Berlin-Spandau';
