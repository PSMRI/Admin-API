package com.iemr.admin.service.assetmanagement;

import java.util.List;
import java.util.Optional;

import com.iemr.admin.data.assetmanagement.AssetEntry;
import com.iemr.admin.data.assetmanagement.AssetUnit;
import com.iemr.admin.model.assetmanagement.AssetEntryRequest;

public interface AssetEntryService {

	AssetEntry save(AssetEntryRequest request, Integer userId, Integer facilityId);

	List<AssetEntry> getAll(Integer facilityId);

	Optional<AssetEntry> getByIdAndFacilityId(Integer assetEntryId, Integer facilityId);

	List<AssetUnit> getUnits(Integer assetEntryId);
}
