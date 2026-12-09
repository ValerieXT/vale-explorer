# Shizuku.newProcess dipanggil lewat refleksi (Root.kt).
-keep class rikka.shizuku.Shizuku { *; }
-keep class rikka.shizuku.ShizukuRemoteProcess { *; }

# ADB bawaan (Kadb): provider kripto dan Conscrypt dimuat lewat refleksi.
-keep class com.flyfishxu.kadb.** { *; }
-keep class com.flyfish233.** { *; }
-keep class org.bouncycastle.** { *; }
-keep class org.lsposed.hiddenapibypass.** { *; }
-dontwarn org.bouncycastle.**
-dontwarn org.conscrypt.**
-dontwarn javax.naming.**

# 7-Zip-JBinding: kode native memanggil kelas dan callback Java lewat nama.
-keep class net.sf.sevenzipjbinding.** { *; }
-keep class * implements net.sf.sevenzipjbinding.IArchiveExtractCallback { *; }
-keep class * implements net.sf.sevenzipjbinding.IOutCreateCallback { *; }
-keep class * implements net.sf.sevenzipjbinding.IArchiveOpenCallback { *; }
-keep class * implements net.sf.sevenzipjbinding.ISequentialOutStream { *; }
-keep class * implements net.sf.sevenzipjbinding.ISequentialInStream { *; }
