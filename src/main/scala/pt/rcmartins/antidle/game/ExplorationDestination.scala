package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model.{AntsData, ExplorationData, ExplorationParty, NestAttributes}

sealed abstract class ExplorationDestination(
    val id: String,
    val name: String,
    baseDuration: Long,
    baseSugarPerWorker: Long,
    baseMinimumWorkers: Long,
    baseScouts: Long,
    val carcassSize: Int,
    baseSugarReward: Long = 0L,
    baseProteinReward: Long = 0L,
    baseRequiredDiscovery: Option[String] = None,
    baseWaterReward: Long = 0L,
    baseResinReward: Long = 0L,
) {
  private def tuning = pt.rcmartins.antidle.game.balance.ExplorationBalance.current.routes
    .get(ExplorationDestination.templateId(id))

  def minimumWorkers: Long = tuning.flatMap(_.minimumWorkers).fold(baseMinimumWorkers)(_.toLong * u)
  def scouts: Long = tuning.flatMap(_.minimumScouts).fold(baseScouts)(_.toLong * u)
  def sugarPerWorker: Long = tuning.flatMap(_.sugarPerWorker).getOrElse(baseSugarPerWorker)
  def requiredDiscovery: Option[String] =
    tuning.flatMap(_.requiredDiscovery).orElse(baseRequiredDiscovery)

  private def reward(resource: String, base: Long): Long =
    tuning
      .flatMap(_.cargo)
      .fold(base)(cargo => if (cargo.resource == resource) cargo.amount else 0L)

  def sugarReward: Long = reward("sugar", baseSugarReward)
  def proteinReward: Long = reward("protein", baseProteinReward)
  def waterReward: Long = reward("water", baseWaterReward)
  def resinReward: Long = reward("resin", baseResinReward)

  def duration: Long =
    tuning
      .fold(baseDuration)(_.collectionSeconds.toLong * TicksPerSecond)

  def actionName: String = ExplorationDestination.templateId(id) match {
    case "woodland-edge"  => "Collect Insects"
    case "rotten-log"     => "Collect Protein"
    case "nectar-meadow"  => "Collect Nectar"
    case "seed-gathering" => "Gather Seeds"
    case "scavenge-water" => "Collect Water"
    case _                => s"Collect from $name"
  }

  // Shared by the map UI and departure validation. Available workers, guides
  // and supplies are departure checks, not permanent visibility requirements.
  def progressionUnlocked(data: ExplorationData): Boolean =
    ExplorationMap
      .siteForRoute(id)
      .exists(site =>
        ExplorationMap.revealed(data, site.id) && ExplorationMap.studies(data, site.id) > 0
      ) &&
      requiredDiscovery.forall(DiscoveryProgression.has(data, _))

  def isUnlocked(data: ExplorationData, ants: AntsData, nest: NestAttributes): Boolean =
    progressionUnlocked(data) &&
      (scouts == 0 || nest.chambers.nurseryChamber.level > 0 || ants.scouts >= scouts)

}

/** Destination tuning catalog. Durations are ticks; resource rewards/counts use u. sugarPerWorker
  * is whole sugar per worker (multiplied by a worker count in u). Keep IDs stable: saves, surveys
  * and discovery prerequisites refer to them.
  */
object ExplorationDestination {
  case object Surroundings
      extends ExplorationDestination(
        id = "surroundings",
        name = "Surroundings",
        baseDuration = ExplorationTimeTicks,
        baseSugarPerWorker = 10L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 1,
      )

  case object WoodlandEdge
      extends ExplorationDestination(
        id = "woodland-edge",
        baseProteinReward = 10L * u,
        name = ExplorationMap.site("woodland-edge").label,
        baseDuration = DistantExplorationTicks,
        baseSugarPerWorker = 20L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 2,
      )

  case object RottenLog
      extends ExplorationDestination(
        id = "rotten-log",
        baseProteinReward = 20L * u,
        name = ExplorationMap.site("rotten-log").label,
        baseDuration = 60L * TicksPerSecond,
        baseSugarPerWorker = 30L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
      )

  case object NectarMeadow
      extends ExplorationDestination(
        id = "nectar-meadow",
        name = ExplorationMap.site("nectar-meadow").label,
        baseDuration = 90L * TicksPerSecond,
        baseSugarPerWorker = 10L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
        baseSugarReward = 300L * u,
      )

  case object SeedGathering
      extends ExplorationDestination(
        id = "seed-gathering",
        name = "Seed Gathering",
        baseDuration = 120L * TicksPerSecond,
        baseSugarPerWorker = 25L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
        baseProteinReward = 10L * u,
        baseRequiredDiscovery = Some("seed-cache"),
      )

  case object DryClearing
      extends ExplorationDestination(
        id = "dry-clearing",
        name = ExplorationMap.site("dry-clearing").label,
        baseDuration = 120L * TicksPerSecond,
        baseSugarPerWorker = 35L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
        baseRequiredDiscovery = Some("dry-trail"),
      )

  case object ScavengeWater
      extends ExplorationDestination(
        id = "scavenge-water",
        name = "Scavenge Water",
        baseDuration = 90L * TicksPerSecond,
        baseSugarPerWorker = 25L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
        baseRequiredDiscovery = Some("dew-plants"),
        baseWaterReward = 20L * u,
      )

  case object FallenPine
      extends ExplorationDestination(
        id = "fallen-pine",
        name = ExplorationMap.site("fallen-pine").label,
        baseDuration = 120L * TicksPerSecond,
        baseSugarPerWorker = 30L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
      )

  case object CollectResin
      extends ExplorationDestination(
        id = "collect-resin",
        name = "Collect Resin",
        baseDuration = 120L * TicksPerSecond,
        baseSugarPerWorker = 35L,
        baseMinimumWorkers = 5L * u,
        baseScouts = 0L,
        carcassSize = 0,
        baseRequiredDiscovery = Some("resin-seep"),
        baseResinReward = 5L * u,
      ) {
    override def actionName: String = "Collect Resin"
  }

  case object RivalFoodCache
      extends ExplorationDestination(
        id = "rival-food-cache",
        name = ExplorationMap.site("rival-food-cache").label,
        baseDuration = 120L * TicksPerSecond,
        baseSugarPerWorker = 30L,
        baseMinimumWorkers = 5L * u,
        baseScouts = u,
        carcassSize = 0,
      ) {
    override def actionName: String = "Raid Site"
  }

  lazy val stock: List[ExplorationDestination] = List(
    Surroundings,
    WoodlandEdge,
    RottenLog,
    NectarMeadow,
    SeedGathering,
    RivalFoodCache,
    DryClearing,
    ScavengeWater,
    FallenPine,
    CollectResin
  )

  def templateId(id: String): String = id.split("~", 2).last

  final private class PlacedRoute(id: String, fallback: Option[ExplorationDestination])
      extends ExplorationDestination(
        id,
        fallback.map(_.name).getOrElse("site"),
        fallback.map(_.duration).getOrElse(ExplorationTimeTicks),
        fallback.map(_.sugarPerWorker).getOrElse(0L),
        fallback.map(_.minimumWorkers).getOrElse(5L * u),
        fallback.map(_.scouts).getOrElse(0L),
        fallback.map(_.carcassSize).getOrElse(0),
        fallback.map(_.sugarReward).getOrElse(0L),
        fallback.map(_.proteinReward).getOrElse(0L),
        fallback.flatMap(_.requiredDiscovery),
        fallback.map(_.waterReward).getOrElse(0L),
        fallback.map(_.resinReward).getOrElse(0L)
      ) {
    override def actionName: String =
      fallback.map(_.actionName).getOrElse(s"Collect ${ExplorationHelper.resource(this)}")

  }

  def all: List[ExplorationDestination] =
    stock ++ ExplorationMap.allSites.iterator
      .flatMap(_.routes)
      .filter(_.contains("~"))
      .map { id =>
        new PlacedRoute(id, stock.find(_.id == templateId(id)))
      }
      .toList

  def forParty(party: ExplorationParty): ExplorationDestination =
    all.find(_.id == party.destination).getOrElse {
      if (party.destination.contains("~"))
        new PlacedRoute(party.destination, stock.find(_.id == templateId(party.destination)))
      else Surroundings
    }

}
