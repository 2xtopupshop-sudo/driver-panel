# 2X DRIVER

An Android device utility UI based on the supplied `load-driver.html` design.

This app requests normal Android runtime permissions, reports basic device information, and checks whether common root indicators are present. It does not execute shell commands, load kernel drivers, or request root privileges.

## Build

The GitHub Actions workflow builds a debug APK and publishes it as the `2x-driver-demo-apk` artifact.

To build locally with Android SDK 35, JDK 17, and Gradle 8.9 installed:

```sh
gradle :app:assembleDebug
```
