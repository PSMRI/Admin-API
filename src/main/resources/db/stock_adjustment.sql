-- Stock adjustment (Damage / Expiry / Loss) used by POST /inventory/adjustment/save and /list.
-- Same table as AMRIT-DB migration V164. Safe to re-run.
CREATE TABLE IF NOT EXISTS t_stock_adjustment (
    AdjustmentID    INT AUTO_INCREMENT PRIMARY KEY,
    AdjustmentNo    VARCHAR(50)    NOT NULL,
    FacilityID      INT            NOT NULL COMMENT 'm_facility - store the stock was taken out of',
    ItemID          INT            NOT NULL,
    BatchNo         VARCHAR(100)   NULL,
    ExpiryDate      DATE           NULL,
    AdjustmentType  VARCHAR(20)    NOT NULL COMMENT 'DAMAGE | EXPIRY | LOSS',
    Quantity        INT            NOT NULL,
    Reason          TEXT           NOT NULL,
    CreatedBy       VARCHAR(100)   NOT NULL,
    CreatedDate     DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY UK_StockAdjustment_No (AdjustmentNo),
    KEY IX_StockAdjustment_Store_Date (FacilityID, CreatedDate)
);
