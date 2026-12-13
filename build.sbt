import org.typelevel.scalacoptions.ScalacOptions
import sbt_jextract.*

Global / onChangedBuildSource := ReloadOnSourceChanges

name := "plutus"

scalaVersion := scala3Version

inThisBuild(
  Seq(
    semanticdbEnabled := true,
    // The definition-order rule from CLAUDE.md's conventions, which
    // `.scalafix.conf` runs over every module.
    scalafixDependencies +=
      "io.github.dhpiggott" %% "scalafix-definition-order" % "0.1.0"
  )
)

lazy val keychain = projectMatrix
  .settings(
    libraryDependencies += "org.typelevel" %%% "cats-effect" % "3.7.1"
  )
  .jvmPlatform(
    scalaVersions = scala3Versions,
    // `jvmPlatform` already prepends `VirtualAxis.jvm`.
    axisValues = Seq.empty,
    // `JextractPlugin` is enabled on the JVM row only: the native row's
    // bindings come from sn-bindgen instead, and each plugin's codegen would
    // otherwise run on a row that has no use for its output.
    configure = _.enablePlugins(JextractPlugin)
      .settings(
        jextractBinaryOneAtATime,
        // Emptied for Test, here and in the three other FFI rows: both
        // JextractPlugin and BindgenPlugin register their codegen under
        // `Compile` *and* `Test`, each reading `<config> / *Bindings`. Nothing
        // consumes the Test-scope output — test sources call the Compile
        // bindings, which are already on their classpath — so all it does is
        // regenerate every binding a second time, concurrently with the
        // Compile run and, for the two rows that generate their header below,
        // writing that header while the other process is reading it.
        //
        // This used to be blamed for sn-bindgen crashing with "Unrecoverable
        // NullPointerException in user thread", but that crash turned out to
        // have nothing to do with concurrency: see `bindgenWithoutCrashRecovery`.
        //
        // It has to be this explicit override rather than scoping the
        // definition below to `Compile`: Test extends Compile in sbt's
        // configuration hierarchy, so `Test / *Bindings` delegates to the
        // Compile value and a Compile-scoped definition is still visible to
        // Test.
        Test / jextractBindings := Seq.empty,
        jextractBindings += {
          val sdkPath = sys.process.Process("xcrun --show-sdk-path").!!.trim
          val managed = (Compile / sourceManaged).value
          val includeDir = managed / "include"
          IO.createDirectory(includeDir)
          Seq("CoreFoundation", "Security").foreach { fw =>
            val link = (includeDir / fw).toPath
            val target = file(
              s"$sdkPath/System/Library/Frameworks/$fw.framework/Headers"
            ).toPath
            if (!java.nio.file.Files.exists(link))
              java.nio.file.Files.createSymbolicLink(link, target)
          }
          val header = managed / "macos.h"
          IO.write(
            header,
            Seq(
              "CoreFoundation/CFNumber.h",
              "CoreFoundation/CFData.h",
              "CoreFoundation/CFDictionary.h",
              "CoreFoundation/CFString.h",
              "Security/SecBase.h",
              "Security/SecItem.h"
            ).map(p => s"#include <$p>\n").mkString
          )
          JextractBinding(header, "macos")
            .withArgs(
              Seq(
                // jextract's bundled libclang is 13.0.0 (still, as of
                // jextract 25), which predates clang defining the TARGET_OS_*
                // macros itself, so the SDK's TargetConditionals.h works them
                // out by asking `__is_target_environment(...)` about each
                // Apple environment it knows. A clang that old answers one it
                // has never heard of by matching it against our own target's
                // unknown environment, so it says yes to every new one. On
                // any SDK with the exclave environments that silently takes
                // the ExclaveKit branch and leaves `TARGET_OS_OSX` 0; on the
                // macOS 26 SDKs that also ask about KernelKit it is an
                // `#error`, so nothing generates: see the guard below for
                // what that looks like. Answering no is what this target
                // means on any clang — arm64-apple-darwin names no
                // environment at all — and it leaves the macabi and
                // simulator questions answered the same way.
                "-D",
                "__is_target_environment(x)=0",
                "-I",
                includeDir.getAbsolutePath,
                "-l",
                ":/System/Library/Frameworks/CoreFoundation.framework/CoreFoundation",
                "-l",
                ":/System/Library/Frameworks/Security.framework/Security",
                // Generate what `Keychain.scala` calls and nothing else,
                // because that is what keeps the generated surface a single
                // class. jextract splits a package it considers large across
                // `macos_h`, `macos_h_1`, `macos_h_2`, … chaining them by
                // inheritance — and Scala does not import a Java class's
                // *inherited* statics, so each class in that chain has to be
                // imported by name. Which one a symbol lands in follows from
                // how many declarations the SDK's headers hold, so left
                // unfiltered that import list is a function of the SDK
                // version: the macOS 26 headers moved `CFRelease` and
                // `kCFBooleanTrue` into a third class that an older SDK
                // doesn't produce at all. Filtered, it is `macos_h` on any
                // SDK, and calling something new from Scala means adding it
                // here. The alternative is raising jextract's
                // `jextract.decls.per.header` so it never splits, which only
                // an environment variable can do until
                // indoorvivants/sbt-jextract#5 lets a binding set it.
                "--include-function",
                "SecItemCopyMatching",
                "--include-function",
                "SecItemAdd",
                "--include-function",
                "SecItemUpdate",
                "--include-function",
                "CFRelease",
                "--include-function",
                "CFDataGetLength",
                "--include-function",
                "CFDataGetBytePtr",
                "--include-function",
                "CFStringCreateWithBytes",
                "--include-function",
                "CFDataCreate",
                "--include-function",
                "CFDictionaryCreate",
                "--include-var",
                "kSecClass",
                "--include-var",
                "kSecClassGenericPassword",
                "--include-var",
                "kSecAttrAccount",
                "--include-var",
                "kSecReturnData",
                "--include-var",
                "kSecValueData",
                "--include-var",
                "kCFBooleanTrue",
                "--include-constant",
                "errSecSuccess",
                "--include-constant",
                "errSecItemNotFound",
                "--include-constant",
                "kCFStringEncodingUTF8"
              )
            )
        },
        jextractMode := JextractMode.ResourceGenerator,
        Compile / sourceGenerators += requireJextractBindings(
          "macos"
        ).taskValue,
        // Emit MethodParameters into the jextract-generated Java bytecode so
        // `Keychain.scala` can call those methods with named arguments.
        javacOptions += "-parameters"
      )
  )
  .nativePlatform(
    scalaVersions = scala3Versions,
    // `nativePlatform` already prepends `VirtualAxis.native`.
    axisValues = Seq.empty,
    configure = _.enablePlugins(BindgenPlugin)
      .settings(
        undeclaredDependenciesCheckedOnJvmOnly,
        // Emptied for Test for the reason given on the JVM row above.
        Test / bindgenBindings := Seq.empty,
        // The frameworks behind the generated bindings' C wrappers. `main`
        // names them too, for its own binary; this is for the row's test
        // binary, which has no tests but still links every wrapper, reachable
        // or not.
        nativeConfig ~= (nativeConfig =>
          nativeConfig.withLinkingOptions(
            nativeConfig.linkingOptions ++ Seq(
              "-framework",
              "CoreFoundation",
              "-framework",
              "Security"
            )
          )
        ),
        bindgenWithoutCrashRecovery,
        bindgenBindings += {
          // sn-bindgen filters out declarations from headers that clang tags as
          // system headers. Includes via the angle-bracket form (e.g.
          // `<CoreFoundation/CFNumber.h>`) get that tag; absolute-path includes
          // do not. So macos.h is generated at build time with the SDK path
          // (resolved via `xcrun --show-sdk-path`) baked in, rather than
          // hardcoding it.
          //
          // The documented escape hatch is `--exclude-system-path`
          // (`Binding.addExcludedSystemPath`), but on macOS it has no effect:
          // `loc.isFromSystemHeader` short-circuits the exclude check in
          // sn-bindgen's `ClangVisitor.scala`. Tracked upstream as
          // indoorvivants/sn-bindgen#361.
          val sdkPath = sys.process.Process("xcrun --show-sdk-path").!!.trim
          val header = (Compile / sourceManaged).value / "macos.h"
          IO.write(
            header,
            Seq(
              "CoreFoundation.framework/Versions/A/Headers/CFBase.h",
              "CoreFoundation.framework/Versions/A/Headers/CFNumber.h",
              "CoreFoundation.framework/Versions/A/Headers/CFData.h",
              "CoreFoundation.framework/Versions/A/Headers/CFDictionary.h",
              "CoreFoundation.framework/Versions/A/Headers/CFString.h",
              "Security.framework/Versions/A/Headers/SecBase.h",
              "Security.framework/Versions/A/Headers/SecItem.h"
            ).map(p => s"#include <$sdkPath/System/Library/Frameworks/$p>\n")
              .mkString
          )
          bindgen.interface
            .Binding(header, "macos")
            .addCImport("CoreFoundation/CFString.h")
            .withLogLevel(bindgen.interface.LogLevel.Info)
        },
        tpolecatExcludeOptions ++= Set(
          ScalacOptions.deprecation,
          ScalacOptions.warnUnusedImports
        )
      )
  )

lazy val porcupine = projectMatrix
  .settings(
    testDependencies,
    libraryDependencies ++= Seq(
      "org.typelevel" %%% "cats-core" % "2.13.0",
      "org.typelevel" %%% "cats-effect" % "3.7.1",
      "org.typelevel" %%% "cats-effect-kernel" % "3.7.1",
      "org.typelevel" %%% "cats-effect-std" % "3.7.1",
      "org.typelevel" %%% "cats-kernel" % "2.13.0",
      "co.fs2" %%% "fs2-core" % "3.16.0",
      "org.scodec" %%% "scodec-bits" % "1.2.5"
    )
  )
  .jvmPlatform(
    scalaVersions = scala3Versions,
    // `jvmPlatform` already prepends `VirtualAxis.jvm`.
    axisValues = Seq.empty,
    configure = _.enablePlugins(JextractPlugin)
      .settings(
        jextractBinaryOneAtATime,
        // Emptied for Test for the reason given in `keychain`.
        Test / jextractBindings := Seq.empty,
        jextractBindings += {
          val sdkPath = sys.process.Process("xcrun --show-sdk-path").!!.trim
          val header = (Compile / sourceManaged).value / "libsqlite.h"
          IO.write(header, s"#include <$sdkPath/usr/include/sqlite3.h>\n")
          JextractBinding(header, "libsqlite")
            .withArgs(
              Seq(
                "-l",
                ":/usr/lib/libsqlite3.dylib",
                // Filtered to what `Sqlite.scala` calls, for the reason given
                // in `keychain`: unfiltered, `sqlite3.h` is big enough to be
                // split across `libsqlite_h` and `libsqlite_h_1`, and which
                // class a symbol lands in is a property of the header rather
                // than of anything here. Everything this row needs happens to
                // be in `libsqlite_h_1` today, which is a coincidence a
                // SQLite upgrade can take away.
                "--include-function",
                "sqlite3_open_v2",
                "--include-function",
                "sqlite3_close",
                "--include-function",
                "sqlite3_prepare_v2",
                "--include-function",
                "sqlite3_step",
                "--include-function",
                "sqlite3_reset",
                "--include-function",
                "sqlite3_finalize",
                "--include-function",
                "sqlite3_bind_null",
                "--include-function",
                "sqlite3_bind_int64",
                "--include-function",
                "sqlite3_bind_double",
                "--include-function",
                "sqlite3_bind_text",
                "--include-function",
                "sqlite3_bind_blob",
                "--include-function",
                "sqlite3_column_count",
                "--include-function",
                "sqlite3_column_type",
                "--include-function",
                "sqlite3_column_int64",
                "--include-function",
                "sqlite3_column_double",
                "--include-function",
                "sqlite3_column_text",
                "--include-function",
                "sqlite3_column_blob",
                "--include-function",
                "sqlite3_column_bytes",
                "--include-function",
                "sqlite3_errmsg",
                "--include-function",
                "sqlite3_errstr",
                "--include-constant",
                "SQLITE_OK",
                "--include-constant",
                "SQLITE_ROW",
                "--include-constant",
                "SQLITE_DONE",
                "--include-constant",
                "SQLITE_OPEN_READWRITE",
                "--include-constant",
                "SQLITE_OPEN_CREATE",
                "--include-constant",
                "SQLITE_OPEN_NOMUTEX",
                "--include-constant",
                "SQLITE_INTEGER",
                "--include-constant",
                "SQLITE_FLOAT",
                "--include-constant",
                "SQLITE_TEXT",
                "--include-constant",
                "SQLITE_BLOB",
                "--include-constant",
                "SQLITE_NULL"
              )
            )
        },
        // Forked so the suites load sqlite3 the way `main3/run` does, with
        // native access enabled, rather than inside sbt's own JVM.
        Test / fork := true,
        Test / javaOptions += "--enable-native-access=ALL-UNNAMED",
        jextractMode := JextractMode.ResourceGenerator,
        // The same guard as `keychain`, for the same reason.
        Compile / sourceGenerators += requireJextractBindings(
          "libsqlite"
        ).taskValue,
        // Emit MethodParameters into the jextract-generated Java bytecode so
        // `Sqlite.scala` can call those methods with named arguments.
        javacOptions += "-parameters"
      )
  )
  .nativePlatform(
    scalaVersions = scala3Versions,
    // `nativePlatform` already prepends `VirtualAxis.native`.
    axisValues = Seq.empty,
    // `VcpkgNativePlugin` (which auto-loads `ScalaNativePlugin`) is enabled on
    // the native row only, for the reason spelled out on `main` below.
    configure = _.enablePlugins(BindgenPlugin, VcpkgNativePlugin)
      .settings(
        vcpkgDependencies := VcpkgDependencies("sqlite3"),
        undeclaredDependenciesCheckedOnJvmOnly,
        // Emptied for Test for the reason given in `keychain`.
        Test / bindgenBindings := Seq.empty,
        bindgenWithoutCrashRecovery,
        bindgenBindings += {
          // Package `libsqlite` (not `sqlite3`) avoids colliding with the
          // `sqlite3` struct that lives inside it.
          bindgen.interface
            .Binding(
              vcpkgConfigurator.value.includes("sqlite3") / "sqlite3.h",
              "libsqlite"
            )
            .addCImport("sqlite3.h")
            // Opt in to `#define` macro rendering for the SQLite result codes
            // and open flags we use (`SQLITE_OK`, `SQLITE_ROW`,
            // `SQLITE_OPEN_*`, …). `onlyValidMacros` skips the ones with
            // composite expressions (e.g. `SQLITE_OK_LOAD_PERMANENTLY
            // (SQLITE_OK | (1<<8))`) instead of erroring out.
            .withMacros(Set("SQLITE_*"))
            .withOnlyValidMacros(true)
            .withLogLevel(bindgen.interface.LogLevel.Info)
        },
        tpolecatExcludeOptions ++= Set(
          ScalacOptions.deprecation,
          ScalacOptions.warnUnusedImports
        )
      )
  )

// jextract reports a header it couldn't parse by exiting non-zero, but
// sbt-jextract ignores the exit code and reports whatever files are in the
// output directory — so a run that generated nothing is a successful task
// returning no sources, and its cache then keeps that answer: the inputs
// haven't changed, so jextract is never asked again. What surfaces instead is
// `Not found: macos` from the Scala that imports the package, several steps
// later and in another module's source, and clearing it needs the task's cache
// rather than the empty output directory. Checking the output here puts the
// failure back on the step that failed, with jextract's own diagnostics still
// above it in the log. indoorvivants/sbt-jextract#4 fixes this upstream; once
// a release carries it, this guard and both its uses can go.
def requireJextractBindings(pkg: String) = Def.task {
  val generated = (Compile / jextractGenerate).value
  val cacheDirectory =
    (Compile / jextractGenerate / streams).value.cacheDirectory
  if (generated.isEmpty)
    sys.error(
      s"jextract generated no $pkg bindings — its own error is above. Remove " +
        s"$cacheDirectory to make it run again, since the empty result is " +
        "cached."
    )
  Seq.empty[File]
}

lazy val main = projectMatrix
  .enablePlugins(BuildInfoPlugin, Smithy4sCodegenPlugin)
  .dependsOn(keychain, porcupine)
  .settings(
    testDependencies,
    libraryDependencies ++= Seq(
      "co.fs2" %%% "fs2-core" % "3.16.0",
      "co.fs2" %%% "fs2-io" % "3.16.0",
      "com.comcast" %%% "ip4s-core" % "3.8.0",
      "org.gnieh" %%% "fs2-data-csv" % "1.15.0",
      "org.gnieh" %%% "fs2-data-text" % "1.15.0",
      "org.gnieh" %%% "fs2-data-xml" % "1.15.0",
      "com.disneystreaming.smithy4s" %%% "smithy4s-cats" % smithy4sVersion.value,
      "com.disneystreaming.smithy4s" %%% "smithy4s-core" % smithy4sVersion.value,
      "com.disneystreaming.smithy4s" %%% "smithy4s-http4s" % smithy4sVersion.value,
      "com.disneystreaming.smithy4s" %%% "smithy4s-http4s-kernel" % smithy4sVersion.value,
      "com.disneystreaming.smithy4s" %%% "smithy4s-json" % smithy4sVersion.value,
      "com.disneystreaming.smithy4s" %%% "smithy4s-xml" % smithy4sVersion.value,
      "com.lihaoyi" %%% "fansi" % "0.5.1",
      "com.monovore" %%% "decline" % "2.6.2",
      "com.monovore" %%% "decline-effect" % "2.6.2",
      "org.http4s" %%% "http4s-client" % "0.23.39",
      "org.http4s" %%% "http4s-core" % "0.23.39",
      "org.http4s" %%% "http4s-dsl" % "0.23.39",
      "org.http4s" %%% "http4s-ember-client" % "0.23.39",
      "org.http4s" %%% "http4s-ember-server" % "0.23.39",
      "org.http4s" %%% "http4s-server" % "0.23.39",
      "org.typelevel" %%% "case-insensitive" % "1.5.0",
      "org.typelevel" %%% "cats-core" % "2.13.0",
      "org.typelevel" %%% "cats-effect" % "3.7.1",
      "org.typelevel" %%% "cats-effect-kernel" % "3.7.1",
      "org.typelevel" %%% "cats-effect-std" % "3.7.1",
      "org.typelevel" %%% "cats-kernel" % "2.13.0",
      "tech.neander" %%% "cue4s" % "0.0.13"
    ),
    buildInfoKeys := Seq[BuildInfoKey](
      // `--version` lists what's in the binary: the resolved, transitive
      // runtime classpath, rather than `libraryDependencies`, which also
      // carries what only the build uses (codegen inputs, compiler plugins,
      // test-scoped modules) and none of what those declarations pull in.
      BuildInfoKey.map(Runtime / externalDependencyClasspath) {
        case (_, classpath) =>
          "dependencies" -> classpath
            .flatMap(_.get(moduleID.key))
            // A resolved module carries its `default` configuration and an
            // artifact list, which `ModuleID.toString` would print as
            // `:default ()`.
            .map(module =>
              s"${module.organization}:${module.name}:${module.revision}"
            )
      },
      sbtVersion,
      scalaVersion,
      version
    ),
    buildInfoOptions ++= Seq(BuildInfoOption.BuildTime, BuildInfoOption.ToMap),
    buildInfoPackage := "plutus"
  )
  .jvmPlatform(
    scalaVersions = scala3Versions,
    settings = Seq(
      libraryDependencies += "org.slf4j" % "slf4j-simple" % "2.0.20",
      fork := true,
      connectInput := true,
      // FFM API is final in JDK 22+; suppress the runtime "restricted method"
      // warning so stderr stays clean during `main3/run`.
      javaOptions += "--enable-native-access=ALL-UNNAMED"
    )
  )
  .nativePlatform(
    scalaVersions = scala3Versions,
    // `nativePlatform` already prepends `VirtualAxis.native`.
    axisValues = Seq.empty,
    // `VcpkgNativePlugin` (auto-loads `ScalaNativePlugin`) is enabled here on
    // the native row only, not at the projectMatrix level. The native plugin
    // hijacks `%%%` cross-version resolution and adds nscplugin to every row
    // it's applied to, so enabling it project-wide poisons JVM compilation.
    configure = _.enablePlugins(VcpkgNativePlugin)
      .settings(
        vcpkgDependencies := VcpkgDependencies("sqlite3"),
        undeclaredDependenciesCheckedOnJvmOnly,
        // Append rather than replace: VcpkgNativePlugin has already injected
        // `-L<vcpkg-install>/lib -lsqlite3 -pthread`, which a bare
        // `withLinkingOptions(Seq(...))` would discard.
        nativeConfig ~= (nativeConfig =>
          nativeConfig.withLinkingOptions(
            nativeConfig.linkingOptions ++ Seq(
              "-framework",
              "CoreFoundation",
              "-framework",
              "Security",
              // Homebrew install path for s2n, pulled in by epollcat for TLS.
              "-L/opt/homebrew/lib"
            )
          )
        )
      )
  )

// munit-cats-effect brings munit with it, but both are declared, because the
// suites call both (see CLAUDE.md on declared dependencies). Shared by both
// platform rows of every module with tests: the rows read the calendar date
// and reach sqlite3 differently, so each is tested on its own.
lazy val testDependencies = libraryDependencies ++= Seq(
  "org.scalameta" %%% "munit" % "1.3.6" % Test,
  "org.typelevel" %%% "munit-cats-effect" % "2.2.1" % Test
)

// sbt-explicit-dependencies compares the modules on the classpath with
// `libraryDependencies` by name, and on a Native row it gets that wrong both
// ways: a `%%%` declaration resolves as `fs2-core_native0.5`, which it fails
// to match with the `fs2-core` it was declared as, and it also reports the
// Scala Native runtime (`nativelib`, `clib`, `posixlib`), which the
// platform supplies rather than anything here declaring. Every `%%%`
// declaration is shared by both rows, so the JVM rows' check covers them, and
// on the Native rows it is turned off by filtering out every module.
lazy val undeclaredDependenciesCheckedOnJvmOnly =
  undeclaredCompileDependenciesFilter := ((_: ModuleID) => false)

// Runs sn-bindgen with libclang's crash recovery turned off. With it on, a few
// percent of runs die on a SIGBUS at address 0 while libclang parses the
// header, which Scala Native reports as "Unrecoverable NullPointerException in
// user thread" and exits with the signal number, 10. Crash recovery replaces
// Scala Native's SIGBUS handler, which its GC needs, with LLVM's, and LLVM's
// answers a signal it wasn't expecting by re-raising it with no fault address.
// A probe confirmed the GC's part (no collections, no crashes), and setting
// LIBCLANG_DISABLE_CRASH_RECOVERY took the crash from 359 in 6,600 runs to
// none in 12,600; CLAUDE.md has the rest of the numbers and the mechanism. The
// plugin starts the binary with sbt's own environment and offers no way to add
// to it, so the variable goes in a wrapper script that stands in for the
// binary. indoorvivants/sn-bindgen#416 fixes it upstream; this can go once a
// release carries that.
lazy val bindgenWithoutCrashRecovery = bindgenBinary := {
  val binary = bindgenBinary.value
  val wrapper = target.value / "bindgen-without-crash-recovery"
  IO.write(
    wrapper,
    s"""#!/bin/sh
       |LIBCLANG_DISABLE_CRASH_RECOVERY=1 exec '${binary.getAbsolutePath}' "$$@"
       |""".stripMargin
  )
  wrapper.setExecutable(true)
  wrapper
}

// sbt-jextract defines `jextractBinary` on each row but downloads into one
// build-wide cache directory, unpacking there unless a binary is already in
// place, and nothing stops two rows doing it at once. On a cold cache both JVM
// rows start the ~150MB download together, the second truncates the archive
// the first is unpacking, and tar fails one of them (#110's first CI run, after
// the Actions cache had expired). With one at a time, whichever row runs
// second finds the binary the first unpacked and skips the download.
lazy val jextractBinaryOneAtATime =
  jextractBinary := jextractBinary.tag(JextractDownload).value

lazy val JextractDownload = Tags.Tag("jextract-download")

Global / concurrentRestrictions += Tags.limit(JextractDownload, 1)

lazy val scala3Versions = Seq(scala3Version)

lazy val scala3Version = "3.10.1"
