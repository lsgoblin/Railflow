-- Isolated synthetic tests only. This file is not an application migration.
CREATE TABLE IF NOT EXISTS attraction_favorite (
    user_id BIGINT NOT NULL,
    poi_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    city_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    created_at DATETIME(3) NOT NULL,
    PRIMARY KEY (user_id, poi_id),
    KEY ix_favorite_page (user_id, created_at, poi_id),
    KEY ix_favorite_city (user_id, city_id, created_at, poi_id),
    CONSTRAINT fk_favorite_account FOREIGN KEY (user_id) REFERENCES railflow_account(id)
) ENGINE=InnoDB;
