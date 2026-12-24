# Publicação na Google Play

## Chave de upload

A Play usa a **assinatura de apps da Play**: o Google guarda a chave do app e você assina os envios com uma **chave de upload**. A mesma chave dos secrets (`SIGNING_KEYSTORE_BASE64`, `SIGNING_PASSWORD`, `SIGNING_KEY_ALIAS`) serve de chave de upload. Sem esses secrets o CI não publica o AAB, porque a Play recusa bundles assinados com a chave de debug.

## Onde baixar o AAB

Cada push/PR roda o workflow *Android CI*; cada branch `release/*` roda *Release APK*. Nos dois, o arquivo fica na execução em *Actions*, artefato **`pt2vhf-sattool-aab`** (dentro do zip está `app-release.aab`).

A cada envio à Play, aumente `versionCode` em `app/build.gradle.kts` (a Play não aceita repetir o número).

## Enviar ao Play pelo GitHub Actions

1. Aumente `versionCode` e `versionName` em `app/build.gradle.kts` e escreva as novidades em `docs/play-store/novidades-pt-BR.txt` (1 a 500 caracteres). Mescle na `main`.
2. Em **Actions → AAB assinado para o Google Play → Run workflow** (branch `main`), escolha a faixa: `internal` (teste interno) ou `alpha` (teste fechado). `nenhuma` só gera o AAB como artefato.
3. O fluxo testa, compila, assina com a chave de upload dos secrets `SIGNING_*`, confere o pacote (`scripts/check_bundle.sh`: identificador, versão, API 36, permissões) e lança a versão na faixa (`scripts/play_upload.py`). Se o `versionCode` já estiver no Play, só a faixa muda.

O envio usa a conta de serviço `play-publisher@sdr-tool-play.iam.gserviceaccount.com` (projeto `sdr-tool-play`, a mesma do SDR Tool). O GitHub recebe um acesso temporário por OIDC, pelo provedor `sattoolandroid` do pool `github`, que só aceita este repositório (id 1493338945) na branch `main`: não existe arquivo de chave. No Play Console a conta vê este app e só lança em faixas de teste; produção fica bloqueada (também no script). Uma permissão nova no manifesto faz a conferência falhar de propósito: revise a Segurança dos dados no Play Console e atualize a lista em `scripts/check_bundle.sh`.

## Ficha da loja (sugestão)

- **Nome:** PT2VHF Sat Tool
- **Descrição curta (80):** Rastreamento de satélites de radioamador: passagens, Doppler, apontamento e log.
- **Descrição completa:** use a lista de recursos do README.
- **Categoria:** Ferramentas. **Contato:** e-mail do desenvolvedor e www.pt2vhf.com.
- **Política de privacidade:** https://github.com/alexpmr/sattoolandroid/blob/main/PRIVACY.md (ou uma cópia no site).

## Formulários do Play Console

- **Segurança dos dados:**
  - **Coletado:** *Informações pessoais › Endereço de e-mail* e *Informações pessoais › IDs do usuário* (o indicativo). Ambos são obrigatórios (o app só abre depois de informados), vão por HTTPS a www.pt2vhf.com e não são compartilhados com terceiros. Finalidades: e-mail = *Comunicações do desenvolvedor*; indicativo = *Funcionalidade do app* (log, ADIF, QRZ.com e lista pública de estações) e *Comunicações do desenvolvedor*. Processamento não é efêmero.
  - **Não coletado:** localização aproximada e precisa (usadas só no aparelho); áudio e câmera (processados no aparelho).
  - **Compartilhamento:** nenhum. **Criptografia em trânsito:** sim. **Exclusão:** o usuário pede pelo formulário de contato de www.pt2vhf.com/contato; desinstalar apaga os dados do aparelho.
- **Classificação de conteúdo:** ferramenta/utilitário, sem conteúdo sensível.
- **Público-alvo:** 18+ (ou 13+), não direcionado a crianças.
- **Anúncios:** não contém.
- **Alarmes exatos:** o app pede `SCHEDULE_EXACT_ALARM` (concedido pelo usuário) para avisar antes do AOS; não usa `USE_EXACT_ALARM`.

## Teste fechado

Contas pessoais criadas depois de nov/2023 precisam de um teste fechado com pelo menos 12 testadores ativos por 14 dias seguidos antes de liberar produção. Use um Grupo do Google como lista de testadores e divulgue o link de inscrição da faixa de teste.
