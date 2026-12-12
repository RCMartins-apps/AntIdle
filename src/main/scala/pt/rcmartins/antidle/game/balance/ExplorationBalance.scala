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

  private def routeProblem(route: Route): Option[String] =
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
        .exists(id => !pt.rcmartins.antidle.game.DiscoveryProgression.all.exists(_.id == id))
    )
      Some("Choose an existing discovery prerequisite.")
    else None

  object Route {
    implicit val codec: JsonCodec[Route] = DeriveJsonCodec.gen[Route]
  }

  @jsonNoExtraFields
  case class Definition(sites: Map[String, Site], routes: Map[String, Route])

  object Definition {
    implicit val codec: JsonCodec[Definition] = DeriveJsonCodec.gen[Definition]
  }

  val MaxSeconds = 86400
  val MaxAmount = 1000000000L * u

  def editableRoutes(site: ExplorationMap.Site): List[String] =
    site.routes.filterNot(_ == "rival-food-cache")

  def checked(json: String): Either[String, Definition] =
    json.fromJson[Definition].flatMap { definition =>
      val sites = ExplorationMap.allSites
      if (definition.sites.keySet != sites.map(_.id).toSet)
        Left("Explore settings must contain exactly the existing map sites.")
      else if (definition.routes.keySet != sites.flatMap(editableRoutes).toSet)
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
          .orElse(
            definition.routes.toList
              .sortBy(_._1)
              .iterator
              .flatMap { case (id, route) => routeProblem(route).map(problem => s"$id: $problem") }
              .nextOption()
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
