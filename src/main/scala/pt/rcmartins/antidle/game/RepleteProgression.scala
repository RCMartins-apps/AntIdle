package pt.rcmartins.antidle.game

import com.softwaremill.quicklens.ModifyPimp
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType.RepleteStorage

object RepleteProgression {
  import balance.PopulationBalance.promotion
  def cost: ActionCost =
    ActionCost(sugar = promotion.sugar, protein = promotion.protein, idleWorkers = u)

  def waterPerReplete(lineage: Lineage): Long =
    promotion.water + (if (lineage.drySeasonCompleted) DrySeasonChallenge.WaterBonus else 0L)

  def storedWaterCapacity(ants: AntsData): Long =
    (BigInt(ants.repletes / u) * waterPerReplete(ants.lineage)).min(BigInt(Long.MaxValue)).toLong

  def capacity(data: AllData): Long =
    ChamberBonuses.total(
      ChamberBonuses.total(
        ChamberBonuses
          .total(BasicResources.initial.water.maxAmount, storedWaterCapacity(data.ants), 1),
        balance.UpgradeBalance.storageCapacity("water", data.upgrades),
        1
      ),
      ChamberBonuses.storageCapacity(data.nestAttributes, "water"),
      1
    )

  def housing(nest: NestAttributes): Long = ChamberBonuses.slots(nest, "replete").toLong

  def slots(data: AllData): Long =
    Math.max(0L, housing(data.nestAttributes) - data.ants.repletes / u)

  def reconcile(data: AllData): AllData =
    data.modify(_.basicResources.water.maxAmount).setTo(capacity(data))

  def canPromote(data: AllData): Boolean =
    data.upgrades(RepleteStorage).unlocked && slots(data) > 0L && data.hasResources(cost)

  def promote(data: AllData): AllData = {
    if (!canPromote(data)) data
    else {
      val ready = PopulationAging.tick(data)
      if (!canPromote(ready)) reconcile(ready)
      else {
        val moved = PopulationAging.promoteReplete(ready)
        val borrowed = Math.max(0L, u - moved.ants.idleWorkersCount)
        val promoted = moved
          .spendResources(cost)
          .modify(_.ants)
          .using(a =>
            a.copy(
              workers = a.workers - u,
              repletes = a.repletes + u,
              tasks = a.tasks.map { case (task, amount) =>
                task -> (if (a.effectiveDefaultTask.contains(task)) amount - borrowed else amount)
              }
            )
          )
          .modify(_.statistics.repletesPromoted)
          .using(_.addValue(1))
        DefaultWorkerAssignment.normalize(reconcile(promoted))
      }
    }
  }

}
