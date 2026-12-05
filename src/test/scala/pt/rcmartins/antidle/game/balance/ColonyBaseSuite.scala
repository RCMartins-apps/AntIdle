package pt.rcmartins.antidle.game.balance

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.model.AllData
import zio.json._

class ColonyBaseSuite extends FunSuite {
  test("fresh colonies take stock and capacities from the embedded colony base") {
    val game = AllData.initial
    assertEquals(game.basicResources.sugar.amount, 10L * u)
    assertEquals(game.basicResources.sugar.maxAmount, 1000L * u)
    assertEquals(game.basicResources.knowledge.maxAmount, Long.MaxValue)
    assertEquals(game.nestAttributes.maxEggsCount, 2)
    assertEquals(game.nestAttributes.maxAntsCount, 10)
  }

  test("reject starting stock that exceeds base storage") {
    val valid = ColonyBase.current
    val invalid =
      valid.copy(startingStock = valid.startingStock.copy(sugar = valid.storage.sugar + u))
    assertEquals(
      ColonyBase.checked(invalid.toJson),
      Left("Starting stock must fit in base storage")
    )
  }

}
