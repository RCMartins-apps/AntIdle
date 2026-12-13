package pt.rcmartins.antidle.game

import munit.FunSuite
import balance.{ChamberPricing, UpgradeBonus}
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.Chamber.ChamberType
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType.AphidTending
import Constants.u
import zio.json._

class CustomChamberSuite extends FunSuite {
  test("custom chambers retain queued IDs and apply each paid level once") {
    val kind = ChamberType.Custom("custom-resin-vault")
    val definition = ChamberPricing.Definition(
      Map("sugar" -> ChamberPricing.Price(u)),
      List(UpgradeBonus.StorageCapacity("resin", 100L * u)),
      Some("Vault"),
      30,
      Some(AphidTending.name)
    )
    val data = AllData.initial
    assert(!ChamberPricing.available(kind, data.upgrades))
    ChamberPricing.withDraft(
      Map(kind.id -> definition) ++
        List("Nest", "Queen", "Nursery", "FoodStorage", "Aphid", "Replete", "Waste", "RoyalNursery")
          .map(id => id -> ChamberPricing.Definition(Map.empty))
    ) {
      assert(!Construction.canEnqueue(data.nestAttributes, data.upgrades, kind))
      val unlocked = data.copy(upgrades = data.upgrades.unlock(AphidTending))
      val queued = Construction.enqueue(unlocked, kind)
      val task = queued.nestAttributes.buildQueue.head
      assertEquals(task.toJson.fromJson[BuildTask], Right(task))
      val once = Construction.tick(queued)
      val twice = Construction.tick(Construction.enqueue(once, kind))
      assertEquals(Construction.level(twice.nestAttributes.chambers, kind), 2)
      assertEquals(
        twice.basicResources.resin.maxAmount,
        data.basicResources.resin.maxAmount + 200L * u
      )
      assertEquals(twice.basicResources.sugar.amount, data.basicResources.sugar.amount - 2L * u)
      val saved = twice.nestAttributes.chambers
      assertEquals(saved.toJson.fromJson[AllChamberData], Right(saved))
    }
  }

}
