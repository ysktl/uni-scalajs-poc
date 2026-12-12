package poc.domain

/** Row identity. Opaque: an `EmployeeId` can't be mixed up with an age or a score. */
opaque type EmployeeId = Int

object EmployeeId:
  def apply(n: Int): EmployeeId                 = n
  extension (id: EmployeeId) def value: Int     = id
  given Ordering[EmployeeId]                    = Ordering.Int

/**
  * Money in cents. Opaque over `Long`, so salaries never pass through floating point and can't be
  * added to a plain number by accident: `salary + 5` doesn't compile, `salary + Money.units(5)` does.
  */
opaque type Money = Long

object Money:
  val zero: Money                       = 0L
  def cents(c: Long): Money             = c
  def units(u: Long): Money             = u * 100L
  given Ordering[Money]                 = Ordering.Long

  extension (m: Money)
    def toCents: Long                   = m
    def +(o: Money): Money              = m + o
    def -(o: Money): Money              = m - o
    /** Scale by a percentage given in basis points (1% = 100bp), rounding half up. */
    def scaleBp(bp: Int): Money         = Math.floorDiv(m * (10_000L + bp) + 5_000L, 10_000L)
    def show: String                    =
      val units = m / 100
      val grouped = units.toString.reverse.grouped(3).mkString(",").reverse
      f"$$${grouped}.${math.abs(m % 100)}%02d"

enum Dept:
  case Engineering, Sales, Marketing, Finance, Support, Research

/** Ordered by seniority: `level >= Senior` compares by ordinal. */
enum Level:
  case Junior, Mid, Senior, Staff, Principal

final case class Employee(
    id: EmployeeId,
    name: String,
    city: String,
    dept: Dept,
    level: Level,
    salary: Money,
    age: Int,
    score: Double,
    active: Boolean
)
