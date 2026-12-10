-- A single issue line may be fulfilled from multiple batches, producing one
-- fulfillment line per reservation allocation. The previous unique key on
-- (fulfillment_id, request_line_id) rejected that legal case.
ALTER TABLE `lab_inventory_fulfillment_line`
    DROP INDEX `uk_inventory_fulfillment_line`;

ALTER TABLE `lab_inventory_fulfillment_line`
    ADD UNIQUE KEY `uk_inventory_fulfillment_line_allocation`
        (`fulfillment_id`, `reservation_allocation_id`);
