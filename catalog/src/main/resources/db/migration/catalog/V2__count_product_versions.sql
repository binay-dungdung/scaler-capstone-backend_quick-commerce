-- Goes up by one every time a product changes. Read copies of products, such as the search index, keep the version
-- they hold and skip a change that is not newer, so a late or repeated event never brings back old data.
ALTER TABLE catalog.products ADD COLUMN version BIGINT NOT NULL DEFAULT 0;
