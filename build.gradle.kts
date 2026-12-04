import org.gradle.api.tasks.testing.Test
import java.time.Duration

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
}

subprojects {
    tasks.withType<Test>().configureEach {
        // A test that leaves a ride recording spins on virtual time; fail fast
        // instead of hanging CI or an agent until an outer timeout fires.
        timeout.set(Duration.ofMinutes(5))
    }
}
