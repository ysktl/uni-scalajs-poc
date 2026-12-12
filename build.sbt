import org.scalajs.linker.interface.ModuleKind

val UNI_VERSION = "2026.12.1"

ThisBuild / scalaVersion := "3.9.0"
ThisBuild / resolvers += "wvlet" at "https://repo.wvlet.org/maven2"
ThisBuild / scalacOptions ++= Seq("-deprecation", "-feature", "-Wunused:imports")

lazy val jsSettings = Seq(
  // ES modules: required for @JSImport + Vite
  scalaJSLinkerConfig ~= { _.withModuleKind(ModuleKind.ESModule) },
  libraryDependencies ++= Seq(
    "org.wvlet.uni" %% "uni"      % UNI_VERSION,
    "org.wvlet.uni" %% "uni-test" % UNI_VERSION % Test
  ),
  testFrameworks += new TestFramework("wvlet.uni.test.Framework")
)

lazy val root = project
  .in(file("."))
  .aggregate(domain, app)
  .settings(name := "uni-scalajs-poc", publish / skip := true)

// Pure domain logic (typed schema, query language). No DOM: tests run on Node.js.
lazy val domain = project
  .in(file("modules/domain"))
  .enablePlugins(ScalaJSPlugin)
  .settings(
    jsSettings,
    Test / jsEnv := Def.uncached(new org.scalajs.jsenv.nodejs.NodeJSEnv())
  )

// The browser app. Tests run in headless Chromium through sbt-uni-playwright.
lazy val app = project
  .in(file("modules/app"))
  .enablePlugins(ScalaJSPlugin, UniPlugin, UniPlaywrightPlugin)
  .dependsOn(domain)
  .settings(
    jsSettings,
    scalaJSUseMainModuleInitializer := true,
    uniUiCssFile                    := (ThisBuild / baseDirectory).value / "web" / "uni-ui.css"
  )
