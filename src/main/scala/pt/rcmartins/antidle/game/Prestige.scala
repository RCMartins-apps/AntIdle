package pt.rcmartins.antidle.game

import pt.rcmartins.antidle.model._
import pt.rcmartins.antidle.game.Constants._

object Prestige {
  def sugar(amount: Long, lineage: Lineage): Long =
    (BigInt(amount) * (100L + Math.max(0, lineage.foundings).toLong * 10L) / 100L)
      .min(BigInt(Long.MaxValue))
      .toLong

  case class Understanding(
      id: String,
      title: String,
      effect: String,
      owned: Lineage => Boolean,
      grant: Lineage => Lineage,
  ) {
    private def rule = balance.LineageBalance.current.understandings(id)
    def cost: Long = rule.cost
    def minimumFoundings: Int = rule.minimumFoundings
    def prerequisite(lineage: Lineage): Boolean =
      rule.requires.forall(id => byId(id).owned(lineage))

    def available(lineage: Lineage): Boolean =
      lineage.foundings >= minimumFoundings && prerequisite(lineage)

    def learn(lineage: Lineage): Lineage = grant(lineage).copy(dna = lineage.dna - cost)
  }

  val SharedPaths = Understanding(
    "shared-paths",
    "Shared Paths",
    "Assign workers and scout guides to collect continuously from safe routes.",
    _.sharedPaths,
    _.copy(sharedPaths = true)
  )

  val BeyondWoodland = Understanding(
    "beyond-woodland",
    "Beyond the Woodland",
    "Opens 3 handcrafted second-ring sites after the 6 nearby hexes. Discover Aphid Shelters, Trail Logistics and Coordinated Expeditions.",
    _.beyondWoodland,
    _.copy(beyondWoodland = true),
  )

  val SatelliteNests = Understanding(
    "satellite-nests",
    "Satellite Nests",
    s"${OutpostProgression.name}: half the sugar and Knowledge to establish. Choose Seed Station (+50% protein, +25% water use) or Scout Station (40% shorter searches with 2–3 scouts, 5 water per search).",
    _.satelliteNests,
    _.copy(satelliteNests = true),
  )

  val ProvisionSugar: Long = 3L * BroodProgression.eggCost(AntsData.initial)
  val FoundingProvisions = Understanding(
    "founding-provisions",
    "Founding Provisions",
    s"+${ProvisionSugar / u} starting sugar (three small-worker eggs).",
    _.foundingProvisions,
    _.copy(foundingProvisions = true),
  )

  private val shipped =
    List(SharedPaths, BeyondWoodland, SatelliteNests, FoundingProvisions).map(u => u.id -> u).toMap

  private def byId(id: String): Understanding = shipped.getOrElse(
    id, {
      val rule = balance.LineageBalance.current.understandings(id)
      val label =
        if (rule.resource.contains("tunnelingSpace")) "tunneling space"
        else rule.resource.getOrElse("")
      Understanding(
        id,
        rule.title.get,
        rule.passive.fold(
          s"+${rule.amount.getOrElse(0L)} starting $label each founding (up to capacity)."
        )(_.description),
        _.learnedIds.contains(id),
        l => l.copy(learnedIds = l.learnedIds + id)
      )
    }
  )

  def understandings: List[Understanding] = balance.LineageBalance.current.order.map(byId)

  def startingResources(lineage: Lineage): BasicResources = {
    val initial = BasicResources.initial
    val bonus = if (lineage.foundingProvisions) ProvisionSugar else 0L
    val stock = pt.rcmartins.antidle.game.balance.ColonyBase.current.startingStock
    val base = initial.copy(
      sugar = (initial.sugar + stock.sugar) + bonus,
      tunnelingSpace = initial.tunnelingSpace + stock.tunnelingSpace,
      protein = initial.protein + stock.protein,
      water = initial.water + stock.water,
      knowledge = initial.knowledge + stock.knowledge.getOrElse(0L),
      resin = initial.resin + stock.resin
    )
    lineage.learnedIds.foldLeft(base) { (r, id) =>
      balance.LineageBalance.current.understandings
        .get(id)
        .flatMap(rule => rule.resource.zip(rule.amount)) match {
        case Some(("protein", n))        => r.copy(protein = r.protein + n * u)
        case Some(("sugar", n))          => r.copy(sugar = r.sugar + n * u)
        case Some(("resin", n))          => r.copy(resin = r.resin + n * u)
        case Some(("water", n))          => r.copy(water = r.water + n * u)
        case Some(("knowledge", n))      => r.copy(knowledge = r.knowledge + n * u)
        case Some(("tunnelingSpace", n)) => r.copy(tunnelingSpace = r.tunnelingSpace + n * u)
        case _                           => r
      }
    }
  }

  def projectedPrerequisites(lineage: Lineage, selected: Set[String]): Lineage =
    understandings.filter(u => selected(u.id)).foldLeft(lineage) { (current, understanding) =>
      if (understanding.available(current)) understanding.grant(current) else current
    }

  def DnaReward: Long = balance.LineageBalance.current.founding.reward
  def sugarBonus(lineage: Lineage): Long = Math.max(0, lineage.foundings).toLong * 10L
  def foundingBlocker(data: AllData): Option[String] = {
    val ants = data.ants
    if (ants.daughterQueens < u)
      Some(
        if (ants.royalBrood.nonEmpty) "Daughter queen still developing."
        else "Raise a daughter queen first."
      )
    else if (ants.lineage.foundings == Int.MaxValue)
      Some("The lineage has reached its generation limit.")
    else if (ants.lineage.dna > Long.MaxValue - DnaReward)
      Some("Spend DNA before founding to make room for the reward.")
    else None
  }

  def canFound(data: AllData): Boolean = foundingBlocker(data).isEmpty

  def reviewBlocker(data: AllData, selected: Seq[String], drySeason: Boolean): Option[String] =
    foundingBlocker(data).orElse(
      if (drySeason && !DrySeasonChallenge.canEnter(data.ants.lineage))
        Some("Dry Season is unavailable for this founding. Clear the challenge choice to continue.")
      else
        Option.when(plan(data, selected, drySeason).isEmpty)(
          "The selected Understandings are unavailable or cost more DNA than you have. Review your selections."
        )
    )

  def plan(data: AllData, selected: Seq[String], drySeason: Boolean = false): Option[Lineage] = {
    val old = data.ants.lineage
    if (
      (drySeason && !DrySeasonChallenge.canEnter(
        old
      )) || old.foundings == Int.MaxValue || old.dna > Long.MaxValue - DnaReward ||
        selected.distinct.size != selected.size || selected
          .exists(id => !understandings.exists(_.id == id))
    ) None
    else
      understandings
        .filter(u => selected.contains(u.id))
        .foldLeft(
          Option(
            old.copy(
              foundings = old.foundings + 1,
              dna = old.dna + DnaReward,
              drySeasonActive = drySeason,
              drySeasonCompleted = old.drySeasonCompleted || DrySeasonChallenge.earnsReward(data)
            )
          )
        ) { case (current, understanding) =>
          current
            .filter(l =>
              !understanding.owned(l) && understanding.available(l) && l.dna >= understanding.cost
            )
            .map(understanding.learn)
        }
  }

  def purchase(data: AllData, id: String): AllData = {
    val lineage = data.ants.lineage
    understandings
      .find(_.id == id)
      .filter(u => !u.owned(lineage) && u.available(lineage) && lineage.dna >= u.cost)
      .map(u => data.copy(ants = data.ants.copy(lineage = u.learn(lineage))))
      .getOrElse(data)
  }

  def found(data: AllData, selected: Seq[String] = Nil, drySeason: Boolean = false): AllData = {
    if (!canFound(data) || plan(data, selected, drySeason).isEmpty) data
    else {
      val lineage = plan(data, selected, drySeason).get
      AllData.initial
        .copy(
          world = data.world.copy(
            saveSeed = data.world.saveSeed + 1L,
            colonyStartTick = Some(data.currentTick)
          ),
          ants = AntsData.initial.copy(lineage = lineage),
          basicResources = startingResources(lineage),
          statistics = StatisticsData.newColony(data.statistics),
          exploration = ExplorationData.fresh,
        )
        .addEvent(
          EventLog.important(
            if (DrySeasonChallenge.earnsReward(data))
              "Dry Season completed! Future repletes hold more water."
            else if (drySeason) "A daughter queen founds a colony in the Dry Season."
            else "A daughter queen founds a new colony. Your lineage endures."
          )
        )
    }
  }

  def purchase(data: AllData): AllData = purchase(data, SharedPaths.id)
}
