-- STOP-690 (S7.5): in-app alerts, e.g. transfer not received in 7 days. Safe to re-run.
CREATE TABLE IF NOT EXISTS t_inventory_alert (
    AlertID      INT AUTO_INCREMENT PRIMARY KEY,
    AlertType    VARCHAR(30)  NOT NULL COMMENT 'TRANSFER_NOT_RECEIVED | DISCREPANCY_OPEN',
    ReferenceID  INT          NOT NULL COMMENT 'MovementID / DiscrepancyID',
    ReferenceNo  VARCHAR(50)  NULL,
    FacilityID   INT          NOT NULL COMMENT 'store whose Inventory users see the alert',
    Message      VARCHAR(500) NOT NULL,
    DueSince     DATE         NULL,
    CreatedDate  DATETIME     NOT NULL DEFAULT CURRENT_TIMESTAMP,
    UNIQUE KEY UQ_InventoryAlert (AlertType, ReferenceID, FacilityID),
    KEY IX_InventoryAlert_Facility (FacilityID, CreatedDate)
);

CREATE TABLE IF NOT EXISTS t_inventory_alert_read (
    AlertID   INT      NOT NULL,
    UserID    INT      NOT NULL,
    ReadDate  DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (AlertID, UserID)
);
