-- W47 additive migration: laboratory assets, borrowing, maintenance and conversion.
-- Reuses lab_request_idempotency (V11), lab_media_object (V12) and the W45/W46 inventory facts.

CREATE TABLE `lab_asset_category` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `code` varchar(40) NOT NULL,
    `name` varchar(60) NOT NULL,
    `parent_id` bigint DEFAULT NULL,
    `parent_slot` bigint GENERATED ALWAYS AS (IFNULL(`parent_id`, 0)),
    `status` varchar(16) NOT NULL DEFAULT 'ACTIVE',
    `sort_order` int NOT NULL DEFAULT 0,
    `version` int NOT NULL DEFAULT 1,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_category_code` (`code`),
    UNIQUE KEY `uk_asset_category_parent_name` (`parent_slot`, `name`),
    KEY `idx_asset_category_parent_status` (`parent_id`, `status`, `sort_order`, `id`),
    CONSTRAINT `fk_asset_category_parent`
        FOREIGN KEY (`parent_id`) REFERENCES `lab_asset_category` (`id`),
    CONSTRAINT `ck_asset_category_code` CHECK (`code` REGEXP '^[A-Z][A-Z0-9_]{1,31}$'),
    CONSTRAINT `ck_asset_category_name` CHECK (CHAR_LENGTH(`name`) BETWEEN 2 AND 60),
    CONSTRAINT `ck_asset_category_status` CHECK (`status` IN ('ACTIVE', 'INACTIVE')),
    CONSTRAINT `ck_asset_category_sort_order` CHECK (`sort_order` BETWEEN 0 AND 9999),
    CONSTRAINT `ck_asset_category_version` CHECK (`version` >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Two-level laboratory asset category tree';

CREATE TABLE `lab_asset` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `asset_no` varchar(32) NOT NULL,
    `name` varchar(120) NOT NULL,
    `category_id` bigint NOT NULL,
    `model` varchar(120) DEFAULT NULL,
    `serial_no` varchar(120) DEFAULT NULL,
    `normalized_serial_no` varchar(120) DEFAULT NULL,
    `location` varchar(200) NOT NULL,
    `status` varchar(24) NOT NULL DEFAULT 'IN_STOCK',
    `responsible_user_id` bigint NOT NULL,
    `purchase_source` varchar(24) NOT NULL,
    `purchase_source_note` varchar(500) DEFAULT NULL,
    `purchase_request_id` bigint DEFAULT NULL,
    `purchase_date` date DEFAULT NULL,
    `purchase_price` decimal(19,2) DEFAULT NULL,
    `project_id` bigint DEFAULT NULL,
    `source_inventory_batch_id` bigint DEFAULT NULL,
    `source_movement_id` bigint DEFAULT NULL,
    `primary_media_id` bigint DEFAULT NULL,
    `notes` varchar(2000) DEFAULT NULL,
    `version` int NOT NULL DEFAULT 1,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_no` (`asset_no`),
    UNIQUE KEY `uk_asset_normalized_serial` (`normalized_serial_no`),
    UNIQUE KEY `uk_asset_source_movement` (`source_movement_id`),
    KEY `idx_asset_category_status` (`category_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_responsible` (`responsible_user_id`, `status`, `id`),
    KEY `idx_asset_project_status` (`project_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_status_time` (`status`, `update_time`, `id`),
    CONSTRAINT `fk_asset_category`
        FOREIGN KEY (`category_id`) REFERENCES `lab_asset_category` (`id`),
    CONSTRAINT `fk_asset_responsible`
        FOREIGN KEY (`responsible_user_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_purchase_request`
        FOREIGN KEY (`purchase_request_id`) REFERENCES `lab_procurement_order` (`id`),
    CONSTRAINT `fk_asset_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `fk_asset_source_batch`
        FOREIGN KEY (`source_inventory_batch_id`) REFERENCES `lab_inventory_batch` (`id`),
    CONSTRAINT `fk_asset_source_movement`
        FOREIGN KEY (`source_movement_id`) REFERENCES `lab_inventory_movement` (`id`),
    CONSTRAINT `fk_asset_primary_media`
        FOREIGN KEY (`primary_media_id`) REFERENCES `lab_media_object` (`id`),
    CONSTRAINT `ck_asset_no` CHECK (CHAR_LENGTH(`asset_no`) BETWEEN 4 AND 32),
    CONSTRAINT `ck_asset_name` CHECK (CHAR_LENGTH(`name`) BETWEEN 2 AND 120),
    CONSTRAINT `ck_asset_model` CHECK (`model` IS NULL OR CHAR_LENGTH(`model`) BETWEEN 1 AND 120),
    CONSTRAINT `ck_asset_serial` CHECK (`serial_no` IS NULL OR CHAR_LENGTH(`serial_no`) BETWEEN 1 AND 120),
    CONSTRAINT `ck_asset_location` CHECK (CHAR_LENGTH(`location`) BETWEEN 1 AND 200),
    CONSTRAINT `ck_asset_status` CHECK (`status` IN ('IN_STOCK', 'BORROWED', 'MAINTENANCE', 'RETIRED', 'LOST')),
    CONSTRAINT `ck_asset_purchase_source` CHECK (
        `purchase_source` IN ('PURCHASE', 'DONATION', 'TRANSFER', 'SELF_BUILT', 'OTHER')
    ),
    CONSTRAINT `ck_asset_purchase_source_note` CHECK (
        (`purchase_source` = 'PURCHASE' AND `purchase_source_note` IS NULL)
        OR (`purchase_source` <> 'PURCHASE' AND `purchase_source_note` IS NOT NULL
            AND CHAR_LENGTH(`purchase_source_note`) BETWEEN 1 AND 500)
    ),
    CONSTRAINT `ck_asset_purchase_request` CHECK (
        `purchase_request_id` IS NULL OR `purchase_source` = 'PURCHASE'
    ),
    CONSTRAINT `ck_asset_purchase_date` CHECK (
        `purchase_date` IS NULL OR `purchase_date` <= CURRENT_DATE
    ),
    CONSTRAINT `ck_asset_purchase_price` CHECK (
        `purchase_price` IS NULL OR `purchase_price` >= 0
    ),
    CONSTRAINT `ck_asset_notes` CHECK (
        `notes` IS NULL OR CHAR_LENGTH(`notes`) BETWEEN 0 AND 2000
    ),
    CONSTRAINT `ck_asset_version` CHECK (`version` >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='One-code laboratory assets with immutable audit trail';

CREATE TABLE `lab_asset_loan` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `loan_no` varchar(32) NOT NULL,
    `asset_id` bigint NOT NULL,
    `asset_no` varchar(32) NOT NULL,
    `asset_name` varchar(120) NOT NULL,
    `borrower_user_id` bigint NOT NULL,
    `borrower_name` varchar(50) NOT NULL,
    `project_id` bigint DEFAULT NULL,
    `project_name` varchar(100) DEFAULT NULL,
    `purpose` varchar(500) NOT NULL,
    `due_at` datetime NOT NULL,
    `status` varchar(24) NOT NULL DEFAULT 'REQUESTED',
    `handover_condition` varchar(1000) DEFAULT NULL,
    `handed_over_by` bigint DEFAULT NULL,
    `handed_over_at` datetime DEFAULT NULL,
    `return_report_condition` varchar(24) DEFAULT NULL,
    `return_note` varchar(1000) DEFAULT NULL,
    `return_requested_at` datetime DEFAULT NULL,
    `accepted_condition` varchar(24) DEFAULT NULL,
    `accepted_note` varchar(1000) DEFAULT NULL,
    `accepted_by` bigint DEFAULT NULL,
    `accepted_at` datetime DEFAULT NULL,
    `cancel_reason` varchar(500) DEFAULT NULL,
    `canceled_by` bigint DEFAULT NULL,
    `canceled_at` datetime DEFAULT NULL,
    `active_loan_asset_id` bigint GENERATED ALWAYS AS (
        CASE WHEN `status` IN ('REQUESTED', 'BORROWED', 'RETURN_REQUESTED') THEN `asset_id` ELSE NULL END
    ),
    `version` int NOT NULL DEFAULT 1,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_loan_no` (`loan_no`),
    UNIQUE KEY `uk_asset_loan_active_asset` (`active_loan_asset_id`),
    KEY `idx_asset_loan_asset_status` (`asset_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_loan_borrower_status` (`borrower_user_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_loan_project_status` (`project_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_loan_status_due` (`status`, `due_at`, `id`),
    CONSTRAINT `fk_asset_loan_asset`
        FOREIGN KEY (`asset_id`) REFERENCES `lab_asset` (`id`),
    CONSTRAINT `fk_asset_loan_borrower`
        FOREIGN KEY (`borrower_user_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_loan_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `ck_asset_loan_purpose` CHECK (CHAR_LENGTH(`purpose`) BETWEEN 2 AND 500),
    CONSTRAINT `ck_asset_loan_status` CHECK (
        `status` IN ('REQUESTED', 'BORROWED', 'RETURN_REQUESTED', 'RETURNED', 'CANCELED', 'LOST')
    ),
    CONSTRAINT `ck_asset_loan_handover` CHECK (
        (`status` IN ('REQUESTED', 'CANCELED') AND `handed_over_by` IS NULL AND `handed_over_at` IS NULL)
        OR (`status` IN ('BORROWED', 'RETURN_REQUESTED', 'RETURNED', 'LOST')
            AND `handed_over_by` IS NOT NULL AND `handed_over_at` IS NOT NULL
            AND `handover_condition` IS NOT NULL AND CHAR_LENGTH(`handover_condition`) BETWEEN 1 AND 1000)
    ),
    CONSTRAINT `ck_asset_loan_return_report` CHECK (
        `return_report_condition` IS NULL
        OR `return_report_condition` IN ('NORMAL', 'DAMAGED', 'MISSING_PARTS')
    ),
    CONSTRAINT `ck_asset_loan_accepted` CHECK (
        `accepted_condition` IS NULL
        OR `accepted_condition` IN ('NORMAL', 'DAMAGED', 'MISSING_PARTS')
    ),
    CONSTRAINT `ck_asset_loan_return_note` CHECK (
        `return_note` IS NULL OR CHAR_LENGTH(`return_note`) BETWEEN 2 AND 1000
    ),
    CONSTRAINT `ck_asset_loan_accepted_note` CHECK (
        `accepted_note` IS NULL OR CHAR_LENGTH(`accepted_note`) BETWEEN 1 AND 1000
    ),
    CONSTRAINT `ck_asset_loan_cancel` CHECK (
        (`status` <> 'CANCELED' AND `cancel_reason` IS NULL AND `canceled_by` IS NULL AND `canceled_at` IS NULL)
        OR (`status` = 'CANCELED' AND `cancel_reason` IS NOT NULL AND `canceled_by` IS NOT NULL
            AND `canceled_at` IS NOT NULL)
    ),
    CONSTRAINT `ck_asset_loan_version` CHECK (`version` >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Asset borrowing workflow with one active loan per asset';

CREATE TABLE `lab_asset_maintenance` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `maintenance_no` varchar(32) NOT NULL,
    `asset_id` bigint NOT NULL,
    `asset_no` varchar(32) NOT NULL,
    `asset_name` varchar(120) NOT NULL,
    `type` varchar(24) NOT NULL,
    `status` varchar(24) NOT NULL DEFAULT 'CREATED',
    `reported_by` bigint NOT NULL,
    `reported_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `assigned_to_user_id` bigint DEFAULT NULL,
    `assigned_to_name` varchar(50) DEFAULT NULL,
    `problem_description` varchar(2000) NOT NULL,
    `started_by` bigint DEFAULT NULL,
    `started_at` datetime DEFAULT NULL,
    `completed_by` bigint DEFAULT NULL,
    `completed_at` datetime DEFAULT NULL,
    `cost` decimal(19,2) DEFAULT NULL,
    `result` varchar(24) DEFAULT NULL,
    `completion_disposition` varchar(24) DEFAULT NULL,
    `result_note` varchar(2000) DEFAULT NULL,
    `cancel_reason` varchar(500) DEFAULT NULL,
    `source_loan_id` bigint DEFAULT NULL,
    `active_maintenance_asset_id` bigint GENERATED ALWAYS AS (
        CASE WHEN `status` IN ('CREATED', 'IN_PROGRESS') THEN `asset_id` ELSE NULL END
    ),
    `version` int NOT NULL DEFAULT 1,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_maintenance_no` (`maintenance_no`),
    UNIQUE KEY `uk_asset_maintenance_active_asset` (`active_maintenance_asset_id`),
    KEY `idx_asset_maintenance_asset_status` (`asset_id`, `status`, `update_time`, `id`),
    KEY `idx_asset_maintenance_assignee` (`assigned_to_user_id`, `status`, `id`),
    CONSTRAINT `fk_asset_maintenance_asset`
        FOREIGN KEY (`asset_id`) REFERENCES `lab_asset` (`id`),
    CONSTRAINT `fk_asset_maintenance_reporter`
        FOREIGN KEY (`reported_by`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_maintenance_assignee`
        FOREIGN KEY (`assigned_to_user_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_maintenance_source_loan`
        FOREIGN KEY (`source_loan_id`) REFERENCES `lab_asset_loan` (`id`),
    CONSTRAINT `ck_asset_maintenance_type` CHECK (`type` IN ('REPAIR', 'MAINTENANCE', 'INSPECTION')),
    CONSTRAINT `ck_asset_maintenance_status` CHECK (
        `status` IN ('CREATED', 'IN_PROGRESS', 'COMPLETED', 'CANCELED')
    ),
    CONSTRAINT `ck_asset_maintenance_problem` CHECK (CHAR_LENGTH(`problem_description`) BETWEEN 2 AND 2000),
    CONSTRAINT `ck_asset_maintenance_start` CHECK (
        (`status` IN ('CREATED', 'CANCELED') AND `started_by` IS NULL AND `started_at` IS NULL)
        OR (`status` IN ('IN_PROGRESS', 'COMPLETED') AND `started_by` IS NOT NULL
            AND `started_at` IS NOT NULL
            AND `assigned_to_user_id` IS NOT NULL)
    ),
    CONSTRAINT `ck_asset_maintenance_complete` CHECK (
        (`status` <> 'COMPLETED' AND `completed_by` IS NULL AND `completed_at` IS NULL)
        OR (`status` = 'COMPLETED' AND `completed_by` IS NOT NULL AND `completed_at` IS NOT NULL
            AND `result` IS NOT NULL AND `completion_disposition` IN ('IN_STOCK', 'RETIRED'))
    ),
    CONSTRAINT `ck_asset_maintenance_result` CHECK (
        `result` IS NULL OR `result` IN ('REPAIRED', 'MAINTAINED', 'PASSED', 'UNREPAIRABLE', 'NO_FAULT')
    ),
    CONSTRAINT `ck_asset_maintenance_cost` CHECK (`cost` IS NULL OR `cost` >= 0),
    CONSTRAINT `ck_asset_maintenance_cancel` CHECK (
        (`status` <> 'CANCELED' AND `cancel_reason` IS NULL)
        OR (`status` = 'CANCELED' AND `cancel_reason` IS NOT NULL AND CHAR_LENGTH(`cancel_reason`) BETWEEN 2 AND 500)
    ),
    CONSTRAINT `ck_asset_maintenance_version` CHECK (`version` >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Append-only asset repair and maintenance records';

CREATE TABLE `lab_asset_audit` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `asset_id` bigint NOT NULL,
    `event_type` varchar(40) NOT NULL,
    `actor_id` bigint NOT NULL,
    `actor_name` varchar(50) NOT NULL,
    `occurred_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `reason` varchar(500) DEFAULT NULL,
    `before_status` varchar(24) DEFAULT NULL,
    `after_status` varchar(24) DEFAULT NULL,
    `project_id` bigint DEFAULT NULL,
    `loan_id` bigint DEFAULT NULL,
    `maintenance_id` bigint DEFAULT NULL,
    `request_id` varchar(100) NOT NULL,
    `idempotency_key_hash` char(64) NOT NULL,
    PRIMARY KEY (`id`),
    KEY `idx_asset_audit_asset_time` (`asset_id`, `occurred_at`, `id`),
    KEY `idx_asset_audit_actor_time` (`actor_id`, `occurred_at`, `id`),
    KEY `idx_asset_audit_request` (`request_id`),
    CONSTRAINT `fk_asset_audit_asset`
        FOREIGN KEY (`asset_id`) REFERENCES `lab_asset` (`id`),
    CONSTRAINT `fk_asset_audit_actor`
        FOREIGN KEY (`actor_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_audit_loan`
        FOREIGN KEY (`loan_id`) REFERENCES `lab_asset_loan` (`id`),
    CONSTRAINT `fk_asset_audit_maintenance`
        FOREIGN KEY (`maintenance_id`) REFERENCES `lab_asset_maintenance` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Append-only laboratory asset audit events';

CREATE TABLE `lab_asset_loan_media` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `loan_id` bigint NOT NULL,
    `media_id` bigint NOT NULL,
    `media_role` varchar(16) NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_loan_media` (`loan_id`, `media_id`),
    KEY `idx_asset_loan_media_media` (`media_id`, `loan_id`),
    CONSTRAINT `fk_asset_loan_media_loan`
        FOREIGN KEY (`loan_id`) REFERENCES `lab_asset_loan` (`id`),
    CONSTRAINT `fk_asset_loan_media_media`
        FOREIGN KEY (`media_id`) REFERENCES `lab_media_object` (`id`),
    CONSTRAINT `ck_asset_loan_media_role` CHECK (`media_role` IN ('HANDOVER', 'RETURN'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Borrowing handover and return evidence media links';

CREATE TABLE `lab_asset_maintenance_media` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `maintenance_id` bigint NOT NULL,
    `media_id` bigint NOT NULL,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_maintenance_media` (`maintenance_id`, `media_id`),
    KEY `idx_asset_maintenance_media_media` (`media_id`, `maintenance_id`),
    CONSTRAINT `fk_asset_maintenance_media_maintenance`
        FOREIGN KEY (`maintenance_id`) REFERENCES `lab_asset_maintenance` (`id`),
    CONSTRAINT `fk_asset_maintenance_media_media`
        FOREIGN KEY (`media_id`) REFERENCES `lab_media_object` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Maintenance evidence media links';

CREATE TABLE `lab_asset_conversion_command` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `command_no` varchar(32) NOT NULL,
    `component_id` bigint NOT NULL,
    `batch_id` bigint NOT NULL,
    `quantity` decimal(19,3) NOT NULL,
    `unit` varchar(16) NOT NULL,
    `reason` varchar(500) NOT NULL,
    `operator_id` bigint NOT NULL,
    `occurred_at` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `movement_id` bigint NOT NULL,
    `request_id` varchar(100) NOT NULL,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_asset_conversion_no` (`command_no`),
    UNIQUE KEY `uk_asset_conversion_movement` (`movement_id`),
    KEY `idx_asset_conversion_batch` (`batch_id`, `occurred_at`, `id`),
    CONSTRAINT `fk_asset_conversion_component`
        FOREIGN KEY (`component_id`) REFERENCES `lab_component` (`id`),
    CONSTRAINT `fk_asset_conversion_batch`
        FOREIGN KEY (`batch_id`) REFERENCES `lab_inventory_batch` (`id`),
    CONSTRAINT `fk_asset_conversion_operator`
        FOREIGN KEY (`operator_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_asset_conversion_movement`
        FOREIGN KEY (`movement_id`) REFERENCES `lab_inventory_movement` (`id`),
    CONSTRAINT `ck_asset_conversion_quantity` CHECK (`quantity` = 1),
    CONSTRAINT `ck_asset_conversion_unit` CHECK (`unit` IN ('PCS', 'SET')),
    CONSTRAINT `ck_asset_conversion_reason` CHECK (CHAR_LENGTH(`reason`) BETWEEN 2 AND 500)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='One-shot component-to-asset conversion commands';

ALTER TABLE `lab_media_object`
    DROP CONSTRAINT `ck_media_owner_type`;

ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_owner_type`
        CHECK (`owner_type` IN ('COMPONENT', 'PROCUREMENT_ORDER', 'PROCUREMENT_RECEIPT', 'ASSET'));

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_type`;

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_source`;

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_quantities`;

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_type` CHECK (`movement_type` IN (
        'PROCUREMENT_RECEIPT_IN', 'ISSUE_OUT', 'RETURN_IN', 'LOSS_OUT', 'SCRAP_OUT', 'ASSET_CONVERSION_OUT'
    ));

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_source` CHECK (
        (`movement_type` = 'PROCUREMENT_RECEIPT_IN' AND `source_type` = 'RECEIPT_LINE')
        OR (`movement_type` = 'ISSUE_OUT' AND `source_type` = 'FULFILLMENT_LINE')
        OR (`movement_type` = 'RETURN_IN' AND `source_type` = 'RETURN_LINE')
        OR (`movement_type` IN ('LOSS_OUT', 'SCRAP_OUT') AND `source_type` = 'WRITE_OFF_COMMAND')
        OR (`movement_type` = 'ASSET_CONVERSION_OUT' AND `source_type` = 'ASSET_CONVERSION_COMMAND')
    );

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_quantities` CHECK (
        `balance_before` >= 0 AND `balance_after` >= 0
        AND `balance_after` = `balance_before` + `quantity_delta`
        AND (
            (`movement_type` IN ('PROCUREMENT_RECEIPT_IN', 'RETURN_IN') AND `quantity_delta` > 0)
            OR (`movement_type` IN ('ISSUE_OUT', 'LOSS_OUT', 'SCRAP_OUT', 'ASSET_CONVERSION_OUT') AND `quantity_delta` < 0)
        )
    );
