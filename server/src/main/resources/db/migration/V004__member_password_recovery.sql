CREATE TABLE sh_member_recovery (
  member_id BIGINT NOT NULL,
  verifier CHAR(64) CHARACTER SET ascii COLLATE ascii_bin NOT NULL,
  generation BIGINT NOT NULL DEFAULT 1,
  expires_at DATETIME NOT NULL,
  used_at DATETIME NULL,
  failed_attempts INT NOT NULL DEFAULT 0,
  locked_until DATETIME NULL,
  created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
  updated_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (member_id),
  KEY idx_recovery_expiry (expires_at),
  CONSTRAINT fk_recovery_member FOREIGN KEY (member_id) REFERENCES sh_member(id) ON UPDATE RESTRICT ON DELETE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
