package poc.domain.query

/** A half-open range `[start, end)` of character offsets in the query text. */
final case class Span(start: Int, end: Int):
  def to(other: Span): Span = Span(start, other.end)

enum Severity:
  case Error, Warning

final case class Diagnostic(span: Span, message: String, severity: Severity = Severity.Error)

enum CmpOp(val symbol: String):
  case Eq  extends CmpOp("==")
  case Ne  extends CmpOp("!=")
  case Lt  extends CmpOp("<")
  case Le  extends CmpOp("<=")
  case Gt  extends CmpOp(">")
  case Ge  extends CmpOp(">=")
  /** Substring match, for strings only. */
  case Has extends CmpOp("~")

  def test(c: Int): Boolean =
    this match
      case Eq  => c == 0
      case Ne  => c != 0
      case Lt  => c < 0
      case Le  => c <= 0
      case Gt  => c > 0
      case Ge  => c >= 0
      case Has => c == 0

  def isOrdering: Boolean = this match
    case Lt | Le | Gt | Ge => true
    case _                 => false

/** The untyped syntax tree that the parser produces. Every node knows where it came from. */
enum UExpr:
  case Ident(name: String, span: Span)
  case Num(value: BigDecimal, span: Span)
  case Str(value: String, span: Span)
  case Bool(value: Boolean, span: Span)
  case Cmp(op: CmpOp, l: UExpr, r: UExpr, span: Span)
  case And(l: UExpr, r: UExpr, span: Span)
  case Or(l: UExpr, r: UExpr, span: Span)
  case Not(e: UExpr, span: Span)

  def span: Span
