package poc.domain.query

import poc.domain.*

/**
  * The typed syntax tree. `Expr[A]` is an expression that evaluates to an `A`, so a filter is an
  * `Expr[Boolean]` and the compiler rejects ill-typed trees such as `And(Col(Field.Salary), ...)`.
  * The type checker below is the only way to turn user text into one.
  */
enum Expr[A]:
  case Lit(value: A, tpe: VType[A])
  case Col(field: Field[A, ?])
  case Compare[B](op: CmpOp, l: Expr[B], r: Expr[B], tpe: VType[B]) extends Expr[Boolean]
  case Contains(l: Expr[String], r: Expr[String])                    extends Expr[Boolean]
  case And(l: Expr[Boolean], r: Expr[Boolean])                       extends Expr[Boolean]
  case Or(l: Expr[Boolean], r: Expr[Boolean])                        extends Expr[Boolean]
  case Not(e: Expr[Boolean])                                         extends Expr[Boolean]

object Expr:
  /**
    * Compile once into a closure, so filtering 100k rows doesn't re-walk the tree per row. The
    * return type follows the GADT index: a `Compare` case is known to produce a `Boolean`.
    */
  def compile[A](e: Expr[A]): Employee => A =
    e match
      case Lit(v, _) => _ => v
      case Col(f)    => f.get
      case Compare(op, l, r, tpe) =>
        val (fl, fr, ord) = (compile(l), compile(r), VType.ordering(tpe))
        row => op.test(ord.compare(fl(row), fr(row)))
      case Contains(l, r) =>
        val (fl, fr) = (compile(l), compile(r))
        row => fl(row).toLowerCase.contains(fr(row).toLowerCase)
      case And(l, r) =>
        val (fl, fr) = (compile(l), compile(r))
        row => fl(row) && fr(row)
      case Or(l, r) =>
        val (fl, fr) = (compile(l), compile(r))
        row => fl(row) || fr(row)
      case Not(x) =>
        val f = compile(x)
        row => !f(row)

  /** A rendering of the tree with each node's static type, for the Query Studio. */
  def explain[A](e: Expr[A], indent: String = ""): String =
    val next = indent + "  "
    e match
      case Lit(v, t)           => s"${indent}Lit(${VType.show(t, v)}): ${t.name}"
      case Col(f)              => s"${indent}Col(${f.key}): ${f.vtype.name}"
      case Compare(op, l, r, t) =>
        s"${indent}Compare(${op.symbol}) on ${t.name}: Boolean\n${explain(l, next)}\n${explain(r, next)}"
      case Contains(l, r) => s"${indent}Contains: Boolean\n${explain(l, next)}\n${explain(r, next)}"
      case And(l, r)      => s"${indent}And: Boolean\n${explain(l, next)}\n${explain(r, next)}"
      case Or(l, r)       => s"${indent}Or: Boolean\n${explain(l, next)}\n${explain(r, next)}"
      case Not(x)         => s"${indent}Not: Boolean\n${explain(x, next)}"

end Expr

/** An expression together with the evidence of its type, as the checker infers it. */
final case class Typed[A](tpe: VType[A], expr: Expr[A])

/** A query that parsed and type-checked: it can only be built by [[Query.compile]]. */
final class Query private (val source: String, val expr: Expr[Boolean]):
  val predicate: Employee => Boolean = Expr.compile(expr)
  override def toString: String      = s"Query(${source})"

object Query:
  /** Parse and type-check. Errors from independent subtrees are all reported, not just the first. */
  def compile(source: String): Either[List[Diagnostic], Query] =
    Parser.parse(source).left.map(List(_)).flatMap(u => Typer.check(u, VType.TBool)).map(new Query(source, _))

/** Bidirectional type checking from [[UExpr]] to [[Expr]]. */
object Typer:
  type Result[A] = Either[List[Diagnostic], A]

  private def err[A](span: Span, msg: String): Result[A] = Left(List(Diagnostic(span, msg)))

  /** Combine two results, keeping the errors of both. */
  private def both[A, B, C](a: Result[A], b: Result[B])(f: (A, B) => C): Result[C] =
    (a, b) match
      case (Right(x), Right(y)) => Right(f(x, y))
      case _                    => Left(a.left.getOrElse(Nil) ++ b.left.getOrElse(Nil))

  /** Literals without a type of their own: numbers and bare identifiers that name no field. */
  private def needsExpectedType(u: UExpr): Boolean =
    u match
      case UExpr.Num(_, _)      => true
      case UExpr.Ident(name, _) => Field.byKey(name).isEmpty
      case _                    => false

  def infer(u: UExpr): Result[Typed[?]] =
    u match
      case UExpr.Ident(name, span) =>
        Field.byKey(name) match
          case Some(f) => Right(typedColumn(f))
          case None    => err(span, unknownIdent(name))
      case UExpr.Num(v, _)  => Right(Typed(VType.TDouble, Expr.Lit(v.toDouble, VType.TDouble)))
      case UExpr.Str(s, _)  => Right(Typed(VType.TString, Expr.Lit(s, VType.TString)))
      case UExpr.Bool(b, _) => Right(Typed(VType.TBool, Expr.Lit(b, VType.TBool)))
      case UExpr.Not(e, _)  => check(e, VType.TBool).map(x => Typed(VType.TBool, Expr.Not(x)))
      case UExpr.And(l, r, _) =>
        both(check(l, VType.TBool), check(r, VType.TBool))((a, b) => Typed(VType.TBool, Expr.And(a, b)))
      case UExpr.Or(l, r, _) =>
        both(check(l, VType.TBool), check(r, VType.TBool))((a, b) => Typed(VType.TBool, Expr.Or(a, b)))
      case UExpr.Cmp(CmpOp.Has, l, r, _) =>
        both(check(l, VType.TString), check(r, VType.TString))((a, b) => Typed(VType.TBool, Expr.Contains(a, b)))
      case UExpr.Cmp(op, l, r, span) =>
        // Type the side that has a type of its own first, then check the other against it, so
        // that `salary > 1000` reads 1000 as Money and `Engineering == dept` works too.
        val (first, second) = if needsExpectedType(l) && !needsExpectedType(r) then (r, l) else (l, r)
        infer(first).flatMap { case t: Typed[a] =>
          check(second, t.tpe).flatMap { other =>
            val (lhs, rhs) = if first eq l then (t.expr, other) else (other, t.expr)
            comparison(op, lhs, rhs, t.tpe, span)
          }
        }

  private def typedColumn[A](f: Field[A, ?]): Typed[A] = Typed(f.vtype, Expr.Col(f))

  private def comparison[A](op: CmpOp, l: Expr[A], r: Expr[A], t: VType[A], span: Span): Result[Typed[?]] =
    if op.isOrdering && t == VType.TBool then
      err(span, s"'${op.symbol}' doesn't apply to Boolean; use == or !=")
    else Right(Typed(VType.TBool, Expr.Compare(op, l, r, t)))

  /** Check `u` against an expected type, using it to read literals that have no type alone. */
  def check[A](u: UExpr, expected: VType[A]): Result[Expr[A]] =
    u match
      case UExpr.Num(n, span) =>
        VType.fromNumber(expected, n).left.map(m => List(Diagnostic(span, m))).map(Expr.Lit(_, expected))
      case UExpr.Ident(name, span) if Field.byKey(name).isEmpty =>
        VType.constants(expected) match
          case Some(cs) =>
            cs.collectFirst { case (n, v) if n.equalsIgnoreCase(name) => Expr.Lit(v, expected) }
              .toRight(List(Diagnostic(span, s"'${name}' is not a ${expected.name}${suggest(name, cs.map(_._1))}")))
          case None =>
            constantType(name) match
              case Some(t) => err(span, s"expected ${expected.name}, but '${name}' is a ${t}")
              case None    => err(span, unknownIdent(name))
      case _ =>
        infer(u).flatMap { case t: Typed[b] =>
          VType.same(t.tpe, expected) match
            case Some(ev) => Right(ev.substituteCo(t.expr))
            case None     => err(u.span, s"expected ${expected.name}, but this is ${t.tpe.name}")
        }

  /** The enum type that has a constant called `name`, if any. */
  private def constantType(name: String): Option[String] =
    Seq(VType.TDept, VType.TLevel).collectFirst {
      case t if VType.constants(t).exists(_.exists(_._1.equalsIgnoreCase(name))) => t.name
    }

  private def unknownIdent(name: String): String =
    constantType(name) match
      case Some(tpe) => s"'${name}' is a ${tpe} value; compare it with a field, e.g. ${tpe.toLowerCase} == ${name}"
      case None      => s"unknown field '${name}'${suggest(name, Field.all.map(_.key))}"

  private def suggest(name: String, candidates: Seq[String]): String =
    candidates
      .map(c => c -> distance(name.toLowerCase, c.toLowerCase))
      .filter(_._2 <= 2)
      .minByOption(_._2)
      .fold("")((c, _) => s"; did you mean '${c}'?")

  private def distance(a: String, b: String): Int =
    val d = Array.tabulate(a.length + 1, b.length + 1)((i, j) => if i == 0 then j else if j == 0 then i else 0)
    for i <- 1 to a.length; j <- 1 to b.length do
      d(i)(j) = Seq(d(i - 1)(j) + 1, d(i)(j - 1) + 1, d(i - 1)(j - 1) + (if a(i - 1) == b(j - 1) then 0 else 1)).min
    d(a.length)(b.length)

end Typer
