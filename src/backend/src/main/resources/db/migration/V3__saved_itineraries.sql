CREATE TABLE IF NOT EXISTS saved_itinerary (
    owner_id BIGINT NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    version BIGINT NOT NULL,
    name VARCHAR(512) NOT NULL,
    route VARCHAR(512) NOT NULL,
    departure_date CHAR(10) NOT NULL,
    updated_at DATETIME(3) NOT NULL,
    snapshot LONGTEXT NOT NULL,
    PRIMARY KEY (owner_id, id),
    KEY ix_itinerary_page (owner_id, updated_at, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS itinerary_request (
    owner_id BIGINT NOT NULL,
    id CHAR(36) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    fingerprint CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    receipt TEXT NULL,
    PRIMARY KEY (owner_id, id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
