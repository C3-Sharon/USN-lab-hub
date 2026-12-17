-- W49 additive migration: project-scoped hardware products, immutable versions,
-- project selections and the experiment-revision version binding.
-- Extends lab_media_object (V12/V13/V15) for non-image version attachments.

CREATE TABLE `lab_hardware_product` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `project_id` bigint NOT NULL,
    `code` varchar(40) NOT NULL,
    `normalized_code` varchar(40) NOT NULL,
    `name` varchar(100) NOT NULL,
    `category` varchar(40) NOT NULL,
    `owner_id` bigint NOT NULL,
    `team_name` varchar(80) DEFAULT NULL,
    `summary` varchar(1000) DEFAULT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'ACTIVE',
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hardware_product_project_code` (`project_id`, `normalized_code`),
    KEY `idx_hardware_product_project_status` (`project_id`, `status`, `id`),
    CONSTRAINT `fk_hardware_product_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `fk_hardware_product_owner`
        FOREIGN KEY (`owner_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `ck_hardware_product_code`
        CHECK (`code` REGEXP '^[A-Za-z0-9._-]{1,40}$'),
    CONSTRAINT `ck_hardware_product_name`
        CHECK (CHAR_LENGTH(`name`) BETWEEN 1 AND 100),
    CONSTRAINT `ck_hardware_product_category`
        CHECK (CHAR_LENGTH(`category`) BETWEEN 1 AND 40),
    CONSTRAINT `ck_hardware_product_status`
        CHECK (`status` IN ('ACTIVE', 'ARCHIVED')),
    CONSTRAINT `ck_hardware_product_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Project-scoped hardware products';

CREATE TABLE `lab_hardware_version` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `product_id` bigint NOT NULL,
    `version_no` varchar(40) NOT NULL,
    `normalized_version_no` varchar(40) NOT NULL,
    `codename` varchar(80) DEFAULT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'DRAFT',
    `version` bigint NOT NULL DEFAULT 0,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `updated_by` bigint NOT NULL,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_hardware_version_product_no` (`product_id`, `normalized_version_no`),
    KEY `idx_hardware_version_product_status` (`product_id`, `status`, `id`),
    CONSTRAINT `fk_hardware_version_product`
        FOREIGN KEY (`product_id`) REFERENCES `lab_hardware_product` (`id`),
    CONSTRAINT `ck_hardware_version_no`
        CHECK (`version_no` REGEXP '^[A-Za-z0-9._-]{1,40}$'),
    CONSTRAINT `ck_hardware_version_codename`
        CHECK (`codename` IS NULL OR CHAR_LENGTH(`codename`) BETWEEN 1 AND 80),
    CONSTRAINT `ck_hardware_version_status`
        CHECK (`status` IN ('DRAFT', 'PUBLISHED', 'DEPRECATED')),
    CONSTRAINT `ck_hardware_version_version`
        CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Immutable hardware product versions';

CREATE TABLE `lab_project_hardware_version` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `project_id` bigint NOT NULL,
    `hardware_version_id` bigint NOT NULL,
    `created_by` bigint NOT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_project_hardware_version` (`project_id`, `hardware_version_id`),
    KEY `idx_project_hardware_version_version` (`hardware_version_id`),
    CONSTRAINT `fk_project_hardware_version_project`
        FOREIGN KEY (`project_id`) REFERENCES `lab_project` (`id`),
    CONSTRAINT `fk_project_hardware_version_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Project selection of hardware versions';

ALTER TABLE `lab_experiment_revision`
    ADD COLUMN `hardware_version_id` bigint DEFAULT NULL;

CREATE INDEX `idx_experiment_revision_hardware_version`
    ON `lab_experiment_revision` (`hardware_version_id`);

ALTER TABLE `lab_experiment_revision`
    ADD CONSTRAINT `fk_experiment_revision_hardware_version`
        FOREIGN KEY (`hardware_version_id`) REFERENCES `lab_hardware_version` (`id`);

ALTER TABLE `lab_media_object`
    DROP CONSTRAINT `ck_media_owner_type`;
ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_owner_type`
        CHECK (`owner_type` IN (
            'COMPONENT', 'PROCUREMENT_ORDER', 'PROCUREMENT_RECEIPT', 'ASSET',
            'HARDWARE_PRODUCT', 'HARDWARE_VERSION'
        ));

ALTER TABLE `lab_media_object`
    DROP CONSTRAINT `ck_media_content_type`;
ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_content_type`
        CHECK (`content_type` IN (
            'image/jpeg', 'image/png', 'application/pdf',
            'application/octet-stream', 'text/csv'
        ));

ALTER TABLE `lab_media_object`
    DROP CONSTRAINT `ck_media_dimensions`;
ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_dimensions`
        CHECK (
            `size_bytes` > 0
            AND (
                (`content_type` IN ('image/jpeg', 'image/png')
                    AND `width` BETWEEN 1 AND 4096 AND `height` BETWEEN 1 AND 4096)
                OR (`content_type` IN ('application/pdf', 'application/octet-stream', 'text/csv')
                    AND `width` = 0 AND `height` = 0)
            )
        );

ALTER TABLE `lab_media_object`
    ADD COLUMN `kind` varchar(20) DEFAULT NULL;

ALTER TABLE `lab_media_object`
    ADD CONSTRAINT `ck_media_kind`
        CHECK (`kind` IS NULL OR `kind` IN ('SCHEMATIC', 'PCB', 'FIRMWARE', 'PLACEMENT', 'IMAGE'));
