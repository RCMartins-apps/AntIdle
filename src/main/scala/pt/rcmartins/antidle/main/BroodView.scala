package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom.{svg => _, _}
import pt.rcmartins.antidle.game.Constants._
import pt.rcmartins.antidle.game.ActionBlockers.{Requirement => ActionRequirement}
import pt.rcmartins.antidle.game.UINumbersUtils._
import pt.rcmartins.antidle.game.UIUtils._
import pt.rcmartins.antidle.game.Utils._
import pt.rcmartins.antidle.game._
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType
import pt.rcmartins.antidle.model._

private[main] object BroodView {
  import MainForm.{
    actionAmountControl,
    actionButton,
    actionFact,
    broodMultiplier,
    detailsTag,
    modifiersMultiplierSignal,
    rememberDetails,
    summaryTag,
    workerCasteIcon
  }

  private def queenRoutineControls(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] = {
    def update(change: QueenRoutine => QueenRoutine): Unit =
      useSignalValue[AntsData](
        antsSignal,
        ants => {
          val next = change(ants.queenRoutine)
          Actions.configureQueenRoutine(next.enabled, next.targetWorkers, next.sugarReserve)
        }
      )
    div(
      className := "queen-routine mb-3",
      child.maybe <-- antsSignal.map(_.agingJobVacancies).distinct.map { vacancies =>
        Option.when(vacancies.nonEmpty) {
          div(
            className := "aging-job-replacements small mb-2",
            span(
              "Awaiting workers: " + vacancies
                .map { case (task, amount) => s"${amount / u} ${task.name}" }
                .mkString(" · ")
            ),
            button(
              className := "btn btn-outline-secondary btn-sm ms-2",
              typ := "button",
              minHeight.px := 44,
              "Cancel replacements",
              onClick --> (_ => Actions.cancelAgingJobReplacements())
            ),
          )
        }
      },
      label(
        className := "queen-routine-toggle",
        input(
          idAttr := "queen-routine-enabled",
          typ := "checkbox",
          className := "form-check-input me-2",
          checked <-- antsSignal.map(_.queenRoutine.enabled).distinct,
          onChange.mapToChecked --> (enabled => update(_.copy(enabled = enabled))),
        ),
        "Automatic worker eggs",
      ),
      div(
        className := "row g-2 mt-1",
        div(
          className := "col-6",
          label(forId := "queen-routine-target", "Target workers"),
          input(
            idAttr := "queen-routine-target",
            typ := "number",
            inputMode := "numeric",
            minAttr := "0",
            maxAttr := "1000000",
            className := "form-control",
            value <-- antsSignal.map(_.queenRoutine.targetWorkers.toString).distinct,
            onChange.mapToValue --> (value =>
              update(_.copy(targetWorkers = value.toIntOption.getOrElse(0)))
            ),
          ),
        ),
        div(
          className := "col-6",
          label(forId := "queen-routine-reserve", "Sugar reserve"),
          input(
            idAttr := "queen-routine-reserve",
            typ := "number",
            inputMode := "numeric",
            minAttr := "0",
            maxAttr := "1000000000",
            className := "form-control",
            value <-- antsSignal.map(a => (a.queenRoutine.sugarReserve / u).toString).distinct,
            onChange.mapToValue --> (value =>
              update(
                _.copy(sugarReserve =
                  Math.max(0L, Math.min(1000000000L, value.toLongOption.getOrElse(0L))) * u
                )
              )
            ),
          ),
        ),
      ),
      div(
        className := "queen-routine-status small",
        child.text <-- antsSignal.combineWith(nestSignal, sugarSignal).map {
          case (ants, nest, sugar) => AutomaticBrood.status(ants, nest, sugar.amount)
        }
      ),
    )
  }

  private val broodRequirementsSignal: Signal[List[ActionRequirement]] =
    antsSignal
      .combineWith(nestSignal)
      .map { case (ants, nest) =>
        List(
          ActionRequirement(
            ActionBlockers.Kind.BroodPlaces,
            BroodProgression.openPlaces(ants, nest).toLong * u
          ),
          ActionRequirement(
            ActionBlockers.Kind.ColonySlots,
            BroodProgression.availableColonySlots(ants, nest)
          ),
        )
      }
      .distinct

  def adultUpkeep(kind: String): ReactiveHtmlElement[HTMLDivElement] = {
    val perTick = balance.PopulationBalance.adult(kind).upkeepPerTick
    div(
      className := "action-detail-row",
      b("Adult upkeep: "),
      span(
        className := "d-inline-flex align-items-center",
        ResourceIcons.icon(ResourceIcons.Sugar),
        s"${resourceRateStr(perTick * TicksPerSecond)} sugar/s per ant"
      )
    )
  }

  // Related actions share fields and order; values come from the gameplay model.
  private def eggDescription(kind: String): ReactiveHtmlElement[HTMLDivElement] = {
    val brood =
      AntBrood.Developing(0L, kind, development = Some(balance.PopulationBalance.development(kind)))
    div(
      className := "egg-description text-start",
      div(
        className := "action-detail-row",
        b("Laying time: "),
        child.text <-- antsSignal
          .combineWith(nestSignal, upgradesSignal)
          .map { case (ants, nest, upgrades) =>
            prettyTimeFromTicks(
              if (kind == EmergencyRecovery.Kind) EmergencyRecovery.layingTime(ants, nest, upgrades)
              else BroodProgression.interval(ants, nest, upgrades)
            )
          }
          .distinct
      ),
      actionFact("Base care time", prettyTimeFromTicks(brood.totalCare / u)),
      div(
        className := "action-detail-row",
        b("Larval care: "),
        if (brood.small) span("No resources.")
        else
          span(
            className := "d-inline-flex flex-wrap gap-2",
            span(
              ResourceIcons.icon(ResourceIcons.Sugar),
              s"${prettyNumberStr(brood.profile.sugar)} sugar"
            ),
            span(
              ResourceIcons.icon(ResourceIcons.Protein),
              s"${prettyNumberStr(brood.profile.protein)} protein per egg"
            )
          )
      ),
      adultUpkeep(kind),
    )
  }

  def render(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] = {
    def eggCounts(
        scout: Boolean,
        customKind: Option[String] = None
    ): ReactiveHtmlElement[HTMLSpanElement] = {
      val counts = antsSignal.map { ants =>
        val small = !ants.standardWorkersUnlocked
        val brood = ants.eggsAndLarvae.count {
          case b: AntBrood.Developing =>
            customKind.fold(
              if (scout) b.kind == "scout"
              else if (small) b.small
              else !b.small && b.kind != "scout" && !b.kind.startsWith("custom-")
            )(_ == b.kind)
          case _: AntBrood.ScoutEgg => scout && customKind.isEmpty
          case _                    => customKind.isEmpty && !scout && !small
        }
        val adults = customKind.fold(
          if (scout) ants.scouts else if (small) ants.smallWorkers else ants.workers
        )(kind => ants.customWorkers.getOrElse(kind, Nil).map(_.count).sum * u)
        (
          if (customKind.nonEmpty) 0 else if (scout) ants.scoutEggOrders.size else ants.eggOrders,
          brood,
          adults
        )
      }.distinct
      span(
        className := "brood-action-counts",
        title <-- counts.map { case (ordered, brood, adults) =>
          s"Ordered: $ordered · Brood: $brood · Adults: ${adults / u}"
        },
        span(
          className := "egg-count-ordered",
          span(
            className := "resource-icon",
            aria.hidden := true,
            svg.svg(svg.viewBox := "0 0 24 24", svg.path(svg.d := "M4 5h16M4 12h16M4 19h16"))
          ),
          span(className := "visually-hidden", "Ordered: "),
          child.text <-- counts.map(c => prettyNumberStr(c._1.toLong * u))
        ),
        span(
          className := "egg-count-brood",
          ResourceIcons.icon(ResourceIcons.Eggs),
          span(className := "visually-hidden", "Brood: "),
          child.text <-- counts.map(c => prettyNumberStr(c._2.toLong * u))
        ),
        span(
          className := "egg-count-adults",
          if (scout) ResourceIcons.icon(ResourceIcons.Scouts) else workerCasteIcon,
          span(className := "visually-hidden", "Adults: "),
          child.text <-- counts.map(c => prettyNumberStr(c._3))
        ),
      )
    }

    val scoutOrdersVisible = antsSignal
      .combineWith(nestSignal)
      .map { case (ants, nest) =>
        ants.standardWorkersUnlocked && nest.chambers.nurseryChamber.level > 0
      }
      .distinct
    val broodPriorityVisible = nestSignal.map(BroodProgression.priorityAvailable).distinct

    div(
      className := "col-12 nest-brood",
      display <-- unlocksSignal.map(u => if (u.actions.canLayEggs) "block" else "none"),
      child.maybe <-- sugarSignal.combineWith(TickCalculator.sugarTickGain.sum).map {
        case (sugar, net) =>
          Option.when(net < 0L && sugar.amount < -net) {
            div(
              className := "starvation-warning text-danger small mb-2",
              b("Colony is starving"),
              s" · Sugar deficit: ${resourceRateStr(-net * TicksPerSecond)}/s"
            )
          }
      },
      div(
        className := "brood-counts mb-2",
        div(
          className := "brood-order-count",
          span(className := "small text-body-secondary", "Egg orders"),
          div(
            className := "brood-order-types",
            span(
              className := "brood-worker-orders",
              role := "img",
              title <-- antsSignal
                .map(a =>
                  if (a.standardWorkersUnlocked) "Worker egg orders"
                  else "Small worker egg orders"
                )
                .distinct,
              aria.label <-- antsSignal
                .map(a =>
                  s"${a.eggOrders} ${if (a.standardWorkersUnlocked) "worker" else "small worker"} egg orders"
                )
                .distinct,
              workerCasteIcon,
              b(
                child.text <-- antsSignal
                  .map(ants => prettyNumberStr(ants.eggOrders.toLong * u))
                  .distinct
              )
            ),
            child.maybe <-- scoutOrdersVisible.map(show =>
              Option.when(show)(
                span(
                  className := "brood-scout-orders",
                  role := "img",
                  title := "Scout egg orders",
                  aria.label <-- antsSignal
                    .map(a => s"${a.scoutEggOrders.size} scout egg orders")
                    .distinct,
                  ResourceIcons.icon(ResourceIcons.Scouts),
                  b(
                    child.text <-- antsSignal
                      .map(ants => prettyNumberStr(ants.scoutEggOrders.size.toLong * u))
                      .distinct
                  )
                )
              )
            ),
          ),
        ),
        div(
          className := "brood-place-count",
          span(className := "small text-body-secondary", "Brood places"),
          b(
            child.text <-- antsSignal
              .combineWith(nestSignal)
              .map { case (ants, nest) =>
                s"${prettyNumberStr(BroodProgression.occupiedPlaces(ants).toLong * u)}/${prettyNumberStr(BroodProgression.usablePlaces(nest).toLong * u)}"
              }
              .distinct
          )
        ),
        child.maybe <-- antsSignal
          .map(_.queuedEggs > 0)
          .distinct
          .map(hasOrders =>
            Option.when(hasOrders)(
              button(
                className := "btn btn-outline-danger brood-cancel-orders",
                typ := "button",
                aria.label := "Cancel egg orders",
                title := "Cancel egg orders",
                span(className := "brood-cancel-icon", aria.hidden := true, "×"),
                span(className := "brood-cancel-label", "Cancel egg orders"),
                onClick --> (_ => Actions.cancelEggOrders())
              )
            )
          ),
      ),
      child.maybe <-- nestSignal
        .map(Midden.visible)
        .distinct
        .map(show =>
          Option.when(show) {
            val blocked = nestSignal
              .map(nest => Midden.blockedBroodPlaces(nest, BroodProgression.capacity(nest)))
              .distinct
            val flow = nestSignal
              .combineWith(antsSignal, TickCalculator.larvalFeedingCost)
              .map { case (nest, ants, cost) =>
                val current = Midden.stored(nest)
                (
                  current,
                  Midden.capacity(nest),
                  (Midden.nextRefuse(ants, nest, cost.sugar) - current) * TicksPerSecond
                )
              }
              .distinct
            div(
              className := "refuse-meter small mb-2",
              className("text-danger") <-- blocked.map(_ > 0),
              child.text <-- flow.combineWith(blocked).map {
                case (stored, capacity, rate, closed) =>
                  val places = if (closed == 1) "place" else "places"
                  val crowded = if (closed > 0) s" · $closed $places blocked" else ""
                  s"Waste ${prettyNumberStr(stored)}/${prettyNumberStr(capacity)} · ${signedRateStr(rate)}/s$crowded"
              }
            )
          }
        ),
      div(
        className := "brood-pipeline small mb-2", {
          val status = antsSignal
            .combineWith(
              nestSignal,
              resourcesSignal,
              upgradesSignal,
              explorationSignal,
              statisticsData.signal
            )
            .map { case (ants, nest, resources, upgrades, exploration, stats) =>
              BroodProgression.layingStatus(ants, nest, resources, upgrades, exploration, stats)
            }
            .distinct
          span(
            className := "activity-status",
            dataAttr("state") <-- status.map(ActivityStatus.kind).distinct,
            child <-- status
              .combineWith(
                antsSignal
                  .combineWith(nestSignal)
                  .map { case (a, nest) =>
                    a.layingBrood
                      .map(b => (b.kind == "scout", !b.small))
                      .getOrElse((BroodProgression.nextIsScout(a, nest), a.standardWorkersUnlocked))
                  }
                  .distinct
              )
              .map {
                case (label, scout, standard) if label.startsWith("Laying egg · ") =>
                  span(
                    className := "brood-next-egg",
                    "Laying ",
                    ResourceIcons.icon(
                      if (scout) ResourceIcons.Scouts
                      else ResourceIcons.forWorker(standard)
                    ),
                    span(
                      className := "visually-hidden",
                      if (scout) "scout" else if (standard) "worker" else "small worker"
                    ),
                    label.stripPrefix("Laying")
                  )
                case (label, scout, standard) if label.startsWith("Next egg in ") =>
                  span(
                    className := "brood-next-egg",
                    "Next ",
                    ResourceIcons.icon(
                      if (scout) ResourceIcons.Scouts
                      else ResourceIcons.forWorker(standard)
                    ),
                    span(
                      className := "visually-hidden",
                      if (scout) "scout" else if (standard) "worker" else "small worker"
                    ),
                    label.stripPrefix("Next")
                  )
                case (label, _, _) => span(label)
              }
          )
        }
      ),
      child.maybe <-- antsSignal
        .combineWith(sugarSignal)
        .map { case (ants, sugar) =>
          ants.standardWorkersUnlocked && EmergencyRecovery.needed(
            ants
          ) && sugar.amount >= EmergencyRecovery.EggCost
        }
        .distinct
        .map { needed =>
          Option.when(needed) {
            div(
              className := "emergency-recovery row mb-2",
              actionButton(
                name = "Raise Emergency Worker",
                detailsId = Some("brood.raise-emergency-worker"),
                enabledSignal = antsSignal.combineWith(sugarSignal).map { case (ants, sugar) =>
                  EmergencyRecovery.canRaise(ants, sugar.amount)
                },
                blockedReasonSignal = antsSignal
                  .map(ants => Option.when(ants.layingCooldown > 0L)("Queen is laying")),
                descriptionSignal = Val(Some(eggDescription(EmergencyRecovery.Kind))),
                costSignal = Val(ActionCost(sugar = EmergencyRecovery.EggCost)),
                bonusSignal = Val(ActionBonus.empty),
                onClickAction = _ => Actions.raiseEmergencyWorker(),
              ),
            )
          }
        },
      div(
        className := "row",
        child.maybe <-- ifUnlockedOpt(_.actions.canLayEggs) {
          val displayedBatch = modifiersMultiplierSignal
            .combineWith(antsSignal, nestSignal)
            .map { case (requested, ants, nest) =>
              Math.max(1, Actions.workerEggAmount(ants, nest, requested))
            }
            .distinct
          actionButton(
            name = LayEggAction,
            detailsId = Some("brood.raise-worker-egg"),
            progressBadge = Some(eggCounts(scout = false)),
            displayNameSignal = Some(
              antsSignal
                .map(_.standardWorkersUnlocked)
                .distinct
                .map(standard => if (standard) LayEggAction else "Raise Small Worker Egg")
            ),
            topLeftBadgeSignal = displayedBatch.map {
              case 1    => None
              case mult => Some(span(s"x$mult"))
            },
            enabledSignal = Actions.layEggActionEnabled,
            descriptionSignal = antsSignal
              .map(_.standardWorkersUnlocked)
              .distinct
              .map(standard => Some(eggDescription(if (standard) "worker" else "small"))),
            costSignal = displayedBatch.combineWith(antsSignal).map { case (mult, ants) =>
              ActionCost(sugar = mult * BroodProgression.eggCost(ants))
            },
            bonusSignal = Val(ActionBonus.empty),
            onClickAction = mult => Actions.layEggAction(mult),
            requirementsSignal =
              broodRequirementsSignal.map(_.filterNot(_.label == "brood places")),
            blockedReasonSignal = broodRequirementsSignal.map(
              _.find(_.kind == ActionBlockers.Kind.ColonySlots).flatMap(ActionBlockers.missing)
            ),
          )
        },
        child.maybe <-- ifUnlockedOpt(nestSignal.map(_.chambers.nurseryChamber.level > 0)) {
          val displayedBatch = modifiersMultiplierSignal
            .combineWith(antsSignal, nestSignal)
            .map { case (requested, ants, nest) =>
              Math.max(1, ScoutProgression.orderAmount(ants, nest, requested))
            }
            .distinct
          actionButton(
            name = "Raise Scout Egg",
            detailsId = Some("brood.raise-scout-egg"),
            progressBadge = Some(eggCounts(scout = true)),
            topLeftBadgeSignal =
              displayedBatch.map(amount => Option.when(amount > 1)(span(s"x$amount"))),
            enabledSignal = antsSignal
              .combineWith(nestSignal)
              .map { case (ants, nest) => ScoutProgression.canRaise(ants, nest) },
            descriptionSignal = Val(Some(eggDescription("scout"))),
            costSignal = displayedBatch.map(amount =>
              ActionCost(
                sugar = amount * ScoutProgression.eggCost.sugar,
                protein = amount * ScoutProgression.eggCost.protein
              )
            ),
            bonusSignal = Val(ActionBonus.empty),
            onClickAction = amount => Actions.raiseScout(amount),
            requirementsSignal =
              broodRequirementsSignal.map(_.filterNot(_.label == "brood places")),
            blockedReasonSignal = antsSignal.map(ants =>
              Option.when(!ants.standardWorkersUnlocked)("Requires Standard Worker Development")
            ),
          )
        },
      ),
      div(
        className := "row",
        balance.PopulationBalance.current.toSeq.sortBy(_._1).flatMap { case (kind, caste) =>
          caste.customWorker.map { custom =>
            child.maybe <-- snapshotSignal
              .map(data => BroodProgression.customEggCost(data, kind).nonEmpty)
              .distinct
              .map { visible =>
                Option.when(visible)(
                  actionButton(
                    name = s"Raise ${custom.name} Egg",
                    buttonContent = Some(
                      span(
                        ResourceIcons.icon(custom.icon match {
                          case "scout" => ResourceIcons.Scouts
                          case "egg"   => ResourceIcons.Eggs
                          case _       => ResourceIcons.Workers
                        }),
                        s" Raise ${custom.name} Egg"
                      )
                    ),
                    detailsId = Some("brood.raise-" + kind),
                    progressBadge = Some(eggCounts(scout = false, customKind = Some(kind))),
                    enabledSignal =
                      snapshotSignal.map(BroodProgression.payableCustomEgg(_, kind).nonEmpty),
                    descriptionSignal = Val(Some(eggDescription(kind))),
                    costSignal =
                      Val(ActionCost(sugar = custom.eggSugar, protein = custom.eggProtein)),
                    bonusSignal = Val(ActionBonus.empty),
                    onClickAction =
                      _ => actionUpdater.writer.onNext(BroodProgression.layCustom(_, kind)),
                  )
                )
              }
          }
        }
      ),
      div(
        className := "brood-options position-relative mt-2 border-top pt-1",
        detailsTag(
          className := "brood-options-details",
          rememberDetails("nest.brood.options"),
          summaryTag(className := "brood-summary", minHeight.px := 44, "Brood options"),
          actionAmountControl("brood-action-amount", broodMultiplier),
          child.maybe <-- broodPriorityVisible.map(available =>
            Option.when(available)(
              div(
                className := "d-flex align-items-center justify-content-between gap-2 mb-2",
                label(forId := "brood-priority", "Brood/Egg priority"),
                select(
                  idAttr := "brood-priority",
                  className := "form-select w-auto",
                  minHeight.px := 44,
                  BroodPriority.choices.map(priority =>
                    option(value := priority.toString, priority.label)
                  ),
                  value <-- antsSignal.map(_.broodPriority.toString).distinct,
                  onChange.mapToValue --> (selected =>
                    BroodPriority.choices
                      .find(_.toString == selected)
                      .foreach(Actions.setBroodPriority)
                  ),
                ),
              )
            )
          ),
          child.maybe <-- ifUnlockedOpt(
            upgradesSignal.map(_(UpgradeType.QueensRoutine).unlocked)
          ) {
            queenRoutineControls
          },
        ),
        child.maybe <-- ifUnlockedOpt(antsSignal.map(_.ages.active).distinct) {
          val forecast = antsSignal
            .combineWith(currentTickSignal)
            .map { case (ants, tick) =>
              val counts = PopulationAging.forecast(ants, tick)
              List(
                (ResourceIcons.Workers, "workers", counts.workers),
                (ResourceIcons.Scouts, "scouts", counts.scouts)
              ) ++ Option.when(ants.smallWorkers > 0L)(
                (ResourceIcons.SmallWorkers, "small workers", counts.smallWorkers)
              ) ++ Option.when(ants.repletes > 0L)(
                (ResourceIcons.Repletes, "repletes", counts.repletes)
              )
            }
            .distinct
          div(
            className := "colony-aging d-flex flex-wrap align-items-center gap-2 small",
            span(
              child.text <-- antsSignal.map { ants =>
                if (ants.taskWorkers(AntTask.TerritoryForager) > 0L) "Home aging · Next 5m"
                else "Aging · Next 5m"
              }.distinct
            ),
            children <-- forecast.map(_.map { case (icon, caste, count) =>
              val label = s"$count ${if (count == 1L) caste.stripSuffix("s") else caste}"
              span(
                className := "d-inline-flex align-items-center gap-1",
                role := "img",
                aria.label := label,
                title := label,
                ResourceIcons.icon(icon),
                span(className := (if (count > 0L) "text-danger fw-bold" else ""), count.toString)
              )
            })
          )
        },
      ),
    )
  }

}
