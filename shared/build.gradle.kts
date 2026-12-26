import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    id("org.jetbrains.kotlin.multiplatform")
    id("com.android.library")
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

    // Apple targets for the iOS app. arm64 device + arm64 simulator only:
    // InnerTubeX publishes exactly these two iOS variants (its CI runs
    // compileKotlinIosArm64/compileKotlinIosSimulatorArm64), and every runner
    // that builds the .ipa is Apple Silicon, so an x64 simulator target would
    // buy nothing and lose the dependency.
    iosArm64()
    iosSimulatorArm64()

    // shared declares expect *classes* (AtomicLong, PlatformLock,
    // ConcurrentHashMap) for the platform layer — same flag as :sharedUi.
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }

    // Android and desktop are both JVM, but the default hierarchy gives them no source set in
    // common.
    applyDefaultHierarchyTemplate()

    sourceSets {
        val jvmSharedMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                // Compile-only: the two applications supply the runtime artifact themselves.
                compileOnly("com.microsoft.onnxruntime:onnxruntime:1.20.0")
                // The network stack the lyrics providers and the YouTube Music
                // client run on, at the phone's versions — both applications
                // now call the same code, so they resolve the same libraries.
                api("io.ktor:ktor-client-core:3.5.2")
                api("io.ktor:ktor-client-okhttp:3.5.2")
                api("io.ktor:ktor-client-websockets:3.5.2")
                api("io.ktor:ktor-client-content-negotiation:3.5.2")
                api("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
                api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                api("org.jsoup:jsoup:1.22.2")
                // YouTube stream resolution, as the phone does it: InnerTubeX's
                // client catalog and cipher tiers, NewPipe as the fallback. NewPipe
                // is compile-only because the phone ships a trimmed jar of it.
                api("com.github.MetrolistGroup.innertubex:innertubex:v0.14.0")
                compileOnly("com.github.TeamNewPipe:NewPipeExtractor:v0.26.3")
            }
        }
        androidMain.get().dependsOn(jvmSharedMain)
        jvmMain.get().dependsOn(jvmSharedMain)

        // Ktor's core, and the pieces every platform's HTTP code needs, move to
        // commonMain so the innertube/lyrics/proxy sources can sit where the iOS
        // target can see them: the client *code* is multiplatform, only the
        // engine below it differs. The JVM source set keeps the OkHttp engine
        // (same instance ExoPlayer streams through — see Http); iosMain gets the
        // Darwin engine, URLSession underneath.
        commonMain.dependencies {
            // Models in this module intentionally have no Android or Compose dependency.
            implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
            // Dates for the Replay buckets (java.time is not on Kotlin/Native)
            // and file storage for the same (kotlinx-io, already ktor's I/O layer).
            api("org.jetbrains.kotlinx:kotlinx-datetime:0.8.0")
            api("org.jetbrains.kotlinx:kotlinx-io-core:0.9.3")
            api("io.ktor:ktor-client-core:3.5.2")
            api("io.ktor:ktor-client-websockets:3.5.2")
            api("io.ktor:ktor-client-content-negotiation:3.5.2")
            api("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
            // ContentEncoding, which the vendored InnerTubeX asks through.
            api("io.ktor:ktor-client-encoding:3.5.2")
            api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
        }
        // Vendored InnerTubeX/QuackJS common sources: their expect/actual
        // pairs need the same two-level shape upstream has, with the actuals
        // in iosMain — one flat source set is an error.
        val ixNativeMain by creating {
            dependsOn(commonMain.get())
            dependencies {
                api("io.ktor:ktor-client-core:3.5.2")
                api("io.ktor:ktor-client-content-negotiation:3.5.2")
                api("io.ktor:ktor-client-encoding:3.5.2")
                api("io.ktor:ktor-serialization-kotlinx-json:3.5.2")
                api("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.10.2")
                api("org.jetbrains.kotlinx:kotlinx-serialization-json:1.11.0")
                api("org.jetbrains.kotlinx:kotlinx-io-core:0.9.3")
            }
        }
        val iosMain by getting {
            dependsOn(ixNativeMain)
            dependencies {
                api("io.ktor:ktor-client-darwin:3.5.2")
                // InnerTubeX + QuackJS are vendored as source under iosMain
                // (see com/metrolist/VENDORED.txt there): JitPack's iosArm64
                // variant does not resolve on this target.
            }
        }
        commonTest.dependencies {
            implementation(kotlin("test"))
        }
        jvmTest.dependencies {
            implementation("com.squareup.okhttp3:mockwebserver:5.3.2")
        }
    }
}

android {
    namespace = "com.music.bitchord.shared"
    compileSdk = 36
    // Without a minSdk the library's manifest has no <uses-sdk>, which the
    // manifest merger reads as targetSdk < 4 and answers by granting every app
    // that depends on it READ_PHONE_STATE — a permission nothing here uses.
    defaultConfig {
        minSdk = 26
    }
}
