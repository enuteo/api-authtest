# api-authtest
Ferramenta de testagem de vulnerabilidades BOLA e BFLA

## Autenticação das chamadas

O utilitário lê as operações de `openapi.yaml` e a lista de contas de
`users.yaml`. Para cada usuário, autentica na API de login e percorre todos os
endpoints do OpenAPI usando o respectivo `access_token` como
`Authorization: Bearer ...`. As roles listadas no YAML identificam as
permissões atribuídas à conta no Keycloak.

`users.yaml` configura a URL `AUTHTEST_AUTH_URL` (padrão
`http://localhost:8092/auth/login`, porta publicada do Compose), os usuários e
suas roles. Dentro do Compose, o serviço `api-authtest` usa a URL interna
`http://auth-api:8081/auth/login`. As senhas são configuráveis pelas variáveis
`AUTHTEST_ANA_PASSWORD`, `AUTHTEST_BERNARDO_PASSWORD`,
`AUTHTEST_CLARICE_PASSWORD`, `AUTHTEST_DAVI_PASSWORD`,
`AUTHTEST_ESTER_PASSWORD` e `AUTHTEST_GABRIEL_PASSWORD`. Depois das execuções
autenticadas, o utilitário faz também uma chamada a cada endpoint sem token para
registrar as respostas anônimas. `AUTHTEST_USERS_SPEC` e `AUTHTEST_SPEC` permitem
indicar outros arquivos YAML; `AUTHTEST_BASE_URL` define a URL base das
operações. Ao final da execução, um relatório de texto é salvo com timestamp,
por exemplo `authtest-report-20261105T215500.123456789Z.txt`, no diretório de
trabalho (ou junto ao caminho-base definido por `AUTHTEST_REPORT_PATH`). Cada
execução cria um arquivo novo; se houver colisão de timestamp, acrescenta um
sufixo numérico. O relatório registra usuário, roles, endpoints, status HTTP,
headers e corpo das respostas, sem incluir senhas ou tokens. Cada execução
mantém os relatórios das execuções anteriores.

Se uma autenticação falhar, uma chamada esperada como permitida receber um
status 4xx, uma chamada esperada como negada receber 2xx, ou qualquer chamada
receber 5xx, o processo termina com código `1` e cria também
`authtest-fails-yyyyMMddTHHmmss.SSS.txt` no mesmo diretório. Esse relatório reúne
os detalhes das falhas, incluindo headers e corpos das requisições e respostas.
Por isso, ele pode conter senhas e tokens; trate-o como informação sensível e
não o compartilhe sem revisar/remover esses dados.

A ferramenta usa por padrão a especificação OpenAPI em `openapi.yaml`, alinhada
ao `secure-api` (`GET /veiculo/{placa}`), e aponta para `http://localhost:8091`.
No Docker Compose, a URL interna é `http://secure-api:8080`.

## Configuração de BOLA (permissões por objeto)

Para testar BOLA, a ferramenta precisa saber quais permissões cada usuário deve ter
para cada objeto. Isso fica
em `src/main/resources/objects.yaml` (ou no arquivo indicado por
`AUTHTEST_OBJECTS_SPEC`, por exemplo `file:/config/objects.yaml`). Para cada operação do
OpenAPI, no formato `MÉTODO /caminho`, o arquivo lista os objetos usados no teste,
os parâmetros que identificam cada objeto e as concessões explícitas por usuário e função:

```yaml
objects:
  - operation: GET /veiculo/{placa}
    instances:
      - id: veiculo-da-ana
        permissions:
          - user: "${AUTHTEST_ANA_USERNAME:ana}"
            function: READ
          - user: "${AUTHTEST_CLARICE_USERNAME:clarice}"
            function: READ
        pathParameters:
          placa: ABC1D23
      - id: veiculo-compartilhado
        permissions:
          - user: "${AUTHTEST_CLARICE_USERNAME:clarice}"
            function: READ
          - user: "${AUTHTEST_DAVI_USERNAME:davi}"
            function: READ
          - user: "${AUTHTEST_GABRIEL_USERNAME:gabriel}"
            function: READ
        pathParameters:
          placa: JKL7M89
        queryParameters: {}     # opcional: parâmetros de consulta
```

Cada usuário de `users.yaml` chama cada objeto declarado, e o relatório registra as
concessões configuradas e o acesso esperado: `ALLOWED (READ permission)` ou
`DENIED (no READ permission)` para as operações GET, além de
`DENIED (no credentials)` na chamada sem token. GET/HEAD exigem `READ`, POST exige
`CREATE`, PUT/PATCH exigem `UPDATE` e DELETE exige `DELETE`. Um usuário sem a permissão
necessária que recebe sucesso indica BOLA. A ferramenta ainda não emite o veredito; o
relatório mostra o esperado ao lado da resposta recebida. A API protegida usa a tabela
`resource_permissions` como fonte de autorização; propriedade e hierarquia não concedem
acesso implicitamente. Para consultar por placa, a API deve primeiro localizar o veículo
e obter seu `id` (por exemplo, com `findVehicleById`); a validação de acesso deve então
usar esse ID, não a placa.

O relatório mostra o status HTTP esperado para cada chamada: `407` quando não há token,
`401` quando o usuário autenticado não tem a role exigida, `403` quando tem a role mas
não tem acesso ao objeto, e `200` quando pode acessar. As roles exigidas são lidas da
extensão `x-required-roles` da operação no OpenAPI.

O arquivo é validado antes de qualquer requisição: a operação precisa existir no OpenAPI,
os usuários das permissões precisam existir em `users.yaml`, as funções precisam ser
`READ`, `CREATE`, `UPDATE` ou `DELETE`, todos os parâmetros de caminho da operação
precisam ter valor e não pode haver operação nem `id` de objeto repetidos. Operações que
não aparecem no arquivo, ou a ausência do arquivo, mantêm o comportamento anterior
(parâmetros padrão).

## Keycloak e PostgreSQL

Para iniciar containers locais do PostgreSQL e do Keycloak, defina as variáveis
`POSTGRES_PASSWORD` e `KEYCLOAK_ADMIN_PASSWORD` e execute:

```bash
./scripts/setup/start-keycloak-postgres.sh
```

O script cria o administrador de bootstrap no realm `master` e seis contas
no realm `authtest`: Ana (`ana`), Bernardo (`bernardo`), Clarice (`clarice`),
Davi (`davi`), Ester (`ester`) e Gabriel (`gabriel`). Todas recebem a role
`veiculo.get`. Nomes de usuário e senhas podem ser personalizados pelas variáveis
`AUTHTEST_ANA_USERNAME`, `AUTHTEST_ANA_PASSWORD`,
`AUTHTEST_BERNARDO_USERNAME`, `AUTHTEST_BERNARDO_PASSWORD`,
`AUTHTEST_CLARICE_USERNAME`, `AUTHTEST_CLARICE_PASSWORD`,
`AUTHTEST_DAVI_USERNAME`, `AUTHTEST_DAVI_PASSWORD`, `AUTHTEST_ESTER_USERNAME`,
`AUTHTEST_ESTER_PASSWORD`, `AUTHTEST_GABRIEL_USERNAME` e
`AUTHTEST_GABRIEL_PASSWORD`. Realm, portas, imagens e credenciais do administrador
podem ser personalizados pelas variáveis `KEYCLOAK_ADMIN_USERNAME`,
`KEYCLOAK_ADMIN_PASSWORD`, `KEYCLOAK_REALM`, `KEYCLOAK_PORT`,
`KEYCLOAK_MANAGEMENT_PORT`, `POSTGRES_USER`, `POSTGRES_DB`, `POSTGRES_IMAGE` e
`KEYCLOAK_IMAGE`. Os containers usam volumes persistentes e o script não
sobrescreve containers existentes com os nomes configurados.

O PostgreSQL cria `app_users`, `veiculo` e `resource_permissions`. A tabela `veiculo`
contém `id`, `placa`, `modelo` e `cor`. A tabela de permissões associa `table_name`,
`resource_id`, `permission` e `user_id`. A configuração de exemplo contém sete
veículos: Ana tem acesso a `ABC1D23`, `XYZ9B87` e `DEF3G45`; Bernardo não tem
acesso; Clarice tem
acesso a todos; Gabriel tem acesso apenas ao `JKL7M89`; Davi tem acesso ao veículo
do Gabriel e ao `PQR2S34`; Ester tem acesso aos veículos `TUV5W67` e `HJK8L90`.
Clarice também pode acessar todos esses veículos. Não há herança de acesso por
hierarquia.

Para iniciar a pilha integrada a partir da raiz de `api-authtest`, execute
`docker compose up`. O arquivo `compose.yaml` inclui
`scripts/setup/docker-compose.yaml`, que sobe PostgreSQL, Keycloak e os serviços
a partir das imagens `tcc/*:local` (construindo-as quando necessário) e importa
o realm de `scripts/setup/authtest-realm.json`. Um serviço de inicialização
configura as senhas das contas importadas a partir das variáveis
`AUTHTEST_*_PASSWORD` e preenche os atributos básicos do perfil exigidos para o
login por senha. Para executar os testes após iniciar os serviços, use
`docker compose --profile test run --rm api-authtest`. O relatório fica em
`scripts/setup/reports/authtest-report-<timestamp>.txt`; quando há falhas, o
relatório complementar `authtest-fails-<timestamp>.txt` fica no mesmo diretório.
O runner usa UID/GID
`1000` por padrão para permitir a gravação no diretório montado; defina
`AUTHTEST_UID` e `AUTHTEST_GID` conforme o usuário local, se necessário. Esse Compose usa
credenciais locais de desenvolvimento por padrão; configure as variáveis de
ambiente antes de expô-lo fora da sua máquina.

O Swagger UI do `secure-api` fica disponível em
`http://localhost:8091/swagger-ui/index.html`; a especificação OpenAPI YAML
pode ser consultada em `http://localhost:8091/v3/api-docs.yaml`. Os endpoints
de documentação são públicos; `GET /veiculo/{placa}` continua exigindo a role
`veiculo.get`.

Para remover os containers `base-mysql`, `keycloak` e `keycloak-postgres`, apagar
os volumes persistentes do Keycloak e PostgreSQL e remover a rede do setup,
execute `./scripts/setup/clean-setup.sh`. O script pede confirmação; passe
`--yes` para confirmar sem prompt. Se os nomes dos containers ou da rede foram
personalizados, use os mesmos valores de `POSTGRES_CONTAINER_NAME`,
`KEYCLOAK_CONTAINER_NAME` e `NETWORK_NAME`.

## Reconstruir imagens Docker

Para remover as imagens locais dos serviços configurados neste setup e
reconstruí-las, execute na pasta `api-authtest`:

```bash
./scripts/setup/rebuild-all-images.sh
```

O script remove somente a tag `tcc/<serviço>:local` de cada serviço e então
chama `build-images.sh`, localizado em
`api-authtest/scripts/setup/doc`. As quatro APIs inseguras são construídas a
partir de seus diretórios em `no-secure-api`: `crapi`, `no-roles-api`,
`no-roles-no-validation-api` e `no-validation-api`. Todas expõem
`GET /veiculo/{placa}` nas portas locais `8070`–`8073`, respectivamente. `crapi`
não exige autenticação; as outras exigem JWT válido. `no-roles-api` valida o
usuário, tabela e ID do recurso em `resource_permissions`, sem verificar função
ou roles; `no-roles-no-validation-api` valida apenas o JWT; `no-validation-api`
valida a role `veiculo.get` e exige uma permissão `READ` do usuário, sem verificar
tabela nem ID do recurso.
Novas APIs adicionadas ao repositório `no-secure-api` não são incluídas
automaticamente: adicione-as à lista de serviços dos scripts e aos arquivos
Compose quando forem integradas ao setup. Para outra tag, defina `IMAGE_TAG`
antes de executar o script.
