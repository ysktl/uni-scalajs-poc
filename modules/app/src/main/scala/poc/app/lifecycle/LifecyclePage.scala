package poc.app.lifecycle

import org.scalajs.dom
import org.scalajs.macrotaskexecutor.MacrotaskExecutor.Implicits.global
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.rx.Rx
import wvlet.uni.ui.Button

import scala.language.implicitConversions
import scala.util.{Failure, Success}

final class LifecyclePage extends RxElement:
  private val lab      = LifecycleLab()
  private val cycles   = Rx.variable(500)
  private val holdMs   = Rx.variable(0)
  private val mode     = Rx.variable(MountMode.Reactive)
  private val guard    = Rx.variable(OnMountGuard.Unguarded)
  private val running  = Rx.variable(false)
  private val progress = Rx.variable(0)
  private val reports  = Rx.variable(Vector.empty[LabReport])
  private val failure  = Rx.variable(Option.empty[String])

  private def start(): Unit =
    val host = dom.document.getElementById("lab-manual-host")
    host.innerHTML = ""
    val config = LabConfig(cycles.get, updatesPerCycle = 5, holdMs = holdMs.get, mode = mode.get, guard = guard.get)
    running := true
    failure := None
    lab.run(config, host, progress := _).onComplete { r =>
      running := false
      r match
        case Success(report) => reports.update(rs => (report +: rs).take(10))
        case Failure(e)      => failure := Some(e.toString)
    }

  private def choice[A](label: String, rx: wvlet.uni.rx.RxVar[A], options: Seq[(A, String)], testId: String) =
    div(
      cls -> "flex items-center gap-1 text-sm",
      span(cls -> "font-medium", label),
      options.map { (v, text) =>
        button(
          data("testid") -> s"${testId}-${text.takeWhile(_ != ' ').toLowerCase}",
          cls -> rx.map(cur => s"rounded px-2 py-0.5 text-xs ${if cur == v then "bg-sky-600 text-white" else "bg-slate-200 dark:bg-slate-700"}"),
          onclick -> { () => rx := v },
          text
        )
      }
    )

  private def reportRow(r: LabReport) =
    val p = r.probe
    def mb(v: Option[Double]) = v.fold("n/a")(x => f"$x%.1f")
    tr(
      data("testid")      -> "lab-report",
      data("leak-free")   -> r.leakFree.toString,
      data("live")        -> p.totalLive.toString,
      data("zombies")     -> p.zombieEmissions.toString,
      data("nodes-left")  -> r.nodesLeft.toString,
      data("late-mounts") -> p.lateMounts.toString,
      data("listeners")   -> s"${r.globalListenersBefore}->${r.globalListenersAfter}",
      cls -> (if r.leakFree then "" else "bg-red-50 dark:bg-red-950"),
      td(cls -> "px-1", r.config.mode.label),
      td(cls -> "px-1", r.config.guard.toString),
      td(cls -> "px-1", r.config.cycles),
      td(cls -> "px-1", if r.config.holdMs == LabConfig.SameTask then "sync" else r.config.holdMs.toString),
      td(cls -> "px-1", f"${r.elapsedMs}%.0f"),
      td(cls -> "px-1", s"${p.acquired}/${p.released}"),
      td(cls -> "px-1", Resource.values.map(k => s"${k}=${p.live(k)}").mkString(" ")),
      td(cls -> "px-1", p.zombieEmissions),
      td(cls -> "px-1", p.droppedCallbacks),
      td(cls -> "px-1", p.lateMounts),
      td(cls -> "px-1", r.nodesLeft),
      td(cls -> "px-1", s"${r.globalListenersBefore}→${r.globalListenersAfter}"),
      td(cls -> "px-1", s"${mb(r.heapBeforeMb)}→${mb(r.heapAfterMb)}"),
      td(cls -> "px-1 font-semibold", if r.leakFree then "✓" else "LEAK")
    )

  override def render: RxElement =
    div(
      cls -> "flex flex-col gap-3",
      p(
        cls -> "text-sm text-slate-600 dark:text-slate-300",
        "Each cycle mounts a widget that subscribes to a shared RxVar, its own RxVar, and an Rx timer, ",
        "adds a window listener, starts an interval, and schedules an async callback; then updates the ",
        "shared value 5 times and unmounts it. After the run every counter must be back to 0, and no ",
        "value may reach a widget after it was disposed."
      ),
      div(
        cls -> "flex flex-wrap items-center gap-4",
        choice("Cycles", cycles, Seq(100 -> "100", 500 -> "500", 2000 -> "2000"), "cycles"),
        choice("Hold", holdMs, Seq(LabConfig.SameTask -> "sync (same task)", 0 -> "0 ms", 5 -> "5 ms", 20 -> "20 ms"), "hold"),
        choice("Mount", mode, MountMode.values.toSeq.map(m => m -> m.label), "mount"),
        choice("onMount guard", guard, OnMountGuard.values.toSeq.map(g => g -> g.toString), "guard"),
        Button("Run").primary.withDisabled(running).onClick(() => start())(data("testid") -> "lab-run"),
        span(
          cls            -> "text-sm tabular-nums",
          data("testid") -> "lab-progress",
          Rx.computed(running, progress, cycles)((r, p, c) => if r then s"running ${p}/${c}" else "idle")
        )
      ),
      failure.map(_.fold(span())(e => div(cls -> "text-red-600", e))),
      div(
        cls -> "overflow-auto rounded border border-slate-200 dark:border-slate-700",
        table(
          cls -> "w-full text-xs tabular-nums",
          thead(tr(Seq("mode", "guard", "cycles", "hold", "ms", "acq/rel", "live", "zombie", "dropped", "late onMount", "nodes left", "global listeners", "heap MB", "").map(h =>
            th(cls -> "px-1 text-left font-medium text-slate-500", h)
          ))),
          tbody(reports.map(_.map(reportRow)))
        )
      ),
      div(cls -> "text-xs text-slate-500", "Reactive mount slot:"),
      div(
        cls            -> "min-h-8",
        data("testid") -> "lab-reactive-host",
        lab.slot.map(_.fold(span())(lab.slotWidget))
      ),
      div(cls -> "text-xs text-slate-500", "Manual mount host:"),
      div(id -> "lab-manual-host", cls -> "min-h-8", data("testid") -> "lab-manual-host")
    )
