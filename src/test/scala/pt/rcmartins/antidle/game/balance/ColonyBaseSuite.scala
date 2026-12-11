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

  test("jobs accept zero rates and reject invalid tick increments and staffing") {
    val base = ColonyBase.current
    val jobs = base.jobs.copy(sugarPenaltyPerSecond = 0L, aphidProteinPerSecond = 0L)
    val updated = base.copy(jobs = jobs)
    assertEquals(ColonyBase.checked(updated.toJson), Right(updated))
    assert(ColonyBase.checked(updated.copy(jobs = jobs.copy(waterPerSecond = 1L)).toJson).isLeft)
    assert(ColonyBase.checked(updated.copy(jobs = jobs.copy(aphidsPerTender = 0)).toJson).isLeft)
    val old =
      s"""{"startingStock":${base.startingStock.toJson},"storage":${base.storage.toJson},"broodPlaces":${base.broodPlaces},"colonyPlaces":${base.colonyPlaces}}"""
    assertEquals(ColonyBase.checked(old).map(_.jobs), Right(ColonyBase.Jobs()))
  }

}
