# Development checks

Run the host-side checks from the repository root:

```sh
python3 tools/verify.py
```

The script validates the Android project shape and compiles/runs the native raster
tests with a host C++ compiler. It does not replace an Android Gradle build or an
on-device drawing test. To run only the structural checks, use `--skip-raster`.

The Android project uses no runtime third-party libraries. JUnit is included only
for local Kotlin history tests when a Gradle/Android development environment is
available.
