ALTER TABLE materials ADD COLUMN page_count INT CHECK (page_count > 0);
ALTER TABLE learning_progress ADD COLUMN revision BIGINT NOT NULL DEFAULT 0;
ALTER TABLE learning_progress ADD COLUMN updated_at TIMESTAMP(3) NULL;
CREATE INDEX idx_material_file ON materials(file_id);
