package poc.app.grid

import poc.domain.*
import poc.domain.query.*
import wvlet.uni.rx.{Rx, RxState, RxVar}
import wvlet.uni.ui.{SortBy, SortDirection}

/** Which table implementation renders the rows. */
enum GridMode(val label: String):
  /** uni-ui `DataTable`: virtualized, renders only the rows in view. */
  case Virtual extends GridMode("uni-ui DataTable (virtual)")
  /**
    * A plain `<table>` with a keyed `each`: every row is in the DOM. The selection is folded into
    * the row values, so a row holds no Rx subscription of its own.
    */
  case Plain extends GridMode("plain <table> + each (all rows)")
  /**
    * The same table, but each row subscribes to the shared `selected` variable for its highlight.
    * Kept to measure the cost: RxVar drops a subscriber with `Vector.filterNot`, so removing n rows
    * is O(n²).
    */
  case PlainRowRx extends GridMode("plain + per-row Rx")

/**
  * The state of the employee grid. Rows live in a `Vector` indexed by `id - 1`, which never changes
  * order, so an update by id is O(1) and keeps every other row the same object (uni-dom then
  * re-renders only the changed row).
  */
final class GridStore(initialSize: Int = 10_000):
  val rows: RxVar[Vector[Employee]]          = Rx.variable(DataGen.employees(initialSize))
  val queryText: RxVar[String]               = Rx.variable("")
  val search: RxVar[String]                  = Rx.variable("")
  val selected: RxVar[Set[EmployeeId]]       = Rx.variable(Set.empty)
  val sort: RxVar[Option[SortBy]]            = Rx.variable(None)
  val mode: RxVar[GridMode]                  = Rx.variable(GridMode.Virtual)

  /** `None` for an empty query; otherwise the type checker's verdict. */
  val query: RxState[Either[List[Diagnostic], Option[Query]]] =
    Rx.computed(queryText) { t =>
      if t.isBlank then Right(None) else Query.compile(t).map(Some(_))
    }

  /** Rows that pass the query and the quick search, in id order. */
  val visible: RxState[Vector[Employee]] =
    Rx.computed(rows, query, search) { (rs, q, s) =>
      val byQuery = q match
        case Right(Some(query)) => rs.filter(query.predicate)
        case _                  => rs
      val needle = s.trim.toLowerCase
      if needle.isEmpty then byQuery
      else byQuery.filter(e => e.name.toLowerCase.contains(needle) || e.city.toLowerCase.contains(needle))
    }

  /** For the plain table, which sorts itself here; the DataTable sorts by its own `sort` var. */
  val visibleSorted: RxState[Vector[Employee]] = Rx.computed(visible, sort)(GridStore.sortRows)

  /** Sorted rows paired with their selection state: a selection change re-renders only those rows. */
  val visibleWithSelection: RxState[Vector[(Employee, Boolean)]] =
    Rx.computed(visibleSorted, selected)((rs, sel) => rs.map(e => e -> sel(e.id)))

  def regenerate(n: Int): Unit =
    selected := Set.empty
    rows := DataGen.employees(n)

  /** Apply a typed change to the rows with these ids. */
  def updateRows(ids: Iterable[EmployeeId])(f: Employee => Employee): Unit =
    rows.update { rs =>
      ids.foldLeft(rs) { (acc, id) =>
        val i = id.value - 1
        if i >= 0 && i < acc.length then acc.updated(i, f(acc(i))) else acc
      }
    }

  def toggleSelected(id: EmployeeId): Unit =
    selected.update(s => if s(id) then s - id else s + id)

object GridStore:
  /** Sort by the field a `SortBy` names, using the ordering its value type defines. */
  def sortRows(rows: Vector[Employee], sort: Option[SortBy]): Vector[Employee] =
    sort.flatMap(s => Field.byKey(s.column).map(s -> _)) match
      case None => rows
      case Some((s, field: Field[a, ?])) =>
        val ord = VType.ordering(field.vtype).on[Employee](field.get)
        rows.sorted(using if s.direction == SortDirection.Descending then ord.reverse else ord)

  /** Header click: ascending, descending, then unsorted. */
  def nextSort(current: Option[SortBy], column: String): Option[SortBy] =
    current match
      case Some(SortBy(`column`, SortDirection.Ascending)) => Some(SortBy(column, SortDirection.Descending))
      case Some(SortBy(`column`, SortDirection.Descending)) => None
      case _ => Some(SortBy(column, SortDirection.Ascending))
