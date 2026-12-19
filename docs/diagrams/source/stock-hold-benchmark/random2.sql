\set a random(1, 2)
\set b 3 - :a
BEGIN;
UPDATE bench.stock SET reserved = reserved + 1 WHERE id = :a AND on_hand - reserved >= 1;
UPDATE bench.stock SET reserved = reserved + 1 WHERE id = :b AND on_hand - reserved >= 1;
END;
