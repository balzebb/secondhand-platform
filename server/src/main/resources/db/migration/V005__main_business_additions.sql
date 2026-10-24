CREATE TABLE sh_staff_permission_profile (
  staff_id bigint NOT NULL,
  permissions json NOT NULL,
  version bigint NOT NULL DEFAULT 0,
  updated_by bigint DEFAULT NULL,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (staff_id),
  CONSTRAINT fk_personal_staff FOREIGN KEY (staff_id) REFERENCES sh_admin(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE sh_order_confirmation (
  order_id bigint NOT NULL,
  required tinyint NOT NULL DEFAULT 1,
  seller_id bigint NOT NULL,
  confirmed_at datetime DEFAULT NULL,
  PRIMARY KEY (order_id),
  CONSTRAINT fk_confirmation_order FOREIGN KEY (order_id) REFERENCES sh_trade_order(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE sh_order_review (
  id bigint NOT NULL AUTO_INCREMENT,
  order_id bigint NOT NULL,
  author_id bigint NOT NULL,
  target_id bigint NOT NULL,
  rating tinyint NOT NULL,
  content varchar(500) NOT NULL,
  create_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
  PRIMARY KEY (id),
  UNIQUE KEY uq_order_review_author (order_id,author_id),
  KEY idx_review_target (target_id,id),
  KEY idx_review_author (author_id),
  CONSTRAINT fk_review_order FOREIGN KEY (order_id) REFERENCES sh_trade_order(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_review_author FOREIGN KEY (author_id) REFERENCES sh_member(id) ON DELETE RESTRICT ON UPDATE RESTRICT,
  CONSTRAINT fk_review_target FOREIGN KEY (target_id) REFERENCES sh_member(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE sh_transaction_flow_review (
  flow_id bigint NOT NULL,
  status varchar(24) NOT NULL DEFAULT 'PENDING',
  reason varchar(500) DEFAULT NULL,
  reviewer_id bigint DEFAULT NULL,
  review_time datetime DEFAULT NULL,
  version bigint NOT NULL DEFAULT 0,
  PRIMARY KEY (flow_id),
  CONSTRAINT fk_flow_review FOREIGN KEY (flow_id) REFERENCES sh_transaction_flow(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

CREATE TABLE sh_ticket_priority (
  ticket_id bigint NOT NULL,
  priority varchar(16) NOT NULL DEFAULT 'NORMAL',
  suggested_priority varchar(16) DEFAULT NULL,
  suggestion_reason varchar(500) NOT NULL DEFAULT '历史工单：默认普通优先级',
  manually_adjusted tinyint NOT NULL DEFAULT 0,
  updated_by bigint DEFAULT NULL,
  update_time datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
  PRIMARY KEY (ticket_id),
  KEY idx_priority_ticket (priority,ticket_id),
  CONSTRAINT fk_priority_ticket FOREIGN KEY (ticket_id) REFERENCES sh_support_ticket(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_unicode_ci;

INSERT INTO sh_staff_permission_profile(staff_id,permissions)
SELECT a.id,COALESCE((SELECT JSON_ARRAYAGG(p.permission_code) FROM sh_staff_role_permission p
 WHERE p.role_code='SERVICE' AND p.permission_code IN
 ('ticket:read','ticket:accept','ticket:escalate','ticket:resolve','ticket:close','ticket:chat','ticket:evidence')),JSON_ARRAY())
FROM sh_admin a WHERE a.role='SERVICE';

INSERT INTO sh_order_confirmation(order_id,required,seller_id)
SELECT id,0,seller_id FROM sh_trade_order;

INSERT INTO sh_ticket_priority(ticket_id) SELECT id FROM sh_support_ticket;
