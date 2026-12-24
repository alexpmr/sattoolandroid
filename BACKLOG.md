# Backlog do PT2VHF Sat Tool for Android

Itens mais novos no topo. Cada versão enviada ao Google Play aumenta o `versionCode`.

## v0.5.4 (versionCode 11), 24/12/2026

- [x] **Envio automático ao Google Play** (pedido do Alex, 24/12/2026): o workflow
  `play-bundle.yml` assina o AAB e o lança na faixa interna ou no teste fechado pela conta de serviço
  `play-publisher`, com login OIDC só na `main`; produção bloqueada. Sem mudanças no app.

## v0.5.3 (versionCode 10), 23/12/2026

- [x] **Versão no splash** (pedido do Alex, 23/12/2026): a tela de abertura mostra "v0.5.3" acima do
  endereço do site, lida do `BuildConfig.VERSION_NAME`.
- [x] **Checar versão nova ao iniciar** (pedido do Alex, 23/12/2026): ao abrir, o app consulta o Google Play
  (In-App Updates, `app-update-ktx` 2.1.0) e, se houver versão mais nova, abre a tela de atualização do Play.
  Uma atualização interrompida é retomada ao voltar ao app. Só funciona quando o app foi instalado pela loja;
  fora dela a checagem falha em silêncio.

## v0.5.2 (versionCode 9), 22/12/2026

- [x] **Nome curto embaixo do ícone** (pedido do Alex, 22/12/2026): a tela inicial do celular mostra só
  **SAT**, porque "PT2VHF Sat Tool" ocupava muito espaço e era cortado. O nome completo continua nas
  configurações do Android e na loja (`launcher_label` na atividade principal; `app_name` inalterado).
- [x] **Fechar de vez** (pedido do Alex, 22/12/2026): o botão Voltar na primeira tela só mandava o app
  para segundo plano. Agora pergunta "Fechar o SAT?" e, se confirmado, encerra o app e o tira da lista
  de recentes (`finishAndRemoveTask`). Os alarmes de passagem já marcados continuam valendo.

## Pendentes

- (nenhum)
