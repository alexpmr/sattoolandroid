# Publicação na Google Play

## Chave de upload

A Play usa a **assinatura de apps da Play**: o Google guarda a chave do app e você assina os envios com uma **chave de upload**. A mesma chave dos secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_PASSWORD`, `SIGNING_KEY_ALIAS`) serve de chave de upload. Sem esses secrets o CI não publica o AAB, porque a Play recusa bundles assinados com a chave de debug.

## Onde baixar o AAB

Cada push/PR roda o workflow *Android CI*; cada branch `release/*` roda *Release APK*. Nos dois, o arquivo fica na execução em *Actions*, artefato **`pt2vhf-sattool-aab`** (dentro do zip está `app-release.aab`).

A cada envio à Play, aumente `versionCode` em `app/build.gradle.kts` (a Play não aceita repetir o número).

## Ficha da loja (sugestão)

- **Nome:** PT2VHF Sat Tool
- **Descrição curta (80):** Rastreamento de satélites de radioamador: passagens, Doppler, apontamento e log.
- **Descrição completa:** use a lista de recursos do README.
- **Categoria:** Ferramentas. **Contato:** e-mail do desenvolvedor e www.pt2vhf.com.
- **Política de privacidade:** https://github.com/alexpmr/sattoolandroid/blob/main/PRIVACY.md (ou uma cópia no site).

## Formulários do Play Console

- **Segurança dos dados:** localização aproximada e precisa usadas só no aparelho (não coletadas). Áudio e câmera processados no aparelho (não coletados). Nenhum dado compartilhado. Dados em trânsito com HTTPS. O usuário pode apagar os dados desinstalando o app.
- **Classificação de conteúdo:** ferramenta/utilitário, sem conteúdo sensível.
- **Público-alvo:** 18+ (ou 13+), não direcionado a crianças.
- **Anúncios:** não contém.
- **Alarmes exatos:** o app pede `SCHEDULE_EXACT_ALARM` (concedido pelo usuário) para avisar antes do AOS; não usa `USE_EXACT_ALARM`.

## Teste fechado

Contas pessoais criadas depois de nov/2023 precisam de um teste fechado com pelo menos 12 testadores ativos por 14 dias seguidos antes de liberar produção. Use um Grupo do Google como lista de testadores e divulgue o link de inscrição da faixa de teste.
