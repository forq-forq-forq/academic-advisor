ALTER TABLE students
    ADD COLUMN IF NOT EXISTS pacing_strategy VARCHAR(32) DEFAULT 'BALANCED';

UPDATE students
SET pacing_strategy = 'BALANCED'
WHERE pacing_strategy IS NULL;
