package pt.rcmartins.antidle.game.balance

import zio.json._

object LineageBalance {
  val ids = List("shared-paths", "beyond-woodland", "satellite-nests", "founding-provisions")
  @jsonNoExtraFields case class Founding(reward: Long)
  object Founding { implicit val codec: JsonCodec[Founding] = DeriveJsonCodec.gen[Founding] }
  @jsonNoExtraFields case class Rule(
      cost: Long,
      minimumFoundings: Int,
      requires: Option[String] = None
  )

  object Rule { implicit val codec: JsonCodec[Rule] = DeriveJsonCodec.gen[Rule] }
  @jsonNoExtraFields case class Definition(founding: Founding, understandings: Map[String, Rule]) {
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
      d.understandings.keySet != ids.toSet || rules
        .exists(_.requires.exists(id => !ids.contains(id)))
    ) Left("Keep all four Understandings and choose an existing prerequisite.")
    else if (d.order.size != ids.size) Left("Circular Understanding prerequisite.")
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

  private[game] def withDraft[A](json: String)(run: => A): A = {
    useScenarioCatalog(json);
    try run
    finally scenario = None
  }

}
