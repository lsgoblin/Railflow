CREATE TABLE IF NOT EXISTS railflow_account (
    id BIGINT NOT NULL AUTO_INCREMENT,
    login_name VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_bin NOT NULL,
    password_hash CHAR(60) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
    PRIMARY KEY (id),
    UNIQUE KEY uq_railflow_account_login (login_name)
) ENGINE=InnoDB;
