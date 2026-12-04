# AMRIT Inventory – Indent API (Technical Document)

Version 1.5 · 02-Dec-2026 · Admin-API, package `com.iemr.admin`
Aligned with "AMRIT Inventory – Indent API Spec (UI requirements)" of 2-Dec-2026. API numbers below are the
spec's numbers. Section 14 has the change log; section 13 lists the spec's open questions and what the
code does today.

## 1. Overview

An **indent** is a bottom-up stock request. A store raises it to the store directly above it
(Block / TU → District → State → National). The level above approves, partially approves, rejects or
holds each line. One or more **transfers** against the indent fulfil it.

| Concern | Rule |
|---|---|
| Direction | Always to the store directly above: `m_facility.ParentFacilityID` of the requesting store. |
| Stores and roles | From the logged-in user's `m_UserServiceRoleMapping` row for the Inventory service line. Never sent by the client. |
| Indent types | `CONSUMABLES_MEDICINES`; `ASSETS` only when `inventory.indent.assets-enabled=true` (off by default, see 5.1). |
| Fulfilment | `Fulfilled` when, for every line with approved qty > 0, transferred qty ≥ approved qty. |
| Transfers without an indent | Allowed; not linked to any indent. |
| Pending alert | `Submitted` / `Hold` with the level above for 3+ days (configurable). |
| Duplicate check | On submit, a line is flagged when the same store has another open indent for the same item / asset. Only the approver sees it. |
| Cancel | The requester can withdraw a `Submitted` indent while every line is still `Pending`. |

### 1.1 Code layout

| Layer | Class |
|---|---|
| Controller | `controller/indentRequest/IndentRequestController` (base path `/indent`) |
| Workflow service | `service/indent/IndentService`, `IndentServiceImpl` |
| Register / export | `service/indent/IndentRegisterService`, `IndentRegisterServiceImpl`, `SimplePdfWriter` |
| Access and views | `IndentAccess` (store, role, scope), `IndentUserResolver` (userId from Jwttoken), `IndentViewBuilder` (JSON, names, ageing, date-only fields) |
| Errors | `IndentException` (status code, message, `fieldErrors`), `model/indent/IndentFieldError` |
| Transfer link | `service/inventorymovement/InventoryMovementServiceImpl` calls `IndentService.lockAndValidateTransfer` and `refreshFulfilmentInTransaction` inside its own transaction (API 18, transfer cancel) |
| Entities | `data/indent/Indent`, `IndentItem`, `IndentStatusHistory` |
| Request models | `model/indent/IndentSaveRequest`, `IndentActionRequest`, `IndentCancelRequest`, `IndentListFilter`, `IndentTransferCheck` |
| Repositories | `repo/indent/IndentRepo`, `IndentItemRepo`, `IndentStatusHistoryRepo`, `IndentRegisterDao` (paged lists, counts), `IndentLookupDao` (native look-ups into other modules) |
| Item to Store Mapping | `controller/itemfacilitymapping/MItemFacilityMappingController` and its service / repo / entities (API 22) |
| Migration | `src/main/resources/db/indent_management.sql` (safe to re-run) |
| Config | `inventory.indent.*` in `application.properties` (section 8) |

## 2. Common rules

### 2.1 Base configuration

- Base URL, `Authorization` header, `Jwttoken` cookie (or header), `usrMappingId` for multi-store users:
  as in `INVENTORY_API.md`.
- Dates in requests: `yyyy-MM-dd`.
- Timestamps in responses: `yyyy-MM-dd'T'HH:mm:ss.SSS'Z'`.
- Date-only fields (`indentDate`, `requiredByDate`) are returned as `yyyy-MM-dd`.
- Prices are never returned by indent APIs.

### 2.2 Role check

Every indent API checks the caller's **role** as well as their store. Role and store come from the caller's
`m_UserServiceRoleMapping` row (RoleID → `m_role`, FacilityID) for the Inventory service line
(`m_providerservicemapping` → `m_servicemaster.ServiceName = 'Inventory'`, the same rule as
`AssetUserMappingRepo.findActiveInventoryMappings`).

**One mapping, one role.** When the user has more than one Inventory mapping, `usrMappingId` is mandatory on
every indent API (400 otherwise), and only that mapping's role and store are used, including for the
`formDefaults` flags. This matches `/inventoryMovement/save`. The UI gets the list for its store switcher from
`GET /indent/myStores` (5.0).

**One role configuration.** The movement API (`/inventoryMovement/save`, `/cancel`, `/audit/getAll`) uses the same
mechanism: TRANSFER and transfer cancel use the indent approver list; receipt, local purchase, camp issue and audit
have their own `inventory.movement.*` lists (section 12). Asset Entry and National Stock Entry still check role
names in their own controllers.

| API | Block / TU Store User | District Store Mgr | State Store Mgr | National Store Mgr | Admins, Viewer |
|---|---|---|---|---|---|
| save, submit, deleteDraft, cancel | Yes | Yes | Yes | No (no level above) | No |
| raised, get one, history (own indents) | Yes | Yes | Yes | No | No |
| forApproval, action, pendingAlerts, alertCount | No | Yes | Yes | Yes | No |
| forTransfer, transfer save / cancel against an indent | No | Yes | Yes | Yes | No |
| register, register/export | Own store | Own + below | Own + below | All | Own + below (view only) |

**How roles are recognised** (section 12): by `m_role.RoleID` when the `*-role-ids` settings are filled
(recommended for go-live), otherwise by the **exact** role name, case-insensitive. There is no pattern
matching: a renamed role ("District Store Incharge") or a test role containing "Store Manager" gets nothing
until it is added to the list. The application logs a warning at start-up while roles are still matched by name.

| Capability | Default role names (used when no IDs are configured) |
|---|---|
| Requester (and the store must have a parent store) | Block / TU Store User, District Store Manager, State Store Manager |
| Approver | District Store Manager, State Store Manager, National Store Manager |
| canViewPrice | National Store Manager, National Admin, Super Admin, Inventory Super Admin |
| Global viewer (all stores, even without a store mapping) | Super Admin, Inventory Super Admin, National Admin |

A failed check returns `statusCode 403` with an `errorMessage` naming the reason, e.g.
"Your role (Inventory Viewer) cannot raise an indent. Only a Block / TU Store User or a District / State Store Manager can."

Read-only detail: anyone whose register scope covers the requesting or supplying store can also open
`GET /indent/{indentId}` and its history (view only), so register rows can be opened. Drafts are visible
only to the requesting store.

### 2.3 Response and errors

Success: `{ "data": …, "statusCode": 200, "errorMessage": "Success", "status": "Success" }`.

Every failure from an indent API:

```json
{
  "data": null,
  "statusCode": 400,
  "status": "Failure",
  "errorMessage": "2 lines have errors",
  "fieldErrors": [
    { "lineIndex": 0, "itemId": 88, "field": "requestedQty", "message": "Requested qty must be more than 0" },
    { "lineIndex": 3, "itemId": 44, "field": "requiredByDate", "message": "Required by date must be a future date" }
  ]
}
```

- `fieldErrors` is present on validation failures. `lineIndex` is the 0-based position in the request;
  header errors have `lineIndex: null`. `/indent/action` uses `indentItemId` instead of `lineIndex`.
- `errorMessage` is the single message when there is one problem, otherwise "N lines have errors".

| statusCode | Meaning |
|---|---|
| 200 | Success |
| 400 | Validation or business-rule failure |
| 401 | Missing / invalid Jwttoken |
| 403 | Role or store not allowed |
| 404 | Indent not found |
| 5000 / 5005 | Generic / database failure |

### 2.4 Pagination (raised, forApproval, register)

Query: `pageNo` (from 1, default 1), `pageSize` (default 20, max 100). Response `data`:

```json
{ "totalRecords": 134, "pageNo": 1, "pageSize": 20, "rows": [ ] }
```

## 3. Form fields and statuses

| Field | Source / values | Rule |
|---|---|---|
| Indent No. | `IND/<StoreCode>/<YYYY>/<NNNNNN>` | System-generated, unique; yearly sequence. No FacilityCode → `S<FacilityID>`. |
| Indent Date | Today | Read-only, `yyyy-MM-dd`. |
| From / To Store | User's store / its parent store | Read-only. |
| Store Manager ID / Name | Logged-in user (`m_user`) | Set on save and submit. |
| Indent Type | `CONSUMABLES_MEDICINES`, `ASSETS` | Mandatory. |
| Item | Item class, category, name | Mandatory for Consumables / Medicines. |
| Asset + Model | Asset type → asset, model | Both mandatory for Assets. |
| Current Stock | Requesting store | Captured on save and on submit. |
| Threshold (Min) Level | `m_itemfacilitymapping.ThresholdLevel` | Items only; `belowThreshold` when stock < threshold. |
| Requested Qty | Whole number > 0 | Mandatory. |
| Required By Date | After today | Optional. |
| Remarks | Header and line | Optional; returned by save and get. |
| Approved Qty | 0 – Requested Qty | Approver. Reason mandatory when 0. |
| Action | Approve, Reject, Hold | Approver; reason mandatory for Reject / Hold. |

Header statuses: `Draft`, `Submitted`, `Approved`, `Partially Approved`, `Rejected`, `Hold`, `Fulfilled`, `Cancelled`.
Line statuses: `Pending`, `Approved`, `Partially Approved`, `Rejected`, `Hold`, `Fulfilled`, `Cancelled`.

```text
Pending ──Approve (qty = requested)──▶ Approved ──transfers ≥ approved──▶ Fulfilled
   │    ──Approve (0 < qty < req.)──▶ Partially Approved ──────────────▶ Fulfilled
   │    ──Approve (qty = 0) / Reject─▶ Rejected            (reason mandatory)
   │    ──Hold─────────────────────▶ Hold ──Approve / Reject──▶ …   (reason mandatory)
   └────Requester cancel (all lines Pending)──▶ Cancelled             (reason mandatory)
```

Header status from lines, in order: any `Pending` → Submitted; any `Hold` → Hold; all `Rejected` → Rejected;
every line approved in full → Approved; otherwise Partially Approved; every approved line fully transferred → Fulfilled.

## 4. API list

| # | Method | Path | Who |
|---|---|---|---|
| 0 | GET | `/indent/myStores` | Any user with an Inventory mapping (no `usrMappingId`) |
| 1 | GET | `/indent/formDefaults` | Any mapped role |
| 2 | GET | `/indent/itemCategories` | Any mapped role |
| 3 | GET | `/indent/assetTypes` | Any authenticated user |
| 4 | GET | `/indent/items` | Any mapped role |
| 5 | GET | `/indent/assets` | Any mapped role |
| 6 | POST | `/indent/save` | Requester |
| 7 | POST | `/indent/submit/{indentId}` | Requester |
| 8 | POST | `/indent/deleteDraft/{indentId}` | Requester |
| 9 | POST | `/indent/cancel/{indentId}` | Requester |
| 10 | GET | `/indent/raised` | Requester |
| 11 | GET | `/indent/{indentId}` | Requester / approver / scope viewer |
| 12 | GET | `/indent/{indentId}/history` | Requester / approver / scope viewer |
| 13 | GET | `/indent/forApproval` | Approver |
| 14 | POST | `/indent/action` | Approver |
| 15 | GET | `/indent/pendingAlerts` | Approver |
| 16 | GET | `/indent/alertCount` | Approver |
| 17 | GET | `/indent/forTransfer` | Approver |
| 18 | POST | `/inventoryMovement/save` (TRANSFER with `againstIndentId`) | Approver |
| 19 | POST | `/indent/refreshFulfilment/{indentId}` | System |
| 20 | GET | `/indent/register` | Any mapped role, own level and below |
| 21 | GET | `/indent/register/export` | Any mapped role, own level and below |
| 22 | POST | `/mapItemtoStrore`, `/editItemtoStrore`, `/updateItemStoreThreshold`, `/getItemMappingsByFacility`, `/getAllFacilityMappedData`, `/getSubStoreitem` | Admin (Item to Store Mapping) |

Renamed in v1.3: `/indent/filters/itemCategories` → `/indent/itemCategories`, `/indent/filters/assetTypes` → `/indent/assetTypes`.
Removed: `/indent/filters/stores`, `/indent/filters/statuses` (not in the spec).

## 5. Raise Indent screen

### 5.0 GET `/indent/myStores` (store switcher, new)

Every Inventory mapping of the logged-in user. No `usrMappingId` needed. Mappings to inactive stores are skipped.

```json
{
  "data": [
    { "usrMappingId": 27, "facilityId": 40, "storeName": "Khordha District Store",
      "parentFacilityId": 30, "parentStoreName": "Odisha State Store",
      "roleId": 42, "roleName": "District Store Manager",
      "canRaiseIndent": true, "canApprove": true, "canTransfer": true, "canViewPrice": false },
    { "usrMappingId": 33, "facilityId": 45, "storeName": "Khordha Block Store",
      "parentFacilityId": 40, "parentStoreName": "Khordha District Store",
      "roleId": 44, "roleName": "Block / TU Store User",
      "canRaiseIndent": true, "canApprove": false, "canTransfer": false, "canViewPrice": false }
  ]
}
```

Send the chosen `usrMappingId` on every other indent and movement call.

### 5.1 (API 1) GET `/indent/formDefaults`

```json
{
  "data": {
    "indentDate": "2026-12-01",
    "usrMappingId": 33,
    "roleId": 41,
    "roleName": "Block / TU Store User",
    "fromFacilityId": 45, "fromStoreName": "Khordha Block Store",
    "toFacilityId": 40, "toStoreName": "Khordha District Store",
    "storeManagerId": 105, "storeManagerName": "Ramesh Kumar Sahu",
    "canRaiseIndent": true,
    "canApprove": false,
    "canTransfer": false,
    "canViewPrice": false,
    "indentTypes": ["CONSUMABLES_MEDICINES"],
    "assetIndentsEnabled": false,
    "pendingAlertDays": 3
  }
}
```

- `indentTypes` lists `ASSETS` only when `inventory.indent.assets-enabled=true`. Asset transfers are not supported
  by the movement API yet, so an asset indent could be approved but never fulfilled; until then the Raise Indent
  screen should hide the Assets option (`assetIndentsEnabled = false`), and `save` rejects `ASSETS` with a
  `fieldErrors` entry on `indentType`.
- `canRaiseIndent` is false for National, admins and viewers, and when the store has no parent store;
  `canRaiseIndentReason` then says why.
- `canApprove` / `canTransfer` are true for District, State and National Store Managers.
- `roleId`, `roleName` and every `can…` flag come from the single mapping in use: the one named by
  `usrMappingId`, or the user's only Inventory mapping. A user with several mappings must send `usrMappingId`
  (400 otherwise), so the buttons always match the role the user picked.

### 5.2 (API 2) GET `/indent/itemCategories?itemClass=Medicines&usrMappingId=33`

```json
{ "data": [ { "itemCategoryId": 3, "itemCategoryName": "Tablets", "itemCategoryCode": "TAB", "itemClass": "Medicines" } ] }
```

Categories of the caller's store's service line (`m_facility.ProviderServiceMapID`). With `itemClass`
(`Consumables` / `Medicines`), only categories with at least one active item of that class. Without it,
all categories; `itemClass` is then `Medicines` or `Consumables` when all the category's items are of one
class, otherwise null.

### 5.3 (API 3) GET `/indent/assetTypes`

```json
{ "data": [ { "assetType": "Electrical Assets" }, { "assetType": "General Assets" }, { "assetType": "IT Assets" }, { "assetType": "Medical Assets" } ] }
```

Distinct active `AssetType` values from Asset Category Master.

### 5.4 (API 4) GET `/indent/items?itemClass=&itemCategoryId=&search=` — unchanged

Returns `itemId, itemName, itemCode, itemClass, itemCategoryId, itemCategoryName, currentStock,
thresholdLevel, belowThreshold`, below-threshold items first. Stock = non-expired, non-deleted
`t_itemstockentry.QuantityInHand`; max 500 rows.

### 5.5 (API 5) GET `/indent/assets?assetType=&search=` — unchanged

Returns `assetCategoryId, assetType, assetCode, assetName, currentStock, models[]`.

### 5.6 (API 6) POST `/indent/save`

```json
{
  "indentId": null,
  "usrMappingId": 33,
  "indentType": "CONSUMABLES_MEDICINES",
  "submit": false,
  "remarks": "Monthly requirement",
  "items": [
    { "itemId": 88, "requestedQty": 500, "requiredByDate": "2026-12-15", "remarks": "Below threshold" },
    { "itemId": 44, "requestedQty": 200 }
  ]
}
```

Asset lines: `{ "assetCategoryId": 4, "assetModel": "Dell Latitude 3440", "requestedQty": 2 }`.

Response (requester view): the full indent, header `remarks` included, with lines:

```json
{
  "indentItemId": 301, "lineType": "ITEM",
  "itemId": 88, "itemCode": "PCM500", "itemName": "Paracetamol 500mg",
  "itemClass": "Medicines", "itemCategoryName": "Tablets",
  "currentStock": 40, "thresholdLevel": 100, "belowThreshold": true,
  "requestedQty": 500, "requiredByDate": "2026-12-15", "remarks": "Below threshold",
  "approvedQty": null, "fulfilledQty": 0, "pendingQty": null,
  "status": "Pending", "action": null, "actionReason": null
}
```

```json
{
  "indentItemId": 305, "lineType": "ASSET",
  "assetCategoryId": 4, "assetType": "IT Assets", "assetCode": "IT-LAP", "assetName": "Laptop",
  "assetModel": "Dell Latitude 3440",
  "currentStock": 2,
  "requestedQty": 2, "requiredByDate": null, "remarks": null,
  "approvedQty": null, "fulfilledQty": 0, "pendingQty": null,
  "status": "Pending", "action": null, "actionReason": null
}
```

Header fields: `indentId, indentNumber, indentDate (yyyy-MM-dd), indentType, fromFacilityId, fromStoreName,
toFacilityId, toStoreName, storeManagerId, storeManagerName, status, remarks, submittedBy, submittedByName,
submittedDate, actionedBy, actionedByName, actionedDate, fulfilledDate, cancelReason, cancelledBy,
cancelledDate, pendingDays, ageingDays, pendingAlert, items[]`.

Validation (all problems returned together in `fieldErrors`):

| Field | Message |
|---|---|
| `indentType` (header) | Indent type is mandatory / must be CONSUMABLES_MEDICINES or ASSETS |
| `items` (header) | At least one item is required / at most 200 lines |
| `itemId` / `assetCategoryId` | Item / Asset is mandatory · already added on line N · not active |
| `assetModel` | Asset model is mandatory |
| `requestedQty` | Requested qty must be more than 0 · must be a whole number |
| `requiredByDate` | Required by date must be a future date · must be in yyyy-MM-dd format |

- Role check: requester (2.2). Editing (`indentId` set) is allowed only for a Draft of the caller's store.
- `submit: true` runs exactly the `/submit` steps (refresh To Store, re-capture stock and threshold,
  duplicate check) and returns the same shape.

### 5.7 (API 7) POST `/indent/submit/{indentId}?usrMappingId=33`

Requester only. Same steps as `save` with `submit: true`; returns the same shape as save.

### 5.8 (API 8) POST `/indent/deleteDraft/{indentId}`

Requester only. Soft-deletes a Draft → `{ "indentId": 120, "deleted": true }`.

## 6. My Indents screen

### 6.1 (API 9) POST `/indent/cancel/{indentId}`

```json
{ "indentId": 120, "usrMappingId": 33, "reason": "Raised by mistake" }
```

- Requester of the requesting store only. `reason` mandatory (`fieldErrors` on `reason`).
- Allowed only when the header is `Submitted` and every line is still `Pending`.
- Header and lines become `Cancelled`; `cancelReason`, `cancelledBy`, `cancelledDate` are stored; written to
  history; it no longer appears in the approver's list. Returns the indent (requester view).

### 6.2 (API 10) GET `/indent/raised`

`?status=Submitted,Hold&indentType=&fromDate=2026-11-01&toDate=2026-11-30&search=IND/KHB&pageNo=1&pageSize=20`

Requester only. The caller's store's indents (Drafts included), newest first, headers only:

```json
{
  "indentId": 120, "indentNumber": "IND/KHB/2026/000045", "indentDate": "2026-12-01",
  "indentType": "CONSUMABLES_MEDICINES", "toStoreName": "Khordha District Store",
  "status": "Partially Approved", "lineCount": 2,
  "totalRequestedQty": 700, "totalApprovedQty": 300, "totalFulfilledQty": 0,
  "submittedDate": "2026-12-01T10:15:02.000Z", "pendingDays": 1
}
```

Rows also carry the other header fields (from store, store manager, names, dates, `remarks`).

### 6.3 (API 11) GET `/indent/{indentId}`

Full indent with header and line remarks and the asset line fields (same as save).

| Caller | View |
|---|---|
| Approver role at the To store | Approver view (6.3.1) |
| Requester role at the From store | Requester view (no duplicate / supplier fields) |
| Anyone whose register scope covers either store | Read-only view (header duplicate flag only) |

For Approved / Partially Approved / Fulfilled indents, fulfilment is recalculated before returning.

#### 6.3.1 Approver view of a line

```json
{
  "indentItemId": 301, "itemId": 88, "itemName": "Paracetamol 500mg",
  "currentStock": 40, "thresholdLevel": 100, "belowThreshold": true,
  "requestedQty": 500, "requiredByDate": "2026-12-15", "remarks": "Below threshold",
  "supplierAvailableStock": 800,
  "possibleDuplicate": true,
  "duplicateOfIndentId": 112,
  "duplicateOfIndentNumber": "IND/KHB/2026/000039",
  "duplicateOfIndentStatus": "Submitted",
  "approvedQty": null, "status": "Pending"
}
```

`supplierAvailableStock` = the supplying store's non-expired, non-deleted stock for the item; for assets,
active units of that category (and model) at the supplying store.

### 6.4 (API 12) GET `/indent/{indentId}/history`

Oldest first. Same access as 6.3.

```json
{
  "historyId": 3, "indentId": 120,
  "indentItemId": 301, "indentItemName": "Paracetamol 500mg",
  "fromStatus": "Pending", "toStatus": "Partially Approved",
  "reason": "Limited stock",
  "createdBy": "98", "createdByName": "Suresh Patra", "createdByStore": "Khordha District Store",
  "createdDate": "2026-12-02T11:20:00.000Z"
}
```

- `indentItemId` / `indentItemName` are null for header changes. Asset lines show "Asset name - model".
- `createdByStore` comes from `ActorFacilityID` (new column). Older rows fall back to the requesting store for
  Draft / Submitted / Cancelled and the supplying store for approver actions.
- Automatic fulfilment changes have `createdBy = "system"` and `createdByStore = null`.

## 7. Approve Indent screen

### 7.1 (API 13) GET `/indent/forApproval`

`?status=Submitted,Hold&fromFacilityId=&indentType=&onlyDuplicates=false&onlyAlerts=false&pageNo=1&pageSize=20`

Approver only. Indents raised to the caller's store; default status `Submitted,Hold`. Headers only (same row
shape as 6.2, plus `possibleDuplicate`, `pendingAlert`). Sort: pending alerts first, then oldest submitted.
Also accepts `fromDate`, `toDate`, `search`. Lines are opened through `GET /indent/{indentId}` (approver view).

### 7.2 (API 14) POST `/indent/action`

```json
{
  "indentId": 120,
  "usrMappingId": 27,
  "items": [
    { "indentItemId": 301, "action": "Approve", "approvedQty": 900, "reason": "" },
    { "indentItemId": 302, "action": "Hold", "reason": "Possible duplicate of IND/KHB/2026/000039" }
  ]
}
```

Response:

```json
{
  "data": {
    "indent": { "…": "full indent, approver view" },
    "warnings": [ { "indentItemId": 301, "message": "Approved qty 900 is more than your available stock 800" } ]
  }
}
```

- Approver of the To store only. Header must be `Submitted` / `Hold`; each line `Pending` / `Hold`.
- `Approve`: `approvedQty` 0 – requested (0 = rejection, reason mandatory). `Reject` / `Hold`: reason mandatory.
- All lines are validated first; any problem returns 400 with `fieldErrors` keyed by `indentItemId`
  and nothing is saved.
- Approving more than `supplierAvailableStock` is saved with a warning (see open question 7).

### 7.3 (API 15) GET `/indent/pendingAlerts` — unchanged

Approver only. Indents raised to the caller's store that are `Submitted` / `Hold` for 3+ days. The first time
an indent appears here `t_indent_request.PendingAlertRaised` is set to 1.

### 7.4 (API 16) GET `/indent/alertCount`

```json
{ "data": { "pendingForApproval": 12, "pendingAlerts": 3, "onHold": 2, "readyToTransfer": 5 } }
```

Approver only. `pendingForApproval` = Submitted; `onHold` = Hold; `pendingAlerts` = Submitted / Hold for 3+ days;
`readyToTransfer` = Approved / Partially Approved with at least one line where approved > fulfilled.

## 8. Stock Transfer link

### 8.1 (API 17) GET `/indent/forTransfer?toFacilityId=45&usrMappingId=27`

Approver only. Indents raised to the caller's store, status Approved / Partially Approved, with at least one
line with `pendingQty > 0`. `toFacilityId` = the store receiving the transfer (the requester); optional.
Fulfilment is recalculated first. Only open lines are returned.

```json
{
  "data": [
    {
      "indentId": 120, "indentNumber": "IND/KHB/2026/000045", "indentDate": "2026-12-01",
      "indentType": "CONSUMABLES_MEDICINES",
      "fromFacilityId": 45, "fromStoreName": "Khordha Block Store",
      "status": "Partially Approved",
      "items": [
        { "indentItemId": 301, "itemId": 88, "itemName": "Paracetamol 500mg",
          "approvedQty": 300, "fulfilledQty": 100, "pendingQty": 200, "requiredByDate": "2026-12-15" }
      ]
    }
  ]
}
```

Asset lines return `assetCategoryId`, `assetName`, `assetModel` instead of the item fields.

### 8.2 (API 18) POST `/inventoryMovement/save` with `movementType = TRANSFER` and `againstIndentId`

The checks and the fulfilment update run **inside `InventoryMovementServiceImpl.save`, in the same transaction
as the transfer**:

1. `IndentService.lockAndValidateTransfer` takes a row lock on the indent (`SELECT … FOR UPDATE` on `t_indent_request`)
   before anything is written. A second transfer against the same indent waits here until the first commits.
2. With the lock held it recalculates what has already been sent, using a locking read
   (`… LOCK IN SHARE MODE`), so it always sees the latest committed transfers, and runs the checks below.
3. The movement, its lines (with `IndentItemID`) and the stock deduction are saved.
4. `IndentService.refreshFulfilmentInTransaction` recalculates the indent, including this transfer, and the
   indent moves to `Fulfilled` in the same commit. Any failure rolls back the transfer and the indent together.

Rejections (movement not saved), 400 with `fieldErrors`, or 403 for the role:

| Check | Error message | field |
|---|---|---|
| Caller is not a District / State / National Store Manager | 403 "Your role (…) cannot transfer against an indent…" | – |
| Indent status is not Approved / Partially Approved | Indent IND/… is not approved (status: …) | `againstIndentId` |
| Caller's store or transfer `fromFacilityId` ≠ indent To store | This indent was not raised to your store | `fromFacilityId` |
| Transfer `toFacilityId` ≠ indent From store | Transfer To must be the store that raised the indent | `toFacilityId` |
| Item / asset on the transfer is not an approved line of the indent | Item X is not on this indent | `itemId` / `assetId` / `indentItemId` |
| Summed qty for an indent line > its `pendingQty` | Item X: only 200 left to send on this indent | `transferredQuantity` |

- Each transfer line should carry `indentItemId`. It is validated (the line's item must match) and stored in the
  new column `t_inventory_movement_line.IndentItemID`, so fulfilment is counted per indent line. Lines without
  it are matched by item (or asset category).
- `lineIndex` in errors = position in `lines`.

Success response (`indentId` and `indentStatus` are added to the movement):

```json
{ "data": { "movementId": 910, "movementNumber": "TRF/2026/…", "movementType": "TRANSFER",
            "againstIndentId": 120, "indentId": 120, "indentStatus": "Fulfilled", "…": "…" } }
```

Note: the movement API's own role check (exact role names in `InventoryMovementController`) still runs first.
The movement API does not yet accept asset transfers (it requires `itemId` on every TRANSFER line).

### 8.2a POST `/inventoryMovement/cancel/{movementId}` (new)

```json
{ "usrMappingId": 27, "reason": "Wrong batch sent" }
```

- District / State / National Store Manager of the **sending** store only; `reason` mandatory.
- Allowed while the transfer is not received: status not `Received` / `Cancelled`, and no RECEIPT against it.
  A RECEIPT is linked to its transfer by `againstMovementId` (8.2b); for older receipts without it, a RECEIPT with the
  same `referenceNumber` and stores also blocks the cancel.
- The transfer row is locked (`SELECT … FOR UPDATE`) after the indent, so a receipt and a cancel of the same transfer
  cannot both succeed.
- When the transfer had deducted stock (status In Transit), the quantity goes back to the sender's batch
  (or a new stock entry `transferCancel` when the batch is gone).
- Status becomes `Cancelled`; the reason is kept in `Reason`; an audit row `CANCEL` is written.
- When the transfer was against an indent, the indent is locked first and recalculated in the same transaction,
  so a Fulfilled indent goes back to Approved / Partially Approved. The response returns `indentId` and
  `indentStatus`.

### 8.2b RECEIPT linked to its transfer (`againstMovementId`)

`POST /inventoryMovement/save` with `movementType = RECEIPT` should send `againstMovementId` = the TRANSFER's
`movementId`:

- The transfer is locked and must exist, be a TRANSFER, not be Cancelled or already received.
- Receipt `fromFacilityId` / `toFacilityId` must match the transfer (filled from the transfer when omitted).
- The receipt stores `AgainstMovementID`, and the transfer's status becomes `Received` in the same transaction.
- `againstMovementId` is optional for now, for backward compatibility; the Receipt screen should always send it.

### 8.3 (API 19) POST `/indent/refreshFulfilment/{indentId}` — unchanged

Locks the indent and sums `t_inventory_movement_line.TransferredQuantity` of non-deleted TRANSFER movements
(status not Draft / Cancelled) with `AgainstIndentID = indentId`: per indent line when `IndentItemID` is set,
otherwise per item (or asset category via `t_asset_unit`). The save and cancel flows already do this in their own
transaction, so the UI never needs to call it.

## 9. Indent Register report

### 9.1 (API 20) GET `/indent/register`

`?stateId=&districtId=&blockId=&fromFacilityId=&toFacilityId=&indentType=&status=&fromDate=2026-11-01&toDate=2026-11-30&minPendingDays=&pageNo=1&pageSize=20&sortBy=indentDate&sortDir=desc`

| Query | Notes |
|---|---|
| `stateId`, `districtId`, `blockId` | Location of the requesting store (`m_facility.StateID / DistrictID / BlockID`). Locations outside the caller's scope return nothing. |
| `fromFacilityId`, `toFacilityId` | One requesting or supplying store (scope still applies) |
| `indentType` | `CONSUMABLES_MEDICINES` or `ASSETS` |
| `status` | Comma separated; Draft is never returned |
| `fromDate`, `toDate` | On indent date; **mandatory**, at most 1 year apart |
| `minPendingDays` | Only Submitted / Hold indents pending at least N days |
| `sortBy`, `sortDir` | `indentDate` (default), `pendingDays`, `status`; `asc` / `desc` (default) |

Scope: the caller's store and every store under it (`m_facility.ParentFacilityID` tree), matching From or
To store. A Block user sees only their own store; the National store and global roles see all. Admin and
Viewer roles get the same scope, read only.

```json
{
  "data": {
    "totalRecords": 134, "pageNo": 1, "pageSize": 20,
    "rows": [
      {
        "indentId": 120, "indentNumber": "IND/KHB/2026/000045", "indentDate": "2026-12-01",
        "indentType": "CONSUMABLES_MEDICINES",
        "stateName": "Odisha", "districtName": "Khordha", "blockName": "Khordha Block",
        "fromStoreName": "Khordha Block Store", "toStoreName": "Khordha District Store",
        "storeManagerName": "Ramesh Kumar Sahu",
        "status": "Partially Approved", "lineCount": 2,
        "totalRequestedQty": 700, "totalApprovedQty": 300, "totalFulfilledQty": 0,
        "submittedDate": "2026-12-01T10:15:02.000Z",
        "actionDate": "2026-12-02T11:20:00.000Z", "actionByName": "Suresh Patra",
        "fulfilledDate": null,
        "pendingDays": 1, "pendingAlert": false, "possibleDuplicate": false
      }
    ],
    "summary": { "submitted": 18, "hold": 2, "approved": 40, "partiallyApproved": 11, "rejected": 5,
                 "fulfilled": 58, "cancelled": 1, "pendingAlert": 6 },
    "pendingAlertDays": 3
  }
}
```

- `pendingDays` = days since submit while Submitted / Hold; otherwise days from submit to the approver's action
  (or to cancellation).
- `summary` counts use the same filters except `status`, so the cards stay meaningful when a status is picked.
- Price is never returned.

### 9.2 (API 21) GET `/indent/register/export?format=xlsx` (or `pdf`)

Same filters as 9.1, no paging. Returns the file (`Content-Disposition: attachment;
filename="Indent_Register_2026-11.xlsx"`; a range across months is named `Indent_Register_<from>_to_<to>`).

- One row per indent line: Indent No., Indent Date, Indent Type, State, District, Block, From Store, To Store,
  Store Manager, Indent Status, Submitted On, Action Date, Action By, Fulfilled On, Pending Days, Pending Alert,
  Item / Asset, Asset Model, Requested, Approved, Fulfilled, Line Status, Reason.
- The PDF (A4 landscape) carries the main columns.
- Limit 10,000 lines; beyond that the API returns JSON 400 "… Choose a smaller date range." The UI should check
  `Content-Type` before saving the response as a file.

## 10. Admin side: threshold in Item to Store Mapping (API 22)

Existing endpoints in `MItemFacilityMappingController` now carry `thresholdLevel`
(`m_itemfacilitymapping.ThresholdLevel`, whole number ≥ 0, null = no threshold).

| Endpoint | Change |
|---|---|
| POST `/mapItemtoStrore` | Each object accepts `thresholdLevel` (applies to every item in `itemID1`) or `thresholdLevels` (one value per item, same order as `itemID1`). |
| POST `/editItemtoStrore` | Accepts `thresholdLevel`. Only changes it when the key is sent; `null` clears it. |
| POST `/updateItemStoreThreshold` (new) | Change only the threshold without re-mapping. Body: one object or an array of `{ "itemFacilityMapID": 512, "thresholdLevel": 100, "modifiedBy": "admin" }`. Returns `{ "updated": n }`. |
| POST `/getItemMappingsByFacility`, `/getAllFacilityMappedData` | Each row returns `thresholdLevel`. |
| POST `/getSubStoreitem` | Each row returns `thresholdLevel`. |

Save example:

```json
[ { "facilityID": 45, "itemID1": [88, 44], "thresholdLevels": [100, 50],
    "mappingType": "Individual", "providerServiceMapID": 2, "status": "Active", "createdBy": "admin" } ]
```

A negative threshold, or `thresholdLevels` of a different length from `itemID1`, returns 400.

## 11. Database

Migration `src/main/resources/db/indent_management.sql` (safe to re-run):

| Object | Purpose |
|---|---|
| `t_indent_request` | Header, incl. store manager, cancel fields (`CancelReason`, `CancelledBy`, `CancelledDate`) |
| `t_indent_item` | Lines: item or asset + model, stock / threshold snapshot, quantities, action, duplicate flag |
| `t_indent_status_history` | Status trail, incl. `ActorFacilityID` |
| `t_indent_sequence` | Per-year indent number counter |
| `m_itemfacilitymapping.ThresholdLevel` | Threshold (min) level per item per store |
| `t_inventory_movement_line.IndentItemID` | Indent line a transfer line fulfils (new in 1.4) |
| `t_inventory_movement.AgainstMovementID` | RECEIPT → the TRANSFER it receives (new in 1.5) |
| Indexes | `IX_Indent_Date`, `IX_Indent_StoreManager`, `IX_InventoryMovement_AgainstIndent`, `IX_InventoryMovementLine_IndentItem`, `IX_InventoryMovement_AgainstMovement` |

Separate read-only script `src/main/resources/db/stock_movement_fix_check.sql`: lists transfers and receipts saved
before the v1.4 status fix (they moved no stock), the missed stock change per line, and current vs. corrected stock per
store and item. It changes nothing.

Tables read, not changed: `m_UserServiceRoleMapping`, `m_role`, `m_providerservicemapping`, `m_servicemaster`,
`m_user`, `m_facility`, `m_state`, `m_district`, `m_districtblock`, `m_item`, `m_itemcategory`, `t_itemstockentry`,
`m_asset_category`, `t_asset_entry`, `t_asset_unit`, `t_inventory_movement`, `t_inventory_movement_line`.

## 12. Configuration

```properties
inventory.indent.pending-alert-days=3
# Allow ASSETS indents (keep false until the movement API supports asset transfers)
inventory.indent.assets-enabled=false
# Inventory service line: m_servicemaster.ServiceName (case-insensitive; empty = no filter)
inventory.indent.service-line=Inventory

# Recommended for go-live: m_role.RoleID lists. When set, they replace the name lists below.
inventory.indent.requester-role-ids=
inventory.indent.approver-role-ids=
inventory.indent.price-role-ids=
inventory.indent.global-role-ids=

# Used only while the ID lists are empty: exact m_role.RoleName values (case-insensitive)
inventory.indent.requester-roles=Block / TU Store User,District Store Manager,State Store Manager
inventory.indent.approver-roles=District Store Manager,State Store Manager,National Store Manager
inventory.indent.price-roles=National Store Manager,National Admin,Super Admin,Inventory Super Admin
inventory.indent.global-roles=Super Admin,Inventory Super Admin,National Admin

# Movement API (TRANSFER and transfer cancel use the indent approver list above)
inventory.movement.receipt-role-ids=
inventory.movement.local-purchase-role-ids=
inventory.movement.camp-issue-role-ids=
inventory.movement.audit-role-ids=
inventory.movement.receipt-roles=State Store Manager,District Store Manager,Block / TU Store User
inventory.movement.local-purchase-roles=District Store Manager,Block / TU Store User
inventory.movement.camp-issue-roles=Block / TU Store User
inventory.movement.audit-roles=Super Admin,Inventory Super Admin,National Admin,State Admin,District Admin
```

To fill the ID lists:
`SELECT RoleID, RoleName FROM m_role WHERE Deleted = 0 AND (RoleName LIKE '%Store%' OR RoleName LIKE '%Admin%');`

## 13. Open questions (from the spec) and current behaviour

| # | Question | What the code does now |
|---|---|---|
| 1 | Indent number: store code or state code? | Store code (`IND/<FacilityCode>/<YYYY>/<NNNNNN>`). Switching to state code is a one-line change in `generateIndentNumber`. |
| 2 | Can a requester cancel a Submitted indent? | Yes (API 9), pending BA confirmation. |
| 3 | Whole numbers only for requestedQty? | Yes; decimals return a `fieldErrors` entry. Columns are INT. |
| 4 | Is today allowed as requiredByDate? | No, must be after today. |
| 5 | Asset stock from transfers | Not counted until asset location tracking exists. |
| 6 | Who gets pending-alert notifications, and how? | Not sent yet; `pendingAlerts` / `alertCount` APIs and `PendingAlertRaised` flag only. |
| 8 | Should a received transfer be cancellable (return flow)? | No; cancel is allowed only before receipt. |
| 9 | Are asset transfers in phase 1 (BRD Q23)? | Not supported by the movement API; asset indents are switched off (`inventory.indent.assets-enabled=false`). |
| 10 | Were transfers / receipts used on real data before v1.4? | Unknown; run `stock_movement_fix_check.sql` on each environment. |
| 7 | Approving above supplier stock: warning or block? | Warning (saved). |

## 14. Change log

### 1.5 – 02-Dec-2026

- New `GET /indent/myStores` for the store switcher.
- `inventory.indent.assets-enabled` (default false): `formDefaults` omits `ASSETS` and returns
  `assetIndentsEnabled`; `save` rejects asset indents while asset transfers are not supported.
- Movement API role checks use the same configuration as the indent APIs (`InventoryMovementRoles`): transfer and
  cancel use the indent approver list; receipt, local purchase, camp issue and audit have `inventory.movement.*` lists.
- RECEIPT can carry `againstMovementId`; the transfer is locked, validated and marked `Received` in the same
  transaction. Transfer cancel checks it and locks the transfer row.
- New read-only `stock_movement_fix_check.sql` for data saved before the v1.4 status fix.
- Correction to 1.4: only TRANSFER and RECEIPT were affected by the status bug; camp issue was not.

### 1.4 – 02-Dec-2026 (UI review)

- Transfer check moved into `InventoryMovementServiceImpl.save`, same transaction, with a row lock on the indent
  (`SELECT … FOR UPDATE`) and locking-read sums. The `IndentTransferGuardFilter` is removed. The indent's
  fulfilment is updated in the same commit.
- Transfer lines store `IndentItemID`; fulfilment is counted per indent line.
- New `POST /inventoryMovement/cancel/{movementId}`: restores the sender's stock and recalculates the indent in the
  same transaction.
- Fixed in the movement service: TRANSFER (saved as "In Transit") and RECEIPT (saved as "Received") moved no
  stock because the code compared with "IN_TRANSIT" / "RECEIVED". Statuses are now compared ignoring case, spaces
  and hyphens. (Corrected in 1.5: camp issue was not affected.)
- Roles recognised by `m_role.RoleID` lists (or exact names until IDs are configured); no regex.
- `usrMappingId` is mandatory for users with several Inventory mappings; `formDefaults` uses that mapping's role.
- Inventory service line matched exactly (`ServiceName = 'Inventory'`), as in the movement API.

### 1.3 – 02-Dec-2026 (UI spec)

- Endpoints renamed to the spec: `/indent/itemCategories`, `/indent/assetTypes`; `/filters/stores` and `/filters/statuses` removed.
- Role matrix per spec: requester (Block / TU Store User, District / State Store Manager) vs approver (District / State / National Store Manager); `roleId`, `roleName`, `canViewPrice` in formDefaults; Inventory service-line filter.
- `fieldErrors` on every validation failure; `status: "Failure"` on errors.
- Date-only fields returned as `yyyy-MM-dd`.
- Save: `lineType`, `itemCategoryName`, asset fields, `assetModel` mandatory, whole-number qty, all errors at once.
- New `POST /indent/cancel/{indentId}` and status `Cancelled`.
- `raised`, `forApproval`, `register`: `pageNo` / `pageSize`, `{ totalRecords, pageNo, pageSize, rows }`, headers only.
- `forApproval`: filters `fromFacilityId`, `indentType`, `onlyDuplicates`, `onlyAlerts`; alerts first, then oldest.
- Approver view: `supplierAvailableStock`, `duplicateOfIndentNumber`, `duplicateOfIndentStatus`.
- `action` returns `{ indent, warnings }`; over-stock approval is a warning.
- New `GET /indent/alertCount`.
- History: `indentItemName`, `createdByStore` (new `ActorFacilityID` column).
- Transfer guard: spec messages, `fieldErrors`, `indentItemId` matching, `indentId` / `indentStatus` in the save response.
- Register: location filters, mandatory date range (≤ 1 year), `sortBy` / `sortDir`, location names, `actionDate`,
  `actionByName`, `summary`. Export: one row per line, 10,000-line limit.
- Item to Store Mapping: `thresholdLevel` on save / edit / get, new `/updateItemStoreThreshold`.

### 1.2 – 01-Dec-2026

- Register, export, role checks, `forTransfer`, enforced transfer validation, history names, filter dropdowns.

### 1.1

- `storeManagerId` / `storeManagerName`.

### 1.0

- Indent create / draft / submit, approve / reject / hold, duplicate flag, pending alerts, fulfilment, history.
