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
import zio.json._
import zio.json.ast.Json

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
    events: Option[Seq[EventLog.Event]] = None,
) {

  def toAllData: AllData =
    pt.rcmartins.antidle.game.balance.ExplorationBalance.duringLoad(exploration.generatedTiles) {
      val loaded = AllData(
        version = AllData.CurrentVersion,
        // Older founded colonies have no record of their founding tick.
        world =
          if (world.colonyStartTick.isEmpty && ants.lineage.foundings > 0)
            world.copy(colonyStartTick = Some(world.currentTick))
          else world,
        ants = ants,
        basicResources = basicResources,
        nestAttributes = if (version == 7) {
          val chambers = nestAttributes.chambers
          nestAttributes.copy(chambers =
            chambers.copy(
              queenChamber = Chamber.QueenChamber(Math.max(0, chambers.queenChamber.level - 1)),
              foodStorageChamber =
                Chamber.FoodStorageChamber(Math.max(0, chambers.foodStorageChamber.level - 1))
            )
          )
        } else nestAttributes,
        unlocks = unlocks,
        upgrades = toUpgrades,
        exploration = pt.rcmartins.antidle.game.ExplorationMap
          .reconcileReveals(pt.rcmartins.antidle.game.DiscoveryProgression.restore(exploration)),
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
                      ChamberBonuses.reconcileCapacities(loaded)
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
  private val fullEncoder: JsonEncoder[AllDataForSave] = DeriveJsonEncoder.gen[AllDataForSave]

  implicit val encoder: JsonEncoder[AllDataForSave] = Json.encoder.contramap { saved =>
    // The existing resource and nest decoders also read version 7 saves. Version 8
    // writes only actual progress and rebuilds capacities from the current catalog.
    fullEncoder.toJsonAST(saved).toOption.get match {
      case Json.Obj(fields) =>
        Json.Obj(fields.map {
          case ("basicResources", Json.Obj(resources)) =>
            "basicResources" -> Json.Obj(resources.map {
              case (name, Json.Obj(fields)) => name -> Json.Obj(fields.filter(_._1 == "amount"))
              case field                    => field
            })
          case ("nestAttributes", Json.Obj(nest)) =>
            "nestAttributes" -> Json.Obj(nest.filterNot { case (key, _) =>
              key == "maxEggs" || key == "maxAnts" || key == "aphidPlacesPerLevel"
            })
          case field => field
        })
      case other => other
    }
  }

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
      exploration = pt.rcmartins.antidle.game.DiscoveryProgression.remember(allData.exploration),
      statistics = allData.statistics,
      messages = allData.messages,
      events = Option.when(allData.events.nonEmpty)(allData.events),
    )

}
