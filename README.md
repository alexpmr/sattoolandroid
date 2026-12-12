# PT2VHF Sat Tool for Android

Rastreamento de satélites para radioamadores, em Kotlin + Jetpack Compose. Site: [www.PT2VHF.com](https://www.pt2vhf.com)
Satellite tracking for radio amateurs (English UI included; the app follows the phone language).

## Recursos (v0.1)

- **Indicativo obrigatório** no primeiro uso (validado).
- **Busca e categorias**: pesquise por nome ou número NORAD e navegue por categoria (radioamador, estações espaciais, mais brilhantes, meteorológicos, CubeSats, científicos), também como filtro na lista de passagens.
- **Passagens**: próximas passagens dos favoritos (ou de todos os satélites) em 48 h, com contagem regressiva, elevação máxima, direção AOS → LOS e indicação de passagem **visível** a olho nu (satélite iluminado com o observador no escuro).
- **Rastreamento ao vivo**: azimute, elevação, distância, velocidade radial, altitude, ponto subsatélite, iluminado/eclipse e gráfico polar da passagem.
- **Doppler**: frequências de subida e descida corrigidas a cada segundo, a partir do banco SatNOGS DB (inclui transponders lineares e invertidos).
- **Mapa** (OpenStreetMap): posição dos favoritos, traço no solo e área de cobertura.
- **Apontamento de antena**: bússola + GPS + sensores; mostra quanto girar e quanto subir, com vibração ao acertar o alvo. Use a câmera traseira ou o topo do celular como referência (dá para prender o celular na gôndola da antena).
- **Alarmes** de passagem dos favoritos (notificação X minutos antes do AOS, filtro por elevação).
- **Log de QSOs**: registro rápido durante a passagem, exportação **ADIF** (PROP_MODE=SAT, SAT_NAME) para LoTW via TQSL, e envio ao **logbook do QRZ.com** pela API.
- Localização por GPS ou manual; padrão: Brasília (PT2).

Próximas etapas: realidade aumentada com a câmera, recepção de SSTV da ISS, controle de rádio/rotor.

## Motor orbital

Implementação própria de SGP4/SDP4 (Vallado et al., *Revisiting Spacetrack Report #3*), validada contra os vetores de teste oficiais (órbitas próximas, ressonantes de 12 h e geoestacionárias) em `core/src/test`.

## Compilar

Requer JDK 17 e Android SDK 35.

```
./gradlew :core:test          # testes do motor orbital
./gradlew :app:assembleDebug  # APK em app/build/outputs/apk/debug
```

O GitHub Actions compila e publica o APK em cada push/PR (aba *Actions* › artefato `pt2vhf-sattool-apk`).

## Fontes de dados

- Elementos orbitais: [CelesTrak](https://celestrak.org) (grupos amateur, stations, visual, weather, cubesat, science)
- Transmissores: [SatNOGS DB](https://db.satnogs.org)
- Mapas: © colaboradores do [OpenStreetMap](https://www.openstreetmap.org/copyright)
