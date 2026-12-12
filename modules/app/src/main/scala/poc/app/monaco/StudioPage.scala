package poc.app.monaco

import poc.app.Browser
import poc.app.grid.GridStore
import poc.domain.*
import poc.domain.query.*
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.rx.Rx
import wvlet.uni.ui.Button

import scala.language.implicitConversions

/**
  * Query Studio: write a filter in Monaco, see the type checker's diagnostics as editor markers,
  * the typed tree, and the matching rows. The query can be sent to the grid.
  */
final class StudioPage(store: GridStore, openGrid: () => Unit) extends RxElement:
  private val examples = Seq(
    "dept == Engineering && salary >= 120000",
    "level >= Staff && !active",
    """(city == "Tokyo" || city == "Kyoto") && score > 4.5""",
    """name ~ "sato" && age < 30""",
    "salary ~ 100 && dept == Enginering"
  )

  private val text          = Rx.variable(examples.head)
  private val editorMounted = Rx.variable(true)
  private val remounts      = Rx.variable(0)
  /** Refreshed after each remount: what Monaco's global registries hold. */
  private val registry = Rx.variable("")

  private val compiled: Rx[Either[List[Diagnostic], Query]] = Rx.computed(text)(Query.compile).toRx
  private val diagnostics: Rx[Seq[Diagnostic]]              = compiled.map(_.left.getOrElse(Nil))

  private def refreshRegistry(): Unit =
    registry := s"editors=${MonacoEditor.liveEditors} models=${MonacoEditor.liveModels} mounted=${MonacoEditor.mounted}"

  // uni-dom calls onMount a step after the node is inserted, so read the registries a frame later.
  private def refreshLater(): Unit = Browser.nextFrame(_ => refreshRegistry())

  private def toggleEditor(): Unit =
    editorMounted.update(!_)
    remounts.update(_ + 1)
    refreshLater()

  override def onMount(node: Any): Unit = refreshLater()

  override def render: RxElement =
    div(
      cls -> "grid gap-4 lg:grid-cols-2",
      div(
        cls -> "flex flex-col gap-2",
        div(
          cls -> "flex flex-wrap gap-1",
          examples.zipWithIndex.map { (q, i) =>
            Button(s"Example ${i + 1}").small.ghost.onClick(() => text := q)(data("testid") -> s"example-${i + 1}")
          }
        ),
        editorMounted.map { on =>
          if on then MonacoEditor(text, diagnostics)
          else div(cls -> "flex h-[220px] items-center justify-center rounded border border-dashed text-slate-400", "editor unmounted")
        },
        div(
          cls -> "flex flex-wrap items-center gap-2",
          Button("Remount editor").small.onClick(() => toggleEditor())(data("testid") -> "toggle-editor"),
          Button("Apply to grid").primary.small
            .withDisabled(compiled.map(_.isLeft))
            .onClick(() => { store.queryText := text.get; openGrid() })(data("testid") -> "apply-to-grid"),
          span(cls -> "text-xs text-slate-500", data("testid") -> "monaco-registry", registry),
          span(cls -> "text-xs text-slate-500", remounts.map(n => s"toggles=${n}"))
        ),
        div(
          cls -> "text-xs text-slate-500",
          "Scala state (text RxVar): ",
          code(data("testid") -> "scala-text", cls -> "font-mono text-slate-800 dark:text-slate-200", text)
        )
      ),
      div(
        cls -> "flex flex-col gap-2",
        compiled.map {
          case Left(errs) =>
            div(
              data("testid") -> "studio-errors",
              div(cls -> "font-semibold text-red-600", s"${errs.size} type error(s)"),
              ul(cls -> "list-disc pl-5 text-sm", errs.map(d => li(s"${d.message} @${d.span.start}..${d.span.end}")))
            )
          case Right(q) =>
            val matches = store.rows.get.filter(q.predicate)
            div(
              data("testid") -> "studio-ok",
              div(cls -> "font-semibold text-emerald-600", s"Typed OK · ${matches.length} matching rows"),
              pre(cls -> "mt-1 overflow-auto rounded bg-slate-100 p-2 text-xs dark:bg-slate-800", Expr.explain(q.expr)),
              ul(
                cls -> "mt-1 text-sm",
                matches.take(8).map(e => li(s"#${e.id.value} ${e.name} · ${e.dept} · ${e.level} · ${e.salary.show}"))
              )
            )
        }
      )
    )
