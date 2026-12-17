# ChamaJá

Aplicativo Android nativo que conecta clientes a profissionais de serviços, com API REST, PostgreSQL e painel administrativo.

| Pasta | Conteúdo |
|---|---|
| `entrega/` | APK de testes, APK release assinado e AAB (só no computador, fora do Git) |
| `android/` | Projeto Android Studio (Kotlin, Jetpack Compose, MVVM, Hilt, Room) |
| `backend/` | API REST (Node.js, Fastify), scripts SQL em `db/migrations`, painel em `admin/` |
| `docs/` | [EasyPanel, fase por fase](docs/EASYPANEL.md), [Instalação](docs/INSTALACAO.md), [API](docs/API.md), [Publicação](docs/PUBLICACAO.md) |

"ChamaJá" é um nome provisório. Antes de publicar, pesquise a marca no INPI. Para trocar o nome, altere `app_name` em `android/app/src/main/res/values/strings.xml`, os textos que citam "ChamaJá" no app, no painel e em `backend/src/legal.js`, e, antes da primeira publicação, o `applicationId` em `android/app/build.gradle.kts`.

## Organização do app

- `data/`: modelos, API (Retrofit), cache (Room), sessão (DataStore cifrado pelo Android Keystore) e repositórios.
- `di/`: injeção de dependências e renovação de sessão.
- `push/`: Firebase Cloud Messaging.
- `ui/`: telas em Compose e seus ViewModels. `Design.kt` reúne cores, tipografia e componentes.
