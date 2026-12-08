import org.jetbrains.kotlin.gradle.dsl.JvmTarget
import java.util.Properties

plugins {
    id("com.android.application")
    id("kotlin-android")
    id("dev.flutter.flutter-gradle-plugin")
}

// CI may inject environment variables; local developers may use the ignored
// android/key.properties. Never fall back to the development signing key.
val releaseKeyProperties = Properties().apply {
    val propertiesFile = rootProject.file("key.properties")
    if (propertiesFile.isFile) propertiesFile.inputStream().use { load(it) }
}
fun signingValue(environmentName: String, propertyName: String): String? =
    System.getenv(environmentName)?.takeIf { it.isNotBlank() }
        ?: releaseKeyProperties.getProperty(propertyName)?.takeIf { it.isNotBlank() }

val releaseStorePath = signingValue("EDUCATION_ANDROID_KEYSTORE_FILE", "storeFile")
val releaseStorePassword = signingValue("EDUCATION_ANDROID_KEYSTORE_PASSWORD", "storePassword")
val releaseKeyAlias = signingValue("EDUCATION_ANDROID_KEY_ALIAS", "keyAlias")
val releaseKeyPassword = signingValue("EDUCATION_ANDROID_KEY_PASSWORD", "keyPassword")
val releaseStoreFile = releaseStorePath?.let { rootProject.file(it) }
val validateReleaseSigningConfiguration = tasks.register("validateReleaseSigningConfiguration") {
    group = "verification"
    description = "Reject unsigned education release builds without exposing signing secrets."
    doLast {
        val missing = listOf(
            "storeFile / EDUCATION_ANDROID_KEYSTORE_FILE" to releaseStorePath,
            "storePassword / EDUCATION_ANDROID_KEYSTORE_PASSWORD" to releaseStorePassword,
            "keyAlias / EDUCATION_ANDROID_KEY_ALIAS" to releaseKeyAlias,
            "keyPassword / EDUCATION_ANDROID_KEY_PASSWORD" to releaseKeyPassword,
        ).filter { it.second == null }.map { it.first }
        check(missing.isEmpty()) {
            "Release signing is not configured. Set android/key.properties or environment variables: " +
                missing.joinToString() + ". Debug builds do not require these values."
        }
        check(releaseStoreFile?.isFile == true) {
            "Release keystore does not exist. Check storeFile / EDUCATION_ANDROID_KEYSTORE_FILE."
        }
        check(releaseKeyAlias != "androiddebugkey") {
            "The Android debug key cannot be used to sign a release. Configure your release key alias."
        }
    }
}

android {
    namespace = "cn.iocoder.yudao.education"
    compileSdk = 36
    ndkVersion = flutter.ndkVersion

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlin {
        compilerOptions {
            jvmTarget = JvmTarget.JVM_17
        }
    }

    defaultConfig {
        applicationId = "cn.iocoder.yudao.education"
        // You can update the following values to match your application needs.
        // For more information, see: https://flutter.dev/to/review-gradle-config.
        minSdk = flutter.minSdkVersion
        targetSdk = 34
        versionCode = flutter.versionCode
        versionName = flutter.versionName

        // 注意：这里**不要**声明 ndk.abiFilters。
        // Flutter 的 Gradle 插件会遍历所有 buildType 执行
        // `abiFilters.clear()` 再填入 DEFAULT_PLATFORMS（arm/arm64/x64），
        // 而 AGP 语义中 buildType 级会整体覆盖 defaultConfig 级，
        // 所以写在这里是 100% 死代码，还会让人误以为已生效。
        // ABI 控制见 buildTypes.release 内的 ndk 块。
    }

    signingConfigs {
        create("release") {
            storeFile = releaseStoreFile
            storePassword = releaseStorePassword
            keyAlias = releaseKeyAlias
            keyPassword = releaseKeyPassword
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.getByName("release")
            // 开启 R8 代码混淆与资源压缩。
            // 此前 release 未开混淆，dex 被拆成 15 个（合计 22.9MB），
            // 且类名与接口路径可被反编译还原。
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
            )
            // ABI 必须声明在 buildType 级：Flutter 的 Gradle 插件会在
            // buildType 级写入 abiFilters，只有同级声明才能覆盖它。
            // 只保留真机 ABI；x86_64 仅模拟器需要，会额外带入约 22MB 引擎库。
            ndk {
                abiFilters.clear()
                abiFilters += listOf("armeabi-v7a", "arm64-v8a")
            }
        }
        debug {
            // debug 保持不混淆，便于热重载与堆栈排查。
            isMinifyEnabled = false
            isShrinkResources = false
        }
    }

    // -----------------------------------------------------------------------
    // 防止"残缺 ABI 目录"导致的启动崩溃
    //
    // Android 依据 APK 内是否存在 lib/<abi>/ 目录来判定 ABI 兼容性。
    // 若某个 ABI 目录里只有插件自带的 .so（如 libdatastore_shared_counter.so）
    // 而缺少 libflutter.so / libapp.so，该 APK 会在对应设备上被判定为"兼容"、
    // 可以安装，但启动时因加载不到引擎库而崩溃——这比全 ABI 通用包更糟。
    //
    // 这里在打包阶段剔除不打算支持的 ABI 目录，保证"出现的 ABI 目录必定完整"。
    // 与 --target-platform 配合使用：Flutter 只产出指定 ABI 的引擎库，
    // 本规则再兜底清掉依赖带来的零散插件库。
    // -----------------------------------------------------------------------
    packaging {
        jniLibs {
            // 剔除不支持的 ABI 目录（模拟器专用）。
            excludes += setOf("lib/x86/**", "lib/x86_64/**")
            // 剔除"残缺"的 armeabi-v7a 目录：本仓库发布包只出 arm64
            // （Flutter 用 --target-platform=android-arm64 只产出 arm64 引擎库），
            // 但部分插件的 AAR 自带 armeabi-v7a 的 .so，会留下一个只有插件库、
            // 没有 libflutter.so/libapp.so 的目录。Android 据此判定"支持 32 位 ARM"，
            // 结果是在 32 位真机上能安装但启动即崩溃。
            // 需要 32 位支持时，请改用 --split-per-abi 分别出包，不要合并。
            excludes += setOf("lib/armeabi-v7a/**")
        }
    }
}

// Applies to APK and App Bundle tasks, while debug/test configuration stays usable.
tasks.matching { it.name == "preReleaseBuild" || it.name == "validateSigningRelease" }
    .configureEach { dependsOn(validateReleaseSigningConfiguration) }

flutter {
    source = "../.."
}
