package pt.rcmartins.antidle.game

import com.softwaremill.quicklens.ModifyPimp
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.balance.PopulationBalance

import scala.util.Random

object PopulationAging {
  val Minute: Long = 60L * TicksPerSecond

  def freshWorkerCohorts(data: AllData, count: Long): List[AgeCohort] =
    newborn(count, data.currentTick, data.world.saveSeed + data.currentTick + 23L, data.upgrades)

  def lifespanText(upgrades: UpgradesData, kind: String = "worker"): String = {
    val caste = PopulationBalance.adult(kind)
    val scale = nutritionPercent(upgrades)
    def minutes(base: Int): String =
      (BigDecimal(base) * BigDecimal(scale) / 100).bigDecimal.stripTrailingZeros.toPlainString
    s"${minutes(caste.minLifeMinutes.get)}–${minutes(caste.maxLifeMinutes.get)}"
  }

  private def nutritionPercent(upgrades: UpgradesData): Long =
    if (upgrades(UpgradesData.UpgradeType.ColonyNutrition).unlocked) 120L else 100L

  private def grouped(cohorts: List[AgeCohort]): List[AgeCohort] =
    cohorts.filter(_.count > 0L).groupBy(_.expiresAt).toList.sortBy(_._1).map {
      case (tick, entries) => AgeCohort(tick, entries.map(_.count).sum)
    }

  // Seeded jitter spreads each batch across ten-second buckets, without per-ant records.
  private def newborn(
      count: Long,
      now: Long,
      seed: Long,
      upgrades: UpgradesData,
      kind: String = "worker"
  ): List[AgeCohort] = {
    val caste = PopulationBalance.adult(kind)
    // Keep the shipped spread and seeded bucket assignment for each caste.
    val (numerator, denominator) = kind match {
      case "small"   => (2L, 3L)
      case "replete" => (2L, 1L)
      case _         => (1L, 1L)
    }
    val percent = nutritionPercent(upgrades)
    val bucket = 10L * TicksPerSecond
    def ticks(minutes: Int): Long = minutes.toLong * Minute * percent / 100L
    val minimum = ticks(caste.minLifeMinutes.get) * denominator / numerator
    val maximum = ticks(caste.maxLifeMinutes.get) * denominator / numerator
    val slots = Math.max(1L, (maximum - minimum) / bucket).toInt
    val first = (now + minimum + bucket - 1L) / bucket * bucket
    val extras = new Random(seed).shuffle((0 until slots).toList).take((count % slots).toInt).toSet
    (0 until slots).toList
      .map { i =>
        AgeCohort(
          now + (first + i * bucket - now) * numerator / denominator,
          count / slots + (if (extras.contains(i)) 1L else 0L)
        )
      }
      .filter(_.count > 0L)
  }

  private[game] def customNewborn(data: AllData, kind: String, count: Long): List[AgeCohort] =
    newborn(
      count,
      data.currentTick,
      data.world.saveSeed + data.currentTick + kind.hashCode,
      data.upgrades,
      kind
    )

  private def smallNewborn(count: Long, data: AllData): List[AgeCohort] =
    newborn(
      count,
      data.currentTick,
      data.world.saveSeed + data.currentTick + 29L,
      data.upgrades,
      "small"
    )

  def loseSmall(ants: AntsData, requested: Long): AntsData = {
    val count = Math.max(0L, ants.smallWorkers - requested * u)
    val tunnelers = Math.min(ants.smallTunnelers, count)
    val scavengers = Math.min(ants.smallScavengers, count - tunnelers)
    val nurses = Math.min(ants.smallNurses, count - tunnelers - scavengers)
    ants.copy(
      smallWorkers = count,
      smallTunnelers = tunnelers,
      smallScavengers = scavengers,
      smallNurses = nurses
    )
  }

  private def take(cohorts: List[AgeCohort], count: Long): (List[AgeCohort], List[AgeCohort]) = {
    val (_, kept, taken) = grouped(cohorts).foldLeft(
      (Math.max(0L, count), List.empty[AgeCohort], List.empty[AgeCohort])
    ) { case ((needed, kept, taken), cohort) =>
      val moved = Math.min(needed, cohort.count)
      (
        needed - moved,
        AgeCohort(cohort.expiresAt, cohort.count - moved) :: kept,
        AgeCohort(cohort.expiresAt, moved) :: taken
      )
    }
    (kept.reverse.filter(_.count > 0L), taken.reverse.filter(_.count > 0L))
  }

  def homeWorkers(ants: AntsData): Long =
    Math.max(0L, (ants.workers - ants.tasks.filterNot(_._1.agesAtHome).map(_._2).sum) / u)

  private def readySmallCount(ants: AntsData): Long = ants.smallWorkers / u

  def reconcile(data: AllData): AllData = {
    if (
      !data.ants.ages.active && data.nestAttributes.chambers.nurseryChamber.level == 0 && data.ants.smallWorkers == 0L
    ) data
    else {
      def fit(
          cohorts: List[AgeCohort],
          count: Long,
          seed: Long,
          kind: String = "worker"
      ): List[AgeCohort] = {
        val total = cohorts.map(_.count).sum
        if (total > count) take(cohorts, total - count)._1
        else if (total == count) cohorts
        else {
          grouped(cohorts ++ newborn(count - total, data.currentTick, seed, data.upgrades, kind))
        }
      }
      val ages = data.ants.ages
      val updated = data
        .modify(_.ants.ages)
        .setTo(
          ages.copy(
            active = true,
            smallWorkers = {
              val count = readySmallCount(data.ants)
              val total = ages.smallWorkers.map(_.count).sum
              if (total > count) take(ages.smallWorkers, total - count)._1
              else grouped(ages.smallWorkers ++ smallNewborn(count - total, data))
            },
            workers =
              fit(ages.workers, homeWorkers(data.ants), data.world.saveSeed + data.currentTick),
            scouts = fit(
              ages.scouts,
              ScoutProgression.atHome(data.ants, data.exploration) / u,
              data.world.saveSeed + data.currentTick + 7L,
              "scout"
            ),
            repletes = fit(
              ages.repletes,
              data.ants.repletes / u,
              data.world.saveSeed + data.currentTick + 13L,
              "replete"
            )
          )
        )
      if (ages.active) updated
      else if (data.ants.smallWorkers > 0L)
        updated.addMessage(
          s"Colony aging has begun: small workers live ${lifespanText(data.upgrades, "small")} minutes; standard workers live ${lifespanText(data.upgrades)} minutes."
        )
      else
        updated.addMessage(
          s"Colony aging has begun: new adults live ${lifespanText(data.upgrades)} minutes of simulated time. Aging continues while away; overdue ants die on return."
        )
    }
  }

  def promoteReplete(data: AllData): AllData = {
    val (workers, converted) = take(data.ants.ages.workers, 1L)
    val fresh = newborn(
      converted.map(_.count).sum,
      data.currentTick,
      data.world.saveSeed + data.currentTick + 13L + data.statistics.repletesPromoted.total.toLong,
      data.upgrades,
      "replete"
    )
    data
      .modify(_.ants.ages)
      .using(a => a.copy(workers = workers, repletes = grouped(a.repletes ++ fresh)))
  }

  def depart(data: AllData, workers: Long, scouts: Long = 0L): (AllData, TravelAges) = {
    val ready = reconcile(data)
    if (!ready.ants.ages.active) ready -> TravelAges()
    else {
      val (homeWorkers, awayWorkers) = take(ready.ants.ages.workers, workers / u)
      val (homeScouts, awayScouts) = take(ready.ants.ages.scouts, scouts / u)
      ready.modify(_.ants.ages).using(_.copy(workers = homeWorkers, scouts = homeScouts)) ->
        TravelAges(awayWorkers, awayScouts)
    }
  }

  def returnHome(data: AllData, ages: TravelAges): AllData =
    applyDeaths(
      data
        .modify(_.ants.ages)
        .using(a =>
          a.copy(
            workers = grouped(a.workers ++ ages.workers),
            scouts = grouped(a.scouts ++ ages.scouts)
          )
        ),
      summarize = false
    )

  private def loseWorkers(
      ants: AntsData,
      requested: Long,
      replaceJobs: Boolean = false
  ): AntsData = {
    val deaths = Math.min(requested, homeWorkers(ants))
    val deficit = Math.max(0L, deaths * u - Math.max(0L, ants.idleWorkersCount))
    val pooled = if (replaceJobs) ants.effectiveDefaultTask.filter(_.agesAtHome) else None
    val fromPool = Math.min(deficit, pooled.map(ants.taskWorkers).getOrElse(0L))
    val remaining = ants.tasks.map { case (task, amount) =>
      task -> (if (pooled.contains(task)) amount - fromPool else amount)
    }
    val (_, tasks) = remaining.reverse.foldLeft((deficit - fromPool, List.empty[(AntTask, Long)])) {
      case ((needed, tasks), (task, amount)) =>
        val removed = if (task.agesAtHome) Math.min(needed, amount) else 0L
        (needed - removed, (task -> (amount - removed)) :: tasks)
    }
    ants.copy(workers = ants.workers - deaths * u, tasks = tasks)
  }

  def starveOne(data: AllData): AntsData = {
    val ants =
      if (data.ants.smallWorkers >= u) loseSmall(data.ants, 1L)
      else if (homeWorkers(data.ants) > 0L) loseWorkers(data.ants, 1L)
      else if (data.ants.taskWorkers(AntTask.TerritoryForager) >= u)
        data.ants.copy(workers = data.ants.workers - u).removeFromTask(AntTask.TerritoryForager, u)
      else if (ScoutProgression.atHome(data.ants, data.exploration) >= u)
        data.ants.copy(scouts = data.ants.scouts - u)
      else if (data.ants.repletes >= u) data.ants.copy(repletes = data.ants.repletes - u)
      else if (data.ants.customWorkerCount > 0L) {
        val (kind, cohorts) =
          data.ants.customWorkers.iterator.filter(_._2.exists(_.count > 0L)).minBy {
            case (kind, cohorts) =>
              (cohorts.iterator.filter(_.count > 0L).map(_.expiresAt).min, kind)
          }
        val remainder = take(cohorts.sortBy(_.expiresAt), 1L)._1
        data.ants.copy(customWorkers =
          if (remainder.isEmpty) data.ants.customWorkers - kind
          else data.ants.customWorkers.updated(kind, remainder)
        )
      } else if (data.ants.daughterQueens >= u)
        data.ants.copy(daughterQueens = data.ants.daughterQueens - u)
      else data.ants
    ants.copy(sugarCumulativeDebt = Math.max(0L, ants.sugarCumulativeDebt - AntDeathRiskThreshold))
  }

  def tick(data: AllData): AllData = applyDeaths(data, summarize = true)

  private def applyDeaths(data: AllData, summarize: Boolean): AllData = {
    val reconciled = reconcile(data)
    val customWorkers = reconciled.ants.customWorkers.iterator
      .map { case (kind, cohorts) =>
        kind -> cohorts.filter(_.expiresAt > reconciled.currentTick)
      }
      .filter(_._2.nonEmpty)
      .toMap
    val customLosses = reconciled.ants.customWorkerCount -
      customWorkers.valuesIterator.flatMap(_.iterator).map(_.count).sum
    val ready = reconciled
      .modify(_.ants.customWorkers)
      .setTo(customWorkers)
      .modify(_.ants.ages.pendingWorkers)
      .using(_ + customLosses)
      .modify(_.statistics.workersLostToAging)
      .using(_.addValue(customLosses))
    if (!ready.ants.ages.active) ready
    else {
      val ages = ready.ants.ages
      val (deadSmall, smallWorkers) = ages.smallWorkers.partition(_.expiresAt <= ready.currentTick)
      val smallLosses = deadSmall.map(_.count).sum
      val (deadWorkers, workers) = ages.workers.partition(_.expiresAt <= ready.currentTick)
      val (deadScouts, scouts) = ages.scouts.partition(_.expiresAt <= ready.currentTick)
      val (deadRepletes, repletes) = ages.repletes.partition(_.expiresAt <= ready.currentTick)
      val repleteLosses = deadRepletes.map(_.count).sum
      val workerLosses = deadWorkers.map(_.count).sum
      val scoutLosses = deadScouts.map(_.count).sum
      val nextAges = ages.copy(
        smallWorkers = smallWorkers,
        workers = workers,
        scouts = scouts,
        repletes = repletes,
        pendingRepletes = ages.pendingRepletes + repleteLosses,
        pendingWorkers = ages.pendingWorkers + workerLosses + smallLosses,
        pendingScouts = ages.pendingScouts + scoutLosses
      )
      val lossesApplied = RepleteProgression.reconcile(
        ready
          .modify(_.ants)
          .using(a =>
            loseSmall(
              loseWorkers(
                a,
                workerLosses,
                ready.upgrades(UpgradesData.UpgradeType.QueensRoutine).unlocked
              ),
              smallLosses
            )
              .copy(
                scouts = a.scouts - scoutLosses * u,
                repletes = a.repletes - repleteLosses * u,
                ages = nextAges
              )
          )
          .modify(_.statistics.workersLostToAging)
          .using(_.addValue(workerLosses + smallLosses))
          .modify(_.statistics.scoutsLostToAging)
          .using(_.addValue(scoutLosses))
          .modify(_.statistics.repletesLostToAging)
          .using(_.addValue(repleteLosses))
      )
      val updated =
        DefaultWorkerAssignment.normalize(AgingJobReplacement.record(ready.ants, lossesApplied))
      if (
        summarize && ready.currentTick % Minute == 0L && (nextAges.pendingWorkers > 0L || nextAges.pendingScouts > 0L || nextAges.pendingRepletes > 0L)
      ) {
        val losses = List(
          Option.when(nextAges.pendingWorkers > 0L)(s"${nextAges.pendingWorkers} workers"),
          Option.when(nextAges.pendingScouts > 0L)(s"${nextAges.pendingScouts} scouts"),
          Option.when(nextAges.pendingRepletes > 0L)(s"${nextAges.pendingRepletes} repletes")
        ).flatten.mkString(" and ")
        updated
          .addEvent(EventLog.loss(s"Aging: $losses lost in the last minute."))
          .modify(_.ants.ages)
          .using(_.copy(pendingWorkers = 0L, pendingScouts = 0L, pendingRepletes = 0L))
      } else updated
    }
  }

  case class Forecast(workers: Long, smallWorkers: Long, scouts: Long, repletes: Long)

  def forecast(data: AntsData, tick: Long): Forecast = {
    def count(cohorts: List[AgeCohort]): Long =
      cohorts.iterator.filter(_.expiresAt <= tick + 5L * Minute).map(_.count).sum

    Forecast(
      count(data.ages.workers),
      count(data.ages.smallWorkers),
      count(data.ages.scouts),
      count(data.ages.repletes)
    )
  }

}
