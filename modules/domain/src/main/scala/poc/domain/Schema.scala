package poc.domain

/**
  * The value types a column can hold, as a GADT: `VType[A]` is evidence that values of a column are
  * `A`. Everything type-directed (ordering, literal parsing, display, the query language's type
  * checker) is derived from this one closed set, so adding a case is a compile error everywhere it
  * isn't handled yet.
  */
enum VType[A](val name: String):
  case TId     extends VType[EmployeeId]("Id")
  case TInt    extends VType[Int]("Int")
  case TDouble extends VType[Double]("Double")
  case TString extends VType[String]("String")
  case TBool   extends VType[Boolean]("Boolean")
  case TMoney  extends VType[Money]("Money")
  case TDept   extends VType[Dept]("Dept")
  case TLevel  extends VType[Level]("Level")

object VType:
  /**
    * A proof that two value types are the same type, or `None`. The nested matches let the
    * compiler refine `A` and `B` separately; on each matching pair both are known to be the same
    * concrete type, so `=:=` is summoned without a cast.
    */
  def same[A, B](a: VType[A], b: VType[B]): Option[A =:= B] =
    a match
      case TId     => b match { case TId     => Some(summon[A =:= B]); case _ => None }
      case TInt    => b match { case TInt    => Some(summon[A =:= B]); case _ => None }
      case TDouble => b match { case TDouble => Some(summon[A =:= B]); case _ => None }
      case TString => b match { case TString => Some(summon[A =:= B]); case _ => None }
      case TBool   => b match { case TBool   => Some(summon[A =:= B]); case _ => None }
      case TMoney  => b match { case TMoney  => Some(summon[A =:= B]); case _ => None }
      case TDept   => b match { case TDept   => Some(summon[A =:= B]); case _ => None }
      case TLevel  => b match { case TLevel  => Some(summon[A =:= B]); case _ => None }

  def ordering[A](t: VType[A]): Ordering[A] =
    t match
      case TId     => summon[Ordering[EmployeeId]]
      case TInt    => Ordering.Int
      case TDouble => Ordering.Double.TotalOrdering
      case TString => Ordering.String
      case TBool   => Ordering.Boolean
      case TMoney  => summon[Ordering[Money]]
      case TDept   => Ordering.by[Dept, Int](_.ordinal)
      case TLevel  => Ordering.by[Level, Int](_.ordinal)

  def show[A](t: VType[A], v: A): String =
    t match
      case TId     => s"#${v.value}"
      case TInt    => v.toString
      case TDouble => "%.2f".format(v: Double) // the f"" macro ignores GADT refinement of v
      case TString => v
      case TBool   => if v then "yes" else "no"
      case TMoney  => v.show
      case TDept   => v.toString
      case TLevel  => v.toString

  /** The named constants of an enum type: identifiers like `Engineering` in a query. */
  def constants[A](t: VType[A]): Option[Seq[(String, A)]] =
    t match
      case TDept  => Some(Dept.values.toSeq.map(d => d.toString -> d))
      case TLevel => Some(Level.values.toSeq.map(l => l.toString -> l))
      case _      => None

  /** Types whose values are written as number literals in a query. */
  def fromNumber[A](t: VType[A], n: BigDecimal): Either[String, A] =
    t match
      case TInt if n.isValidInt => Right(n.toIntExact)
      case TInt                 => Left(s"${n} is not an Int")
      case TDouble              => Right(n.toDouble)
      case TMoney               => Right(Money.cents((n * 100).setScale(0, BigDecimal.RoundingMode.HALF_UP).toLongExact))
      case TId if n.isValidInt  => Right(EmployeeId(n.toIntExact))
      case other                => Left(s"a number can't be a ${other.name}")

end VType

/** Phantom marker types for whether a column can be edited. They have no values. */
sealed trait Access
sealed trait ReadOnly  extends Access
sealed trait ReadWrite extends Access

/**
  * The columns of [[Employee]], as a GADT indexed by the value type `A` and an access marker `W`.
  * `Field.Salary: Field[Money, ReadWrite]` carries its getter, so code that holds a `Field[A, ?]`
  * reads an `A` from a row without any casts, and only `ReadWrite` fields can be passed to
  * [[Field.set]].
  */
enum Field[A, W <: Access](val key: String, val label: String, val vtype: VType[A], val get: Employee => A):
  case Id     extends Field[EmployeeId, ReadOnly]("id", "ID", VType.TId, _.id)
  case Name   extends Field[String, ReadWrite]("name", "Name", VType.TString, _.name)
  case City   extends Field[String, ReadWrite]("city", "City", VType.TString, _.city)
  case Dept   extends Field[poc.domain.Dept, ReadWrite]("dept", "Dept", VType.TDept, _.dept)
  case Level  extends Field[poc.domain.Level, ReadWrite]("level", "Level", VType.TLevel, _.level)
  case Salary extends Field[Money, ReadWrite]("salary", "Salary", VType.TMoney, _.salary)
  case Age    extends Field[Int, ReadOnly]("age", "Age", VType.TInt, _.age)
  case Score  extends Field[Double, ReadWrite]("score", "Score", VType.TDouble, _.score)
  case Active extends Field[Boolean, ReadWrite]("active", "Active", VType.TBool, _.active)

object Field:
  type Any = Field[?, ? <: Access]

  val all: Seq[Field.Any] = Field.values.toSeq

  def byKey(key: String): Option[Field.Any] = all.find(_.key == key)

  /**
    * Write `value` into the `field` of a row. Only `ReadWrite` fields are accepted, and `value` must
    * have the field's own type: `set(Field.Salary, "a lot")` and `set(Field.Id, ...)` are compile
    * errors.
    */
  def set[A](field: Field[A, ReadWrite], value: A)(e: Employee): Employee =
    field match
      case Name   => e.copy(name = value)
      case City   => e.copy(city = value)
      case Dept   => e.copy(dept = value)
      case Level  => e.copy(level = value)
      case Salary => e.copy(salary = value)
      case Score  => e.copy(score = value)
      case Active => e.copy(active = value)

  /** Change a field by a function of its old value. */
  def modify[A](field: Field[A, ReadWrite])(f: A => A)(e: Employee): Employee =
    set(field, f(field.get(e)))(e)
