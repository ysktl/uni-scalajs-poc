package poc.app

import poc.app.grid.{GridMode, GridStore, PlainTable}
import poc.app.lifecycle.*
import poc.domain.*
import wvlet.uni.dom.all.*
import wvlet.uni.dom.all.given
import wvlet.uni.dom.testing.*
import wvlet.uni.rx.Rx

import scala.collection.mutable.ArrayBuffer
import scala.language.implicitConversions

/** Runs in headless Chromium through sbt-uni-playwright. */
class LifecycleOrderTest extends DomTestSupport:

  final class Probe(events: ArrayBuffer[String]) extends RxElement:
    override def onMount(node: Any): Unit = events += "mount"
    override def beforeUnmount: Unit      = events += "unmount"
    override def render: RxElement        = div("probe")

  test("a component left mounted gets onMount, then beforeUnmount") {
    val events = ArrayBuffer.empty[String]
    val show   = Rx.variable(true)
    mount(div(show.map(s => if s then Probe(events) else span())))
    settle().map { _ =>
      show := false
      events.toSeq shouldBe Seq("mount", "unmount")
    }
  }

  // Minimal reproduction of the ordering the Lifecycle lab measures: onMount is delivered by a
  // MutationObserver, so it arrives after beforeUnmount when both happen in one task.
  test("unmounted in the same task: onMount arrives after beforeUnmount") {
    val events = ArrayBuffer.empty[String]
    val show   = Rx.variable(true)
    mount(div(show.map(s => if s then Probe(events) else span())))
    show := false
    settle().map(_ => events.toSeq shouldBe Seq("unmount", "mount"))
  }

class ScopeTest extends DomTestSupport:
  test("Rx subscriptions embedded in markup are cancelled on unmount") {
    val probe  = LeakProbe()
    val shared = Rx.variable(0)
    val show   = Rx.variable(true)
    mount(div(show.map(s => if s then LabWidget(1, shared, probe, OnMountGuard.Guarded) else span())))
    settle().map { _ =>
      probe.snapshot.live(Resource.RxSubscription) shouldBe 3
      probe.snapshot.live(Resource.DomListener) shouldBe 1
      show := false
      shared := 42
      val s = probe.snapshot
      s.totalLive shouldBe 0
      s.zombieEmissions shouldBe 0
    }
  }

class PlainTableTest extends DomTestSupport:
  test("a row click toggles selection; a one-row update re-renders only that row") {
    val store = GridStore(initialSize = 50)
    store.mode := GridMode.Plain
    val m     = mount(PlainTable(store))
    m.queryAll("tbody tr").size shouldBe 50

    fireEvent.click(m.queryAll("tbody tr").head)
    store.selected.get shouldBe Set(EmployeeId(1))

    val second = m.queryAll("tbody tr")(1)
    val third  = m.queryAll("tbody tr")(2)
    store.updateRows(Seq(EmployeeId(2)))(Field.set(Field.Name, "Renamed"))
    val rows = m.queryAll("tbody tr")
    rows(1).textContent shouldContain "Renamed"
    (rows(1) eq second) shouldBe false // the changed row is a new node
    (rows(2) eq third) shouldBe true   // its neighbour is untouched
  }

  test("header click sorts with the field's own ordering") {
    val store = GridStore(initialSize = 200)
    val m     = mount(PlainTable(store))
    fireEvent.click(m.getByText("Level"))
    val levels = m.queryAll("tbody tr").map(_.children(4).textContent)
    levels shouldBe levels.sortBy(Level.valueOf(_).ordinal)
  }
