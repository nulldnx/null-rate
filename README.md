# null-rate

Conversor y monitor de tasas de cambio para Android (`Rate`).

## Especificaciones

- **Application ID**: `com.nulldnx.tasa`
- **Versión**: `1.0.0` (`versionCode = 1`)
- **SDK**: `minSdk 21` / `targetSdk 34` / `compileSdk 34`
- **Lenguaje**: Kotlin

## Características

- Consulta y comparación de tasas: **BCV (USD/EUR)**, **USDT (Binance P2P)** y **tasa personalizada** persistente con presets rápidos (`RateRepository.kt`).
- Formateo de montos con separadores de miles.
- Copia rápida con toque y pulsación larga en tasas y montos.
- Tema **claro/oscuro** con icono monocromático minimalista.

## Compilación

```bash
./gradlew assembleDebug
```
