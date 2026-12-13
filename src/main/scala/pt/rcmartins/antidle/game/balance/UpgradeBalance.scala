package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.{Construction, DiscoveryProgression, MilestoneResearch, Prestige}
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType
import zio.json._

/** Conditions for earning visibility. Once earned, visibility normally persists. These are
  * progression prerequisites, not affordability checks.
  */
case class ChamberLevelRequirement(chamber: String, level: Int)
object ChamberLevelRequirement {
  implicit val codec: JsonCodec[ChamberLevelRequirement] = DeriveJsonCodec.gen
}

@jsonNoExtraFields
@jsonExplicitNull
case class ResearchPath(
    upgrades: List[String] = Nil,
    discovery: Option[String] = None,
    chamberLevels: List[ChamberLevelRequirement] = Nil,
    understandings: List[String] = Nil
) {
  def isEmpty: Boolean =
    upgrades.isEmpty && discovery.isEmpty && chamberLevels.isEmpty && understandings.isEmpty

  def met(data: AllData): Boolean =
    upgrades.forall(id =>
      UpgradeType.fromCatalogId(id).exists(t => data.upgrades.upgrades.get(t).exists(_.unlocked))
    ) &&
      UpgradeRequirements(
        discovery = discovery,
        chamberLevels = chamberLevels,
        understandings = understandings
      ).met(data)

}

object ResearchPath {
  implicit val codec: JsonCodec[ResearchPath] = DeriveJsonCodec.gen
}

@jsonExplicitNull
case class UpgradeRequirements(
    upgrades: List[UpgradeType] = Nil,
    minimumRevealedSites: Int = 0,
    discovery: Option[String] = None,
    nursery: Boolean = false,
    outpost: Boolean = false,
    aging: Boolean = false,
    proteinDiscovered: Boolean = false,
    minimumSmallWorkers: Int = 0,
    earlyResearch: Boolean = false,
    beyondWoodland: Boolean = false,
    completedMissions: Int = 0,
    matureWorkers: Int = 0,
    territoryContests: Int = 0,
    chamberLevels: List[ChamberLevelRequirement] = Nil,
    understandings: List[String] = Nil,
    alternativePaths: List[ResearchPath] = Nil,
) {
  def met(data: AllData): Boolean =
    (alternativePaths.isEmpty || alternativePaths.exists(_.met(data))) && chamberLevels.forall {
      requirement =>
        ChamberPricing
          .requirementKind(requirement.chamber)
          .exists(kind =>
            Construction.level(data.nestAttributes.chambers, kind) >= requirement.level
          )
    } &&
      understandings.forall(id =>
        Prestige.understandings.exists(u => u.id == id && u.owned(data.ants.lineage))
      ) &&
      data.statistics.explorationsCompleted.thisRun >= completedMissions &&
      data.statistics.territoryContests.thisRun >= territoryContests &&
      MilestoneResearch.standardWorkers(data.statistics) >= matureWorkers &&
      (!beyondWoodland || data.ants.lineage.beyondWoodland) && upgrades.forall(
        data.upgrades(_).unlocked
      ) &&
      data.exploration.revealedSites >= minimumRevealedSites &&
      discovery.forall(DiscoveryProgression.has(data.exploration, _)) &&
      (!nursery || data.nestAttributes.chambers.nurseryChamber.level > 0) &&
      (!outpost || data.nestAttributes.dryClearingOutpost) &&
      (!aging || data.ants.ages.active) &&
      (!proteinDiscovered || data.exploration.proteinDiscovered) &&
      (minimumSmallWorkers == 0 || (!data.ants.standardWorkersUnlocked && data.ants.smallWorkers >= minimumSmallWorkers.toLong * u)) &&
      (!earlyResearch || data.nestAttributes.chambers.nestChamber.level > 0 || data.unlocks.tabs.upgradesTabUnlocked ||
        data.unlocks.resources.showKnowledge || data.basicResources.knowledge.amount > 0L)

}

object UpgradeRequirements {
  implicit private val upgradeIdListEncoder: JsonEncoder[List[UpgradeType]] =
    implicitly[JsonEncoder[List[String]]].contramap(_.map(_.name))

  implicit private val upgradeIdListDecoder: JsonDecoder[List[UpgradeType]] =
    implicitly[JsonDecoder[List[String]]].mapOrFail { ids =>
      val parsed = ids.map(UpgradeType.fromCatalogId)
      ids.zip(parsed).collectFirst { case (id, None) => id } match {
        case Some(id) => Left(s"Unknown upgrade: $id")
        case None     => Right(parsed.flatten)
      }
    }

  implicit val jsonCodec: JsonCodec[UpgradeRequirements] = DeriveJsonCodec.gen[UpgradeRequirements]
}

@jsonDiscriminator("type")
sealed trait UpgradeBonus {
  def description: String
}

object UpgradeBonus {
  @jsonHint("productionPercent")
  case class ProductionPercent(source: String, percent: Int) extends UpgradeBonus {
    def description: String = {
      val output = source match {
        case "sugarCollectors" => "sugar collection"
        case "scrapsGatherers" => "protein from Scraps Gatherers"
        case "aphidTenders"    => "sugar from Aphid Tenders"
        case "dewGatherers"    => "water from Dew Gatherers"
      }
      s"+$percent% $output."
    }

  }

  @jsonHint("storageCapacity")
  case class StorageCapacity(resource: String, amount: Long) extends UpgradeBonus {
    def description: String =
      s"+${pt.rcmartins.antidle.game.UINumbersUtils.prettyNumberStr(amount)} $resourceLabel storage capacity."

    def resourceLabel: String = if (resource == "tunnelingSpace") "tunneling space" else resource

  }

  @jsonHint("slotCapacity")
  case class SlotCapacity(slot: String, count: Int) extends UpgradeBonus {
    def description: String =
      slot match {
        case "expedition" => s"+$count expedition ${if (count == 1) "slot" else "slots"}."
        case "population" => s"+$count colony ${if (count == 1) "slot" else "slots"}."
        case "brood"      => s"+$count brood ${if (count == 1) "place" else "places"}."
        case "royalBrood" => s"+$count Royal Brood ${if (count == 1) "slot" else "slots"}."
        case _            => s"$slot capacity"
      }

  }

  @jsonHint("layingTimeReduction")
  case class LayingTimeReduction(percent: Int) extends UpgradeBonus {
    def description: String = s"−$percent% laying time for new worker and scout eggs."
  }

  @jsonHint("broodNurseCare")
  case class BroodNurseCare(percent: Int) extends UpgradeBonus {
    def description: String = s"+$percent% Brood Nurse care."
  }

  @jsonHint("layingSpeedPercent")
  case class LayingSpeedPercent(percent: Int) extends UpgradeBonus {
    def description: String = s"+$percent% laying speed per added level"
  }

  @jsonHint("scoutDurationReduction")
  case class ScoutDurationReduction(percent: Int) extends UpgradeBonus {
    def description: String =
      s"−$percent% scout reveal and search time on new departures. Total research reduction caps at 90%."

  }

  @jsonHint("trailEfficiency")
  case class TrailEfficiency(points: Int) extends UpgradeBonus {
    def description: String =
      s"+$points percentage points to collection trail yield and supply use, up to 100% of the manual haul rate."

  }

  implicit val jsonCodec: JsonCodec[UpgradeBonus] = DeriveJsonCodec.gen[UpgradeBonus]
}

@jsonExplicitNull
case class UpgradeDefinition(
    title: String,
    cost: ActionCost,
    requirements: UpgradeRequirements,
    description: String,
    bonuses: List[UpgradeBonus] = Nil
) {
  def help: String =
    (bonuses.map(_.description) :+ description).filter(_.nonEmpty).mkString(" ")

}

object UpgradeDefinition {
  implicit val jsonCodec: JsonCodec[UpgradeDefinition] = DeriveJsonCodec.gen[UpgradeDefinition]
}

/** Apply catalog data using the stable upgrade IDs stored in saves. */
object UpgradeBalance {
  def apply(upgrade: UpgradeType): UpgradeDefinition = definitions(upgrade)

  def layingTimePercent(upgrades: UpgradesData): Long =
    (100L - ownedBonuses(upgrades, definitions).collect {
      case UpgradeBonus.LayingTimeReduction(percent) => percent.toLong
    }.sum).max(1L)

  def broodNurseCarePercent(upgrades: UpgradesData): Long =
    100L + ownedBonuses(upgrades, definitions).collect {
      case UpgradeBonus.BroodNurseCare(percent) => percent.toLong
    }.sum

  private lazy val embedded: Map[UpgradeType, UpgradeDefinition] =
    UpgradeTuning
      .load(UpgradeOverrides.json)
      .fold(
        error => throw new IllegalArgumentException(s"src/main/balance/upgrades.json: $error"),
        identity
      )

  private var scenarioDefinitions: Option[Map[UpgradeType, UpgradeDefinition]] = None
  private lazy val embeddedOrder = UpgradeType.ordered(embedded.keys)
  private var scenarioOrder: Option[Seq[UpgradeType]] = None

  def definitions: Map[UpgradeType, UpgradeDefinition] = scenarioDefinitions.getOrElse(embedded)
  def orderedIds: Seq[UpgradeType] = scenarioOrder.getOrElse(embeddedOrder)

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenarioDefinitions.isEmpty, "An upgrade scenario catalog is already active")
    val loaded =
      UpgradeTuning.load(json).fold(error => throw new IllegalArgumentException(error), identity)
    scenarioDefinitions = Some(loaded)
    scenarioOrder = Some(UpgradeType.ordered(loaded.keys))
  }

  private def ownedBonuses(
      upgrades: UpgradesData,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Iterator[UpgradeBonus] =
    (if (catalog eq definitions) orderedIds else UpgradeType.ordered(catalog.keys)).iterator
      .filter(id => upgrades.upgrades.get(id).exists(_.unlocked))
      .flatMap(id => catalog(id).bonuses)

  def storageCapacity(resource: String, upgrades: UpgradesData): Long =
    storageCapacity(resource, upgrades, definitions)

  private[balance] def storageCapacity(
      resource: String,
      upgrades: UpgradesData,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Long =
    ownedBonuses(upgrades, catalog)
      .collect { case UpgradeBonus.StorageCapacity(`resource`, amount) =>
        BigInt(amount)
      }
      .sum
      .min(Long.MaxValue)
      .toLong

  def addedSlots(slot: String, upgrades: UpgradesData): Int =
    addedSlots(slot, upgrades, definitions)

  private[balance] def addedSlots(
      slot: String,
      upgrades: UpgradesData,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Int =
    ownedBonuses(upgrades, catalog).collect { case UpgradeBonus.SlotCapacity(`slot`, count) =>
      count
    }.sum

  def scoutDurationPercent(upgrades: UpgradesData): Long =
    scoutDurationPercent(upgrades, definitions)

  private[balance] def scoutDurationPercent(
      upgrades: UpgradesData,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Long =
    100L - ownedBonuses(upgrades, catalog)
      .collect { case UpgradeBonus.ScoutDurationReduction(percent) => percent.toLong }
      .sum
      .min(90L)

  def trailEfficiency(upgrades: UpgradesData, base: Long): Long =
    trailEfficiency(upgrades, base, definitions)

  private[balance] def trailEfficiency(
      upgrades: UpgradesData,
      base: Long,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Long =
    (base + ownedBonuses(upgrades, catalog).collect { case UpgradeBonus.TrailEfficiency(points) =>
      points.toLong
    }.sum).min(100L)

  def production(amount: Long, source: String, upgrades: UpgradesData): Long =
    production(amount, source, upgrades, definitions)

  private[balance] def production(
      amount: Long,
      source: String,
      upgrades: UpgradesData,
      catalog: Map[UpgradeType, UpgradeDefinition]
  ): Long =
    ownedBonuses(upgrades, catalog)
      .collect {
        case bonus: UpgradeBonus.ProductionPercent if bonus.source == source => bonus
      }
      .foldLeft(amount) { (value, bonus) =>
        (BigDecimal(value) * (100 + bonus.percent) / 100).toLong
      }

}
