-- Location / user / file columns on t_inventory_audit (same as AMRIT-DB migration V164).
-- Needed by the audit log (filter by state / district / store) and audit file downloads.
-- Safe to re-run: each column, index and trigger is added only when missing.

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

SET @t := 't_inventory_audit';

SET @c := 'UserID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN UserID INT NULL COMMENT ''m_user.UserID of the actor''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'ProviderServiceMapID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN ProviderServiceMapID INT NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'StateID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN StateID INT NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'DistrictID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN DistrictID INT NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'BlockID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN BlockID INT NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'FacilityID';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN FacilityID INT NULL COMMENT ''m_facility - store of the actor''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'Source';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN Source VARCHAR(50) NULL COMMENT ''inventory | admin | ...''', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'FileName';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN FileName VARCHAR(255) NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @c := 'FileContent';
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.COLUMNS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND COLUMN_NAME = @c) = 0,
    'ALTER TABLE t_inventory_audit ADD COLUMN FileContent LONGBLOB NULL', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- indexes for the location / date filters of the audit log
SET @ddl := IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND INDEX_NAME = 'IX_InventoryAudit_Location') = 0,
    'CREATE INDEX IX_InventoryAudit_Location ON t_inventory_audit (StateID, DistrictID, FacilityID)', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

SET @ddl := IF((SELECT COUNT(*) FROM information_schema.STATISTICS WHERE TABLE_SCHEMA = DATABASE() AND TABLE_NAME = @t AND INDEX_NAME = 'IX_InventoryAudit_Date') = 0,
    'CREATE INDEX IX_InventoryAudit_Date ON t_inventory_audit (CreatedDate)', 'SELECT 1');
PREPARE s FROM @ddl; EXECUTE s; DEALLOCATE PREPARE s;

-- append-only: refuse UPDATE and DELETE on the audit log
DROP TRIGGER IF EXISTS trg_inventory_audit_no_update;
CREATE TRIGGER trg_inventory_audit_no_update BEFORE UPDATE ON t_inventory_audit FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 't_inventory_audit is append-only';

DROP TRIGGER IF EXISTS trg_inventory_audit_no_delete;
CREATE TRIGGER trg_inventory_audit_no_delete BEFORE DELETE ON t_inventory_audit FOR EACH ROW
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 't_inventory_audit is append-only';
