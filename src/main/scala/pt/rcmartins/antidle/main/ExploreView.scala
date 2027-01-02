package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom.{svg => _, _}
import scala.scalajs.js.timers.{clearTimeout, setTimeout, SetTimeoutHandle}
import pt.rcmartins.antidle.game.ActionBlockers.{Requirement => ActionRequirement}
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.game.UINumbersUtils._
import pt.rcmartins.antidle.game.UIUtils._
import pt.rcmartins.antidle.game.Utils._
import pt.rcmartins.antidle.game._
import pt.rcmartins.antidle.model._

private[main] object ExploreView {
  import MainForm.{actionButton, actionCosts, activityStatus, infoHeading}

  private def customLayout: Boolean =
    pt.rcmartins.antidle.game.balance.ExplorationBalance.current.hexes != ExplorationMap.stockLayout

  private def mapSites(expanded: Boolean): Vector[ExplorationMap.Site] =
    ExplorationMap.availableSites(AntsData(lineage = Lineage(beyondWoodland = expanded)))

  private def mapHexWidth(expanded: Boolean): Double = {
    val stockWidth = if (expanded) 27.0 else 36.0
    if (!customLayout) stockWidth
    else {
      val sites = mapSites(expanded)
      val maxX = sites.map(site => math.abs(.75 * site.q)).maxOption.getOrElse(0.0)
      val maxY = sites.map(site => math.abs(site.r + site.q / 2.0)).maxOption.getOrElse(0.0)
      math.min(
        stockWidth,
        math.min(100.0 / (2 * maxX + 1), 100.0 / ((2 * maxY + 1) * math.sqrt(3) / 2))
      )
    }
  }

  private def mapHexHeight(expanded: Boolean): Double = mapHexWidth(expanded) * Math.sqrt(3.0) / 2.0

  private def mapCenterY(expanded: Boolean): Int =
    if (expanded && !customLayout) 62 else 50

  private var missionHighlight: Option[(HTMLButtonElement, SetTimeoutHandle)] = None

  private def viewMissionOnMap(siteId: String): Unit = {
    Option(document.getElementById("explore-tab")).collect { case tab: HTMLElement =>
      tab.click()
    }
    Option(document.querySelector(s"#exploreContent .map-hex[data-site='$siteId']"))
      .collect { case hex: HTMLButtonElement if !hex.disabled => hex }
      .foreach { hex =>
        hex.click()
        window.requestAnimationFrame { _ =>
          hex.focus()
          hex.scrollIntoView()
          missionHighlight.foreach { case (previous, timer) =>
            clearTimeout(timer)
            previous.classList.remove("mission-highlight")
          }
          hex.classList.add("mission-highlight")
          val timer = setTimeout(1000) {
            hex.classList.remove("mission-highlight")
            missionHighlight = None
          }
          missionHighlight = Some((hex, timer))
        }
        ()
      }
  }

  def missionRoster(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] =
    div(
      className := "explore-mission-roster mb-3",
      MainForm.detailsTag(
        MainForm.rememberDetails("explore.missions", defaultOpen = true),
        MainForm.summaryTag(
          className := "fw-bold py-2",
          "Active missions ",
          span(
            child.text <-- explorationSignal
              .combineWith(upgradesSignal)
              .map { case (data, upgrades) =>
                s"${data.explorationParties.size} / ${ExplorationProgression.maxParties(data, upgrades)}"
              }
              .distinct
          )
        ),
        children <-- explorationSignal.map(_.explorationParties).distinct.map { parties =>
          if (parties.isEmpty)
            Seq(div(className := "small text-body-secondary pb-2", "No active missions."))
          else
            parties.map { party =>
              val route = ExplorationDestination.forParty(party)
              val scouts = party.scouts / u
              val workers = party.amountWorkers / u
              val raid = party.mission == "haul" && RaidProgression.isRaid(route)
              val destination = party.mission match {
                case "reveal" => None
                case "haul"   => ExplorationMap.siteForRoute(party.destination)
                case _        => ExplorationMap.allSites.find(_.id == party.destination)
              }
              val cargo = List(
                ("sugar", party.cargo.sugar),
                ("protein", party.cargo.protein),
                ("water", party.cargo.water),
                ("resin", party.cargo.resin)
              ).collect {
                case (resource, amount) if amount > 0L =>
                  span(
                    ResourceIcons.forLabel(resource).map(ResourceIcons.icon),
                    s"${prettyNumberStr(amount)} $resource"
                  )
              }
              div(
                className := "map-mission py-2",
                div(
                  className := "d-flex flex-wrap justify-content-between gap-1",
                  span(
                    className := "d-inline-flex align-items-center gap-1",
                    b(
                      party.mission match {
                        case "aphids" => s"Relocating ${party.aphids} aphids"
                        case "reveal" => "Exploring surroundings"
                        case "study"  =>
                          s"Searching ${ExplorationMap.site(party.destination).label}"
                        case _ =>
                          val action = if (raid) "Raiding" else "Collecting"
                          destination.fold(s"$action near the nest")(s => s"$action ${s.label}")
                      }
                    ),
                    destination.map(site =>
                      button(
                        typ := "button",
                        className := "mission-map-link",
                        aria.label := s"View on map · ${site.label}",
                        title := "View on map",
                        span(aria.hidden := true, "↗"),
                        onClick --> (_ => viewMissionOnMap(site.id))
                      )
                    )
                  ),
                  span(
                    className := "mission-time",
                    child.text <-- currentTickSignal
                      .map(tick => prettyTimeFromTicks(Math.max(0L, party.targetTick - tick)))
                      .distinct
                  ),
                ),
                div(
                  className := "d-flex flex-wrap gap-2",
                  Option.when(party.scouts > 0L)(
                    span(
                      ResourceIcons.icon(ResourceIcons.Scouts),
                      s"$scouts scout${plural(scouts)}"
                    )
                  ),
                  Option.when(party.amountWorkers > 0L)(
                    span(
                      ResourceIcons.icon(ResourceIcons.Workers),
                      s"$workers worker${plural(workers)}"
                    )
                  ),
                ),
                if (raid)
                  div(className := "text-danger small", RaidProgression.risk(party.amountWorkers))
                else
                  Option.when(party.mission == "haul" && cargo.nonEmpty)(
                    div(className := "d-flex flex-wrap gap-2", "Up to", cargo)
                  ),
              )
            }
        }
      )
    )

  def render(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] = {
    val selected = Var("surroundings")
    def validSelection(id: String, data: ExplorationData, ants: AntsData): Boolean =
      id == "surroundings" || (ExplorationMap
        .availableSites(ants)
        .exists(_.id == id) && ExplorationMap.revealed(data, id))

    val feedbackSignals = (Vector("surroundings") ++ ExplorationMap.allSites.map(_.id)).map { id =>
      id -> explorationSignal
        .combineWith(currentTickSignal)
        .map { case (data, tick) =>
          MapFeedback.state(data, id, tick)
        }
        .distinct
    }.toMap
    def feedback(id: String): Signal[MapFeedback.State] = feedbackSignals(id)
    def mapProgress(id: String): ReactiveHtmlElement[HTMLDivElement] = div(
      className := "map-progress",
      role := "progressbar",
      aria.label := "Mission progress",
      aria.valueMin := 0,
      aria.valueMax := 100,
      aria.valueNow <-- feedback(id).map(_.percent.getOrElse(0).toDouble),
      display <-- feedback(id).map(f => if (f.percent.isDefined) "" else "none"),
      div(
        className := "map-progress-fill",
        width.percent <-- feedback(id).map(_.percent.getOrElse(0).toDouble)
      )
    )
    def routeAvailable(route: ExplorationDestination, data: AllData): Boolean =
      route.isUnlocked(data.exploration, data.ants, data.nestAttributes) &&
        ExplorationMap.remaining(data.exploration, route.id) > 0L

    case class HexAction(
        icon: String,
        label: String,
        resource: Option[ResourceIcons.ResourceIcon] = None
    )

    def hexActions(site: ExplorationMap.Site): Signal[List[HexAction]] = {
      val routes = ExplorationDestination.all.filter(route => site.routes.contains(route.id))
      snapshotSignal.map { data =>
        if (!ExplorationMap.revealed(data.exploration, site.id))
          List(HexAction("fog", "Unexplored"))
        else {
          val study = Option.when(ExplorationMap.studyReward(data.exploration, site.id) > 0L)(
            HexAction("study", "Search")
          )
          val collect = routes
            .filter(route => routeAvailable(route, data))
            .map { route =>
              val resource = ExplorationHelper.resource(route)
              val verb = if (RaidProgression.isRaid(route)) "Raid for" else "Collect"
              HexAction("collect", s"$verb $resource", ResourceIcons.forLabel(resource))
            }
            .distinct
          val relocate =
            Option.when(site.id == "woodland-edge" && AphidRelocation.visible(data))(
              HexAction("collect", "Relocate aphids")
            )
          val actions = study.toList ++ (if (collect.nonEmpty) collect else relocate.toList)
          if (actions.nonEmpty) actions
          else if (ExplorationMap.exhausted(data.exploration, site.id))
            List(HexAction("exhausted", "Exhausted"))
          else List(HexAction("idle", "No available actions"))
        }
      }.distinct
    }

    val scoutCrew = Var(ExplorationMap.scoutCrews.start)
    def exploreAmount(
        icon: Option[ResourceIcons.ResourceIcon],
        amount: Signal[String]
    ): ReactiveHtmlElement[HTMLSpanElement] =
      span(
        className := "d-inline-flex align-items-center gap-1 text-nowrap",
        icon.map(ResourceIcons.icon),
        span(child.text <-- amount)
      )
    val requestedWorkers = Var(5L * u)
    val workers = requestedWorkers.signal
      .combineWith(availableWorkersCountSignal)
      .map { case (n, available) =>
        ExplorationProgression.selectedWorkers(n, available)
      }
      .distinct
    def scoutPicker = div(
      idAttr := "scout-crew",
      role := "group",
      aria.label := "Scout crew",
      className := "btn-group",
      ExplorationMap.scoutCrews.map(n =>
        button(
          typ := "button",
          className := "btn",
          minWidth.px := 44,
          minHeight.px := 44,
          className("btn-primary") <-- scoutCrew.signal.map(_ == n),
          className("btn-outline-primary") <-- scoutCrew.signal.map(_ != n),
          aria.label := s"$n ${if (n == 1) "scout" else "scouts"}",
          aria.pressed <-- scoutCrew.signal.map(current => (current == n).toString),
          n.toString,
          onClick --> (_ => scoutCrew.set(n)),
        )
      ),
    )
    def scoutAction(id: String): ReactiveHtmlElement[HTMLDivElement] = {
      val supported = snapshotSignal
        .combineWith(scoutCrew.signal)
        .map { case (data, count) =>
          ExplorationMap.supportedStudy(data, id, count)
        }
        .distinct
      div(
        div(
          className := "explore-control-row",
          ResourceIcons.icon(ResourceIcons.Scouts),
          scoutPicker,
          span(
            className := "explore-duration",
            child.text <-- scoutCrew.signal
              .combineWith(upgradesSignal, supported, antsSignal.map(_.lineage).distinct)
              .map { case (count, upgrades, stationSupport, lineage) =>
                prettyTimeFromTicks(
                  ExplorationMap
                    .scoutDuration(
                      count,
                      id == "surroundings",
                      upgrades,
                      stationSupport,
                      id,
                      lineage = lineage
                    )
                )
              }
          )
        ),
        actionButton(
          descriptionSignal = Val(None),
          name = if (id == "surroundings") "Explore Surroundings" else "Search Site",
          buttonContent = Option.when(id != "surroundings")(
            span(
              className := "explore-launch-label",
              "Send ",
              exploreAmount(
                Some(ResourceIcons.Scouts),
                scoutCrew.signal.map(n => s"$n ${if (n == 1) "scout" else "scouts"}")
              )
            )
          ),
          accessibleName = Option.when(id != "surroundings")("Search Site"),
          showDetails = false,
          enabledSignal = snapshotSignal.combineWith(scoutCrew.signal).map { case (data, count) =>
            ExplorationMap.canScout(data, id, count)
          },
          blockedReasonSignal = explorationSignal.map(data =>
            Option.when(
              ExplorationMap.busy(data, id, if (id == "surroundings") "reveal" else "study")
            )(if (id == "surroundings") "Scouting in progress" else "Search in progress")
          ),
          costSignal = scoutCrew.signal.combineWith(supported).map { case (count, stationSupport) =>
            ExplorationMap.scoutCost(count, stationSupport)
          },
          bonusSignal = Val(ActionBonus.empty),
          requirementsSignal = availableScoutsSignal
            .combineWith(scoutCrew.signal, explorationSignal, upgradesSignal)
            .map { case (available, count, data, upgrades) =>
              List(
                ActionRequirement(
                  ActionBlockers.Kind.Scouts,
                  available,
                  count.toLong * u,
                  isCost = true
                ),
                ActionRequirement(
                  ActionBlockers.Kind.MissionSlots,
                  Math
                    .max(
                      0,
                      ExplorationProgression
                        .maxParties(data, upgrades) - data.explorationParties.size
                    )
                    .toLong * u
                )
              )
            },
          onClickAction = _ => Actions.scoutMap(id, scoutCrew.now()),
        ).amend(className := "col-12"),
      )
    }
    def surveyOrderControls(id: String): ReactiveHtmlElement[HTMLDivElement] = div(
      child.maybe <-- snapshotSignal
        .combineWith(scoutCrew.signal)
        .map { case (data, count) =>
          val e = data.exploration
          val completed = ExplorationMap.studies(e, id)
          e.surveyOrder match {
            case Some(order) if order.site == id =>
              val status =
                if (ExplorationMap.busy(e, id, "study")) "Searching"
                else "Waiting for scouts, supplies or a mission slot"
              Some((s"$status · $completed/${order.target} searches", true, false))
            case None =>
              SurveyOrders.nextDiscovery(e, id).filter(_.trips - completed >= 2).map { discovery =>
                val trips = discovery.trips - completed
                val cost =
                  ExplorationMap.scoutCost(count, ExplorationMap.supportedStudy(data, id, count))
                val water =
                  if (cost.water > 0L) s" · ${prettyNumberStr(cost.water * trips)} water" else ""
                (
                  s"${discovery.title} · $completed/${discovery.trips} searches · ${prettyNumberStr(cost.sugar * trips)} sugar$water",
                  false,
                  ExplorationMap.canScout(data, id, count)
                )
              }
            case _ => None
          }
        }
        .distinct
        .map(_.map { case (summary, active, canStart) =>
          div(
            className := "small mb-2",
            div(summary),
            if (active)
              button(
                typ := "button",
                className := "btn btn-outline-secondary",
                minHeight.px := 44,
                "Stop searching",
                onClick --> (_ => Actions.cancelSurveys())
              )
            else
              button(
                typ := "button",
                className := "btn btn-outline-primary",
                minHeight.px := 44,
                "Search until discovery",
                disabled := !canStart,
                onClick --> (_ => Actions.orderSurveys(id, scoutCrew.now()))
              )
          )
        }),
    )
    def trailControls(
        route: ExplorationDestination,
        siteLabel: String
    ): ReactiveHtmlElement[HTMLDivElement] =
      div(
        className := "collection-trail mt-2",
        dataAttr("route") := route.id,
        div(
          className := "trail-preview small d-flex flex-wrap gap-2",
          children <-- snapshotSignal.map { data =>
            val count = Math
              .max(PheromoneTrails.Minimum, PheromoneTrails.target(data.exploration, route.id))
            val (baseRate, cost) = PheromoneTrails.nominal(route, count, data.upgrades)
            val rate =
              if (route.sugarReward > 0L) ColonyMilestones.sugar(baseRate, data.statistics)
              else baseRate
            val resource = ExplorationHelper.resource(route)
            Seq(
              span(
                className := "text-nowrap",
                ResourceIcons.forLabel(resource).map(ResourceIcons.icon),
                s"${signedRateStr(rate * TicksPerSecond)} $resource/s"
              ),
              span(
                className := "text-nowrap",
                ResourceIcons.icon(ResourceIcons.Sugar),
                s"${signedRateStr(-cost * TicksPerSecond)} sugar/s supplies"
              )
            )
          }
        ),
        div(
          className := "explore-control-row my-2",
          ResourceIcons.icon(ResourceIcons.Workers),
          button(
            typ := "button",
            className := "btn btn-outline-secondary",
            minHeight.px := 44,
            "0",
            aria.label := "Recall trail",
            disabled <-- explorationSignal
              .map(data => PheromoneTrails.target(data, route.id) == 0L),
            onClick --> (_ => Actions.recallTrail(route.id))
          ),
          button(
            typ := "button",
            className := "btn btn-outline-primary",
            minHeight.px := 44,
            child.text <-- explorationSignal.map(data =>
              "−" + (if (PheromoneTrails.target(data, route.id) == PheromoneTrails.Minimum)
                       PheromoneTrails.Minimum
                     else PheromoneTrails.Step) / u
            ),
            aria.label <-- explorationSignal.map(data =>
              s"Remove ${(if (PheromoneTrails.target(data, route.id) == PheromoneTrails.Minimum) PheromoneTrails.Minimum
                          else PheromoneTrails.Step) / u} trail workers from $siteLabel"
            ),
            disabled <-- snapshotSignal
              .map(data => !PheromoneTrails.canAdjust(data, route.id, -PheromoneTrails.Step)),
            onClick --> (_ => Actions.assignTrailWorkers(route.id, -PheromoneTrails.Step))
          ),
          span(
            className := "trail-staffing",
            child.text <-- antsSignal.combineWith(explorationSignal).map { case (ants, data) =>
              s"${PheromoneTrails.staffed(ants, data, route.id) / u}/${PheromoneTrails.Capacity / u} workers"
            }
          ),
          button(
            typ := "button",
            className := "btn btn-outline-primary",
            minHeight.px := 44,
            child.text <-- explorationSignal.map(data =>
              "+" + (if (PheromoneTrails.target(data, route.id) == 0L) PheromoneTrails.Minimum
                     else PheromoneTrails.Step) / u
            ),
            aria.label <-- explorationSignal.map(data =>
              s"Assign ${(if (PheromoneTrails.target(data, route.id) == 0L) PheromoneTrails.Minimum
                          else PheromoneTrails.Step) / u} trail workers to $siteLabel"
            ),
            disabled <-- snapshotSignal
              .map(data => !PheromoneTrails.canAdjust(data, route.id, PheromoneTrails.Step)),
            onClick --> (_ => Actions.assignTrailWorkers(route.id, PheromoneTrails.Step))
          ),
          button(
            typ := "button",
            className := "btn btn-outline-secondary",
            minHeight.px := 44,
            "Max",
            aria.label := s"Maximize trail workers at $siteLabel",
            disabled <-- snapshotSignal
              .map(data => !PheromoneTrails.canAdjust(data, route.id, PheromoneTrails.Step)),
            onClick --> (_ => Actions.maximizeTrail(route.id))
          ),
        ),
        actionCosts(
          Val(ActionCost.empty),
          antsSignal.combineWith(explorationSignal).map { case (ants, data) =>
            val current = PheromoneTrails.target(data, route.id)
            val available = PheromoneTrails.scoutsAvailableFor(ants, data, route.id)
            val next = PheromoneTrails.nextTarget(data, route.id)
            List(
              ActionRequirement(
                ActionBlockers.Kind.Scouts,
                available,
                PheromoneTrails.requiredScouts(next),
                isCost = true
              )
            ) ++
              Option.when(current < PheromoneTrails.Capacity)(
                ActionRequirement(
                  ActionBlockers.Kind.Workers,
                  ants.availableWorkersCount,
                  next - current,
                  isCost = true
                )
              )
          }
        ),
        div(
          className := "trail-assignment-blocker small text-danger",
          child.text <-- snapshotSignal.map { data =>
            if (PheromoneTrails.canAdjust(data, route.id, PheromoneTrails.Step)) ""
            else if (PheromoneTrails.target(data.exploration, route.id) >= PheromoneTrails.Capacity)
              "Trail crew full"
            else if (
              data.ants.availableWorkersCount < PheromoneTrails.nextTarget(
                data.exploration,
                route.id
              ) - PheromoneTrails.target(data.exploration, route.id)
            )
              s"Needs ${data.ants.availableWorkersLabel}"
            else "Needs scouts"
          }.distinct
        ),
        activityStatus(
          snapshotSignal.map(data =>
            PheromoneTrails
              .forecast(
                data.ants,
                data.exploration,
                data.upgrades,
                data.basicResources,
                data.statistics
              )
              .find(_.destination == route.id)
              .map(_.status)
              .getOrElse("No workers assigned")
          ),
          "trail-status small"
        ),
      )
    def workerPicker(route: ExplorationDestination) = {
      val fitted = snapshotSignal.map { data =>
        if (RaidProgression.isRaid(route))
          Option.when(data.ants.availableWorkersCount >= route.minimumWorkers)(
            ExplorationProgression.selectedWorkers(
              ExplorationProgression.MaxWorkers,
              data.ants.availableWorkersCount
            )
          )
        else ExplorationHelper.fitCrew(data, route)
      }.distinct
      div(
        className := "site-worker-controls my-2",
        div(
          className := "explore-control-row",
          ResourceIcons.icon(ResourceIcons.Workers),
          button(
            className := "btn btn-outline-secondary",
            typ := "button",
            aria.label := "Decrease collection workers",
            "−5",
            disabled <-- workers.map(_ <= ExplorationProgression.MinWorkers),
            onClick --> (_ =>
              useSignalValue[Long](
                workers,
                n =>
                  requestedWorkers.set(
                    Math
                      .max(ExplorationProgression.MinWorkers, n - ExplorationProgression.WorkerStep)
                  )
              )
            )
          ),
          input(
            idAttr := "map-worker-count",
            aria.label := "Collection crew",
            className := "form-control",
            typ := "number",
            inputMode := "numeric",
            minAttr := "5",
            stepAttr := "5",
            maxAttr <-- availableWorkersCountSignal.map(n =>
              (ExplorationProgression
                .selectedWorkers(ExplorationProgression.MaxWorkers, n) / u).toString
            ),
            disabled <-- availableWorkersCountSignal.map(_ < ExplorationProgression.MinWorkers),
            value <-- workers.map(n => (n / u).toString),
            onChange --> (event => {
              val field = event.target.asInstanceOf[HTMLInputElement]
              useSignalValue[Long](
                availableWorkersCountSignal,
                available => {
                  val count = ExplorationProgression
                    .selectedWorkers(field.value.toLongOption.getOrElse(5L) * u, available)
                  field.value = (count / u).toString
                  requestedWorkers.set(count)
                }
              )
            })
          ),
          button(
            className := "btn btn-outline-secondary",
            typ := "button",
            aria.label := "Increase collection workers",
            "+5",
            disabled <-- workers.combineWith(availableWorkersCountSignal).map {
              case (count, available) =>
                count >= ExplorationProgression
                  .selectedWorkers(ExplorationProgression.MaxWorkers, available)
            },
            onClick --> (_ =>
              useSignalValue[Long](
                workers,
                n =>
                  requestedWorkers.set(
                    Math
                      .min(ExplorationProgression.MaxWorkers, n + ExplorationProgression.WorkerStep)
                  )
              )
            )
          ),
          button(
            className := "btn btn-outline-secondary",
            typ := "button",
            "Max",
            disabled <-- fitted.combineWith(workers).map { case (crew, current) =>
              crew.forall(_ == current)
            },
            onClick --> (_ => useSignalValue[Option[Long]](fitted, _.foreach(requestedWorkers.set)))
          ),
          span(
            className := "explore-duration",
            prettyTimeFromTicks(ExplorationProgression.duration(route, 0))
          ),
        ),
      )
    }
    def haul(
        route: ExplorationDestination,
        siteLabel: String
    ): ReactiveHtmlElement[HTMLDivElement] = {
      val resource = ExplorationHelper.resource(route)
      val resourceIcon = ResourceIcons.forLabel(resource)
      val noSpace =
        snapshotSignal.map(data => ExplorationHelper.free(data, resource) == 0L).distinct
      val raid = RaidProgression.isRaid(route)
      val useTrail = antsSignal.map(ants => !raid && ants.lineage.sharedPaths).distinct
      div(
        className := "site-haul explore-action-card",
        div(
          className := "explore-control-row justify-content-between",
          div(
            className := "map-action-title",
            resourceIcon.fold(MapIcons("collect"))(MapIcons.resource),
            b(
              child.text <-- useTrail.map(trail =>
                if (raid) "Raid" else if (trail) "Collect Trail" else "Collect"
              )
            ),
          ),
          span(
            className := "explore-remaining",
            exploreAmount(
              resourceIcon,
              explorationSignal.map(data =>
                s"${prettyNumberStr(ExplorationMap.remaining(data, route.id))} $resource remaining"
              )
            )
          )
        ),
        child <-- useTrail.map { trail =>
          if (trail) trailControls(route, siteLabel)
          else
            div(
              workerPicker(route),
              if (RaidProgression.isRaid(route))
                div(
                  className := "text-danger raid-risk",
                  child.text <-- workers.map(RaidProgression.risk)
                )
              else emptyNode,
              if (RaidProgression.isRaid(route))
                div(
                  className := "text-danger raid-aging small",
                  child.text <-- antsSignal.combineWith(currentTickSignal, workers).map {
                    case (ants, tick, count) => RaidProgression.ageWarning(ants, tick, count, 0)
                  }
                )
              else emptyNode,
              actionButton(
                descriptionSignal = Val(None),
                name = route.actionName,
                accessibleName = Some(route.actionName),
                showDetails = false,
                buttonContent = Some(
                  span(
                    span(
                      display <-- noSpace.map(full => if (full) "" else "none"),
                      s"No space for $resource"
                    ),
                    span(
                      className := "explore-launch-label",
                      display <-- noSpace.map(full => if (full) "none" else ""),
                      if (RaidProgression.isRaid(route)) "Raid · " else "Collect ",
                      exploreAmount(
                        resourceIcon,
                        snapshotSignal
                          .combineWith(workers)
                          .map { case (data, count) =>
                            ExplorationHelper.haulPreview(data, count, route)
                          }
                          .distinct
                      )
                    )
                  )
                ),
                enabledSignal = snapshotSignal.combineWith(workers).map { case (data, count) =>
                  ExplorationHelper.canStart(data, count, route)
                },
                costSignal = workers.map(ExplorationHelper.cost(_, route)),
                bonusSignal = Val(ActionBonus.empty),
                requirementsSignal = workers
                  .combineWith(explorationSignal, upgradesSignal, availableScoutsSignal)
                  .map { case (count, data, upgrades, scouts) =>
                    List(
                      ActionRequirement(
                        ActionBlockers.Kind.MissionSlots,
                        Math
                          .max(
                            0,
                            ExplorationProgression
                              .maxParties(data, upgrades) - data.explorationParties.size
                          )
                          .toLong * u
                      )
                    ) ++
                      Option.when(count < route.minimumWorkers)(
                        ActionRequirement(
                          ActionBlockers.Kind.PartyWorkers,
                          count,
                          route.minimumWorkers
                        )
                      ) ++
                      Option.when(route.scouts > 0L)(
                        ActionRequirement(
                          ActionBlockers.Kind.ScoutGuide,
                          scouts,
                          route.scouts,
                          isCost = true
                        )
                      )
                  },
                onClickAction = _ => useSignalValue[Long](workers, Actions.explore(_, route)),
              ).amend(className := "col-12"),
            )
        },
      )
    }
    def relocateAphids: ReactiveHtmlElement[HTMLDivElement] = div(
      className := "aphid-relocation explore-action-card",
      div(
        className := "explore-control-row justify-content-between",
        b(className := "map-action-title", MapIcons("collect"), "Relocate Aphids"),
        span(
          className := "explore-duration",
          s"${prettyTimeFromTicks(AphidRelocation.Duration)} · +${AphidRelocation.Batch} aphids"
        )
      ),
      div(
        className := "aphid-housing small mb-1",
        child.text <-- nestSignal.combineWith(explorationSignal).map { case (nest, data) =>
          val incoming = AphidRelocation.reserved(data)
          s"${nest.aphids}/${AphidHusbandry.housing(nest)} aphids" + (if (incoming > 0L)
                                                                        s" · $incoming returning"
                                                                      else "")
        }
      ),
      actionButton(
        name = "Relocate Aphids",
        enabledSignal = snapshotSignal.map(AphidRelocation.canStart),
        descriptionSignal = Val(None),
        showDetails = false,
        costSignal = Val(AphidRelocation.Cost),
        bonusSignal = Val(ActionBonus.empty),
        requirementsSignal = snapshotSignal.map { data =>
          List(
            ActionRequirement(
              ActionBlockers.Kind.Scouts,
              ScoutProgression.available(data.ants, data.exploration),
              AphidRelocation.Scouts,
              isCost = true
            ),
            ActionRequirement(
              ActionBlockers.Kind.AphidPlaces,
              AphidRelocation.free(data.nestAttributes, data.exploration) * u,
              AphidRelocation.Batch * u,
              isCost = true
            ),
            ActionRequirement(
              ActionBlockers.Kind.MissionSlots,
              Math
                .max(
                  0,
                  ExplorationProgression.maxParties(
                    data.exploration,
                    data.upgrades
                  ) - data.exploration.explorationParties.size
                )
                .toLong * u,
              isCost = true
            )
          )
        },
        onClickAction = _ => Actions.relocateAphids(),
      ).amend(className := "col-12"),
    )
    def sitePanel(id: String): ReactiveHtmlElement[HTMLDivElement] = {
      if (id == "surroundings")
        div(
          className := "map-site-card card p-3",
          h5("Nest surroundings"),
          p(child.text <-- explorationSignal.combineWith(antsSignal).map { case (data, ants) =>
            s"${data.revealedSites} / ${ExplorationMap.availableSites(ants).size} hexagons revealed"
          }),
          child.maybe <-- explorationSignal
            .combineWith(antsSignal)
            .map { case (data, ants) =>
              ExplorationMap.hasUnrevealed(ants, data)
            }
            .distinct
            .map(more => Option.when(more)(scoutAction(id))),
          child.maybe <-- explorationSignal
            .combineWith(antsSignal)
            .map { case (data, ants) =>
              !ExplorationMap.hasUnrevealed(ants, data)
            }
            .distinct
            .map(done => Option.when(done)(span("Current range mapped"))),
        )
      else {
        val site = ExplorationMap.site(id)
        val unlockLabel: String = DiscoveryProgression.all
          .find(_.destination == id)
          .map(d => s"3 searches: ${d.title} research")
          .getOrElse("")
        div(
          className := "map-site-card",
          h5(site.label),
          if (ExplorationMap.outerSites.exists(_.id == id))
            div(className := "site-unlock small mb-2", unlockLabel)
          else emptyNode,
          div(
            className := "explore-action-card",
            div(
              className := "explore-control-row justify-content-between",
              b(className := "map-action-title", MapIcons("study"), "Search"),
              span(
                className := "site-knowledge explore-remaining",
                exploreAmount(
                  Some(ResourceIcons.Knowledge),
                  explorationSignal.map(data =>
                    s"${prettyNumberStr(ExplorationMap.knowledgeRemaining(data, id))} knowledge remaining"
                  )
                )
              )
            ),
            child.maybe <-- explorationSignal
              .map(data => ExplorationMap.studyReward(data, id) > 0L)
              .distinct
              .map(more => Option.when(more)(scoutAction(id))),
            surveyOrderControls(id)
          ),
          site.routes.flatMap(route => ExplorationDestination.all.find(_.id == route)).map {
            route =>
              child.maybe <-- snapshotSignal
                .map(data => routeAvailable(route, data))
                .distinct
                .map(available => Option.when(available)(haul(route, site.label)))
          },
          if (id == "woodland-edge")
            child.maybe <-- snapshotSignal
              .map(AphidRelocation.visible)
              .distinct
              .map(visible => Option.when(visible)(relocateAphids))
          else emptyNode,
          child.maybe <-- explorationSignal
            .map(data => ExplorationMap.exhausted(data, id))
            .distinct
            .map(done => Option.when(done)(p("Site exhausted"))),
        )
      }
    }
    div(
      className := "row exploration-layout hex-exploration",
      UiPreferences.resets --> (_ => selected.set("surroundings")),
      selected.signal.changes --> { id =>
        if (id == "surroundings") UiPreferences.remove("explore.site")
        else UiPreferences.set("explore.site", id)
      },
      onMountCallback { _ =>
        useSignalValue[AllData](
          snapshotSignal,
          data => {
            val saved = UiPreferences
              .get("explore.site")
              .filter(validSelection(_, data.exploration, data.ants))
              .getOrElse("surroundings")
            selected.set(saved)
          }
        )
      },
      explorationSignal.combineWith(antsSignal.map(_.lineage).distinct).changes --> {
        case (data, lineage) =>
          if (!validSelection(selected.now(), data, AntsData(lineage = lineage)))
            selected.set("surroundings")
      },
      div(
        className := "col-12 p-3 explore-map-section",
        div(
          className := "hex-map",
          className("expanded") <-- antsSignal.map(_.lineage.beyondWoodland),
          styleAttr <-- antsSignal
            .map(_.lineage.beyondWoodland)
            .distinct
            .map(expanded =>
              s"--hex-width:${mapHexWidth(expanded)}%;--hex-height:${mapHexHeight(expanded)}%"
            ),
          role := "group",
          aria.label := "Exploration map",
          button(
            className := "map-hex nest-hex",
            typ := "button",
            dataAttr("q") := "0",
            dataAttr("r") := "0",
            left.percent := 50,
            top.percent <-- antsSignal.map(a => mapCenterY(a.lineage.beyondWoodland)),
            aria.label := "Nest surroundings",
            aria.pressed <-- selected.signal.map(id => (id == "surroundings").toString),
            MapIcons("nest"),
            span("Nest"),
            small(
              className := "map-state",
              title <-- feedback("surroundings").map(_.label),
              child.text <-- feedback("surroundings").map(f =>
                f.percent.map(p => s"$p%").getOrElse("")
              )
            ),
            mapProgress("surroundings"),
            onClick --> (_ => selected.set("surroundings"))
          ),
          children <-- antsSignal.map(_.lineage.beyondWoodland).distinct.map { expanded =>
            ExplorationMap
              .availableSites(AntsData(lineage = Lineage(beyondWoodland = expanded)))
              .map { site =>
                val actions = hexActions(site)
                button(
                  className := "map-hex",
                  typ := "button",
                  dataAttr("site") := site.id,
                  dataAttr("q") := site.q.toString,
                  dataAttr("r") := site.r.toString,
                  left.percent := 50.0 + .75 * mapHexWidth(expanded) * site.q,
                  top.percent := mapCenterY(expanded).toDouble + mapHexHeight(
                    expanded
                  ) * (site.r + site.q / 2.0),
                  disabled <-- explorationSignal
                    .map(data => !ExplorationMap.revealed(data, site.id)),
                  aria.label <-- actions
                    .combineWith(feedback(site.id))
                    .map {
                      case (_, state) if state.kind == "unknown" => "Unexplored hexagon"
                      case (items, state)                        =>
                        val status = Option.when(state.percent.isDefined || state.kind == "trail")(
                          state.label
                        )
                        (site.label :: (items.map(_.label) ++ status)).mkString(", ")
                    }
                    .distinct,
                  dataAttr("activity") <-- feedback(site.id).map(_.kind),
                  aria.pressed <-- selected.signal.map(id => (id == site.id).toString),
                  className <-- explorationSignal.map(data =>
                    if (!ExplorationMap.revealed(data, site.id)) "unexplored"
                    else if (ExplorationMap.exhausted(data, site.id)) "exhausted"
                    else "revealed"
                  ),
                  span(
                    className := "map-hex-actions",
                    children <-- actions
                      .map(
                        _.map(item => item.resource.fold(MapIcons(item.icon))(MapIcons.resource))
                      )
                  ),
                  small(
                    className := "map-state",
                    title <-- feedback(site.id).map(_.label),
                    child.text <-- feedback(site.id).map(f =>
                      f.percent
                        .map(p => s"$p%")
                        .getOrElse(
                          if (f.kind == "trail") "Trail" else ""
                        )
                    )
                  ),
                  mapProgress(site.id),
                  onClick --> (_ => selected.set(site.id)),
                )
              }
          },
        ),
        div(
          className := "map-action-legend small mb-3",
          List(
            "study" -> "Search",
            "fog" -> "Unexplored",
            "exhausted" -> "Exhausted"
          ).map { case (icon, label) => span(MapIcons(icon), label) },
          span(MapIcons.resource(ResourceIcons.Protein), "Collect resource"),
          child.maybe <-- snapshotSignal
            .map(AphidRelocation.visible)
            .distinct
            .map(visible => Option.when(visible)(span(MapIcons("collect"), "Relocate aphids")))
        ),
        div(
          className := "visually-hidden",
          role := "status",
          child.text <-- selected.signal.distinct.changes.map(id =>
            if (id == "surroundings") "Surroundings selected"
            else s"${ExplorationMap.site(id).label} selected"
          )
        ),
        child <-- selected.signal.map(sitePanel),
      ),
      child.maybe <-- ifUnlockedOpt(
        explorationSignal.map(e =>
          CarcassProgression.enabled &&
            (e.discoveredCarcasses.nonEmpty || e.retrievals.nonEmpty || e.carcasses.nonEmpty)
        )
      ) {
        div(
          className := "col-12 px-3 py-2 carcass-panel",
          h5("Temporary protein"),
          children <-- explorationSignal.map(_.discoveredCarcasses.zipWithIndex.map {
            case (carcass, index) =>
              div(
                className := "card p-2 my-2 discovered-carcass",
                b("Dead insect"),
                div(
                  ResourceIcons.icon(ResourceIcons.Protein),
                  s" Up to ${prettyNumberStr(carcass.proteinReward)} protein"
                ),
                carcass.pickupDeadline.map { deadline =>
                  div(
                    "Send carriers within ",
                    child.text <-- currentTickSignal.map(tick =>
                      prettyTimeFromTicks(Math.max(0L, deadline - tick))
                    )
                  )
                },
                child.maybe <-- snapshotSignal
                  .map(_.basicResources.protein.freeSpace == 0L)
                  .distinct
                  .map { full =>
                    Option.when(full)(div(className := "small text-danger", "Protein storage full"))
                  },
                div(
                  className := "row",
                  actionButton(
                    name = "Retrieve Carcass",
                    requirementsSignal = explorationSignal
                      .combineWith(nestSignal)
                      .map { case (exploration, nest) =>
                        List(
                          ActionRequirement(
                            ActionBlockers.Kind.CarcassSlots,
                            Math.max(
                              0L,
                              nest.maxCarcasses.toLong - CarcassProgression.occupiedSlots(
                                exploration
                              )
                            ) * u
                          )
                        )
                      }
                      .distinct,
                    enabledSignal =
                      snapshotSignal.map(data => CarcassProgression.canRetrieve(data, carcass)),
                    descriptionSignal = Val(
                      Some(
                        div(
                          s"${prettyTimeFromTicks(carcass.retrievalTicks)} · ",
                          prettyNumberInt(carcass.requiredWorkers),
                          " carriers"
                        )
                      )
                    ),
                    costSignal = Val(ActionCost(idleWorkers = carcass.requiredWorkers)),
                    bonusSignal = Val(ActionBonus.empty),
                    onClickAction = _ => Actions.retrieveCarcass(index),
                  ),
                ),
              )
          }),
          children <-- explorationSignal.map(_.retrievals.map { retrieval =>
            div(
              className := "card p-2 my-2 carcass-retrieval",
              b("Returning: ", prettyNumberInt(retrieval.carcass.requiredWorkers), " carriers"),
              child.text <-- currentTickSignal.map(tick =>
                prettyTimeFromTicks(Math.max(0L, retrieval.targetTick - tick))
              ),
            )
          }),
          infoHeading(
            "Carcass storage",
            div("Returning parties reserve a slot. Protein is limited by free storage on arrival."),
            preferenceId = "explore.carcass-storage"
          ),
          small(
            className := "text-body-secondary carcass-capacity",
            child.text <-- explorationSignal
              .combineWith(nestSignal)
              .map { case (exploration, nest) =>
                s"${CarcassProgression.occupiedSlots(exploration)} / ${nest.maxCarcasses}"
              }
          ),
          div(
            className := "text-body-secondary carcass-storage-summary",
            child.text <-- explorationSignal.map(data =>
              s"${data.carcasses.size} stored · ${data.retrievals.size} returning"
            ),
          ),
          children <-- explorationSignal.map { exploration =>
            if (exploration.carcasses.isEmpty) Seq(p("No carcasses at home."))
            else
              exploration.carcasses.map { carcass =>
                div(
                  className := "card p-2 my-2 stored-carcass",
                  b("Dead insect"),
                  div(
                    s"Sugar remaining: ${prettyNumberStr(carcass.foodRemaining)} / ${prettyNumberStr(carcass.totalFood)}"
                  ),
                  div(
                    className := "progress my-2",
                    div(
                      className := "progress-bar",
                      role := "progressbar",
                      aria.label := "Carcass sugar remaining",
                      width.percent := (100.0 * carcass.foodRemaining / carcass.totalFood)
                    )
                  ),
                )
              }
          },
        )
      },
    )
  }

}
