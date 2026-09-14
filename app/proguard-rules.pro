# Room
-keep class * extends androidx.room.RoomDatabase
-dontwarn androidx.room.paging.**

# Hilt / Dagger
-keepclassmembers,allowobfuscation class * { @javax.inject.Inject <init>(...); }

# dav4jvm
-keep class at.bitfire.dav4jvm.** { *; }

# Kotlin Coroutines
-dontwarn kotlinx.coroutines.flow.**

# Coil
-keep class coil.** { *; }

# JNI 符号由包名与类名绑定，release 不可改名。
-keep class com.example.minicpm_v_demo.LlamaEngine { *; }
