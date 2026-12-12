package poc.app.monaco

import org.scalajs.dom
import poc.domain.query.Diagnostic
import wvlet.uni.dom.all.*
import wvlet.uni.rx.{Cancelable, Rx, RxVar}

import scala.language.implicitConversions
import scala.scalajs.js

/**
  * Monaco inside a uni-dom component.
  *
  * DOM ownership: uni-dom renders one empty `<div>` and never touches its children again (nothing
  * reactive is embedded in it). Monaco owns everything inside. The text flows both ways through
  * `text`: typing writes into it, and a `text := ...` from Scala is pushed into the editor. Every
  * listener and subscription made in `onMount` is released in `beforeUnmount`.
  */
final class MonacoEditor(text: RxVar[String], diagnostics: Rx[Seq[Diagnostic]], heightPx: Int = 220)
    extends RxElement:
  private var editor: Option[IStandaloneCodeEditor] = None
  private var resources: List[() => Unit]           = Nil

  private def own(c: Cancelable): Unit   = resources ::= (() => c.cancel)
  private def own(d: IDisposable): Unit  = resources ::= (() => d.dispose())

  private var unmounted = false

  override def onMount(node: Any): Unit =
    // uni-dom calls onMount from a MutationObserver callback, which can come after beforeUnmount
    // when the editor is mounted and removed in the same task. An editor created then would leak.
    if !unmounted then create(node.asInstanceOf[dom.HTMLElement])

  private def create(host: dom.HTMLElement): Unit =
    QueryLanguage.register
    val ed = Monaco.editor.create(
      host,
      new EditorOptions:
        override val value                = text.get
        override val language             = QueryLanguage.id
        override val automaticLayout      = true
        override val minimap              = js.Dynamic.literal(enabled = false)
        override val fontSize             = 14
        override val lineNumbers          = "off"
        override val scrollBeyondLastLine = false
        override val theme =
          if dom.window.matchMedia("(prefers-color-scheme: dark)").matches then "vs-dark" else "vs"
    )
    editor = Some(ed)
    MonacoEditor.mounted += 1
    // Editor → Scala. Skip the echo of our own setValue below.
    own(ed.onDidChangeModelContent { _ =>
      val v = ed.getValue()
      if v != text.get then text := v
    })
    // Scala → editor
    own(text.subscribe { v => if v != ed.getValue() then ed.setValue(v) })
    own(diagnostics.subscribe { ds =>
      val model = ed.getModel()
      if model != null && !model.isDisposed() then
        Monaco.editor.setModelMarkers(model, "uniq-typer", QueryLanguage.markers(model, ds))
    })

  override def beforeUnmount: Unit =
    unmounted = true
    resources.foreach(_())
    resources = Nil
    // `create(value = ...)` makes a model the editor owns, so dispose() releases both. The E2E test
    // checks this through MonacoEditor.liveModels after repeated remounts.
    editor.foreach { ed =>
      ed.dispose()
      MonacoEditor.mounted -= 1
    }
    editor = None

  override def render: RxElement =
    div(
      cls            -> "w-full overflow-hidden rounded border border-slate-300 dark:border-slate-600",
      styleAttr      -> s"height: ${heightPx}px",
      data("testid") -> "monaco-host"
    )

object MonacoEditor:
  /** Instances between onMount and beforeUnmount, as this component counts them. */
  var mounted: Int = 0

  /** What Monaco itself still holds: editors and text models in its global registries. */
  def liveEditors: Int = Monaco.editor.getEditors().length
  def liveModels: Int  = Monaco.editor.getModels().length
