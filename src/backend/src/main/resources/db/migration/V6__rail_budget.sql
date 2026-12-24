CREATE TABLE IF NOT EXISTS rail_budget (
    slot INT NOT NULL PRIMARY KEY,
    budget_day DATE NOT NULL,
    calls INT NOT NULL,
    next_call DATETIME(6) NOT NULL
) ENGINE=InnoDB;
INSERT INTO rail_budget VALUES (1, '2000-01-01', 0, '2000-01-01')
ON DUPLICATE KEY UPDATE slot = slot;
