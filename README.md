# Halo Open Controller (Android)

Native Kotlin + Jetpack Compose companion replacement for the **NoiseFit Halo** (`30047`, FW `1.3.0`, Apricot `SEWear` BLE protocol `16186f00`).

## Features Implemented
- **Always-On Foreground BLE Service (`HaloBleService`)** (`connectedDevice`): stays connected in pocket with screen off, auto-reconnects to saved MAC (`F5:FF:FF:21:80:D9`).
- **Apricot 2-Step Serialized Chunking Transport (`HaloGattManager`)**: handles `16186f02` TX & `16186f01` RX state machine safely using Kotlin Coroutine Mutexes.
- **Zero-Dependency `SEWear` Protobuf Codec (`SEWearCodec` / `SEWearCommands`)**:
  - Core Status, Find Watch (`161`), Find Phone Siren Ring (`160`), Time Sync (`48`).
  - **Background Watch Tally Counter** via Watch Music Screen (`192/193/195`) & Camera Shutter (`162/163`) + haptic vibrate on target.
  - **Automatic Phone Notification Relay (`HaloNotificationListener`)** via Android `NotificationListenerService` (`179`).
  - **Offline Fitness & Sleep Sync (`112/113`)**, Live Basic Telemetry (`164/165`), Real-Time HR (`731/733`).
  - **Auto-Weather Responder (`130 -> 128`)**, Watch Face List/Switch (`80/81`), Vibration/DND/Alarm/Screen/Wrist-Wake writers.

## Building an APK
Open `NoiseFitControllerAndroid/` in **Android Studio** (or install OpenJDK 17 + Android SDK CLI tools) and run:
```bash
./gradlew assembleDebug testDebugUnitTest
```
Then install onto your phone via ADB or direct APK install.
