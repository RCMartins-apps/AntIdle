package pt.rcmartins.antidle.game.balance

import munit.FunSuite
import pt.rcmartins.antidle.model.{ActionCost, UpgradesData}
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType._
import zio.json._

class UpgradeTuningSuite extends FunSuite {
  private val catalog = UpgradeBalance.definitions
  private def encode(entries: Map[UpgradeType, UpgradeDefinition]): String =
    entries.map { case (id, definition) => id.name -> definition }.toJson

  private def change(id: UpgradeType)(f: UpgradeDefinition => UpgradeDefinition) =
    UpgradeTuning.load(encode(catalog.updated(id, f(catalog(id)))))

  test("a research path must be complete and common prerequisites still apply") {
    import pt.rcmartins.antidle.model.AllData
    val initial = AllData.initial
    val common = UpgradeRequirements(
      upgrades = List(UnlockExplorerTask),
      alternativePaths = List(
        ResearchPath(upgrades = List(StandardWorkers.name, UnlockQueensChamber.name)),
        ResearchPath(upgrades = List(UnlockFoodStorageChamber.name))
      )
    )
    def met(ids: UpgradeType*) =
      common.met(initial.copy(upgrades = initial.upgrades.unlock(ids: _*)))
    assert(!met(UnlockExplorerTask, StandardWorkers))
    assert(!met(UnlockFoodStorageChamber))
    assert(met(UnlockExplorerTask, StandardWorkers, UnlockQueensChamber))
    assert(met(UnlockExplorerTask, UnlockFoodStorageChamber))
  }

  test("an independent path breaks a discovery cycle but a second circular path does not") {
    val discovery = ResearchPath(discovery = Some("resin-seep"))
    val chamber = ResearchPath(chamberLevels = List(ChamberLevelRequirement("Nursery", 2)))
    def catalogWith(paths: List[ResearchPath]) =
      change(UnlockExplorerTask)(d =>
        d.copy(requirements = d.requirements.copy(alternativePaths = paths))
      )
    assert(catalogWith(List(discovery, chamber)).isRight)
    assert(
      catalogWith(List(discovery, ResearchPath(upgrades = List(UnlockExplorerTask.name)))).isLeft
    )
  }

  test("completed chamber levels and owned Understandings are both required") {
    import pt.rcmartins.antidle.model._
    val initial = AllData.initial
    val requirements = UpgradeRequirements(
      chamberLevels = List(ChamberLevelRequirement("Nursery", 2)),
      understandings = List("shared-paths")
    )
    for {
      level <- List(1, 2)
      shared <- List(false, true)
    } {
      val colony = initial.copy(
        nestAttributes = initial.nestAttributes.copy(chambers =
          initial.nestAttributes.chambers.copy(nurseryChamber = Chamber.NurseryChamber(level))
        ),
        ants = initial.ants.copy(lineage = initial.ants.lineage.copy(sharedPaths = shared))
      )
      assertEquals(requirements.met(colony), level == 2 && shared)
    }
    assert(change(StandardWorkers)(_.copy(requirements = requirements)).isRight)
    assert(
      change(StandardWorkers)(
        _.copy(requirements =
          requirements.copy(chamberLevels = List(ChamberLevelRequirement("Nursery", 0)))
        )
      ).isLeft
    )
    assert(
      change(StandardWorkers)(
        _.copy(requirements = requirements.copy(understandings = List("missing")))
      ).isLeft
    )
  }

  test("the complete catalog round trips with all stable upgrade IDs") {
    assertEquals(UpgradeTuning.load(encode(catalog)), Right(catalog))
    assert(UpgradeTuning.load(encode(catalog - StandardWorkers)).isLeft)
    assert(UpgradeTuning.load("{}").isLeft)
  }

  test("custom IDs support typed effects and are included in dependency validation") {
    val custom = Custom("custom-protein-stores")
    val definition = UpgradeDefinition(
      "Protein Stores",
      ActionCost.empty,
      UpgradeRequirements(upgrades = List(StandardWorkers)),
      "",
      List(UpgradeBonus.StorageCapacity("protein", 250000L))
    )
    val added = catalog.updated(custom, definition)
    assertEquals(UpgradeTuning.load(encode(added)).map(_(custom)), Right(definition))
    val owned = UpgradesData(
      UpgradesData.initial.upgrades
        .updated(custom, pt.rcmartins.antidle.model.UpgradeData(show = true, unlocked = true))
    )
    assertEquals(UpgradeBalance.storageCapacity("protein", owned, added), 250000L)
    assertEquals(UpgradeBalance.storageCapacity("protein", UpgradesData.initial, added), 0L)
    val otherResources = List("sugar", "water", "resin", "tunnelingSpace")
    val multi = added.updated(
      custom,
      definition.copy(bonuses =
        otherResources.map(UpgradeBonus.StorageCapacity(_, 100000L)) :+
          UpgradeBonus.StorageCapacity("water", 50000L)
      )
    )
    val loaded = UpgradeTuning.load(encode(multi)).fold(error => fail(error), identity)
    otherResources.foreach { resource =>
      assertEquals(
        UpgradeBalance.storageCapacity(resource, owned, loaded),
        if (resource == "water") 150000L else 100000L
      )
    }
    assertEquals(UpgradeBalance.storageCapacity("protein", owned, loaded), 0L)
    val broken = added.updated(
      custom,
      definition.copy(requirements = UpgradeRequirements(upgrades = List(Custom("custom-missing"))))
    )
    assert(UpgradeTuning.load(encode(broken)).isLeft)
    val loop = added.updated(
      StandardWorkers,
      catalog(StandardWorkers).copy(requirements = UpgradeRequirements(upgrades = List(custom)))
    )
    assert(UpgradeTuning.load(encode(loop)).left.toOption.exists(_.contains("Dependency cycle")))
  }

  test("a catalog edit redirects an owned upgrade from sugar to protein") {
    val owned = UpgradesData.initial.unlock(ImproveSugarCollectorTask1)
    val edited = change(ImproveSugarCollectorTask1)(
      _.copy(
        bonuses = List(UpgradeBonus.ProductionPercent("scrapsGatherers", 5))
      )
    ).fold(error => fail(error), identity)
    assertEquals(UpgradeBalance.production(100L, "sugarCollectors", owned, edited), 100L)
    assertEquals(UpgradeBalance.production(100L, "scrapsGatherers", owned, edited), 105L)
    assertEquals(
      UpgradeBalance.production(100L, "scrapsGatherers", UpgradesData.initial, edited),
      100L
    )
  }

  test("the editor catalog provides an actual game icon for every cost field") {
    val editor = UpgradeTuning.catalog(encode(catalog)).fold(error => fail(error), identity)
    assertEquals(editor.icons.keySet, ActionCost.empty.productElementNames.toSet)
    assert(editor.icons.values.forall(_.path.nonEmpty))
  }

  test("one upgrade can grant multiple effects in catalog order") {
    val owned = UpgradesData.initial.unlock(ImproveSugarCollectorTask1)
    val edited = change(ImproveSugarCollectorTask1)(
      _.copy(bonuses =
        List(
          UpgradeBonus.ProductionPercent("scrapsGatherers", 5),
          UpgradeBonus.ProductionPercent("sugarCollectors", 20),
          UpgradeBonus.ProductionPercent("scrapsGatherers", 10)
        )
      )
    ).fold(error => fail(error), identity)
    assertEquals(UpgradeBalance.production(100L, "sugarCollectors", owned, edited), 120L)
    assertEquals(UpgradeBalance.production(100L, "scrapsGatherers", owned, edited), 115L)
    assert(UpgradeTuning.load(encode(edited).replace("productionPercent", "unknownEffect")).isLeft)
  }

  test("the schema exposes expedition slots and owned upgrades stack their edited counts") {
    val editor = UpgradeTuning.catalog(encode(catalog)).fold(error => fail(error), identity)
    assert(
      Set(
        "productionPercent",
        "storageCapacity",
        "slotCapacity",
        "layingTimeReduction",
        "broodNurseCare",
        "scoutDurationReduction",
        "trailEfficiency"
      )
        .subsetOf(editor.bonusKinds.map(_.id).toSet)
    )
    val edited = change(AdditionalExpeditionSlot)(
      _.copy(bonuses = List(UpgradeBonus.SlotCapacity("expedition", 3)))
    ).fold(error => fail(error), identity)
    val owned = UpgradesData.initial.unlock(AdditionalExpeditionSlot, CoordinatedExpeditions)
    assertEquals(UpgradeBalance.addedSlots("expedition", owned, edited), 4)
    val multi = change(AdditionalExpeditionSlot)(
      _.copy(bonuses =
        List(
          UpgradeBonus.SlotCapacity("population", 10),
          UpgradeBonus.SlotCapacity("brood", 3),
          UpgradeBonus.SlotCapacity("royalBrood", 2)
        )
      )
    ).fold(error => fail(error), identity)
    assertEquals(UpgradeBalance.addedSlots("population", owned, multi), 10)
    assertEquals(UpgradeBalance.addedSlots("brood", owned, multi), 3)
    assertEquals(UpgradeBalance.addedSlots("royalBrood", owned, multi), 2)
    assertEquals(UpgradeBalance.addedSlots("royalBrood", UpgradesData.initial, multi), 0)
    assertEquals(UpgradeBalance.addedSlots("expedition", UpgradesData.initial, edited), 0)
    assert(
      change(AdditionalExpeditionSlot)(
        _.copy(bonuses = List(UpgradeBonus.SlotCapacity("unknown", 3)))
      ).isLeft
    )
    assert(
      change(AdditionalExpeditionSlot)(
        _.copy(bonuses = List(UpgradeBonus.SlotCapacity("expedition", 101)))
      ).isLeft
    )
  }

  test("custom exploration bonuses stack with shipped research and respect their caps") {
    val custom = Custom("custom-exploration")
    val definition = UpgradeDefinition(
      "Exploration",
      ActionCost.empty,
      UpgradeRequirements(),
      "",
      List(UpgradeBonus.ScoutDurationReduction(10), UpgradeBonus.TrailEfficiency(12))
    )
    val edited = UpgradeTuning.load(encode(catalog.updated(custom, definition))).toOption.get
    val shipped = UpgradesData.initial.unlock(ScoutWayfinding, TrailLogistics)
    val owned = UpgradesData(
      shipped.upgrades.updated(
        custom,
        pt.rcmartins.antidle.model.UpgradeData(show = true, unlocked = true)
      )
    )
    assertEquals(UpgradeBalance.scoutDurationPercent(shipped, edited), 80L)
    assertEquals(UpgradeBalance.trailEfficiency(shipped, 60L, edited), 75L)
    assertEquals(UpgradeBalance.scoutDurationPercent(owned, edited), 70L)
    assertEquals(UpgradeBalance.trailEfficiency(owned, 60L, edited), 87L)

    val strong = definition.copy(bonuses =
      List(UpgradeBonus.ScoutDurationReduction(90), UpgradeBonus.TrailEfficiency(40))
    )
    val capped = UpgradeTuning.load(encode(catalog.updated(custom, strong))).toOption.get
    assertEquals(UpgradeBalance.scoutDurationPercent(owned, capped), 10L)
    assertEquals(UpgradeBalance.trailEfficiency(owned, 60L, capped), 100L)
    assert(
      change(ScoutWayfinding)(
        _.copy(bonuses = List(UpgradeBonus.ScoutDurationReduction(91)))
      ).isLeft
    )
    assert(change(TrailLogistics)(_.copy(bonuses = List(UpgradeBonus.TrailEfficiency(0)))).isLeft)
  }

  test("shipped brood research preserves laying time and nurse output") {
    val owned = UpgradesData.initial.unlock(QueensRhythm, NurseTraining)
    assertEquals(UpgradeBalance.layingTimePercent(UpgradesData.initial), 100L)
    assertEquals(UpgradeBalance.broodNurseCarePercent(UpgradesData.initial), 100L)
    assertEquals(UpgradeBalance.layingTimePercent(owned), 80L)
    assertEquals(UpgradeBalance.broodNurseCarePercent(owned), 150L)
  }

  test("renewable production targets are independent even when they yield the same resource") {
    val owned = UpgradesData.initial.unlock(ImproveSugarCollectorTask1)
    val edited = change(ImproveSugarCollectorTask1)(
      _.copy(bonuses =
        List(
          UpgradeBonus.ProductionPercent("aphidTenders", 20),
          UpgradeBonus.ProductionPercent("dewGatherers", 10)
        )
      )
    ).fold(error => fail(error), identity)
    assertEquals(UpgradeBalance.production(100L, "sugarCollectors", owned, edited), 100L)
    assertEquals(UpgradeBalance.production(100L, "aphidTenders", owned, edited), 120L)
    assertEquals(UpgradeBalance.production(100L, "dewGatherers", owned, edited), 110L)
  }

  test("invalid fields, gates, and production bonuses are rejected") {
    assert(UpgradeTuning.load(encode(catalog).replaceFirst(""""sugar"""", """"suggar"""")).isLeft)
    assert(change(StandardWorkers)(d => d.copy(cost = d.cost.copy(sugar = -1))).isLeft)
    assert(
      change(StandardWorkers)(d =>
        d.copy(requirements = d.requirements.copy(minimumSmallWorkers = -2))
      ).isLeft
    )
    assert(
      change(StandardWorkers)(d =>
        d.copy(requirements = d.requirements.copy(discovery = Some("missing")))
      ).isLeft
    )
    assert(
      change(StandardWorkers)(
        _.copy(bonuses = List(UpgradeBonus.ProductionPercent("water", 5)))
      ).isLeft
    )
    assert(
      change(StandardWorkers)(
        _.copy(bonuses = List(UpgradeBonus.ProductionPercent("scrapsGatherers", 101)))
      ).isLeft
    )
  }

  test("search access cannot depend on a discovery, even through another upgrade") {
    val gate = UnlockFoodStorageChamber
    val food = catalog(gate)
    val draft = catalog.updated(
      gate,
      food.copy(requirements = food.requirements.copy(discovery = Some("resin-seep")))
    )
    val problem = UpgradeTuning.checkedCatalog(encode(draft)).left.toOption.get
    assert(problem.error.contains("Resin Seep → Local Exploration"))
    assertEquals(problem.locations, List(CatalogLocation(gate.name, "requirements.discovery")))
    val explore = draft(UnlockExplorerTask)
    val independent =
      explore.copy(requirements = UpgradeRequirements(), cost = ActionCost(sugar = 100000000L))
    assert(UpgradeTuning.load(encode(draft.updated(UnlockExplorerTask, independent))).isRight)
  }

  test(
    "alternate discovery sources still need search access, independent searches do not need collection"
  ) {
    val base = ExplorationBalance.current
    val extra =
      ExplorationBalance.Gate("custom-resin", "Second seep", "woodland-edge", 1, Some("resin-seep"))
    val routes = base.routes.updated(
      "woodland-edge",
      base.routes("woodland-edge").copy(requiredDiscovery = Some(extra.id))
    )
    ExplorationBalance.withDraft(
      base.copy(discoveries = base.discoveries :+ extra, routes = routes)
    ) {
      def needs(id: UpgradeType, discovery: String) =
        change(id)(d => d.copy(requirements = d.requirements.copy(discovery = Some(discovery))))
      assert(needs(UnlockExplorerTask, extra.id).left.toOption.exists(_.contains("Second seep")))
      assert(needs(UnlockExplorerTask, "resin-seep").isLeft)
      assert(needs(ScoutWayfinding, extra.id).isRight)
    }
    assert(
      change(UnlockExplorerTask)(d =>
        d.copy(requirements = UpgradeRequirements(minimumRevealedSites = 1))
      ).isLeft
    )
  }

  test("purchase dependency cycles are rejected") {
    val result = change(UnlockQueensChamber)(d =>
      d.copy(
        requirements = d.requirements.copy(upgrades = List(UnlockFoodStorageChamber))
      )
    )
    assert(result.left.toOption.exists(_.contains("Dependency cycle")))
  }

}
