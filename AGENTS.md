# AGENTS.md — Instruções Obrigatórias do Projeto (57 Brasil Autopeças)

Leia este arquivo integralmente antes de analisar, planejar ou alterar qualquer arquivo do repositório. Em caso de divergência entre documentos em `docs/` e o código/testes atuais (ex.: referências antigas a .NET/EF), **o código e os testes atuais prevalecem**.

---

## 1. Produto e Regras de Negócio Inegociáveis

- **Modelo de operação**: Plataforma de catálogo automotivo sem estoque próprio, com consulta manual a fornecedores. A confirmação do fornecedor (`SupplierStatus`: `Pending`, `Confirmed`, `Unavailable`, controlada por `SupplierConfirmationPolicy`) é independente do pagamento (`PaymentStatus`) e não garante disponibilidade futura.
- **Publicação comercial e catálogo real**: O catálogo real já está em aplicação ativa (`backend/api/src/main/resources/catalog-products.json` / `catalog-drafts.json` e cadastro administrativo). Nunca publicar preços, estoque, ofertas ou compatibilidades sem fonte verificada. `ProductPublicationPolicy.canPublish` exige: preço > 0 válido, marca diferente de `marca-a-confirmar`, `priceSourceReference` (5–200 chars), `compatibilitySourceReference` quando houver famílias/aplicações de veículo, e peso/dimensões positivos.
- **Vitrine de demonstração**: Dados e imagens em `apps/storefront/src/lib/demo-catalog.ts` e `public/demo-products/` são apenas ilustrativos, **não** representam ofertas reais e não devem ser misturados ao catálogo comercial real.
- **Checkout fechado**: Não habilitar checkout comercial até que pedido, reserva, frete e pagamento estejam integrados e testados ponta a ponta. `POST /api/v1/orders` está restrito ao ambiente `Testing`.
- **Integridade de preços e estoque**: Preços são sempre recalculados/conferidos no servidor. Adicionar ao carrinho não reserva estoque; alterações de preço exigem revisão explícita (`needsReview`).

---

## 2. Stack, Arquitetura e System Design

### Topologia e Balanceamento de Carga
`Navegador -> Caddy (:3000 dev / :80,:443 TLS prod/VPS) -> Storefront (storefront + storefront-2) | API (api-1 + api-2) -> PostgreSQL 17 (db primário + db-replica física) | Redis 7 | RabbitMQ 4 -> Worker`

- **Load Balancer (Caddy 2)**:
  - **API (`api-1` e `api-2`)**: duas instâncias idênticas (clonadas) atrás do Caddy com `lb_policy round_robin`, health check ativo em `/health/ready` (`health_interval` 2s dev / 10s prod, `health_timeout` 2s, `fail_duration` 3s dev / 30s prod).
  - **Storefront (`storefront` e `storefront-2`)**: em `compose.production.yaml` e `compose.vps.yaml`, duas instâncias atrás do Caddy com `lb_policy round_robin` e health check em `/robots.txt`.
  - **Listener interno (`:8080` em prod/VPS)**: usado pelo SSR do Next.js (`API_INTERNAL_URL=http://proxy:8080`); injeta `X-Brasil57-Internal` para rate limit interno. No listener público (`{$SITE_DOMAIN}`), o Caddy remove `X-Brasil57-Internal` (`header_up -X-Brasil57-Internal`) para impedir spoofing externo.
  - **Stateless API**: Como há múltiplas instâncias (`api-1`, `api-2`), **nenhum estado de sessão ou autenticação pode ficar apenas em memória local**; sessões ficam no Redis 7 (Spring Session).

### Frontend (`apps/storefront`)
- **Stack**: Next.js 16 (App Router, `output: "standalone"`), React 19, TypeScript 5.7, Tailwind CSS v4 (`@tailwindcss/postcss`), `lucide-react`, `@fontsource-variable/manrope`.
- **Proxy interno**: `src/proxy.ts` reescreve `/api/:path*` para `API_INTERNAL_URL` (default `http://127.0.0.1:5250` local; `http://proxy` no dev Compose; `http://proxy:8080` em prod/VPS).
- **Organização**: `src/app/` (rotas SSR/client), `src/components/` (`account`, `catalog`, `layout`, `ui`), `src/lib/` (`catalog.ts`, `demo-catalog.ts`), `src/styles/`.
- **Regra de UI**: Em criação, revisão ou refatoração relevante do frontend, aplicar as skills `frontend-design`, `web-design-guidelines` e `vercel-react-best-practices` (se indisponível, registrar a limitação e aplicar os princípios equivalentes sem alegar uso da skill).

### Backend (`backend/` — Maven Multi-Módulo, Java 21 + Spring Boot 3.4.5)
- Virtual Threads habilitadas (`spring.threads.virtual.enabled: true`), `open-in-view: false`, `ddl-auto: none`.
- **`domain`**: Entidades JPA (`Product`, `Category`, `Brand`, `PartType`, `VehicleMake/Model/Version`, `ProductApplication`, `InventoryItem`, `Cart`, `CartItem`, `CartOperation`, `Order`, `OrderItem`, `Payment`, `PaymentEvent`, `PaymentNotification`, `StoreUser/Role/UserRole/UserToken`, `CustomerAddress`, `AuditLog`, `DailyVisit`, `SupplierConfirmationEvent`, `*PurchaseRequest`) e políticas puras (`ProductPublicationPolicy`, `SupplierConfirmationPolicy`, `CartQuantityPolicy`).
- **`application`**: Portas/contratos (`ShippingProvider`, `PaymentProvider`, `PaymentGateway`).
- **`infrastructure`**: Spring Data JPA / Hibernate 6, Flyway (`V1__baseline.sql`), roteamento primário/réplica (`CatalogReadRouter`, `CatalogRoutingDataSource`, `CatalogReplicaBackoff`), serviços transacionais (`OrderReservationService`, `CustomerOrderService`, `PaymentService`), provedores (`MelhorEnvioShippingProvider`, `MercadoPagoPaymentProvider`, `AbacatePayPaymentGateway`, `StripePaymentGateway`, `UnconfiguredPaymentGateway`), segurança (`AspNetIdentityPasswordEncoder`, `TotpService`), mensageria (`PaymentNotificationQueue`).
- **`api`**: Controllers REST (`/api/v1/**`, `/health/**`), Spring Security + Spring Session (Redis), Bucket4j `8.10.1`, Springdoc OpenAPI `2.8.6` (desabilitado por padrão), `BootstrapAdmin` e seeds.
- **`worker`**: `PaymentNotificationWorker` (ativo somente com `brasil57.payment.enable-webhook=true`), consome fila RabbitMQ com fallback para polling no inbox PostgreSQL (`PaymentNotifications`).

### Dados, Replicação, Cache, Mensageria e Carga
- **PostgreSQL 17 (Primário `db` + Réplica Física `db-replica`)**:
  - Replicação streaming WAL (`wal_level=replica`, `max_wal_senders=5` no primário; `pg_is_in_recovery()` na réplica via `infrastructure/postgres/01-replication.sh` e `replica.sh`).
  - O **primário (`db`)** é a fonte de verdade para todas as escritas, transações, preços, estoque, compatibilidade, carrinho, pedidos, pagamentos, usuários e migrations (`migrate --migrate` roda antes das APIs).
  - A **réplica (`db-replica`)** atende apenas leituras elegíveis de descoberta do catálogo sem dados comerciais ou filtro de veículo, roteadas por `CatalogReadRouter` + `CatalogRoutingDataSource`.
  - Se o lag de replay exceder `catalog.replica-max-lag-seconds` (default `30s`) ou houver falha, `CatalogReplicaBackoff` aciona fallback automático e transparente para o primário.
- **Redis 7**: Sessões Spring Session compartilhadas entre `api-1` e `api-2` + cache de categorias e marcas (`CatalogTaxonomyCache`, TTL 60s, degradação graciosa para o banco).
- **RabbitMQ 4**: Transporta apenas IDs de notificação; a tabela `PaymentNotifications` no PostgreSQL é a fonte de verdade.
- **Carga**: Scripts k6 em `backend/tests/load/` (`catalog.js`, `capacity.js`).

### Armadilhas e Convenções Críticas de Implementação
- **Schema e Flyway**: `ddl-auto: none`, `PhysicalNamingStrategyStandardImpl` e `globally_quoted_identifiers: true` (identificadores em PascalCase entre aspas duplas no PostgreSQL). **Nunca** edite `V1__baseline.sql`; crie migrations incrementais (`V2__...sql`) em `backend/infrastructure/src/main/resources/db/migration/` retrocompatíveis com `api-1`/`api-2`.
- **Configuração Spring (`application.yml`)**: O projeto usa variáveis no formato legado `__` (ex.: `ConnectionStrings__Default`, `Admin__OwnerEmail`, `ASPNETCORE_ENVIRONMENT`, `Payment__EnableWebhook`) e exclui auto-configurações padrão de Redis/RabbitMQ/Session/Mail (`AppInfraConfig` e `InfrastructureConfig` assumem o wiring). Não introduza `SPRING_DATASOURCE_URL` nem reative auto-configs sem revisar os beans.
- **Fronteira Frontend/API**: O browser chama sempre `/api/...` (reescrito por `apps/storefront/src/proxy.ts` para `API_INTERNAL_URL`). Nunca exponha `INTERNAL_API_TOKEN` ou segredos em variáveis `NEXT_PUBLIC_*`.

---

## 3. Fluxos da Aplicação e Conta Administrativa

### Conta Administrativa (`BootstrapAdmin` + `AdminController`)
- **Conta única de proprietário**: Apenas o e-mail configurado em `Admin__OwnerEmail` (`AdminOwner`) com papel `Administrator` pode acessar `/api/v1/admin/**`. Não existe endpoint público para criar administradores.
- **Bootstrap inicial**: Na primeira execução de `migrate --migrate`, `BootstrapAdmin` cria a conta usando `BOOTSTRAP_ADMIN_EMAIL` (deve coincidir com `Admin__OwnerEmail`) e `BOOTSTRAP_ADMIN_PASSWORD` (mínimo 12 chars com `PasswordPolicy`). Migrações posteriores falham se `BOOTSTRAP_ADMIN_PASSWORD` continuar configurada após o admin existir — **remova ambas as variáveis após o primeiro bootstrap**.
- **Fluxo de Login e MFA TOTP**:
  1. `POST /api/v1/admin/session` valida `SameOriginHelper`, `AdminOwner`, papel `Administrator`, senha e lockout (`checkPasswordWithLockout`).
  2. Se `twoFactorEnabled == false`: gera chave TOTP (`ensureAuthenticatorKey`), cria sessão com flag `admin_setup` e retorna `{"setupRequired": true}`. O admin consulta `GET /api/v1/admin/mfa/setup` e confirma o código de 6 dígitos em `POST /api/v1/admin/mfa/setup`, que ativa o 2FA, gera 8 códigos de recuperação (`recoveryCodes`) e promove a sessão para `admin_mfa`.
  3. Se `twoFactorEnabled == true` e `code` não foi enviado: retorna `{"codeRequired": true}`.
  4. Com `code` válido (TOTP de 6 dígitos ou código de recuperação de uso único via `redeemRecoveryCode`): cria sessão completa `admin_mfa`. Em falha, incrementa tentativas (`recordAccessFailed`).
  5. **Exceção local**: `Admin__LocalWithoutMfa=true` dispensa MFA **exclusivamente** quando `ASPNETCORE_ENVIRONMENT=Development`.
- **Operações do Painel**: Dashboard/overview, listagem de contas, gestão de pedidos e histórico de confirmação de fornecedor (`/orders/{id}/supplier-confirmation`), solicitações de compra (`*-purchase-requests`), CRUD de categorias/marcas/produtos/imagens e ajustes de estoque (`/inventory/{productId}/adjustments`) — todos auditados em `AuditLog`.

### Fluxos do Cliente e Catálogo
- **Descoberta e Catálogo**: Busca, facetas e filtros no PostgreSQL (`/api/v1/catalog-items`, `/api/v1/part-types`, `/api/v1/vehicles`, `/api/v1/categories`, `/api/v1/brands`, `/api/v1/products`). Vitrine demo (`/demonstracao/[slug]`) separada do catálogo comercial.
- **Conta do Cliente**: Cadastro (`/api/v1/account/register`), login/logout (`/login`, `/logout`), perfil (`/me`), endereços (`/addresses/**`) e recuperação de senha (`/forgot-password`, `/reset-password`, dependente de SMTP configurado).
- **Carrinho, Frete e Solicitações**: Carrinho persistido no PostgreSQL para usuário autenticado (`/api/v1/cart/**`), recálculo de preços no servidor (`needsReview`), validação de origem e `Idempotency-Key` na adição. Cotação de frete via Melhor Envio (`/products/{id}/shipping-quote`, `/checkout/quote`) falha com `503` se não configurada. Solicitações de compra (`/purchase-requests`) para itens/tipos sob consulta.
- **Pedidos e Pagamentos (Checkout Fechado)**: `GET /api/v1/orders` lista pedidos da própria conta. `POST /api/v1/orders` só funciona em ambiente `Testing`. `OrderReservationService` e `PaymentNotificationWorker` (webhook + RabbitMQ + inbox PostgreSQL + consulta ativa ao provedor) existem como infraestrutura interna, sem checkout comercial habilitado.

---

## 4. Cibersegurança Avançada (Obrigatório em Todo Código Novo ou Alterado)

1. **Autenticação, Sessão e MFA**:
   - Sessões via cookie `HttpOnly`, `SameSite=Strict`, `Secure` fora de desenvolvimento, persistidas no Redis.
   - `SecurityStampValidationFilter` invalida sessões cujo `securityStamp` divergir do banco.
   - Senhas exigem mínimo de 12 caracteres com maiúscula, minúscula, dígito e símbolo (`PasswordPolicy`).
   - Rotas `/api/v1/admin/**` exigem autenticação + papel `Administrator` + `AdminOwner` + MFA TOTP (`admin_mfa`), exceto `Admin__LocalWithoutMfa=true` exclusivamente em `Development`.
   - Remover `BOOTSTRAP_ADMIN_EMAIL` e `BOOTSTRAP_ADMIN_PASSWORD` após criação do primeiro admin.
2. **Proteção de Escritas e Idempotência**:
   - Todo endpoint de escrita autenticado ou sensível deve validar origem com `SameOriginHelper.isSameOrigin(request)`.
   - Operações críticas de carrinho e pedido exigem `Idempotency-Key` válido.
3. **Rate Limiting e Proteção contra DoS**:
   - `MaxRequestBodySizeFilter` limita payloads a 64 KB.
   - `RateLimitingFilter` (Bucket4j): 120 req/min global por IP; 10 req/min em auth/conta/cotação/pedido/purchase-requests; 30 req/min em escrita de endereços. Bypass interno exige `X-Brasil57-Internal` (>= 32 bytes) validado em tempo constante (`MessageDigest.isEqual`).
4. **Headers, Cache e Exposição de Dados**:
   - `NoStoreCacheHeaderFilter` aplica `Cache-Control: no-store` em `/api/v1/products`, `/account`, `/admin`, `/cart`, `/orders` e `/purchase-requests`.
   - Caddy de produção impõe HSTS, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy` e `Permissions-Policy`.
   - Erros via `GlobalExceptionHandler` com `ProblemDetail` (`application/problem+json`), sem vazar stacktraces, SQL ou segredos.
   - Nunca registrar senhas, tokens, CPF, endereços ou chaves em logs, código ou repositório (LGPD). Segredos vêm apenas de variáveis de ambiente (`BRASIL57_TOKEN_SECRET` deve ser trocado em produção).
5. **Banco, Integrações e Fail-Closed**:
   - Usar apenas queries parametrizadas (JPA / `JdbcTemplate`); nunca concatenar SQL.
   - Integrações externas são fail-closed: frete sem credenciais retorna `503`; webhook de pagamento vem desabilitado (`Payment__EnableWebhook=false`) e o worker revalida o status diretamente no provedor antes de confirmar.

---

## 5. Verificação e Testes Obrigatórios

Sempre execute os checks correspondentes às áreas alteradas antes de concluir:

- **Backend** (em `backend/`):
  - `./mvnw -B test` (usa Testcontainers com `postgres:17-alpine` automaticamente, ou `compose.test-db.yaml` + `BRASIL57_TEST_DATABASE`). Nunca usar banco real/produção em testes.
- **Frontend** (em `apps/storefront/`):
  - `npm run typecheck`
  - `npm test`
  - `npm run build`
- **Infraestrutura / Compose** (na raiz):
  - `docker compose --env-file .env.production.example -f compose.production.yaml config --quiet`
  - `docker compose --env-file .env.production.example -f compose.vps.yaml config --quiet`
  - Se alterar Dockerfiles, dependências ou build: `docker build -f backend/Dockerfile.api -t brasil57-api:ci backend`, `docker build -f backend/Dockerfile.worker -t brasil57-worker:ci backend` e `docker build -f apps/storefront/Dockerfile -t brasil57-storefront:ci apps/storefront`.

---

## 6. Loop de Resolução de Erros (Caso Algo Dê Errado)

Ao enfrentar falha de compilação, teste, lint, migration ou runtime, execute este loop objetivo (máximo **3 iterações** antes de reportar bloqueio):

1. **Capturar**: Leia a mensagem de erro exata, stacktrace, status HTTP ou saída do comando que falhou.
2. **Isolar**: Identifique o módulo (`domain`, `application`, `infrastructure`, `api`, `worker`, `storefront`) e reproduza no menor escopo possível (ex.: teste unitário/integração específico).
3. **Diagnosticar causa raiz**:
   - Verifique divergência entre `docs/` antigos e código Java/Next atual.
   - Cheque regras de segurança (`SameOriginHelper`, `RateLimitingFilter`, `SecurityStamp`, `Testing` env, `NoStore`), migrations Flyway (`V1__baseline.sql`), variáveis de ambiente e estado do Docker/Testcontainers.
   - **Proibido** relaxar asserções de teste, desabilitar filtros de segurança ou contornar validações para "fazer passar".
4. **Corrigir e Revalidar**: Aplique a correção mínima na causa raiz, reexecute o teste que falhou e depois rode a suíte completa do módulo afetado.
5. **Escalar se bloqueado**: Se após 3 ciclos o erro persistir ou depender de recurso externo/infraestrutura indisponível, interrompa e informe causa raiz provável, comandos executados, saídas observadas e próximos passos objetivos.
