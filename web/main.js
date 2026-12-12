// The seam between npm and Scala.js. ES modules evaluate in import order.
import './style.css'
import './probes.js'
import './monaco-env.js'
// The Scala.js app: vite-plugin-scalajs maps `scalajs:` to the linker output of sbt project `app`
import 'scalajs:main.js'
