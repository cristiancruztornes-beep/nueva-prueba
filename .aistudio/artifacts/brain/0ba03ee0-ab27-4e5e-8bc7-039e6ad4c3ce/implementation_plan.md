# XProto: Rediseño estético AMOLED Neón Cyan

Esta actualización transforma toda la experiencia visual de **XProto** hacia una consola de red de alto contraste en **AMOLED negro puro (`#000000`) con acentos neón cyan**, incorporando un **orbe central animado con pulso en vivo** en la pestaña **Túnel** y una **barra de navegación inferior flotante tipo píldora**, manteniendo intacta toda la lógica XMPP, WebRTC y `VpnService`.

## Decisiones confirmadas

> [!IMPORTANT]
> Preferencias estéticas confirmadas para el rediseño:
>
> - **Estilo visual:** **AMOLED negro puro** (`#000000`) con superficies carbón profundas y acentos **neón cyan** (`#00F5D4`) y azul hielo (`#38BDF8`).
> - **Panel principal de Túnel:** **Orbe central animado** con anillos orbitales, pulso radial en vivo, cronómetro de sesión y estado del handshake integrado.
> - **Navegación inferior:** **Barra flotante tipo píldora estilizada** suspendida sobre el borde inferior con indicadores animados y soporte completo de márgenes seguros (`WindowInsets`).

## 1. Visión estética y experiencia visual

El objetivo es que la app se sienta como un instrumento técnico de precisión diseñado específicamente para pantallas OLED: fondo negro real para máximo contraste, bordes sutiles de `1 dp` con brillo selectivo solo donde ocurre la acción, tipografía técnica (`Space Grotesk` + `JetBrains Mono` con cifras tabulares) y transiciones elásticas suaves.

### Paleta y atmósfera AMOLED

- **Fondo base:** Negro puro (`#000000`) con un halo radial sutil cyan (`6–10%` de opacidad) detrás del área superior del orbe y tarjetas clave.
- **Superficies en capas:** Tarjetas en gris carbón profundo (`#090D12` / `#10161F`) y bloques de código/XML en negro abisal (`#05070A`) con bordes finos (`#1A2634` en reposo y neón cyan translúcido cuando están activos).
- **Acentos semánticos:**
  - **Neón Cyan (`#00F5D4`):** Conexión VPN activa, botón principal del orbe, serie `TX` del gráfico y pestaña seleccionada.
  - **Azul Hielo (`#38BDF8`):** Negociación WebRTC/TLS, serie `RX` del gráfico y stanzas entrantes.
  - **Ámbar Láser (`#FBBF24`) / Coral (`#FB7185`):** Advertencias TLS (`verify=False`), alertas de timeout y botón de desconexión/errores.
- **Modo claro refinado:** El botón superior de tema seguirá permitiendo alternar a un modo claro limpio de laboratorio si el usuario lo prefiere.

## 2. Nuevo Orbe Central Animado y Pestaña Túnel

La pestaña **Túnel** abrirá directamente con una composición centrada en el orbe de conexión, dejando la telemetría viva y los controles rápidos inmediatamente visibles:

```text
┌──────────────────────────────────────────────────────────┐
│  [XProto]  ● VPN ACTIVA                         [Tema]   │
├──────────────────────────────────────────────────────────┤
│                   ╭ ─ ─ ─ ─ ─ ─ ─ ─ ╮                    │
│                 ╭─   ╭───────────╮   ─╮  ← anillos       │
│                 │    │    ⏻     │    │    orbitales y   │
│                 │    │  ACTIVA   │    │    pulso neón    │
│                 │    │  00:14:32 │    │                  │
│                 ╰─   ╰───────────╯   ─╯                  │
│                   ╰ ─ ─ ─ ─ ─ ─ ─ ─ ╯                    │
│         [●AUTH]──[●XMPP]──[●CALL]──[●RTC]──[●DC]──[●VPN] │
│         Túnel activo con 535xxxxxxx (TURN relay)         │
│         [ Enviar PING ]        [ Desconectar VPN ]       │
│                                                          │
│   ┌────────┐ ┌────────┐ ┌────────┐ ┌────────┐            │
│   │ TX 12K │ │ RX 84K │ │ STRM 3 │ │ RTT 42 │            │
│   └────────┘ └────────┘ └────────┘ └────────┘            │
│   ┌──────────────────────────────────────────────────┐   │
│   │  Gráfico en vivo 60 s (curvas suaves neón)       │   │
│   └──────────────────────────────────────────────────┘   │
│                                                          │
│      ╭────────────────────────────────────────────╮      │
│      │  (Túnel)   Conexión   Msj   IQ/TURN   Log  │      │
│      ╰────────────────────────────────────────────╯      │
└──────────────────────────────────────────────────────────┘
```

### Comportamiento del orbe según estado

- **Inactivo (`IDLE`):** Orbe oscuro con borde neón tenue, ícono de encendido y etiqueta `CONECTAR`; al tocarlo inicia el flujo `VpnService.prepare()` y conecta al servidor.
- **Conectando (`AUTH` → `XMPP` → `CALL` → `RTC` → `DC`):** Anillo exterior segmentado girando suavemente en azul hielo/cyan con la etapa actual visible bajo el orbe y botón para cancelar.
- **Activo (`ACTIVE`):** Ondas de pulso radiales continuas en neón cyan, cronómetro en vivo (`HH:MM:SS`), acceso directo a **Enviar PING** y **Desconectar**, y tarjetas de métricas iluminadas.
- **Error (`ERROR`):** Halo coral suave con el mensaje de diagnóstico legible debajo del stepper para reintentar con un toque.

## 3. Barra de navegación flotante tipo píldora y pulido global

- **Barra flotante estilizada:** Píldora redondeada (`32.dp`) suspendida sobre el borde inferior (`navigationBarsPadding()` + margen lateral), con fondo translúcido oscuro (`#0B1017`), borde luminoso de `1 dp`, indicador activo tipo cápsula en neón cyan suave (`animateColorAsState` / `spring()`) e insignias de mensajes sin leer. En pantallas anchas o tablets (`>= 840.dp`) se conserva un `NavigationRail` a juego en AMOLED negro.
- **Despeje automático de contenido:** Todos los listados desplazables y el compositor de **Mensajes** recibirán relleno inferior calculado para que ninguna tarjeta, código o campo de texto quede tapado detrás de la barra flotante.
- **Consistencia en las 5 pestañas:**
  - **Barra superior personalizada:** Emblema geométrico de marca `XProto` junto al título en `Space Grotesk` y píldora de estado compacta.
  - **Conexión:** Tarjeta principal estilizada con brillo AMOLED, campo JID compacto y secciones desplegables más limpias.
  - **Mensajes:** Burbujas estilizadas con borde cyan para mensajes salientes `<m>` y gris carbón para entrantes, más chips rápidos de JID recientes.
  - **IQ / TURN y Registro:** Controles segmentados estilizados, bloques de código en negro abisal (`#05070A`) y etiquetas cromáticas de nivel (`TX`, `RX`, `AUTH`, `TLS`, `ERR`).

## 4. Arquitectura de componentes visuales

```text
┌───────────────────────────────────────────────────────────┐
│  Tema AMOLED Neón Cyan (ColorScheme + Shapes + Brushes)   │
└──────────────┬────────────────────────────┬───────────────┘
               │                            │
               ▼                            ▼
┌──────────────────────────────┐  ┌─────────────────────────┐
│    Contenedor Principal      │  │   Componentes de UI     │
│  • TopBar con marca XProto   │  │  • TunnelOrbHero        │
│  • Fondo radial AMOLED       │  │    (Canvas + animaciones│
│  • FloatingPillNavBar        │  │     + cronómetro vivo)  │
│    (píldora flotante + rail) │  │  • MetricTile & Stepper │
└──────────────┬───────────────┘  │  • TrafficChartCard     │
               │                  │  • ConsoleCard & Badges │
               ▼                  └─────────────────────────┘
┌───────────────────────────────────────────────────────────┐
│  5 Pestañas alineadas (Túnel, Conexión, Msj, IQ, Logs)    │
│  Conectadas sin cambios al XProtoViewModel y VpnService   │
└───────────────────────────────────────────────────────────┘
```

### Decisiones técnicas clave

- **Animaciones ligeras con Compose:** Todo el orbe, los anillos rotatorios y las ondas de pulso se dibujarán en `Canvas` con `rememberInfiniteTransition` (únicamente activas cuando la app está visible en pantalla y según el estado), sin sobrecargar la CPU ni la batería del `VpnService`.
- **Cero regresiones funcionales:** No se modifican el protocolo XMPP, WebRTC, framing binario ni `ToDusVpnService`; la capa visual consume exactamente el mismo `XProtoUiState`.

### Verificación prevista

- Compilación completa del APK (`compile_applet`) y ejecución de todas las pruebas unitarias (`./gradlew :app:testDebugUnitTest`).
