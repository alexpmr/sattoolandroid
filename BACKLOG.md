# Backlog do PT2VHF Sat Tool for Android

Itens mais novos no topo. Cada versão enviada ao Google Play aumenta o `versionCode`.

## v0.6.1 (versionCode 13), 25/12/2026

- [x] **Identidade visual igual à do PT2VHF Repetidoras** (pedido do Alex em 25/12/2026, "preto/laranja como no
  app do repetidoras"; na escolha, ficou "Igual ao Repetidoras"): mesmas cores do `ui/Tema.kt` daquele app.
  Fundo quase preto azulado `#0B131C`, barras `#111C28`, cartões `#16222F`, linhas `#26323C`, texto `#E8EDF1` e
  `#9AA8B8`, destaque amarelo-ouro PT2VHF `#F5C400` (no lugar do âmbar `#FFB547`). Fundo do ícone e das barras do
  sistema também em `#0B131C`. Cores com significado continuam: verde (ouvido, no alvo, RX), vermelho (não ouvido,
  alerta), azul-céu (elevação, trajetória), e "Só telemetria" segue no destaque amarelo.
  Splash, ícone e textos da loja não mudaram (o Repetidoras usa arte própria, não da família).

## v0.6.0 (versionCode 12), 25/12/2026

- [x] **Status AMSAT em cada passagem** (sugestão de Daren, 2E0LXY; pedido do Alex em 25/12/2026: "implemente tudo,
  inclusive tudo do backlog"):
  - Selo na lista de passagens (inclusive a próxima) com Ouvido (verde), Só telemetria (âmbar), Não ouvido
    (vermelho), Tripulação ativa (azul, ISS) ou Sem relatos (cinza), e a idade do último relato ("há 2 h").
    O selo segue o modo escolhido no app (FM, SSTV, Digi, linear) quando a AMSAT tem esse modo com relato;
    senão mostra o melhor status entre os modos. Satélite fora do catálogo da AMSAT (ex. AO-27, IO-117) fica sem selo.
  - Painel "Status AMSAT (últimas 24 h)" no rastreio e no detalhe do satélite, com cada modo, a idade e o crédito.
  - Opção **Esconder satélites não ouvidos (AMSAT)** em Configurações > Passagens, **desligada por padrão**:
    some da lista e não toca alarme o satélite cujos relatos das últimas 24 h são todos "Não ouvido". Sem relatos
    não esconde; dado da AMSAT com mais de 6 h também não.
  - **Relatar à AMSAT** (fase 2) no rastreio: o operador escolhe modo e o que ouviu, vê indicativo, grid (4
    caracteres) e hora UTC antes de enviar; só sai com o toque em "Enviar relato" (`POST /reports.php` direto na
    AMSAT, com User-Agent do app). **Testado só com servidor simulado** (`AmsatTest`); o envio real não foi
    testado para não publicar relato falso.
  - Os dados vêm da cópia em cache em `https://www.pt2vhf.com/amsat-status.php` (PR site #165), atualizada a cada
    10 min, como a AMSAT pede para apps com muitos usuários. O app guarda o último dado e funciona sem rede.
  - Crédito na tela Sobre: "Satellite status data: AMSAT, https://status.amsat.org" (CC BY 4.0).
  - Resultado do teste da API (25/12/2026), mantido para referência:
    - **Teste da API em 25/12/2026 (só GET, API 1.5): viável.**
      - `GET https://status.amsat.org/api/v1/summary.php?hours=24` respondeu 200 em ~0,6 s (14 KB, 47 linhas).
        Cada linha é satélite+modo+status: `name` (ex. `RS-44_[V/u]`), `report`, `report_count` e
        `latest_observation_time` (UTC). Ou seja, **traz a hora do último relato** para a idade no selo, mas
        **não traz NORAD** e vem separado por status: o app precisa juntar as linhas do mesmo satélite e escolher
        o status (o do relato mais recente, com a contagem ao lado). "Sem relatos" é o caso sem linha nenhuma.
      - `GET /catalog.php` (46 KB, 99 entradas) traz `norad_cat_id`, igual em todos os modos da mesma nave.
        **48 das 99 entradas vêm com NORAD nulo** (só 37 naves têm ID), então o casamento precisa de reserva pelo
        nome, normalizado como a própria AMSAT faz (sem o sufixo `_[modo]`, sem traços, zeros à esquerda e caixa).
      - Valores de status (`/statuses.php`): Heard, Telemetry Only, Not Heard, Crew Active. `/health.php` informa
        se os dados estão velhos (`degraded`, mais de um dia sem relato).
      - Favoritos padrão do app (`DEFAULT_FAVORITES`): ISS (6 modos: Crew, FM, SSTV, DATV, Digi UHF/VHF), SO-50,
        AO-7 (U/v e V/a), RS-44 e PO-101 casam por NORAD; **AO-27 (22825) e IO-117 (53106) não estão no catálogo**
        da AMSAT e ficariam sem selo. Na hora do teste: SO-50 Heard (18), AO-7 U/v Heard (13), RS-44 Heard (45),
        ISS FM Not Heard (14), PO-101 sem relatos.
      - Como um satélite tem vários modos, o selo deve seguir o modo escolhido no app quando houver par
        (FM, SSTV, Digi, U/v…); sem par, mostrar o melhor status entre os modos.
    - **Regras da AMSAT** (página `overview.php`): User-Agent com nome, versão e contato
      (ex. `PT2VHF-SatTool-Android/0.6.0 (+https://www.pt2vhf.com)`); não consultar mais que a cada 5 min;
      uma consulta só (`summary.php`), nunca uma por satélite; recuar em 5xx/429; respostas com
      `Cache-Control: no-store`. **A AMSAT pede que apps com muitos usuários consultem de um servidor próprio e
      sirvam os usuários dessa cópia.** Sugestão: um `amsat-status.php` em www.pt2vhf.com que guarda o
      `summary.php` + `catalog.php` por 5 a 15 min e já entrega com NORAD; o app (e o SAT Tool de Windows, se
      quiser) lê dali. Sem rede, o app mostra o último status salvo com a idade, ou nenhum selo, sem travar a lista.
    - **Licença:** dados CC BY 4.0; crédito exigido "Satellite status data: AMSAT, https://status.amsat.org" na
      tela Sobre. Os relatos trazem indicativo e grid dos operadores: não usar para rastrear ou contatar pessoas.
    - **Fase 2 (não testada; um POST publicaria relato falso):** `POST /reports.php` com `name` (nome da API,
      ex. `AO-91`), `report`, `callsign`, `grid_square` e `observation_time` com fuso explícito (`Z`). A AMSAT
      aceita apps que enviam relatos, desde que o operador toque para enviar (nunca em segundo plano), com o
      indicativo dele e a hora real da escuta. Novo relato do mesmo indicativo/satélite no mesmo quarto de hora
      corrige o anterior. Precisa do nome AMSAT do satélite/modo, não do NORAD.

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
