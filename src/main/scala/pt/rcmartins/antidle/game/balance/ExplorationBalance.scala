package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.{ExplorationMap, OutpostProgression}
import pt.rcmartins.antidle.game.Constants.u
import pt.rcmartins.antidle.model.{Lineage, NestAttributes}
import zio.json._

object ExplorationBalance {
  @jsonNoExtraFields
  case class Site(searchSeconds: Int, knowledge: Long)

  object Site {
    implicit val codec: JsonCodec[Site] = DeriveJsonCodec.gen[Site]
  }

  @jsonNoExtraFields
  case class Hex(
      id: String,
      q: Int,
      r: Int,
      routes: List[String],
      beyondWoodland: Boolean = false
  ) {
    def site: ExplorationMap.Site = ExplorationMap.Site(id, routes, q, r)
  }

  object Hex {
    implicit val codec: JsonCodec[Hex] = DeriveJsonCodec.gen[Hex]
  }

  @jsonNoExtraFields
  case class Route(deposit: Long, collectionSeconds: Int)

  object Route {
    implicit val codec: JsonCodec[Route] = DeriveJsonCodec.gen[Route]
  }

  @jsonNoExtraFields
  case class Definition(
      sites: Map[String, Site],
      routes: Map[String, Route],
      layout: List[Hex] = Nil
  ) {
    def hexes: List[Hex] = if (layout.isEmpty) ExplorationMap.stockLayout else layout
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
      val stock = ExplorationMap.stockLayout
      val ids = layout.map(_.id)
      val coordinates = layout.map(hex => (hex.q, hex.r))
      val routes = layout.flatMap(_.routes)
      val stockRoutes = stock.flatMap(_.routes).toSet
      if (
        ids.distinct.size != ids.size || ids
          .exists(id => !id.matches("[a-z][a-z0-9-]{0,62}") || id == "surroundings")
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
      else if (routes.distinct.size != routes.size || routes.toSet != stockRoutes)
        Left("Each existing collection route must be assigned to exactly one hex.")
      else if (definition.sites.keySet != ids.toSet)
        Left("Each hex needs search time and Knowledge settings.")
      else if (definition.routes.keySet != stockRoutes - "rival-food-cache")
        Left("Explore settings must contain exactly the existing collection routes.")
      else
        definition.sites.toList
          .sortBy(_._1)
          .collectFirst {
            case (id, site) if site.searchSeconds < 1 || site.searchSeconds > MaxSeconds =>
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
          .toLeft(definition)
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

  def current: Definition = scenario.getOrElse(embedded)

  private[antidle] def useScenarioCatalog(json: String): Unit = {
    require(scenario.isEmpty, "An exploration scenario catalog is already active")
    scenario = Some(
      checked(json).fold(error => throw new IllegalArgumentException(error), identity)
    )
  }

}
