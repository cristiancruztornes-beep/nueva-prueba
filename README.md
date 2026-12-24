# XProto

Cliente Android XMPP, TURN y túnel WebRTC `rtcvpn` (`VpnService`) compatible con `xproto.py` y `rtcvpn_server.py`.

## Compilar en GitHub Actions

El repositorio incluye el flujo `.github/workflows/android-build.yml`:

1. Sube el proyecto a GitHub.
2. En cada `push` o `pull_request` a `main` / `master` (o manualmente desde la pestaña **Actions → Compilar APK Android → Run workflow**):
   - Instala JDK 21 y Android SDK 37 (`platforms;android-37.0` y `build-tools;37.0.0`).
   - Restaura `debug.keystore` desde `debug.keystore.base64` (o genera uno temporal con `keytool` si no existe).
   - Ejecuta las pruebas unitarias (`:app:testDebugUnitTest`).
   - Compila y sube el artefacto descargable **`XProto-debug-apk`**.

### APK Release firmado (opcional)

Para compilar un APK `release` desde **Run workflow** activando **`build_release`**, configura estos Secrets en **Settings → Secrets and variables → Actions**:

- `RELEASE_KEYSTORE_BASE64`: tu keystore `.jks` (alias `upload`) codificado en Base64.
- `STORE_PASSWORD`: contraseña del keystore.
- `KEY_PASSWORD`: contraseña de la clave `upload`.
