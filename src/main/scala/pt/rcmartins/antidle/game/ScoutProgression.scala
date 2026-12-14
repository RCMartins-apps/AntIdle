package pt.rcmartins.antidle.game

import com.softwaremill.quicklens.ModifyPimp
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.balance.PopulationBalance

object ScoutProgression {

  val eggCost: ActionCost = ActionCost(sugar = ScoutSugarCost, protein = ScoutProteinCost)

  def atHome(ants: AntsData, exploration: ExplorationData): Long =
    Math.max(0L, ants.scouts - exploration.explorationParties.map(_.scouts).sum)

  def available(ants: AntsData, exploration: ExplorationData): Long =
    Math.max(0L, atHome(ants, exploration) - PheromoneTrails.guides(ants, exploration))

  // Like expedition workers, scouts away from the nest do not consume colony food.
  def upkeepCount(ants: AntsData, exploration: ExplorationData): Long =
    ants.upkeepWorkersCount - exploration.explorationParties
      .filter(p => p.mission == "haul" || p.mission == "aphids")
      .map(_.scouts)
      .sum / u

  def upkeepPerTick(ants: AntsData, exploration: ExplorationData): Long = {
    val travelingScouts = exploration.explorationParties
      .filter(p => p.mission == "haul" || p.mission == "aphids")
      .map(_.scouts)
      .sum / u
    val adults = PopulationBalance.current
    val workers = upkeepCount(
      ants,
      exploration
    ) - (ants.scouts + ants.repletes + ants.daughterQueens) / u + travelingScouts
    workers * adults("worker").upkeepPerTick +
      (ants.scouts / u - travelingScouts) * adults("scout").upkeepPerTick +
      ants.smallWorkers / u * adults("small").upkeepPerTick +
      ants.repletes / u * adults("replete").upkeepPerTick +
      ants.daughterQueens / u * adults("daughter-queen").upkeepPerTick +
      ants.customWorkers.iterator.map { case (id, cohorts) =>
        cohorts.iterator.map(_.count).sum * adults.getOrElse(id, adults("worker")).upkeepPerTick
      }.sum
  }

  def canRaise(allData: AllData): Boolean =
    canRaise(allData.ants, allData.nestAttributes)

  // Ordering reserves future housing, not an immediately free brood place or cooldown.
  def canRaise(ants: AntsData, nest: NestAttributes): Boolean =
    nest.chambers.nurseryChamber.level > 0 && ants.standardWorkersUnlocked &&
      BroodProgression.availableColonySlots(ants, nest) >= u

  def canLay(ants: AntsData, nest: NestAttributes, resources: BasicResources): Boolean =
    nest.chambers.nurseryChamber.level > 0 && ants.standardWorkersUnlocked &&
      ants.layingCooldown <= 0L && BroodProgression.openPlaces(ants, nest) > 0 &&
      ants.populationCount < nest.maxAntsCount && resources.hasResources(eggCost)

  def orderAmount(ants: AntsData, nest: NestAttributes, requested: Int): Int =
    if (!canRaise(ants, nest)) 0
    else
      Math
        .max(
          0L,
          Math.min(
            Math.max(0, requested).toLong,
            BroodProgression.availableColonySlots(ants, nest) / u
          )
        )
        .toInt

  def raise(allData: AllData, requested: Int = 1): AllData = {
    val amount = orderAmount(allData.ants, allData.nestAttributes, requested)
    if (amount == 0) allData
    else {
      val ordered =
        allData.modify(_.ants.scoutEggOrders).using(_ ++ Seq.fill(amount)(allData.ants.eggOrders))
      // Start the timer immediately if the queen is ready and no earlier orders exist.
      if (allData.ants.queuedEggs == 0) BroodProgression.layOrdered(ordered) else ordered
    }
  }

  def lay(allData: AllData): AllData =
    if (!canLay(allData.ants, allData.nestAttributes, allData.basicResources)) allData
    else
      BroodProgression.beginLaying(
        allData.spendResources(eggCost),
        "scout",
        BroodProgression.interval(allData.ants, allData.nestAttributes, allData.upgrades)
      )

  def growBrood(allData: AllData): AllData = {
    val (grown, growing) = allData.ants.eggsAndLarvae.partition {
      case brood: AntBrood.Egg =>
        allData.currentTick >= brood.initialTick + ColonyDevelopment.growthTicks(
          brood,
          allData.upgrades
        )
      case brood: AntBrood.ScoutEgg =>
        allData.currentTick >= brood.initialTick + ColonyDevelopment.growthTicks(
          brood,
          allData.upgrades
        )
      case _ => false
    }
    val newWorkers = grown.count(_.isInstanceOf[AntBrood.Egg]) * u
    val newScouts = grown.count(_.isInstanceOf[AntBrood.ScoutEgg]) * u
    val updated = allData
      .modify(_.ants.eggsAndLarvae)
      .setTo(growing)
      .modify(_.ants.workers)
      .using(_ + newWorkers)
      .modify(_.ants.scouts)
      .using(_ + newScouts)
      .modify(_.statistics.workersMatured)
      .using(_.addValue(newWorkers / u))
      .modify(_.statistics.scoutsMatured)
      .using(_.addValue(newScouts / u))
      .modify(_.statistics.maxAliveWorkers)
      .usingIf(newWorkers > 0)(_.max(allData.ants.workersCount + (newWorkers / u).toInt))
    DefaultWorkerAssignment.normalize(PopulationAging.reconcile(updated))
  }

}
