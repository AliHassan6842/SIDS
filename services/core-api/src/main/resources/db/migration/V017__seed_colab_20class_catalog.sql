CREATE EXTENSION IF NOT EXISTS "pgcrypto";

-- Enable identification on all major supported crops covered by the 20-class Colab model
UPDATE crops
SET supported = TRUE,
    identification_supported = TRUE
WHERE slug IN ('rice', 'cotton', 'tomato', 'corn', 'wheat', 'citrus');

-- Seed the 13 additional pests/beneficials from the Colab 20-class taxonomy
INSERT INTO pests (id, slug, pest_kind, common_name, scientific_name, description, supported, image_url) VALUES
    (gen_random_uuid(), 'tobacco-cutworm', 'CROP_PEST', 'Cotton / Tobacco Leafworm', 'Spodoptera litura', 'Gregarious caterpillar (Litter Sundi) that skeletonizes cotton, tomato, and vegetable leaves and damages bolls or fruits.', TRUE, NULL),
    (gen_random_uuid(), 'brown-planthopper', 'CROP_PEST', 'Brown Planthopper', 'Nilaparvata lugens', 'Sap-sucking hopper (Bhoora Tela) feeding at the base of rice stems, capable of causing yellowing and hopper burn.', TRUE, NULL),
    (gen_random_uuid(), 'yellow-stem-borer', 'CROP_PEST', 'Yellow Stem Borer', 'Scirpophaga incertulas', 'Rice stem-boring moth (Zard Tana Borer) whose larvae tunnel inside stems causing dead hearts or white ears.', TRUE, NULL),
    (gen_random_uuid(), 'fall-armyworm', 'CROP_PEST', 'Fall Armyworm', 'Spodoptera frugiperda', 'Invasive caterpillar (Fauji Sundi) feeding inside maize whorls and leaving ragged shot-hole windows and frass.', TRUE, NULL),
    (gen_random_uuid(), 'maize-stem-borer', 'CROP_PEST', 'Maize Stem Borer', 'Chilo partellus', 'Moth larva (Tana Bhedak) that bores into maize and sorghum stems, causing pinhole leaf damage and dead hearts.', TRUE, NULL),
    (gen_random_uuid(), 'cotton-aphid', 'CROP_PEST', 'Cotton / Melon Aphid', 'Aphis gossypii', 'Small soft-bodied sap-sucking aphid (Sabz Tela) clustering on tender shoots and leaf undersides across cotton, citrus, wheat, and cucurbits.', TRUE, NULL),
    (gen_random_uuid(), 'citrus-psylla', 'CROP_PEST', 'Asian Citrus Psyllid', 'Diaphorina citri', 'Small mottled brown sap-feeding psyllid on new citrus flush; primary vector of Huanglongbing (citrus greening).', TRUE, NULL),
    (gen_random_uuid(), 'oriental-fruit-fly', 'CROP_PEST', 'Oriental Fruit Fly', 'Bactrocera dorsalis', 'Tephritid fruit fly (Phal Makhi) whose larvae develop inside ripening mango, guava, citrus, and stone fruits.', TRUE, NULL),
    (gen_random_uuid(), 'tomato-leafminer', 'CROP_PEST', 'Tomato Leafminer', 'Tuta absoluta', 'Micro-moth (Tamatar ki Sundi) whose larvae mine irregular blotches inside tomato leaves and bore into green or ripe fruits.', TRUE, NULL),
    (gen_random_uuid(), 'desert-locust', 'CROP_PEST', 'Desert Locust', 'Schistocerca gregaria', 'Swarming short-horned grasshopper (Tiddi Dal) capable of rapid defoliation across cereals, cotton, and orchards.', TRUE, NULL),
    (gen_random_uuid(), 'two-spotted-spider-mite', 'CROP_PEST', 'Two-Spotted Spider Mite', 'Tetranychus urticae', 'Tiny sap-feeding mite (Laal Makri) creating fine webbing and leaf bronzing on cotton, tomato, and ornamentals.', TRUE, NULL),
    (gen_random_uuid(), 'ladybird-beetle', 'CROP_PEST', 'Seven-Spotted Ladybird Beetle', 'Coccinella septempunctata', 'Beneficial predatory beetle (Farmer Friend) that feeds on aphids, whiteflies, and soft-bodied pests—do not spray.', TRUE, NULL),
    (gen_random_uuid(), 'green-lacewing', 'CROP_PEST', 'Green Lacewing (Aphid Lion)', 'Chrysoperla carnea', 'Beneficial predatory insect whose larvae devour pest eggs, aphids, and whitefly nymphs—preserve in the field.', TRUE, NULL)
ON CONFLICT (slug) DO UPDATE
SET common_name = EXCLUDED.common_name,
    scientific_name = EXCLUDED.scientific_name,
    description = EXCLUDED.description,
    supported = EXCLUDED.supported;

-- Link pests to supported crops matching models/manifests/sids-pest-detector.json
INSERT INTO crop_pests (crop_id, pest_id)
SELECT c.id, p.id
FROM crops c
JOIN pests p ON (
    (c.slug = 'rice' AND p.slug IN ('brown-planthopper', 'rice-leaf-roller', 'yellow-stem-borer', 'rice-water-weevil', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
    OR (c.slug = 'cotton' AND p.slug IN ('cotton-whitefly', 'cotton-jassid', 'cotton-thrips', 'pink-bollworm', 'american-bollworm', 'spotted-bollworm', 'tobacco-cutworm', 'cotton-aphid', 'two-spotted-spider-mite', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
    OR (c.slug = 'tomato' AND p.slug IN ('cotton-whitefly', 'american-bollworm', 'tobacco-cutworm', 'tomato-leafminer', 'two-spotted-spider-mite', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
    OR (c.slug = 'corn' AND p.slug IN ('american-bollworm', 'fall-armyworm', 'maize-stem-borer', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
    OR (c.slug = 'wheat' AND p.slug IN ('cotton-aphid', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
    OR (c.slug = 'citrus' AND p.slug IN ('cotton-aphid', 'citrus-psylla', 'oriental-fruit-fly', 'desert-locust', 'ladybird-beetle', 'green-lacewing'))
)
ON CONFLICT DO NOTHING;

-- Seed non-chemical IPM guidance for the newly added pests & beneficial predators
INSERT INTO pest_guidance (
    pest_id, damage_description, prevention, basic_management, expert_advice_note,
    source_name, source_url, last_verified_at
)
SELECT p.id, v.damage_description, v.prevention, v.basic_management, v.expert_advice_note,
       v.source_name, v.source_url, DATE '2026-11-29'
FROM pests p
JOIN (VALUES
    ('tobacco-cutworm',
     'Young larvae skeletonize leaf undersides in groups; older caterpillars chew large ragged holes in leaves, cotton bolls, and tomato fruits.',
     E'Monitor fields weekly for pale-brown egg masses on leaf undersides.\nConserve natural enemies and avoid killing predators early.\nUse pheromone traps to detect adult moth flights.',
     E'Hand-pick and destroy early egg masses and skeletonized leaves containing gregarious larvae.\nKeep field borders free of broadleaf weeds.\nConsult a local extension specialist if defoliation spreads.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'FAO / CABI IPM Guidelines — Spodoptera litura',
     'https://plantwiseplusknowledgebank.org/'),
    ('brown-planthopper',
     'Nymphs and adults suck sap at the base of rice tillers, causing yellowing, stunted growth, and circular patches of dried plants ("hopper burn").',
     E'Use alternate wetting and drying (AWD) water management where suitable.\nAvoid excessive nitrogen fertilization.\nConserve wolf spiders (Lycosa spp.) and mirid bugs at tiller bases.',
     E'Part rice hills near the water line to count hoppers on lower stems.\nDrain standing water temporarily if feasible in early infestations.\nSeek local rice specialist advice immediately if hopper numbers rise.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'IRRI Rice Knowledge Bank — Brown Planthopper',
     'https://www.knowledgebank.irri.org/'),
    ('yellow-stem-borer',
     'Larvae bore inside rice stems, cutting off growing shoots ("dead hearts" in vegetative stage) or causing empty pale panicles ("white heads" at flowering).',
     E'Clip seedling leaf tips before transplanting to remove egg masses.\nHarvest close to ground level and destroy rice stubble.\nConserve Trichogramma egg parasitoids and light-trap monitoring.',
     E'Inspect yellowed central shoots for boring holes and frass.\nRemove isolated dead-heart tillers in small plots.\nConsult local extension advisors before any field intervention.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'IRRI Rice Knowledge Bank — Stem Borer',
     'https://www.knowledgebank.irri.org/'),
    ('fall-armyworm',
     'Larvae feed deep inside maize whorls, producing characteristic windowpane scratches, ragged shot-holes, and coarse sawdust-like frass.',
     E'Intercrop maize with cowpea or desmodium where locally recommended.\nInspect young plants early in the whorl stage.\nConserve parasitic wasps, earwigs, and predatory beetles.',
     E'Check whorls for early-instar larvae and fresh frass.\nIn small plantings, dry sand, ash, or neem-cake mixtures placed in whorls can deter feeding.\nContact a local maize specialist if whorl injury spreads widely.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'FAO Fall Armyworm IPM Guide',
     'https://www.fao.org/fall-armyworm/en/'),
    ('maize-stem-borer',
     'Young caterpillars feed in leaf whorls creating pinhole rows, then tunnel inside maize and sorghum stalks, causing dead hearts and lodging.',
     E'Uproot and destroy leftover maize and sorghum stubble after harvest.\nSow synchronously across neighboring plots when possible.\nConserve Trichogramma chilonis egg parasitoids.',
     E'Inspect young whorls for pinhole feeding windows.\nRemove severely damaged dead-heart plants early.\nConsult a local agronomist for regional management guidance.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'CABI Plantwise Knowledge Bank — Chilo partellus',
     'https://plantwiseplusknowledgebank.org/'),
    ('cotton-aphid',
     'Colonies cluster on tender shoots and leaf undersides, curling leaves, stunting growth, and coating leaves in sticky honeydew and black sooty mold.',
     E'Conserve ladybird beetles, lacewings, and syrphid flies.\nUse yellow sticky traps to monitor winged aphid flights.\nAvoid excessive nitrogen fertilization.',
     E'Inspect growing tips and leaf undersides across field borders first.\nWash off localized colonies on small garden plantings with clean water.\nSeek local extension advice if colonies expand rapidly.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'CABI Plantwise Knowledge Bank — Aphis gossypii',
     'https://plantwiseplusknowledgebank.org/'),
    ('citrus-psylla',
     'Nymphs feed on tender citrus flush, distorting young leaves and excreting waxy tubules; adults transmit Citrus Greening (HLB) bacterium.',
     E'Remove alternate ornamental host Murraya paniculata near citrus orchards.\nConserve parasitoid Tamarixia radiata and ladybird predators.\nInspect every new vegetative flush closely.',
     E'Check tender shoots with a hand lens for yellowish nymphs and white waxy threads.\nContact a citrus extension specialist promptly if psyllids or yellowing flush appear.',
     'Because Citrus Psyllid transmits Citrus Greening (HLB), consult your local citrus extension officer promptly.',
     'FAO / CABI Citrus IPM — Diaphorina citri',
     'https://plantwiseplusknowledgebank.org/'),
    ('oriental-fruit-fly',
     'Females lay eggs beneath fruit skin; maggots tunnel inside ripening mango, guava, and citrus, causing soft rot and premature fruit drop.',
     E'Collect and deeply bury (60 cm+) all fallen or punctured fruits regularly.\nUse methyl eugenol traps for monitoring adult male populations.\nHarvest fruits promptly at mature-green stage where appropriate.',
     E'Remove infested fallen fruit from the orchard floor daily.\nBag high-value fruits on small trees where practical.\nConsult local horticulture services for area-wide trapping programs.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'FAO / IAEA Fruit Fly IPM Guidelines',
     'https://www.fao.org/'),
    ('tomato-leafminer',
     'Larvae tunnel between tomato leaf surfaces leaving wide translucent blotch mines and bore into stems and green or ripe tomato fruits.',
     E'Use insect-proof netting in seedling nurseries and greenhouses.\nInstall pheromone delta traps to detect early moth arrival.\nConserve predatory mirid bugs (Nesidiocoris tenuis).',
     E'Prune and bag mined leaves and damaged fruits—do not leave them on the ground.\nDestroy crop residues immediately after final harvest.\nSeek local extension advice if mines appear on upper foliage.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'FAO / CABI Tomato IPM — Tuta absoluta',
     'https://plantwiseplusknowledgebank.org/'),
    ('desert-locust',
     'Swarming hoppers and adults rapidly strip leaves, stems, and green crops across wide areas.',
     E'Report any gregarious bands or swarms immediately to local agriculture/plant protection authorities.\nMonitor early-morning roosting vegetation along field margins.',
     E'Coordinate immediately with regional locust-control authorities.\nDig protective trenches or use physical noise/smoke barriers only as temporary local protection where advised.',
     'Report locust sightings immediately to your local agricultural authority for coordinated response.',
     'FAO Desert Locust Information Service',
     'https://www.fao.org/ag/locusts/en/info/info/index.html'),
    ('two-spotted-spider-mite',
     'Mites pierce leaf cells on undersides, creating pale stippling, leaf bronzing, and fine silken webbing during hot, dry weather.',
     E'Maintain adequate irrigation to avoid plant drought stress.\nConserve predatory mites (Phytoseiulus spp.) and minute pirate bugs.\nAvoid unnecessary broad-spectrum sprays that flare mite outbreaks.',
     E'Check the underside of bronzed leaves with a hand lens for tiny moving mites and webbing.\nControl dust along field tracks.\nConsult a local advisor if bronzing spreads.',
     'Identification alone does not determine whether pesticide treatment is required.',
     'CABI Plantwise Knowledge Bank — Tetranychus urticae',
     'https://plantwiseplusknowledgebank.org/'),
    ('ladybird-beetle',
     'Beneficial natural enemy—does NOT damage crops. Both adults and larvae eat aphids, whitefly nymphs, and mites.',
     E'DO NOT SPRAY: chemical insecticides harm this beneficial predator.\nMaintain flowering border strips (coriander, mustard, marigold) to shelter predators.',
     E'Leave ladybird beetles undisturbed on your crop.\nTheir presence indicates natural biological pest control is active in your field.',
     'Beneficial predator detected — avoid spraying broad-spectrum insecticides so it can continue controlling pests.',
     'FAO / CABI Biological Control — Coccinella septempunctata',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/'),
    ('green-lacewing',
     'Beneficial natural enemy—does NOT damage crops. Lacewing larvae ("aphid lions") devour aphids, whiteflies, thrips, and moth eggs.',
     E'DO NOT SPRAY: protect adults and stalked eggs on foliage.\nAvoid unnecessary broad-spectrum insecticides.',
     E'Leave green lacewings undisturbed in the crop canopy.\nThey actively suppress sucking pests and bollworm eggs.',
     'Beneficial predator detected — avoid spraying broad-spectrum insecticides so it can continue controlling pests.',
     'FAO / CABI Biological Control — Chrysoperla carnea',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/')
) AS v(slug, damage_description, prevention, basic_management, expert_advice_note, source_name, source_url)
ON p.slug = v.slug
ON CONFLICT (pest_id) DO UPDATE
SET damage_description = EXCLUDED.damage_description,
    prevention = EXCLUDED.prevention,
    basic_management = EXCLUDED.basic_management,
    expert_advice_note = EXCLUDED.expert_advice_note,
    source_name = EXCLUDED.source_name,
    source_url = EXCLUDED.source_url,
    last_verified_at = EXCLUDED.last_verified_at;
