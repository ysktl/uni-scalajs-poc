// Uni publishes every release (and its sbt 2.x plugins) to its own Maven repository.
resolvers += "wvlet" at "https://repo.wvlet.org/maven2"

val UNI_PLUGIN_VERSION = "2026.12.1"

addSbtPlugin("org.scala-js"  % "sbt-scalajs"        % "1.23.0")
// uniUiCss: copies uni-ui.css out of the uni jar so the stylesheet always matches the linked version
addSbtPlugin("org.wvlet.uni" % "sbt-uni"            % UNI_PLUGIN_VERSION)
// Test / jsEnv in a real headless browser (Java Playwright; no Node needed for these tests)
addSbtPlugin("org.wvlet.uni" % "sbt-uni-playwright" % UNI_PLUGIN_VERSION)
