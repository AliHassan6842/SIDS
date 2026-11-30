UPDATE pests
SET description = CASE slug
    WHEN 'cotton-whitefly' THEN 'Sap-sucking whitefly (Safaid Makhi) whose adults and nymphs colonize the underside of cotton leaves, secreting honeydew that encourages sooty mold and transmitting Cotton Leaf Curl Virus.'
    WHEN 'cotton-jassid' THEN 'Small green leafhopper (Hara Tela) whose nymphs and adults pierce leaf veins on the underside of cotton leaves, causing characteristic downward curling and marginal yellowing.'
    WHEN 'cotton-thrips' THEN 'Tiny slender rasping-sucking insect that feeds on young cotton terminal leaves and flower buds, leaving silvery patches that later turn brown and distorted.'
    WHEN 'cotton-mealybug' THEN 'Soft-bodied oval scale insect covered in white waxy filaments that clusters on cotton stems, shoots, and bolls, weakening plants through heavy sap feeding.'
    WHEN 'pink-bollworm' THEN 'Destructive cotton moth (Gulabi Sundi) whose pink larvae bore into flower buds (causing rosetted blooms) and developing cotton bolls, staining lint and damaging seeds.'
    WHEN 'spotted-bollworm' THEN 'Spotted caterpillar (Chitkabri Sundi) that bores into tender cotton terminal shoots during early growth and later feeds inside squares, flowers, and bolls.'
    WHEN 'american-bollworm' THEN 'Polyphagous moth larva (American Sundi) that feeds on cotton squares, flowers, and bolls as well as tomato fruits, often leaving clean circular entry holes.'
    WHEN 'cotton-leaf-curl' THEN 'Begomovirus disease complex transmitted by Bemisia tabaci (whitefly), causing severe upward or downward leaf curling, thickened veins, and leaf-like enations.'
    WHEN 'tomato-early-blight' THEN 'Fungal foliar disease caused by Alternaria solani producing dark brown concentric target-spot lesions on older tomato leaves, stems, and fruits.'
    WHEN 'tomato-late-blight' THEN 'Aggressive oomycete disease caused by Phytophthora infestans producing water-soaked dark lesions on tomato leaves and stems with white sporulation under humid conditions.'
    WHEN 'tomato-bacterial-spot' THEN 'Bacterial disease caused by Xanthomonas species producing small dark water-soaked spots on tomato leaves and raised scabby lesions on fruit.'
    WHEN 'tomato-yellow-leaf-curl-virus' THEN 'Whitefly-transmitted begomovirus causing severe stunting, upward curling, and yellowing of young tomato leaves along with flower drop.'
    ELSE description
END
WHERE slug IN (
    'cotton-whitefly', 'cotton-jassid', 'cotton-thrips', 'cotton-mealybug',
    'pink-bollworm', 'spotted-bollworm', 'american-bollworm', 'cotton-leaf-curl',
    'tomato-early-blight', 'tomato-late-blight', 'tomato-bacterial-spot', 'tomato-yellow-leaf-curl-virus'
);

INSERT INTO pest_guidance (
    pest_id, damage_description, prevention, basic_management, expert_advice_note,
    source_name, source_url, last_verified_at
)
SELECT p.id, v.damage_description, v.prevention, v.basic_management,
       'Identification alone does not determine whether pesticide treatment is required.',
       v.source_name, v.source_url, DATE '2026-11-28'
FROM pests p
JOIN (VALUES
    ('cotton-whitefly',
     'Adults and nymphs feed on leaf undersides, causing chlorotic spots, honeydew contamination, sooty mold, and transmission of Cotton Leaf Curl Virus.',
     E'Avoid excessive nitrogenous fertilization that induces lush, succulent foliage.\nConserve natural predators such as lacewing (Chrysoperla carnea) larvae and ladybird beetles.\nRemove broadleaf host weeds near field borders before sowing.',
     E'Inspect the underside of upper-canopy leaves early in the morning.\nUse yellow sticky traps to monitor adult whitefly movement.\nConsult a local cotton extension specialist before deciding on any intervention.',
     'FAO / CABI Cotton IPM Guidelines',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/'),
    ('cotton-jassid',
     'Nymphs and adults suck sap from leaf veins, causing leaf margins to turn yellow, curl downward, and eventually dry out ("hopper burn").',
     E'Prefer tolerant or hairy-leaved cotton cultivars where locally recommended.\nConserve spiders, ladybird beetles, and predatory mirid bugs in the field.\nMaintain balanced irrigation and avoid moisture stress.',
     E'Examine the underside of middle-to-upper leaves for fast-moving sideways nymphs.\nRecord leaf curling and marginal yellowing across multiple rows.\nSeek local extension guidance if foliar curling spreads across the field.',
     'FAO / CABI Cotton IPM Guidelines',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/'),
    ('cotton-thrips',
     'Adults and nymphs rasp leaf tissue and suck cell sap, leaving silvery streaks on lower leaf surfaces and stunted, crinkled seedling growth.',
     E'Encourage predatory anthocorid bugs (Orius spp.) and ladybird beetles.\nAvoid sowing cotton immediately adjacent to heavily infested onion or garlic fields.\nMaintain uniform early-season crop vigor and moisture.',
     E'Tap young terminal shoots gently over white paper to check for tiny slender thrips.\nMonitor closely during warm, dry spells in seedling and early-squaring stages.\nConsult a qualified local agronomist if seedling stunting persists.',
     'CABI Plantwise Knowledge Bank — Thrips tabaci',
     'https://plantwiseplusknowledgebank.org/'),
    ('cotton-mealybug',
     'Dense clusters of wax-coated insects drain sap from stems, shoots, and bolls, causing stunted growth, leaf distortion, and black sooty mold.',
     E'Destroy off-season weed hosts (such as Parthenium and Hibiscus weeds) along field bunds.\nPrevent movement of infested plant material or tools between clean and affected plots.\nConserve parasitic wasps and predatory coccinellid beetles.',
     E'Spot-check field edges first, where infestations typically begin.\nCarefully uproot and safely destroy isolated heavily infested plants in early patches.\nSeek local agricultural extension advice if clusters spread across rows.',
     'CABI Plantwise Knowledge Bank — Phenacoccus solenopsis',
     'https://plantwiseplusknowledgebank.org/'),
    ('pink-bollworm',
     'Larvae bore into flower buds causing characteristic "rosetted" blooms, then tunnel inside bolls to cut lint fibers and destroy seeds.',
     E'Use pheromone delta traps (Gossyplure) to monitor adult moth activity.\nDestroy leftover cotton stalks and unopened bolls after harvest to break carryover.\nConserve egg parasitoids such as Trichogramma chilonis.',
     E'Inspect rosetted flowers and dissect a sample of green bolls to confirm pink larvae.\nAvoid storing unginned seed cotton or infested residues near new plantings.\nConsult local extension services on area-wide sanitation and timing.',
     'FAO / CABI Cotton IPM — Pink Bollworm',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/'),
    ('spotted-bollworm',
     'Larvae bore into tender terminal shoots early in the season (causing shoot wilting) and later damage squares, flowers, and bolls.',
     E'Remove alternate malvaceous weed hosts (e.g., wild okra/Abutilon) near cotton fields.\nConserve Trichogramma egg parasitoids and predatory wasps.\nPractice timely crop residue destruction after final picking.',
     E'Clip and bury wilted terminal shoots promptly during early vegetative inspection.\nCheck dropped squares and flared bracts for larval entry holes.\nSeek local specialist guidance if shoot or boll damage increases.',
     'CABI Plantwise Knowledge Bank — Earias vittella',
     'https://plantwiseplusknowledgebank.org/'),
    ('american-bollworm',
     'Larvae chew clean circular holes into cotton squares, bolls, and tomato fruits, often feeding with the rear half of the body exposed.',
     E'Plant trap-crop borders such as African marigold where locally practiced.\nConserve natural enemies including wasps, predatory bugs, and birds (perches).\nAvoid unnecessary broad-spectrum sprays that eliminate beneficial predators.',
     E'Inspect upper terminals and fruiting bodies for eggs and early-instar larvae.\nHand-collect visible large larvae in small plots when feasible.\nConsult a qualified crop advisor when fruiting-body injury rises.',
     'FAO / CABI Cotton & Tomato IPM — Helicoverpa armigera',
     'https://www.fao.org/pest-and-pesticide-management/ipm/integrated-pest-management/en/'),
    ('cotton-leaf-curl',
     'Viral disease transmitted by whiteflies causing vein thickening, upward or downward leaf cupping, and stunted plant architecture.',
     E'Plant locally approved virus-tolerant cotton varieties.\nManage whitefly vectors early through weed sanitation and predator conservation.\nAvoid late sowing where high early whitefly pressure occurs.',
     E'Rogue out severely stunted symptomatic seedlings early to limit inoculum spread.\nInspect nearby leaves for whitefly colonies on the undersides.\nContact a local agricultural extension officer for varietal and regional guidance.',
     'CABI Plantwise Knowledge Bank — Cotton Leaf Curl Disease',
     'https://plantwiseplusknowledgebank.org/'),
    ('tomato-early-blight',
     'Concentric dark brown rings ("bullseye" lesions) appear on older lower leaves, gradually causing yellowing, defoliation, and sunscalded fruit.',
     E'Rotate tomatoes away from solanaceous crops (potato, eggplant, pepper) for 2–3 years.\nMulch soil around plants to reduce spore splash from rain or irrigation.\nWater at the soil base rather than overhead.',
     E'Prune and discard heavily spotted lower leaves using clean tools.\nImprove air circulation through staking and proper plant spacing.\nConsult a local plant clinic if lesions progress rapidly up the canopy.',
     'CABI / Extension Plant Pathology — Early Blight',
     'https://plantwiseplusknowledgebank.org/'),
    ('tomato-late-blight',
     'Irregular water-soaked greenish-black patches rapidly expand across leaves, stems, and fruits; white fuzzy growth may appear on leaf undersides in damp weather.',
     E'Use certified disease-free seedlings and avoid planting near infected potato fields.\nEnsure good air movement with wide spacing, trellising, and morning drip irrigation.\nInspect fields closely after cool, humid, or rainy periods.',
     E'Remove and bag isolated infected foliage immediately—do not compost.\nAvoid working in wet foliage to prevent spreading spores along rows.\nContact a local plant pathologist or extension service promptly due to rapid spread.',
     'CABI / Extension Plant Pathology — Late Blight',
     'https://plantwiseplusknowledgebank.org/'),
    ('tomato-bacterial-spot',
     'Small, greasy dark spots develop on leaves (sometimes turning shot-holed) and raised brown scabby lesions form on green and ripe tomato fruits.',
     E'Start with clean, pathogen-free seed and healthy transplants.\nRotate out of tomatoes and peppers for at least 2–3 seasons.\nAvoid overhead watering and sanitize pruning tools between plants.',
     E'Do not handle plants when foliage is wet with dew or rain.\nRemove severely affected lower leaves or isolated symptomatic seedlings.\nConfirm diagnosis with a local extension lab before taking corrective steps.',
     'CABI / Extension Plant Pathology — Bacterial Spot',
     'https://plantwiseplusknowledgebank.org/'),
    ('tomato-yellow-leaf-curl-virus',
     'Upper leaves curl upward, turn yellow at the margins, and shrink in size; infected young plants become severely stunted and drop blossoms.',
     E'Protect seedlings in insect-proof netting nurseries before transplanting.\nControl weed reservoirs and conserve natural enemies of whiteflies.\nChoose TYLCV-tolerant tomato hybrids where available.',
     E'Remove and bury early-infected stunted plants immediately to protect neighboring plants.\nMonitor lower leaf surfaces for whitefly adults.\nConsult local horticulture extension experts for resistant cultivar recommendations.',
     'CABI Plantwise Knowledge Bank — TYLCV',
     'https://plantwiseplusknowledgebank.org/')
) AS v(slug, damage_description, prevention, basic_management, source_name, source_url)
ON p.slug = v.slug
ON CONFLICT (pest_id) DO UPDATE
SET damage_description = EXCLUDED.damage_description,
    prevention = EXCLUDED.prevention,
    basic_management = EXCLUDED.basic_management,
    expert_advice_note = EXCLUDED.expert_advice_note,
    source_name = EXCLUDED.source_name,
    source_url = EXCLUDED.source_url,
    last_verified_at = EXCLUDED.last_verified_at;
