-- STOP-669: "All States" items (Serviceline = Inventory). One m_item row covers every state of
-- its service line; Item Master lists and indent pickers show it in all states.
-- Safe to re-run.
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 'm_item' AND COLUMN_NAME = 'IsAllStates');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE m_item ADD COLUMN IsAllStates TINYINT(1) NOT NULL DEFAULT 0 COMMENT ''1 = item covers all states of its service line''',
    'SELECT ''m_item.IsAllStates already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
