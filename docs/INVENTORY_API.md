# AMRIT Inventory API Documentation

## Base configuration

- Base URL: `http://localhost:8082`
- Content type: `application/json`
- Authentication: Send `Jwttoken` as a cookie or header.
- Protected request header: `Authorization: <token>`
- Dates: `YYYY-MM-DD`
- Timestamps: ISO 8601
- IDs: positive integers

The APIs derive the active store and provider-service mapping from the logged-in user's active
Inventory work-location mapping. Do not send a store ID for write APIs.

For users with more than one Inventory mapping, send `usrMappingId` in the request body or
query parameter.

## Common response

```json
{
  "data": {},
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

List responses place the list in `data`.

Error example:

```json
{
  "data": null,
  "statusCode": 400,
  "errorMessage": "Invoice date cannot be in the future",
  "status": "Invoice date cannot be in the future"
}
```

# 1. Asset Category Master

## 1.1 Save or update an asset category

**POST** `/assetManagement/save`

Request:

```json
{
  "assetCategoryId": null,
  "assetType": "IT Assets",
  "assetCode": "IT-KEY",
  "assetName": "Keyboard",
  "assetDescription": "Standard USB keyboard",
  "status": "Active",
  "createdBy": "100",
  "modifiedBy": "100"
}
```

Response:

```json
{
  "data": {
    "assetCategoryId": 14,
    "assetType": "IT Assets",
    "assetCode": "IT-KEY",
    "assetName": "Keyboard",
    "assetDescription": "Standard USB keyboard",
    "status": "Active",
    "deleted": false
  },
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

Rules:

- `assetCategoryId` is optional when creating.
- `assetType`, `assetCode`, and `assetName` are mandatory.
- Asset code must be unique.
- Asset name must be unique within the asset type.

## 1.2 Get asset categories

**GET** `/assetManagement/getAll`

Optional query parameter:

```text
assetType=IT Assets
```

Example:

```text
GET /assetManagement/getAll
GET /assetManagement/getAll?assetType=IT%20Assets
```

Response:

```json
{
  "data": [
    {
      "assetCategoryId": 4,
      "assetType": "IT Assets",
      "assetCode": "IT-LAP",
      "assetName": "Laptop",
      "assetDescription": null,
      "status": "Active",
      "deleted": false
    }
  ],
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

# 2. Asset Entry

## 2.1 Save asset invoice and unit records

**POST** `/assetManagement/entry/save`

Allowed role: `National Store Manager`.

Request:

```json
{
  "usrMappingId": 25,
  "assetCategoryId": 4,
  "manufacturerId": 12,
  "supplierId": 18,
  "invoiceNumber": "INV-2026-001",
  "invoiceDate": "2026-11-30",
  "purchaseOrderNumber": "PO-2026-010",
  "model": "Dell Latitude 3440",
  "quantity": 2,
  "totalPrice": 150000,
  "remarks": "National stock invoice",
  "units": [
    {
      "serialNumber": "DL3440-0001",
      "warrantyUpTo": "2029-11-30",
      "itemsInsideBox": "Laptop, charger, bag",
      "remarks": ""
    },
    {
      "serialNumber": "DL3440-0002",
      "warrantyUpTo": "2029-11-30",
      "itemsInsideBox": "Laptop, charger, bag",
      "remarks": ""
    }
  ]
}
```

Response for National/Admin price-visible roles:

```json
{
  "data": {
    "assetEntryId": 101,
    "assetCategoryId": 4,
    "manufacturerId": 12,
    "supplierId": 18,
    "invoiceNumber": "INV-2026-001",
    "invoiceDate": "2026-11-30",
    "purchaseOrderNumber": "PO-2026-010",
    "model": "Dell Latitude 3440",
    "quantity": 2,
    "totalPrice": 150000,
    "perItemRate": 75000,
    "facilityId": 30,
    "storeName": "StopTB National Store",
    "remarks": "National stock invoice",
    "createdBy": "100",
    "units": [
      {
        "assetId": 501,
        "assetEntryId": 101,
        "assetCategoryId": 4,
        "serialNumber": "DL3440-0001",
        "warrantyUpTo": "2029-11-30",
        "itemsInsideBox": "Laptop, charger, bag",
        "remarks": "",
        "status": "Active"
      }
    ]
  },
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

Rules:

- Unit count must equal `quantity`.
- Every unit requires `serialNumber`.
- Serial number must be unique for the asset category.
- Invoice date cannot be a future date.
- Only the National Store Manager can save asset entries.
- Price fields are visible only to authorized National roles.

## 2.2 Get asset entries

**GET** `/assetManagement/entry/getAll`

Optional query:

```text
usrMappingId=25
```

## 2.3 Get asset entry unit details

**GET** `/assetManagement/entry/{assetEntryId}/units`

Example:

```text
GET /assetManagement/entry/101/units?usrMappingId=25
```

# 3. Manufacturer and Supplier

## 3.1 Get manufacturers

**POST** `/getManufacturer`

Request:

```json
{
  "providerServiceMapID": 2
}
```

## 3.2 Create manufacturers

**POST** `/createManufacturer`

Request:

```json
[
  {
    "manufacturerName": "Dell",
    "manufacturerDesc": "Laptop manufacturer",
    "manufacturerCode": "DELL",
    "status": "Active",
    "providerServiceMapID": 2,
    "createdBy": "100"
  }
]
```

## 3.3 Get suppliers

**POST** `/getSupplier`

Request:

```json
{
  "providerServiceMapID": 2
}
```

## 3.4 Create suppliers

**POST** `/createSupplier`

Request:

```json
[
  {
    "supplierName": "ABC Medical Supplies",
    "supplierDesc": "Local distributor",
    "supplierCode": "ABC-SUP",
    "status": "Active",
    "providerServiceMapID": 2,
    "createdBy": "100"
  }
]
```

# 4. National Stock Entry against Invoice

## 4.1 Save stock invoice

**POST** `/stockEntry/saveInvoice`

Allowed role: `National Store Manager`.

Consumables request:

```json
{
  "usrMappingId": 25,
  "entryDate": "2026-11-30",
  "invoiceDate": "2026-11-29",
  "manufacturerId": 12,
  "supplierId": 18,
  "invoiceCost": 100000,
  "itemClass": "Consumables",
  "referenceNumber": "REF-001",
  "invoiceNumber": "NAT-INV-001",
  "purchaseOrderNumber": "PO-001",
  "lines": [
    {
      "itemId": 44,
      "quantity": 1000,
      "perItemCost": 100,
      "batchNo": "COTTON-001",
      "expiryDate": null
    }
  ]
}
```

Medicine request:

```json
{
  "usrMappingId": 25,
  "entryDate": "2026-11-30",
  "invoiceDate": "2026-11-29",
  "manufacturerId": 12,
  "supplierId": 18,
  "invoiceCost": 50000,
  "itemClass": "Medicines",
  "referenceNumber": "REF-002",
  "invoiceNumber": "NAT-INV-002",
  "purchaseOrderNumber": null,
  "lines": [
    {
      "itemId": 88,
      "quantity": 500,
      "perItemCost": 100,
      "batchNo": "MED-001",
      "expiryDate": "2028-05-31"
    }
  ]
}
```

Response:

```json
{
  "data": {
    "stockInvoiceId": 51,
    "entryDate": "2026-11-30",
    "invoiceDate": "2026-11-29",
    "manufacturerId": 12,
    "supplierId": 18,
    "invoiceCost": 50000,
    "itemClass": "Medicines",
    "referenceNumber": "REF-002",
    "invoiceNumber": "NAT-INV-002",
    "facilityId": 30,
    "status": "Saved",
    "deleted": false,
    "createdBy": "100"
  },
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

Rules:

- Entry date and invoice date cannot be future dates.
- Supplier + invoice number must be unique.
- Quantity must be greater than zero.
- Per-item cost must be zero or greater.
- Medicines require batch number and future expiry date.
- Stock is added to the national store's existing ledger.

## 4.2 Get national stock invoices

**GET** `/stockEntry/getAllInvoices`

Optional query:

```text
usrMappingId=25
```

# 5. Inventory Movement

> **Indents:** raise, approve and track indents with the Indent API (`/indent/*`), documented in
> [`INDENT_API.md`](INDENT_API.md). The `INDENT` movement type below is kept only for backward
> compatibility and should not be used by new screens.

Supported movement types:

- `INDENT`
- `TRANSFER`
- `RECEIPT`
- `LOCAL_PURCHASE`
- `CAMP_ISSUE`

## 5.1 Save a movement

**POST** `/inventoryMovement/save`

### INDENT (deprecated – use `POST /indent/save`)

```json
{
  "usrMappingId": 33,
  "movementType": "INDENT",
  "movementDate": "2026-11-30",
  "referenceNumber": "IND-REF-001",
  "fromFacilityId": 35,
  "toFacilityId": 30,
  "status": "Submitted",
  "remarks": "Emergency stock requirement",
  "lines": [
    {
      "itemId": 44,
      "requestedQuantity": 500,
      "remarks": "Cotton required"
    }
  ]
}
```

### TRANSFER

```json
{
  "usrMappingId": 25,
  "movementType": "TRANSFER",
  "movementDate": "2026-11-30",
  "referenceNumber": "TRF-REF-001",
  "fromFacilityId": 30,
  "toFacilityId": 40,
  "againstIndentId": null,
  "status": "In Transit",
  "remarks": "Direct transfer",
  "lines": [
    {
      "itemId": 44,
      "batchNo": "COTTON-001",
      "transferredQuantity": 100,
      "remarks": ""
    }
  ]
}
```

### RECEIPT

Send `againstMovementId` = the TRANSFER's `movementId`. The transfer must not be cancelled or already received, the
stores must match (filled from the transfer when omitted), and the transfer becomes `Received` in the same
transaction.

```json
{
  "againstMovementId": 71,
  "usrMappingId": 27,
  "movementType": "RECEIPT",
  "movementDate": "2026-11-30",
  "referenceNumber": "TRF-REF-001",
  "fromFacilityId": 30,
  "toFacilityId": 40,
  "status": "Received",
  "remarks": "Partial receipt",
  "lines": [
    {
      "itemId": 44,
      "batchNo": "COTTON-001",
      "transferredQuantity": 100,
      "actualQuantity": 95,
      "damagedQuantity": 5,
      "remarks": "5 damaged in transit"
    }
  ]
}
```

### LOCAL PURCHASE

```json
{
  "usrMappingId": 35,
  "movementType": "LOCAL_PURCHASE",
  "movementDate": "2026-11-30",
  "referenceNumber": "LP-INV-001",
  "fromFacilityId": 45,
  "toFacilityId": 45,
  "status": "Approved",
  "remarks": "Invoice copy attached separately",
  "lines": [
    {
      "itemId": 44,
      "approvedQuantity": 100,
      "remarks": ""
    }
  ]
}
```

Movement save response:

```json
{
  "data": {
    "movementId": 71,
    "movementNumber": "TRF/2026/1796050000000",
    "movementType": "TRANSFER",
    "movementDate": "2026-11-30",
    "referenceNumber": "TRF-REF-001",
    "fromFacilityId": 30,
    "toFacilityId": 40,
    "status": "In Transit",
    "deleted": false,
    "createdBy": "100"
  },
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

Transfer against an indent (`againstIndentId` = `t_indent_request.IndentID`) is checked inside the save transaction,
after a row lock on the indent, and rejected with `statusCode 400` + `fieldErrors` (or 403) unless:

- the indent is `Approved` or `Partially Approved`;
- the caller is a Store Manager of the indent's To Store, `fromFacilityId` = indent To Store and
  `toFacilityId` = indent From Store;
- each item (or asset category) is approved in the indent and its transferred quantity ≤ `pendingQty`.

Send `indentItemId` on each transfer line. In the same transaction the indent's fulfilled quantities are
recalculated and it moves to `Fulfilled` when everything approved has been transferred; the response adds
`indentId` and `indentStatus`. Use `GET /indent/forTransfer` for the
"Against Indent No." dropdown. See `INDENT_API.md` sections 8.1 and 8.2.

Movement behavior:

- `INDENT`: deprecated; creates an old-style indent movement. Use the Indent API instead.
- `TRANSFER`: deducts stock from the sender when status is `In Transit`. With `againstIndentId`, validated
  and linked to the indent as described above.
- `RECEIPT`: adds the actual quantity to the receiving store.
- `LOCAL_PURCHASE`: adds stock only when status is `Approved`.
- `CAMP_ISSUE`: deducts issued quantity from the Block/TU store.

## 5.1a Cancel a transfer

**POST** `/inventoryMovement/cancel/{movementId}`

```json
{ "usrMappingId": 27, "reason": "Wrong batch sent" }
```

- District / State / National Store Manager of the sending store; reason mandatory.
- Only before receipt. Stock deducted by the transfer is returned to the sender.
- A transfer against an indent recalculates the indent in the same transaction (`indentStatus` in the response).

- Allowed only while no RECEIPT is linked to the transfer (`againstMovementId`, or for older receipts the same
  `referenceNumber` and stores). The transfer row is locked, so a receipt and a cancel cannot both succeed.

Status note: statuses are compared ignoring case, spaces and hyphens, so `In Transit` deducts stock and
`Received` adds it. Before v1.4, transfers saved as "In Transit" and all receipts moved no stock (camp issue and
local purchase were not affected); `db/stock_movement_fix_check.sql` lists the affected records.

## 5.1b Roles

Role checks use `InventoryMovementRoles`: m_role IDs when `inventory.movement.*-role-ids` (and, for TRANSFER and
cancel, `inventory.indent.approver-role-ids`) are set, otherwise exact role names. See `INDENT_API.md` section 12.

## 5.2 Get movements by type

**GET** `/inventoryMovement/getByType`

Example:

```text
GET /inventoryMovement/getByType?movementType=TRANSFER
```

Allowed values:

```text
INDENT
TRANSFER
RECEIPT
LOCAL_PURCHASE
CAMP_ISSUE
```

## 5.3 Get audit log

**GET** `/inventoryMovement/audit/getAll`

Allowed roles:

- Super Admin
- Inventory Super Admin / National Admin
- State Admin
- District Admin

# 6. Inventory Reports

All report APIs derive the store from the active user mapping.
If the user has multiple mappings, send `usrMappingId`.

## 6.1 Stock ledger

**GET** `/inventoryReport/stockLedger`

Examples:

```text
GET /inventoryReport/stockLedger
GET /inventoryReport/stockLedger?usrMappingId=25
GET /inventoryReport/stockLedger?usrMappingId=25&itemId=44
```

## 6.2 Opening and closing balance

**GET** `/inventoryReport/openingClosing`

Example:

```text
GET /inventoryReport/openingClosing?usrMappingId=25
```

Response shape:

```json
{
  "data": [
    {
      "month": "2026-11-01",
      "facilityId": 30,
      "itemId": 44,
      "opening": 0,
      "closing": 1000
    }
  ],
  "statusCode": 200,
  "errorMessage": "Success",
  "status": "Success"
}
```

## 6.3 Threshold report

**GET** `/inventoryReport/threshold`

Example:

```text
GET /inventoryReport/threshold?usrMappingId=25
```

# 7. Headers

Send one of the following authentication formats:

**Cookie**

```text
Jwttoken=<jwt-token>
```

**Header**

```text
Jwttoken: <jwt-token>
Authorization: <jwt-token>
```

## 7.1 Multiple mappings

Send `usrMappingId` in:

- Asset Entry: request body or `?usrMappingId=`
- Stock Invoice: request body or `?usrMappingId=`
- Movement: request body
- Reports: `?usrMappingId=`

# 8. Error status codes

| statusCode | Meaning |
|---|---|
| 200 | Success |
| 400 | Validation or business-rule failure |
| 403 | Authenticated role is not allowed |
| 5000 | Generic server failure |
| 5001 | Invalid object conversion |
| 5005 | Database/code failure |

# 9. Related documents

- [`INDENT_API.md`](INDENT_API.md) – Indent workflow, Indent Register, exports, filter dropdowns,
  roles, and transfer-against-indent rules.

# 10. Current implementation limitations

- Bulk Excel Item Master upload is not yet exposed.
- Consumption and forecasting report endpoints are not yet exposed.
- Transfer receipt PDF/print endpoint is not yet exposed.
- Local purchase invoice-copy upload is not yet exposed.
- Receipt Excel/PDF upload is not yet exposed.
- Opening balance should be entered through a separate approval workflow.
- Physical stock corrections and reversals should use reversal movement entries.
