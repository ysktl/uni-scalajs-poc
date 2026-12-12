package poc.app.monaco

import poc.domain.*
import poc.domain.query.{Diagnostic, Severity}

import scala.scalajs.js
import scala.scalajs.js.JSConverters.*

/**
  * Registers the filter language with Monaco. Highlighting and completion are generated from the
  * same `Field` and `VType` definitions the type checker uses, so they can't drift apart.
  */
object QueryLanguage:
  val id = "uniq"

  private val enumTypes: Seq[VType[?]] = Seq(VType.TDept, VType.TLevel)

  private def constantNames: Seq[(String, String)] =
    enumTypes.flatMap(t => VType.constants(t).toSeq.flatten.map((name, _) => name -> t.name))

  /**
    * Monaco keeps languages and providers in global registries that outlive any editor, so they are
    * registered once per page load, not per mount (a per-mount registration would duplicate
    * completion items on every remount).
    */
  lazy val register: Unit =
    val langs = Monaco.languages
    langs.register(js.Dynamic.literal(id = id))
    langs.setLanguageConfiguration(
      id,
      js.Dynamic.literal(
        brackets = js.Array(js.Array("(", ")")),
        autoClosingPairs = js.Array(js.Dynamic.literal(open = "(", close = ")"), js.Dynamic.literal(open = "\"", close = "\""))
      )
    )
    langs.setMonarchTokensProvider(
      id,
      js.Dynamic.literal(
        fields = Field.all.map(_.key).toJSArray,
        constants = constantNames.map(_._1).toJSArray,
        keywords = js.Array("and", "or", "not", "true", "false"),
        tokenizer = js.Dynamic.literal(
          root = js.Array(
            js.Array(
              "[a-zA-Z_]\\w*",
              js.Dynamic.literal(cases =
                js.Dynamic.literal(
                  "@fields"    -> "variable",
                  "@constants" -> "type",
                  "@keywords"  -> "keyword",
                  "@default"   -> "invalid"
                )
              )
            ),
            js.Array("\\d[\\d_]*(\\.\\d+)?", "number"),
            js.Array("\"[^\"]*\"", "string"),
            js.Array("&&|\\|\\||==|!=|<=|>=|<|>|~|!", "operator"),
            js.Array("[()]", "@brackets")
          )
        )
      )
    )
    val kinds = langs.CompletionItemKind
    langs.registerCompletionItemProvider(
      id,
      js.Dynamic.literal(provideCompletionItems = { (model: js.Dynamic, position: js.Dynamic) =>
        val word  = model.getWordUntilPosition(position)
        val range = js.Dynamic.literal(
          startLineNumber = position.lineNumber,
          endLineNumber = position.lineNumber,
          startColumn = word.startColumn,
          endColumn = word.endColumn
        )
        def item(label: String, kind: js.Dynamic, detail: String) =
          js.Dynamic.literal(label = label, kind = kind, insertText = label, detail = detail, range = range)
        val fields = Field.all.map(f => item(f.key, kinds.Field, s"${f.label}: ${f.vtype.name}"))
        val consts = constantNames.map((n, t) => item(n, kinds.EnumMember, t))
        js.Dynamic.literal(suggestions = (fields ++ consts).toJSArray)
      }: js.Function2[js.Dynamic, js.Dynamic, js.Dynamic])
    )

  /** Diagnostics to Monaco markers. Offsets become line/column positions through the model. */
  def markers(model: ITextModel, diagnostics: Seq[Diagnostic]): js.Array[MarkerData] =
    diagnostics.map { d =>
      val start = model.getPositionAt(d.span.start)
      val end   = model.getPositionAt(math.max(d.span.end, d.span.start + 1))
      new MarkerData:
        val message         = d.message
        val severity        = if d.severity == Severity.Error then 8 else 4
        val startLineNumber = start.lineNumber
        val startColumn     = start.column
        val endLineNumber   = end.lineNumber
        val endColumn       = end.column
    }.toJSArray
