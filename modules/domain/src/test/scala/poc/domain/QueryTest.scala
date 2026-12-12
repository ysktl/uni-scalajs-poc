package poc.domain

import poc.domain.query.*
import wvlet.uni.test.*

import scala.compiletime.testing.typeCheckErrors

class QueryTest extends UniTest:
  private val rows = DataGen.employees(2_000)

  private def run(q: String): Vector[Employee] =
    Query.compile(q) match
      case Right(query) => rows.filter(query.predicate)
      case Left(errs)   => fail(s"${q}: ${errs.map(_.message).mkString("; ")}")

  private def errors(q: String): List[Diagnostic] =
    Query.compile(q) match
      case Left(errs) => errs
      case Right(_)   => fail(s"expected '${q}' to be rejected")

  test("number literals take the type of the field they are compared with") {
    val rich = run("salary >= 120000")
    rich.nonEmpty shouldBe true
    rich.forall(_.salary.toCents >= 12_000_000L) shouldBe true
  }

  test("enum constants resolve against the field's type, on either side") {
    run("dept == Engineering").forall(_.dept == Dept.Engineering) shouldBe true
    run("Engineering == dept") shouldBe run("dept == Engineering")
  }

  test("enums compare by declaration order") {
    run("level >= Staff").map(_.level).toSet shouldBe Set(Level.Staff, Level.Principal)
  }

  test("boolean logic, parentheses, and contains") {
    val r = run("""(dept == Sales || dept == Finance) && !active && name ~ "sato"""")
    r.forall(e => Set(Dept.Sales, Dept.Finance)(e.dept) && !e.active && e.name.toLowerCase.contains("sato")) shouldBe true
  }

  test("keywords and symbols are interchangeable") {
    run("age > 40 and not active") shouldBe run("age > 40 && !active")
  }

  test("type errors point at the offending span") {
    val e1 = errors("""salary ~ "100"""").head
    e1.message shouldBe "expected String, but this is Money"
    e1.span shouldBe Span(0, 6)

    val e2 = errors("age > Engineering").head
    e2.message shouldBe "expected Int, but 'Engineering' is a Dept"
    "age > Engineering".substring(e2.span.start, e2.span.end) shouldBe "Engineering"
  }

  test("independent errors are all reported") {
    errors("salry > 10 && dept == Enginering").map(_.message) shouldMatch { case List(a, b) =>
      a shouldContain "did you mean 'salary'"
      b shouldContain "did you mean 'Engineering'"
    }
  }

  test("ordering operators don't apply to Boolean") {
    errors("active < true").head.message shouldContain "doesn't apply to Boolean"
  }

  test("a condition must be Boolean") {
    errors("salary").head.message shouldBe "expected Boolean, but this is Money"
    errors("active && age").head.message shouldBe "expected Boolean, but this is Int"
  }

  test("parse errors") {
    errors("dept ==").head.message shouldContain "unexpected end"
    errors("(age > 3").head.message shouldContain "expected ')'"
    errors("name ~ \"abc").head.message shouldContain "unterminated"
  }

  test("an enum constant alone gets a hint") {
    errors("Engineering").head.message shouldBe "expected Boolean, but 'Engineering' is a Dept"
  }

class SchemaTest extends UniTest:
  private val e = DataGen.employees(1).head

  test("Field.set only writes values of the field's type") {
    Field.set(Field.Salary, Money.units(1))(e).salary shouldBe Money.units(1)
    Field.modify(Field.Salary)(_.scaleBp(1_000))(e).salary shouldBe e.salary.scaleBp(1_000)
  }

  test("read-only fields and wrong value types are rejected at compile time") {
    typeCheckErrors("Field.set(Field.Id, EmployeeId(3))(e)").nonEmpty shouldBe true
    typeCheckErrors("Field.set(Field.Salary, 100)(e)").nonEmpty shouldBe true
    typeCheckErrors("Field.set(Field.Name, \"x\")(e)") shouldBe empty
  }

  test("Money is not a number") {
    typeCheckErrors("Money.units(1) + 5").nonEmpty shouldBe true
    typeCheckErrors("val i: Int = EmployeeId(1)").nonEmpty shouldBe true
  }

  test("Money arithmetic in cents") {
    Money.units(100).scaleBp(500) shouldBe Money.units(105)
    Money.cents(123_456_78).show shouldBe "$123,456.78"
  }

  test("VType.same proves type equality") {
    VType.same(VType.TMoney, VType.TMoney).isDefined shouldBe true
    VType.same(VType.TMoney, VType.TInt) shouldBe None
  }

  test("DataGen is deterministic") {
    DataGen.employees(100, seed = 7) shouldBe DataGen.employees(100, seed = 7)
  }
