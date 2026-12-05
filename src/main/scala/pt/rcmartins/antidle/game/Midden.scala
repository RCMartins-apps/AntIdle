package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._

object Midden {
  val RequiredNurseryLevel = 2
  val BaseCapacity: Long = 100L * u
  val Places = 5
  val ClearPerSecond: Long = 3L * u

  private val RefusePerLarvalSugar = 2L
  private val CrowdingPercent = 80L
  private val CrowdingDivisor = 3

  def visible(nest: NestAttributes): Boolean =
    nest.chambers.nurseryChamber.level >= RequiredNurseryLevel

  def capacity(nest: NestAttributes): Long =
    if (!visible(nest)) 0L
    else ChamberBonuses.total(BaseCapacity, ChamberBonuses.storageCapacity(nest, "refuse"), 1)

  def stored(nest: NestAttributes): Long =
    Math.max(0L, Math.min(capacity(nest), nest.nurseryRefuse))

  def carriers(ants: AntsData): Long =
    Math.max(0L, Math.min(Places.toLong, ants.taskWorkers(AntTask.RefuseCarrier) / u))

  def netRefusePerTick(larvalSugar: Long, carrierCount: Long): Long =
    Math.max(
      0L,
      larvalSugar
    ) * RefusePerLarvalSugar - carrierCount * ClearPerSecond / TicksPerSecond

  def nextRefuse(ants: AntsData, nest: NestAttributes, larvalSugar: Long): Long = {
    val max = capacity(nest)
    if (max == 0L) 0L
    else {
      val stock = stored(nest)
      val delta = netRefusePerTick(larvalSugar, carriers(ants))
      if (delta > 0L && delta >= max - stock) max
      else Math.max(0L, stock + delta)
    }
  }

  def blockedBroodPlaces(nest: NestAttributes, places: Int): Int = {
    val max = capacity(nest)
    val maxBlocked = places / CrowdingDivisor
    val threshold = (max / 100L) * CrowdingPercent + (max % 100L) * CrowdingPercent / 100L
    val refuse = stored(nest)
    if (max == 0L || maxBlocked == 0 || refuse < threshold) 0
    else 1 + (BigInt(refuse - threshold) * maxBlocked / (max - threshold + 1L)).toInt
  }

}
