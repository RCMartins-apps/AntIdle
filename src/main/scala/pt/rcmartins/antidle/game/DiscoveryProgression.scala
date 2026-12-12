package pt.rcmartins.antidle.game

import com.softwaremill.quicklens.ModifyPimp
import pt.rcmartins.antidle.model._

object DiscoveryProgression {
  case class Discovery(
      id: String,
      title: String,
      destination: String,
      trips: Int,
      description: String,
      effect: Option[String] = None
  ) {
    def progress(data: ExplorationData): Int =
      Math.max(0, Math.min(trips, data.surveys.getOrElse(destination, 0)))

    def found(data: ExplorationData): Boolean = earned(data)(id) || progress(data) >= trips ||
      all.exists(d => d.effect.contains(id) && (earned(data)(d.id) || d.progress(data) >= d.trips))

  }

  private val defaultWildAphids = Discovery(
    "wild-aphids",
    "Wild Aphids",
    "woodland-edge",
    3,
    "Research Aphid Tending in Upgrades to unlock a new sugar-producing worker task."
  )

  private val defaultSeedCache =
    Discovery("seed-cache", "Seed Cache", "nectar-meadow", 2, "Reveals Seed Gathering.")

  private val defaultDryTrail =
    Discovery("dry-trail", "Dry Trail", "rotten-log", 2, "Reveals a route through the dry ground.")

  private val defaultDewPlants = Discovery(
    "dew-plants",
    "Dew-covered Plants",
    "dry-clearing",
    3,
    s"Unlocks water scavenging, Replete Storage research and establishing the ${OutpostProgression.name} in Nest."
  )

  private val defaultResinSeep = Discovery(
    "resin-seep",
    "Resin Seep",
    "fallen-pine",
    3,
    "Unlocks resin collection and Royal Nursery Planning."
  )

  private val defaultContestedGround = Discovery(
    "contested-ground",
    "Contested Foraging Ground",
    "rival-food-cache",
    1,
    "A rival colony contests a rich food source. Hold it from Territory for recurring protein and disclosed losses."
  )

  private val defaultAphidShelters = Discovery(
    "aphid-shelters",
    "Aphid Shelters",
    "aphid-thicket",
    3,
    "Unlocks Aphid Shelters research."
  )

  private val defaultTrailLogistics = Discovery(
    "trail-logistics",
    "Trail Logistics",
    "fallen-oak",
    3,
    "Unlocks Trail Logistics research."
  )

  private val defaultCoordinatedExpeditions = Discovery(
    "coordinated-expeditions",
    "Coordinated Expeditions",
    "root-hollow",
    3,
    "Unlocks Coordinated Expeditions research."
  )

  val stock: List[Discovery] = List(
    defaultContestedGround,
    defaultWildAphids,
    defaultSeedCache,
    defaultDryTrail,
    defaultDewPlants,
    defaultResinSeep,
    defaultAphidShelters,
    defaultTrailLogistics,
    defaultCoordinatedExpeditions
  )

  import balance.ExplorationBalance
  def all: List[Discovery] = ExplorationBalance.current.discoveriesResolved
  private def earned(data: ExplorationData): Set[String] =
    data.earnedDiscoveries.getOrElse(Set.empty)

  def restore(data: ExplorationData): ExplorationData = {
    if (
      data.earnedDiscoveries.nonEmpty || ExplorationBalance.current.discoveries == ExplorationBalance.defaults
    ) data
    else
      data.copy(earnedDiscoveries =
        Some(stock.filter(d => d.progress(data) >= d.trips).map(_.id).toSet)
      )
  }

  def remember(data: ExplorationData): ExplorationData = {
    if (
      data.surveys.isEmpty || (data.earnedDiscoveries.isEmpty && ExplorationBalance.current.discoveries == ExplorationBalance.defaults)
    ) return data
    val ids = earned(data) ++ all.filter(_.found(data)).map(_.id)
    data.copy(earnedDiscoveries = Some(ids))
  }

  private def configured(default: Discovery): Discovery =
    all.find(_.id == default.id).getOrElse(default)

  def WildAphids: Discovery = configured(defaultWildAphids)
  def SeedCache: Discovery = configured(defaultSeedCache)
  def DryTrail: Discovery = configured(defaultDryTrail)
  def DewPlants: Discovery = configured(defaultDewPlants)
  def ResinSeep: Discovery = configured(defaultResinSeep)
  def ContestedGround: Discovery = configured(defaultContestedGround)
  def AphidShelters: Discovery = configured(defaultAphidShelters)
  def TrailLogistics: Discovery = configured(defaultTrailLogistics)
  def CoordinatedExpeditions: Discovery = configured(defaultCoordinatedExpeditions)
  def hasUnfound(data: ExplorationData, destination: ExplorationDestination): Boolean =
    all.exists(discovery => discovery.destination == destination.id && !discovery.found(data))

  def has(data: ExplorationData, id: String): Boolean = all.exists(d => d.id == id && d.found(data))

  def recordReturn(data: AllData, destination: ExplorationDestination): AllData =
    all.filter(d => d.destination == destination.id && d.id == ContestedGround.id).foldLeft(data) {
      (current, discovery) =>
        if (discovery.found(current.exploration)) current
        else {
          val progress = discovery.progress(current.exploration) + 1
          val updated =
            current.modify(_.exploration.surveys).using(_.updated(destination.id, progress))
          if (progress == discovery.trips)
            updated.addEvent(
              EventLog.important(s"Discovery: ${discovery.title}! ${discovery.description}")
            )
          else updated
        }
    }

  def unlockTasks(initial: AllData): AllData = {
    val data =
      if (DewPlants.found(initial.exploration))
        initial.copy(ants = initial.ants.unlockTask(AntTask.WaterCollector))
      else initial
    if (data.upgrades(UpgradesData.UpgradeType.AphidTending).unlocked)
      data.modify(_.ants).using(_.unlockTask(AntTask.AphidTender))
    else data
  }

}
