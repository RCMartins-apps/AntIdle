package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.model.ActionCost
import pt.rcmartins.antidle.model.Chamber.ChamberType
import zio.json._

/** Chamber build prices in fixed-point units. Level zero is the first purchase. */
object ChamberPricing {
  @jsonNoExtraFields
  case class LinearCap(base: Long, perLevel: Long)

  object LinearCap {
    implicit val codec: JsonCodec[LinearCap] = DeriveJsonCodec.gen[LinearCap]
  }

  @jsonNoExtraFields
  case class Price(
      base: Long,
      multiplier: Double = 1.0,
      perLevel: Long = 0L,
      cap: Option[LinearCap] = None
  ) {
    def at(level: Int): Long = {
      val n = Math.max(0, level).toLong
      val scaled = (base * Math.pow(multiplier, Math.min(n, 100L).toDouble)).toLong
      val raw = BigInt(scaled) + BigInt(perLevel) * n
      val limit =
        cap.map(c => BigInt(c.base) + BigInt(c.perLevel) * n).getOrElse(BigInt(Long.MaxValue))
      raw.min(limit).min(BigInt(Long.MaxValue)).toLong
    }

  }

  object Price {
    implicit val codec: JsonCodec[Price] = DeriveJsonCodec.gen[Price]
  }

  private val chambers =
    Set("Nest", "Queen", "FoodStorage", "Nursery", "Aphid", "Replete", "RoyalNursery", "Waste")

  private val builtInKinds = List(
    ChamberType.Nest,
    ChamberType.Queen,
    ChamberType.FoodStorage,
    ChamberType.Nursery,
    ChamberType.Aphid,
    ChamberType.Replete,
    ChamberType.RoyalNursery,
    ChamberType.Waste
  )

  def requirementKind(id: String): Option[ChamberType] =
    builtInKinds.find(_.toString == id).orElse(customKinds.find(_.id == id))

  // Read identities without loading chamber gates, which themselves resolve upgrade IDs.
  private lazy val embeddedChamberTitles = catalogTitles(UpgradeOverrides.chambersJson)

  private[antidle] def catalogTitles(json: String): Map[String, String] =
    json
      .fromJson[Map[String, Definition]]
      .fold(
        error => throw new IllegalArgumentException(error),
        _.map { case (id, d) =>
          id -> d.title.orElse(builtInKinds.find(_.toString == id).map(_.name)).getOrElse(id)
        }
      )

  private[balance] def requirementTitles: Map[String, String] =
    scenarioDefinitions.fold(embeddedChamberTitles)(_.map { case (id, d) =>
      id -> d.title.getOrElse(embeddedChamberTitles.getOrElse(id, id))
    })

  private val resources = Set("sugar", "protein", "water", "tunnelingSpace", "knowledge", "resin")
  private val MaxBase = 9007199254740991L
  private val MaxSlots = 1000

  case class BonusField(
      kind: String,
      targetKey: String,
      target: String,
      valueKey: String,
      label: String,
      scale: Long,
      max: Long
  )

  object BonusField {
    implicit val encoder: JsonEncoder[BonusField] = DeriveJsonEncoder.gen[BonusField]
  }

  private def storage(resource: String, label: String): BonusField =
    BonusField("storageCapacity", "resource", resource, "amount", label, u, MaxBase)

  private def slots(slot: String, label: String): BonusField =
    BonusField("slotCapacity", "slot", slot, "count", label, 1L, MaxSlots.toLong)

  val bonusFields: List[BonusField] = List(
    storage("sugar", "Sugar storage"),
    storage("protein", "Protein storage (with research)"),
    storage("water", "Water storage"),
    storage("resin", "Resin storage"),
    storage("tunnelingSpace", "Tunneling Space storage"),
    storage("refuse", "Waste capacity (with waste unlocked)"),
    slots("population", "Colony places"),
    slots("brood", "Brood places"),
    slots("broodNurse", "Brood Nurse jobs"),
    slots("carcass", "Carcass slots"),
    slots("aphid", "Aphid places"),
    slots("aphidShelters", "Extra places with Aphid Shelters"),
    slots("replete", "Replete places"),
    slots("royalBrood", "Royal brood slots"),
    BonusField("layingSpeedPercent", "", "", "percent", "Laying speed (%)", 1L, 1000L),
    BonusField(
      "productionPercent",
      "source",
      "sugarCollectors",
      "percent",
      "Sugar Collector output (%)",
      1L,
      1000L
    ),
    BonusField(
      "productionPercent",
      "source",
      "scrapsGatherers",
      "percent",
      "Scraps Gatherer output (%)",
      1L,
      1000L
    ),
    BonusField(
      "productionPercent",
      "source",
      "aphidTenders",
      "percent",
      "Aphid Tender output (%)",
      1L,
      1000L
    ),
    BonusField(
      "productionPercent",
      "source",
      "dewGatherers",
      "percent",
      "Dew Gatherer output (%)",
      1L,
      1000L
    )
  )

  private def bonusValue(bonus: UpgradeBonus): Option[(String, String, Long)] = bonus match {
    case UpgradeBonus.StorageCapacity(resource, amount) =>
      Some(("storageCapacity", resource, amount))
    case UpgradeBonus.SlotCapacity(slot, count) => Some(("slotCapacity", slot, count.toLong))
    case UpgradeBonus.LayingSpeedPercent(percent) =>
      Some(("layingSpeedPercent", "", percent.toLong))
    case UpgradeBonus.ProductionPercent(source, percent) =>
      Some(("productionPercent", source, percent.toLong))
    case _: UpgradeBonus.ScoutDurationReduction | _: UpgradeBonus.TrailEfficiency |
        _: UpgradeBonus.LayingTimeReduction | _: UpgradeBonus.BroodNurseCare =>
      None
  }

  @jsonNoExtraFields
  case class Definition(
      costs: Map[String, Price],
      bonuses: List[UpgradeBonus] = Nil,
      title: Option[String] = None,
      order: Int = 0,
      requires: Option[String] = None
  )

  object Definition {
    implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition]
  }

  private[balance] def load(json: String): Either[String, Map[String, Definition]] =
    checked(json).left.map(_.error)

  def checked(json: String): Either[CatalogProblem, Map[String, Definition]] =
    json.fromJson[Map[String, Definition]].left.map(CatalogProblem(_)).flatMap { catalog =>
      if (!chambers.subsetOf(catalog.keySet))
        Left(CatalogProblem("Expected every known chamber ID"))
      else {
        val invalid = catalog.toList
          .sortBy(_._1)
          .iterator
          .flatMap { case (chamber, definition) =>
            val bonuses = definition.bonuses.flatMap(bonusValue)
            val targets = bonuses.map { case (kind, target, _) => (kind, target) }
            val invalidBonus =
              bonuses.size != definition.bonuses.size || targets.distinct.size != bonuses.size ||
                bonuses.exists { case (kind, target, value) =>
                  !bonusFields.exists(field =>
                    field.kind == kind && field.target == target && value >= 0L && value <= field.max
                  )
                }
            val custom = !chambers(chamber)
            if (
              custom && (!chamber.matches("custom-[a-z0-9]+(-[a-z0-9]+)*") || chamber.length > 72 ||
                !definition.title
                  .exists(t => t.trim.nonEmpty && t.length <= 64) || definition.order < 0 ||
                !definition.costs.values.exists(_.base > 0) || bonuses.isEmpty ||
                definition.requires.exists(id => !UpgradeBalance.orderedIds.exists(_.name == id)))
            )
              Iterator(
                CatalogProblem(
                  s"$chamber needs a stable ID, name, valid research gate, positive opening price and bonus."
                )
              )
            else if (invalidBonus)
              Iterator(
                CatalogProblem(
                  s"Invalid or repeated bonus for $chamber",
                  List(CatalogLocation(chamber, "bonuses"))
                )
              )
            else
              definition.costs.toList.sortBy(_._1).iterator.flatMap { case (resource, price) =>
                val invalid = List(
                  Option.when(!resources(resource))(""),
                  Option.when(!validAmount(price.base))(".base"),
                  Option.when(!validAmount(price.perLevel))(".perLevel"),
                  Option
                    .when(!(price.multiplier >= 1.0 && price.multiplier <= 10.0))(".multiplier"),
                  Option.when(price.cap.exists(cap => !validAmount(cap.base)))(".cap.base"),
                  Option.when(price.cap.exists(cap => !validAmount(cap.perLevel)))(".cap.perLevel"),
                ).flatten
                Option.when(invalid.nonEmpty)(
                  CatalogProblem(
                    s"Invalid price for $chamber.$resource",
                    invalid.map(suffix => CatalogLocation(chamber, s"costs.$resource$suffix"))
                  )
                )
              }
          }
          .nextOption()
        invalid.toLeft(catalog)
      }
    }

  private def validAmount(value: Long): Boolean = value >= 0L && value <= MaxBase

  def validate(json: String): Either[String, Unit] = load(json).map(_ => ())

  private lazy val embedded = load(UpgradeOverrides.chambersJson)
    .fold(
      error => throw new IllegalArgumentException(s"src/main/balance/chambers.json: $error"),
      identity
    )

  private var scenarioDefinitions: Option[Map[String, Definition]] = None

  private[balance] def prices: Map[String, Definition] = scenarioDefinitions.getOrElse(embedded)

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenarioDefinitions.isEmpty, "A chamber scenario catalog is already active")
    scenarioDefinitions = Some(
      load(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

  private[game] def withDraft[A](catalog: Map[String, Definition])(f: => A): A = {
    val previous = scenarioDefinitions
    scenarioDefinitions = Some(catalog)
    try f
    finally scenarioDefinitions = previous
  }

  def customTitle(id: String): String = prices.get(id).flatMap(_.title).getOrElse(id)
  def customKinds: List[ChamberType.Custom] = prices.keysIterator
    .filterNot(chambers)
    .toList
    .sortBy(id => (prices(id).order, id))
    .map(ChamberType.Custom(_))

  def available(
      kind: ChamberType.Custom,
      upgrades: pt.rcmartins.antidle.model.UpgradesData
  ): Boolean =
    prices
      .get(kind.id)
      .exists(
        _.requires.forall(id =>
          UpgradeBalance.orderedIds.exists(t => t.name == id && upgrades(t).unlocked)
        )
      )

  def cost(kind: ChamberType, level: Int): ActionCost = {
    val rules = prices(kind.toString).costs
    def forResource(id: String): Long = rules.get(id).fold(0L)(_.at(level))
    ActionCost(
      sugar = forResource("sugar"),
      protein = forResource("protein"),
      water = forResource("water"),
      tunnelingSpace = forResource("tunnelingSpace"),
      knowledge = forResource("knowledge"),
      resin = forResource("resin")
    )
  }

  def bonuses(kind: ChamberType): List[UpgradeBonus] =
    prices.get(kind.toString).toList.flatMap(_.bonuses)

  def capacityBonus(kind: ChamberType, resource: String): Long =
    bonuses(kind)
      .collectFirst { case UpgradeBonus.StorageCapacity(`resource`, amount) => amount }
      .getOrElse(0L)

  def slotsPerLevel(kind: ChamberType, slot: String): Int =
    bonuses(kind)
      .collectFirst { case UpgradeBonus.SlotCapacity(`slot`, count) => count }
      .getOrElse(0)

}
