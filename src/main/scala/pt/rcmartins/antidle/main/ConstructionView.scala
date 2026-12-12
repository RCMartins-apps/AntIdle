package pt.rcmartins.antidle.main

import com.raquo.laminar.api.L.{u => _, _}
import com.raquo.laminar.nodes.ReactiveHtmlElement
import org.scalajs.dom
import org.scalajs.dom.{HTMLButtonElement, HTMLDivElement}
import pt.rcmartins.antidle.game._
import pt.rcmartins.antidle.game.UINumbersUtils._
import pt.rcmartins.antidle.game.Utils._
import pt.rcmartins.antidle.model.{ActionBonus, ActionCost, BuildTask}
import pt.rcmartins.antidle.model.Chamber.ChamberType
import pt.rcmartins.antidle.model.UpgradesData.UpgradeType

import scala.scalajs.concurrent.JSExecutionContext.queue

private[main] object ConstructionView {
  import MainForm.{actionButton, actionCosts, actionDetails, infoDetails}

  def buildQueue(panelWidth: Int): ReactiveHtmlElement[HTMLDivElement] = {
    def buildTaskName(
        buildTask: BuildTask,
        index: Int,
        size: Int
    ): ReactiveHtmlElement[HTMLDivElement] = {
      def moveButton(direction: String, arrow: String, offset: Int) = {
        val to = index + offset
        val label = s"Move ${buildTask.chamberType.name} $direction"
        button(
          className := s"btn btn-outline-secondary build-move move-$direction",
          typ := "button",
          disabled := (to < 0 || to >= size),
          aria.label := label,
          title := label,
          span(aria.hidden := true, arrow),
          onClick --> { _ =>
            Actions.moveBuildTask(index, to)
            // The queue is rendered again with the new level prices.
            queue.execute(() => {
              val row = dom.document.querySelector(s".queued-building[data-queue-index='$to']")
              Option(row).foreach { entry =>
                Option(entry.querySelector(s".move-$direction:enabled"))
                  .orElse(Option(entry.querySelector(".build-move:enabled")))
                  .foreach(_.asInstanceOf[HTMLButtonElement].focus())
              }
            })
          }
        )
      }

      val bonus = Actions.getActionBonus(buildTask.chamberType)

      div(
        className := "queued-building border-bottom pb-2 mb-2",
        dataAttr("queue-index") := index.toString,
        span(
          className := "build-task",
          buildTask.chamberType.name,
          " · ",
          child.text <-- nestSignal.map { nest =>
            val from = Construction.level(nest.chambers, buildTask.chamberType) +
              nest.buildQueue.take(index).count(_.chamberType == buildTask.chamberType)
            s"$from → ${from + 1}"
          }.distinct,
        ),
        div(
          className := "build-controls",
          Option.when(size > 1)(moveButton("up", "↑", -1)),
          Option.when(size > 1)(moveButton("down", "↓", 1)),
          button(
            className := "btn btn-outline-danger build-cancel",
            typ := "button",
            aria.label := s"Cancel ${buildTask.chamberType.name}",
            title := s"Cancel ${buildTask.chamberType.name}",
            span(aria.hidden := true, "×"),
            onClick --> (_ => Actions.removeBuildTask(index))
          ),
        ),
        span(
          className := "build-estimate small",
          title := "Estimated simulated time at current net production, including earlier queued costs; future chamber bonuses are not predicted.",
          child <-- resourcesSignal
            .combineWith(nestSignal, TickCalculator.constructionResourceRates)
            .map { case (resources, nest, rates) =>
              ConstructionWait
                .forecast(nest.buildQueue.take(index + 1).map(_.actionCost), resources, rates)
                .lastOption
                .getOrElse(Right(0L))
            }
            .distinct
            .map {
              case Left(ConstructionWait.CapacityTooLow(resource)) =>
                span(
                  className := "text-danger",
                  ResourceIcons.forLabel(resource).map(ResourceIcons.icon),
                  s"$resource capacity too low"
                )
              case Left(ConstructionWait.NeedsResources) =>
                span(className := "text-danger", "Needs resources")
              case Right(0L)    => span()
              case Right(ticks) => span(s"Resources in ~${prettyTimeFromTicks(ticks)}")
            }
        ),
        actionCosts(Val(buildTask.actionCost), Val(Nil)),
        child.maybe <-- bonus
          .map(_ != ActionBonus.empty)
          .distinct
          .map(hasBonus =>
            Option.when(hasBonus)(
              infoDetails(
                s"${buildTask.chamberType.name}, queue entry ${index + 1}",
                actionDetails(
                  Val(None),
                  Val(buildTask.actionCost),
                  bonus,
                  includeCosts = false
                )
              ).amend(className := "build-queue-details")
            )
          ),
      )
    }

    div(
      className := "m-1",
      className := "card game-panel build-queue-panel",
      className := "fs-4",
      width.px := panelWidth,
      maxWidth.px := panelWidth,
      div(
        className := "card-header",
        div(
          span(
            "Build Queue (",
            child.text <-- buildQueueSignal.map(_.size),
            "/",
            child.text <-- maxBuildQueueSignal,
            ")"
          ),
        )
      ),
      div(
        className := "card-body",
        div(
          className := "d-grid gap-2",
          child <-- buildQueueSignal.map {
            case Seq() =>
              span(className := "queue-empty small text-body-secondary", "No construction queued.")
            case seq =>
              div(seq.zipWithIndex.map { case (buildTask, index) =>
                buildTaskName(buildTask, index, seq.size)
              })
          }
        )
      )
    )
  }

  private def constructionBlockedSignal(kind: ChamberType): Signal[Option[String]] =
    nestSignal
      .combineWith(upgradesSignal)
      .map { case (nest, upgrades) => Construction.blockedReason(nest, upgrades, kind) }
      .distinct

  def chambers(
      visible: Signal[Boolean]
  )(implicit owner: Owner): ReactiveHtmlElement[HTMLDivElement] = {
    def standardBuyChamber(
        name: String,
        chamberType: ChamberType,
        visible: Signal[Boolean],
    ): Signal[Option[ReactiveHtmlElement[HTMLDivElement]]] =
      ifUnlockedOpt(visible) {
        val chamberSignal = Actions.getChamber(chamberType)
        val actionCost = Actions.buildChamberCost(chamberType)
        actionButton(
          name = name,
          detailsId = Some(s"chambers.$chamberType"),
          topRightBadgeSignal =
            chamberSignal.map(_.level).distinct.map(Some(_).filter(_ > 0).map(span(_))),
          enabledSignal = constructionBlockedSignal(chamberType).map(_.isEmpty),
          blockedReasonSignal = constructionBlockedSignal(chamberType),
          descriptionSignal = Val(None),
          costSignal = actionCost,
          bonusSignal = Actions.getActionBonus(chamberType),
          onClickAction = _ =>
            useSignalValue[ActionCost](
              actionCost,
              actionCost => Actions.addBuildTask(BuildTask(chamberType, actionCost))
            ),
        )
      }

    div(
      className := "col-12 nest-chambers",
      display <-- visible.map(if (_) "block" else "none"),
      h5(className := "mt-3", "Chambers"),
      div(
        className := "row",
        // Progression order: founding infrastructure, brood maintenance, then specializations.
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Nest.name,
          chamberType = ChamberType.Nest,
          visible = unlocksSignal.map(_.actions.canBuildNestUpgrade).distinct,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Queen.name,
          chamberType = ChamberType.Queen,
          visible = unlocksSignal.map(_.actions.canBuildQueenChamber).distinct,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.FoodStorage.name,
          chamberType = ChamberType.FoodStorage,
          visible = unlocksSignal.map(_.actions.canBuildFoodStorageChamber).distinct,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Nursery.name,
          chamberType = ChamberType.Nursery,
          visible = nurseryUnlockedSignal,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Waste.name,
          chamberType = ChamberType.Waste,
          visible = nestSignal.map(Midden.visible).distinct,
        ),
        // Aphid research is reached through earlier exploration than living water storage.
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Aphid.name,
          chamberType = ChamberType.Aphid,
          visible = upgradesSignal.map(_(UpgradeType.AphidTending).unlocked).distinct,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.Replete.name,
          chamberType = ChamberType.Replete,
          visible = upgradesSignal.map(_(UpgradeType.RepleteStorage).unlocked).distinct,
        ),
        child.maybe <-- standardBuyChamber(
          name = ChamberType.RoyalNursery.name,
          chamberType = ChamberType.RoyalNursery,
          visible = nestSignal
            .combineWith(upgradesSignal)
            .map { case (nest, upgrades) =>
              nest.chambers.royalNurseryChamber.level == 0 && upgrades(
                UpgradeType.RoyalNurseryPlanning
              ).unlocked
            }
            .distinct,
        ),
        balance.ChamberPricing.customKinds.map { kind =>
          child.maybe <-- standardBuyChamber(
            kind.name,
            kind,
            upgradesSignal.map(u => balance.ChamberPricing.available(kind, u)).distinct
          )
        },
      ),
    )
  }

}
