package pt.rcmartins.antidle.game.saves

import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.{
  CarcassProgression,
  ChamberBonuses,
  DefaultWorkerAssignment,
  EventLog,
  ExplorationProgression,
  PheromoneTrails,
  PopulationAging,
  ResourceVisibility,
  UpgradeVisibility
}
import zio.json.{DeriveJsonDecoder, DeriveJsonEncoder, JsonDecoder, JsonEncoder}

case class AllDataForSave(
    version: Int,
    world: WorldData,
    ants: AntsData,
    basicResources: BasicResources,
    nestAttributes: NestAttributes,
    unlocks: Unlocks,
    upgrades: UpgradesDataForSave,
    exploration: ExplorationData,
    statistics: StatisticsData,
    messages: Seq[String],
    chamberCapacityBase: Option[ChamberBonuses.CapacityBase] = None,
    events: Option[Seq[EventLog.Event]] = None,
) {

  def toAllData: AllData = {
    val loaded = AllData(
      version = version,
      // Older founded colonies have no record of their founding tick.
      world =
        if (world.colonyStartTick.isEmpty && ants.lineage.foundings > 0)
          world.copy(colonyStartTick = Some(world.currentTick))
        else world,
      ants = ants,
      basicResources = basicResources,
      nestAttributes = nestAttributes,
      unlocks = unlocks,
      upgrades = toUpgrades,
      exploration = exploration,
      statistics = statistics,
      events = events.filter(_.map(_.text) == messages).getOrElse(messages.map(EventLog.legacy)),
    )
    DefaultWorkerAssignment.normalize(
      UpgradeVisibility.reconcile(
        ResourceVisibility.reconcile(
          PopulationAging.reconcile(
            PheromoneTrails.migrateLegacy(
              ExplorationProgression.migrateLegacySupplies(
                ResourceVisibility.resetUnstartedFounding(
                  CarcassProgression.reconcileDisabled(
                    ChamberBonuses.restoreCapacity(loaded, chamberCapacityBase)
                  )
                )
              )
            )
          )
        )
      )
    )
  }

  private def toUpgrades: UpgradesData = {
    UpgradesData(
      UpgradesData.initial.upgrades.map { case (upgradeType, initialUpgrade) =>
        upgradeType -> {
          upgrades.upgrades.find(_.name == upgradeType.name) match {
            case None          => initialUpgrade
            case Some(upgrade) => UpgradeData(upgrade.show, upgrade.unlocked)
          }
        }
      }
    )
  }

}

object AllDataForSave {

  implicit val decoder: JsonDecoder[AllDataForSave] = DeriveJsonDecoder.gen[AllDataForSave]
  implicit val encoder: JsonEncoder[AllDataForSave] = DeriveJsonEncoder.gen[AllDataForSave]

  def fromAllData(allData: AllData): AllDataForSave =
    AllDataForSave(
      version = allData.version,
      world = allData.world,
      ants = allData.ants,
      basicResources = allData.basicResources,
      nestAttributes = allData.nestAttributes,
      unlocks = allData.unlocks,
      upgrades = UpgradesDataForSave(
        allData.upgrades.upgrades.toSeq
          .map { case (upgradeType, upgradeData) =>
            UpgradeDataForSave(
              name = upgradeType.name,
              show = upgradeData.show,
              unlocked = upgradeData.unlocked
            )
          }
          .sortBy(_.name)
      ),
      exploration = allData.exploration,
      statistics = allData.statistics,
      messages = allData.messages,
      events = Option.when(allData.events.nonEmpty)(allData.events),
      chamberCapacityBase = ChamberBonuses.savedCapacityBase(allData),
    )

}
