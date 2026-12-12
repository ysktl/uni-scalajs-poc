package poc.app.monaco

import org.scalajs.dom

import scala.scalajs.js
import scala.scalajs.js.annotation.JSImport

/**
  * A hand-written facade for the part of Monaco's API this app uses. It imports only
  * `editor.api` (no bundled languages), so the bundle stays small; Vite resolves the bare
  * specifier through monaco-editor's `exports` map. Workers are configured in web/main.js.
  */
@js.native
@JSImport("monaco-editor/editor/editor.api", JSImport.Namespace)
object Monaco extends js.Object:
  val editor: EditorApi       = js.native
  val languages: LanguagesApi = js.native

@js.native
trait IDisposable extends js.Object:
  def dispose(): Unit = js.native

@js.native
trait IPosition extends js.Object:
  val lineNumber: Int = js.native
  val column: Int     = js.native

@js.native
trait ITextModel extends IDisposable:
  def getValue(): String                    = js.native
  def getPositionAt(offset: Int): IPosition = js.native
  def getOffsetAt(position: IPosition): Int = js.native
  def isDisposed(): Boolean                 = js.native

@js.native
trait IStandaloneCodeEditor extends IDisposable:
  def getValue(): String                                              = js.native
  def setValue(value: String): Unit                                   = js.native
  def getModel(): ITextModel                                          = js.native
  def onDidChangeModelContent(listener: js.Function1[js.Any, Unit]): IDisposable = js.native
  def focus(): Unit                                                   = js.native
  def layout(): Unit                                                  = js.native

/** `monaco.editor.IStandaloneEditorConstructionOptions`, the fields we set. */
trait EditorOptions extends js.Object:
  val value: js.UndefOr[String]                = js.undefined
  val language: js.UndefOr[String]             = js.undefined
  val theme: js.UndefOr[String]                = js.undefined
  val automaticLayout: js.UndefOr[Boolean]     = js.undefined
  val minimap: js.UndefOr[js.Object]           = js.undefined
  val fontSize: js.UndefOr[Int]                = js.undefined
  val lineNumbers: js.UndefOr[String]          = js.undefined
  val scrollBeyondLastLine: js.UndefOr[Boolean] = js.undefined

/** `monaco.editor.IMarkerData`. Severity 8 is Error, 4 Warning (MarkerSeverity). */
trait MarkerData extends js.Object:
  val message: String
  val severity: Int
  val startLineNumber: Int
  val startColumn: Int
  val endLineNumber: Int
  val endColumn: Int

@js.native
trait EditorApi extends js.Object:
  def create(element: dom.HTMLElement, options: EditorOptions): IStandaloneCodeEditor = js.native
  def setModelMarkers(model: ITextModel, owner: String, markers: js.Array[MarkerData]): Unit = js.native
  def getEditors(): js.Array[IStandaloneCodeEditor]                                     = js.native
  def getModels(): js.Array[ITextModel]                                                 = js.native
  def setTheme(theme: String): Unit                                                      = js.native

@js.native
trait LanguagesApi extends js.Object:
  def register(language: js.Object): Unit                                     = js.native
  def setMonarchTokensProvider(languageId: String, rules: js.Object): IDisposable = js.native
  def registerCompletionItemProvider(languageId: String, provider: js.Object): IDisposable = js.native
  def setLanguageConfiguration(languageId: String, conf: js.Object): IDisposable = js.native
  val CompletionItemKind: js.Dynamic                                          = js.native
