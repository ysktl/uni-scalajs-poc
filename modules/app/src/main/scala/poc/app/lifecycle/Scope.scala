package poc.app.lifecycle

import org.scalajs.dom
import wvlet.uni.rx.Rx

import scala.collection.mutable
import scala.scalajs.js
import scala.scalajs.js.timers

/** What a component can hold on to that must be given back. */
enum Resource:
  case RxSubscription, DomListener, Timer, PendingAsync

/** An immutable reading of a [[LeakProbe]]. */
final case class ProbeSnapshot(
    live: Map[Resource, Int],
    acquired: Int,
    released: Int,
    /** Values that reached a component's markup after it was disposed. Must stay 0. */
    zombieEmissions: Int,
    /** Async callbacks that finished after dispose and were dropped by the scope (expected). */
    droppedCallbacks: Int,
    /** onMount calls that came after beforeUnmount (uni-dom defers onMount to a microtask). */
    lateMounts: Int
):
  def totalLive: Int = live.values.sum

/** Counts resources by kind across every [[Scope]] that reports to it. */
final class LeakProbe:
  private val live      = mutable.Map.empty[Resource, Int].withDefaultValue(0)
  private var acquired  = 0
  private var released  = 0
  private var zombies   = 0
  private var dropped   = 0
  private var late      = 0

  private[lifecycle] def acquire(r: Resource): Unit = { live(r) += 1; acquired += 1 }
  private[lifecycle] def release(r: Resource): Unit = { live(r) -= 1; released += 1 }
  private[lifecycle] def zombie(): Unit             = zombies += 1
  private[lifecycle] def drop(): Unit               = dropped += 1
  private[lifecycle] def lateMount(): Unit          = late += 1

  def snapshot: ProbeSnapshot =
    ProbeSnapshot(Resource.values.map(r => r -> live(r)).toMap, acquired, released, zombies, dropped, late)

  def reset(): Unit =
    live.clear(); acquired = 0; released = 0; zombies = 0; dropped = 0; late = 0

/**
  * The resources one component instance owns. Everything acquired through a scope is counted by the
  * probe and released by [[dispose]], which the component calls from `beforeUnmount`.
  *
  * [[track]] is different on purpose: it only *observes* an Rx. Releasing it is left to uni-dom,
  * which must cancel the subscription when the markup that embeds it is unmounted. That is the
  * behavior under test.
  */
final class Scope(probe: LeakProbe):
  private var disposed   = false
  private val finalizers = mutable.ArrayBuffer.empty[() => Unit]

  def isDisposed: Boolean = disposed

  /** Count subscriptions to `rx`, and flag any value that arrives after this scope was disposed. */
  def track[A](rx: Rx[A]): Rx[A] =
    // A fresh variable emits its value once per subscriber, so this runs once per subscription.
    Rx.variable(())
      .flatMap { _ =>
        probe.acquire(Resource.RxSubscription)
        rx.tap(_ => if disposed then probe.zombie())
      }
      .onCancel(probe.release(Resource.RxSubscription))

  def listen(target: dom.EventTarget, tpe: String)(handler: dom.Event => Unit): Unit =
    val fn: js.Function1[dom.Event, Unit] = handler
    target.addEventListener(tpe, fn)
    probe.acquire(Resource.DomListener)
    onDispose { () =>
      target.removeEventListener(tpe, fn)
      probe.release(Resource.DomListener)
    }

  def every(ms: Double)(f: => Unit): Unit =
    val h = timers.setInterval(ms)(f)
    probe.acquire(Resource.Timer)
    onDispose { () =>
      timers.clearInterval(h)
      probe.release(Resource.Timer)
    }

  /**
    * Run `f` later, unless the scope is gone by then. This stands in for a fetch or any Promise:
    * the work itself can't be cancelled, so the scope drops its result instead.
    */
  def later(ms: Double)(f: => Unit): Unit =
    probe.acquire(Resource.PendingAsync)
    var settled = false
    def settle(): Unit =
      if !settled then
        settled = true
        probe.release(Resource.PendingAsync)
    js.Promise
      .resolve[Unit](())
      .`then`[Unit](_ => js.Promise[Unit]((resolve, _) => timers.setTimeout(ms)(resolve(()))))
      .`then`[Unit] { _ =>
        if disposed then probe.drop() else f
        settle()
      }
    onDispose(() => settle())

  def onDispose(f: () => Unit): Unit = finalizers += f

  def dispose(): Unit =
    if !disposed then
      disposed = true
      finalizers.reverseIterator.foreach(_())
      finalizers.clear()
