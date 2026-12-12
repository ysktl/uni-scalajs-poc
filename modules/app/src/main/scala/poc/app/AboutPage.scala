package poc.app

import poc.domain.*
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given

import scala.language.implicitConversions

final class AboutPage extends RxElement:
  private def row(k: String, v: String) = tr(td(cls -> "pr-4 font-medium", k), td(cls -> "font-mono text-xs", v))

  override def render: RxElement =
    div(
      cls -> "prose max-w-none text-sm dark:prose-invert",
      h2(cls -> "text-base font-semibold", "What this PoC exercises"),
      ul(
        cls -> "list-disc pl-5",
        li("DataGrid: 10k–100k rows in uni-ui's virtual DataTable vs a plain keyed <table>."),
        li("Query Studio: Monaco Editor in a uni-dom component, with a typed filter language checked in Scala."),
        li("Rx Lifecycle: mount/unmount thousands of components and count what is left."),
        li("Vite + Tailwind CSS v4 build, Playwright E2E, and browser unit tests through sbt-uni-playwright.")
      ),
      h2(cls -> "mt-4 text-base font-semibold", "Schema (generated from the Field GADT)"),
      table(
        cls -> "text-sm",
        tbody(Field.all.map(f => row(f.key, f.vtype.name)))
      )
    )
