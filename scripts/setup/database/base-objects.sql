CREATE TABLE IF NOT EXISTS app_users (
    id BIGINT PRIMARY KEY,
    username VARCHAR(255) NOT NULL UNIQUE
);

INSERT INTO app_users (id, username)
VALUES
    (1, :'user_username'),
    (2, :'admin_username'),
    (3, :'notuser_username')
ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username;

DROP TABLE IF EXISTS user_hierarchy;

CREATE TABLE IF NOT EXISTS base_objects (
    id BIGINT PRIMARY KEY,
    name VARCHAR(255) NOT NULL
);

ALTER TABLE base_objects
    DROP COLUMN IF EXISTS owner_id;

INSERT INTO base_objects (id, name)
VALUES
    (1, 'First object'),
    (2, 'Second object'),
    (3, 'Third object')
ON CONFLICT (id) DO UPDATE
SET name = EXCLUDED.name;

CREATE TABLE IF NOT EXISTS resource_permissions (
    table_name VARCHAR(255) NOT NULL,
    resource_id BIGINT NOT NULL,
    permission VARCHAR(32) NOT NULL,
    user_id BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (table_name, resource_id, permission, user_id)
);

INSERT INTO resource_permissions (table_name, resource_id, permission, user_id)
VALUES
    ('base_objects', 1, 'READ', 1),
    ('base_objects', 1, 'READ', 2),
    ('base_objects', 2, 'READ', 2)
ON CONFLICT (table_name, resource_id, permission, user_id) DO NOTHING;
