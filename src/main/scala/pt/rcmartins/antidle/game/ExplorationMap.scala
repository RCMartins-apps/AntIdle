package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.balance.{ExplorationBalance, UpgradeBalance}

/** Handcrafted first ring. Knowledge belongs to scout surveys, not worker hauls. */
object ExplorationMap {
  case class Site(id: String, routes: List[String], q: Int, r: Int) {
    def knowledge: Long = ExplorationBalance.current.sites(id).knowledge
    def distance: Int = Math.max(Math.abs(q), Math.max(Math.abs(r), Math.abs(q + r)))
    def label: String = s"($q, $r)"
    def x: Int = 50 + 27 * q
    def y: Int = 50 + 16 * q + 32 * r
  }

  private val stockInner: Vector[Site] = Vector(
    Site("woodland-edge", List("woodland-edge"), 0, -1),
    Site(
      "nectar-meadow",
      List("nectar-meadow", "seed-gathering"),
      1,
      -1
    ),
    Site("rotten-log", List("rotten-log"), 1, 0),
    Site("dry-clearing", List("scavenge-water"), 0, 1),
    Site("fallen-pine", List("collect-resin"), -1, 1),
    Site("rival-food-cache", List("rival-food-cache"), -1, 0),
  )

  val FirstRingSize: Int = 6
  private val stockOuter: Vector[Site] = Vector(
    Site("aphid-thicket", Nil, 0, -2),
    Site("fallen-oak", Nil, 1, -2),
    Site("root-hollow", Nil, -1, -1)
  )

  val stockLayout: List[ExplorationBalance.Hex] =
    (stockInner.map(site => ExplorationBalance.Hex(site.id, site.q, site.r, site.routes)) ++
      stockOuter.map(site =>
        ExplorationBalance.Hex(site.id, site.q, site.r, site.routes, beyondWoodland = true)
      )).toList

  def sites: Vector[Site] =
    ExplorationBalance.current.mapSites.iterator.collect {
      case (hex, site) if !hex.beyondWoodland => site
    }.toVector

  def outerSites: Vector[Site] =
    ExplorationBalance.current.mapSites.iterator.collect {
      case (hex, site) if hex.beyondWoodland => site
    }.toVector

  def availableSites(ants: AntsData): Vector[Site] =
    if (ants.lineage.beyondWoodland) sites ++ outerSites else sites

  def allSites: Vector[Site] = sites ++ outerSites
  def scoutCrews: Range.Inclusive = {
    val rules = ExplorationBalance.current.scouts
    rules.minCrew to rules.maxCrew
  }

  // Fixed deposits, independent of seeds. Essential resources never require combat.
  def deposits: Map[String, Long] =
    allSites.iterator
      .flatMap(_.routes)
      .flatMap { id =>
        ExplorationBalance.current.routes
          .get(ExplorationDestination.templateId(id))
          .map(route => id -> route.deposit)
      }
      .toMap +
      ("rival-food-cache" -> (1500L * u))

  def site(id: String): Site = allSites.find(_.id == id).get
  def siteForRoute(id: String): Option[Site] = ExplorationBalance.current.siteForRoute(id)
  private def revealedIds(data: ExplorationData): Set[String] =
    data.revealedHexIds.getOrElse(stockLayout.take(data.revealedSites).map(_.id).toSet)

  def reconcileReveals(data: ExplorationData): ExplorationData =
    if (data.revealedSites == 0 && data.revealedHexIds.forall(_.isEmpty))
      data.copy(revealedHexIds = None)
    else data.copy(revealedHexIds = Some(revealedIds(data)))

  def revealed(data: ExplorationData, id: String): Boolean = revealedIds(data)(id)

  def hasUnrevealed(ants: AntsData, data: ExplorationData): Boolean =
    availableSites(ants).exists(site => !revealed(data, site.id))

  // Draw only at departure. Both the seed and completed reveals survive save/load.
  private[game] def nextUnrevealed(
      data: AllData,
      catalog: ExplorationBalance.Definition = ExplorationBalance.current
  ): Option[Site] = {
    val known = revealedIds(data.exploration)
    val eligible = catalog.mapSites.filter { case (hex, _) =>
      (!hex.beyondWoodland || data.ants.lineage.beyondWoodland) && !known(hex.id)
    }
    eligible.maxByOption(_._1.discoveryPriority).map { case (highest, _) =>
      val tied = eligible.filter(_._1.discoveryPriority == highest.discoveryPriority)
      val random = new scala.util.Random(data.world.saveSeed + known.size * 104729L)
      tied(random.nextInt(tied.size))._2
    }
  }

  def studies(data: ExplorationData, id: String): Int =
    Math.max(0, Math.min(3, data.surveys.getOrElse(id, 0)))

  def studyReward(data: ExplorationData, id: String): Long =
    List(50L, 30L, 20L).lift(studies(data, id)).map(site(id).knowledge * _ / 100L).getOrElse(0L)

  def knowledgeRemaining(data: ExplorationData, id: String): Long =
    List(50L, 30L, 20L).drop(studies(data, id)).map(site(id).knowledge * _ / 100L).sum

  def remaining(data: ExplorationData, route: String): Long =
    remaining(data, route, ExplorationBalance.current)

  private[game] def remaining(
      data: ExplorationData,
      route: String,
      catalog: ExplorationBalance.Definition
  ): Long =
    Math.max(0L, catalog.depositFor(route) - data.depleted.getOrElse(route, 0L))

  def busy(data: ExplorationData, id: String, mission: String): Boolean =
    data.explorationParties.exists(p => p.destination == id && p.mission == mission)

  def supportedStudy(data: AllData, id: String, count: Int): Boolean =
    id != "surroundings" && count >= 2 &&
      OutpostProgression.specialization(
        data.nestAttributes,
        data.ants.lineage
      ) == OutpostProgression.ScoutStation

  def scoutCost(
      count: Int,
      supported: Boolean = false,
      catalog: ExplorationBalance.Definition = ExplorationBalance.current
  ): ActionCost =
    ActionCost(
      sugar = count.toLong * catalog.scouts.sugarPerScout * u,
      water = if (supported) OutpostProgression.SurveyWater else 0L
    )

  def scoutDuration(
      count: Int,
      reveal: Boolean,
      upgrades: UpgradesData = UpgradesData.initial,
      supported: Boolean = false,
      siteId: String = "surroundings",
      catalog: ExplorationBalance.Definition = ExplorationBalance.current,
      lineage: Lineage = Lineage()
  ): Long = {
    val lineageReduction = balance.LineageBalance
      .passiveBonuses(lineage)
      .collect { case balance.UpgradeBonus.ScoutDurationReduction(n) =>
        n.toLong
      }
      .sum
    val percent = (UpgradeBalance.scoutDurationPercent(upgrades) - lineageReduction).max(10L)
    val stationPercent = if (supported && !reveal) 60L else 100L
    val denominator = Math.max(1, count).toLong * 10000L
    val seconds =
      if (reveal) catalog.scouts.revealSeconds
      else
        catalog.sites.get(siteId).flatMap(_.searchSeconds).getOrElse(catalog.scouts.searchSeconds)
    val baseTicks = seconds.toLong * TicksPerSecond
    (baseTicks * percent * stationPercent + denominator - 1L) / denominator
  }

  def canScout(data: AllData, id: String, count: Int): Boolean =
    data.unlocks.tabs.exploreTabUnlocked && scoutCrews.contains(count) &&
      ScoutProgression.available(data.ants, data.exploration) >= count.toLong * u && data
        .hasResources(scoutCost(count, supportedStudy(data, id, count))) &&
      data.exploration.explorationParties.size < ExplorationProgression.maxParties(
        data.exploration,
        data.upgrades
      ) &&
      (if (id == "surroundings")
         hasUnrevealed(data.ants, data.exploration) && !busy(
           data.exploration,
           id,
           "reveal"
         )
       else
         availableSites(data.ants).exists(_.id == id) && revealed(
           data.exploration,
           id
         ) && studyReward(data.exploration, id) > 0L && !busy(data.exploration, id, "study"))

  def scout(data: AllData, id: String, count: Int): AllData = {
    if (!canScout(data, id, count)) data
    else {
      val (ready, ages) = PopulationAging.depart(data, 0L, count.toLong * u)
      val reveal = id == "surroundings"
      val supported = supportedStudy(data, id, count)
      val party = ExplorationParty(
        0L,
        data.currentTick,
        data.currentTick + scoutDuration(
          count,
          reveal,
          data.upgrades,
          supported,
          id,
          lineage = data.ants.lineage
        ),
        scouts = count.toLong * u,
        destination = id,
        ages = ages,
        mission = if (reveal) "reveal" else "study",
        revealHexId = if (reveal) nextUnrevealed(ready).map(_.id) else None
      )
      ready
        .spendResources(scoutCost(count, supported))
        .copy(
          exploration = ready.exploration
            .copy(explorationParties = party :: ready.exploration.explorationParties),
          statistics = ready.statistics
            .copy(explorationsCount = ready.statistics.explorationsCount.addValue(1))
        )
    }
  }

  def finishScout(data: AllData, party: ExplorationParty): AllData = {
    if (
      (party.mission != "reveal" && party.mission != "study") || !data.exploration.explorationParties
        .contains(party)
    ) return data
    val removed = data.copy(
      exploration = data.exploration.copy(explorationParties =
        data.exploration.explorationParties
          .patch(data.exploration.explorationParties.indexOf(party), Nil, 1)
      ),
      statistics = data.statistics.copy(explorationsCompleted =
        data.statistics.explorationsCompleted.addValue(1)
      )
    )
    val rewarded = if (party.mission == "reveal") {
      val chosen = party.revealHexId match {
        case Some(id) =>
          allSites.find(_.id == id).filterNot(site => revealed(removed.exploration, site.id))
        case None => nextUnrevealed(removed)
      }
      chosen.fold(removed) { site =>
        val ids = revealedIds(removed.exploration) + site.id
        removed
          .copy(exploration =
            removed.exploration.copy(revealedSites = ids.size, revealedHexIds = Some(ids))
          )
          .addEvent(EventLog.important(s"Scouts revealed ${site.label}."))
      }
    } else {
      val reward = studyReward(removed.exploration, party.destination)
      val count = studies(removed.exploration, party.destination) + 1
      val studied = removed
        .giveResources(knowledge = reward)
        .copy(exploration =
          removed.exploration
            .copy(surveys = removed.exploration.surveys.updated(party.destination, count))
        )
        .addEvent(
          EventLog.returned(
            s"${site(party.destination).label}: +${UINumbersUtils.prettyNumberStr(reward)} knowledge.",
            party.destination,
            "knowledge",
            "search"
          )
        )
      val announced = DiscoveryProgression.all
        .filter(discovery =>
          !discovery.found(removed.exploration) && discovery.found(studied.exploration)
        )
        .foldLeft(studied)((state, discovery) =>
          state.addEvent(EventLog.important(s"Discovery: ${discovery.title}!"))
        )
      val withFind =
        if (party.destination == "woodland-edge" && count == 1)
          CarcassProgression.discover(announced, 1)
        else announced
      withFind
    }
    ResourceVisibility.reconcile(
      UpgradeVisibility.reconcile(
        DefaultWorkerAssignment.normalize(PopulationAging.returnHome(rewarded, party.ages))
      )
    )
  }

  def exhausted(data: ExplorationData, id: String): Boolean =
    knowledgeRemaining(data, id) == 0L && site(id).routes.forall(remaining(data, _) == 0L) &&
      !(id == "woodland-edge" && DiscoveryProgression.WildAphids.found(data))

}
