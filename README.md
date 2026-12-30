# PT2VHF Sat Tool for Android

Rastreamento de satélites para radioamadores, em Kotlin + Jetpack Compose. Site: [www.PT2VHF.com](https://www.pt2vhf.com)
Satellite tracking for radio amateurs (English UI included; the app follows the phone language).

## Recursos (v0.1)

- **Indicativo obrigatório** no primeiro uso (validado).
- **Busca e categorias**: pesquise por nome ou número NORAD e navegue por categoria (radioamador, estações espaciais, mais brilhantes, meteorológicos, CubeSats, científicos), também como filtro na lista de passagens.
- **Satélite manual**: na aba Satélites, botão + para cadastrar um satélite novo (recém-lançado) colando nome e TLE; frequências RX/TX e modo são opcionais. Fica na categoria “Manual” e pode ser editado ou apagado.
- **Passagens**: próximas passagens dos favoritos (ou de todos os satélites) em 48 h, com contagem regressiva, elevação máxima, direção AOS → LOS e indicação de passagem **visível** a olho nu (satélite iluminado com o observador no escuro).
- **Rastreamento ao vivo**: azimute, elevação, distância, velocidade radial, altitude, ponto subsatélite, iluminado/eclipse e gráfico polar da passagem.
- **Modo de operação por satélite**: escolha o transmissor/modo (padrão: o mais útil para radioamador, ex. repetidora de voz da ISS); RX/TX corrigidos aparecem junto do az/el.
- **Qualidade da passagem**: 1 a 5 estrelas, pela elevação máxima e duração.
- **Doppler**: frequências de subida e descida corrigidas a cada segundo, a partir do banco SatNOGS DB (inclui transponders lineares e invertidos).
- **Mapa** (OpenStreetMap): posição dos favoritos, traço no solo e área de cobertura.
- **Apontamento de antena**: bússola + GPS + sensores; mostra quanto girar e quanto subir, com vibração ao acertar o alvo. Use a câmera traseira ou o topo do celular como referência (dá para prender o celular na gôndola da antena).
- **Alarmes** de passagem dos favoritos (notificação X minutos antes do AOS, filtro por elevação).
- **Log de QSOs**: registro rápido durante a passagem, exportação **ADIF** (PROP_MODE=SAT, SAT_NAME) para LoTW via TQSL, e envio ao **logbook do QRZ.com** pela API.
- Localização por GPS ou manual; padrão: Brasília (PT2).

- **SSTV**: recepção pelo microfone com decodificador próprio (PD50–PD240, Robot 36, Martin, Scottie), detecção automática pelo VIS, imagens salvas em Imagens/PT2VHF. Filtro “SSTV” mostra os satélites com esse modo.
- **Receptor RTL-SDR**: escuta o downlink do satélite selecionado com um dongle RTL-SDR no USB (OTG, pelo app gratuito SDR driver) ou por um servidor rtl_tcp, com correção de Doppler contínua, FM/USB/LSB/CW/AM, squelch, ganho, ppm, bias-T e espectro com waterfall. Modo Demonstração sem hardware. Continua com a tela apagada (notificação com Desligar) e alimenta o decodificador SSTV com o próprio áudio.
- **Filtro por modo** (Satélites e Passagens): FM, SSB/linear, CW, APRS/packet, digital e SSTV, a partir dos transmissores ativos do SatNOGS.
- **Realidade aumentada**: no apontamento, a câmera mostra o satélite, a trilha da passagem, o horizonte e os pontos cardeais.

- **Gravador** (v0.10.0): grava o áudio do RTL-SDR em .m4a ou um vídeo .mp4 com o waterfall e os dados da passagem (sem gravar a tela), para salvar e compartilhar no WhatsApp; opção de gravar cada passagem do AOS ao LOS.
- **Elevação agora e tempo restante** em destaque no rastreio, no receptor, na lista e na notificação, com bipes nos 10 s antes do AOS.
- **APRS / packet (AFSK 1200)** decodificado do áudio do RTL-SDR (ex.: digipeater da ISS).
- **Rádio e rotor pela rede** com Hamlib: `rigctld` (Doppler no RX/TX, sem PTT) e `rotctld` (rotor segue o satélite).
- **Estação pelo locator** Maidenhead e os satélites padrão do SAT Tool de Windows (IO-86, FO-29, SONATE-2, LUČA-1, SO-131).

## Motor orbital

Implementação própria de SGP4/SDP4 (Vallado et al., *Revisiting Spacetrack Report #3*), validada contra os vetores de teste oficiais (órbitas próximas, ressonantes de 12 h e geoestacionárias) em `core/src/test`.

## Compilar

Requer JDK 17 e Android SDK 36.

```
./gradlew :core:test          # testes do motor orbital
./gradlew :app:assembleDebug  # APK em app/build/outputs/apk/debug
```

O GitHub Actions compila e publica o APK em cada push/PR (aba *Actions* › artefato `pt2vhf-sattool-apk`) e, com a chave nos secrets, o bundle para a Google Play (artefato `pt2vhf-sattool-aab`). Veja [docs/google-play.md](docs/google-play.md) e a [política de privacidade](PRIVACY.md).

## Chave de assinatura (para atualizar o app por cima)

O CI assina o APK de release com a chave guardada nos *secrets* do repositório:

| Secret | Conteúdo |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | arquivo `.jks` em Base64 |
| `SIGNING_PASSWORD` | senha da keystore e da chave |
| `SIGNING_KEY_ALIAS` | alias da chave (ex.: `pt2vhf`) |

Gerar a chave (uma vez, guarde o arquivo e a senha em local seguro):

```
keytool -genkeypair -keystore pt2vhf.jks -alias pt2vhf -keyalg RSA -keysize 4096 -validity 36500
# Linux/macOS:  base64 -w0 pt2vhf.jks > pt2vhf.b64   (macOS: base64 -i pt2vhf.jks -o pt2vhf.b64)
# Windows (PowerShell): [Convert]::ToBase64String([IO.File]::ReadAllBytes("pt2vhf.jks")) | Out-File pt2vhf.b64
```

Cadastre em *Settings › Secrets and variables › Actions › New repository secret*. Sem os secrets, o build usa uma chave temporária.

## Fontes de dados

- Elementos orbitais: [CelesTrak](https://celestrak.org) (grupos amateur, stations, visual, weather, cubesat, science)
- Transmissores: [SatNOGS DB](https://db.satnogs.org)
- Mapas: © colaboradores do [OpenStreetMap](https://www.openstreetmap.org/copyright)
