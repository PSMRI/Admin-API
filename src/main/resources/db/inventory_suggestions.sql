-- Smart Inventory Suggestions: transfer lines made from a rebalance suggestion carry its reference
-- ("batchID:toFacilityID"), so the value saved from expiry can be counted once received. Safe to re-run.
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                    AND TABLE_NAME = 't_inventory_movement_line' AND COLUMN_NAME = 'SuggestionRef');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_inventory_movement_line ADD COLUMN SuggestionRef VARCHAR(100) NULL COMMENT ''rebalance suggestion: batchID:toFacilityID''',
    'SELECT ''t_inventory_movement_line.SuggestionRef already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
