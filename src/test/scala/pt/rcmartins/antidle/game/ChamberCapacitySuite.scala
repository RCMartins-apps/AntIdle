package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.game.saves.{AllDataForSave, SaveLoad}
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.BasicResources.BasicResource
import pt.rcmartins.antidle.model.Chamber._
import zio.json._

class ChamberCapacitySuite extends FunSuite {
  test("fresh chambers begin at zero and the first purchase applies exactly one bonus") {
    val initial = AllData.initial
    assertEquals(initial.nestAttributes.chambers, AllChamberData())
    assertEquals(
      Construction.nextCost(initial.nestAttributes, ChamberType.Queen).tunnelingSpace,
      375000L
    )
    assertEquals(
      Construction.nextCost(initial.nestAttributes, ChamberType.FoodStorage).tunnelingSpace,
      570000L
    )
    val storage = ChamberBonuses.completeUpgrade(initial, ChamberType.FoodStorage)
    assertEquals(storage.nestAttributes.chambers.foodStorageChamber.level, 1)
    assertEquals(storage.basicResources.sugar.maxAmount, 2000L * u)
    val queen = ChamberBonuses.completeUpgrade(storage, ChamberType.Queen)
    assertEquals(queen.nestAttributes.maxEggsCount, 4)
  }

  test("legacy levels migrate once and capacities are derived without discarding stock") {
    val initial = AllData.initial
    val chambers = AllChamberData(
      queenChamber = QueenChamber(2),
      foodStorageChamber = FoodStorageChamber(3)
    )
    val legacy = initial.copy(
      basicResources = initial.basicResources.copy(sugar = BasicResource(4500L * u, 5000L * u)),
      nestAttributes = initial.nestAttributes.copy(
        chambers = chambers,
        dryClearingOutpost = true,
        buildQueue =
          List(BuildTask(ChamberType.FoodStorage, Construction.cost(ChamberType.FoodStorage, 2)))
      ),
      ants = initial.ants.copy(smallWorkers = 100L * u, eggOrders = 2)
    )
    val saved = AllDataForSave.fromAllData(legacy).copy(version = 7)
    val legacyJson = saved.toJson
      .replace(
        """"amount":45000000""",
        """"amount":45000000,"maxAmount":50000000"""
      )
      .replace(
        """"version":7""",
        """"version":7,"chamberCapacityBase":{"sugar":25000000,"tunnelingSpace":10000000}"""
      )
    val migrated = SaveLoad.decode(legacyJson).toOption.get
    assertEquals(migrated.version, AllData.CurrentVersion)
    assertEquals(migrated.nestAttributes.chambers.queenChamber.level, 1)
    assertEquals(migrated.nestAttributes.chambers.foodStorageChamber.level, 2)
    assertEquals(migrated.nestAttributes.maxAntsCount, 60)
    assertEquals(migrated.nestAttributes.maxEggsCount, 4)
    assertEquals(migrated.nestAttributes.buildQueue, legacy.nestAttributes.buildQueue)
    assertEquals(migrated.ants.smallWorkers, legacy.ants.smallWorkers)
    assertEquals(migrated.ants.eggOrders, legacy.ants.eggOrders)
    assertEquals(migrated.basicResources.sugar, BasicResource(4500L * u, 3000L * u))
    assertEquals((migrated.basicResources.sugar + u).amount, 4500L * u)
    val encoded = AllDataForSave.fromAllData(migrated).toJson
    assert(!encoded.contains("maxAmount"))
    assert(!encoded.contains("maxAnts"))
    assert(!encoded.contains("maxEggs"))
    assert(!encoded.contains("chamberCapacityBase"))
    val reloaded = SaveLoad.decode(encoded).toOption.get
    assertEquals(reloaded.nestAttributes, migrated.nestAttributes)
    assertEquals(reloaded.basicResources, migrated.basicResources)
  }

}
