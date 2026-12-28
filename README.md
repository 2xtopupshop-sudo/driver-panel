# 2X DRIVER

An Android device utility UI based on the supplied `load-driver.html` design.

The app bundles kernel-matched `paradise` driver scripts for 5.10, 5.15, 6.1, 6.6, and 6.12 kernels. Loading requires an already-rooted device and an explicit tap on **LOAD MATCHED DRIVER**. The app verifies the module through `/proc/modules`; it does not reboot or issue reboot commands.

## Build

The GitHub Actions workflow builds a debug APK and publishes it as the `2x-driver-demo-apk` artifact.

To build locally with Android SDK 35, JDK 17, and Gradle 8.9 installed:

```sh
gradle :app:assembleDebug
```
