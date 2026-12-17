# Publicação na Google Play

1. Coloque a API no ar com HTTPS e preencha `API_URL`, `MAPS_API_KEY` e, se for usar, Firebase e login com Google ([Instalação](INSTALACAO.md)).
2. Revise com um advogado os textos de privacidade e os termos em `backend/src/legal.js`. São modelos iniciais. Preencha `COMPANY_NAME` e `PRIVACY_EMAIL` no `.env`.
3. Aumente `versionCode` e `versionName` em `android/app/build.gradle.kts` a cada envio.
4. Gere o AAB com `.\gradlew.bat bundleRelease`.
5. Crie o app no [Play Console](https://play.google.com/console), ative a Assinatura de apps do Google Play e envie o AAB para o teste interno.
6. Cadastre o SHA-1 da **chave de assinatura do Google Play** (Play Console, Integridade do app) no Maps, no Firebase e no OAuth. Sem isso, mapa e login falham nas instalações feitas pela loja.
7. Preencha a ficha:
   - Política de privacidade: `https://SUA-API/privacidade`
   - Exclusão de conta: `https://SUA-API/excluir-conta`
   - Segurança dos dados: nome, e-mail, telefone, CPF ou CNPJ, endereço, localização, fotos, mensagens e identificador do aparelho
   - Acesso ao app: uma conta de cliente e uma de profissional para os revisores
   - Conteúdo gerado por usuários: existe denúncia no perfil e na solicitação, com moderação no painel
8. Confira no Play Console as exigências de teste fechado para o seu tipo de conta e o nível de API exigido na data do envio. O app usa `targetSdk` 36.

Antes do lançamento, teste em aparelhos reais com Android 9 e com a versão mais recente.
