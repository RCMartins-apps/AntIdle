package pt.rcmartins.antidle.game.balance

import pt.rcmartins.antidle.game.{Constants, DiscoveryProgression, ResourceIcons}
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType
import scala.annotation.tailrec
import zio.Chunk
import zio.json._
import zio.json.ast.Json

/** Load the shared catalog and validate the editor's unsaved changes. */
object UpgradeTuning {
  case class Entry(id: String, base: UpgradeDefinition, current: UpgradeDefinition)
  object Entry {
    implicit val encoder: JsonEncoder[Entry] = DeriveJsonEncoder.gen[Entry]
  }

  case class CostIcon(id: String, path: String)
  object CostIcon {
    implicit val encoder: JsonEncoder[CostIcon] = DeriveJsonEncoder.gen[CostIcon]
  }

  private[antidle] def costIcons: Map[String, CostIcon] = Map(
    "sugar" -> ResourceIcons.Sugar,
    "protein" -> ResourceIcons.Protein,
    "water" -> ResourceIcons.Water,
    "tunnelingSpace" -> ResourceIcons.Tunneling,
    "knowledge" -> ResourceIcons.Knowledge,
    "idleWorkers" -> ResourceIcons.Workers,
    "resin" -> ResourceIcons.Resin,
  ).map { case (field, icon) => field -> CostIcon(icon.id, icon.path) }

  case class Choice(value: String, label: String, icon: Option[CostIcon] = None)
  object Choice {
    implicit val encoder: JsonEncoder[Choice] = DeriveJsonEncoder.gen[Choice]
  }

  case class BonusField(
      key: String,
      label: String,
      defaultValue: Json,
      choices: List[Choice] = Nil,
      min: Int = 0,
      max: Int = 0
  ) {
    def accepts(value: Json): Boolean = value match {
      case Json.Str(id)    => choices.exists(_.value == id)
      case Json.Num(value) =>
        choices.isEmpty && value.compareTo(java.math.BigDecimal.valueOf(min.toLong)) >= 0 && value
          .compareTo(java.math.BigDecimal.valueOf(max.toLong)) <= 0
      case _ => false
    }

  }

  object BonusField {
    implicit val encoder: JsonEncoder[BonusField] = DeriveJsonEncoder.gen[BonusField]
  }

  case class BonusKind(id: String, label: String, fields: List[BonusField])
  object BonusKind {
    implicit val encoder: JsonEncoder[BonusKind] = DeriveJsonEncoder.gen[BonusKind]
  }

  private val bonusKinds = List(
    BonusKind(
      "layingTimeReduction",
      "Queen laying time reduction",
      List(BonusField("percent", "Reduction (%)", Json.Num(20), min = 1, max = 99))
    ),
    BonusKind(
      "broodNurseCare",
      "Brood Nurse care",
      List(BonusField("percent", "Bonus (%)", Json.Num(50), min = 1, max = 100))
    ),
    BonusKind(
      "productionPercent",
      "Production bonus",
      List(
        BonusField(
          "source",
          "Production source",
          Json.Str("sugarCollectors"),
          List(
            Choice("sugarCollectors", "Sugar Collectors"),
            Choice("scrapsGatherers", "Scraps Gatherers"),
            Choice("aphidTenders", "Aphid Tenders"),
            Choice("dewGatherers", "Dew Gatherers")
          )
        ),
        BonusField("percent", "Bonus (%)", Json.Num(5), min = 1, max = 100)
      )
    ),
    BonusKind(
      "storageCapacity",
      "Storage capacity",
      List(
        BonusField(
          "resource",
          "Resource",
          Json.Str("protein"),
          List(
            Choice("protein", "Protein"),
            Choice("sugar", "Sugar"),
            Choice("water", "Water"),
            Choice("resin", "Resin"),
            Choice("tunnelingSpace", "Tunneling Space")
          )
        ),
        BonusField(
          "amount",
          "Added capacity",
          Json.Num(25 * Constants.u),
          min = 1,
          max = Int.MaxValue
        )
      )
    ),
    BonusKind(
      "slotCapacity",
      "Extra slots",
      List(
        BonusField(
          "slot",
          "Slot type",
          Json.Str("expedition"),
          List(
            Choice("expedition", "Expeditions"),
            Choice(
              "population",
              "Colony slots",
              Some(CostIcon(ResourceIcons.Colony.id, ResourceIcons.Colony.path))
            ),
            Choice("brood", "Brood places"),
            Choice("royalBrood", "Royal Brood slots")
          )
        ),
        BonusField("count", "Slots added", Json.Num(1), min = 1, max = 100)
      )
    ),
    BonusKind(
      "scoutDurationReduction",
      "Scout travel time reduction",
      List(BonusField("percent", "Reduction (%)", Json.Num(10), min = 1, max = 90))
    ),
    BonusKind(
      "trailEfficiency",
      "Collection trail efficiency",
      List(BonusField("points", "Added percentage points", Json.Num(15), min = 1, max = 40))
    )
  )

  private def validBonus(bonus: UpgradeBonus): Boolean =
    bonus.toJsonAST.toOption.exists {
      case Json.Obj(entries) =>
        val fields = entries.toMap
        bonusKinds.exists(kind =>
          fields.get("type").contains(Json.Str(kind.id)) &&
            kind.fields.forall(field => fields.get(field.key).exists(field.accepts))
        )
      case _ => false
    }

  case class Catalog(
      unit: Long,
      discoveries: Map[String, String],
      chambers: Map[String, String],
      understandings: Map[String, String],
      icons: Map[String, CostIcon],
      bonusKinds: List[BonusKind],
      upgrades: Seq[Entry]
  )

  object Catalog {
    implicit val encoder: JsonEncoder[Catalog] = DeriveJsonEncoder.gen[Catalog]
  }

  def catalog(candidate: String): Either[String, Catalog] =
    checkedCatalog(candidate).left.map(_.error)

  def checkedCatalog(
      candidate: String,
      chambers: Map[String, String] = ChamberPricing.requirementTitles,
      understandings: Map[String, String] = understandingTitles
  ): Either[CatalogProblem, Catalog] = {
    val defaults = UpgradeBalance.definitions
    checked(candidate, chambers, understandings).map(effective =>
      Catalog(
        Constants.u,
        DiscoveryProgression.all.map(d => d.id -> d.title).toMap,
        chambers,
        understandings,
        costIcons,
        bonusKinds,
        UpgradeType
          .ordered(effective.keys)
          .map(id => Entry(id.name, defaults.getOrElse(id, effective(id)), effective(id)))
      )
    )
  }

  def load(candidate: String): Either[String, Map[UpgradeType, UpgradeDefinition]] =
    checked(candidate).left.map(_.error)

  private def understandingTitles: Map[String, String] =
    pt.rcmartins.antidle.game.Prestige.understandings.map(u => u.id -> u.title).toMap

  private def checked(
      candidate: String,
      chambers: => Map[String, String] = ChamberPricing.requirementTitles,
      understandings: => Map[String, String] = understandingTitles
  ): Either[CatalogProblem, Map[UpgradeType, UpgradeDefinition]] =
    decode(candidate).left
      .map(CatalogProblem(_))
      .flatMap { definitions =>
        val invalid = definitions.toList.sortBy(_._1.name).flatMap { case (id, d) =>
          val r = d.requirements
          List(
            Option.when(
              r.alternativePaths.size > 8 || r.alternativePaths.distinct != r.alternativePaths ||
                r.alternativePaths.exists { path =>
                  path.isEmpty ||
                    path.upgrades.distinct != path.upgrades ||
                    path.upgrades
                      .exists(id => !UpgradeType.fromCatalogId(id).exists(definitions.contains)) ||
                    path.discovery.exists(id => !DiscoveryProgression.all.exists(_.id == id)) ||
                    path.chamberLevels.exists(c => c.level <= 0 || !chambers.contains(c.chamber)) ||
                    path.chamberLevels.map(_.chamber).distinct.size != path.chamberLevels.size ||
                    path.understandings.distinct != path.understandings ||
                    path.understandings.exists(id => !understandings.contains(id))
                }
            )(CatalogLocation(id.name, "requirements.alternativePaths")),
            Option.when(
              r.chamberLevels.exists(c => c.level <= 0 || !chambers.contains(c.chamber)) ||
                r.chamberLevels.map(_.chamber).distinct.size != r.chamberLevels.size
            )(CatalogLocation(id.name, "requirements.chamberLevels")),
            Option.when(
              r.understandings.exists(u => !understandings.contains(u)) ||
                r.understandings.distinct.size != r.understandings.size
            )(CatalogLocation(id.name, "requirements.understandings"))
          ).flatten
        }
        if (invalid.nonEmpty)
          Left(
            CatalogProblem(
              "Select unique, known prerequisites and enter positive whole levels. Alternative paths must be distinct and nonempty (at most eight).",
              invalid
            )
          )
        else checkCycles(definitions).map(_ => definitions)
      }

  private def decode(candidate: String): Either[String, Map[UpgradeType, UpgradeDefinition]] =
    candidate.fromJson[Json].flatMap {
      case Json.Obj(fields) =>
        val ids = fields.flatMap { case (name, _) =>
          UpgradeType.fromCatalogId(name).map(name -> _)
        }.toMap
        unique(fields, "Upgrades").flatMap { _ =>
          if (!UpgradeType.builtIn.forall(id => ids.contains(id.name)) || fields.size != ids.size)
            Left(
              "Catalog must contain all built-in upgrade IDs. Custom IDs use custom-lowercase-slugs."
            )
          else
            fields
              .foldLeft[Either[String, Map[UpgradeType, UpgradeDefinition]]](Right(Map.empty)) {
                case (result, (name, raw)) =>
                  for {
                    entries <- result
                    decoded <- raw.toJson
                      .fromJson[UpgradeDefinition]
                      .left
                      .map(error => s"$name: $error")
                    expected <- decoded.toJson.fromJson[Json]
                    _ <- checkFields(raw, expected, name)
                    valid <- validate(decoded, name)
                    _ <- decoded.requirements.upgrades
                      .find(id => !ids.contains(id.name))
                      .fold[Either[String, Unit]](Right(()))(id =>
                        Left(s"$name: unknown prerequisite ${id.name}")
                      )
                  } yield entries.updated(ids(name), valid)
              }
        }
      case _ => Left("Expected a complete object keyed by upgrade ID")
    }

  private def unique(fields: Chunk[(String, Json)], path: String): Either[String, Unit] =
    if (fields.map(_._1).distinct.size == fields.size) Right(())
    else Left(s"$path: repeated field")

  private def checkFields(raw: Json, expected: Json, path: String): Either[String, Unit] =
    (raw, expected) match {
      case (Json.Obj(actual), Json.Obj(required)) =>
        val known = required.toMap
        unique(actual, path).flatMap { _ =>
          val requiredKeys = known.filterNot { case (key, value) =>
            (key == "bonuses" || (path.endsWith(".requirements") && Set(
              "chamberLevels",
              "understandings",
              "alternativePaths"
            )(key))) && value == Json.Arr()
          }.keySet
          val actualKeys = actual.map(_._1).toSet
          if (!requiredKeys.subsetOf(actualKeys) || !actualKeys.subsetOf(known.keySet))
            Left(s"$path: missing or unknown fields")
          else
            actual.foldLeft[Either[String, Unit]](Right(())) { case (result, (key, value)) =>
              result.flatMap(_ => checkFields(value, known(key), s"$path.$key"))
            }
        }
      case (Json.Arr(actual), Json.Arr(required)) =>
        actual.zip(required).zipWithIndex.foldLeft[Either[String, Unit]](Right(())) {
          case (result, ((value, schema), index)) =>
            result.flatMap(_ => checkFields(value, schema, s"$path[$index]"))
        }
      case _ => Right(())
    }

  private def validate(
      definition: UpgradeDefinition,
      name: String
  ): Either[String, UpgradeDefinition] = {
    val required = definition.requirements
    if (definition.title.trim.isEmpty) Left(s"$name: title must not be empty")
    else if (
      definition.cost.productIterator
        .collect { case amount: Long => amount }
        .exists(n => n < 0L || n > 9007199254740991L)
    )
      Left(s"$name: costs must be non-negative, safely representable fixed-point integers")
    else if (required.productIterator.collect { case n: Int => n }.exists(_ < 0))
      Left(s"$name: thresholds must be non-negative")
    else if (required.upgrades.distinct != required.upgrades)
      Left(s"$name: repeated upgrade prerequisite")
    else if (required.discovery.exists(id => !DiscoveryProgression.all.exists(_.id == id)))
      Left(s"$name: unknown discovery")
    else if (name.startsWith("custom-") && definition.bonuses.isEmpty)
      Left(s"$name: provide at least one bonus")
    else if (!definition.bonuses.forall(validBonus))
      Left(s"$name: unsupported bonus type, target or value")
    else Right(definition)
  }

  private def checkCycles(
      definitions: Map[UpgradeType, UpgradeDefinition]
  ): Either[CatalogProblem, Unit] = {
    if (definitions.values.exists(_.requirements.alternativePaths.nonEmpty))
      return checkPathReachability(definitions)

    val dependencies = definitions.map { case (id, definition) =>
      id -> definition.requirements.upgrades.toSet
    }

    @tailrec def dropReady(remaining: Set[UpgradeType]): Either[CatalogProblem, Unit] =
      if (remaining.isEmpty) Right(())
      else {
        val blocked = remaining.filter(id => dependencies(id).exists(remaining.contains))
        if (blocked == remaining) {
          def reaches(start: UpgradeType): Boolean = {
            @tailrec def visit(pending: List[UpgradeType], seen: Set[UpgradeType]): Boolean =
              pending match {
                case Nil                    => false
                case id :: _ if id == start => true
                case id :: rest if seen(id) => visit(rest, seen)
                case id :: rest             =>
                  visit(dependencies(id).filter(blocked).toList ::: rest, seen + id)
              }
            visit(dependencies(start).filter(blocked).toList, Set.empty)
          }
          val members = blocked.toList.filter(reaches).map(_.name).sorted
          Left(
            CatalogProblem(
              s"Dependency cycle: ${members.mkString(", ")}",
              members.map(CatalogLocation(_, "requirements.upgrades"))
            )
          )
        } else dropReady(blocked)
      }
    dropReady(dependencies.keySet).flatMap(_ => checkExplorationGate(definitions))
  }

  private def checkPathReachability(
      definitions: Map[UpgradeType, UpgradeDefinition]
  ): Either[CatalogProblem, Unit] = {
    val explore = UpgradeType.UnlockExplorerTask
    def common(r: UpgradeRequirements): Set[UpgradeType] =
      r.upgrades.toSet ++ Option.when(
        r.discovery.nonEmpty || r.minimumRevealedSites > 0 ||
          r.completedMissions > 0 || r.territoryContests > 0 || r.outpost
      )(explore)

    @tailrec def reachable(found: Set[UpgradeType]): Set[UpgradeType] = {
      val next = found ++ definitions.iterator.collect {
        case (id, d)
            if common(d.requirements).subsetOf(found) &&
              (d.requirements.alternativePaths.isEmpty || d.requirements.alternativePaths.exists(
                p =>
                  p.upgrades.forall(u => UpgradeType.fromCatalogId(u).exists(found)) &&
                    (p.discovery.isEmpty || found(explore))
              )) =>
          id
      }.toSet
      if (next == found) next else reachable(next)
    }

    val blocked = (definitions.keySet -- reachable(Set.empty)).toList.sortBy(_.name)
    if (blocked.isEmpty) Right(())
    else
      Left(
        CatalogProblem(
          s"Unlock cycle: no independent path to ${blocked.map(id => definitions(id).title).mkString(", ")}",
          blocked.map(id =>
            CatalogLocation(
              id.name,
              if (definitions(id).requirements.alternativePaths.nonEmpty)
                "requirements.alternativePaths"
              else if (definitions(id).requirements.discovery.nonEmpty) "requirements.discovery"
              else "requirements.upgrades"
            )
          )
        )
      )
  }

  // Every search and mission needs Local Exploration. Never infer a search gate
  // from a collection route, which can have independent alternatives.
  private def checkExplorationGate(
      definitions: Map[UpgradeType, UpgradeDefinition]
  ): Either[CatalogProblem, Unit] = {
    val root = UpgradeType.UnlockExplorerTask
    def gate(r: UpgradeRequirements): Option[(String, String)] =
      r.discovery
        .map(id => "discovery" -> DiscoveryProgression.all.find(_.id == id).fold(id)(_.title))
        .orElse(Option.when(r.minimumRevealedSites > 0)("minimumRevealedSites" -> "Revealed sites"))
        .orElse(Option.when(r.completedMissions > 0)("completedMissions" -> "Completed missions"))
        .orElse(Option.when(r.territoryContests > 0)("territoryContests" -> "Territory contests"))
        .orElse(Option.when(r.outpost)("outpost" -> "Satellite Outpost"))

    @tailrec def visit(
        paths: List[List[UpgradeType]],
        seen: Set[UpgradeType]
    ): Either[CatalogProblem, Unit] =
      paths match {
        case Nil          => Right(())
        case path :: rest =>
          val id = path.head
          if (seen(id)) visit(rest, seen)
          else {
            val r = definitions(id).requirements
            gate(r) match {
              case Some((key, target)) =>
                val steps = path.reverse.map(i => definitions(i).title) ++ List(
                  target,
                  definitions(root).title
                )
                Left(
                  CatalogProblem(
                    "Unlock cycle: " + steps.mkString(" → "),
                    List(CatalogLocation(id.name, "requirements." + key))
                  )
                )
              case None => visit(rest ::: r.upgrades.map(_ :: path), seen + id)
            }
          }
      }
    visit(List(List(root)), Set.empty)
  }

}
