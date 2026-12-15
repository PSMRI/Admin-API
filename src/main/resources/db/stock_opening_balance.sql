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
