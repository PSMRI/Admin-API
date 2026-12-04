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

    @Operation(summary = "Save an asset category")
    @PostMapping(value = "/save", headers = "Authorization", produces = "application/json")
    public String save(@RequestBody AssetCategory assetCategory) {
        OutputResponse response = new OutputResponse();
        try {
            AssetCategory savedAssetCategory = assetManagementService.save(assetCategory);
            response.setResponse(savedAssetCategory.toString());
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
            if (!NATIONAL_STORE_MANAGER_ROLE.equals(normalizeRole(userContext.roleName))) {
                response.setError(403, "Only the National Store Manager can enter assets");
                return response.toString();
            }
            AssetEntry savedEntry = assetEntryService.save(request, userContext.userId, userContext.facilityId);
            Map<String, Object> savedEntryResponse = toAssetEntryResponse(savedEntry, userContext);
            savedEntryResponse.put("units", assetEntryService.getUnits(savedEntry.getAssetEntryId()));
            response.setResponse(OutputMapper.gsonWithoutExpose().toJson(savedEntryResponse));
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
        } catch (IllegalArgumentException e) {
            response.setError(400, e.getMessage());
        } catch (Exception e) {
            logger.error("Unable to get asset units", e);
            response.setError(e);
        }
        return response.toString();
    }

    private UserMappingContext resolveUserMapping(HttpServletRequest request, Integer requestedMappingId) {
        String jwtToken = request.getHeader(Constants.JWT_TOKEN);
        if (jwtToken == null && request.getCookies() != null) {
            for (Cookie cookie : request.getCookies()) {
                if (Constants.JWT_TOKEN.equalsIgnoreCase(cookie.getName())) {
                    jwtToken = cookie.getValue();
                    break;
                }
            }
        }
        Claims claims = jwtToken == null ? null : jwtUtil.validateToken(jwtToken);
        Object userIdClaim = claims == null ? null : claims.get("userId");
        if (userIdClaim == null) {
            throw new IllegalArgumentException("Authenticated user could not be identified");
        }

        final Integer userId;
        try {
            userId = Integer.valueOf(userIdClaim.toString());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Authenticated user ID is invalid");
        }

        List<V_Userservicerolemapping> mappings = assetUserMappingRepo.findActiveInventoryMappings(userId);
        if (requestedMappingId != null) {
            mappings = mappings.stream()
                    .filter(mapping -> requestedMappingId.equals(mapping.getuSRMappingID()))
                    .collect(Collectors.toList());
        } else if (mappings.size() > 1) {
            throw new IllegalArgumentException("usrMappingId is required when the user has multiple Inventory mappings");
        }
        if (mappings.isEmpty()) {
            throw new IllegalArgumentException("No active Inventory work-location mapping was found");
        }
        V_Userservicerolemapping mapping = mappings.get(0);
        if (mapping.getWorkingLocationID() == null) {
            throw new IllegalArgumentException("The selected Inventory mapping has no store location");
        }

        final Integer facilityId;
        try {
            facilityId = Integer.valueOf(mapping.getWorkingLocationID());
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("The selected Inventory mapping has an invalid store location");
        }
        M_Facility facility = mainStoreRepo.findByFacilityIDAndDeleted(facilityId, false);
        if (facility == null) {
            throw new IllegalArgumentException("The selected Inventory store is not active");
        }

        boolean canSeePrice = PRICE_VISIBLE_ROLES.contains(normalizeRole(mapping.getRoleName()));
        return new UserMappingContext(userId, facilityId, facility.getFacilityName(), mapping.getRoleName(),
                canSeePrice);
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

        private UserMappingContext(Integer userId, Integer facilityId, String facilityName, String roleName,
                boolean canSeePrice) {
            this.userId = userId;
            this.facilityId = facilityId;
            this.facilityName = facilityName;
            this.roleName = roleName;
            this.canSeePrice = canSeePrice;
        }
    }
}
