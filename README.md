# LunaPear

Lower input lag for the Amazon Luna controller on Android and Windows, without the Luna app.

## How the controller connects

- **WiFi ("Cloud Direct")** sends input from the controller through your router to Amazon's
  Luna servers. It is not known to have a mode that sends input to a phone or PC.
- **Bluetooth LE** sends input to the phone or PC.
- **USB-C** sends input to a PC over a data cable.

## Android app

The app does three things:

- **Fast Bluetooth mode** requests Android's shortest connection interval and holds it in the
  background while you play.
- **Report timing** compares the gap between controller reports with the mode off and on.
  It does not measure total input lag.
- **Share report** lists the controller's Bluetooth services, to help find out whether its
  WiFi setup can be used. The app never writes to the controller.

It needs Android 10 or newer. Whether fast mode helps depends on the phone and the controller's
firmware, and it has not yet been tested with a real controller.

## Build

```
./gradlew testDebugUnitTest lintDebug assembleDebug
```

GitHub Actions runs the same command on each push and attaches the APK to the run.
