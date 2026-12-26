ALTER TABLE learning_progress ADD COLUMN last_scroll INT NOT NULL DEFAULT 0 CHECK (last_scroll BETWEEN 0 AND 10000);
