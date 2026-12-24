plugins {
    id("com.android.application") version "9.3.1" apply false
    id("com.android.library") version "9.3.1" apply false
    // AGP compiles Kotlin itself; this only pins the compiler version it uses.
    id("org.jetbrains.kotlin.android") version "2.4.20" apply false
}
