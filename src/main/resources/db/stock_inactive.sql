USE db_iemr;

-- ==========================================================
-- V183: Inventory - National stock that was never transferred can be made inactive and active again
-- (Stock > Stock Availability). One row per action; StockEntryIDs = the t_itemstockentry rows it
-- switched off (Deleted = 1), so making it active again restores exactly those. The stock ledger gets
-- STOCK_INACTIVE (out) / STOCK_ACTIVE (in). Safe to re-run.
-- ==========================================================

CREATE TABLE IF NOT EXISTS t_stock_inactive (
    InactiveID      INT AUTO_INCREMENT PRIMARY KEY,
    FacilityID      INT          NOT NULL COMMENT 'National store',
    ItemID          INT          NOT NULL,
    BatchNo         VARCHAR(45)  NULL,
    ExpiryDate      DATE         NULL,
    Quantity        INT          NOT NULL COMMENT 'quantity in hand made inactive',
    StockEntryIDs   TEXT         NOT NULL COMMENT 't_itemstockentry.ItemStockEntryID list, comma separated',
    Reason          VARCHAR(500) NOT NULL,
    Status          VARCHAR(10)  NOT NULL DEFAULT 'Inactive' COMMENT 'Inactive | Active',
    InactiveBy      VARCHAR(50)  NULL,
    InactiveDate    DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ActivatedBy     VARCHAR(50)  NULL,
    ActivatedDate   DATETIME     NULL,
    ActivateReason  VARCHAR(500) NULL,
    KEY IX_StockInactive_Facility (FacilityID, Status)
);
