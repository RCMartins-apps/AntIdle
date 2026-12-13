package pt.rcmartins.antidle.game

import munit.FunSuite
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.BasicResources.BasicResource
import pt.rcmartins.antidle.game.saves.AllDataForSave
import zio.json._

class PrestigeSuite extends FunSuite {
  test("passive Understandings are owned by stable ID and share the scout reduction cap") {
    import balance.{LineageBalance, UpgradeBonus}
    import zio.json._
    val base = LineageBalance.current
    val nurse = LineageBalance.Rule(
      1,
      1,
      title = Some("Care"),
      passive = Some(UpgradeBonus.BroodNurseCare(25))
    )
    val scout =
      nurse.copy(title = Some("Search"), passive = Some(UpgradeBonus.ScoutDurationReduction(50)))
    val draft = base.copy(understandings =
      base.understandings ++ Map(
        "custom-care" -> nurse,
        "custom-search" -> scout,
        "custom-search-two" -> scout
      )
    )
    LineageBalance.withDraft(draft.toJson) {
      val initial = pt.rcmartins.antidle.model.AllData.initial
      val purchased = Prestige.plan(colony, List("custom-care")).get
      val restored = purchased.toJson.fromJson[Lineage].toOption.get
      assert(restored.learnedIds("custom-care"))
      assert(
        Prestige
          .plan(colony.copy(ants = colony.ants.copy(lineage = restored)), List("custom-care"))
          .isEmpty
      )
      val owned =
        restored.copy(learnedIds = restored.learnedIds ++ Set("custom-search", "custom-search-two"))
      val upgrades = initial.upgrades
      val normalCare = BroodProgression.nurseContribution(10000L, upgrades, small = false)
      assertEquals(
        BroodProgression.nurseContribution(10000L, upgrades, small = false, lineage = owned),
        normalCare * 5 / 4
      )
      assertEquals(
        ExplorationMap.scoutDuration(1, true, upgrades, lineage = owned),
        (ExplorationMap.scoutDuration(1, true, upgrades) + 9) / 10
      )
      assertEquals(
        Prestige.startingResources(owned),
        Prestige.startingResources(initial.ants.lineage)
      )
    }
  }

  test("custom founding stock is capped, permanent, and owned by ID") {
    import balance.LineageBalance
    val current = LineageBalance.current
    val id = "custom-food"
    val draft = current.copy(understandings =
      current.understandings
        .updated(id, LineageBalance.Rule(1, 1, None, Some("Food"), Some("protein"), Some(10000L)))
    )
    LineageBalance.withDraft(draft.toJson) {
      val old = colony
      val plan = Prestige.plan(old, List(id)).get
      assert(plan.learnedIds(id))
      assert(!old.ants.lineage.learnedIds(id))
      val saved = plan.toJson.fromJson[Lineage].toOption.get
      val resources = Prestige.startingResources(saved)
      assertEquals(resources.protein.amount, resources.protein.maxAmount)
      assert(Prestige.plan(old.copy(ants = old.ants.copy(lineage = saved)), List(id)).isEmpty)
    }
  }

  def colony: AllData = AllData.initial.copy(
    ants = AntsData(
      workers = 20 * u,
      scouts = 2 * u,
      daughterQueens = u,
      tasks = Seq(AntTask.SugarCollector -> (20 * u)),
      defaultTask = Some(AntTask.SugarCollector)
    ),
    basicResources = AllData.initial.basicResources.copy(sugar = BasicResource(500 * u, 1000 * u)),
    upgrades = AllData.initial.upgrades.unlock(UpgradesData.UpgradeType.DefaultWorkers),
    exploration = ExplorationData(proteinDiscovered = true),
    unlocks = AllData.initial.unlocks
      .copy(tabs = AllData.initial.unlocks.tabs.copy(exploreTabUnlocked = true))
  )

  test(
    "founding consumes the old colony once, retains lineage and lifetime totals, and resets run totals"
  ) {
    val data = colony.copy(statistics =
      StatisticsData(
        sugarU = StatisticsData.StatLong(30L, 80L),
        maxAliveWorkers = StatisticsData.StatInt(20, 50)
      )
    )
    val next = Prestige.found(data)
    assertEquals(next.ants.lineage, Lineage(1, 1L))
    assertEquals(next.ants.workers, 0L)
    assertEquals(next.ants.daughterQueens, 0L)
    assertEquals(next.nestAttributes, NestAttributes.initial)
    assertEquals(next.upgrades, UpgradesData.initial)
    assertEquals(next.basicResources, AllData.initial.basicResources)
    assertEquals(next.statistics.sugarU, StatisticsData.StatLong(0L, 80L))
    assertEquals(next.statistics.maxAliveWorkers, StatisticsData.StatInt(0, 50))
    assertEquals(next.world.targetTick - next.currentTick, data.world.targetTick - data.currentTick)
    assert(!next.exploration.proteinDiscovered)
    assertEquals(Prestige.found(next), next)
    assertEquals(Prestige.found(AllData.initial), AllData.initial)
  }

  test("DNA purchases Shared Paths once and ownership carries through later foundings") {
    val first = Prestige.found(colony)
    val bought = Prestige.purchase(first)
    assert(bought.ants.lineage.sharedPaths)
    assertEquals(bought.ants.lineage.dna, 0L)
    assertEquals(Prestige.purchase(bought), bought)
    assertEquals(Prestige.purchase(AllData.initial), AllData.initial)
    val second = Prestige.found(bought.copy(ants = bought.ants.copy(daughterQueens = u)))
    assertEquals(second.ants.lineage, Lineage(2, 1L, true))
    assertEquals(Prestige.sugar(10000L, second.ants.lineage), 12000L)
  }

  test(
    "inherited production boosts collectors and aphids without changing consumption or expedition reward"
  ) {
    val base = colony
    val improved = base.copy(ants = base.ants.copy(lineage = Lineage(1)))
    val normal = TickUpdater.updateAllData(base)
    val boosted = TickUpdater.updateAllData(improved)
    val production = Foraging.productionPerTick(20L, base.upgrades)
    assertEquals(
      boosted.basicResources.sugar.amount - normal.basicResources.sugar.amount,
      production / 10L
    )
    assertEquals(boosted.ants.upkeepWorkersCount, normal.ants.upkeepWorkersCount)
    val aphids = improved.ants.copy(tasks = Seq(AntTask.AphidTender -> u))
    val nest = base.nestAttributes.copy(
      aphids = 10L,
      chambers = base.nestAttributes.chambers.copy(aphidChamber = Chamber.AphidChamber(1))
    )
    val upgrades = base.upgrades.unlock(UpgradesData.UpgradeType.AphidTending)
    assertEquals(AphidHusbandry.productionPerTick(aphids, nest, upgrades, u), 1760L)
    assertEquals(AphidHusbandry.proteinPerTick(aphids, nest, upgrades, u), 20L)
  }

  test("founding hides protein and Nursery until current-colony standard-worker development") {
    val next = Prestige.found(colony)
    assert(!next.exploration.proteinDiscovered)
    assert(!BroodProgression.nurseryAvailable(next.ants, next.nestAttributes, next.exploration))
    val developed = BroodProgression.reconcile(
      next.copy(upgrades = next.upgrades.unlock(UpgradesData.UpgradeType.StandardWorkers))
    )
    assert(developed.exploration.proteinDiscovered)
    assert(
      BroodProgression.nurseryAvailable(
        developed.ants,
        developed.nestAttributes,
        developed.exploration
      )
    )
    val legacy = next.nestAttributes.copy(chambers =
      next.nestAttributes.chambers.copy(nurseryChamber = Chamber.NurseryChamber(1))
    )
    assert(BroodProgression.nurseryAvailable(next.ants, legacy, next.exploration))
    assert(
      !BroodProgression.nurseryAvailable(AntsData(), NestAttributes.initial, ExplorationData())
    )
  }

  test("custom founding reward and prerequisite order drive the plan and purchase") {
    import balance.LineageBalance
    val d = LineageBalance.current
    val edited = d.copy(
      founding = LineageBalance.Founding(6),
      understandings = d.understandings
        .updated("shared-paths", LineageBalance.Rule(3, 1, Some("beyond-woodland")))
        .updated("beyond-woodland", LineageBalance.Rule(2, 1))
    )
    assert(
      LineageBalance
        .checked(edited.copy(understandings = edited.understandings - "shared-paths").toJson)
        .isLeft
    )
    assert(
      LineageBalance
        .checked(
          d.copy(understandings =
            d.understandings.updated("shared-paths", edited.understandings("shared-paths"))
          ).toJson
        )
        .isLeft
    )
    LineageBalance.withDraft(edited.toJson) {
      assert(Prestige.plan(colony, List("shared-paths")).isEmpty)
      val plan = Prestige.plan(colony, List("shared-paths", "beyond-woodland")).get
      assertEquals(plan.dna, 1L)
      assert(plan.sharedPaths && plan.beyondWoodland)
      val banked =
        colony.copy(ants = colony.ants.copy(lineage = plan.copy(sharedPaths = false, dna = 5)))
      assertEquals(Prestige.purchase(banked, "shared-paths").ants.lineage.dna, 2L)
    }
  }

}
