-- W51 BOM/fabrication real-MySQL fixture. Run against a freshly migrated
-- isolated schema. Seeds one ACTIVE component and two extra users:
-- member003 (project MEMBER) and outsider001 (no project membership).

INSERT INTO sys_user(
    id, username, member_id, password, identity_id, group_id, faculty_id, status
) VALUES
    (200, '项目成员', 'member003', '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO', 2, 2, 1, 1),
    (201, '外部用户', 'outsider001', '$2a$10$.D/2kDKLyVtgEABJGOO4dODj1TRUq9ZSwQ3jlAYSfbbwbR3FhLGLO', 2, 2, 1, 1);

INSERT INTO sys_user_role(user_id, role_id) VALUES
    (200, 2),
    (201, 2);

INSERT INTO lab_component_category(
    code, name, normalized_name, parent_scope_id, level, path, created_by, updated_by
) VALUES ('W51_TEST', 'W51 Test', 'W51 TEST', 0, 1, '/W51_TEST/', 1, 1);

INSERT INTO lab_component_manufacturer(
    code, name, normalized_name, created_by, updated_by
) VALUES ('W51_TEST_MFR', 'W51 Manufacturer', 'W51 MANUFACTURER', 1, 1);

SET @cat = (SELECT id FROM lab_component_category WHERE code = 'W51_TEST');
SET @mfr = (SELECT id FROM lab_component_manufacturer WHERE code = 'W51_TEST_MFR');

INSERT INTO lab_component(
    catalog_code, name, manufacturer_id, mpn, normalized_mpn, category_id,
    package_type, base_unit, status, created_by, updated_by
) VALUES ('CMP-W51', 'W51 Resistor', @mfr, 'W51-R', 'W51-R', @cat,
          '0603', 'PCS', 'ACTIVE', 1, 1);
