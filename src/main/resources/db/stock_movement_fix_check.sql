-- =====================================================================
-- READ-ONLY check: inventory movements saved before the v1.4 status fix
--
-- Before v1.4, InventoryMovementServiceImpl compared the saved status with an
-- exact, case-sensitive string, so these movements were saved WITHOUT moving stock:
--   TRANSFER saved as "In Transit" (the default; compared with "IN_TRANSIT"):
--            sender's stock was not reduced. A TRANSFER sent with status exactly
--            "IN_TRANSIT" did move stock and is not listed.
--   RECEIPT  always saved as "Received" (compared with "RECEIVED"):
--            receiver's stock was never increased.
-- Not affected: camp issue ("Issued" matched) and local purchase ("Approved").
--
-- This script changes nothing. It shows what is affected so the team can decide
-- whether it was only test data (then clean the test data) or whether real
-- stock must be corrected through an approved stock adjustment.
--
-- Set the time the v1.4 build went live on this database:
-- =====================================================================
SET @fix_deployed_at := '2026-12-02 23:59:59';

-- 1. How many movements are affected, by type
SELECT m.MovementType, m.Status, COUNT(*) AS movements, MIN(m.CreatedDate) AS first_saved, MAX(m.CreatedDate) AS last_saved
FROM t_inventory_movement m
WHERE m.Deleted = 0 AND m.CreatedDate < @fix_deployed_at
  AND ( (m.MovementType = 'TRANSFER' AND UPPER(REPLACE(REPLACE(m.Status, ' ', '_'), '-', '_')) = 'IN_TRANSIT'
                                   AND BINARY m.Status <> BINARY 'IN_TRANSIT')
     OR (m.MovementType = 'RECEIPT'  AND UPPER(m.Status) = 'RECEIVED' AND BINARY m.Status <> BINARY 'RECEIVED') )
GROUP BY m.MovementType, m.Status;

-- 2. Line-level detail with the stock change that was missed
SELECT m.MovementID, m.MovementNumber, m.MovementType, m.Status, m.CreatedDate, m.CreatedBy,
       CASE WHEN m.MovementType = 'RECEIPT' THEN m.ToFacilityID ELSE m.FromFacilityID END AS FacilityID,
       l.ItemID, l.BatchNo,
       CASE m.MovementType
            WHEN 'TRANSFER'   THEN -COALESCE(l.TransferredQuantity, 0)
            WHEN 'RECEIPT'    THEN  COALESCE(l.ActualQuantity, 0) END AS MissedStockChange
FROM t_inventory_movement m
JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND l.Deleted = 0
WHERE m.Deleted = 0 AND m.CreatedDate < @fix_deployed_at
  AND ( (m.MovementType = 'TRANSFER' AND UPPER(REPLACE(REPLACE(m.Status, ' ', '_'), '-', '_')) = 'IN_TRANSIT'
                                   AND BINARY m.Status <> BINARY 'IN_TRANSIT')
     OR (m.MovementType = 'RECEIPT'  AND UPPER(m.Status) = 'RECEIVED' AND BINARY m.Status <> BINARY 'RECEIVED') )
ORDER BY m.CreatedDate, m.MovementID, l.MovementLineID;

-- 3. Per store and item: current stock vs. stock if the missed changes had been applied
SELECT x.FacilityID, f.FacilityName, x.ItemID, i.ItemName,
       COALESCE(s.CurrentStock, 0)                    AS CurrentStock,
       x.MissedStockChange,
       COALESCE(s.CurrentStock, 0) + x.MissedStockChange AS StockAfterCorrection,
       CASE WHEN COALESCE(s.CurrentStock, 0) + x.MissedStockChange < 0 THEN 'NEGATIVE - check' ELSE '' END AS Flag
FROM (
    SELECT CASE WHEN m.MovementType = 'RECEIPT' THEN m.ToFacilityID ELSE m.FromFacilityID END AS FacilityID,
           l.ItemID,
           SUM(CASE m.MovementType
                    WHEN 'TRANSFER'   THEN -COALESCE(l.TransferredQuantity, 0)
                    WHEN 'RECEIPT'    THEN  COALESCE(l.ActualQuantity, 0) END) AS MissedStockChange
    FROM t_inventory_movement m
    JOIN t_inventory_movement_line l ON l.MovementID = m.MovementID AND l.Deleted = 0
    WHERE m.Deleted = 0 AND m.CreatedDate < @fix_deployed_at
      AND ( (m.MovementType = 'TRANSFER' AND UPPER(REPLACE(REPLACE(m.Status, ' ', '_'), '-', '_')) = 'IN_TRANSIT'
                                       AND BINARY m.Status <> BINARY 'IN_TRANSIT')
         OR (m.MovementType = 'RECEIPT'  AND UPPER(m.Status) = 'RECEIVED' AND BINARY m.Status <> BINARY 'RECEIVED') )
      AND l.ItemID IS NOT NULL
    GROUP BY 1, 2
) x
LEFT JOIN (SELECT FacilityID, ItemID, SUM(QuantityInHand) AS CurrentStock
           FROM t_itemstockentry WHERE Deleted = 0 GROUP BY FacilityID, ItemID) s
       ON s.FacilityID = x.FacilityID AND s.ItemID = x.ItemID
LEFT JOIN m_facility f ON f.FacilityID = x.FacilityID
LEFT JOIN m_item i ON i.ItemID = x.ItemID
ORDER BY f.FacilityName, i.ItemName;
