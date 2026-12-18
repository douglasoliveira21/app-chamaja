# Colocar no ar com EasyPanel, fase por fase

Só passe para a próxima fase quando a conferência da atual der certo. As fases 1 a 5 deixam o sistema funcionando. As demais acrescentam recursos e preparam a publicação.

## Fase 1: banco de dados

1. No EasyPanel, crie um projeto chamado `chamaja`.
2. **New Service > Postgres**, com o nome `db`. Use uma senha forte, só com letras e números.
3. Nas credenciais do serviço, copie a **URL de conexão interna**. Ela se parece com `postgres://postgres:SENHA@chamaja_db:5432/chamaja`.

Não publique a porta do banco na internet. A API usa a rede interna.

**Conferência:** o serviço `db` aparece em execução.

## Fase 2: API e painel

1. **New Service > App**, com o nome `api`.
2. **Source > GitHub**: repositório `douglasoliveira21/app-chamaja`, branch `main`, Build Path `/backend`.
3. **Build > Dockerfile**, arquivo `Dockerfile`.
4. **Environment**:

   ```
   NODE_ENV=production
   PORT=3000
   TRUST_PROXY=1
   DATABASE_URL=cole-aqui-a-url-interna-da-fase-1
   DATABASE_SSL=false
   UPLOAD_DIR=/app/uploads
   COMPANY_NAME=Nome da sua empresa
   PRIVACY_EMAIL=privacidade@seudominio.com.br
   ```

5. **Storage > Volume**: nome `uploads`, caminho `/app/uploads`. **Sem esse volume, as fotos somem a cada atualização.**
6. Mantenha 1 réplica e clique em **Deploy**.

As tabelas e as 12 categorias são criadas sozinhas na primeira execução.

**Conferência:** os logs mostram `Migração aplicada: 001_schema.sql`, `Migração aplicada: 002_categories.sql` e `Server listening`.

## Fase 3: domínio e HTTPS

1. No DNS do domínio, crie um registro **A**: `api` apontando para o IP da VPS.
2. No serviço `api`, em **Domains**, adicione `api.seudominio.com.br`, porta de destino `3000`, HTTPS ativado.

Sem domínio próprio, você pode testar com o endereço automático do EasyPanel. Para publicar o app, use um domínio seu: o endereço fica gravado no APK.

**Conferência:** `https://api.seudominio.com.br/health` responde `{"status":"ok"}`, e `/privacidade` abre.

## Fase 4: administrador

No serviço `api`, abra **Shell** (`sh`) e rode:

```
npm run create-admin -- voce@seudominio.com.br "Seu nome"
```

A senha é pedida na hora (mínimo de 10 caracteres). Ela aparece na tela enquanto você digita. Rodar o comando de novo com o mesmo e-mail troca a senha.

**Conferência:** você entra em `https://api.seudominio.com.br/admin/`.

## Fase 5: app conectado ao servidor

**Teste rápido, sem compilar:** instale o APK de testes, toque em **Versão de testes** na tela inicial e informe `https://api.seudominio.com.br`.

**APK definitivo:** em `android/local.properties`, defina `API_URL=https://api.seudominio.com.br/` (com a barra no final) e rode:

```powershell
cd android
.\gradlew.bat assembleRelease bundleRelease
```

**Conferência:** com dois celulares, ou saindo e entrando com contas diferentes, faça o ciclo completo:

1. Cadastre um profissional e aprove-o no painel. Ele só aparece na busca depois disso.
2. Cadastre um cliente e peça um orçamento com foto.
3. Responda com um valor, aceite, conclua e avalie.
4. Clique em **Deploy** de novo na `api` e veja se a foto continua abrindo. Isso confirma o volume da fase 2.

## Fase 6: e-mail

Necessário para "Esqueci minha senha". Crie uma conta em um serviço SMTP, valide o domínio nele e acrescente ao **Environment**:

```
SMTP_URL=smtps://usuario:senha@smtp.provedor.com:465
MAIL_FROM=ChamaJá <nao-responda@seudominio.com.br>
```

Na URL, escreva `@` como `%40` se ele aparecer no usuário ou na senha. Para a porta 587, use `smtp://` no lugar de `smtps://`. Faça o **Deploy**.

**Conferência:** peça a recuperação de senha no app e receba o código.

## Fase 7: push e login com Google

O mapa já funciona sem chave nem pagamento (MapLibre, OpenFreeMap e OpenStreetMap). Os valores do app vão em `android/local.properties`; depois é preciso recompilar. Você vai usar o pacote `br.com.chamaja.app` e o SHA-1 do certificado de assinatura:

```powershell
& "$env:JAVA_HOME\bin\keytool" -list -v -keystore android\release.jks -alias chamaja
```

### Push (Firebase, gratuito)

1. No [Firebase](https://console.firebase.google.com), crie um projeto e adicione um app Android com o pacote e o SHA-1. Ignore as instruções de `build.gradle`: o projeto não usa o plugin.
2. Baixe o `google-services.json` e copie dele, para `local.properties`: `FIREBASE_PROJECT_ID` (`project_id`), `FIREBASE_SENDER_ID` (`project_number`), `FIREBASE_APP_ID` (`mobilesdk_app_id`) e `FIREBASE_API_KEY` (`current_key`).
3. Em **Configurações do projeto > Contas de serviço**, gere uma chave privada. Ela é secreta. Copie em uma linha e cole no EasyPanel como `FIREBASE_SERVICE_ACCOUNT=`:

   ```powershell
   Get-Content conta-de-servico.json -Raw | ConvertFrom-Json | ConvertTo-Json -Compress -Depth 5 | Set-Clipboard
   ```

### Login com Google (gratuito)

1. No [Google Cloud](https://console.cloud.google.com), abra **Google Auth Platform**.
2. **Branding**: nome do app, e-mail de suporte, página inicial `https://SUA-API/`, privacidade `https://SUA-API/privacidade`, termos `https://SUA-API/termos`, domínio autorizado (por exemplo, `seudominio.com.br`) e e-mail de contato. **Não envie logotipo**: ele exige verificação do Google, que pode levar semanas.
3. **Público-alvo**: Externo, e **Publicar app** (status Em produção).
4. **Clientes**: crie um do tipo **Android** (pacote e SHA-1) e um do tipo **Aplicativo da Web** (sem origens nem redirecionamentos). Os dois precisam estar no mesmo projeto.
5. O ID do cliente **Web** vai em `GOOGLE_WEB_CLIENT_ID` (app) e em `GOOGLE_CLIENT_ID` (EasyPanel). A chave secreta do cliente não é usada.

Contas cujo e-mail já está cadastrado com senha não são vinculadas ao Google automaticamente: a pessoa entra com a senha.

**Conferência:** uma notificação chega com o app fechado, e o botão "Continuar com o Google" cria e abre uma conta de cliente.

## Fase 8: backups

1. Configure um destino de armazenamento fora da VPS (compatível com S3, por exemplo).
2. Agende o backup diário do serviço `db`.
3. Em **Storage** da `api`, agende o backup do volume `uploads`.

**Conferência:** execute um backup manual e restaure-o em um banco de teste.

## Fase 9: publicação

Siga [Publicação na Google Play](PUBLICACAO.md).

## Atualizações

Envie a mudança para a branch `main` e clique em **Deploy**. Novos arquivos em `backend/db/migrations` são aplicados sozinhos. Não altere migrações já aplicadas.

## Problemas comuns

| Sintoma | Causa provável |
|---|---|
| `Defina DATABASE_URL` nos logs | Variável não salva, ou faltou o Deploy depois de salvar |
| `Aguardando o banco de dados` até parar | Host, senha ou nome do banco errados na URL |
| Erro 502 no domínio | Porta de destino diferente de 3000, ou API parada: veja os logs |
| Fotos somem após atualizar | Faltou o volume em `/app/uploads` |
| "Muitas tentativas" para todos os usuários | `TRUST_PROXY` diferente de 1 (use 2 se houver Cloudflare com proxy na frente) |
| App diz "Sem conexão com o servidor" | `API_URL` sem HTTPS ou sem a barra final, ou APK não recompilado |
