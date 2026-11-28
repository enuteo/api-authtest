CREATE TABLE IF NOT EXISTS app_users (
    id BIGINT PRIMARY KEY,
    username VARCHAR(255) NOT NULL UNIQUE
);

INSERT INTO app_users (id, username)
VALUES
    (1, :'ana_username'),
    (2, :'bernardo_username'),
    (3, :'clarice_username'),
    (4, :'davi_username'),
    (5, :'ester_username'),
    (6, :'gabriel_username')
ON CONFLICT (id) DO UPDATE SET username = EXCLUDED.username;

DROP TABLE IF EXISTS user_hierarchy;

CREATE TABLE IF NOT EXISTS veiculo (
    id BIGINT PRIMARY KEY,
    placa VARCHAR(16) NOT NULL UNIQUE,
    modelo VARCHAR(255) NOT NULL,
    cor VARCHAR(100) NOT NULL
);

DROP TABLE IF EXISTS base_objects;

INSERT INTO veiculo (id, placa, modelo, cor)
VALUES
    (1, 'ABC1D23', 'Fiat Uno', 'Branco'),
    (2, 'XYZ9B87', 'Volkswagen Gol', 'Prata'),
    (3, 'DEF3G45', 'Toyota Corolla', 'Preto'),
    (4, 'JKL7M89', 'Honda Civic', 'Cinza'),
    (5, 'PQR2S34', 'Hyundai HB20', 'Azul'),
    (6, 'TUV5W67', 'Chevrolet Onix', 'Vermelho'),
    (7, 'HJK8L90', 'Renault Kwid', 'Branco')
ON CONFLICT (id) DO UPDATE
SET placa = EXCLUDED.placa,
    modelo = EXCLUDED.modelo,
    cor = EXCLUDED.cor;

CREATE TABLE IF NOT EXISTS resource_permissions (
    table_name VARCHAR(255) NOT NULL,
    resource_id BIGINT NOT NULL,
    permission VARCHAR(32) NOT NULL,
    user_id BIGINT NOT NULL REFERENCES app_users(id) ON DELETE CASCADE,
    PRIMARY KEY (table_name, resource_id, permission, user_id)
);

DELETE FROM resource_permissions WHERE table_name = 'veiculo';

INSERT INTO resource_permissions (table_name, resource_id, permission, user_id)
VALUES
    ('veiculo', 1, 'READ', 1),
    ('veiculo', 1, 'READ', 3),
    ('veiculo', 2, 'READ', 1),
    ('veiculo', 2, 'READ', 3),
    ('veiculo', 3, 'READ', 1),
    ('veiculo', 3, 'READ', 3),
    ('veiculo', 4, 'READ', 3),
    ('veiculo', 4, 'READ', 4),
    ('veiculo', 4, 'READ', 6),
    ('veiculo', 5, 'READ', 3),
    ('veiculo', 5, 'READ', 4),
    ('veiculo', 6, 'READ', 3),
    ('veiculo', 6, 'READ', 5),
    ('veiculo', 7, 'READ', 3),
    ('veiculo', 7, 'READ', 5);
