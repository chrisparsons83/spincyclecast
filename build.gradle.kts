import com.android.build.api.dsl.ApplicationExtension
import io.github.takahirom.roborazzi.RoborazziExtension
import org.gradle.api.tasks.testing.Test
import org.gradle.api.tasks.testing.logging.TestExceptionFormat
import java.io.ByteArrayOutputStream
import java.time.Duration
import javax.inject.Inject

plugins {
    alias(libs.plugins.android.application) apply false
    alias(libs.plugins.android.library) apply false
    alias(libs.plugins.kotlin.jvm) apply false
    alias(libs.plugins.kotlin.compose) apply false
    alias(libs.plugins.kotlin.serialization) apply false
    alias(libs.plugins.android.lint) apply false
    alias(libs.plugins.ksp) apply false
    alias(libs.plugins.room) apply false
    alias(libs.plugins.roborazzi) apply false
    alias(libs.plugins.spotless)
}

// Formatting and import order, checked by ./check and CI; `./check spotlessApply` fixes them.
// The house layout (one parameter per line, grouped arguments, expression
// bodies on their own line) is a judgement call, so ktlint checks imports and
// whitespace and leaves line breaks alone.
val ktlintRules = mapOf(
    // Matches kotlin.code.style=official.
    "ktlint_code_style" to "intellij_idea",
    // Compose screens are PascalCase functions.
    "ktlint_function_naming_ignore_when_annotated_with" to "Composable",
    "ktlint_standard_class-signature" to "disabled",
    "ktlint_standard_function-signature" to "disabled",
    "ktlint_standard_function-expression-body" to "disabled",
    "ktlint_standard_argument-list-wrapping" to "disabled",
    "ktlint_standard_parameter-list-wrapping" to "disabled",
    "ktlint_standard_chain-method-continuation" to "disabled",
    "ktlint_standard_max-line-length" to "disabled",
    "ktlint_standard_blank-line-before-declaration" to "disabled",
    "ktlint_standard_blank-line-between-when-conditions" to "disabled",
    "ktlint_standard_if-else-wrapping" to "disabled",
    "ktlint_standard_multiline-if-else" to "disabled",
)

spotless {
    kotlin {
        target("*/src/**/*.kt")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintRules)
    }
    kotlinGradle {
        target("*.gradle.kts", "*/*.gradle.kts")
        ktlint(libs.versions.ktlint.get()).editorConfigOverride(ktlintRules)
    }
}

// Both apps share one version, worked out from git; only this prefix is edited by hand.
val versionPrefix = "0.1"

/**
 * "<build number> <version name suffix>" for the checkout: the number of commits
 * in the `main` commit it is based on, and, after it, the short commit of a HEAD
 * that isn't on `main` and `-dirty` for uncommitted changes. Empty when git
 * can't tell, as in a shallow clone or a source zip. A ValueSource, so the
 * configuration cache asks git again on every build.
 */
abstract class GitVersion : ValueSource<String, GitVersion.Parameters> {
    interface Parameters : ValueSourceParameters {
        val checkout: DirectoryProperty
    }

    @get:Inject
    abstract val exec: ExecOperations

    override fun obtain(): String {
        // Not a repo of its own (a source zip unpacked inside another one), or cut short.
        if (git("rev-parse", "--show-prefix") != "") return ""
        if (git("rev-parse", "--is-shallow-repository") != "false") return ""
        val base = git("merge-base", "HEAD", "origin/main") ?: return ""
        val head = git("rev-parse", "HEAD") ?: return ""
        val count = git("rev-list", "--count", base) ?: return ""
        val commit = if (head == base) "" else "-" + head.take(7)
        // --no-optional-locks: don't take the index lock from a git command running beside the build.
        val changes = git("--no-optional-locks", "status", "--porcelain", "--untracked-files=no") ?: return ""
        val dirty = if (changes.isEmpty()) "" else "-dirty"
        return "$count $commit$dirty"
    }

    /** What `git [args]` prints, or null if it fails or there is no git. */
    private fun git(vararg args: String): String? = runCatching {
        val output = ByteArrayOutputStream()
        val result = exec.exec {
            workingDir = parameters.checkout.get().asFile
            commandLine("git", *args)
            standardOutput = output
            errorOutput = ByteArrayOutputStream()
            isIgnoreExitValue = true
        }
        output.toString().trim().takeIf { result.exitValue == 0 }
    }.getOrNull()
}

val gitVersion = providers.of(GitVersion::class) { parameters.checkout.set(layout.projectDirectory) }.get()
val buildNumber = gitVersion.substringBefore(' ').toIntOrNull()
if (buildNumber == null) {
    logger.warn("Can't work out the version from git (a shallow clone, or no origin/main?): building as $versionPrefix.0-unknown.")
}
val appVersionCode = buildNumber ?: 1
val appVersionName = buildNumber?.let { "$versionPrefix.$it${gitVersion.substringAfter(' ')}" } ?: "$versionPrefix.0-unknown"

// The one debug key both apps sign with, kept outside the repo (ADR 0005). CI
// writes it here from a secret.
val sharedDebugKeystore = File(System.getProperty("user.home"), ".config/spincyclecast/debug.keystore")

subprojects {
    plugins.withId("com.android.application") {
        extensions.configure<ApplicationExtension> {
            defaultConfig {
                versionCode = appVersionCode
                versionName = appVersionName
            }
            if (sharedDebugKeystore.isFile) {
                // The standard Android debug passwords: the file itself is the secret.
                signingConfigs.getByName("debug") {
                    storeFile = sharedDebugKeystore
                    storePassword = "android"
                    keyAlias = "androiddebugkey"
                    keyPassword = "android"
                }
            } else {
                logger.warn("No $sharedDebugKeystore: signing with this machine's own debug key, so YouTube sign-in won't work.")
            }
        }
    }

    // The README's screenshots, a folder per module: `./check recordRoborazziDebug`
    // records them; nothing compares them.
    val screenshots = rootProject.layout.projectDirectory.dir("docs/screenshots/$name")
    plugins.withId("io.github.takahirom.roborazzi") {
        extensions.configure<RoborazziExtension> { outputDir.set(screenshots) }
    }

    tasks.withType<Test>().configureEach {
        // A test that leaves a ride recording spins on virtual time; fail fast
        // instead of hanging CI or an agent until an outer timeout fires.
        timeout.set(Duration.ofMinutes(5))
        // Print each failing test with its assertion message (no stack trace),
        // also under -q, which logs at quiet level with its own settings. A
        // timeout reports the test it cut off as skipped, so print those too.
        for (logging in listOf(testLogging, testLogging.quiet)) {
            logging.events("failed", "skipped")
            logging.exceptionFormat = TestExceptionFormat.FULL
            logging.showStackTraces = false
        }
    }
}
