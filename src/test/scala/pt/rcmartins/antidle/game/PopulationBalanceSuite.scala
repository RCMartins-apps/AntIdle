package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.game.balance.PopulationBalance
import pt.rcmartins.antidle.model.{AllData, AntBrood}
import zio.json._

class PopulationBalanceSuite extends FunSuite {
  test("shipped care and upkeep match the existing caste defaults") {
    for (kind <- List("small", "worker", "scout"))
      assertEquals(PopulationBalance.development(kind), PopulationBalance.legacyDevelopment(kind))
    assertEquals(PopulationBalance.adult("scout").adultSugarPerSecond, 2000L)
    assertEquals(PopulationBalance.adult("small").adultSugarPerSecond, 1000L)
  }

  test("active brood keeps its snapshot and older brood decodes with shipped requirements") {
    val profile = PopulationBalance.Development(40L * u, 200L * u, 60L * u, 7L * u, 3L * u)
    val developing = AntBrood.Developing(10L, "scout", care = 42L * u, development = Some(profile))
    val encoded = (developing: AntBrood).toJson
    assertEquals(encoded.fromJson[AntBrood], Right(developing))
    assertEquals(developing.larvaEnd, 240L * u)
    val old = """{"Developing":{"initialTick":10,"kind":"scout","care":420000,"laying":false}}"""
    val restored = old.fromJson[AntBrood].toOption.get.asInstanceOf[AntBrood.Developing]
    assertEquals(restored.profile, PopulationBalance.legacyDevelopment("scout"))
    assertEquals(restored.care, developing.care)
  }

  test("newly laid brood samples its caste profile and emergency care stays fixed") {
    val data = AllData.initial
    val laid = BroodProgression.beginLaying(data, "scout", 1L)
    val scout = laid.ants.eggsAndLarvae.last.asInstanceOf[AntBrood.Developing]
    assertEquals(scout.development, Some(PopulationBalance.development("scout")))
    val recovery = BroodProgression.beginLaying(data, EmergencyRecovery.Kind, 1L)
    assertEquals(
      recovery.ants.eggsAndLarvae.last.asInstanceOf[AntBrood.Developing].profile,
      PopulationBalance.recovery
    )
  }

  test("invalid bounds and founding brood food are rejected") {
    val catalog = PopulationBalance.current
    val invalidLife = catalog.updated("scout", catalog("scout").copy(minLifeMinutes = Some(61)))
    val invalidFood = catalog.updated("small", catalog("small").copy(larvalProtein = Some(u)))
    assert(PopulationBalance.checked(invalidLife.toJson).isLeft)
    assert(PopulationBalance.checked(invalidFood.toJson).isLeft)
  }

  test("custom worker catalog keeps shipped castes and snapshots custom brood care") {
    val catalog = PopulationBalance.current
    val custom = catalog("worker").copy(
      eggCare = Some(2L * u),
      customWorker = Some(
        PopulationBalance.CustomWorker("Nursery Attendant", "StandardWorkers", 2L * u, 0L, true)
      )
    )
    val id = "custom-nursery-attendant"
    val candidate = catalog.updated(id, custom)
    assertEquals(PopulationBalance.checked(candidate.toJson), Right(candidate))
    assert(PopulationBalance.checked((candidate - "worker").toJson).isLeft)
    assert(PopulationBalance.checked(catalog.updated("worker", custom).toJson).isLeft)
    assert(PopulationBalance.checked(catalog.updated("unsupported", custom).toJson).isLeft)
    PopulationBalance.withScenario(candidate.toJson) {
      val fresh = AllData.initial.giveResources(sugar = 20L * u)
      assertEquals(BroodProgression.layCustom(fresh, id), fresh)
      val unlocked = fresh.copy(
        ants = fresh.ants.copy(standardWorkersUnlocked = true),
        upgrades =
          fresh.upgrades.unlock(pt.rcmartins.antidle.model.UpgradesData.UpgradeType.StandardWorkers)
      )
      val laid = BroodProgression.layCustom(unlocked, id)
      assertEquals(laid.basicResources.sugar.amount, unlocked.basicResources.sugar.amount - 2L * u)
      assertEquals(BroodProgression.layCustom(laid, id), laid)
      val brood = laid.ants.eggsAndLarvae.last.asInstanceOf[AntBrood.Developing]
      assertEquals(brood.kind, id)
      assertEquals(brood.profile, custom.development)
      val ready = laid.copy(ants =
        laid.ants.copy(
          layingCooldown = 0L,
          eggsAndLarvae = Seq(brood.copy(care = brood.totalCare, laying = false))
        )
      )
      val adult = BroodProgression.tick(ready)
      assertEquals(adult.ants.customWorkerCount, 1L)
      assertEquals(adult.ants.workers, ready.ants.workers)
      assertEquals(adult.ants.populationCount, ready.ants.populationCount)
      assert(BroodProgression.nursePower(adult.ants) > BroodProgression.nursePower(ready.ants))
      assertEquals(
        adult.ants.toJson.fromJson[pt.rcmartins.antidle.model.AntsData],
        Right(adult.ants)
      )
      val expires = adult.ants.customWorkers(id).head.expiresAt
      assertEquals(
        PopulationAging
          .tick(adult.copy(world = adult.world.copy(currentTick = expires)))
          .ants
          .customWorkerCount,
        0L
      )
    }
  }

}
