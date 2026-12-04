package com.iemr.admin.repo.assetmanagement;

import java.util.List;

import org.springframework.data.repository.CrudRepository;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.assetmanagement.AssetUnit;

@Repository
public interface AssetUnitRepo extends CrudRepository<AssetUnit, Integer> {

	boolean existsByAssetCategoryIdAndSerialNumber(Integer assetCategoryId, String serialNumber);

	List<AssetUnit> findByAssetEntryIdOrderByAssetIdAsc(Integer assetEntryId);
}
