\set sid 1
BEGIN;
WITH u AS (UPDATE bench.stock SET reserved = reserved + 1 WHERE id = :sid AND on_hand - reserved >= 1 RETURNING id)
INSERT INTO bench.holds(stock_id) SELECT id FROM u;
END;
