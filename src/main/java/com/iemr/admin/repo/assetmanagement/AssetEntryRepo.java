package com.iemr.admin.repo.assetmanagement;

import java.util.List;
import java.util.Optional;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.assetmanagement.AssetEntry;

@Repository
public interface AssetEntryRepo extends CrudRepository<AssetEntry, Integer> {

	List<AssetEntry> findByFacilityIdOrderByInvoiceDateDescAssetEntryIdDesc(Integer facilityId);

	Optional<AssetEntry> findByAssetEntryIdAndFacilityId(Integer assetEntryId, Integer facilityId);
}
