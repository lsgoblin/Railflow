CREATE TABLE IF NOT EXISTS rail_geometry_supplement (
 dataset_id BIGINT NOT NULL,
 trip_id VARCHAR(128) NOT NULL,
 route_id VARCHAR(128) NOT NULL,
 source_type ENUM('HISTORICAL_MATCH','HISTORICAL_PROXY','INFERRED_UNVERIFIED') NOT NULL,
 method VARCHAR(100) NOT NULL,
 point_count INT UNSIGNED NOT NULL,
 geometry_geojson LONGTEXT NOT NULL COMMENT 'WGS84 LineString longitude,latitude',
 geometry_sha256 CHAR(64) CHARACTER SET ascii NOT NULL,
 provenance JSON NOT NULL,
 imported_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP,
 PRIMARY KEY(dataset_id,trip_id),
 KEY idx_source(dataset_id,source_type),
 CHECK(point_count>=2 AND JSON_VALID(geometry_geojson))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_bin COMMENT='Supplemental full trips only, not original GTFS or verified operations';
