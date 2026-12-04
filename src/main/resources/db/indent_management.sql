-- =====================================================================
-- Indent (bottom-up stock request) - schema migration
-- Module : Inventory / Indent
-- Target : MySQL 8.x (db_iemr)
-- Safe to re-run: tables use IF NOT EXISTS, column / index additions are
-- guarded by information_schema checks.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 0. t_indent is the LEGACY AMRIT Inventory / MMU van-sync table. This
--    module uses t_indent_request. Earlier versions of this script added
--    StoreManagerID / StoreManagerName / IX_Indent_StoreManager to the legacy
--    t_indent by mistake; remove them only when t_indent is the legacy table
--    (it has VanID) and the columns are present.
-- ---------------------------------------------------------------------
SET @legacy := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
                AND TABLE_NAME = 't_indent' AND COLUMN_NAME = 'VanID');
SET @idx := (SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE()
             AND TABLE_NAME = 't_indent' AND INDEX_NAME = 'IX_Indent_StoreManager');
SET @ddl := IF(@legacy > 0 AND @idx > 0, 'ALTER TABLE t_indent DROP INDEX IX_Indent_StoreManager',
               'SELECT ''legacy t_indent: no IX_Indent_StoreManager to remove''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
SET @col := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
             AND TABLE_NAME = 't_indent' AND COLUMN_NAME = 'StoreManagerID');
SET @ddl := IF(@legacy > 0 AND @col > 0, 'ALTER TABLE t_indent DROP COLUMN StoreManagerID, DROP COLUMN StoreManagerName',
               'SELECT ''legacy t_indent: no store manager columns to remove''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 1. Indent header
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_indent_request (
    IndentID              INT           NOT NULL AUTO_INCREMENT,
    IndentNumber          VARCHAR(50)   NOT NULL COMMENT 'IND/<StoreCode>/<YYYY>/<000001>',
    IndentDate            DATE          NOT NULL,
    IndentType            VARCHAR(30)   NOT NULL COMMENT 'CONSUMABLES_MEDICINES | ASSETS',
    FromFacilityID        INT           NOT NULL COMMENT 'Requesting store (m_facility)',
    ToFacilityID          INT           NOT NULL COMMENT 'Supplying store = requesting store ParentFacilityID',
    StoreManagerID        INT           NULL COMMENT 'm_user.UserID of the requesting store manager',
    StoreManagerName      VARCHAR(255)  NULL COMMENT 'Requesting store manager name at the time of raising',
    ProviderServiceMapID  INT           NULL,
    Status                VARCHAR(30)   NOT NULL DEFAULT 'Draft'
                          COMMENT 'Draft | Submitted | Approved | Partially Approved | Rejected | Hold | Fulfilled | Cancelled',
    PossibleDuplicate     TINYINT(1)    NOT NULL DEFAULT 0,
    Remarks               TEXT          NULL,
    SubmittedBy           VARCHAR(100)  NULL,
    SubmittedDate         DATETIME      NULL,
    ActionedBy            VARCHAR(100)  NULL,
    ActionedDate          DATETIME      NULL,
    FulfilledDate         DATETIME      NULL,
    CancelReason          TEXT          NULL,
    CancelledBy           VARCHAR(100)  NULL,
    CancelledDate         DATETIME      NULL,
    PendingAlertRaised    TINYINT(1)    NOT NULL DEFAULT 0,
    Deleted               TINYINT(1)    NOT NULL DEFAULT 0,
    CreatedBy             VARCHAR(100)  NOT NULL,
    CreatedDate           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ModifiedBy            VARCHAR(100)  NULL,
    LastModDate           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (IndentID),
    UNIQUE KEY UK_Indent_Number (IndentNumber),
    KEY IX_Indent_From_Status (FromFacilityID, Status),
    KEY IX_Indent_To_Status_Submitted (ToFacilityID, Status, SubmittedDate)
);

-- 1a. Store manager columns (for databases where t_indent_request already exists)
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_indent_request'
                      AND COLUMN_NAME = 'StoreManagerID');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_indent_request ADD COLUMN StoreManagerID INT NULL AFTER ToFacilityID, ADD COLUMN StoreManagerName VARCHAR(255) NULL AFTER StoreManagerID',
    'SELECT ''t_indent_request.StoreManagerID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_indent_request'
                      AND INDEX_NAME = 'IX_Indent_StoreManager');
SET @ddl := IF(@idx_exists = 0,
    'CREATE INDEX IX_Indent_StoreManager ON t_indent_request (StoreManagerID)',
    'SELECT ''IX_Indent_StoreManager already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 1b. Register date-range filter
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_indent_request'
                      AND INDEX_NAME = 'IX_Indent_Date');
SET @ddl := IF(@idx_exists = 0,
    'CREATE INDEX IX_Indent_Date ON t_indent_request (IndentDate)',
    'SELECT ''IX_Indent_Date already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 1c. Admin above who gets the indent (admin screens send toUserID)
-- ---------------------------------------------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME = 't_indent_request'
                      AND COLUMN_NAME = 'ToUserID');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_indent_request ADD COLUMN ToUserID INT NULL COMMENT ''m_user.UserID of the admin above who gets the indent'' AFTER ToFacilityID',
    'SELECT ''t_indent_request.ToUserID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 2. Indent lines
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_indent_item (
    IndentItemID          INT           NOT NULL AUTO_INCREMENT,
    IndentID              INT           NOT NULL,
    ItemID                INT           NULL COMMENT 'm_item - when IndentType = CONSUMABLES_MEDICINES',
    AssetCategoryID       INT           NULL COMMENT 'm_asset_category - when IndentType = ASSETS',
    AssetModel            VARCHAR(255)  NULL,
    CurrentStock          INT           NULL COMMENT 'Requesting store stock captured at save / submit',
    ThresholdLevel        INT           NULL COMMENT 'From m_itemfacilitymapping.ThresholdLevel',
    BelowThreshold        TINYINT(1)    NOT NULL DEFAULT 0,
    RequestedQty          INT           NOT NULL,
    RequiredByDate        DATE          NULL,
    Remarks               TEXT          NULL,
    ApprovedQty           INT           NULL,
    FulfilledQty          INT           NOT NULL DEFAULT 0 COMMENT 'Sum of TRANSFER quantities against this indent',
    Action                VARCHAR(20)   NULL COMMENT 'Approve | Reject | Hold',
    ActionReason          TEXT          NULL,
    Status                VARCHAR(30)   NOT NULL DEFAULT 'Pending'
                          COMMENT 'Pending | Approved | Partially Approved | Rejected | Hold | Fulfilled | Cancelled',
    PossibleDuplicate     TINYINT(1)    NOT NULL DEFAULT 0,
    DuplicateOfIndentID   INT           NULL,
    ActionedBy            VARCHAR(100)  NULL,
    ActionedDate          DATETIME      NULL,
    Deleted               TINYINT(1)    NOT NULL DEFAULT 0,
    CreatedBy             VARCHAR(100)  NOT NULL,
    CreatedDate           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    ModifiedBy            VARCHAR(100)  NULL,
    LastModDate           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (IndentItemID),
    KEY IX_IndentItem_Indent (IndentID),
    KEY IX_IndentItem_Item (ItemID),
    KEY IX_IndentItem_Asset (AssetCategoryID),
    CONSTRAINT FK_IndentItem_Indent FOREIGN KEY (IndentID) REFERENCES t_indent_request (IndentID),
    CONSTRAINT CK_IndentItem_RequestedQty CHECK (RequestedQty > 0),
    CONSTRAINT CK_IndentItem_ApprovedQty CHECK (ApprovedQty IS NULL OR (ApprovedQty >= 0 AND ApprovedQty <= RequestedQty)),
    CONSTRAINT CK_IndentItem_Target CHECK (ItemID IS NOT NULL OR AssetCategoryID IS NOT NULL)
);

-- ---------------------------------------------------------------------
-- 3. Status history (audit trail)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_indent_status_history (
    HistoryID             INT           NOT NULL AUTO_INCREMENT,
    IndentID              INT           NOT NULL,
    IndentItemID          INT           NULL COMMENT 'NULL = header-level change',
    FromStatus            VARCHAR(30)   NULL,
    ToStatus              VARCHAR(30)   NOT NULL,
    Reason                TEXT          NULL,
    CreatedBy             VARCHAR(100)  NOT NULL,
    ActorFacilityID       INT           NULL COMMENT 'Store the actor acted for, NULL for system changes',
    CreatedDate           DATETIME      NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (HistoryID),
    KEY IX_IndentHistory_Indent (IndentID)
);

-- ---------------------------------------------------------------------
-- 3a. v1.3 columns for databases where the tables already exist
-- ---------------------------------------------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_indent_request'
                      AND COLUMN_NAME = 'CancelReason');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_indent_request ADD COLUMN CancelReason TEXT NULL AFTER FulfilledDate, ADD COLUMN CancelledBy VARCHAR(100) NULL AFTER CancelReason, ADD COLUMN CancelledDate DATETIME NULL AFTER CancelledBy',
    'SELECT ''t_indent_request.CancelReason already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = 't_indent_status_history'
                      AND COLUMN_NAME = 'ActorFacilityID');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_indent_status_history ADD COLUMN ActorFacilityID INT NULL AFTER CreatedBy',
    'SELECT ''t_indent_status_history.ActorFacilityID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 4. Indent number sequence (one row per calendar year)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_indent_sequence (
    SeqYear               INT           NOT NULL,
    LastValue             BIGINT        NOT NULL DEFAULT 0,
    PRIMARY KEY (SeqYear)
);

-- ---------------------------------------------------------------------
-- 5. Threshold (min) level on Item-to-Store mapping
-- ---------------------------------------------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME = 'm_itemfacilitymapping'
                      AND COLUMN_NAME = 'ThresholdLevel');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE m_itemfacilitymapping ADD COLUMN ThresholdLevel INT NULL COMMENT ''Minimum stock level for this item in this store''',
    'SELECT ''m_itemfacilitymapping.ThresholdLevel already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 6. Fast look-up of transfers made against an indent
-- ---------------------------------------------------------------------
SET @idx_exists := (SELECT COUNT(*) FROM information_schema.STATISTICS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME = 't_inventory_movement'
                      AND INDEX_NAME = 'IX_InventoryMovement_AgainstIndent');
SET @ddl := IF(@idx_exists = 0,
    'CREATE INDEX IX_InventoryMovement_AgainstIndent ON t_inventory_movement (AgainstIndentID, MovementType)',
    'SELECT ''IX_InventoryMovement_AgainstIndent already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 6a. Transfer lines carry the indent line they fulfil (v1.4)
-- ---------------------------------------------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME = 't_inventory_movement_line'
                      AND COLUMN_NAME = 'IndentItemID');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_inventory_movement_line ADD COLUMN IndentItemID INT NULL AFTER MovementID, ADD KEY IX_InventoryMovementLine_IndentItem (IndentItemID)',
    'SELECT ''t_inventory_movement_line.IndentItemID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- ---------------------------------------------------------------------
-- 6b. A RECEIPT records the TRANSFER it receives (v1.5)
-- ---------------------------------------------------------------------
SET @col_exists := (SELECT COUNT(*) FROM information_schema.COLUMNS
                    WHERE TABLE_SCHEMA = DATABASE()
                      AND TABLE_NAME = 't_inventory_movement'
                      AND COLUMN_NAME = 'AgainstMovementID');
SET @ddl := IF(@col_exists = 0,
    'ALTER TABLE t_inventory_movement ADD COLUMN AgainstMovementID INT NULL AFTER AgainstIndentID, ADD KEY IX_InventoryMovement_AgainstMovement (AgainstMovementID, MovementType)',
    'SELECT ''t_inventory_movement.AgainstMovementID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- =====================================================================
-- ROLLBACK (run manually only if the migration must be reverted)
-- =====================================================================
-- ALTER TABLE t_indent_request DROP COLUMN CancelledDate, DROP COLUMN CancelledBy, DROP COLUMN CancelReason;  -- only if keeping t_indent_request
-- ALTER TABLE t_indent_status_history DROP COLUMN ActorFacilityID;  -- only if keeping the table
-- ALTER TABLE t_indent_request DROP COLUMN StoreManagerName, DROP COLUMN StoreManagerID;  -- only if keeping t_indent_request
-- DROP TABLE IF EXISTS t_indent_status_history;
-- DROP TABLE IF EXISTS t_indent_item;
-- DROP TABLE IF EXISTS t_indent_request;
-- DROP TABLE IF EXISTS t_indent_sequence;
-- ALTER TABLE m_itemfacilitymapping DROP COLUMN ThresholdLevel;
-- DROP INDEX IX_InventoryMovement_AgainstIndent ON t_inventory_movement;
-- ALTER TABLE t_inventory_movement_line DROP KEY IX_InventoryMovementLine_IndentItem, DROP COLUMN IndentItemID;
-- ALTER TABLE t_inventory_movement DROP KEY IX_InventoryMovement_AgainstMovement, DROP COLUMN AgainstMovementID;
