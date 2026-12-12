package poc.app.grid

import org.scalajs.dom
import poc.app.{Metrics, MetricsPanel}
import poc.domain.*
import poc.domain.query.Diagnostic
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.rx.Rx
import wvlet.uni.ui.{Button, Column, DataTable, SortBy, SortDirection}

import scala.language.implicitConversions

object GridView:
  def isNumeric[A](t: VType[A]): Boolean =
    t match
      case VType.TInt | VType.TDouble | VType.TMoney | VType.TId => true
      case _                                                     => false

  def cellText[A](f: Field[A, ?], e: Employee): String = VType.show(f.vtype, f.get(e))

  /**
    * A uni-ui column for any field. `A` is the field's value type, so the sort key `f.get` and the
    * ordering derived from `f.vtype` are checked to agree.
    */
  def column[A](f: Field[A, ?]): Column[Employee] =
    val c = Column[Employee](f.key, f.label, cell = e => span(cellText(f, e)))
      .sortBy(f.get)(using VType.ordering(f.vtype))
    if isNumeric(f.vtype) then c.alignEnd else c

  val columns: Seq[Column[Employee]] = Field.all.map(f => column(f))

/**
  * Every row in the DOM, keyed by id: the baseline the virtual table is compared with. With
  * `perRowRx`, each row subscribes to `store.selected` itself (see [[GridMode.PlainRowRx]]).
  */
final class PlainTable(store: GridStore, perRowRx: Boolean = false) extends RxElement:
  private val selectedCls   = "bg-sky-100 dark:bg-sky-900"
  private val unselectedCls = "hover:bg-slate-50 dark:hover:bg-slate-800"

  private def row(e: Employee, rowCls: DomNode) =
    tr(
      data("id") -> e.id.value.toString,
      rowCls,
      onclick -> { () =>
        Metrics.measure(s"select row [${store.mode.get}]", Option(dom.document.getElementById("grid-host")))(
          store.toggleSelected(e.id)
        )
      },
      Field.all.map(f => td(cls -> (if GridView.isNumeric(f.vtype) then "px-2 text-right" else "px-2"), GridView.cellText(f, e)))
    )

  private def body =
    if perRowRx then
      tbody(store.visibleSorted.toRx.each(_.id) { e =>
        row(e, cls -> store.selected.map(s => if s(e.id) then selectedCls else unselectedCls))
      })
    else
      tbody(store.visibleWithSelection.toRx.each(_._1.id) { (e, isSelected) =>
        row(e, cls -> (if isSelected then selectedCls else unselectedCls))
      })

  private def arrow(key: String) =
    store.sort.map {
      case Some(SortBy(`key`, SortDirection.Ascending))  => " ▲"
      case Some(SortBy(`key`, SortDirection.Descending)) => " ▼"
      case _                                             => ""
    }

  override def render: RxElement =
    div(
      cls            -> "h-[60vh] overflow-auto rounded border border-slate-200 dark:border-slate-700",
      data("testid") -> "plain-table",
      table(
        cls -> "w-full text-sm tabular-nums",
        thead(
          cls -> "sticky top-0 bg-slate-100 dark:bg-slate-800",
          tr(Field.all.map { f =>
            th(
              cls     -> "cursor-pointer select-none px-2 py-1 text-left font-semibold",
              onclick -> { () => store.sort.update(GridStore.nextSort(_, f.key)) },
              f.label,
              arrow(f.key)
            )
          })
        ),
        body
      )
    )

final class GridPage(store: GridStore) extends RxElement:
  private val rng = DataGen.Rng(20261212)

  private def host: Option[dom.Node] = Option(dom.document.getElementById("grid-host"))

  private def measure(label: String)(action: => Unit): Unit =
    Metrics.measure(s"${label} [${store.mode.get}]", host)(action)

  private def randomIds(k: Int): Seq[EmployeeId] =
    val n = store.rows.get.length
    Seq.fill(k)(EmployeeId(rng.below(n) + 1)).distinct

  private def sortButton(field: Field.Any, dir: SortDirection) =
    val arrow = if dir == SortDirection.Ascending then "↑" else "↓"
    Button(s"${field.label} ${arrow}").small
      .onClick(() => measure(s"sort ${field.key} ${arrow}")(store.sort := Some(SortBy(field.key, dir))))(
        data("testid") -> s"sort-${field.key}-${dir.toString.toLowerCase}"
      )

  private def queryErrors(errs: List[Diagnostic]) =
    ul(
      cls            -> "text-xs text-red-600 dark:text-red-400",
      data("testid") -> "query-errors",
      errs.map(d => li(s"[${d.span.start}-${d.span.end}] ${d.message}"))
    )

  override def render: RxElement =
    div(
      cls -> "flex flex-col gap-3",
      // Row 1: data size and table implementation
      div(
        cls -> "flex flex-wrap items-center gap-2",
        span(cls -> "text-sm font-medium", "Rows:"),
        Seq(10_000, 50_000, 100_000).map { n =>
          Button(f"$n%,d").small
            .onClick(() => measure(s"generate ${n} rows")(store.regenerate(n)))(data("testid") -> s"size-${n}")
        },
        span(cls -> "ml-4 text-sm font-medium", "Table:"),
        GridMode.values.toSeq.map { m =>
          button(
            cls -> store.mode.map(cur =>
              s"rounded px-2 py-1 text-xs ${if cur == m then "bg-sky-600 text-white" else "bg-slate-200 dark:bg-slate-700"}"
            ),
            data("testid") -> s"mode-${m.toString.toLowerCase}",
            onclick        -> { () => Metrics.measure(s"switch to ${m}", host)(store.mode := m) },
            m.label
          )
        }
      ),
      // Row 2: filters
      div(
        cls -> "grid gap-2 md:grid-cols-2",
        div(
          label(cls -> "text-xs text-slate-500", "Quick search (name / city)"),
          input(
            cls            -> "w-full rounded border border-slate-300 bg-white px-2 py-1 dark:border-slate-600 dark:bg-slate-900",
            data("testid") -> "search",
            placeholder    -> "e.g. Sato or Kyoto",
            oninput -> { (e: dom.Event) =>
              val v = e.target.asInstanceOf[dom.html.Input].value
              measure("search")(store.search := v)
            }
          )
        ),
        div(
          label(cls -> "text-xs text-slate-500", "Typed query (see Query Studio)"),
          input(
            cls            -> "w-full rounded border border-slate-300 bg-white px-2 py-1 font-mono dark:border-slate-600 dark:bg-slate-900",
            data("testid") -> "query",
            placeholder    -> "dept == Engineering && salary >= 120000",
            value          -> store.queryText,
            onchange -> { (e: dom.Event) =>
              val v = e.target.asInstanceOf[dom.html.Input].value
              measure("query")(store.queryText := v)
            }
          ),
          store.query.toRx.map {
            case Left(errs) => queryErrors(errs)
            case Right(_)   => span()
          }
        )
      ),
      // Row 3: sort and update actions
      div(
        cls -> "flex flex-wrap items-center gap-2",
        sortButton(Field.Salary, SortDirection.Descending),
        sortButton(Field.Name, SortDirection.Ascending),
        sortButton(Field.Level, SortDirection.Descending),
        Button("Unsort").small.onClick(() => measure("unsort")(store.sort := None)),
        span(cls -> "mx-2 h-5 w-px bg-slate-300"),
        Button("Update 1 row").small
          .onClick(() =>
            measure("update 1 row")(store.updateRows(randomIds(1))(Field.modify(Field.Salary)(_.scaleBp(100))))
          )(data("testid") -> "update-1"),
        Button("Update 100 rows").small
          .onClick(() =>
            measure("update 100 rows")(store.updateRows(randomIds(100))(Field.modify(Field.Score)(s => (s + 0.5).min(5.0))))
          )(data("testid") -> "update-100"),
        Button("Raise selected +5%").primary.small
          .onClick(() =>
            measure("raise selected")(store.updateRows(store.selected.get)(Field.modify(Field.Salary)(_.scaleBp(500))))
          )(data("testid") -> "raise-selected"),
        Button("Clear selection").ghost.small.onClick(() => measure("clear selection")(store.selected := Set.empty))
      ),
      div(
        cls            -> "text-sm text-slate-600 dark:text-slate-300",
        data("testid") -> "grid-status",
        Rx.computed(store.rows, store.visible, store.selected)((all, vis, sel) =>
          f"${vis.length}%,d visible / ${all.length}%,d rows · ${sel.size} selected"
        )
      ),
      div(
        id -> "grid-host",
        store.mode.map {
          case GridMode.Virtual =>
            DataTable(store.visible.toRx, key = (e: Employee) => e.id, columns = GridView.columns)
              .withLabel("Employees")
              .withSort(store.sort)
              .withMultiSelect(store.selected)
              .withRowLabel(_.name)(styleAttr += "height: 60vh", data("testid") -> "virtual-table")
          case GridMode.Plain      => PlainTable(store)
          case GridMode.PlainRowRx => PlainTable(store, perRowRx = true)
        }
      ),
      MetricsPanel()
    )
