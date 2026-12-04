-- Asset / stock tables used by the Indent and Stock Movement APIs.
-- Safe to run on any DB: creates only the tables that are missing, changes nothing else.
-- m_asset_category is not touched (keep your existing asset master).

CREATE TABLE IF NOT EXISTS t_asset_entry (
    AssetEntryID INT NOT NULL AUTO_INCREMENT,
    AssetCategoryID INT NOT NULL,
    ManufacturerID INT NOT NULL,
    SupplierID INT NOT NULL,
    InvoiceNumber VARCHAR(150) NOT NULL,
    InvoiceDate DATE NOT NULL,
    PurchaseOrderNumber VARCHAR(150) NULL,
    Model VARCHAR(255) NOT NULL,
    Quantity INT NOT NULL,
    TotalPrice DECIMAL(14, 2) NOT NULL,
    PerItemRate DECIMAL(14, 2) NOT NULL,
    FacilityID INT NOT NULL,
    Remarks TEXT NULL,
    CreatedBy VARCHAR(100) NOT NULL,
    CreatedDate DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (AssetEntryID),
    KEY IX_AssetEntry_Facility_Date (FacilityID, InvoiceDate)
);

CREATE TABLE IF NOT EXISTS t_asset_unit (
    AssetID INT NOT NULL AUTO_INCREMENT,
    AssetEntryID INT NOT NULL,
    AssetCategoryID INT NOT NULL,
    SerialNumber VARCHAR(150) NOT NULL,
    WarrantyUpTo DATE NULL,
    ItemsInsideBox TEXT NULL,
    Remarks TEXT NULL,
    Status VARCHAR(20) NOT NULL DEFAULT 'Active',
    PRIMARY KEY (AssetID),
    UNIQUE KEY UK_AssetUnit_Category_Serial (AssetCategoryID, SerialNumber),
    KEY IX_AssetUnit_Entry (AssetEntryID)
);

CREATE TABLE IF NOT EXISTS t_stock_invoice (
    StockInvoiceID INT NOT NULL AUTO_INCREMENT,
    EntryDate DATE NOT NULL,
    InvoiceDate DATE NOT NULL,
    ManufacturerID INT NOT NULL,
    SupplierID INT NOT NULL,
    InvoiceCost DECIMAL(14, 2) NOT NULL,
    ItemClass VARCHAR(30) NOT NULL,
    ReferenceNumber VARCHAR(150) NOT NULL,
    InvoiceNumber VARCHAR(150) NOT NULL,
    PurchaseOrderNumber VARCHAR(150) NULL,
    FacilityID INT NOT NULL,
    ProviderServiceMapID INT NULL,
    Status VARCHAR(30) NOT NULL DEFAULT 'Saved',
    Deleted TINYINT(1) NOT NULL DEFAULT 0,
    CreatedBy VARCHAR(100) NOT NULL,
    CreatedDate DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (StockInvoiceID),
    UNIQUE KEY UK_StockInvoice_Supplier_Invoice (SupplierID, InvoiceNumber),
    KEY IX_StockInvoice_Facility_Date (FacilityID, EntryDate)
);

CREATE TABLE IF NOT EXISTS t_stock_invoice_line (
    StockInvoiceLineID INT NOT NULL AUTO_INCREMENT,
    StockInvoiceID INT NOT NULL,
    ItemID INT NOT NULL,
    Quantity INT NOT NULL,
    PerItemCost DECIMAL(14, 2) NOT NULL,
    LineAmount DECIMAL(14, 2) NOT NULL,
    BatchNo VARCHAR(150) NULL,
    ExpiryDate DATE NULL,
    Deleted TINYINT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (StockInvoiceLineID),
    UNIQUE KEY UK_StockInvoice_Line_Item (StockInvoiceID, ItemID),
    KEY IX_StockInvoice_Line_Invoice (StockInvoiceID)
);

CREATE TABLE IF NOT EXISTS t_inventory_movement (
    MovementID INT NOT NULL AUTO_INCREMENT,
    MovementNumber VARCHAR(100) NOT NULL,
    MovementType VARCHAR(30) NOT NULL,
    MovementDate DATE NOT NULL,
    ReferenceNumber VARCHAR(150) NULL,
    FromFacilityID INT NULL,
    ToFacilityID INT NULL,
    AgainstIndentID INT NULL,
    Status VARCHAR(30) NOT NULL,
    Remarks TEXT NULL,
    Reason TEXT NULL,
    CampFacilityID INT NULL,
    CreatedBy VARCHAR(100) NOT NULL,
    CreatedDate DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    Deleted TINYINT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (MovementID),
    UNIQUE KEY UK_InventoryMovement_Number (MovementNumber),
    KEY IX_InventoryMovement_Type_Date (MovementType, MovementDate),
    KEY IX_InventoryMovement_Stores (FromFacilityID, ToFacilityID)
);

CREATE TABLE IF NOT EXISTS t_inventory_movement_line (
    MovementLineID INT NOT NULL AUTO_INCREMENT,
    MovementID INT NOT NULL,
    ItemID INT NULL,
    AssetID INT NULL,
    BatchNo VARCHAR(150) NULL,
    ExpiryDate DATE NULL,
    RequestedQuantity INT NULL,
    ApprovedQuantity INT NULL,
    TransferredQuantity INT NULL,
    ActualQuantity INT NULL,
    DamagedQuantity INT NULL,
    ReturnedQuantity INT NULL,
    IssuedQuantity INT NULL,
    UnitCost DECIMAL(14, 2) NULL,
    Remarks TEXT NULL,
    Deleted TINYINT(1) NOT NULL DEFAULT 0,
    PRIMARY KEY (MovementLineID),
    KEY IX_InventoryMovementLine_Movement (MovementID)
);

CREATE TABLE IF NOT EXISTS t_inventory_audit (
    AuditID INT NOT NULL AUTO_INCREMENT,
    EntityType VARCHAR(100) NOT NULL,
    EntityID INT NULL,
    Action VARCHAR(100) NOT NULL,
    OldValue TEXT NULL,
    NewValue TEXT NULL,
    CreatedBy VARCHAR(100) NOT NULL,
    CreatedDate DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (AuditID),
    KEY IX_InventoryAudit_Entity (EntityType, EntityID)
);
