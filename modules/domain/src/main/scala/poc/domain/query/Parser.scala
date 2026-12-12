package poc.domain.query

/**
  * A hand-written lexer and recursive-descent parser for the filter language:
  *
  * {{{
  *   query := or
  *   or    := and (("||" | "or") and)*
  *   and   := not (("&&" | "and") not)*
  *   not   := ("!" | "not") not | cmp
  *   cmp   := atom (("==" | "!=" | "<" | "<=" | ">" | ">=" | "~") atom)?
  *   atom  := ident | number | "string" | true | false | "(" or ")"
  * }}}
  *
  * Example: `dept == Engineering && salary >= 120000 && !(name ~ "Sato")`
  */
object Parser:

  enum Tok:
    case Ident(name: String)
    case Num(value: BigDecimal)
    case Str(value: String)
    case Op(symbol: String)
    case LParen, RParen, End

  final case class Token(tok: Tok, span: Span)

  private val keywordOps = Map("and" -> "&&", "or" -> "||", "not" -> "!")
  private val symbols    = Seq("&&", "||", "==", "!=", "<=", ">=", "<", ">", "~", "!")

  def lex(src: String): Either[Diagnostic, Vector[Token]] =
    val out = Vector.newBuilder[Token]
    var i   = 0
    var err = Option.empty[Diagnostic]
    while err.isEmpty && i < src.length do
      val c = src(i)
      if c.isWhitespace then i += 1
      else if c == '(' then { out += Token(Tok.LParen, Span(i, i + 1)); i += 1 }
      else if c == ')' then { out += Token(Tok.RParen, Span(i, i + 1)); i += 1 }
      else if c == '"' then
        val end = src.indexOf('"', i + 1)
        if end < 0 then err = Some(Diagnostic(Span(i, src.length), "unterminated string"))
        else
          out += Token(Tok.Str(src.substring(i + 1, end)), Span(i, end + 1))
          i = end + 1
      else if c.isDigit then
        var j = i
        while j < src.length && (src(j).isDigit || src(j) == '.' || src(j) == '_') do j += 1
        val text = src.substring(i, j).replace("_", "")
        text.toDoubleOption match
          case Some(_) => out += Token(Tok.Num(BigDecimal(text)), Span(i, j))
          case None    => err = Some(Diagnostic(Span(i, j), s"malformed number '${text}'"))
        i = j
      else if c.isLetter || c == '_' then
        var j = i
        while j < src.length && (src(j).isLetterOrDigit || src(j) == '_') do j += 1
        val word = src.substring(i, j)
        val tok  = keywordOps.get(word.toLowerCase).map(Tok.Op(_)).getOrElse(Tok.Ident(word))
        out += Token(tok, Span(i, j))
        i = j
      else
        symbols.find(src.startsWith(_, i)) match
          case Some(s) =>
            out += Token(Tok.Op(s), Span(i, i + s.length))
            i += s.length
          case None =>
            err = Some(Diagnostic(Span(i, i + 1), s"unexpected character '${c}'"))
    err.toLeft(out.result() :+ Token(Tok.End, Span(src.length, src.length)))

  def parse(src: String): Either[Diagnostic, UExpr] =
    lex(src).flatMap(tokens => new Impl(tokens).parseAll())

  private val cmpOps: Map[String, CmpOp] = CmpOp.values.map(op => op.symbol -> op).toMap

  private final class Impl(tokens: Vector[Token]):
    private var pos = 0

    private def peek: Token = tokens(pos)
    private def advance(): Token =
      val t = tokens(pos)
      if pos < tokens.length - 1 then pos += 1
      t

    private def fail[A](t: Token, msg: String): Either[Diagnostic, A] =
      Left(Diagnostic(if t.tok == Tok.End then Span(t.span.start, t.span.start + 1) else t.span, msg))

    def parseAll(): Either[Diagnostic, UExpr] =
      if peek.tok == Tok.End then fail(peek, "empty query")
      else
        orExpr().flatMap { e =>
          if peek.tok == Tok.End then Right(e) else fail(peek, "unexpected token; expected && or ||")
        }

    private def binary(next: () => Either[Diagnostic, UExpr], op: String)(
        build: (UExpr, UExpr, Span) => UExpr
    ): Either[Diagnostic, UExpr] =
      next().flatMap { first =>
        var acc: Either[Diagnostic, UExpr] = Right(first)
        while acc.isRight && peek.tok == Tok.Op(op) do
          advance()
          acc = for l <- acc; r <- next() yield build(l, r, l.span.to(r.span))
        acc
      }

    private def orExpr(): Either[Diagnostic, UExpr]  = binary(() => andExpr(), "||")(UExpr.Or(_, _, _))
    private def andExpr(): Either[Diagnostic, UExpr] = binary(() => notExpr(), "&&")(UExpr.And(_, _, _))

    private def notExpr(): Either[Diagnostic, UExpr] =
      if peek.tok == Tok.Op("!") then
        val bang = advance()
        notExpr().map(e => UExpr.Not(e, bang.span.to(e.span)))
      else cmpExpr()

    private def cmpExpr(): Either[Diagnostic, UExpr] =
      atom().flatMap { l =>
        peek.tok match
          case Tok.Op(sym) if cmpOps.contains(sym) =>
            advance()
            atom().map(r => UExpr.Cmp(cmpOps(sym), l, r, l.span.to(r.span)))
          case _ => Right(l)
      }

    private def atom(): Either[Diagnostic, UExpr] =
      val t = advance()
      t.tok match
        case Tok.Ident(n) if n == "true"  => Right(UExpr.Bool(true, t.span))
        case Tok.Ident(n) if n == "false" => Right(UExpr.Bool(false, t.span))
        case Tok.Ident(n)                 => Right(UExpr.Ident(n, t.span))
        case Tok.Num(v)                   => Right(UExpr.Num(v, t.span))
        case Tok.Str(s)                   => Right(UExpr.Str(s, t.span))
        case Tok.LParen =>
          orExpr().flatMap { e =>
            val close = advance()
            if close.tok == Tok.RParen then Right(e) else fail(close, "expected ')'")
          }
        case Tok.End => fail(t, "unexpected end of query")
        case _       => fail(t, "expected a field, a value, or '('")
  end Impl

end Parser
