CREATE TABLE IF NOT EXISTS app_users (
    id BIGINT PRIMARY KEY,
    username VARCHAR(255) NOT NULL UNIQUE
);

CREATE TABLE IF NOT EXISTS user_hierarchy (
    user_id BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    manager_id BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (user_id, manager_id),
    CHECK (user_id <> manager_id)
);

INSERT INTO app_users (id, username)
VALUES
    (1, :'user_username'),
    (2, :'admin_username'),
    (3, :'notuser_username')
ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username;

INSERT INTO user_hierarchy (user_id, manager_id)
VALUES
    (1, 2),
    (2, 3)
ON CONFLICT (user_id, manager_id) DO NOTHING;

CREATE TABLE IF NOT EXISTS base_objects (
    id BIGINT PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    owner_id BIGINT REFERENCES app_users(id)
);

ALTER TABLE base_objects
    ADD COLUMN IF NOT EXISTS owner_id BIGINT;

INSERT INTO base_objects (id, name, owner_id)
VALUES
    (1, 'First object', 1),
    (2, 'Second object', 2),
    (3, 'Third object', 3)
ON CONFLICT (id) DO UPDATE
SET owner_id = COALESCE(base_objects.owner_id, EXCLUDED.owner_id);

ALTER TABLE base_objects
    ALTER COLUMN owner_id SET NOT NULL;

DO $$
BEGIN
    IF NOT EXISTS (
        SELECT 1
        FROM pg_constraint
        WHERE conname = 'base_objects_owner_id_fkey'
          AND conrelid = 'base_objects'::regclass
    ) THEN
        ALTER TABLE base_objects
            ADD CONSTRAINT base_objects_owner_id_fkey
            FOREIGN KEY (owner_id) REFERENCES app_users(id);
    END IF;
END
$$;
