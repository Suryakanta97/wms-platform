package com.wms.shipping.yard.repository;

import com.wms.shipping.yard.model.YardLocation;
import org.springframework.data.mongodb.repository.MongoRepository;

import java.util.List;
import java.util.Optional;

public interface YardLocationRepository extends MongoRepository<YardLocation, String> {

    List<YardLocation> findByWarehouseId(String warehouseId);

    List<YardLocation> findByWarehouseIdAndLocationCategoryAndOperationalStatus(
            String warehouseId, String locationCategory, String operationalStatus);

    Optional<YardLocation> findByWarehouseIdAndYardLocationCode(
            String warehouseId, String yardLocationCode);
}