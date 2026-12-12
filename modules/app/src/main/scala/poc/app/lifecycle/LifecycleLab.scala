package poc.app.lifecycle

import org.scalajs.dom
import org.scalajs.macrotaskexecutor.MacrotaskExecutor.Implicits.global
import poc.app.Browser
import wvlet.uni.dom.DomRenderer
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.rx.{Rx, RxVar}

import scala.concurrent.Future
import scala.language.implicitConversions

/**
  * A component that holds one of each kind of resource: subscriptions to a shared variable, to its
  * own state, and to an Rx timer; a window listener; a JS interval; and an async callback.
  */
final class LabWidget(n: Int, shared: Rx[Int], probe: LeakProbe, guard: OnMountGuard) extends RxElement:
  private val scope = Scope(probe)
  private val local = Rx.variable(0)

  override def onMount(node: Any): Unit =
    if scope.isDisposed then probe.lateMount()
    if guard == OnMountGuard.Unguarded || !scope.isDisposed then acquire()

  private def acquire(): Unit =
    scope.listen(dom.window, "resize")(_ => local.update(_ + 1))
    scope.every(7)(local.update(_ + 1))
    scope.later(3)(local := -1)

  override def beforeUnmount: Unit = scope.dispose()

  override def render: RxElement =
    div(
      cls                -> "rounded border border-slate-300 px-2 py-1 text-xs font-mono",
      data("testid")     -> "lab-widget",
      span(s"#${n} "),
      span(scope.track(shared.map(v => s"shared=${v} "))),
      span(scope.track(local.map(v => s"local=${v} "))),
      span(scope.track(Rx.intervalMillis(5).map(t => s"tick=${t}")))
    )

/**
  * Whether a widget's `onMount` checks that it is still mounted. uni-dom runs `onMount` from a
  * MutationObserver callback, so a component unmounted in the same task gets `beforeUnmount` first
  * and `onMount` after it; anything `onMount` acquires then is never released.
  */
enum OnMountGuard:
  case Unguarded, Guarded

/** How a widget is put on and taken off the page. */
enum MountMode(val label: String):
  /** `DomRenderer.renderTo(host, widget)`, then `cancel` on the returned Cancelable. */
  case Manual extends MountMode("renderTo + cancel")
  /** An `Rx[Option[Int]]` embedded in the page switches the widget in and out. uni-dom unmounts it. */
  case Reactive extends MountMode("Rx switch")

/** `holdMs`: how long a widget stays mounted; 0 = until the next task, [[LabConfig.SameTask]] = not at all. */
final case class LabConfig(cycles: Int, updatesPerCycle: Int, holdMs: Int, mode: MountMode, guard: OnMountGuard)

object LabConfig:
  val SameTask: Int = -1

final case class LabReport(
    config: LabConfig,
    elapsedMs: Double,
    probe: ProbeSnapshot,
    /** Widget nodes still in the host after the run: `cancel` detaches no DOM node by itself. */
    nodesLeft: Int,
    globalListenersBefore: Int,
    globalListenersAfter: Int,
    heapBeforeMb: Option[Double],
    heapAfterMb: Option[Double]
):
  def leakFree: Boolean =
    probe.totalLive == 0 && probe.zombieEmissions == 0 && globalListenersAfter == globalListenersBefore

/** Mounts and unmounts [[LabWidget]]s in a loop and reports what was left behind. */
final class LifecycleLab:
  val probe  = LeakProbe()
  val shared = Rx.variable(0)
  /** The reactive mount slot: `Some(n)` shows widget n. */
  val slot: RxVar[Option[Int]] = Rx.variable(None)
  /** The guard the widget in [[slot]] uses: set before each mount. */
  var slotGuard: OnMountGuard = OnMountGuard.Unguarded

  def slotWidget(n: Int): LabWidget = LabWidget(n, shared, probe, slotGuard)

  private def sleep(ms: Int): Future[Unit] =
    val p = scala.concurrent.Promise[Unit]()
    scala.scalajs.js.timers.setTimeout(ms.toDouble)(p.success(()))
    p.future

  def run(config: LabConfig, host: dom.Element, onProgress: Int => Unit): Future[LabReport] =
    // Take the baseline one tick later: listeners that the click itself brings (Playwright's input
    // instrumentation, the macrotask executor's first `message` listener) are then already counted.
    sleep(50).flatMap(_ => measured(config, host, onProgress))

  private def measured(config: LabConfig, host: dom.Element, onProgress: Int => Unit): Future[LabReport] =
    probe.reset()
    val listenersBefore = Browser.globalListenerCount()
    val heapBefore      = Browser.heapMb()
    val t0              = dom.window.performance.now()

    def cycle(i: Int): Future[Unit] =
      val unmount: () => Unit = config.mode match
        case MountMode.Manual =>
          val c = DomRenderer.renderTo(host, LabWidget(i, shared, probe, config.guard))
          () => c.cancel
        case MountMode.Reactive =>
          slotGuard = config.guard
          slot := Some(i)
          () => slot := None
      for _ <- 1 to config.updatesPerCycle do shared.update(_ + 1)
      config.holdMs match
        case LabConfig.SameTask =>
          // Unmount before any microtask runs, so before uni-dom's deferred onMount
          unmount()
          Future.unit
        case 0  => Future.unit.map(_ => unmount())
        case ms => sleep(ms).map(_ => unmount())

    def loop(i: Int): Future[Unit] =
      if i >= config.cycles then Future.unit
      else
        cycle(i).flatMap { _ =>
          if i % 25 == 0 then onProgress(i)
          // Yield to the event loop now and then, so timers and async callbacks really run
          (if i % 10 == 9 then sleep(0) else Future.unit).flatMap(_ => loop(i + 1))
        }

    for
      _ <- loop(0)
      // Let late timers and async callbacks fire: any that reach a disposed widget are zombies
      _ <- sleep(50)
    yield
      onProgress(config.cycles)
      val nodesLeft = host.childElementCount
      LabReport(
        config,
        dom.window.performance.now() - t0,
        probe.snapshot,
        nodesLeft,
        listenersBefore,
        Browser.globalListenerCount(),
        heapBefore,
        Browser.heapMb()
      )
  end measured

end LifecycleLab
