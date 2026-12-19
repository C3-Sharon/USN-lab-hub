CREATE TABLE `lab_stocktake` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `counter_id` bigint NOT NULL,
    `reviewer_id` bigint DEFAULT NULL,
    `status` varchar(16) NOT NULL DEFAULT 'DRAFT',
    `version` bigint NOT NULL DEFAULT 0,
    `review_note` varchar(500) DEFAULT NULL,
    `submitted_at` datetime DEFAULT NULL,
    `reviewed_at` datetime DEFAULT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    KEY `idx_stocktake_status` (`status`, `id`),
    CONSTRAINT `fk_stocktake_counter`
        FOREIGN KEY (`counter_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `fk_stocktake_reviewer`
        FOREIGN KEY (`reviewer_id`) REFERENCES `sys_user` (`id`),
    CONSTRAINT `ck_stocktake_status` CHECK (`status` IN (
        'DRAFT', 'PENDING_REVIEW', 'POSTED', 'REJECTED'
    )),
    CONSTRAINT `ck_stocktake_version` CHECK (`version` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Inventory stocktake header with dual signature';

CREATE TABLE `lab_stocktake_line` (
    `id` bigint NOT NULL AUTO_INCREMENT,
    `stocktake_id` bigint NOT NULL,
    `batch_id` bigint NOT NULL,
    `book_quantity` decimal(19,3) NOT NULL,
    `actual_quantity` decimal(19,3) DEFAULT NULL,
    `delta_quantity` decimal(19,3) DEFAULT NULL,
    `reason` varchar(500) DEFAULT NULL,
    `book_movement_id` bigint DEFAULT NULL,
    `create_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP,
    `update_time` datetime NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP,
    PRIMARY KEY (`id`),
    UNIQUE KEY `uk_stocktake_line_batch` (`stocktake_id`, `batch_id`),
    CONSTRAINT `fk_stocktake_line_stocktake`
        FOREIGN KEY (`stocktake_id`) REFERENCES `lab_stocktake` (`id`),
    CONSTRAINT `fk_stocktake_line_batch`
        FOREIGN KEY (`batch_id`) REFERENCES `lab_inventory_batch` (`id`),
    CONSTRAINT `fk_stocktake_line_book_movement`
        FOREIGN KEY (`book_movement_id`) REFERENCES `lab_inventory_movement` (`id`),
    CONSTRAINT `ck_stocktake_line_book_quantity` CHECK (`book_quantity` >= 0),
    CONSTRAINT `ck_stocktake_line_actual_quantity` CHECK (
        `actual_quantity` IS NULL OR `actual_quantity` >= 0
    )
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COMMENT='Inventory stocktake line snapshots';

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_type`;

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_source`;

ALTER TABLE `lab_inventory_movement`
    DROP CONSTRAINT `ck_inventory_movement_quantities`;

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_type` CHECK (`movement_type` IN (
        'PROCUREMENT_RECEIPT_IN', 'ISSUE_OUT', 'RETURN_IN', 'LOSS_OUT', 'SCRAP_OUT',
        'ASSET_CONVERSION_OUT', 'STOCKTAKE_ADJUSTMENT'
    ));

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_source` CHECK (
        (`movement_type` = 'PROCUREMENT_RECEIPT_IN' AND `source_type` = 'RECEIPT_LINE')
        OR (`movement_type` = 'ISSUE_OUT' AND `source_type` = 'FULFILLMENT_LINE')
        OR (`movement_type` = 'RETURN_IN' AND `source_type` = 'RETURN_LINE')
        OR (`movement_type` IN ('LOSS_OUT', 'SCRAP_OUT') AND `source_type` = 'WRITE_OFF_COMMAND')
        OR (`movement_type` = 'ASSET_CONVERSION_OUT' AND `source_type` = 'ASSET_CONVERSION_COMMAND')
        OR (`movement_type` = 'STOCKTAKE_ADJUSTMENT' AND `source_type` = 'STOCKTAKE')
    );

ALTER TABLE `lab_inventory_movement`
    ADD CONSTRAINT `ck_inventory_movement_quantities` CHECK (
        `balance_before` >= 0 AND `balance_after` >= 0
        AND `balance_after` = `balance_before` + `quantity_delta`
        AND (
            (`movement_type` IN ('PROCUREMENT_RECEIPT_IN', 'RETURN_IN') AND `quantity_delta` > 0)
            OR (`movement_type` IN ('ISSUE_OUT', 'LOSS_OUT', 'SCRAP_OUT', 'ASSET_CONVERSION_OUT')
                AND `quantity_delta` < 0)
            OR (`movement_type` = 'STOCKTAKE_ADJUSTMENT' AND `quantity_delta` <> 0)
        )
    );
