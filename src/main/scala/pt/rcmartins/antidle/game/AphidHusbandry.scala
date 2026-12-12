package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.balance.{ChamberPricing, ColonyBase}
import pt.rcmartins.antidle.model.Chamber.ChamberType
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType.AphidTending

object AphidHusbandry {
  def SugarPerWorkerSecond: Long = ColonyBase.current.jobs.aphidSugarPerSecond
  def ProteinPerWorkerSecond: Long = ColonyBase.current.jobs.aphidProteinPerSecond

  def BasePlacesPerLevel: Int = ChamberPricing.slotsPerLevel(ChamberType.Aphid, "aphid")
  def ShelteredPlacesPerLevel: Int =
    BasePlacesPerLevel + ChamberPricing.slotsPerLevel(ChamberType.Aphid, "aphidShelters")

  def AphidsPerTender: Long = ColonyBase.current.jobs.aphidsPerTender
  private def StarterAphids = balance.ExplorationBalance.current.relocation.starter
  def housing(nest: NestAttributes): Long =
    ChamberBonuses.slots(nest, "aphid").toLong +
      (if (nest.aphidSheltersActive) ChamberBonuses.slots(nest, "aphidShelters") else 0L)

  def capacity(nest: NestAttributes): Long =
    Math.min(housing(nest), Math.max(0L, nest.aphids)) / AphidsPerTender * u

  def reconcile(data: AllData): AllData = {
    val sheltered = data.upgrades(UpgradesData.UpgradeType.AphidShelters).unlocked
    val nest = data.nestAttributes.copy(
      aphidPlacesPerLevel = if (sheltered) ShelteredPlacesPerLevel else BasePlacesPerLevel,
      aphidSheltersActive = sheltered
    )
    val stocked =
      if (!nest.aphidsInitialized) nest.copy(aphids = housing(nest), aphidsInitialized = true)
      else nest.copy(aphids = Math.max(0L, nest.aphids))
    val first = stocked.aphids == 0L && housing(stocked) >= StarterAphids &&
      data.upgrades(AphidTending).unlocked && DiscoveryProgression.WildAphids.found(
        data.exploration
      )
    data.copy(nestAttributes = if (first) stocked.copy(aphids = StarterAphids) else stocked)
  }

  def workers(ants: AntsData, nest: NestAttributes, upgrades: UpgradesData): Long =
    if (upgrades(AphidTending).unlocked)
      Math.min(capacity(nest), Math.max(0L, ants.taskWorkers(AntTask.AphidTender))) / u
    else 0L

  def proteinPerTick(
      ants: AntsData,
      nest: NestAttributes,
      upgrades: UpgradesData,
      available: Long
  ): Long =
    Math.min(
      Math.max(0L, available),
      workers(ants, nest, upgrades) * ProteinPerWorkerSecond / TicksPerSecond
    )

  def sugarPerWorkerSecond(
      upgrades: UpgradesData,
      nest: NestAttributes = NestAttributes.initial
  ): Long =
    ChamberBonuses.production(
      balance.UpgradeBalance.production(SugarPerWorkerSecond, "aphidTenders", upgrades),
      nest,
      "aphidTenders"
    )

  def productionPerTick(
      ants: AntsData,
      nest: NestAttributes,
      upgrades: UpgradesData,
      protein: Long
  ): Long = {
    val sugarRate = sugarPerWorkerSecond(upgrades, nest)
    val proteinRate = ProteinPerWorkerSecond
    val produced =
      if (proteinRate == 0L) workers(ants, nest, upgrades) * sugarRate / TicksPerSecond
      else {
        val fed = proteinPerTick(ants, nest, upgrades, protein)
        fed / proteinRate * sugarRate + fed % proteinRate * sugarRate / proteinRate
      }
    Prestige.sugar(produced, ants.lineage)
  }

}
