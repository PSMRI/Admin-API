package com.iemr.admin.repo.assetmanagement;

import java.util.List;

import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.CrudRepository;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import com.iemr.admin.data.employeemaster.V_Userservicerolemapping;

@Repository
public interface AssetUserMappingRepo extends CrudRepository<V_Userservicerolemapping, Integer> {

	@Query("SELECT m FROM V_Userservicerolemapping m WHERE m.userID = :userID "
			+ "AND LOWER(m.serviceName) = 'inventory' "
			+ "AND COALESCE(m.userServciceRoleDeleted, false) = false "
			+ "AND COALESCE(m.userDeleted, false) = false "
			+ "AND COALESCE(m.roleDeleted, false) = false "
			+ "AND COALESCE(m.providerServiceMappingDeleted, false) = false")
	List<V_Userservicerolemapping> findActiveInventoryMappings(@Param("userID") Integer userID);
}
