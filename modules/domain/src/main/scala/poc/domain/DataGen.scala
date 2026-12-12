package poc.domain

/** Deterministic dummy rows: the same seed gives the same table, so E2E tests can assert on it. */
object DataGen:
  private val first = Vector(
    "Aiko", "Haruto", "Yui", "Sota", "Mei", "Ren", "Hina", "Yuto", "Sakura", "Riku", "Alice", "Bob",
    "Carol", "Dave", "Erin", "Frank", "Grace", "Heidi", "Ivan", "Judy", "Mallory", "Niaj", "Olivia",
    "Peggy"
  )
  private val last = Vector(
    "Sato", "Suzuki", "Takahashi", "Tanaka", "Watanabe", "Ito", "Yamamoto", "Nakamura", "Kobayashi",
    "Kato", "Smith", "Johnson", "Brown", "Garcia", "Miller", "Davis", "Martin", "Lee"
  )
  private val cities = Vector(
    "Tokyo", "Osaka", "Kyoto", "Sapporo", "Fukuoka", "Nagoya", "Sendai", "Seattle", "Berlin", "London"
  )

  /** xorshift32: tiny, fast, and identical on every platform. */
  final class Rng(seed: Int):
    private var s = if seed == 0 then 0x9e3779b9 else seed
    def nextInt(): Int =
      s ^= s << 13; s ^= s >>> 17; s ^= s << 5
      s
    def below(n: Int): Int     = Math.floorMod(nextInt(), n)
    def unit(): Double         = below(1_000_000) / 1_000_000.0
    def pick[A](v: Vector[A]): A = v(below(v.length))

  def employees(n: Int, seed: Int = 42): Vector[Employee] =
    val rng = Rng(seed)
    Vector.tabulate(n) { i =>
      val level = Level.fromOrdinal(rng.below(Level.values.length))
      val base  = 40_000 + level.ordinal * 25_000
      Employee(
        id = EmployeeId(i + 1),
        name = s"${rng.pick(first)} ${rng.pick(last)}",
        city = rng.pick(cities),
        dept = Dept.fromOrdinal(rng.below(Dept.values.length)),
        level = level,
        salary = Money.units(base + rng.below(30_000)),
        age = 22 + rng.below(43),
        score = math.round(rng.unit() * 500) / 100.0,
        active = rng.below(10) != 0
      )
    }
