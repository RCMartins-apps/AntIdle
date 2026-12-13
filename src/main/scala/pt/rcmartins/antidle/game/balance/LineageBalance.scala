package pt.rcmartins.antidle.game.balance

import zio.json._

object LineageBalance {
  val ids = List("shared-paths", "beyond-woodland", "satellite-nests", "founding-provisions")
  @jsonNoExtraFields case class Founding(reward: Long)
  object Founding { implicit val codec: JsonCodec[Founding] = DeriveJsonCodec.gen[Founding] }
  @jsonNoExtraFields case class Rule(
      cost: Long,
      minimumFoundings: Int,
      requires: Option[String] = None,
      title: Option[String] = None,
      resource: Option[String] = None,
      amount: Option[Long] = None
  )

  object Rule { implicit val codec: JsonCodec[Rule] = DeriveJsonCodec.gen[Rule] }
  @jsonNoExtraFields case class Definition(founding: Founding, understandings: Map[String, Rule]) {
    lazy val ids =
      LineageBalance.ids ++ understandings.keys.filterNot(LineageBalance.ids.contains).toList.sorted

    lazy val order: List[String] = ids.foldLeft(List.empty[String]) { (sorted, _) =>
      sorted ++ ids
        .filterNot(sorted.contains)
        .filter(id => understandings(id).requires.forall(sorted.contains))
    }

  }

  object Definition { implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition] }
  def checked(json: String): Either[String, Definition] = json.fromJson[Definition].flatMap { d =>
    val rules = d.understandings.values
    if (
      !ids.forall(d.understandings.contains) || rules.size > 100 || rules
        .exists(_.requires.exists(id => !d.understandings.contains(id)))
    ) Left("Keep all four Understandings and choose an existing prerequisite.")
    else if (
      d.understandings.exists { case (id, r) =>
        if (ids.contains(id)) r.title.nonEmpty || r.resource.nonEmpty || r.amount.nonEmpty
        else
          !id.matches("custom-[a-z0-9]+(-[a-z0-9]+)*") || id.length > 72 ||
            !r.title.exists(t => t.trim.nonEmpty && t.length <= 64) ||
            !r.resource
              .exists(Set("sugar", "protein", "water", "resin", "knowledge", "tunnelingSpace")) ||
            !r.amount.exists(n => n > 0 && n <= 1000000)
      }
    )
      Left(
        "Custom Understandings need a unique custom ID, name, starting resource and 1–1000000 units."
      )
    else if (d.order.size != d.ids.size) Left("Circular Understanding prerequisite.")
    else if (
      d.founding.reward < 1 || d.founding.reward > 1000000 || rules.exists(r =>
        r.cost < 1 || r.cost > 1000000 || r.minimumFoundings < 1 || r.minimumFoundings > 1000000
      )
    ) Left("DNA and founding values must be between 1 and 1000000.")
    else Right(d)
  }

  private def read(json: String) =
    checked(json).fold(e => throw new IllegalArgumentException(e), identity)

  private lazy val embedded = read(UpgradeOverrides.lineageJson)
  private var scenario: Option[Definition] = None
  def current: Definition = scenario.getOrElse(embedded)
  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty); scenario = Some(read(json))
  }

  private[antidle] def withDraft[A](json: String)(run: => A): A = {
    useScenarioCatalog(json);
    try run
    finally scenario = None
  }

}
