package poc.app

import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given

import scala.language.implicitConversions

final class MetricsPanel extends RxElement:
  private def ms(v: Double) = f"$v%.1f"

  override def render: RxElement =
    div(
      cls            -> "rounded border border-slate-200 p-2 text-xs dark:border-slate-700",
      data("testid") -> "metrics",
      div(cls -> "mb-1 font-semibold", "Metrics (latest first) — sync = Rx + DOM update, frame = until next paint"),
      table(
        cls -> "w-full tabular-nums",
        thead(tr(Seq("operation", "sync ms", "frame ms", "DOM +", "DOM −", "attr", "text", "long tasks").map(h =>
          th(cls -> "px-1 text-left font-medium text-slate-500", h)
        ))),
        tbody(Metrics.log.map(_.reverse.map { m =>
          tr(
            td(cls -> "px-1", m.label),
            td(cls -> "px-1", ms(m.syncMs)),
            td(cls -> "px-1", ms(m.frameMs)),
            td(cls -> "px-1", m.dom.added),
            td(cls -> "px-1", m.dom.removed),
            td(cls -> "px-1", m.dom.attributes),
            td(cls -> "px-1", m.dom.text),
            td(cls -> "px-1", m.longTasks)
          )
        }))
      )
    )
