package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.Constants.{u, TicksPerSecond}
import zio.json._

object PopulationBalance {
  @jsonNoExtraFields
  case class Caste(
      adultSugarPerSecond: Long,
      eggCare: Option[Long] = None,
      larvaCare: Option[Long] = None,
      pupaCare: Option[Long] = None,
      larvalSugar: Option[Long] = None,
      larvalProtein: Option[Long] = None,
      minLifeMinutes: Option[Int] = None,
      maxLifeMinutes: Option[Int] = None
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
      if (catalog.keySet != ids.toSet)
        Left("Population settings must contain exactly the existing castes.")
      else
        ids.iterator
          .flatMap { id =>
            val caste = catalog(id)
            val care = List(caste.eggCare, caste.larvaCare, caste.pupaCare)
            val food = List(caste.larvalSugar, caste.larvalProtein)
            val develops = ids.take(3).contains(id)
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
            Option.when(
              !validDevelopment || !validLife || caste.adultSugarPerSecond < 0L ||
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

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "A population scenario catalog is already active")
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
