\set sid 1
BEGIN;
SELECT on_hand, reserved FROM bench.stock WHERE id = :sid FOR UPDATE \gset
\if :on_hand - :reserved >= 1
\set newres :reserved + 1
UPDATE bench.stock SET reserved = :newres WHERE id = :sid;
INSERT INTO bench.holds(stock_id) VALUES (:sid);
\endif
END;
