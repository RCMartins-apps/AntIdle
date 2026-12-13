package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.{ExplorationMap, OutpostProgression}
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.model.{Lineage, NestAttributes}
import zio.json._

object ExplorationBalance {
  import pt.rcmartins.antidle.game.DiscoveryProgression
  @jsonNoExtraFields
  case class Gate(
      id: String,
      title: String,
      destination: String,
      trips: Int,
      effect: Option[String] = None
  )

  object Gate { implicit val codec: JsonCodec[Gate] = DeriveJsonCodec.gen[Gate] }
  def defaults: List[Gate] =
    DiscoveryProgression.stock.map(d => Gate(d.id, d.title, d.destination, d.trips))

  @jsonNoExtraFields
  case class Relocation(
      starter: Long = 10,
      batch: Long = 10,
      workers: Long = 5,
      scouts: Long = 1,
      sugar: Long = 10,
      seconds: Long = 30
  ) {
    def valid: Boolean = List(starter, batch).forall(v => v >= 1 && v <= 10000) &&
      workers >= 1 && workers <= 50 && scouts >= 1 && scouts <= 3 &&
      sugar >= 0 && sugar <= 10000 && seconds >= 1 && seconds <= 86400

  }

  object Relocation { implicit val codec: JsonCodec[Relocation] = DeriveJsonCodec.gen[Relocation] }

  @jsonNoExtraFields
  case class Trails(
      minWorkers: Int = 5,
      maxWorkers: Int = 50,
      step: Int = 5,
      workersPerGuide: Int = 10,
      efficiency: Int = 60,
      supplies: Int = 100
  )

  object Trails { implicit val codec: JsonCodec[Trails] = DeriveJsonCodec.gen[Trails] }

  @jsonNoExtraFields
  case class Scouts(
      revealSeconds: Int = 60,
      searchSeconds: Int = 180,
      sugarPerScout: Int = 10,
      minCrew: Int = 1,
      maxCrew: Int = 3
  )

  object Scouts {
    implicit val codec: JsonCodec[Scouts] = DeriveJsonCodec.gen[Scouts]
  }

  @jsonNoExtraFields
  case class Site(searchSeconds: Option[Int] = None, knowledge: Long)

  object Site {
    implicit val codec: JsonCodec[Site] = DeriveJsonCodec.gen[Site]
  }

  @jsonNoExtraFields
  case class Hex(
      id: String,
      q: Int,
      r: Int,
      routes: List[String],
      beyondWoodland: Boolean = false,
      discoveryPriority: Int = 1
  ) {
    def site: ExplorationMap.Site = ExplorationMap.Site(id, routes, q, r)
  }

  object Hex {
    implicit val codec: JsonCodec[Hex] = DeriveJsonCodec.gen[Hex]
  }

  @jsonNoExtraFields
  case class Route(
      deposit: Long,
      collectionSeconds: Int,
      cargo: Option[RouteCargo] = None,
      minimumWorkers: Option[Int] = None,
      minimumScouts: Option[Int] = None,
      sugarPerWorker: Option[Long] = None,
      requiredDiscovery: Option[String] = None
  )

  @jsonNoExtraFields
  case class RouteCargo(resource: String, amount: Long)

  object RouteCargo {
    implicit val codec: JsonCodec[RouteCargo] = DeriveJsonCodec.gen[RouteCargo]
  }

  private val cargoResources = Set("sugar", "protein", "water", "resin")

  private def routeProblem(route: Route, gates: List[Gate]): Option[String] =
    if (
      route.cargo.exists(cargo =>
        !cargoResources(cargo.resource) || cargo.amount < u || cargo.amount > MaxAmount
      )
    )
      Some("Cargo must specify a supported resource and a positive amount.")
    else if (route.minimumWorkers.exists(count => count < 5 || count > 50 || count % 5 != 0))
      Some("Minimum workers must be between 5 and 50 in steps of 5.")
    else if (route.minimumScouts.exists(count => count < 0 || count > 3))
      Some("Minimum scouts must be between 0 and 3.")
    else if (route.sugarPerWorker.exists(amount => amount < 0L || amount > MaxAmount / u))
      Some("Sugar supplies per worker are out of range.")
    else if (
      route.requiredDiscovery
        .exists(id => !gates.exists(_.id == id))
    )
      Some("Choose an existing discovery prerequisite.")
    else None

  object Route {
    implicit val codec: JsonCodec[Route] = DeriveJsonCodec.gen[Route]
  }

  @jsonNoExtraFields
  case class Definition(
      sites: Map[String, Site],
      routes: Map[String, Route],
      layout: List[Hex] = Nil,
      trails: Trails = Trails(),
      relocation: Relocation = Relocation(),
      scouts: Scouts = Scouts(),
      discoveries: List[Gate] = defaults,
      generation: Option[OuterRings.Settings] = None
  ) {
    lazy val discoveriesResolved: List[DiscoveryProgression.Discovery] = discoveries.map { g =>
      val description = DiscoveryProgression.stock
        .find(_.id == g.effect.getOrElse(g.id))
        .map(_.description)
        .getOrElse("")
      DiscoveryProgression.Discovery(g.id, g.title, g.destination, g.trips, description, g.effect)
    }

    lazy val hexes: List[Hex] = if (layout.isEmpty) ExplorationMap.stockLayout else layout

    // Preserve the original route ID on its primary hex for existing saves.
    private lazy val primary = ExplorationMap.stockLayout
      .flatMap(hex =>
        hex.routes.flatMap { route =>
          val holders = hexes.filter(_.routes.contains(route))
          holders
            .find(_.id == hex.id)
            .orElse(holders.headOption)
            .map(matchHex => route -> matchHex.id)
        }
      )
      .toMap

    lazy val mapSites: List[(Hex, ExplorationMap.Site)] = hexes.map { hex =>
      hex -> hex.site.copy(routes = hex.routes.map { route =>
        if (primary.get(route).contains(hex.id)) route else s"${hex.id}~$route"
      })
    }

    def siteForRoute(id: String): Option[ExplorationMap.Site] =
      mapSites.collectFirst { case (_, site) if site.routes.contains(id) => site }

    def depositFor(destination: String): Long =
      routes
        .get(pt.rcmartins.antidle.game.ExplorationDestination.templateId(destination))
        .fold(if (destination == "rival-food-cache") 1500L * u else 0L)(_.deposit)

  }

  object Definition {
    implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition]
  }

  val MaxSeconds = 86400
  val MaxAmount = 1000000000L * u

  def editableRoutes(site: ExplorationMap.Site): List[String] =
    site.routes.filterNot(_ == "rival-food-cache")

  def checked(json: String): Either[String, Definition] =
    json.fromJson[Definition].flatMap { definition =>
      val layout = definition.hexes
      val trail = definition.trails
      val stock = ExplorationMap.stockLayout
      val ids = layout.map(_.id)
      val coordinates = layout.map(hex => (hex.q, hex.r))
      val routes = layout.flatMap(_.routes)
      val stockRoutes = stock.flatMap(_.routes).toSet
      val rules = definition.scouts
      val gates = definition.discoveries
      val fixed = defaults.map(_.id).toSet
      if (gates.map(_.id).distinct.size != gates.size || !fixed.subsetOf(gates.map(_.id).toSet))
        Left("Keep all shipped discovery IDs and use unique custom IDs.")
      else if (
        gates.exists(g =>
          !g.id.matches("[a-z][a-z0-9-]{0,62}") || g.title.trim.isEmpty || g.title.length > 80 ||
            !ids.contains(g.destination) || g.trips < 1 || g.trips > 3
        )
      )
        Left("Discoveries need a stable ID, label, authored site and 1–3 searches.")
      else if (gates.exists(g => g.effect.exists(id => !fixed(id) || fixed(g.id))))
        Left("Only custom discoveries can grant an additional shipped unlock.")
      else if (rules.minCrew < 1 || rules.maxCrew > 3 || rules.minCrew > rules.maxCrew)
        Left("Scout crew must be between 1 and 3, with minimum no greater than maximum.")
      else if (!definition.relocation.valid)
        Left("Invalid aphid relocation count, crew, sugar or duration.")
      else if (
        trail.minWorkers < 1 || trail.maxWorkers > 50 || trail.minWorkers > trail.maxWorkers || trail.step < 1 || trail.step > 50 || (trail.maxWorkers - trail.minWorkers) % trail.step != 0
      )
        Left("Trail crews must stay within 1–50 workers and reach the maximum in whole steps.")
      else if (
        trail.workersPerGuide < 1 || trail.workersPerGuide > 50 || trail.efficiency < 1 || trail.efficiency > 100 || trail.supplies < 0 || trail.supplies > 200
      )
        Left("Choose 1–50 workers per guide, efficiency of 1–100% and supplies of 0–200%.")
      else if (rules.sugarPerScout < 0 || rules.sugarPerScout > MaxAmount / u)
        Left("Sugar per scout is outside the supported range.")
      else if (List(rules.revealSeconds, rules.searchSeconds).exists(n => n < 1 || n > MaxSeconds))
        Left(s"Scout times must be between 1 and $MaxSeconds seconds.")
      else if (
        ids.distinct.size != ids.size || ids
          .exists(id =>
            !id.matches("[a-z][a-z0-9-]{0,62}") || id == "surroundings" || id
              .startsWith("generated-")
          )
      )
        Left("Map hex IDs must be unique stable slugs.")
      else if (coordinates.distinct.size != coordinates.size || coordinates.contains((0, 0)))
        Left("Map coordinates must be unique and may not occupy the Nest.")
      else if (
        layout.exists(hex =>
          hex.site.distance > 20 || hex.q < -20 || hex.q > 20 || hex.r < -20 || hex.r > 20
        )
      )
        Left("Map coordinates must be within 20 rings of the Nest.")
      else if (!stock.forall(hex => ids.contains(hex.id)))
        Left("Keep shipped hex IDs because existing saves and discoveries use them.")
      else if (layout.exists(hex => hex.routes.distinct.size != hex.routes.size))
        Left("A collection route can appear only once on the same hex.")
      else if (routes.count(_ == "rival-food-cache") != 1)
        Left("The raid route must occur on exactly one hex.")
      else if (
        !stockRoutes.subsetOf(routes.toSet) || !routes
          .filterNot(_ == "rival-food-cache")
          .forall(definition.routes.contains)
      )
        Left("Keep shipped route assignments and select only known collection routes.")
      else if (definition.sites.keySet != ids.toSet)
        Left("Each hex needs search time and Knowledge settings.")
      else if (
        !(stockRoutes - "rival-food-cache").subsetOf(definition.routes.keySet) ||
          definition.routes.contains("rival-food-cache")
      )
        Left("Preserve shipped safe route definitions.")
      else if (
        definition.routes.exists { case (id, route) =>
          !stockRoutes(id) && (!id
            .matches("custom-[a-z0-9]+(-[a-z0-9]+)*") || route.cargo.isEmpty ||
            route.minimumWorkers.isEmpty || route.minimumScouts.isEmpty || route.sugarPerWorker.isEmpty)
        }
      )
        Left("Custom routes need a custom ID, cargo, crew and supply cost.")
      else
        definition.sites.toList
          .sortBy(_._1)
          .collectFirst {
            case (id, site) if site.searchSeconds.exists(n => n < 1 || n > MaxSeconds) =>
              s"$id: Search time must be between 1 and $MaxSeconds seconds."
            case (id, site) if site.knowledge < u || site.knowledge > MaxAmount =>
              s"$id: Knowledge must be between 1 and ${MaxAmount / u}."
          }
          .orElse(
            definition.routes.toList.sortBy(_._1).collectFirst {
              case (id, route)
                  if route.collectionSeconds < 1 || route.collectionSeconds > MaxSeconds =>
                s"$id: Collection time must be between 1 and $MaxSeconds seconds."
              case (id, route) if route.deposit < 0L || route.deposit > MaxAmount =>
                s"$id: Deposit must be between 0 and ${MaxAmount / u}."
            }
          )
          .orElse(
            definition.routes.toList
              .sortBy(_._1)
              .iterator
              .flatMap { case (id, route) =>
                routeProblem(route, definition.discoveries).map(problem => s"$id: $problem")
              }
              .nextOption()
          )
          .toLeft(definition)
          .flatMap(d => generated(d).map(_ => d))
    }

  // Match the shipped first-ring budget, including optional purchases that can compete for it.
  def firstRingKnowledgeRequired: Long = {
    val first = NestAttributes(dryClearingOutpost = true)
    UpgradeBalance.definitions.valuesIterator.map(_.cost.knowledge).sum +
      OutpostProgression.establishmentCost(Lineage()).knowledge +
      (0 until OutpostProgression.MaxExtensions)
        .map(rank =>
          OutpostProgression.expansionCost(first.copy(dryClearingExtensions = rank)).knowledge
        )
        .sum
  }

  private lazy val embedded = checked(UpgradeOverrides.explorationJson).fold(
    error => throw new IllegalArgumentException(s"src/main/balance/exploration.json: $error"),
    identity
  )

  private var scenario: Option[Definition] = None

  def generated(d: Definition): Either[String, List[OuterRings.Tile]] =
    d.generation.fold[Either[String, List[OuterRings.Tile]]](Right(Nil))(OuterRings.generate(d, _))

  private def base = scenario.getOrElse(embedded)
  def freshTiles: List[OuterRings.Tile] =
    generated(base).fold(e => throw new IllegalArgumentException(e), identity)

  private var active: Option[Definition] = None
  def activate(tiles: List[OuterRings.Tile]): Unit = {
    active = Some(OuterRings.applyTo(base, tiles))
  }

  private[antidle] def withDraft[A](catalog: Definition)(run: => A): A = {
    val previous = active
    try { active = Some(catalog); run }
    finally active = previous
  }

  def duringLoad[A](tiles: List[OuterRings.Tile])(f: => A): A = {
    val previous = active
    try { activate(tiles); f }
    finally active = previous
  }

  def current: Definition = active.getOrElse { activate(freshTiles); active.get }

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "An exploration scenario catalog is already active")
    active = None
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
