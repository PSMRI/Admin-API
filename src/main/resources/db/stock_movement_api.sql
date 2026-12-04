-- =====================================================================
-- Stock Movement API (BRD section 3) - schema migration
-- Module : Inventory / Stock Movement (/inventory/*)
-- Target : MySQL 8.x (db_iemr)
-- Run after asset_category_master.sql and indent_management.sql.
-- Safe to re-run: tables use IF NOT EXISTS, column additions are guarded
-- by information_schema checks.
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. Document number sequence (STE / TRF / RCP / LP / ISS / LSUP)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_stock_doc_sequence (
    DocType     VARCHAR(10) NOT NULL,
    SeqYear     INT         NOT NULL,
    LastValue   BIGINT      NOT NULL DEFAULT 0,
    PRIMARY KEY (DocType, SeqYear)
);

-- ---------------------------------------------------------------------
-- 2. Single stock ledger: one row per item + batch per movement
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_stock_ledger (
    LedgerID        BIGINT AUTO_INCREMENT PRIMARY KEY,
    FacilityID      INT            NOT NULL,
    ItemID          INT            NOT NULL,
    BatchNo         VARCHAR(100)   NULL,
    ExpiryDate      DATE           NULL,
    MovementType    VARCHAR(30)    NOT NULL,   -- STOCK_ENTRY, TRANSFER_OUT, TRANSFER_CANCEL, RECEIPT_IN, LOCAL_PURCHASE, CAMP_ISSUE, CAMP_RETURN
    InQty           INT            NOT NULL DEFAULT 0,
    OutQty          INT            NOT NULL DEFAULT 0,
    UnitCost        DECIMAL(14, 2) NULL,
    RefType         VARCHAR(30)    NOT NULL,
    RefID           INT            NOT NULL,
    RefNo           VARCHAR(50)    NULL,
    CreatedBy       VARCHAR(100)   NOT NULL,
    CreatedDate     DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY IX_StockLedger_Store_Item (FacilityID, ItemID, BatchNo),
    KEY IX_StockLedger_Ref (RefType, RefID)
);

-- ---------------------------------------------------------------------
-- 3. Uploaded documents (receipt Excel / PDF, local purchase invoice)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_stock_document (
    DocumentID      INT AUTO_INCREMENT PRIMARY KEY,
    DocType         VARCHAR(30)    NOT NULL,   -- RECEIPT_UPLOAD, LP_INVOICE
    FacilityID      INT            NOT NULL,   -- uploading store
    RefID           INT            NULL,       -- TransferID for receipts, LocalPurchaseID once linked
    FileName        VARCHAR(255)   NOT NULL,
    ContentType     VARCHAR(100)   NULL,
    FileSize        BIGINT         NOT NULL,
    Content         LONGBLOB       NOT NULL,
    CreatedBy       VARCHAR(100)   NOT NULL,
    CreatedDate     DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY IX_StockDocument_Ref (DocType, RefID)
);

-- ---------------------------------------------------------------------
-- 4. Receipt discrepancy (short / damaged), closed by the sender
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_stock_discrepancy (
    DiscrepancyID       INT AUTO_INCREMENT PRIMARY KEY,
    TransferID          INT            NOT NULL,
    TransferLineID      INT            NOT NULL,
    ReceiptID           INT            NOT NULL,
    SenderFacilityID    INT            NOT NULL,
    ReceiverFacilityID  INT            NOT NULL,
    ItemID              INT            NOT NULL,
    BatchNo             VARCHAR(100)   NULL,
    ShortQty            INT            NOT NULL DEFAULT 0,
    DamagedQty          INT            NOT NULL DEFAULT 0,
    Reason              VARCHAR(50)    NOT NULL,
    Remarks             VARCHAR(500)   NULL,
    Status              VARCHAR(20)    NOT NULL DEFAULT 'Open',  -- Open, WrittenOff, Redispatched, Returned
    ClosedBy            VARCHAR(100)   NULL,
    ClosedDate          DATETIME       NULL,
    CreatedBy           VARCHAR(100)   NOT NULL,
    CreatedDate         DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    KEY IX_StockDiscrepancy_Sender (SenderFacilityID, Status),
    KEY IX_StockDiscrepancy_Transfer (TransferID)
);

-- ---------------------------------------------------------------------
-- 5. Local purchase (pending until the level above approves)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_local_purchase (
    LocalPurchaseID         INT AUTO_INCREMENT PRIMARY KEY,
    LocalPurchaseNo         VARCHAR(50)    NOT NULL,
    PurchasingFacilityID    INT            NOT NULL,
    ApproverFacilityID      INT            NOT NULL,
    ItemClass               VARCHAR(30)    NOT NULL,
    ManufacturerID          INT            NOT NULL,
    SupplierID              INT            NOT NULL,
    InvoiceNo               VARCHAR(100)   NOT NULL,
    InvoiceDate             DATE           NOT NULL,
    InvoiceCost             DECIMAL(14, 2) NOT NULL,
    PerItemCost             DECIMAL(14, 4) NOT NULL,
    InvoiceDocumentID       INT            NOT NULL,
    ApprovalStatus          VARCHAR(20)    NOT NULL DEFAULT 'Pending',  -- Pending, Approved, Rejected
    Reason                  VARCHAR(500)   NULL,
    ActionBy                VARCHAR(100)   NULL,
    ActionDate              DATETIME       NULL,
    Deleted                 TINYINT(1)     NOT NULL DEFAULT 0,
    CreatedBy               VARCHAR(100)   NOT NULL,
    CreatedDate             DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY UX_LocalPurchase_No (LocalPurchaseNo),
    KEY IX_LocalPurchase_Purchaser (PurchasingFacilityID, ApprovalStatus),
    KEY IX_LocalPurchase_Approver (ApproverFacilityID, ApprovalStatus)
);

CREATE TABLE IF NOT EXISTS t_local_purchase_line (
    LocalPurchaseLineID     INT AUTO_INCREMENT PRIMARY KEY,
    LocalPurchaseID         INT            NOT NULL,
    ItemID                  INT            NOT NULL,
    Quantity                INT            NOT NULL,
    BatchNo                 VARCHAR(100)   NULL,
    ExpiryDate              DATE           NULL,
    UnitCost                DECIMAL(14, 4) NOT NULL,
    Deleted                 TINYINT(1)     NOT NULL DEFAULT 0,
    KEY IX_LocalPurchaseLine_Header (LocalPurchaseID)
);

-- ---------------------------------------------------------------------
-- 6. Issue to camp (Block / TU)
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS t_camp_issue (
    CampIssueID         INT AUTO_INCREMENT PRIMARY KEY,
    CampIssueNo         VARCHAR(50)    NOT NULL,
    FacilityID          INT            NOT NULL,   -- issuing Block / TU store
    CampID              INT            NOT NULL,   -- m_facility.FacilityID of the camp
    IssueDate           DATE           NOT NULL,
    PersonsScreened     INT            NULL,
    TestsDone           INT            NULL,
    Remarks             VARCHAR(500)   NULL,
    Deleted             TINYINT(1)     NOT NULL DEFAULT 0,
    CreatedBy           VARCHAR(100)   NOT NULL,
    CreatedDate         DATETIME       NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY UX_CampIssue_No (CampIssueNo),
    KEY IX_CampIssue_Store (FacilityID, IssueDate)
);

CREATE TABLE IF NOT EXISTS t_camp_issue_line (
    CampIssueLineID     INT AUTO_INCREMENT PRIMARY KEY,
    CampIssueID         INT            NOT NULL,
    ItemID              INT            NOT NULL,
    BatchNo             VARCHAR(100)   NULL,
    ExpiryDate          DATE           NULL,
    QuantityIssued      INT            NOT NULL,
    ReturnedQty         INT            NOT NULL DEFAULT 0,
    UnitCost            DECIMAL(14, 4) NULL,
    Deleted             TINYINT(1)     NOT NULL DEFAULT 0,
    KEY IX_CampIssueLine_Header (CampIssueID)
);

-- ---------------------------------------------------------------------
-- 7. Columns on existing tables
-- ---------------------------------------------------------------------
-- 7a. Stock entry number on t_stock_invoice
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 't_stock_invoice' AND COLUMN_NAME = 'StockEntryNo');
SET @ddl := IF(@c = 0, 'ALTER TABLE t_stock_invoice ADD COLUMN StockEntryNo VARCHAR(50) NULL',
               'SELECT ''t_stock_invoice.StockEntryNo already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 7b. Transfer / receipt header fields on t_inventory_movement
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 't_inventory_movement' AND COLUMN_NAME = 'ChallanNo');
SET @ddl := IF(@c = 0, 'ALTER TABLE t_inventory_movement ADD COLUMN ChallanNo VARCHAR(100) NULL, ADD COLUMN ItemClass VARCHAR(30) NULL, ADD COLUMN EntryMethod VARCHAR(20) NULL, ADD COLUMN DocumentID INT NULL',
               'SELECT ''t_inventory_movement.ChallanNo already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;

-- 7c. Receipt line -> transfer line link and discrepancy reason on t_inventory_movement_line
SET @c := (SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE()
           AND TABLE_NAME = 't_inventory_movement_line' AND COLUMN_NAME = 'AgainstMovementLineID');
SET @ddl := IF(@c = 0, 'ALTER TABLE t_inventory_movement_line ADD COLUMN AgainstMovementLineID INT NULL, ADD COLUMN DiscrepancyReason VARCHAR(50) NULL, ADD INDEX IX_MovementLine_Against (AgainstMovementLineID)',
               'SELECT ''t_inventory_movement_line.AgainstMovementLineID already exists''');
PREPARE stmt FROM @ddl; EXECUTE stmt; DEALLOCATE PREPARE stmt;
