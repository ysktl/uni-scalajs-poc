package poc.app

import org.scalajs.dom
import wvlet.uni.rx.{Rx, RxVar}

import scala.scalajs.js

/** DOM work caused by one operation, as a MutationObserver saw it. */
final case class DomWork(added: Int, removed: Int, attributes: Int, text: Int):
  def total: Int = added + removed + attributes + text

final case class Metric(
    label: String,
    /** The synchronous part: Rx propagation and uni-dom's DOM updates. */
    syncMs: Double,
    /** Until the frame after the change was painted. */
    frameMs: Double,
    dom: DomWork,
    longTasks: Int
)

/**
  * Times operations and records how much DOM they touched. Every metric also goes to
  * `window.__pocMetrics`, where the Playwright tests read them.
  */
object Metrics:
  val log: RxVar[Vector[Metric]] = Rx.variable(Vector.empty)

  private def publish(m: Metric): Unit =
    if js.isUndefined(dom.window.asInstanceOf[js.Dynamic].__pocMetrics) then dom.window.asInstanceOf[js.Dynamic].__pocMetrics = js.Array[js.Any]()
    dom.window.asInstanceOf[js.Dynamic].__pocMetrics.push(
      js.Dynamic.literal(
        label = m.label,
        syncMs = m.syncMs,
        frameMs = m.frameMs,
        domAdded = m.dom.added,
        domRemoved = m.dom.removed,
        domAttributes = m.dom.attributes,
        domText = m.dom.text,
        longTasks = m.longTasks
      )
    )
    log.update(l => (l :+ m).takeRight(30))

  private def count(records: js.Array[dom.MutationRecord]): DomWork =
    records.foldLeft(DomWork(0, 0, 0, 0)) { (w, r) =>
      r.`type` match
        case "childList"  => w.copy(added = w.added + r.addedNodes.length, removed = w.removed + r.removedNodes.length)
        case "attributes" => w.copy(attributes = w.attributes + 1)
        case _            => w.copy(text = w.text + 1)
    }

  /**
    * Run `action` and record a metric. `scope` is the subtree whose mutations are counted; pass the
    * container of the component under test so the metric panel's own updates are not counted.
    */
  def measure(label: String, scope: => Option[dom.Node])(action: => Unit): Unit =
    val records  = js.Array[dom.MutationRecord]()
    val observer = new dom.MutationObserver((rs, _) => rs.foreach(records.push(_)))
    scope.foreach { node =>
      observer.observe(
        node,
        new dom.MutationObserverInit:
          subtree = true
          childList = true
          attributes = true
          characterData = true
      )
    }
    val longBefore = Browser.longTasks().length
    val t0         = dom.window.performance.now()
    action
    val t1 = dom.window.performance.now()
    Browser.nextFrame { t2 =>
      observer.takeRecords().foreach(records.push(_))
      observer.disconnect()
      publish(Metric(label, t1 - t0, t2 - t0, count(records), Browser.longTasks().length - longBefore))
    }
