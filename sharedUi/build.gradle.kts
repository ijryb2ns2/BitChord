import org.jetbrains.kotlin.gradle.dsl.JvmTarget

/*
 * The Compose UI both applications draw from — the player first.
 *
 * Library versions follow the Compose Multiplatform release the plugin itself
 * ships (CMP 1.10.3 -> androidx 1.10.x), including its *tested* Material3
 * pairing: material3 1.10.0-alpha05 (see the v1.10.3 release notes table).
 * material3 1.7.3 + ui/foundation 1.10.3 compiled and linked but aborted at
 * launch on iOS — Kotlin/Native's partial linkage turns symbols the newer
 * generation removed into runtime throwIrLinkageError stubs, so MaterialTheme
 * from the 1.7 line died calling into a 1.10 ui/foundation on the first
 * frame. On Android the org.jetbrains coordinates resolve through to androidx
 * artifacts, so the root build.gradle.kts force() block pins material3 back
 * to compose-bom:2024.12.01's version — depending on this module never moves
 * the phone's Compose. The desktop resolves its own newer versions over these
 * at the top of its graph.
 *
 * The pin is the *Android* anchor only. On the JVM it is a floor, not a
 * ceiling — and there it matters which version compiles this module, because
 * the desktop resolves ui-desktop 1.12.0 / skiko 0.150.x at runtime. Skia's
 * Matrix33 became an inline float[9] between skiko 0.9 and 0.15
 * (`makeTranslate` went from returning a Matrix33 to a name-mangled float[]
 * overload), so bytecode compiled against 0.9 linked its object call and
 * crashed with NoSuchMethodError on the desktop the first time a lyric line
 * grew. Compiling the module against the version the desktop actually
 * resolves keeps the compile-time link and the runtime link the same.
 */
val cmp = "1.10.3"

/** What the desktop graph resolves; see the comment above. */
val CMP_DESKTOP =
    // Haze 1.7.x, which the Windows build uses, was compiled
    // against a ShaderBrush.createShader that returns skia's Shader; 1.12 changed that return
    // type, so on 1.12 every blur dies with NoSuchMethodError. Windows stays on the plugin's
    // own 1.10.3 / skiko 0.9; only Linux moves to 1.12.
    if (System.getProperty("os.name").contains("Windows", ignoreCase = true)) "1.10.3" else "1.12.0"

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
    id("org.jetbrains.compose")
    id("org.jetbrains.kotlin.plugin.compose")
    id("org.jetbrains.kotlin.plugin.serialization")
}

kotlin {
    androidTarget {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    jvm {
        compilerOptions {
            jvmTarget.set(JvmTarget.JVM_17)
        }
    }

    // The iOS app's UI target — same arm64-only rationale as :shared's (see
    // that block): InnerTubeX publishes iosArm64/iosSimulatorArm64, and the
    // .ipa is built on Apple Silicon runners.
    iosArm64 {
        binaries.framework {
            baseName = "sharedUi"
            isStatic = true
        }
    }
    iosSimulatorArm64 {
        binaries.framework {
            baseName = "sharedUi"
            isStatic = true
        }
    }

    applyDefaultHierarchyTemplate()

    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    sourceSets {
        // The UI now lives in commonMain so the iOS target compiles the same
        // tree; androidMain/jvmMain keep only the actuals for the expect
        // declarations (BlurredBackdrop, Haptics, StatusBarIcons, ...), and
        // iosMain carries the iOS actuals.
        commonMain.dependencies {
            api(project(":shared"))
            api("org.jetbrains.compose.runtime:runtime:$cmp")
            api("org.jetbrains.compose.foundation:foundation:$cmp")
            api("org.jetbrains.compose.animation:animation:$cmp")
            api("org.jetbrains.compose.ui:ui:$cmp")
            api("org.jetbrains.compose.material3:material3:1.10.0-alpha05")
            // Last published icons artifact: JetBrains stopped material-icons
            // with the androidx M2 icons EOL, so no 1.10.x exists. The M2
            // material klib it drags in is linked but never executed (only the
            // ImageVector builders run, and those are pure ui-graphics).
            api("org.jetbrains.compose.material:material-icons-extended:1.7.3")

            // SF Symbols port (KMP: android/jvm/ios/js/wasm). isTransitive=false
            // so its Compose version never meets ours — the ImageVector builders
            // use nothing the app's own Compose lacks.
            implementation("com.github.cosmictaserdev-creator.Jetpack_SF_Symbols:sfsymbols:1.1.1") {
                isTransitive = false
            }
            api("org.jetbrains.compose.components:components-resources:$cmp")
            api("org.jetbrains.androidx.lifecycle:lifecycle-runtime-compose:2.8.4")
            api("io.coil-kt.coil3:coil-compose:3.1.0") // 3.1.0 moved coil3.transform.Transformation to commonMain (androidMain-only before)
            api("dev.chrisbanes.haze:haze:1.3.1")
            api("dev.chrisbanes.haze:haze-materials:1.3.1")
            implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
        }
        // Compiled against what the desktop actually resolves, not the phone's
        // pin — see the CMP_DESKTOP comment at the top of this file. Skia's
        // Matrix33 changed shape between skiko 0.9 and 0.15, and bytecode built
        // against 0.9 NoSuchMethodError'd the desktop's 0.15 at draw time.
        val iosMain by getting {
            dependencies {
                // Artwork transport on Apple targets: Coil's Ktor fetcher
                // over the Darwin engine (the OkHttp fetcher is Android's,
                // registered in BitChordApplication). Without it every
                // AsyncImage fails on iOS and draws nothing — covers and
                // the account avatar alike. Registered explicitly in
                // MainViewController.
                api("io.coil-kt.coil3:coil-network-ktor3:3.1.0")
                api("io.ktor:ktor-client-darwin:3.5.2")
            }
        }
        jvmMain.dependencies {
            api("org.jetbrains.compose.ui:ui-desktop:$CMP_DESKTOP")
        }
        jvmTest.dependencies {
            implementation(kotlin("test"))
            implementation("junit:junit:4.13.2")
        }
        androidMain.dependencies {
            // The phone's own versions, so nothing here moves them.
            implementation("androidx.activity:activity-compose:1.9.3")
            implementation("androidx.core:core-ktx:1.15.0")
            implementation("androidx.appcompat:appcompat:1.7.0")
            implementation("androidx.palette:palette-ktx:1.0.0")
        }
    }
}

android {
    namespace = "com.music.bitchord.sharedui"
    compileSdk = 36
    defaultConfig {
        minSdk = 26
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "com.music.bitchord.sharedui.resources"
    generateResClass = always
}
