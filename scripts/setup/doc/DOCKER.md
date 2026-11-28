# Docker: serviços TCC

## Construir as imagens

Na pasta `tcc`, execute:

```bash
./api-authtest/scripts/setup/doc/build-images.sh
```

O script compila os sete projetos e cria imagens locais com a tag `local`.
Para usar outra tag, defina `IMAGE_TAG`, por exemplo `IMAGE_TAG=dev ./build-images.sh`.

## Subir os serviços

Cada arquivo Compose sobe o PostgreSQL, o Keycloak com o realm `authtest`, a
API de autenticação, a API segura e somente a API insegura indicada. Execute os
comandos na pasta `tcc`. Escolha apenas um Compose por vez, pois todos usam as
mesmas portas locais.

```bash
docker compose -f api-authtest/scripts/setup/doc/docker-compose-crapi.yml up -d
docker compose -f api-authtest/scripts/setup/doc/docker-compose-no-roles-api.yml up -d
docker compose -f api-authtest/scripts/setup/doc/docker-compose-no-roles-no-validation-api.yml up -d
docker compose -f api-authtest/scripts/setup/doc/docker-compose-no-validation-api.yml up -d
```

Os comandos são alternativas, não para executar em sequência. Antes de trocar
de API insegura, encerre a stack atual com o arquivo correspondente:

```bash
docker compose -f api-authtest/scripts/setup/doc/docker-compose-crapi.yml down
```

| Serviço | Porta local |
|---|---:|
| crapi | 8070 |
| no-roles-api | 8071 |
| no-roles-no-validation-api | 8072 |
| no-validation-api | 8073 |
| secure-api | 8091 |
| auth-api | 8092 |

As quatro APIs inseguras publicam o mesmo `GET /veiculo/{placa}` e consultam a
tabela `veiculo`. `crapi` não exige autenticação; `no-roles-api` exige
JWT e valida `user_id`, tabela e ID do recurso em `resource_permissions`, mas
não função nem roles; `no-roles-no-validation-api` valida apenas o JWT;
`no-validation-api` valida JWT e a role `veiculo.get` e verifica se o usuário
tem uma permissão `READ`, ignorando tabela e ID do recurso. Use as portas listadas acima.

Substitua `docker-compose-crapi.yml` pelo arquivo usado para remover a stack
correspondente. Os serviços ficam disponíveis nestas portas:

| Serviço | Porta local |
|---|---:|
| crapi | 8070 |
| no-roles-api | 8071 |
| no-roles-no-validation-api | 8072 |
| no-validation-api | 8073 |
| Keycloak | 8080 |
| secure-api | 8091 |
| auth-api | 8092 |

As quatro APIs inseguras publicam o mesmo `GET /veiculo/{placa}` e consultam a
tabela `veiculo`. `crapi` não exige autenticação; `no-roles-api` exige
JWT e valida `user_id`, tabela e ID do recurso em `resource_permissions`, mas
não função nem roles; `no-roles-no-validation-api` valida apenas o JWT;
`no-validation-api` valida JWT e a role `veiculo.get` e verifica se o usuário
tem uma permissão `READ`, ignorando tabela e ID do recurso. A API de autenticação está disponível em
`http://localhost:8092/auth/login`.
