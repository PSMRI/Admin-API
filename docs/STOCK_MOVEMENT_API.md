# Stock Movement API (BRD section 3)

Implements "Stock Movement – Backend API Requirements" (3 Dec 2026). All endpoints are under the Admin API base URL,
take a JSON body (`POST`, multipart for uploads) and return the usual envelope:

```json
{ "statusCode": 200, "status": "Success", "errorMessage": "Success", "data": { } }
```

- Validation errors: `statusCode 5000` with a readable `errorMessage`. Role / store not allowed: `403`. Missing or
  expired token: `5002`.
- The user's store, role and level come from the token (`Jwttoken` cookie or header) and the Inventory Work Location
  Mapping. Send `usrMappingID` only when the user has more than one Inventory mapping.
- Level of a store = its location: block set → `Block/TU`, district → `District`, state → `State`, none → `National`.
- Price fields (`unitCost`, `invoiceCost`, `lineAmount`, `unitPrice`) are returned only to price roles
  (`inventory.indent.price-roles`). Receipts / transfer prints show `unitPrice` to National only.
- Lists take `pageNo` (from 1), `pageSize` (default 20, max 500) and return `{ "items": [], "totalCount": n }`.
- System numbers: `PREFIX/STORECODE/YEAR/000001` (`NAT` for National). Prefixes: `STE`, `TRF`, `RCP`, `LP`, `ISS`.
  One running sequence per prefix and year (`t_stock_doc_sequence`).
- Every movement writes `t_stock_ledger` (store, item, batch, expiry, type, IN / OUT, cost, reference, user, time) and
  `t_inventory_audit`. Nothing is deleted.

**Database:** run `src/main/resources/db/stock_movement_api.sql` (after `asset_category_master.sql` and
`indent_management.sql`). It is safe to re-run.

**Config (optional):** `inventory.stock.issue-method=FEFO|FIFO` (default FEFO), `inventory.stock.near-expiry-days`
(default 90), `inventory.camp.facility-type-ids` (camp facility types; default: type name contains "camp").

## Endpoint map

| # | Endpoint | Notes |
|---|---|---|
| L1 | `inventory/getUserStoreContext` | user, role, level, store, parent store, state / district / block, `canViewPrice` |
| L2 | `inventory/getManufacturers` | `{ providerServiceMapID? }` |
| L3 | `inventory/getSuppliers` | `{ providerServiceMapID?, includeLocal }`; local suppliers of the user's state get `isLocal: true` |
| L4 | `inventory/saveLocalSupplier` | District / Block; stored in `m_supplier` with code `LOCAL-…` and the user's state |
| L5 | `inventory/getItemsByClass` | `{ itemClass, searchText?, onlyInStock }` |
| L6 | `inventory/getItemBatches` | `{ itemID }`; unexpired batches at my store, FEFO / FIFO, `nearExpiry` |
| L7 | `inventory/getTransferDestinations` | `{ parentID?, level }`; National: any; State: own districts; District: own blocks |
| L8 | `inventory/getCamps` | camps (child facilities of camp type) of my Block / TU |
| SE1 | `inventory/stockEntry/save` | National Store Manager / SuperAdmin; returns `stockEntryNo`, `invoiceCostMismatch` |
| SE2 | `inventory/stockEntry/list` | |
| SE3 | `inventory/stockEntry/getByID` | `{ stockEntryID }` |
| IN1–IN6 | `/indent/*` | already served by the Indent API (`INDENT_API.md`); `indent/forTransfer` = IN6 |
| TR1 | `inventory/transfer/getNewTransferInfo` | number preview, date, from store |
| TR2 | `inventory/transfer/save` | deepest location is the destination; stock leaves the sender (row-locked); `In Transit` |
| TR3 | `inventory/transfer/list` | `{ direction: Sent / Incoming, status?, … }` with `ageingDays` |
| TR4 | `inventory/transfer/getReceipt` | print data; reprint any time |
| TR5 | `inventory/transfer/cancel` | `{ transferID, reason }`; only In Transit with nothing received; stock returned |
| RC1 | `inventory/receipt/getPendingTransfers` | In Transit / Partially Received to my store |
| RC2 | `inventory/receipt/getTransferLines` | `pendingQty` per line |
| RC3 | `inventory/receipt/save` | actual qty into stock; short / damaged → `t_stock_discrepancy`; transfer → Received / Partially Received |
| RC4 | `inventory/receipt/downloadTemplate` | `.xlsx` of the pending lines |
| RC5 | `inventory/receipt/uploadDocument` | multipart `transferID`, `file` (.xlsx / .pdf, 10 MB), State only; returns parsed lines + row errors |
| LP1 | `inventory/localPurchase/uploadInvoice` | multipart `file` (PDF / image, 5 MB) |
| LP2 | `inventory/localPurchase/save` | Pending; `perItemCost = invoiceCost ÷ total quantity` |
| LP3 | `inventory/localPurchase/list` | `{ direction: Mine / ForApproval, … }` |
| LP4 | `inventory/localPurchase/getByID` | lines, invoice file, approval history |
| LP5 | `inventory/localPurchase/approve` | store directly above only; stock IN on Approve |
| — | `inventory/document/download` | `{ documentID }` (own store's file, or an invoice you approve) |
| IC1 | `inventory/campIssue/save` | OUT for issued, IN for returned |
| IC2 | `inventory/campIssue/updateReturn` | returned can only go up, to at most issued |
| IC3 | `inventory/campIssue/list` | issued, returned, consumed per issue and line |

Request and response fields follow the requirements document; see the controller
`controller/stockmovement/StockMovementController.java` for the exact names.

## Decisions taken on the open questions

| Question | Decision in this version |
|---|---|
| Reuse existing tables? | Transfers and receipts reuse `t_inventory_movement` (+ new columns); stock stays in `t_itemstockentry`. New tables for ledger, discrepancy, documents, local purchase, camp issue. |
| Number formats | `STE`, `RCP`, `LP`, `ISS` follow the `TRF` pattern. |
| Local purchase cost with several lines | One invoice cost split by total quantity (same `perItemCost` on every line). |
| Local purchase invoice cost visibility | Shown to the purchaser and the approver. |
| Transfer cancel | Allowed for the sending Store Manager while In Transit and nothing received. |
| A receipt line | Settles its transfer line in one go: actual + damaged + short = transferred. |

## Not in this version

- Closing a discrepancy (Write-off / Re-dispatch / Return), Return to the level above, stock adjustment and opening
  balance: no API yet (open questions in the requirements).
- Alerts: `transfer/list` returns `ageingDays` and the Indent API has `indent/pendingAlerts`, but no notification
  (in-app, SMS or email) is sent yet for a transfer not received in 7 days.
- Existing reports (`/inventoryReport/*`) still read `t_itemstockentry`; they do not use `t_stock_ledger` yet.
