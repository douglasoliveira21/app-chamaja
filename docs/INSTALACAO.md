# Instalação

## 1. Testar neste computador

Requer Node.js 20.12 ou superior. O comando `dev` já traz um PostgreSQL local.

```powershell
cd backend
npm install
npm run dev
```

A API fica em `http://localhost:3000` e o painel em `http://localhost:3000/admin/`. Deixe a janela aberta.

### Contas de teste (opcional)

Só para um banco novo, com o servidor rodando, em outra janela dentro de `backend`:

```powershell
$env:DATABASE_URL = "postgres://postgres:local@127.0.0.1:54329/chamaja"
$env:ADMIN_PASSWORD = "Teste1234xx"
npm run create-admin -- admin@teste.local "Admin de teste"
npm run demo-data
```

Os e-mails e a senha estão no início de `backend/scripts/demo-data.js`. O script só aceita `localhost`. Para recomeçar do zero, pare o servidor e apague `backend/.pgdata` e `backend/uploads`.

### Abrir o app

- **Emulador**: instale `entrega/ChamaJa-1.0.0-testes.apk`. Ele já aponta para o computador.
- **Celular**: conecte-o à mesma rede Wi-Fi, instale o APK de testes e toque em **Versão de testes**, no fim da tela inicial. Informe `http://IP-DO-COMPUTADOR:3000`. O IP aparece no comando `ipconfig`. Se não conectar, libere a porta 3000 no Firewall do Windows para redes privadas.

Sem SMTP configurado, o código de recuperação de senha aparece na janela do servidor.

### Testes automatizados

```powershell
cd backend; npm test
cd ..\android; .\gradlew.bat testDebugUnitTest
```

## 2. Colocar a API em produção

**Com EasyPanel, siga [este roteiro](EASYPANEL.md).** Os passos abaixo são para uma VPS sem ele.

Você precisa de um servidor Linux com Docker, um domínio e um serviço de e-mail (SMTP).

1. Copie `backend/` para o servidor e crie o `.env` a partir de `.env.example`. Acrescente `DB_PASSWORD` com uma senha longa, só com letras e números. No Compose, `DATABASE_URL` é montada sozinha.
2. Suba os serviços: `docker compose up -d --build`. As tabelas são criadas na primeira execução.
3. Crie o administrador: `docker compose exec api node scripts/create-admin.js voce@empresa.com "Seu nome"`.
4. Coloque HTTPS na frente. Com Caddy, o `Caddyfile` é:

   ```
   api.seudominio.com.br {
       reverse_proxy 127.0.0.1:3000
   }
   ```

5. Confira `https://api.seudominio.com.br/health`.

Faça backup diário do banco (`pg_dump`) e do volume `uploads`. As fotos ficam no disco do servidor; para usar mais de um servidor, migre `src/files.js` para um armazenamento de objetos.

Sem Docker: tenha PostgreSQL 14 ou superior, preencha `DATABASE_URL`, rode `npm ci --omit=dev` e `npm start`.

## 3. Configurar e compilar o app

Abra a pasta `android` no Android Studio (JDK 17). Copie as chaves de `local.properties.example` para `local.properties`:

| Chave | Onde obter | Sem ela |
|---|---|---|
| `API_URL` | Endereço HTTPS da sua API, terminado em `/` | O APK release não conecta |
| `MAPS_API_KEY` | Google Cloud, Maps SDK for Android | Mapa ilustrativo, com posições reais e sem ruas reais |
| `GOOGLE_WEB_CLIENT_ID` | Google Cloud, credencial OAuth "Aplicativo da Web" | Botão do Google oculto |
| `FIREBASE_*` | Firebase, Configurações do projeto | Avisos só dentro do app, sem push |

- **Maps**: restrinja a chave ao pacote `br.com.chamaja.app` e ao SHA-1 do certificado. O APK de testes usa o pacote `br.com.chamaja.app.debug`.
- **Login com Google**: crie também uma credencial OAuth do tipo Android, com pacote e SHA-1. Use o ID "Aplicativo da Web" no app e em `GOOGLE_CLIENT_ID` no backend.
- **Push**: no backend, preencha `FIREBASE_SERVICE_ACCOUNT` com o JSON da conta de serviço em uma linha, ou com o caminho do arquivo. Nunca envie esse JSON para o repositório.

Para gerar os arquivos:

```powershell
cd android
.\gradlew.bat assembleDebug assembleRelease bundleRelease
```

Eles saem em `android/app/build/outputs/`.

### Chave de assinatura

`android/release.jks` e `android/keystore.properties` assinam o app. **Guarde cópias dos dois em local seguro.** Eles não entram no Git. Sem eles, você não consegue atualizar instalações feitas com esse APK.
