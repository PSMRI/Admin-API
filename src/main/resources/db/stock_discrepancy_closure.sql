-- STOP-689 (S7.4): closing a receipt discrepancy (Write-off / Re-dispatch / Return), in parts. Safe to re-run.
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                    AND TABLE_NAME = 't_stock_discrepancy' AND COLUMN_NAME = 'ClosedQty');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_stock_discrepancy ADD COLUMN ClosedQty INT NOT NULL DEFAULT 0 COMMENT ''sum of the closures'' AFTER DamagedQty',
    'SELECT ''t_stock_discrepancy.ClosedQty already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- Status is now Open / Partially Closed / Closed
ALTER TABLE t_stock_discrepancy MODIFY COLUMN Status VARCHAR(20) NOT NULL DEFAULT 'Open';

CREATE TABLE IF NOT EXISTS t_stock_discrepancy_closure (
    ClosureID      INT AUTO_INCREMENT PRIMARY KEY,
    DiscrepancyID  INT            NOT NULL,
    ClosureType    VARCHAR(20)    NOT NULL COMMENT 'WRITE_OFF | REDISPATCH | RETURN',
    Quantity       INT            NOT NULL,
    Reason         VARCHAR(500)   NOT NULL,
    Remarks        TEXT           NULL,
    ClosureDate    DATE           NOT NULL,
    MovementID     INT            NULL COMMENT 't_inventory_movement of the re-dispatch / return transfer',
    CreatedBy      VARCHAR(100)   NOT NULL,
    CreatedDate    DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY IX_DiscrepancyClosure_Discrepancy (DiscrepancyID)
);
