package pt.rcmartins.antidle.game.balance

import zio.json._

object ColonyBase {
  final case class Resources(
      sugar: Long,
      tunnelingSpace: Long,
      protein: Long,
      water: Long,
      knowledge: Option[Long],
      resin: Long
  ) {
    private[ColonyBase] def amounts(defaultKnowledge: Long): List[Long] =
      List(sugar, tunnelingSpace, protein, water, knowledge.getOrElse(defaultKnowledge), resin)

  }

  object Resources {
    implicit val codec: JsonCodec[Resources] = DeriveJsonCodec.gen[Resources]
  }

  final case class Definition(
      startingStock: Resources,
      storage: Resources,
      broodPlaces: Int,
      colonyPlaces: Int
  )

  object Definition {
    implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition]
  }

  def checked(json: String): Either[String, Definition] =
    json.fromJson[Definition].flatMap { definition =>
      val stock = definition.startingStock.amounts(0L)
      val storage = definition.storage.amounts(Long.MaxValue)
      if (stock.exists(_ < 0L) || storage.exists(_ < 0L))
        Left("Starting stock and storage must be nonnegative")
      else if (stock.zip(storage).exists { case (amount, limit) => amount > limit })
        Left("Starting stock must fit in base storage")
      else if (definition.broodPlaces < 0 || definition.colonyPlaces < 0)
        Left("Base slot counts must be nonnegative")
      else Right(definition)
    }

  private lazy val embedded: Definition = checked(UpgradeOverrides.colonyBaseJson).fold(
    error => throw new IllegalArgumentException(s"src/main/balance/colony-base.json: $error"),
    identity
  )

  private var scenario: Option[Definition] = None

  def current: Definition = scenario.getOrElse(embedded)

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "A colony base scenario catalog is already active")
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
