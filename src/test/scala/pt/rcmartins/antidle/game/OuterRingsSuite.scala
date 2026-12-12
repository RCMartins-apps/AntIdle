package pt.rcmartins.antidle.game

import balance.{ExplorationBalance, OuterRings}
import OuterRings._
import zio.json._

class OuterRingsSuite extends munit.FunSuite {
  val base = ExplorationBalance.current
  val rule = Rule(2, 8, Map("water" -> 1, "sugar" -> 2), List("water", "sugar"), 2, 5, 50, 100)
  def sample(seed: Int) = generate(base, Settings(seed, List(rule))).toOption.get
  test("seeded generation respects authored sites, guarantees and bounds") {
    assertNotEquals(sample(1), sample(2))
    (1 to 10).foreach { seed =>
      val tiles = sample(seed)
      assertEquals(tiles, sample(seed))
      assertEquals(tiles.size, 8)
      assertEquals(tiles.map(_.resource).toSet, Set("water", "sugar"))
      assert(
        tiles.forall(t =>
          t.knowledge >= 2 && t.knowledge <= 5 && t.deposit >= 50 && t.deposit <= 100
        )
      )
      val d = applyTo(base, tiles)
      assertEquals(d.hexes.map(h => (h.q, h.r)).distinct.size, d.hexes.size)
    }
    assert(generate(base, Settings(1, List(rule.copy(count = 1)))).isLeft)
    assert(generate(base, Settings(1, List(rule.copy(count = 10)))).isLeft)
  }

  test("saved tile snapshots resolve per-site destinations independently of current rules") {
    val tiles = sample(3)
    val d = pt.rcmartins.antidle.model.ExplorationData(generatedTiles = tiles)
    val saved = d.toJson.fromJson[pt.rcmartins.antidle.model.ExplorationData].toOption.get
    ExplorationBalance.duringLoad(saved.generatedTiles) {
      val tile = tiles.head
      val route = ExplorationDestination.all.find(_.id == tile.id + "~" + tile.id).get
      assertEquals(ExplorationHelper.resource(route), tile.resource)
      assertEquals(ExplorationMap.deposits(route.id), tile.deposit * Constants.u)
    }
    assertEquals(ExplorationBalance.current, base)
  }

}
