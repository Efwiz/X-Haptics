# X-Haptics

A minimal Android haptics playground built with Kotlin, Jetpack Compose and Material 3.

## Included
- Eight tactile pads with Android primitive support checks and waveform fallback.
- Audio file picker and optional Android HapticGenerator integration.
- Independent media volume control.
- Russian/English text-to-haptics character mapping.
- GitHub Actions workflow for a debug APK.

## Build
Requires JDK 17 and Gradle 8.9.

```bash
gradle assembleDebug
```

APK: `app/build/outputs/apk/debug/app-debug.apk`

## Device notes
HapticGenerator availability and primitive support depend on Android and the device vibrator HAL. An audio file does not need to contain a dedicated haptic track for the OS generator to attempt audio-derived haptics. Results vary by device and firmware. RECORD_AUDIO is declared and the app provides a permission button, but live FFT visualization and the 16-step sequencer are not included in this first build.

Minimum platform: Android 12 (API 31). Target API: 34.
