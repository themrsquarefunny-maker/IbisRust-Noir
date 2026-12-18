# Native methods are referenced from JNI; keep their names in release builds.
-keepclasseswithmembernames,includedescriptorclasses class com.ibisrust.noir.data.NativeBridge {
    native <methods>;
}
