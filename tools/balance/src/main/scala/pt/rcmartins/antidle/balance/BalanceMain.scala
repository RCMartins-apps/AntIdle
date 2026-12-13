package pt.rcmartins.antidle.balance

import scala.scalajs.js
import zio.json._
import pt.rcmartins.antidle.game.Constants
import pt.rcmartins.antidle.game.balance.{
  BalanceIdentity,
  CatalogProblem,
  ChamberPricing,
  ColonyBase,
  ExplorationBalance,
  PopulationBalance,
  UpgradeBalance,
  UpgradeTuning
}
import pt.rcmartins.antidle.game.saves.{AllDataForSave, SaveLoad}
import pt.rcmartins.antidle.model.AllData

object BalanceMain {
  private case class ChamberEditorFields(
      unit: Long,
      bonusFields: List[ChamberPricing.BonusField],
      gates: Map[String, String],
      icons: Map[String, UpgradeTuning.CostIcon]
  )

  implicit private val chamberEditorEncoder: JsonEncoder[ChamberEditorFields] =
    DeriveJsonEncoder.gen[ChamberEditorFields]

  private case class ColonyBaseEditorFields(
      unit: Long,
      icons: Map[String, UpgradeTuning.CostIcon],
      ticksPerSecond: Int,
      earlyLayingTicks: Long,
      standardLayingTicks: Long,
      jobs: ColonyBase.Jobs,
      milestones: Map[String, List[ColonyBase.Tier]],
      metrics: List[List[String]]
  )

  implicit private val colonyBaseEditorEncoder: JsonEncoder[ColonyBaseEditorFields] =
    DeriveJsonEncoder.gen[ColonyBaseEditorFields]

  private case class PopulationEditorFields(
      unit: Long,
      ticksPerSecond: Long,
      icons: Map[String, UpgradeTuning.CostIcon]
  )

  implicit private val populationEditorEncoder: JsonEncoder[PopulationEditorFields] =
    DeriveJsonEncoder.gen[PopulationEditorFields]

  private case class ExploreRoute(id: String, label: String, resource: String)

  private case class ExploreSite(id: String, ring: Int, q: Int, r: Int, routes: List[ExploreRoute])

  private case class ExploreEditorFields(
      unit: Long,
      maxSeconds: Int,
      maxAmount: Long,
      knowledgeBudget: Long,
      sites: List[ExploreSite],
      layout: List[ExplorationBalance.Hex],
      scouts: ExplorationBalance.Scouts,
      ticksPerSecond: Int,
      generated: List[pt.rcmartins.antidle.game.balance.OuterRings.Tile],
      scoutPreview: Map[String, List[List[Long]]],
      gates: List[ExplorationBalance.Gate],
      discoveries: Map[String, String],
      icons: Map[String, UpgradeTuning.CostIcon]
  )

  implicit private val exploreRouteEncoder: JsonEncoder[ExploreRoute] =
    DeriveJsonEncoder.gen[ExploreRoute]

  implicit private val exploreSiteEncoder: JsonEncoder[ExploreSite] =
    DeriveJsonEncoder.gen[ExploreSite]

  implicit private val exploreEditorEncoder: JsonEncoder[ExploreEditorFields] =
    DeriveJsonEncoder.gen[ExploreEditorFields]

  private case class PricePreview(
      saved: String,
      draft: String,
      chamber: String,
      resource: String,
      first: Int,
      last: Int
  )

  private case class PurchasePrice(level: Int, saved: String, draft: String)

  implicit private val pricePreviewDecoder: JsonDecoder[PricePreview] =
    DeriveJsonDecoder.gen[PricePreview]

  implicit private val purchasePriceEncoder: JsonEncoder[PurchasePrice] =
    DeriveJsonEncoder.gen[PurchasePrice]

  private def previewPrices(input: String): Either[CatalogProblem, List[PurchasePrice]] =
    for {
      request <- input.fromJson[PricePreview].left.map(CatalogProblem(_))
      _ <- Either.cond(
        request.first >= 1 && request.last >= request.first &&
          request.last.toLong - request.first < 20,
        (),
        CatalogProblem("Choose a range of up to 20 purchase levels, starting at level 1 or higher.")
      )
      _ <- Either.cond(
        UpgradeTuning.costIcons.contains(request.resource),
        (),
        CatalogProblem("Choose a known resource.")
      )
      saved <- ChamberPricing.checked(request.saved)
      draft <- ChamberPricing.checked(request.draft)
      before = saved.getOrElse(request.chamber, ChamberPricing.Definition(Map.empty))
      after <- draft.get(request.chamber).toRight(CatalogProblem("Choose a known chamber."))
    } yield {
      def amount(definition: ChamberPricing.Definition, level: Int): String = {
        val fixed = definition.costs.get(request.resource).fold(0L)(_.at(level - 1))
        (BigDecimal(fixed) / BigDecimal(Constants.u)).bigDecimal.stripTrailingZeros.toPlainString
      }
      List.tabulate(request.last - request.first + 1) { index =>
        val level = request.first + index
        PurchasePrice(level, amount(before, level), amount(after, level))
      }
    }

  def main(ignored: Array[String]): Unit = {
    val argv = js.Dynamic.global.process.argv.asInstanceOf[js.Array[String]]
    val args = argv.slice(2, argv.length).toArray
    val fs = js.Dynamic.global.require("fs")
    if (args.sameElements(Array("--inspect-save"))) {
      val input = fs.readFileSync(0, "utf8").asInstanceOf[String]
      val inspection = SaveLoad.inspect(input)
      println(s"Save version: ${inspection.version.getOrElse("unknown")}")
      inspection.result match {
        case Right(data) =>
          println(s"Compatible with save version ${data.version}.")
          if (inspection.version.contains("7")) {
            println(
              "Migration 7 → 8: convert starting Queen and Food Storage levels to purchased levels."
            )
            println("Recalculate capacities from Colony Base and purchased chamber levels.")
          }
          println(s"Queen chamber level: ${data.nestAttributes.chambers.queenChamber.level}")
          println(
            s"Food Storage chamber level: ${data.nestAttributes.chambers.foodStorageChamber.level}"
          )
        case Left(error) =>
          println(error.message)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.sameElements(Array("--preview-chamber-prices"))) {
      val input = fs.readFileSync(0, "utf8").asInstanceOf[String]
      previewPrices(input) match {
        case Right(rows) => println(rows.toJson)
        case Left(error) =>
          println(error.toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.sameElements(Array("--validate-lineage"))) {
      import pt.rcmartins.antidle.game.{ResourceIcons, Prestige}
      pt.rcmartins.antidle.game.balance.LineageBalance
        .checked(fs.readFileSync(0, "utf8").asInstanceOf[String]) match {
        case Left(error) =>
          println(CatalogProblem(error).toJson); js.Dynamic.global.process.exitCode = 1
        case Right(draft) =>
          val icon = ResourceIcons.Dna
          println(
            js.JSON.stringify(
              js.Dynamic.literal(
                icons = js.JSON.parse(
                  (UpgradeTuning.costIcons + ("dna" -> UpgradeTuning
                    .CostIcon(icon.id, icon.path))).toJson
                ),
                titles = js.JSON.parse(draft.understandings.map { case (id, rule) =>
                  id -> rule.title.getOrElse(Prestige.understandings.find(_.id == id).get.title)
                }.toJson)
              )
            )
          )
      }
      return
    }
    if (args.sameElements(Array("--validate-population"))) {
      val candidate = fs.readFileSync(0, "utf8").asInstanceOf[String]
      PopulationBalance.checked(candidate) match {
        case Right(_) =>
          println(
            PopulationEditorFields(
              Constants.u,
              Constants.TicksPerSecond,
              UpgradeTuning.costIcons
            ).toJson
          )
        case Left(error) =>
          println(CatalogProblem(error).toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.sameElements(Array("--preview-trails"))) {
      import pt.rcmartins.antidle.game.{ExplorationDestination, ExplorationHelper, PheromoneTrails}
      import pt.rcmartins.antidle.model.UpgradesData
      val raw = fs.readFileSync(0, "utf8").asInstanceOf[String]
      ExplorationBalance.checked(raw) match {
        case Left(error) =>
          println(CatalogProblem(error).toJson); js.Dynamic.global.process.exitCode = 1
        case Right(d) =>
          ExplorationBalance.withDraft(d) {
            val t = d.trails
            val rows = ExplorationDestination.all
              .filter(route => d.siteForRoute(route.id).nonEmpty && route.id != "rival-food-cache")
              .flatMap { route =>
                (t.minWorkers to t.maxWorkers by t.step).map { count =>
                  val workers = count * Constants.u
                  val (gain, cost) = PheromoneTrails.nominal(route, workers, UpgradesData.initial)
                  List(
                    route.id,
                    ExplorationHelper.resource(route),
                    count.toString,
                    (PheromoneTrails.requiredScouts(workers) / Constants.u).toString,
                    (gain * Constants.TicksPerSecond).toString,
                    (cost * Constants.TicksPerSecond).toString
                  )
                }
              }
            println(rows.toJson)
          }
      }
      return
    }
    if (args.sameElements(Array("--validate-exploration"))) {
      val candidate = fs.readFileSync(0, "utf8").asInstanceOf[String]
      ExplorationBalance.checked(candidate) match {
        case Right(definition) =>
          import pt.rcmartins.antidle.game.{ExplorationDestination, ExplorationHelper}
          val routes = ExplorationDestination.stock.map(route => route.id -> route).toMap
          val sites = definition.hexes.map { hex =>
            val site = hex.site
            ExploreSite(
              site.id,
              site.distance,
              site.q,
              site.r,
              ExplorationBalance.editableRoutes(site).map { id =>
                definition.routes(id).cargo match {
                  case Some(cargo) if !routes.contains(id) =>
                    ExploreRoute(id, s"Collect ${cargo.resource}", cargo.resource)
                  case cargo =>
                    val route = routes(id)
                    ExploreRoute(
                      id,
                      route.actionName,
                      cargo.fold(ExplorationHelper.resource(route))(_.resource)
                    )
                }
              }
            )
          }
          println(
            ExploreEditorFields(
              Constants.u,
              ExplorationBalance.MaxSeconds,
              ExplorationBalance.MaxAmount,
              ExplorationBalance.firstRingKnowledgeRequired,
              sites,
              definition.hexes,
              definition.scouts,
              Constants.TicksPerSecond,
              ExplorationBalance.generated(definition).toOption.get,
              definition.hexes.map { hex =>
                import pt.rcmartins.antidle.game.ExplorationMap
                hex.id -> (definition.scouts.minCrew to definition.scouts.maxCrew).toList.map {
                  crew =>
                    List(
                      crew.toLong,
                      ExplorationMap.scoutDuration(crew, true, catalog = definition),
                      ExplorationMap.scoutDuration(
                        crew,
                        false,
                        siteId = hex.id,
                        catalog = definition
                      ),
                      ExplorationMap.scoutCost(crew, catalog = definition).sugar
                    )
                }
              }.toMap,
              definition.discoveries,
              definition.discoveries.map(d => d.id -> d.title).toMap,
              UpgradeTuning.costIcons
            ).toJson
          )
        case Left(error) =>
          println(CatalogProblem(error).toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.sameElements(Array("--preview-laying"))) {
      val inputs = fs.readFileSync(0, "utf8").asInstanceOf[String].fromJson[List[Long]].toOption.get
      require(
        inputs.size == 4 && inputs
          .take(2)
          .forall(v => v >= 1 && v <= 3600L * Constants.TicksPerSecond) && inputs(2) >= 0 && inputs(
          2
        ) <= 100000 && inputs(3) >= 0 && inputs(3) <= 99
      )
      println(
        inputs
          .take(2)
          .map(t =>
            pt.rcmartins.antidle.game.BroodProgression
              .effectiveInterval(t, inputs(2), 100L - inputs(3))
          )
          .toJson
      )
      return
    }
    if (args.sameElements(Array("--validate-colony-base"))) {
      val candidate = fs.readFileSync(0, "utf8").asInstanceOf[String]
      ColonyBase.checked(candidate) match {
        case Right(definition) =>
          val icons = UpgradeTuning.costIcons ++ Map(
            "broodPlaces" -> pt.rcmartins.antidle.game.ResourceIcons.Eggs,
            "colonyPlaces" -> pt.rcmartins.antidle.game.ResourceIcons.Colony
          ).map { case (field, icon) => field -> UpgradeTuning.CostIcon(icon.id, icon.path) }
          println(
            ColonyBaseEditorFields(
              Constants.u,
              icons,
              Constants.TicksPerSecond,
              definition.earlyLayingTicks,
              definition.standardLayingTicks,
              definition.jobs,
              definition.milestones,
              definition.goals.map(g => List(g.id, g.title))
            ).toJson
          )
        case Left(error) =>
          println(CatalogProblem(error).toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.sameElements(Array("--validate-chambers"))) {
      val candidate = fs.readFileSync(0, "utf8").asInstanceOf[String]
      ChamberPricing.checked(candidate) match {
        case Right(_) =>
          println(
            ChamberEditorFields(
              Constants.u,
              ChamberPricing.bonusFields,
              pt.rcmartins.antidle.game.balance.UpgradeBalance.orderedIds
                .map(t => t.name -> t.title)
                .toMap,
              UpgradeTuning.costIcons
            ).toJson
          )
        case Left(error) =>
          println(error.toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.headOption.contains("--validate-all")) {
      var valid = true
      val errors = List.newBuilder[String]

      // Validate upgrades
      fs.readFileSync(0, "utf8").asInstanceOf[String] match {
        case candidate =>
          UpgradeTuning.checkedCatalog(candidate) match {
            case Right(catalog) =>
            // Upgrades validation passed
            case Left(error) =>
              valid = false
              errors += error.toJson.toString
          }
      }

      // Validate chambers
      fs.readFileSync(0, "utf8").asInstanceOf[String] match {
        case candidate =>
          ChamberPricing.checked(candidate) match {
            case Right(_) =>
            // Chambers validation passed
            case Left(error) =>
              valid = false
              errors += error.toJson.toString
          }
      }

      // Validate colony base
      fs.readFileSync(0, "utf8").asInstanceOf[String] match {
        case candidate =>
          ColonyBase.checked(candidate) match {
            case Right(_) =>
            // Colony Base validation passed
            case Left(error) =>
              valid = false
              errors += error.toJson.toString
          }
      }

      // Validate exploration
      fs.readFileSync(0, "utf8").asInstanceOf[String] match {
        case candidate =>
          ExplorationBalance.checked(candidate) match {
            case Right(_) =>
            // Exploration validation passed
            case Left(error) =>
              valid = false
              errors += error.toJson.toString
          }
      }

      // Validate population
      fs.readFileSync(0, "utf8").asInstanceOf[String] match {
        case candidate =>
          PopulationBalance.checked(candidate) match {
            case Right(_) =>
            // Population validation passed
            case Left(error) =>
              valid = false
              errors += error.toJson.toString
          }
      }

      if (valid && errors.result.isEmpty) {
        println("All catalogs are valid")
      } else {
        if (!valid) {
          println("Validation failed:")
          errors.result.foreach(e => println(s"  - $e"))
        }
        js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    if (args.headOption.contains("--upgrade-catalog")) {
      if (args.length == 2)
        ExplorationBalance.useScenarioCatalog(fs.readFileSync(args(1), "utf8").asInstanceOf[String])
      val candidate = fs.readFileSync(0, "utf8").asInstanceOf[String]
      UpgradeTuning.checkedCatalog(candidate) match {
        case Right(catalog) => println(catalog.toJson)
        case Left(error) =>
          println(error.toJson)
          js.Dynamic.global.process.exitCode = 1
      }
      return
    }
    require(
      Set(2, 4, 5, 6, 7, 8)(args.length),
      "Usage: node main.js config.json output-directory [upgrades.json chambers.json [colony-base.json [exploration.json [population.json]]]] or --upgrade-catalog"
    )
    // The comparison runner launches one fresh engine process per catalog set.
    if (args.length >= 6)
      ExplorationBalance.useScenarioCatalog(fs.readFileSync(args(5), "utf8").asInstanceOf[String])
    if (args.length >= 4) {
      UpgradeBalance.useScenarioCatalog(fs.readFileSync(args(2), "utf8").asInstanceOf[String])
      ChamberPricing.useScenarioCatalog(fs.readFileSync(args(3), "utf8").asInstanceOf[String])
    }
    if (args.length >= 5)
      ColonyBase.useScenarioCatalog(fs.readFileSync(args(4), "utf8").asInstanceOf[String])
    if (args.length >= 7)
      PopulationBalance.useScenarioCatalog(fs.readFileSync(args(6), "utf8").asInstanceOf[String])
    if (args.length == 8)
      pt.rcmartins.antidle.game.balance.LineageBalance
        .useScenarioCatalog(fs.readFileSync(args(7), "utf8").asInstanceOf[String])
    val config = fs
      .readFileSync(args(0), "utf8")
      .asInstanceOf[String]
      .fromJson[Config]
      .fold(e => throw new IllegalArgumentException(e), identity)
    require(
      config.seeds.nonEmpty && config.policies.nonEmpty && config.maxTicks > 0L && config.maxTicks <= 50000000L
    )
    require(config.decisionTicks > 0 && config.sampleTicks > 0)
    require(config.foundings > 0)
    require(
      config.policies
        .map(_.name)
        .distinct
        .size == config.policies.size && config.seeds.distinct.size == config.seeds.size
    )
    config.policies.foreach { p =>
      require(
        p.name.matches(
          "[a-zA-Z0-9_-]+"
        ) && p.earlyPopulation >= 5 && p.population >= 5 && p.royalPopulation >= 5
      )
      require(
        p.partyWorkers >= 5 && p.partyWorkers % 5 == 0 && p.partyWorkers <= pt.rcmartins.antidle.game.ExplorationProgression.MaxWorkers / Constants.u && p.extraScouts >= 0 && p.extraScouts <= pt.rcmartins.antidle.game.ExplorationProgression.MaxExtraScouts && p.tunnelers >= 0 && p.nurses >= 0 && p.aphids >= 0
      )
      require(
        p.upgradeOrder.distinct.size == p.upgradeOrder.size && p.upgradeOrder.forall(n =>
          pt.rcmartins.antidle.model.UpgradesData.UpgradeType.all.exists(_.name == n)
        ),
        "Unknown or repeated upgrade"
      )
    }
    def write(path: String, text: String): Unit = {
      val full = s"${args(1)}/$path"
      fs.mkdirSync(full.substring(0, full.lastIndexOf('/')), js.Dynamic.literal(recursive = true))
      fs.writeFileSync(full, text)
    }
    val runs = for {
      p <- config.policies
      seed <- config.seeds
    } yield BalanceSimulator.run(
      config,
      p,
      seed,
      (path, data) => write(s"checkpoints/$path", AllDataForSave.fromAllData(data).toJson),
      println
    )
    write(
      "report.json",
      Report(
        1,
        AllData.CurrentVersion,
        Constants.TicksPerSecond,
        config,
        runs.toVector,
        BalanceIdentity.current
      ).toJson
    )
  }

}
