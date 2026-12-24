# Gráficos de tráfico TX / RX en tiempo real en la pestaña Túnel

Esta mejora añade un panel interactivo de telemetría en tiempo real dentro de la pestaña **Túnel** para visualizar el tráfico real que circula por el `VpnService` (`todus-vpn`), con una ventana deslizante de **60 segundos**, **curvas suaves rellenas** y un **selector entre velocidad instantánea y bytes totales acumulados**.

## Decisiones confirmadas

> [!IMPORTANT]
> Preferencias confirmadas antes de implementar:
>
> - **Selector de métrica:** Control segmentado para alternar al instante entre **Velocidad** (`B/s`, `KB/s`, `MB/s`) y **Totales** acumulados (`B`, `KB`, `MB`).
> - **Ventana y estilo:** Historial deslizante de los **últimos 60 segundos** dibujado con **curvas suaves rellenas** (gradientes translúcidos) en verde menta (`TX`) y azul diagnóstico (`RX`).

## 1. Resumen y objetivo

Actualmente la pestaña **Túnel** muestra únicamente los contadores numéricos de bytes enviados (`TX`) y recibidos (`RX`). Con este panel gráfico podrás confirmar visualmente de un vistazo:

- Si el túnel está moviendo tráfico real o está en reposo.
- Picos de subida (`TX`) y bajada (`RX`) durante pruebas TCP (`OPEN`) o navegación normal por el dispositivo.
- La evolución acumulada de datos transferidos desde que se inició la sesión VPN.

## 2. Experiencia de usuario y diseño visual

El nuevo módulo se integrará justo debajo de la fila de métricas (**TX / RX / STREAMS / RTT**) en la pestaña **Túnel**, respetando el estilo **Precision Network Console**.

```text
┌──────────────────────────────────────────────────────────────────────┐
│  Tráfico en tiempo real (60 s)             [Velocidad] [Totales]     │
│                                                                      │
│  ● TX  12.4 KB/s  (pico 48.2 KB/s)    ● RX  84.1 KB/s (pico 210 KB/s)│
│                                                                      │
│  250 KB/s ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ ─ │
│                                        ╭───╮                         │
│  125 KB/s ─ ─ ─ ─ ─ ─ ─ ─ ╭────╮──────╯   ╰──╮    RX (azul relleno)  │
│                       ╭───╯    ╰──╮           ╰───╮                  │
│    0 B/s  ────────────╯───────────╰───────────────╰── TX (menta)     │
│           -60s            -40s            -20s               ahora   │
│                                                                      │
│  [Reiniciar historial]                        Muestreo: 1 muestra/s  │
└──────────────────────────────────────────────────────────────────────┘
```

### Detalles visuales y estados

- **Paleta semántica:** `TX` (enviados) usa el acento principal **verde menta** (`primary`) y `RX` (recibidos) usa **azul diagnóstico** (`secondary`), con rellenos degradados de `28%` de opacidad arriba hasta `0%` en la línea base.
- **Interacción y filtros:** Selector segmentado **Velocidad / Totales**, chips de leyenda clicables para **mostrar u ocultar TX o RX** individualmente, y botón compacto para limpiar el historial del gráfico sin desconectar el túnel.
- **Estado en reposo / sin conexión:** Si el túnel aún no está activo, el gráfico conserva una línea base limpia con cuadrícula sutil y una nota discreta indicando que el muestreo comienza al conectar la VPN (o conserva la última curva de la sesión anterior hasta reiniciar).
- **Adaptación de escala automática:** El eje vertical ajusta su techo dinámicamente con un margen superior de `15%` y etiquetas legibles en `JetBrains Mono` (`B/s`, `KB/s`, `MB/s` o `B`, `KB`, `MB`).
- **Accesibilidad:** Todos los botones, chips de serie y selector respetan áreas táctiles mínimas de `48.dp`, `contentDescription` claros y contraste alto tanto en tema oscuro como en tema claro.

## 3. Decisiones clave y compromisos técnicos

- **Renderizado nativo con Jetpack Compose `Canvas`:**
  - *Enfoque elegido:* Componente de gráfico personalizado usando `Canvas`, `Path.cubicTo` (curvas suaves Bézier) y degradado vertical `Brush.verticalGradient`.
  - *Por qué:* Cero dependencias nuevas (mantiene el APK ligero y evita riesgos de compatibilidad), renderizado fluido a 60 fps y control total sobre cuadrícula, etiquetas en `JetBrains Mono` y soporte de tema claro/oscuro.
  - *Alternativas descartadas:* Librerías de gráficos de terceros innecesarias para un monitor de series temporales de dos canales con ventana fija de 60 muestras.
- **Muestreo de 1 Hz dentro de `ToDusVpnService`:**
  - *Enfoque elegido:* Una corrutina ligera en el propio servicio VPN toma una muestra cada `1000 ms` leyendo los contadores reales de `TunPacketBridge` (`bytesTx`, `bytesRx`), calcula la tasa instantánea en bytes/segundo (`deltaBytes / deltaSegundos`) y conserva un buffer circular inmutable de máximo **60 muestras** publicado en `TunnelRuntimeBus`.
  - *Por qué:* Al vivir en el servicio en primer plano, el gráfico sigue registrando tráfico incluso si cambias de pestaña o minimizas la app, y al volver a **Túnel** ya ves los últimos 60 segundos reales sin saltos.

## 4. Arquitectura técnica y flujo de datos

```text
┌─────────────────────────────┐      muestreo cada 1 s       ┌──────────────────────────────┐
│      TunPacketBridge        ├─────────────────────────────►│   Loop de telemetría (1 Hz)   │
│  bytesTx / bytesRx reales   │  (delta TX/s, delta RX/s,    │   en ToDusVpnService         │
└─────────────────────────────┘   totales acumulados)        └──────────────┬───────────────┘
                                                                            │ List<TrafficSample>
                                                                            │ (buffer máx. 60)
                                                                            ▼
                                                             ┌──────────────────────────────┐
                                                             │       TunnelRuntimeBus       │
                                                             │   StateFlow<TunnelState>     │
                                                             └──────────────┬───────────────┘
                                                                            │ collectAsStateWithLifecycle
                                                                            ▼
                                                             ┌──────────────────────────────┐
                                                             │    XProtoViewModel + UI      │
                                                             │  TrafficChartCard (Canvas)   │
                                                             │  • Modo: Velocidad / Totales │
                                                             │  • Toggle series TX / RX     │
                                                             │  • Botón limpiar historial   │
                                                             └──────────────────────────────┘
```

### Modelo de datos y operaciones

- **Muestra de tráfico (`TrafficSample`):** Marca de tiempo (`timestampMs`), velocidad de subida (`txRateBps`), velocidad de bajada (`rxRateBps`), bytes totales enviados (`totalTxBytes`) y recibidos (`totalRxBytes`).
- **Estado en `TunnelState`:** Lista `trafficHistory` (hasta 60 muestras), además de picos calculados al vuelo (`peakTxRateBps`, `peakRxRateBps`).
- **Modo de visualización en la interfaz:** Enum `TrafficChartMode` (`RATE`, `TOTAL`) más interruptores locales `showTx` y `showRx`, y acción `clearTrafficHistory()`.
- **Reinicio limpio:** Al iniciar una nueva sesión VPN se reinicia el historial de telemetría; al desconectar se detiene el muestreo conservando la última curva hasta que el usuario limpie o reconecte.

### Plan de verificación

- Pruebas unitarias en JVM para la lógica de cálculo de tasas (`B/s`, delta por tiempo real), mantenimiento del buffer deslizante de 60 muestras, cálculo de picos/escala máxima y formateo compacto de unidades (`B`, `KB`, `MB`, `B/s`, `KB/s`, `MB/s`).
- Compilación completa del APK (`compile_applet`) y ejecución de `./gradlew :app:testDebugUnitTest`.
