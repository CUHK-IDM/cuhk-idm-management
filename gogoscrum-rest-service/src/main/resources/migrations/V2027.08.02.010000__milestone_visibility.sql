-- Withdraw only from the project chronicle. Retain source dates, text and photos.
ALTER TABLE milestone_story ADD hidden TINYINT(1) NOT NULL DEFAULT 0;
