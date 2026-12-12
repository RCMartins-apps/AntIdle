package pt.rcmartins.antidle.game

import com.softwaremill.quicklens.ModifyPimp
import pt.rcmartins.antidle.game.balance.{ChamberPricing, UpgradeBonus}
import pt.rcmartins.antidle.model.Chamber.ChamberType
import pt.rcmartins.antidle.model.{
  ActionBonus,
  AllData,
  AntsData,
  BasicResources,
  NestAttributes,
  UpgradesData
}
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType.ProteinStorage

object ChamberBonuses {
  val ProteinStorageResearchCapacity: Long = 100L * Constants.u
  private val shipped: List[ChamberType] = List(
    ChamberType.Nest,
    ChamberType.Queen,
    ChamberType.FoodStorage,
    ChamberType.Nursery,
    ChamberType.Aphid,
    ChamberType.Replete,
    ChamberType.Waste,
    ChamberType.RoyalNursery
  )

  private def kinds(nest: NestAttributes): List[ChamberType] =
    if (nest.chambers.customLevels.isEmpty) shipped else shipped ++ ChamberPricing.customKinds

  private def paidLevels(nest: NestAttributes, kind: ChamberType): Int = {
    val level = Math.max(0, Construction.level(nest.chambers, kind))
    if (kind == ChamberType.RoyalNursery) Math.min(1, level) else level
  }

  private def sum(nest: NestAttributes)(value: ChamberType => Long): Long =
    kinds(nest).foldLeft(0L) { (result, kind) =>
      val levels = paidLevels(nest, kind)
      val rate = if (levels > 0) value(kind) else 0L
      if (rate == 0L) result
      else if (rate > (Long.MaxValue - result) / levels) Long.MaxValue
      else result + rate * levels
    }

  def storageCapacity(nest: NestAttributes, resource: String): Long =
    sum(nest)(ChamberPricing.capacityBonus(_, resource))

  def storageByChamber(nest: NestAttributes, resource: String): List[(ChamberType, Long)] =
    kinds(nest).flatMap { kind =>
      val amount =
        contribution(ChamberPricing.capacityBonus(kind, resource), paidLevels(nest, kind))
      Option.when(amount > 0L)(kind -> amount)
    }

  def slots(nest: NestAttributes, slot: String): Int =
    sum(nest)(kind => ChamberPricing.slotsPerLevel(kind, slot).toLong).min(Int.MaxValue).toInt

  def layingSpeed(nest: NestAttributes): Long =
    sum(nest)(kind =>
      ChamberPricing
        .bonuses(kind)
        .collectFirst { case UpgradeBonus.LayingSpeedPercent(percent) =>
          percent.toLong
        }
        .getOrElse(0L)
    )

  def production(amount: Long, nest: NestAttributes, source: String): Long = {
    val percent = sum(nest)(kind =>
      ChamberPricing
        .bonuses(kind)
        .collectFirst { case UpgradeBonus.ProductionPercent(`source`, bonus) =>
          bonus.toLong
        }
        .getOrElse(0L)
    )
    if (percent == 0L) amount
    else (BigInt(amount) * (BigInt(100) + percent) / 100).min(BigInt(Long.MaxValue)).toLong
  }

  def nurseryBroodPlaces(nest: NestAttributes): Int =
    sum(nest)(kind =>
      if (kind == ChamberType.Queen) 0L else ChamberPricing.slotsPerLevel(kind, "brood").toLong
    ).min(Int.MaxValue).toInt

  def nurseryNurseCapacity(nest: NestAttributes): Long =
    slots(nest, "broodNurse").toLong * Constants.u

  private def contribution(rate: Long, levels: Int): Long =
    (BigInt(rate) * levels).min(BigInt(Long.MaxValue)).toLong

  private[game] def total(base: Long, rate: Long, levels: Int): Long =
    (BigInt(base) + contribution(rate, levels)).max(BigInt(0L)).min(BigInt(Long.MaxValue)).toLong

  // Saves store the owned upgrade IDs and rebuild these limits on load.
  def reconcileSlotCapacities(data: AllData): AllData = {
    val nest = data.nestAttributes
    def researchSlots(slot: String): Long =
      balance.UpgradeBalance.addedSlots(slot, data.upgrades).toLong
    val population = balance.ColonyBase.current.colonyPlaces.toLong +
      slots(nest, "population") + researchSlots("population")
    val eggs = total(
      (balance.ColonyBase.current.broodPlaces.toLong + researchSlots("brood")) * Constants.u,
      ChamberPricing.slotsPerLevel(ChamberType.Queen, "brood").toLong * Constants.u,
      paidLevels(nest, ChamberType.Queen)
    )
    data.copy(nestAttributes =
      nest.copy(
        maxAnts = total(population * Constants.u, OutpostProgression.housing(nest), 1),
        maxEggs = eggs,
        researchRoyalBroodSlots = researchSlots("royalBrood").toInt
      )
    )
  }

  def reconcileCapacities(input: AllData): AllData = {
    val data = reconcileSlotCapacities(input)
    val nest = data.nestAttributes
    val resources = data.basicResources
    val base = BasicResources.initial
    def capacity(initial: Long, resource: String): Long =
      total(initial, storageCapacity(nest, resource), 1)
    RepleteProgression.reconcile(
      reconcileResearchStorage(
        data.copy(
          basicResources = resources.copy(
            sugar = resources.sugar.copy(maxAmount = capacity(base.sugar.maxAmount, "sugar")),
            tunnelingSpace = resources.tunnelingSpace
              .copy(maxAmount = capacity(base.tunnelingSpace.maxAmount, "tunnelingSpace")),
            protein = resources.protein.copy(maxAmount = base.protein.maxAmount),
            resin = resources.resin.copy(maxAmount = capacity(base.resin.maxAmount, "resin")),
            knowledge =
              resources.knowledge.copy(maxAmount = capacity(base.knowledge.maxAmount, "knowledge"))
          ),
        )
      )
    )
  }

  def forChamber(
      chamberType: ChamberType,
      upgrades: UpgradesData = UpgradesData.initial
  ): ActionBonus = {
    def storage(resource: String): Long = ChamberPricing.capacityBonus(chamberType, resource)
    def slots(slot: String): Int = ChamberPricing.slotsPerLevel(chamberType, slot)
    ActionBonus(
      maxSugar = storage("sugar"),
      maxProtein = if (upgrades(ProteinStorage).unlocked) storage("protein") else 0L,
      maxWater = storage("water"),
      maxResin = storage("resin"),
      maxTunnelingSpace = storage("tunnelingSpace"),
      maxRefuse = storage("refuse"),
      maxEggs = slots("brood").toLong * Constants.u,
      maxAnts = slots("population").toLong * Constants.u,
      maxCarcasses = slots("carcass"),
      aphidSlots =
        slots("aphid") + (if (
                            upgrades(
                              pt.rcmartins.antidle.model.UpgradesData.UpgradeType.AphidShelters
                            ).unlocked
                          ) slots("aphidShelters")
                          else 0),
      repleteSlots = slots("replete"),
      royalBroodSlots = slots("royalBrood"),
      broodNurseSlots = slots("broodNurse"),
      productionBonuses = ChamberPricing.bonuses(chamberType).collect {
        case bonus: UpgradeBonus.ProductionPercent => bonus
      }
    )
  }

  def forDisplay(
      chamberType: ChamberType,
      ants: AntsData,
      nest: NestAttributes,
      upgrades: UpgradesData
  ): ActionBonus = {
    val bonus = forChamber(chamberType, upgrades)
    val next = nest.copy(chambers = addLevel(nest.chambers, chamberType))
    val opensWaste = !Midden.visible(nest) && Midden.visible(next)
    bonus.copy(
      maxRefuse =
        if (opensWaste) Midden.capacity(next)
        else if (Midden.visible(nest)) bonus.maxRefuse
        else 0L,
      layingIntervalReduction = BroodProgression.interval(ants, nest, upgrades) - BroodProgression
        .interval(ants, next, upgrades)
    )
  }

  def reconcileProteinCapacity(data: AllData): AllData = {
    val custom = balance.UpgradeBalance.storageCapacity("protein", data.upgrades)
    if (!data.upgrades(ProteinStorage).unlocked && custom == 0L) data
    else {
      val base = total(BasicResources.initial.protein.maxAmount, custom, 1)
      val capacity =
        if (data.upgrades(ProteinStorage).unlocked)
          total(
            total(base, ProteinStorageResearchCapacity, 1),
            storageCapacity(data.nestAttributes, "protein"),
            1
          )
        else base
      data.modify(_.basicResources.protein.maxAmount).setTo(capacity)
    }
  }

  def reconcileResearchStorage(data: AllData): AllData = {
    def capacity(resource: String, current: Long, initial: Long): Long = {
      val bonus = balance.UpgradeBalance.storageCapacity(resource, data.upgrades)
      if (bonus == 0L) current
      else total(total(initial, storageCapacity(data.nestAttributes, resource), 1), bonus, 1)
    }
    val resources = data.basicResources
    val base = BasicResources.initial
    reconcileProteinCapacity(
      data.copy(basicResources =
        resources.copy(
          sugar = resources.sugar
            .copy(maxAmount = capacity("sugar", resources.sugar.maxAmount, base.sugar.maxAmount)),
          resin = resources.resin
            .copy(maxAmount = capacity("resin", resources.resin.maxAmount, base.resin.maxAmount)),
          tunnelingSpace = resources.tunnelingSpace.copy(maxAmount =
            capacity(
              "tunnelingSpace",
              resources.tunnelingSpace.maxAmount,
              base.tunnelingSpace.maxAmount
            )
          )
        )
      )
    )
  }

  private def addLevel(
      chambers: pt.rcmartins.antidle.model.AllChamberData,
      chamberType: ChamberType
  ) =
    chamberType match {
      case c @ ChamberType.Custom(id) =>
        chambers.copy(customLevels =
          chambers.customLevels
            .updated(id, (Construction.level(chambers, c).toLong + 1).min(Int.MaxValue).toInt)
        )
      case ChamberType.Nest         => chambers.modify(_.nestChamber.level).using(_ + 1)
      case ChamberType.Queen        => chambers.modify(_.queenChamber.level).using(_ + 1)
      case ChamberType.FoodStorage  => chambers.modify(_.foodStorageChamber.level).using(_ + 1)
      case ChamberType.Replete      => chambers.modify(_.repleteChamber.level).using(_ + 1)
      case ChamberType.Aphid        => chambers.modify(_.aphidChamber.level).using(_ + 1)
      case ChamberType.Nursery      => chambers.modify(_.nurseryChamber.level).using(_ + 1)
      case ChamberType.Waste        => chambers.modify(_.wasteChamber.level).using(_ + 1)
      case ChamberType.RoyalNursery => chambers.modify(_.royalNurseryChamber.level).setTo(1)
    }

  def completeUpgrade(data: AllData, chamberType: ChamberType): AllData = {
    val withLevel = data.modify(_.nestAttributes.chambers).using(addLevel(_, chamberType))
    reconcileCapacities(withLevel)
  }

}
