package pt.rcmartins.antidle.game.balance

import zio.json._
import pt.rcmartins.antidle.game.Constants.{u, TicksPerSecond}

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

  @jsonNoExtraFields
  final case class Jobs(
      sugarPerSecond: Long = 4000L,
      sugarPenaltyPerSecond: Long = 50L,
      waterPerSecond: Long = 1500L,
      aphidSugarPerSecond: Long = 8000L,
      aphidProteinPerSecond: Long = 100L,
      aphidsPerTender: Int = 10
  )

  object Jobs {
    implicit val codec: JsonCodec[Jobs] = DeriveJsonCodec.gen[Jobs]
  }

  final case class Tier(id: String, target: Long, sugarPercent: Int)
  object Tier { implicit val codec: JsonCodec[Tier] = DeriveJsonCodec.gen[Tier] }
  lazy val defaults: Map[String, List[Tier]] =
    pt.rcmartins.antidle.game.ColonyMilestones.stock.map { goal =>
      goal.id -> goal.targets.zipWithIndex.map { case (n, i) =>
        Tier(s"${goal.id}-${i + 1}", if (goal.resource) n / u else n, 1)
      }
    }.toMap

  @jsonNoExtraFields
  final case class Definition(
      startingStock: Resources,
      storage: Resources,
      broodPlaces: Int,
      colonyPlaces: Int,
      jobs: Jobs = Jobs(),
      earlyLayingTicks: Long = 5L * TicksPerSecond,
      standardLayingTicks: Long = 20L * TicksPerSecond,
      milestones: Map[String, List[Tier]] = defaults
  ) {
    lazy val goals = pt.rcmartins.antidle.game.ColonyMilestones.configure(this)
    lazy val standardRewards = milestones.forall { case (id, tiers) =>
      tiers.size == defaults(id).size && tiers.forall(_.sugarPercent == 1)
    }

    lazy val rewardRatios = milestones.map { case (id, tiers) =>
      id -> tiers.scanLeft(BigInt(1) -> BigInt(1)) { case ((n, d), t) =>
        (n * (100 + t.sugarPercent), d * 100)
      }
    }

  }

  object Definition {
    implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition]
  }

  def checked(json: String): Either[String, Definition] =
    json.fromJson[Definition].flatMap { definition =>
      val stock = definition.startingStock.amounts(0L)
      val storage = definition.storage.amounts(Long.MaxValue)
      val jobs = definition.jobs
      val rates = List(
        jobs.sugarPerSecond,
        jobs.sugarPenaltyPerSecond,
        jobs.waterPerSecond,
        jobs.aphidSugarPerSecond,
        jobs.aphidProteinPerSecond
      )
      if (
        List(definition.earlyLayingTicks, definition.standardLayingTicks)
          .exists(t => t < 1 || t > 3600L * TicksPerSecond)
      )
        Left("Laying intervals must be between one tick and one hour.")
      else if (
        definition.milestones.keySet != defaults.keySet || definition.milestones.exists {
          case (id, tiers) =>
            !tiers.map(_.id).startsWith(defaults(id).map(_.id)) ||
              tiers.size > 32 || tiers.map(_.id).distinct.size != tiers.size ||
              tiers
                .drop(defaults(id).size)
                .exists(t => !t.id.matches(s"$id-custom-[a-z0-9-]{1,48}")) || tiers
                .map(_.target) != tiers.map(_.target).sorted.distinct ||
              tiers.exists(t =>
                t.target < 1 || t.target > Int.MaxValue || t.sugarPercent < 0 || t.sugarPercent > 10
              )
        }
      )
        Left(
          "Keep shipped tiers, up to 32 unique tiers per metric, strictly increasing positive targets and sugar rewards from 0 to 10%."
        )
      else if (rates.exists(rate => rate < 0L || rate > 1000L * u))
        Left("Job rates must be between 0 and 1000 resources per second")
      else if (rates.exists(_ % TicksPerSecond != 0L))
        Left("Job rates must use increments of 0.0005 resources per second")
      else if (jobs.aphidsPerTender <= 0)
        Left("Aphids per tender must be positive")
      else if (stock.exists(_ < 0L) || storage.exists(_ < 0L))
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

  private[game] def withDraft[A](draft: Definition)(run: => A): A = {
    val previous = scenario
    scenario = Some(draft)
    try run
    finally scenario = previous
  }

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "A colony base scenario catalog is already active")
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
