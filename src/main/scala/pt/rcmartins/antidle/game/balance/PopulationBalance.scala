package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.Constants.{u, TicksPerSecond}
import zio.json._

object PopulationBalance {
  @jsonNoExtraFields
  case class Royal(
      nurses: Long = 5L,
      egg: Long = 1500L,
      larva: Long = 12000L,
      pupa: Long = 1500L,
      startSugar: Long = 5000000L,
      startProtein: Long = 500000L,
      startWater: Long = 200000L,
      eggSugar: Long = 0L,
      eggProtein: Long = 0L,
      eggWater: Long = 20L,
      larvaSugar: Long = 1000L,
      larvaProtein: Long = 100L,
      larvaWater: Long = 20L,
      pupaSugar: Long = 0L,
      pupaProtein: Long = 0L,
      pupaWater: Long = 20L
  ) {
    def valid: Boolean = nurses >= 1 && nurses <= 100 && List(egg, larva, pupa).forall(x =>
      x >= 1 && x <= 86400L * TicksPerSecond
    ) &&
      List(
        startSugar,
        startProtein,
        startWater,
        eggSugar,
        eggProtein,
        eggWater,
        larvaSugar,
        larvaProtein,
        larvaWater,
        pupaSugar,
        pupaProtein,
        pupaWater
      ).forall(x => x >= 0 && x <= 10000L * u)

  }

  object Royal { implicit val codec: JsonCodec[Royal] = DeriveJsonCodec.gen[Royal] }
  def royal: Royal = adult("daughter-queen").royal.getOrElse(Royal())

  @jsonNoExtraFields
  case class Promotion(sugar: Long = 100L * u, protein: Long = 5L * u, water: Long = 100L * u) {
    def valid: Boolean =
      water > 0 && List(sugar, protein, water).forall(v => v >= 0 && v <= 10000L * u)

  }

  object Promotion { implicit val codec: JsonCodec[Promotion] = DeriveJsonCodec.gen[Promotion] }
  def promotion: Promotion = adult("replete").promotion.getOrElse(Promotion())

  @jsonNoExtraFields
  case class CustomWorker(
      name: String,
      unlockUpgrade: String,
      eggSugar: Long,
      eggProtein: Long,
      canNurse: Boolean,
      icon: String = "worker"
  ) {
    def valid: Boolean =
      name.trim.nonEmpty && name.length <= 60 &&
        unlockUpgrade.matches("[A-Za-z0-9][A-Za-z0-9-]{0,71}") &&
        List(eggSugar, eggProtein).forall(amount => amount >= 0L && amount <= 10000L * u) &&
        canNurse && Set("worker", "scout", "egg").contains(icon)

  }

  object CustomWorker {
    implicit val codec: JsonCodec[CustomWorker] = DeriveJsonCodec.gen[CustomWorker]
  }

  @jsonNoExtraFields
  case class Caste(
      adultSugarPerSecond: Long,
      eggCare: Option[Long] = None,
      larvaCare: Option[Long] = None,
      pupaCare: Option[Long] = None,
      larvalSugar: Option[Long] = None,
      larvalProtein: Option[Long] = None,
      minLifeMinutes: Option[Int] = None,
      maxLifeMinutes: Option[Int] = None,
      royal: Option[Royal] = None,
      promotion: Option[Promotion] = None,
      customWorker: Option[CustomWorker] = None
  ) {
    def development: Development =
      Development(eggCare.get, larvaCare.get, pupaCare.get, larvalSugar.get, larvalProtein.get)

    def upkeepPerTick: Long = adultSugarPerSecond / TicksPerSecond
  }

  object Caste {
    implicit val codec: JsonCodec[Caste] = DeriveJsonCodec.gen[Caste]
  }

  case class Development(egg: Long, larva: Long, pupa: Long, sugar: Long, protein: Long)

  object Development {
    implicit val codec: JsonCodec[Development] = DeriveJsonCodec.gen[Development]
  }

  val ids: List[String] = List("small", "worker", "scout", "replete", "daughter-queen")
  val recovery: Development = Development(125000L, 500000L, 125000L, 0L, 0L)

  def legacyDevelopment(kind: String): Development = kind match {
    case "small" | "emergency-small" => recovery
    case "scout"                     => Development(750000L, 3000000L, 750000L, 20L * u, 2L * u)
    case _                           => Development(1000000L, 4000000L, 1000000L, 20L * u, 2L * u)
  }

  def checked(json: String): Either[String, Map[String, Caste]] =
    json.fromJson[Map[String, Caste]].flatMap { catalog =>
      if (!ids.forall(catalog.contains))
        Left("Population settings must contain all shipped castes.")
      else
        catalog.keys.toList.sorted.iterator
          .flatMap { id =>
            val caste = catalog(id)
            val care = List(caste.eggCare, caste.larvaCare, caste.pupaCare)
            val food = List(caste.larvalSugar, caste.larvalProtein)
            val custom = !ids.contains(id)
            val develops = custom || ids.take(3).contains(id)
            val validDevelopment =
              if (develops)
                care.forall(
                  _.exists(amount => amount >= u && amount <= 3600L * TicksPerSecond * u)
                ) &&
                  food.forall(_.exists(amount => amount >= 0L && amount <= 10000L * u)) &&
                  (id != "small" || food.forall(_.contains(0L)))
              else care.forall(_.isEmpty) && food.forall(_.isEmpty)
            val validLife = (caste.minLifeMinutes, caste.maxLifeMinutes) match {
              case (Some(min), Some(max)) =>
                id != "daughter-queen" && min >= 1 && max >= min && max <= 600
              case (None, None) => id == "daughter-queen"
              case _            => false
            }
            if (
              custom && (!id.matches("custom-[a-z0-9]+(-[a-z0-9]+)*") || id.length > 72 ||
                !caste.customWorker.exists(_.valid))
            )
              Some(s"$id: Invalid custom worker ID, name, egg cost, unlock or nursing eligibility.")
            else if (!custom && caste.customWorker.nonEmpty)
              Some(s"$id: Shipped castes cannot be replaced with a custom worker.")
            else if (caste.promotion.exists(r => id != "replete" || !r.valid))
              Some(s"$id: Invalid promotion costs or water capacity.")
            else
              Option.when(
                caste.royal.exists(r =>
                  id != "daughter-queen" || !r.valid
                ) || !validDevelopment || !validLife || caste.adultSugarPerSecond < 0L ||
                  caste.adultSugarPerSecond > 100L * u || caste.adultSugarPerSecond % TicksPerSecond != 0L
              )(
                s"$id: Invalid care, feeding, upkeep or lifespan settings."
              )
          }
          .nextOption()
          .toLeft(catalog)
    }

  private lazy val embedded = checked(UpgradeOverrides.populationJson).fold(
    error => throw new IllegalArgumentException(s"src/main/balance/population.json: $error"),
    identity
  )

  private var scenario: Option[Map[String, Caste]] = None

  def current: Map[String, Caste] = scenario.getOrElse(embedded)

  def development(kind: String): Development =
    if (kind == "emergency-small") recovery
    else current.getOrElse(kind, current("worker")).development

  def adult(kind: String): Caste =
    current(if (kind == "emergency-small") "small" else kind)

  private[game] def withScenario[A](json: String)(run: => A): A = {
    useScenarioCatalog(json)
    try run
    finally scenario = None
  }

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "A population scenario catalog is already active")
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
