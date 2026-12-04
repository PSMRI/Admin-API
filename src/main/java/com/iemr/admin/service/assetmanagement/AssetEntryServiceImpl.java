package com.iemr.admin.service.assetmanagement;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.iemr.admin.data.assetmanagement.AssetCategory;
import com.iemr.admin.data.assetmanagement.AssetEntry;
import com.iemr.admin.data.assetmanagement.AssetUnit;
import com.iemr.admin.data.manufacturer.M_Manufacturer;
import com.iemr.admin.data.supplier.M_Supplier;
import com.iemr.admin.model.assetmanagement.AssetEntryRequest;
import com.iemr.admin.repo.assetmanagement.AssetCategoryRepo;
import com.iemr.admin.repo.assetmanagement.AssetEntryRepo;
import com.iemr.admin.repo.assetmanagement.AssetUnitRepo;
import com.iemr.admin.repo.manufacturer.ManufacturerRepo;
import com.iemr.admin.repo.supplier.SupplierRepo;

@Service
public class AssetEntryServiceImpl implements AssetEntryService {

	@Autowired
	private AssetCategoryRepo assetCategoryRepo;
	@Autowired
	private ManufacturerRepo manufacturerRepo;
	@Autowired
	private SupplierRepo supplierRepo;
	@Autowired
	private AssetEntryRepo assetEntryRepo;
	@Autowired
	private AssetUnitRepo assetUnitRepo;

	@Override
	@Transactional
	public AssetEntry save(AssetEntryRequest request, Integer userId, Integer facilityId) {
		validate(request);
		AssetCategory category = assetCategoryRepo.findById(request.getAssetCategoryId())
				.filter(assetCategory -> Boolean.FALSE.equals(assetCategory.getDeleted()))
				.orElseThrow(() -> new IllegalArgumentException("Active asset category was not found"));
		M_Manufacturer manufacturer = manufacturerRepo.findById(request.getManufacturerId())
				.filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
				.orElseThrow(() -> new IllegalArgumentException("Active manufacturer was not found"));
		M_Supplier supplier = supplierRepo.findById(request.getSupplierId())
				.filter(value -> !Boolean.TRUE.equals(value.getDeleted()))
				.orElseThrow(() -> new IllegalArgumentException("Active supplier was not found"));

		if (!"Active".equalsIgnoreCase(category.getStatus())
				|| !"Active".equalsIgnoreCase(manufacturer.getStatus())
				|| !"Active".equalsIgnoreCase(supplier.getStatus())) {
			throw new IllegalArgumentException("Asset category, manufacturer, and supplier must be active");
		}
		if (request.getInvoiceDate().toLocalDate().isAfter(LocalDate.now())) {
			throw new IllegalArgumentException("Invoice date cannot be in the future");
		}

		Set<String> serialNumbers = new HashSet<>();
		for (AssetUnit unit : request.getUnits()) {
			String serialNumber = unit.getSerialNumber().trim();
			if (!serialNumbers.add(serialNumber.toLowerCase(Locale.ROOT))) {
				throw new IllegalArgumentException("Serial numbers must be unique within the invoice");
			}
			if (assetUnitRepo.existsByAssetCategoryIdAndSerialNumber(category.getAssetCategoryId(), serialNumber)) {
				throw new IllegalArgumentException("Serial number already exists for this asset category: "
						+ serialNumber);
			}
		}

		AssetEntry entry = new AssetEntry();
		entry.setAssetCategoryId(category.getAssetCategoryId());
		entry.setManufacturerId(manufacturer.getManufacturerID());
		entry.setSupplierId(supplier.getSupplierID());
		entry.setInvoiceNumber(request.getInvoiceNumber().trim());
		entry.setInvoiceDate(request.getInvoiceDate());
		entry.setPurchaseOrderNumber(trimToNull(request.getPurchaseOrderNumber()));
		entry.setModel(request.getModel().trim());
		entry.setQuantity(request.getQuantity());
		entry.setTotalPrice(request.getTotalPrice().setScale(2, RoundingMode.HALF_UP));
		entry.setPerItemRate(entry.getTotalPrice().divide(BigDecimal.valueOf(request.getQuantity()), 2,
				RoundingMode.HALF_UP));
		entry.setFacilityId(facilityId);
		entry.setRemarks(trimToNull(request.getRemarks()));
		entry.setCreatedBy(String.valueOf(userId));
		entry = assetEntryRepo.save(entry);

		List<AssetUnit> units = new ArrayList<>();
		for (AssetUnit unit : request.getUnits()) {
			unit.setAssetId(null);
			unit.setAssetEntryId(entry.getAssetEntryId());
			unit.setAssetCategoryId(category.getAssetCategoryId());
			unit.setSerialNumber(unit.getSerialNumber().trim());
			unit.setItemsInsideBox(trimToNull(unit.getItemsInsideBox()));
			unit.setRemarks(trimToNull(unit.getRemarks()));
			unit.setStatus("Active");
			units.add(unit);
		}
		assetUnitRepo.saveAll(units);
		return entry;
	}

	@Override
	@Transactional(readOnly = true)
	public List<AssetEntry> getAll(Integer facilityId) {
		return assetEntryRepo.findByFacilityIdOrderByInvoiceDateDescAssetEntryIdDesc(facilityId);
	}

	@Override
	@Transactional(readOnly = true)
	public java.util.Optional<AssetEntry> getByIdAndFacilityId(Integer assetEntryId, Integer facilityId) {
		return assetEntryRepo.findByAssetEntryIdAndFacilityId(assetEntryId, facilityId);
	}

	@Override
	@Transactional(readOnly = true)
	public List<AssetUnit> getUnits(Integer assetEntryId) {
		return assetUnitRepo.findByAssetEntryIdOrderByAssetIdAsc(assetEntryId);
	}

	private void validate(AssetEntryRequest request) {
		if (request == null) {
			throw new IllegalArgumentException("Asset entry request is required");
		}
		if (request.getAssetCategoryId() == null || request.getManufacturerId() == null
				|| request.getSupplierId() == null) {
			throw new IllegalArgumentException("Asset category, manufacturer, and supplier are required");
		}
		if (isBlank(request.getInvoiceNumber()) || isBlank(request.getModel())) {
			throw new IllegalArgumentException("Invoice number and model are required");
		}
		if (request.getInvoiceDate() == null) {
			throw new IllegalArgumentException("Invoice date is required");
		}
		if (request.getQuantity() == null || request.getQuantity() < 1) {
			throw new IllegalArgumentException("Quantity must be at least 1");
		}
		if (request.getTotalPrice() == null || request.getTotalPrice().signum() < 0) {
			throw new IllegalArgumentException("Total price must be zero or greater");
		}
		if (request.getUnits() == null || request.getUnits().size() != request.getQuantity()) {
			throw new IllegalArgumentException("Unit row count must equal the quantity");
		}
		for (AssetUnit unit : request.getUnits()) {
			if (unit == null || isBlank(unit.getSerialNumber())) {
				throw new IllegalArgumentException("Serial number is required for every unit");
			}
		}
	}

	private boolean isBlank(String value) {
		return value == null || value.trim().isEmpty();
	}

	private String trimToNull(String value) {
		return isBlank(value) ? null : value.trim();
	}
}
