# JNI: native method names must survive R8.
-keepclasseswithmembernames class * { native <methods>; }
