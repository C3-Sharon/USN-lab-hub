-- A single issue line may be fulfilled from multiple batches, producing one
-- fulfillment line per reservation allocation. The previous unique key on
-- (fulfillment_id, request_line_id) rejected that legal case.
-- The fulfillment_id foreign key depends on the old unique key's leftmost
-- column, so it is dropped first and restored after the new key is in place.
ALTER TABLE `lab_inventory_fulfillment_line`
    DROP CONSTRAINT `fk_inventory_fulfillment_line_fulfillment`;

ALTER TABLE `lab_inventory_fulfillment_line`
    DROP INDEX `uk_inventory_fulfillment_line`;

ALTER TABLE `lab_inventory_fulfillment_line`
    ADD UNIQUE KEY `uk_inventory_fulfillment_line_allocation`
        (`fulfillment_id`, `reservation_allocation_id`);

ALTER TABLE `lab_inventory_fulfillment_line`
    ADD CONSTRAINT `fk_inventory_fulfillment_line_fulfillment`
        FOREIGN KEY (`fulfillment_id`) REFERENCES `lab_inventory_fulfillment` (`id`);
