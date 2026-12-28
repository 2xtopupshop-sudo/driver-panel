# 2X DRIVER

An Android demo UI based on the supplied `load-driver.html` design.

This app does not load kernel drivers, execute shell commands, request root access, or request Android permissions. Its buttons only update the on-screen demo terminal.

## Build

The GitHub Actions workflow builds a debug APK and publishes it as the `2x-driver-demo-apk` artifact.

To build locally with Android SDK 35, JDK 17, and Gradle 8.9 installed:

```sh
gradle :app:assembleDebug
```
