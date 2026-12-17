package com.iemr.admin.controller.assetManagment;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.iemr.admin.data.assetmanagement.AssetCategory;
import com.iemr.admin.data.assetmanagement.AssetEntry;
import com.iemr.admin.data.assetmanagement.AssetUnit;
import com.iemr.admin.data.employeemaster.V_Userservicerolemapping;
import com.iemr.admin.data.store.M_Facility;
import com.iemr.admin.model.assetmanagement.AssetEntryRequest;
import com.iemr.admin.repo.assetmanagement.AssetUserMappingRepo;
import com.iemr.admin.repository.store.MainStoreRepo;
import com.iemr.admin.service.assetmanagement.AssetEntryService;
import com.iemr.admin.service.assetmanagement.AssetManagementService;
import com.iemr.admin.service.stockmovement.StockContext;
import com.iemr.admin.service.stockmovement.StockException;
import com.iemr.admin.service.stockmovement.StockSupport;
import com.iemr.admin.utils.Constants;
import com.iemr.admin.utils.JwtUtil;
import com.iemr.admin.utils.mapper.OutputMapper;
import com.iemr.admin.utils.response.OutputResponse;

import io.swagger.v3.oas.annotations.Operation;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

@RestController
@RequestMapping("/assetManagement")
public class AssetManagement {
    private static final Set<String> PRICE_VISIBLE_ROLES = Set.of(
            "super admin",
            "national admin",
            "inventory super admin",
            "national store manager");
    private static final String NATIONAL_STORE_MANAGER_ROLE = "national store manager";

    private final Logger logger = LoggerFactory.getLogger(this.getClass().getSimpleName());

    @Autowired
    private AssetManagementService assetManagementService;
    @Autowired
    private AssetEntryService assetEntryService;
    @Autowired
    private AssetUserMappingRepo assetUserMappingRepo;
    @Autowired
    private MainStoreRepo mainStoreRepo;
    @Autowired
    private JwtUtil jwtUtil;
    @Autowired
    private StockSupport stockSupport;

    @Operation(summary = "Save an asset category")
    @PostMapping(value = "/save", headers = "Authorization", produces = "application/json")
    public String save(@RequestBody AssetCategory assetCategory) {
        OutputResponse response = new OutputResponse();
        try {
            AssetCategory savedAssetCategory = assetManagementService.save(assetCategory);
            response.setResponse(savedAssetCategory.toString());
        } catch (StockException e) {
            response.setError(e.getStatusCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            response.setError(400, e.getMessage());
        } catch (DataIntegrityViolationException e) {
            logger.error("Asset category save failed because of a database constraint", e);
            response.setError(400, "Asset code or asset name already exists");
        } catch (Exception e) {
            logger.error("Unable to save asset category", e);
            response.setError(e);
        }
        return response.toString();
    }

    @Operation(summary = "Get all asset categories")
    @GetMapping(value = "/getAll", headers = "Authorization", produces = "application/json")
    public String getAll(@RequestParam(required = false) String assetType) {
        OutputResponse response = new OutputResponse();
        try {
            response.setResponse(assetManagementService.getAll(assetType).toString());
        } catch (Exception e) {
            logger.error("Unable to get asset categories", e);
            response.setError(e);
        }
        return response.toString();
    }

    @Operation(summary = "Save an asset invoice and its unit details")
    @PostMapping(value = "/entry/save", headers = "Authorization", produces = "application/json")
    public String saveAssetEntry(@RequestBody AssetEntryRequest request, HttpServletRequest servletRequest) {
        OutputResponse response = new OutputResponse();
        try {
            if (request == null) {
                response.setError(400, "Asset entry request is required");
                return response.toString();
            }
            UserMappingContext userContext = resolveUserMapping(servletRequest, request.getUsrMappingId());
            if (!userContext.national) {
                response.setError(403, "Only National users can enter assets");
                return response.toString();
            }
            AssetEntry savedEntry = assetEntryService.save(request, userContext.userId, userContext.facilityId);
            Map<String, Object> savedEntryResponse = toAssetEntryResponse(savedEntry, userContext);
            savedEntryResponse.put("units", assetEntryService.getUnits(savedEntry.getAssetEntryId()));
            response.setResponse(OutputMapper.gsonWithoutExpose().toJson(savedEntryResponse));
        } catch (StockException e) {
            response.setError(e.getStatusCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            response.setError(400, e.getMessage());
        } catch (DataIntegrityViolationException e) {
            logger.error("Asset entry save failed because of a database constraint", e);
            response.setError(400, "A serial number already exists for this asset category");
        } catch (Exception e) {
            logger.error("Unable to save asset entry", e);
            response.setError(e);
        }
        return response.toString();
    }

    @Operation(summary = "Get asset entries for the logged-in user's Inventory store")
    @GetMapping(value = "/entry/getAll", headers = "Authorization", produces = "application/json")
    public String getAllAssetEntries(@RequestParam(required = false) Integer usrMappingId,
            HttpServletRequest servletRequest) {
        OutputResponse response = new OutputResponse();
        try {
            UserMappingContext userContext = resolveUserMapping(servletRequest, usrMappingId);
            List<Map<String, Object>> entries = assetEntryService.getAll(userContext.facilityId).stream()
                    .map(entry -> toAssetEntryResponse(entry, userContext))
                    .collect(Collectors.toList());
            response.setResponse(OutputMapper.gsonWithoutExpose().toJson(entries));
        } catch (StockException e) {
            response.setError(e.getStatusCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            response.setError(400, e.getMessage());
        } catch (Exception e) {
            logger.error("Unable to get asset entries", e);
            response.setError(e);
        }
        return response.toString();
    }

    @Operation(summary = "Get unit details for an asset invoice")
    @GetMapping(value = "/entry/{assetEntryId}/units", headers = "Authorization", produces = "application/json")
    public String getAssetUnits(@PathVariable Integer assetEntryId,
            @RequestParam(required = false) Integer usrMappingId, HttpServletRequest servletRequest) {
        OutputResponse response = new OutputResponse();
        try {
            UserMappingContext userContext = resolveUserMapping(servletRequest, usrMappingId);
            Optional<AssetEntry> entryOptional = assetEntryService.getByIdAndFacilityId(assetEntryId,
                    userContext.facilityId);
            AssetEntry entry = entryOptional
                    .orElseThrow(() -> new IllegalArgumentException("Asset entry was not found"));
            List<AssetUnit> units = assetEntryService.getUnits(entry.getAssetEntryId());
            Map<String, Object> result = toAssetEntryResponse(entry, userContext);
            result.put("units", units);
            response.setResponse(OutputMapper.gsonWithoutExpose().toJson(result));
        } catch (StockException e) {
            response.setError(e.getStatusCode(), e.getMessage());
        } catch (IllegalArgumentException e) {
            response.setError(400, e.getMessage());
        } catch (Exception e) {
            logger.error("Unable to get asset units", e);
            response.setError(e);
        }
        return response.toString();
    }

    /**
     * The caller's store, resolved as on the other Stock screens: an Inventory store mapping, or the
     * admin's store at the mapped location (State / District / Block Admin; National Admin: the
     * National store). The old lookup accepted only mappings of a service line named "Inventory"
     * with a fixed store, so admins mapped under Stop TB got "No active Inventory work-location mapping".
     */
    private UserMappingContext resolveUserMapping(HttpServletRequest request, Integer requestedMappingId) {
        StockContext ctx = stockSupport.requireStore(request, requestedMappingId);
        return new UserMappingContext(ctx.userId, ctx.storeId, ctx.storeName, ctx.roleName, ctx.canViewPrice,
                StockContext.NATIONAL.equals(ctx.level));
    }

    private String normalizeRole(String roleName) {
        return roleName == null ? "" : roleName.trim().toLowerCase(java.util.Locale.ROOT);
    }

    private Map<String, Object> toAssetEntryResponse(AssetEntry entry, UserMappingContext userContext) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("assetEntryId", entry.getAssetEntryId());
        result.put("assetCategoryId", entry.getAssetCategoryId());
        result.put("manufacturerId", entry.getManufacturerId());
        result.put("supplierId", entry.getSupplierId());
        result.put("invoiceNumber", entry.getInvoiceNumber());
        result.put("invoiceDate", entry.getInvoiceDate());
        result.put("purchaseOrderNumber", entry.getPurchaseOrderNumber());
        result.put("model", entry.getModel());
        result.put("quantity", entry.getQuantity());
        if (userContext.canSeePrice) {
            result.put("totalPrice", entry.getTotalPrice());
            result.put("perItemRate", entry.getPerItemRate());
        }
        result.put("facilityId", entry.getFacilityId());
        result.put("storeName", userContext.facilityName);
        result.put("remarks", entry.getRemarks());
        result.put("createdBy", entry.getCreatedBy());
        result.put("createdDate", entry.getCreatedDate());
        return result;
    }

    private static class UserMappingContext {
        private final Integer userId;
        private final Integer facilityId;
        private final String facilityName;
        private final String roleName;
        private final boolean canSeePrice;
        private final boolean national;

        private UserMappingContext(Integer userId, Integer facilityId, String facilityName, String roleName,
                boolean canSeePrice, boolean national) {
            this.userId = userId;
            this.facilityId = facilityId;
            this.facilityName = facilityName;
            this.roleName = roleName;
            this.canSeePrice = canSeePrice;
            this.national = national;
        }
    }
}
