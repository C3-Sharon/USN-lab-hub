-- W51 additive migration: BOM snapshots, fabrication orders, serialization
-- rules and bare-board batches. Reuses lab_hardware_version (V17),
-- lab_component and lab_media_object (V12) and lab_request_idempotency (V11).

CREATE TABLE `lab_hardware_bom` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `hardware_version_id` bigint NOT NULL,
    `bom_version` varchar(40) NOT NULL,
    `normalized_bom_version` varchar(40) NOT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'DRAFT',
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hardware_bom_version_no` (`hardware_version_id`, `normalized_bom_version`),
    KEY `idx_hardware_bom_version_status` (`hardware_version_id`, `status`, `id`),
    CONSTRAINT `fk_hardware_bom_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`),
    CONSTRAINT `ck_hardware_bom_version_no`
        CHECK (`bom_version` REGEXP '^[A-Za-z0-9._-]{1,40}$'),
    CONSTRAINT `ck_hardware_bom_status`
        CHECK (`status` IN ('DRAFT', 'PUBLISHED')),
    CONSTRAINT `ck_hardware_bom_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable hardware-version BOM snapshots';

CREATE TABLE `lab_hardware_bom_line` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `bom_id` bigint NOT NULL,
    `component_id` bigint NOT NULL,
    `quantity` decimal(19,3) NOT NULL,
    `unit` varchar(20) NOT NULL,
    `designators` varchar(255) DEFAULT NULL,
    `note` varchar(500) DEFAULT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hardware_bom_line_component` (`bom_id`, `component_id`),
    KEY `idx_hardware_bom_line_component` (`component_id`),
    CONSTRAINT `fk_hardware_bom_line_bom`
        FOREIGN KEY (`bom_id`) REFERENCES `lab_hardware_bom` (`id`),
    CONSTRAINT `fk_hardware_bom_line_component`
        FOREIGN KEY (`component_id`) REFERENCES `lab_component` (`id`),
    CONSTRAINT `ck_hardware_bom_line_quantity`
        CHECK (`quantity` > 0),
    CONSTRAINT `ck_hardware_bom_line_unit`
        CHECK (CHAR_LENGTH(`unit`) BETWEEN 1 AND 20)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='BOM line snapshots referencing component catalog models';

CREATE TABLE `lab_fabrication_order` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `project_id` bigint NOT NULL,
    `hardware_version_id` bigint NOT NULL,
    `bom_id` bigint NOT NULL,
    `order_no` varchar(40) NOT NULL,
    `normalized_order_no` varchar(40) NOT NULL,
    `fabricated_at` datetime NOT NULL,
    `supplier` varchar(100) NOT NULL,
    `quantity` int NOT NULL,
    `produced_quantity` int NOT NULL DEFAULT 0,
    `attachment_ids_json` text DEFAULT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'DRAFT',
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_fabrication_order_project_no` (`project_id`, `normalized_order_no`),
    KEY `idx_fabrication_order_version_status` (`hardware_version_id`, `status`, `id`),
    KEY `idx_fabrication_order_bom` (`bom_id`),
    CONSTRAINT `fk_fabrication_order_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `fk_fabrication_order_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`),
    CONSTRAINT `fk_fabrication_order_bom`
        FOREIGN KEY (`bom_id`) REFERENCES `lab_hardware_bom` (`id`),
    CONSTRAINT `ck_fabrication_order_no`
        CHECK (`order_no` REGEXP '^[A-Za-z0-9._-]{1,40}$'),
    CONSTRAINT `ck_fabrication_order_supplier`
        CHECK (CHAR_LENGTH(`supplier`) BETWEEN 1 AND 100),
    CONSTRAINT `ck_fabrication_order_quantity`
        CHECK (`quantity` BETWEEN 1 AND 10000),
    CONSTRAINT `ck_fabrication_order_produced`
        CHECK (`produced_quantity` BETWEEN 0 AND 10000),
    CONSTRAINT `ck_fabrication_order_status`
        CHECK (`status` IN ('DRAFT', 'ORDERED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT `ck_fabrication_order_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Post-hoc bare-board fabrication orders';

CREATE TABLE `lab_hardware_fabrication_rule` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `hardware_version_id` bigint NOT NULL,
    `prefix` varchar(16) NOT NULL,
    `digits` int NOT NULL,
    `mode` varchar(8) NOT NULL,
    `locked` tinyint NOT NULL DEFAULT 0,
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_fabrication_rule_version` (`hardware_version_id`),
    CONSTRAINT `fk_fabrication_rule_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`),
    CONSTRAINT `ck_fabrication_rule_prefix`
        CHECK (`prefix` REGEXP '^[A-Z0-9-]{1,16}$'),
    CONSTRAINT `ck_fabrication_rule_digits`
        CHECK (`digits` BETWEEN 1 AND 9),
    CONSTRAINT `ck_fabrication_rule_mode`
        CHECK (`mode` IN ('RANGE', 'LIST')),
    CONSTRAINT `ck_fabrication_rule_locked`
        CHECK (`locked` IN (0, 1)),
    CONSTRAINT `ck_fabrication_rule_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='One immutable-on-lock serialization rule per hardware version';

CREATE TABLE `lab_fabrication_batch` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `project_id` bigint NOT NULL,
    `hardware_version_id` bigint NOT NULL,
    `fabrication_order_id` bigint NOT NULL,
    `rule_id` bigint NOT NULL,
    `batch_no` varchar(40) NOT NULL,
    `normalized_batch_no` varchar(40) NOT NULL,
    `quantity` int NOT NULL,
    `start` int DEFAULT NULL,
    `numbers_json` text DEFAULT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'RECORDED',
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_fabrication_batch_project_no` (`project_id`, `normalized_batch_no`),
    KEY `idx_fabrication_batch_order` (`fabrication_order_id`, `id`),
    KEY `idx_fabrication_batch_version` (`hardware_version_id`, `id`),
    CONSTRAINT `fk_fabrication_batch_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `fk_fabrication_batch_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`),
    CONSTRAINT `fk_fabrication_batch_order`
        FOREIGN KEY (`fabrication_order_id`) REFERENCES `lab_fabrication_order` (`id`),
    CONSTRAINT `fk_fabrication_batch_rule`
        FOREIGN KEY (`rule_id`) REFERENCES `lab_hardware_fabrication_rule` (`id`),
    CONSTRAINT `ck_fabrication_batch_no`
        CHECK (`batch_no` REGEXP '^[A-Za-z0-9._-]{1,40}$'),
    CONSTRAINT `ck_fabrication_batch_quantity`
        CHECK (`quantity` BETWEEN 1 AND 10000),
    CONSTRAINT `ck_fabrication_batch_serial_source`
        CHECK (
            (`start` IS NULL AND `numbers_json` IS NOT NULL)
            OR (`start` IS NOT NULL AND `numbers_json` IS NULL)
        ),
    CONSTRAINT `ck_fabrication_batch_status`
        CHECK (`status` IN ('RECORDED')),
    CONSTRAINT `ck_fabrication_batch_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Recorded bare-board batches with serial allocation';

CREATE TABLE `lab_fabrication_serial` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `batch_id` bigint NOT NULL,
    `hardware_version_id` bigint NOT NULL,
    `serial` varchar(40) NOT NULL,
    `serial_number` int NOT NULL,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_fabrication_serial_global` (`serial`),
    KEY `idx_fabrication_serial_batch` (`batch_id`, `id`),
    KEY `idx_fabrication_serial_version` (`hardware_version_id`, `serial_number`),
    CONSTRAINT `fk_fabrication_serial_batch`
        FOREIGN KEY (`batch_id`) REFERENCES `lab_fabrication_batch` (`id`),
    CONSTRAINT `fk_fabrication_serial_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`),
    CONSTRAINT `ck_fabrication_serial_value`
        CHECK (`serial` REGEXP '^[A-Z0-9-]{1,40}$'),
    CONSTRAINT `ck_fabrication_serial_number`
        CHECK (`serial_number` >= 1)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Globally unique, never-recycled bare-board serial numbers';

ALTER TABLE `lab_media_object`
    DROP CONSTRAINT `ck_media_kind`;
ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_kind`
        CHECK (`kind` IS NULL OR `kind` IN (
            'SCHEMATIC', 'PCB', 'FIRMWARE', 'PLACEMENT', 'IMAGE', 'GERBER', 'STENCIL'
        ));
