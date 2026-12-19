BEGIN;
UPDATE bench.stock SET reserved = reserved + 1 WHERE id = 1 AND on_hand - reserved >= 1;
UPDATE bench.stock SET reserved = reserved + 1 WHERE id = 2 AND on_hand - reserved >= 1;
END;
