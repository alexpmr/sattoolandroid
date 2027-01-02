# Backlog do PT2VHF Sat Tool for Android

Itens mais novos no topo. Cada versão enviada ao Google Play aumenta o `versionCode`.

## v0.10.2 (versionCode 23), 02/01/2027

- [x] **SO-131 não aparecia** (relato do PU4FOS em 29/12/2026: "sat so-131 não aparece, mas é devido ao tle"). Duas
  causas: (1) a CelesTrak não coloca no formato TLE (`FORMAT=tle`) os satélites com NORAD de 6 dígitos, como o SO-131
  (101101), porque a linha do TLE só tem 5 colunas para o número; (2) o SO-131 nem está no grupo `amateur` da
  CelesTrak, só em `active`. Correção, só com fontes oficiais (pedido do Alex em 01/01/2027):
  - os grupos passam a ser baixados em CSV (OMM), que traz os NORAD de 6 dígitos, e viram TLE no app com o código
    Alpha-5 do Space-Track (101101 → `A1101`, a letra vale 10 a 33 sem I e O) (`core/Omm.kt`). Conferido contra o
    `FORMAT=tle` da própria CelesTrak: 94 de 94 satélites iguais caractere por caractere;
  - favoritos que não estão em nenhum grupo (caso do SO-131, favorito padrão) são buscados pelo NORAD na CelesTrak e,
    se faltar, no SatNOGS DB (cópia do TLE do Space-Track). Até 20 por atualização.
  - O SAT Tool Windows não tem o problema: já baixa em JSON e busca o SO-131 pelo NORAD desde a v1.9.9.
- Sugestões do PU4FOS ainda sem decisão do Alex: espelho diário da lista do PU4ELT (qsl.net, 521 satélites, fonte não
  oficial) e campo para TLE personalizada (o Android já tem "Adicionar satélite manualmente"; o Windows já aceita
  fontes de TLE próprias).

## v0.10.1 (versionCode 22), 30/12/2026

- [x] **App fechava ao começar a gravar vídeo** (teste do Alex no celular em 30/12/2026: "Ao começar a gravação de
  vídeo, o app fecha todo"). No emulador funcionava. O quadro era desenhado com `Surface.lockHardwareCanvas()` direto
  na superfície do codificador de vídeo, caminho que falha no driver gráfico de aparelhos reais (falha nativa, que o
  app não consegue tratar). Agora o quadro é desenhado num Bitmap e enviado ao codificador por OpenGL ES (EGL com
  `EGL_RECORDABLE_ANDROID`), o método que o Android recomenda e que todo aparelho aceita (`EglFrameWriter`).
  - Largura do vídeo 544 (múltiplo de 16, exigido por vários codificadores) em vez de 540; se o codificador recusar
    perfil, nível ou taxa constante, ele é reiniciado antes de tentar sem eles (antes a segunda tentativa falhava).
  - Uma falha no vídeo não derruba mais a recepção: o receptor ignora erro do quadro do vídeo e do gravador.

## v0.10.0 (versionCode 21), 30/12/2026

Pedido do Alex em 30/12/2026: "gere para todas as plataformas o backlog e os recursos que implementamos só em uma,
para tudo ficar igual" e, sobre o vídeo, "grave só o que precisa e não a tela inteira. Salvando localmente e
compartilhando em whatsapp".

- [x] **Gravador do áudio do RTL-SDR, com salvar e compartilhar** (pedido de 29/12/2026). Botões **Gravar áudio** e
  **Gravar vídeo** no receptor e no waterfall da tela do satélite, com o tempo de gravação e **Parar**. Grava o que se
  ouve (depois do squelch), antes do volume, então o nível não depende do volume do celular. Continua com a tela
  apagada (o `SdrService` já mantinha a recepção). Tela **Gravações** com tocar, compartilhar (`ACTION_SEND` pelo
  `FileProvider`), salvar em uma pasta (seletor de arquivos do sistema, sem permissão de armazenamento) e apagar.
  - Formato: AAC-LC 48 kHz mono 48 kbit/s em `.m4a` (cerca de 0,4 MB por minuto), que o WhatsApp toca direto
    (o limite de áudio do WhatsApp é bem maior que uma passagem). WAV não foi usado: 5,8 MB por minuto e o WhatsApp
    não toca como áudio.
  - Opção **Gravar cada passagem (AOS → LOS)** em Configurações > Gravações, como o "Gravar passagens
    automaticamente" do Windows: com o RTL-SDR ligado, começa quando o satélite sobe e para quando ele se põe.
  - Nome do arquivo: `aaaammdd-hhmmssUTC_NORAD_satélite.m4a`. Sem permissão nova.
- [x] **Vídeo da passagem gerado pelo app** (Alex, 30/12/2026): MP4 H.264 Baseline 544×960, 10 quadros/s, cerca de
  400 kbit/s (uns 3,4 MB por minuto; uma passagem de 15 min fica perto de 50 MB, abaixo do limite de vídeo do
  WhatsApp, 64 a 100 MB), com o áudio AAC. Mostra satélite, NORAD, indicativo e hora UTC, elevação atual com
  subindo/descendo, tempo para o LOS/AOS, azimute, frequência com Doppler, modo, nível e o espectro com waterfall
  do canal. Não grava a tela do celular (nenhuma permissão nem declaração nova no Play): o quadro é desenhado pelo
  próprio app (`MediaCodec` + `MediaMuxer`). Opção **Incluir vídeo** para a gravação automática.
- [x] **Elevação atual e tempo restante bem claros** (pedido de 29/12/2026). Destaque no topo do rastreio e do
  receptor RTL-SDR: **Elevação agora 34° ↑ subindo** e **Falta (LOS) 06:12**, com barra da passagem e a cor do tempo
  (verde, âmbar nos 3 últimos minutos, vermelho no último). Antes do AOS conta o tempo para o AOS e **bipa a cada
  segundo nos últimos 10 s** e uma vez no AOS, como o aviso de AOS do Windows. Na lista de passagens, a passagem em
  andamento mostra a elevação atual e o LOS (não mais a elevação máxima); a notificação do receptor mostra
  "EL 34° ↑ · LOS −06:12 · ● REC", renovada a cada 5 s.

### Paridade com o SAT Tool de Windows (v1.10.4)

- [x] **APRS / packet (AFSK 1200)** decodificado do áudio do RTL-SDR, como o `ax25.py` do Windows (mesmo método:
  correlação mark/space e PLL, HDLC, FCS, texto TNC2). Painel no receptor, ligado sozinho quando o transmissor é
  APRS/AFSK/digipeater e opcional em FM. Decodifica em outra thread, sem atrasar o áudio. Testes `AfskTest`.
- [x] **Rádio e rotor pelo Hamlib na rede**: `rigctld` recebe RX e TX (split) com Doppler a cada segundo, só quando
  muda mais de 10 Hz e nunca enquanto o rádio transmite; `rotctld` segue o satélite acima do horizonte. Endereços
  em Configurações > Rádio e rotor; chaves no rastreio do satélite. Nunca aciona PTT. Testes `HamlibTest` com
  servidor simulado; **sem teste com rádio e rotor reais**.
- [x] **Satélites padrão do Windows**: IO-86, FO-29, SONATE-2, LUČA-1 e SO-131 (UNNE-1B / HADES-E2) entram nos
  favoritos uma única vez nas instalações existentes (desmarcar depois é respeitado) e já vêm nas novas.
- [x] **Estação pelo locator** (Maidenhead de 4 ou 6 caracteres), como no Windows: Configurações > Estação, com a
  localização manual.
- Sem permissão nova (`scripts/check_bundle.sh` inalterado).

### Do Windows, mas fora do Android (motivo)

- CAT direto por cabo (TS-2000, FT-817/847, ICOM CI-V, Kenwood pela USB OTG): precisaria de biblioteca serial e de
  teste com cada rádio na mão. O `rigctld` já cobre esses rádios pela rede.
- Painel Web na LAN, WiSpDDE, displays LCD com estilos de rádio, aparência/tema, medidor de CPU/RAM, uma cópia só e
  atualização própria (OTA): são do PC; no Android a atualização é pelo Google Play (In-App Updates desde a 0.5.3) e o
  sistema já abre uma cópia só.
- Tela **Apoie o projeto** (Pix, Buy Me a Coffee, Sponsors): a política de pagamentos do Google Play só libera link de
  doação para entidade isenta de impostos e já barrou apps por isso (caso AnkiDroid, 2026). Fica fora do app da loja
  até o Alex decidir.
- Telemetria pelo SoundModem/KISS e decodificadores do SatNOGS (Kaitai), e envio de quadros ao SatNOGS: dependem de
  programas de PC; o APRS do próprio áudio entrou.
- PREVER (previsão de todos os satélites com CSV) e fontes alternativas de TLE (AMSAT, R4UAB): a lista de passagens
  já mostra todos os satélites em 48 h; ficam para depois se o Alex quiser.

## v0.9.3 (versionCode 20), 29/12/2026

- [x] **App fechava no Android 9 ao receber a localização** (relato e logcat do PU4FOS em 29/12/2026, Android 9:
  abrir aceitando a localização fechava o app, e ele só voltava limpando os dados; sem a permissão funcionava).
  Causa: `AbstractMethodError` em `LocationListener.onStatusChanged`. O listener de `LocationHelper.updates` era uma
  lambda, que só implementa `onLocationChanged`; até o Android 10 os outros três métodos não têm implementação padrão.
  Agora é um objeto com `onStatusChanged`, `onProviderEnabled` e `onProviderDisabled` vazios. Era o único
  `LocationListener` do app. Sem permissão nova.
  - Itens não fatais do mesmo log (`ClassNotFoundException java.lang.ClassValue` na inicialização do WorkManager,
    aviso de Binder e hidden API) são mensagens informativas de bibliotecas e não derrubam o app.

## v0.9.2 (versionCode 19), 29/12/2026

- [x] **Transponder linear no RTL-SDR** (relato do Alex em 28/12/2026 no FO-29: "o rx por sdr está fixo em FM" e "o
  som é o mesmo de FM sempre"). No emulador o FO-29 já abria em USB, e trocar o modo troca o demodulador; o que se
  ouvia era só o chiado do meio do transponder (435,850), sem estação ali, igual ao chiado do FM. O canal de ±20 kHz não
  mostrava as estações espalhadas pelos 100 kHz do transponder.
  - Novo painel **Transponder inteiro**: waterfall de toda a banda do transponder (com o Doppler da passagem), tirado da
    captura de 960 kS/s do dongle; tocar numa estação sintoniza nela (em USB/LSB a portadora fica ~1,2 kHz ao lado do
    toque). As bordas do transponder e o canal ouvido aparecem marcados. O erro de ppm do dongle também aparece ali.
  - Core: `ReceiverFrame` ganhou `wideSpectrum`, `captureHz` e `captureRate` (FFT de 4096 pontos a cada 40 ms).
    Teste `wideSpectrumShowsASignalAwayFromTheChannel`.
  - Sem permissão nova. Falta teste com dongle real numa passagem do FO-29.

## v0.9.1 (versionCode 18), 25/12/2026

- [x] **Nova ordem das telas** (pedido do Alex em 25/12/2026: "tela de waterfall, parte de correção de dopler, abaixo
  do waterfall. tela principal do sat, status amsat abaixo" e "importante de cima pra baixo é a tela do sat no ceu
  para poder apontar, frequencias, waterfall e o resto abaixo").
  - Tela do satélite: 1) céu (Az/El, contagem AOS/LOS e gráfico polar) para apontar; 2) frequências com Doppler;
    3) waterfall do RTL-SDR, ao vivo quando o receptor está ligado neste satélite, com o botão Escutar com RTL-SDR;
    4) o resto (distância, altitude, botões, SSTV) e o status AMSAT no fim.
  - Receptor RTL-SDR: estado e Ligar/Desligar, transmissor e frequência no topo; espectro e waterfall logo abaixo;
    depois a correção de Doppler (chave, posição no transponder e ajuste fino); modo, volume, squelch e sintonizador
    no fim.
  - Sem permissão nova.

## v0.9.0 (versionCode 17), 25/12/2026

- [x] **SSTV com o áudio do RTL-SDR** (Alex aprovou em 25/12/2026: "pode os 2"): com o receptor ligado, a tela
  SSTV ganha **Decodificar o áudio do RTL-SDR**, e o receptor ganha o atalho **Decodificar SSTV deste áudio**. O
  decodificador recebe o áudio demodulado a 48 kHz antes do volume e do squelch (como no SDR Tool), então decodifica
  mesmo com o alto-falante baixo. Teste `audioTapGetsTheAudioEvenWithTheSquelchClosed`.
- [x] **Recepção com a tela apagada ou fora do app**: serviço em primeiro plano `SdrService` (tipo
  `mediaPlayback`) com notificação "Escutando com RTL-SDR" e botão Desligar, mais wake lock parcial (até 3 h). Tirar
  o app dos recentes também desliga e solta o dongle. Permissão nova `FOREGROUND_SERVICE_MEDIA_PLAYBACK` (incluída
  em `scripts/check_bundle.sh`); o Play pede a declaração do serviço em primeiro plano no Play Console.
- Testado só por simulação e pelo CI; sem dongle de verdade.

## v0.8.0 (versionCode 16), 25/12/2026

- [x] **Satélites confirmados em uso nos últimos 30 dias** (pedido do Alex em 25/12/2026: "adicione alguma forma de
  indicar ou poder filtrar os satélites usáveis por radioamadores que foram confirmados em uso nos últimos 30 dias";
  Android primeiro, Windows depois).
  - Filtro **Em uso (30 d)** nas passagens e na aba Satélites, ao lado de Favoritos/Todos.
  - Marca verde **Em uso · há 3 d** em cada passagem e satélite com relato "Heard" ou "Crew Active" à AMSAT em
    30 dias (qualquer modo); o painel AMSAT do rastreio e do detalhe diz quando foi o último "Ouvido".
  - "Telemetria" não conta como em uso. Satélite fora do catálogo da AMSAT (AO-27, IO-117) fica sem marca e não
    aparece no filtro: falta de dado não é tratada como inativo, só não há confirmação.
  - Dados: `summary.php?hours=720` da AMSAT (uma consulta, ~47 KB, testada em 25/12: 42 naves com "Heard" em 30
    dias), lida pelo cache do site a cada 1 h. `amsat-status.php` ganhou `active30`/`heard30` por entrada e
    `hours_long: 720` (PR site #176), para o SAT Tool de Windows usar depois.
- [ ] **SAT Tool de Windows: mesma marca/filtro de 30 dias** (pedido do Alex: "android primeiro. Depois pc"), lendo
  `https://www.pt2vhf.com/amsat-status.php` (`active30`). Fica no backlog do repo PT2VHF-Sat-Tool.

## v0.7.1 (versionCode 15), 25/12/2026

- [x] **Data da versão ao lado do número** (pedido do Alex em 25/12/2026: "em todas as versões, adicione a data da
  versão entre parênteses, fonte menor, do dia em que foi gerada esta versão"). `BuildConfig.BUILD_DATE` guarda o
  dia do build (horário de Brasília); abertura e Ajustes > Sobre mostram `v0.7.1 (25/12/2026)` com a data menor,
  no formato curto do aparelho.
## v0.7.0 (versionCode 14), 25/12/2026

- [x] **Escutar o satélite com RTL-SDR** (pedido do Alex em 25/12/2026: "usar um RTL-SDR conectado ao celular para
  escutar o sat selecionado, fazendo ajuste de Doppler e tudo"). Botão **Escutar com RTL-SDR** no rastreio:
  - Fontes: dongle no USB (OTG) pelo app gratuito **SDR driver** (Signalware, `marto.rtl_tcp_andro`, intent
    `iqsrc://`, como no SDR Tool), servidor **rtl_tcp** na rede, ou **Demonstração** (portadora simulada com o
    Doppler real do satélite). Nenhuma permissão nova no app: quem abre o USB é o driver.
  - Doppler contínuo: o dongle fica parado numa frequência durante a passagem e o canal anda dentro da captura a
    cada 20 ms, pela velocidade radial do SGP4. Correção liga/desliga, ajuste fino (±100 Hz/±1 kHz) e, em
    transponder linear, a posição dentro da faixa.
  - Demodulação FM (satélite, ±8 kHz), USB, LSB, CW e AM, escolhida pelo modo do SatNOGS; volume, squelch
    automático/aberto/manual, ganho de RF (AGC ou os 29 passos do R820T), correção em ppm do dongle e bias-T.
  - Espectro e waterfall de ±20 kHz em volta do canal: com o Doppler certo, o sinal fica parado no meio.
  - A tela mantém a tela acesa; a recepção para (e solta o dongle) quando o app sai da tela. Não há recepção em
    segundo plano (precisaria de serviço em primeiro plano e permissão nova).
  - DSP adaptado do SDR Tool (alexpmr/sdr-android, do próprio Alex). Testes do motor (`SatReceiverTest`,
    `RtlTcpSourceTest`) só por simulação: passagem real da ISS em volta do TCA, varredura de ±10 kHz, tom de USB
    sem deriva, squelch e comandos rtl_tcp num servidor de teste. **Não testado com dongle de verdade.**
- [x] Próximos: usar o áudio do SDR como entrada do SSTV; recepção com a tela apagada (serviço em primeiro plano). Feitos na v0.9.0.

## v0.6.1 (versionCode 13), 25/12/2026

- [x] **Passagem encerrada sai do painel** (pedido do Alex em 25/12/2026: "uma vez que um satélite passou a órbita,
  não precisa mais mostrá-lo no painel. Deve ser removido em seguida da passagem"). A lista de passagens era filtrada
  só quando recalculada, então uma passagem já encerrada ficava no topo até o próximo recálculo. Agora a lista é
  conferida a cada segundo e a passagem sai no instante do LOS (`List<Pass>.notEnded` no `core`, com teste); a
  passagem em andamento continua até o LOS. O satélite volta com a próxima passagem dele, que já está na lista.
  A janela de previsão de 48 h é recalculada a cada 6 h com o app aberto. O botão "Relatar à AMSAT" fica no rastreio
  do satélite e não depende da lista.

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
