# Backlog do PT2VHF Sat Tool for Android

Itens mais novos no topo. Cada versão enviada ao Google Play aumenta o `versionCode`.

## v0.5.2 (versionCode 9), 22/12/2026

- [x] **Nome curto embaixo do ícone** (pedido do Alex, 22/12/2026): a tela inicial do celular mostra só
  **SAT**, porque "PT2VHF Sat Tool" ocupava muito espaço e era cortado. O nome completo continua nas
  configurações do Android e na loja (`launcher_label` na atividade principal; `app_name` inalterado).
- [x] **Fechar de vez** (pedido do Alex, 22/12/2026): o botão Voltar na primeira tela só mandava o app
  para segundo plano. Agora pergunta "Fechar o SAT?" e, se confirmado, encerra o app e o tira da lista
  de recentes (`finishAndRemoveTask`). Os alarmes de passagem já marcados continuam valendo.

## Pendentes

- [ ] **Mostrar a versão no splash** (pedido do Alex, 23/12/2026): a tela de abertura deve exibir a
  versão do app (ex.: "v0.5.2"), lida do `versionName` em tempo de execução.
