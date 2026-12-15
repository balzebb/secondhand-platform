CREATE TABLE sh_member_favorite (
  id bigint NOT NULL AUTO_INCREMENT,
  member_id bigint NOT NULL,
  product_id bigint NOT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_favorite_member_product (member_id,product_id),
  CONSTRAINT fk_favorite_member FOREIGN KEY (member_id) REFERENCES sh_member(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_favorite_product FOREIGN KEY (product_id) REFERENCES sh_product(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;
