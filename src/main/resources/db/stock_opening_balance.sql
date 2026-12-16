-- STOP-681 (S5.2): opening balance of a store (inventory/openingBalance/*). Safe to re-run.
CREATE TABLE IF NOT EXISTS t_stock_opening_balance (
    OpeningBalanceID  INT AUTO_INCREMENT PRIMARY KEY,
    OpeningNo         VARCHAR(50)    NOT NULL COMMENT 'OB/<StoreCode>/<YYYY>/<000001>, one per save',
    FacilityID        INT            NOT NULL COMMENT 'm_facility - the store',
    ItemID            INT            NOT NULL,
    BatchNo           VARCHAR(100)   NULL,
    ExpiryDate        DATE           NULL,
    Quantity          INT            NOT NULL COMMENT 'current opening quantity (corrections update it, the ledger keeps every change)',
    UnitCost          DECIMAL(14, 2) NULL COMMENT 'entered and shown only for National roles',
    Remarks           TEXT           NULL,
    Deleted           TINYINT(1)     NOT NULL DEFAULT 0,
    CreatedBy         VARCHAR(100)   NOT NULL,
    CreatedDate       DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ModifiedBy        VARCHAR(100)   NULL,
    LastModDate       DATETIME       NULL,
    KEY IX_OpeningBalance_Store_Item (FacilityID, ItemID, BatchNo)
);

-- STOP-681: assets in the opening balance. Old assets have no supplier / invoice: the supplier is
-- optional for them and the opening number stands in for the invoice number.
ALTER TABLE t_asset_entry MODIFY COLUMN SupplierID INT NULL;
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                    AND TABLE_NAME = 't_asset_entry' AND COLUMN_NAME = 'EntrySource');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_asset_entry ADD COLUMN EntrySource VARCHAR(20) NOT NULL DEFAULT ''INVOICE'' COMMENT ''INVOICE | OPENING_BALANCE''',
    'SELECT ''t_asset_entry.EntrySource already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
