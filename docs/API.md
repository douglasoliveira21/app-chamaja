# API

Base: `/v1`. JSON em UTF-8, datas em ISO 8601 e valores em centavos. A configuração está em `backend/.env.example`.

## Autenticação

Envie `Authorization: Bearer <accessToken>`. O token de acesso dura 1 hora. `POST /auth/refresh` troca os dois tokens; o `refreshToken` dura 60 dias e vale uma única vez. O banco guarda só o hash dos tokens, e as senhas usam scrypt.

Erros seguem `{ "error": "codigo", "message": "texto para exibir" }`: 400 dados inválidos, 401 sessão expirada, 403 sem permissão ou conta suspensa, 404 não encontrado, 409 conflito, 429 limite de requisições.
Imagem acima de 8 MB retorna 413. Recursos não configurados, como o login com Google, retornam 503.

| Método e rota | Uso |
|---|---|
| POST `/auth/register`, `/auth/register/professional` | Cadastro de cliente ou profissional |
| POST `/auth/login`, `/auth/google`, `/auth/refresh`, `/auth/logout` | Sessão |
| POST `/auth/forgot-password`, `/auth/reset-password` | Recuperação de senha por código |

## Conta

| Método e rota | Uso |
|---|---|
| GET, PATCH, DELETE `/me` | Ver, editar e excluir a conta |
| PUT `/me/avatar`, `/me/password`, `/me/device` | Foto, senha e aparelho para push |
| GET `/me/export`, `/me/reviews` | Cópia dos dados (LGPD) e avaliações feitas |
| GET `/notifications`, `/notifications/unread-count`; POST `/notifications/read` | Notificações |

## Profissionais e busca

| Método e rota | Uso |
|---|---|
| GET `/categories` | Categorias ativas (pública) |
| GET `/professionals` | Filtros: `q`, `categoryId`, `lat`, `lng`, `radiusKm`, `minRating`, `maxPriceCents`, `available`, `sort` (`distance`, `rating`, `price`, `reviews`), `limit`, `offset` |
| GET `/professionals/:id`, `/professionals/:id/reviews` | Perfil e avaliações |
| PUT `/me/professional`, `/me/professional/availability` | Perfil profissional e disponibilidade |
| GET `/me/professional/dashboard` | Indicadores |
| POST `/me/professional/portfolio`; DELETE `/me/professional/portfolio/:id` | Galeria |
| GET, POST `/me/services`; PUT, DELETE `/me/services/:id` | Serviços |
| POST `/reports` | Denúncia |

## Solicitações

`pending` → `quoted` → `accepted` → `in_progress` → `completed`. Também pode terminar em `declined` ou `cancelled`.

| Método e rota | Uso |
|---|---|
| GET, POST `/requests`; GET `/requests/:id` | Listar, criar e detalhar |
| POST `/requests/:id/quotes` | Enviar orçamento |
| POST `/requests/:id/actions` | `acknowledge`, `decline`, `accept_quote`, `reject_quote`, `start`, `complete`, `cancel` |
| GET, POST `/requests/:id/messages` | Chat (`?after=<id>` traz só as novas) |
| POST `/requests/:id/review` | Avaliar serviço concluído |

## Fotos

`POST /files?kind=avatar|portfolio|service|request|review|message`, em multipart com o campo `file` (JPG, PNG ou WebP, até 8 MB). Depois, use o `id` na rota correspondente. `GET /files/:id` exige sessão e participação na conversa para fotos de solicitações e mensagens. As rotas `/files` não usam o prefixo `/v1`.

## Administração

Rotas em `/v1/admin`, só para administradores: `stats`, `users`, `users/:id/status`, `professionals/:id/approval`, `professionals/:id/verified`, `categories`, `requests`, `reviews`, `reviews/:id/hidden`, `reports`, `reports/:id/resolve`, `audit`.

## Páginas públicas

`/health`, `/privacidade`, `/termos`, `/excluir-conta`.
