CREATE TABLE IF NOT EXISTS general_insect_affected_crops (
    pest_id UUID NOT NULL REFERENCES pests(id) ON DELETE CASCADE,
    crop_category VARCHAR(120) NOT NULL,
    display_order INT NOT NULL DEFAULT 0,
    PRIMARY KEY (pest_id, crop_category)
);

INSERT INTO general_insect_affected_crops (pest_id, crop_category, display_order)
SELECT p.id, v.crop_category, v.display_order
FROM pests p
JOIN (
    VALUES
        ('beetle', 'Cereals & grains (Rice, Corn, Wheat)', 1),
        ('beetle', 'Fiber & row crops (Cotton)', 2),
        ('beetle', 'Vegetables & root crops (Tomato, Beet)', 3),
        ('beetle', 'Stored grains', 4),
        ('grasshopper', 'Cereals & grains (Rice, Corn, Wheat)', 1),
        ('grasshopper', 'Fiber & row crops (Cotton)', 2),
        ('grasshopper', 'Vegetables & root crops (Tomato, Beet)', 3),
        ('grasshopper', 'Orchards & citrus', 4),
        ('mosquito', 'None (non-crop — breeds in standing water)', 1)
) AS v(pest_slug, crop_category, display_order)
    ON p.slug = v.pest_slug
ON CONFLICT (pest_id, crop_category) DO UPDATE
SET display_order = EXCLUDED.display_order;
