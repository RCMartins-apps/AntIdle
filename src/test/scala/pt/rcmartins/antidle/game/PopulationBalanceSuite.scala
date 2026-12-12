package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.game.balance.PopulationBalance
import pt.rcmartins.antidle.model.{AllData, AntBrood}
import zio.json._

class PopulationBalanceSuite extends FunSuite {
  test("egg payments follow the draft without changing larval feeding") {
    val catalog = PopulationBalance.current
    val edited = catalog
      .updated("scout", catalog("scout").copy(eggProtein = Some(3L * u)))
      .updated("small", catalog("small").copy(eggSugar = Some(7L * u)))
    val original = PopulationBalance.development("scout")
    assert(
      PopulationBalance
        .checked(catalog.updated("worker", catalog("worker").copy(eggSugar = Some(0L))).toJson)
        .isLeft
    )
    PopulationBalance.withScenario(edited.toJson) {
      val colony = AllData.initial.giveResources(sugar = 200L * u, protein = 10L * u)
      assertEquals(BroodProgression.eggCost(colony.ants), 7L * u)
      val paid = BroodProgression.lay(colony)
      assertEquals(paid.basicResources.sugar.amount, colony.basicResources.sugar.amount - 7L * u)
      val nest = colony.nestAttributes
      val chamber = pt.rcmartins.antidle.model.Chamber.NurseryChamber(1)
      val ready = colony.copy(
        ants = colony.ants.copy(standardWorkersUnlocked = true),
        nestAttributes = nest.copy(chambers = nest.chambers.copy(nurseryChamber = chamber))
      )
      val scout = ScoutProgression.lay(ready)
      assertEquals(
        scout.basicResources.protein.amount,
        ready.basicResources.protein.amount - 3L * u
      )
      assertEquals(PopulationBalance.development("scout"), original)
    }
  }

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

}
