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
import zio.json._

object ChamberBonuses {
  case class CapacityBase(
      sugar: Long,
      tunnelingSpace: Long,
      population: Option[Long] = None,
      resin: Option[Long] = None,
      eggs: Option[Long] = None
  )

  object CapacityBase {
    implicit val codec: JsonCodec[CapacityBase] = DeriveJsonCodec.gen[CapacityBase]
  }

  // Historical rates are used only to interpret saves without an explicit base.
  private val legacySugar = 1000L * Constants.u
  private val legacySpace = 500L * Constants.u
  private def paidStorageLevels(data: AllData): Int =
    Math.max(0, data.nestAttributes.chambers.foodStorageChamber.level - 1)

  private def nestLevels(data: AllData): Int =
    Math.max(0, data.nestAttributes.chambers.nestChamber.level)

  private[game] case class Housing(nest: Int, queen: Int, nursery: Int) {
    def contribution(data: AllData): Long = {
      val chambers = data.nestAttributes.chambers
      (Math.max(0, chambers.nestChamber.level).toLong * nest +
        Math.max(0L, chambers.queenChamber.level.toLong - 1L) * queen +
        Math.max(0, chambers.nurseryChamber.level).toLong * nursery) * Constants.u
    }

  }

  private val legacyHousing = Housing(10, 5, 3)
  private def housing = Housing(
    ChamberPricing.slotsPerLevel(ChamberType.Nest, "population"),
    ChamberPricing.slotsPerLevel(ChamberType.Queen, "population"),
    ChamberPricing.slotsPerLevel(ChamberType.Nursery, "population")
  )

  private def storage = ChamberPricing.capacityBonus(ChamberType.FoodStorage, "sugar")
  private def space = ChamberPricing.capacityBonus(ChamberType.Nest, "tunnelingSpace")

  private val kinds = List(
    ChamberType.Nest,
    ChamberType.Queen,
    ChamberType.FoodStorage,
    ChamberType.Nursery,
    ChamberType.Aphid,
    ChamberType.Replete,
    ChamberType.Waste,
    ChamberType.RoyalNursery
  )

  private def paidLevels(nest: NestAttributes, kind: ChamberType): Int = {
    val starter = if (kind == ChamberType.Queen || kind == ChamberType.FoodStorage) 1 else 0
    val level = Construction.level(nest.chambers, kind)
    if (kind == ChamberType.RoyalNursery) Math.max(0, Math.min(1, level))
    else Math.max(0, Math.max(0, level) - starter)
  }

  private def sum(nest: NestAttributes)(value: ChamberType => Long): Long =
    kinds.foldLeft(0L) { (result, kind) =>
      val levels = paidLevels(nest, kind)
      val rate = if (levels > 0) value(kind) else 0L
      if (rate == 0L) result
      else if (rate > (Long.MaxValue - result) / levels) Long.MaxValue
      else result + rate * levels
    }

  private def starterProteinLevel(nest: NestAttributes, resource: String): Int =
    if (resource == "protein" && nest.chambers.foodStorageChamber.level > 0) 1 else 0

  def storageCapacity(nest: NestAttributes, resource: String): Long = {
    val paid = sum(nest)(ChamberPricing.capacityBonus(_, resource))
    // Protein Storage research also activates the starting Food Storage level.
    if (starterProteinLevel(nest, resource) > 0)
      total(paid, ChamberPricing.capacityBonus(ChamberType.FoodStorage, resource), 1)
    else paid
  }

  def storageByChamber(nest: NestAttributes, resource: String): List[(ChamberType, Long)] =
    kinds.flatMap { kind =>
      val levels = paidLevels(nest, kind)
      val starter = if (kind == ChamberType.FoodStorage) starterProteinLevel(nest, resource) else 0
      val amount = contribution(ChamberPricing.capacityBonus(kind, resource), levels + starter)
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

  private def additionalPopulation(nest: NestAttributes): Long =
    sum(nest) { kind =>
      if (kind == ChamberType.Nest || kind == ChamberType.Nursery || kind == ChamberType.Queen) 0L
      else ChamberPricing.slotsPerLevel(kind, "population").toLong * Constants.u
    }

  private def queenBrood(nest: NestAttributes, places: Long): Long =
    contribution(places, paidLevels(nest, ChamberType.Queen))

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

  private def queenBroodPerLevel: Long =
    ChamberPricing.slotsPerLevel(ChamberType.Queen, "brood").toLong * Constants.u

  private def base(data: AllData): CapacityBase = {
    val nest = data.nestAttributes
    CapacityBase(
      data.basicResources.sugar.maxAmount - storageCapacity(nest, "sugar"),
      data.basicResources.tunnelingSpace.maxAmount - storageCapacity(nest, "tunnelingSpace"),
      Some(nest.maxAnts - housing.contribution(data) - additionalPopulation(nest)),
      Some(data.basicResources.resin.maxAmount - storageCapacity(nest, "resin")),
      Some(nest.maxEggs - queenBrood(nest, queenBroodPerLevel))
    )
  }

  def savedCapacityBase(data: AllData): Option[CapacityBase] = {
    val nest = data.nestAttributes
    val effective = base(data)
    val legacy = CapacityBase(
      data.basicResources.sugar.maxAmount - contribution(legacySugar, paidStorageLevels(data)),
      data.basicResources.tunnelingSpace.maxAmount - contribution(legacySpace, nestLevels(data)),
      Some(nest.maxAnts - legacyHousing.contribution(data)),
      Some(data.basicResources.resin.maxAmount),
      Some(nest.maxEggs - queenBrood(nest, Constants.QueenChamberBonusMaxEggs))
    )
    Option.when(effective != legacy)(effective)
  }

  private[game] def restoreCapacity(
      data: AllData,
      saved: Option[CapacityBase],
      sugarPerLevel: Long = storage,
      spacePerLevel: Long = space,
      housingPerLevel: Housing = housing
  ): AllData = {
    val nest = data.nestAttributes
    val resources = data.basicResources
    val sugarBase = saved.fold(
      resources.sugar.maxAmount - contribution(legacySugar, paidStorageLevels(data))
    )(_.sugar)
    val spaceBase = saved.fold(
      resources.tunnelingSpace.maxAmount - contribution(legacySpace, nestLevels(data))
    )(_.tunnelingSpace)
    val sugarExtra = sum(nest)(kind =>
      if (kind == ChamberType.FoodStorage) 0L else ChamberPricing.capacityBonus(kind, "sugar")
    )
    val spaceExtra = sum(nest)(kind =>
      if (kind == ChamberType.Nest) 0L else ChamberPricing.capacityBonus(kind, "tunnelingSpace")
    )
    val populationBase =
      saved.flatMap(_.population).getOrElse(nest.maxAnts - legacyHousing.contribution(data))
    val eggBase = saved
      .flatMap(_.eggs)
      .getOrElse(nest.maxEggs - queenBrood(nest, Constants.QueenChamberBonusMaxEggs))
    val resinBase = saved.flatMap(_.resin).getOrElse(resources.resin.maxAmount)
    data.copy(
      basicResources = resources.copy(
        sugar = resources.sugar.copy(maxAmount =
          total(total(sugarBase, sugarPerLevel, paidStorageLevels(data)), sugarExtra, 1)
        ),
        tunnelingSpace = resources.tunnelingSpace.copy(maxAmount =
          total(total(spaceBase, spacePerLevel, nestLevels(data)), spaceExtra, 1)
        ),
        resin =
          resources.resin.copy(maxAmount = total(resinBase, storageCapacity(nest, "resin"), 1))
      ),
      nestAttributes = nest.copy(
        maxAnts = total(
          total(populationBase, housingPerLevel.contribution(data), 1),
          additionalPopulation(nest),
          1
        ),
        maxEggs = total(eggBase, queenBrood(nest, queenBroodPerLevel), 1)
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

  def reconcileProteinCapacity(data: AllData): AllData =
    if (!data.upgrades(ProteinStorage).unlocked) data
    else
      data
        .modify(_.basicResources.protein.maxAmount)
        .setTo(
          total(
            BasicResources.initial.protein.maxAmount,
            storageCapacity(data.nestAttributes, "protein"),
            1
          )
        )

  private def addLevel(
      chambers: pt.rcmartins.antidle.model.AllChamberData,
      chamberType: ChamberType
  ) =
    chamberType match {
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
    RepleteProgression.reconcile(
      reconcileProteinCapacity(restoreCapacity(withLevel, Some(base(data))))
    )
  }

}
