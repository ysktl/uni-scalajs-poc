package poc.app

import org.scalajs.dom

import scala.scalajs.js

/**
  * Probes that web/main.js installs before the Scala.js app starts (see `installProbes` there).
  * Each read tolerates a missing probe, so the app also runs under DomTestSupport, which loads no
  * main.js.
  */
object Browser:
  /** add - remove of event listeners on `window` and `document`. */
  def globalListenerCount(): Int =
    dom.window.asInstanceOf[js.Dynamic].__pocListeners.asInstanceOf[js.UndefOr[Int]].getOrElse(0)

  /** Long tasks (>50ms) seen by a PerformanceObserver; Chromium only. */
  def longTasks(): js.Array[Double] =
    dom.window.asInstanceOf[js.Dynamic].__pocLongTasks.asInstanceOf[js.UndefOr[js.Array[Double]]].getOrElse(js.Array())

  /** `performance.memory.usedJSHeapSize` in MB; Chromium only. */
  def heapMb(): Option[Double] =
    val mem = dom.window.performance.asInstanceOf[js.Dynamic].selectDynamic("memory")
    if js.isUndefined(mem) then None
    else Some(mem.usedJSHeapSize.asInstanceOf[Double] / 1024 / 1024)

  def nextFrame(f: Double => Unit): Unit =
    dom.window.requestAnimationFrame(_ => dom.window.setTimeout(() => f(dom.window.performance.now()), 0))
