-- The kanji a unit left teaches, kept once it is left so that they no longer
-- change: those met in it, then those added to catch up, in order, one
-- character each (none for a unit that teaches none).
CREATE TABLE unit_kanji (
  point_id TEXT PRIMARY KEY,
  kanji TEXT NOT NULL
);
