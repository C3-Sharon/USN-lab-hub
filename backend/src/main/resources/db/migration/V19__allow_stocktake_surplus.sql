ALTER TABLE `lab_inventory_batch`
    DROP CONSTRAINT `ck_inventory_batch_quantities`;

ALTER TABLE `lab_inventory_batch`
    ADD CONSTRAINT `ck_inventory_batch_quantities` CHECK (
        `initial_quantity` > 0 AND `current_quantity` >= 0
        AND `reserved_quantity` >= 0
        AND `current_quantity` >= `reserved_quantity`
    );
