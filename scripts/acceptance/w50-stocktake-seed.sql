-- W50 stocktake real-MySQL fixture. Run against the isolated schema.
-- Creates two keepers, one member, and one component with three batches
-- (A/B/C, 10 each) where batch A has an ACTIVE reservation of 3.

INSERT INTO sys_user(
    id, username, member_id, password, identity_id, group_id, faculty_id, status
) VALUES
    (100, '甲库管', 'keeper001', '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO', 1, 1, 1, 1),
    (101, '乙库管', 'keeper002', '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO', 1, 1, 1, 1),
    (102, '丁成员', 'member003', '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO', 2, 2, 1, 1);

INSERT INTO sys_user_role(user_id, role_id) VALUES
    (100, 4), (101, 4), (102, 2);

INSERT INTO lab_component_category(
    code, name, normalized_name, parent_scope_id, level, path, created_by, updated_by
) VALUES ('STK_MULTI', '多批盘点测试', '多批盘点测试', 0, 1, '/STK_MULTI/', 1, 1);

INSERT INTO lab_component_manufacturer(code, name, normalized_name, created_by, updated_by)
VALUES ('STK_MULTI_MFR', '多批制造商', '多批制造商', 1, 1);

SET @cat = (SELECT id FROM lab_component_category WHERE code = 'STK_MULTI');
SET @mfr = (SELECT id FROM lab_component_manufacturer WHERE code = 'STK_MULTI_MFR');

INSERT INTO lab_component(
    catalog_code, name, manufacturer_id, mpn, normalized_mpn, category_id,
    package_type, base_unit, status, created_by, updated_by
) VALUES ('STK-MULTI', '多批盘点电阻', @mfr, 'STK-MULTI-R', 'STK-MULTI-R', @cat,
          '0603', 'PCS', 'ACTIVE', 1, 1);

SET @comp = (SELECT id FROM lab_component WHERE catalog_code = 'STK-MULTI');

INSERT INTO lab_component_inventory_balance(
    component_id, on_hand_quantity, reserved_quantity, unit, version, update_time
) VALUES (@comp, 30.000, 3.000, 'PCS', 1, CURRENT_TIMESTAMP);

INSERT INTO lab_procurement_order(
    purchase_no, title, requester_id, requester_name, currency,
    item_subtotal, shipping_amount, discount_amount, payable_amount,
    status, approval_required, approval_policy_version, created_by, updated_by
) VALUES ('PUR-STK-MULTI', '多批库存事实', 1, 'system', 'CNY',
          30.00, 0.00, 0.00, 30.00, 'RECEIVED', 0, 1, 1, 1);

SET @order = (SELECT id FROM lab_procurement_order WHERE purchase_no = 'PUR-STK-MULTI');

INSERT INTO lab_procurement_order_line(
    order_id, line_no, component_id, component_name, unit,
    ordered_quantity, unit_price, line_subtotal, allocated_net_amount,
    effective_unit_cost, received_quantity, version
) VALUES (@order, 1, @comp, '多批盘点电阻', 'PCS',
          30.000, 1.0000, 30.00, 30.00, 1.0000, 30.000, 1);

SET @line = (SELECT id FROM lab_procurement_order_line WHERE order_id = @order);

INSERT INTO lab_procurement_receipt(
    receipt_no, order_id, status, received_at, receiver_id, receiver_name,
    confirmed_at, version, created_by, updated_by, active_draft_slot
) VALUES
    ('REC-STK-MULTI-0', @order, 'CONFIRMED', CURRENT_TIMESTAMP, 1, 'system', CURRENT_TIMESTAMP, 1, 1, 1, NULL),
    ('REC-STK-MULTI-1', @order, 'CONFIRMED', CURRENT_TIMESTAMP, 1, 'system', CURRENT_TIMESTAMP, 1, 1, 1, NULL),
    ('REC-STK-MULTI-2', @order, 'CONFIRMED', CURRENT_TIMESTAMP, 1, 'system', CURRENT_TIMESTAMP, 1, 1, 1, NULL);

INSERT INTO lab_procurement_receipt_line(receipt_id, order_line_id, component_id, quantity, unit, version)
SELECT r.id, @line, @comp, 10.000, 'PCS', 1
FROM lab_procurement_receipt r
WHERE r.receipt_no IN ('REC-STK-MULTI-0', 'REC-STK-MULTI-1', 'REC-STK-MULTI-2');

INSERT INTO lab_inventory_batch(
    batch_no, component_id, source_receipt_line_id,
    initial_quantity, current_quantity, reserved_quantity, unit, unit_cost, status, created_by
)
SELECT CONCAT('BAT-STK-MULTI-', RIGHT(r.receipt_no, 1)), @comp, rl.id,
       10.000, 10.000, 0.000, 'PCS', 1.0000, 'AVAILABLE', 1
FROM lab_procurement_receipt r
JOIN lab_procurement_receipt_line rl ON rl.receipt_id = r.id
WHERE r.receipt_no IN ('REC-STK-MULTI-0', 'REC-STK-MULTI-1', 'REC-STK-MULTI-2')
ORDER BY r.receipt_no;

SET @batchA = (SELECT id FROM lab_inventory_batch WHERE batch_no = 'BAT-STK-MULTI-0');

UPDATE lab_inventory_batch SET reserved_quantity = 3.000 WHERE id = @batchA;

INSERT INTO lab_inventory_movement(
    movement_no, movement_type, component_id, batch_id, source_type, source_id,
    quantity_delta, balance_before, balance_after, unit, unit_cost,
    operator_id, occurred_at, request_id
)
SELECT CONCAT('MOV-IN-', b.batch_no), 'PROCUREMENT_RECEIPT_IN', @comp, b.id,
       'RECEIPT_LINE', b.source_receipt_line_id,
       10.000,
       10.000 * (ROW_NUMBER() OVER (ORDER BY b.batch_no) - 1),
       10.000 * ROW_NUMBER() OVER (ORDER BY b.batch_no),
       'PCS', 1.0000, 1, CURRENT_TIMESTAMP, CONCAT('MOV-IN-', b.batch_no)
FROM lab_inventory_batch b
WHERE b.batch_no IN ('BAT-STK-MULTI-0', 'BAT-STK-MULTI-1', 'BAT-STK-MULTI-2')
ORDER BY b.batch_no;

INSERT INTO lab_inventory_issue_request(
    request_no, title, purpose, requester_id, requester_name, project_id, project_name,
    status, approval_required, policy_version, version, created_by, updated_by
) VALUES ('ISS-STK-MULTI', '盘点预占测试', '盘点预占测试', 102, '丁成员', NULL, NULL,
          'APPROVED', 0, 1, 1, 102, 102);

SET @req = (SELECT id FROM lab_inventory_issue_request WHERE request_no = 'ISS-STK-MULTI');

INSERT INTO lab_inventory_issue_line(
    request_id, line_no, component_id, component_name, manufacturer_name, mpn, unit,
    requested_quantity, reserved_quantity, issued_quantity, returned_quantity, version
) VALUES (@req, 1, @comp, '多批盘点电阻', '多批制造商', 'STK-MULTI-R', 'PCS',
          3.000, 3.000, 0.000, 0.000, 1);

SET @reqline = (SELECT id FROM lab_inventory_issue_line WHERE request_id = @req);

INSERT INTO lab_inventory_reservation(
    reservation_no, request_id, request_line_id, component_id, quantity, status, expires_at, version
) VALUES ('RES-STK-MULTI', @req, @reqline, @comp, 3.000, 'ACTIVE',
          DATE_ADD(CURRENT_TIMESTAMP, INTERVAL 30 DAY), 1);

SET @res = (SELECT id FROM lab_inventory_reservation WHERE reservation_no = 'RES-STK-MULTI');

INSERT INTO lab_inventory_reservation_allocation(
    reservation_id, batch_id, quantity, unit_cost_snapshot, version
) VALUES (@res, @batchA, 3.000, 1.0000, 1);
