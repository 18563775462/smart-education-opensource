# Flutter + 智慧教育 App 的 R8/ProGuard 规则。
#
# 背景：release 构建此前完全未开启混淆，导致 dex 被拆成 15 个（合计 22.9MB），
# 且类名与接口路径可被反编译还原。开启 R8 后需要显式保留以下通过反射或
# JNI 访问的类，否则运行时会 NoClassDefFoundError / NoSuchMethodError。

# ---------------------------------------------------------------------------
# Flutter 引擎与插件注册
# ---------------------------------------------------------------------------
-keep class io.flutter.** { *; }
-keep class io.flutter.plugins.** { *; }
-dontwarn io.flutter.embedding.**

# Flutter embedding 通过反射查找 GeneratedPluginRegistrant
-keep class io.flutter.plugin.common.** { *; }
-keep class io.flutter.embedding.engine.plugins.** { *; }

# ---------------------------------------------------------------------------
# 应用自身：MethodChannel 处理类与 MainActivity
# ---------------------------------------------------------------------------
# MainActivity 由 AndroidManifest 声明，且被 MethodChannel 回调引用。
-keep class cn.iocoder.yudao.education.** { *; }

# ---------------------------------------------------------------------------
# file_picker_ohos 传递依赖 Apache Tika（MIME 类型识别）
# ---------------------------------------------------------------------------
# Tika 通过 SPI/反射加载 parser 与 mime 探测实现，必须整包保留。
-keep class org.apache.tika.** { *; }
-dontwarn org.apache.tika.**
-dontwarn javax.xml.stream.**
-dontwarn javax.imageio.**
-dontwarn org.osgi.**
-dontwarn aQute.bnd.annotation.**
-dontwarn org.slf4j.**
-dontwarn java.awt.**
-dontwarn javax.swing.**

# ---------------------------------------------------------------------------
# flutter_secure_storage：通过 JNI/反射访问 AndroidKeyStore
# ---------------------------------------------------------------------------
-keep class com.it_nomads.fluttersecurestorage.** { *; }
-dontwarn com.it_nomads.fluttersecurestorage.**

# ---------------------------------------------------------------------------
# 通用：Gson/JSON 反射、注解、泛型签名
# ---------------------------------------------------------------------------
# 保留注解与泛型信息，避免 JSON 反序列化与反射调用失败。
-keepattributes *Annotation*
-keepattributes Signature
-keepattributes InnerClasses
-keepattributes EnclosingMethod
-keepattributes Exceptions

# 保留实现了 Serializable 的类（MethodChannel 传参可能用到）
-keepclassmembers class * implements java.io.Serializable {
    static final long serialVersionUID;
    private static final java.io.ObjectStreamField[] serialPersistentFields;
    !static !transient <fields>;
    private void writeObject(java.io.ObjectOutputStream);
    private void readObject(java.io.ObjectInputStream);
    java.lang.Object writeReplace();
    java.lang.Object readResolve();
}

# 枚举的 values()/valueOf() 通过反射调用
-keepclassmembers enum * {
    public static **[] values();
    public static ** valueOf(java.lang.String);
}

# 保留 Native 方法声明
-keepclasseswithmembernames class * {
    native <methods>;
}

# ---------------------------------------------------------------------------
# 崩溃栈可读性
# ---------------------------------------------------------------------------
# 保留行号，配合 --split-debug-info 可还原 Dart 侧栈。
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile

# ---------------------------------------------------------------------------
# 可选：移除日志（release 下不输出 Log.d/v）
# ---------------------------------------------------------------------------
-assumenosideeffects class android.util.Log {
    public static int v(...);
    public static int d(...);
    public static int i(...);
}
