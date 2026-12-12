package poc.app

import org.scalajs.dom
import poc.app.grid.{GridPage, GridStore}
import poc.app.lifecycle.LifecyclePage
import poc.app.monaco.StudioPage
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.rx.Rx

import scala.language.implicitConversions

/** The pages, addressed by `#/<slug>` so a reload keeps the page. */
enum Page(val slug: String, val title: String):
  case Grid      extends Page("grid", "DataGrid")
  case Studio    extends Page("studio", "Query Studio · Monaco")
  case Lifecycle extends Page("lifecycle", "Rx Lifecycle")
  case About     extends Page("about", "About")

object Page:
  def fromHash(hash: String): Page = values.find(p => hash == s"#/${p.slug}").getOrElse(Grid)

final class Shell extends RxElement:
  private val store = GridStore()
  private val page  = Rx.variable(Page.fromHash(dom.window.location.hash))

  private def go(p: Page): Unit = dom.window.location.hash = s"/${p.slug}"

  // The shell lives as long as the page, so this listener is never removed.
  dom.window.addEventListener(
    "hashchange",
    (_: dom.Event) =>
      val next = Page.fromHash(dom.window.location.hash)
      if next != page.get then
        Metrics.measure(s"open ${next.slug}", Option(dom.document.getElementById("page-host")))(page := next)
  )

  private def view(p: Page): RxElement =
    p match
      case Page.Grid      => GridPage(store)
      case Page.Studio    => StudioPage(store, () => go(Page.Grid))
      case Page.Lifecycle => LifecyclePage()
      case Page.About     => AboutPage()

  override def render: RxElement =
    div(
      cls -> "mx-auto flex max-w-7xl flex-col gap-4 p-4",
      header(
        cls -> "flex flex-wrap items-center gap-4 border-b border-slate-200 pb-3 dark:border-slate-700",
        img(src -> "logo.svg", alt -> "", cls -> "h-7 w-7"),
        h1(cls -> "text-lg font-bold", "Uni × Scala.js PoC"),
        nav(
          cls -> "flex flex-wrap gap-1",
          Page.values.toSeq.map { p =>
            a(
              href           -> s"#/${p.slug}",
              data("testid") -> s"nav-${p.slug}",
              cls -> page.map(cur =>
                s"rounded px-3 py-1 text-sm ${if cur == p then "bg-slate-900 text-white dark:bg-white dark:text-slate-900" else "hover:bg-slate-100 dark:hover:bg-slate-800"}"
              ),
              p.title
            )
          }
        )
      ),
      main(id -> "page-host", data("testid") -> "page", page.map(view))
    )

object Main:
  def main(args: Array[String]): Unit =
    val shell = Shell() // generates the 10k rows
    Metrics.measure("initial render", Option(dom.document.getElementById("app")))(shell.renderTo("app"))
    dom.document.body.setAttribute("data-app-ready", "true")
